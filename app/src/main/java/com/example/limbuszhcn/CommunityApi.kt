package com.example.limbuszhcn

import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

/** Only typed BYBUS endpoints can receive the encrypted-at-rest portal session. */
internal object CommunityPaths {
    private const val ID="[A-Za-z0-9_-]{1,72}"
    private val uid=Regex(ID)
    internal fun peer(value:String)=value.also {
        require(uid.matches(it)&&it!="threads"&&it!="unread") { "这个账号不可用" }
    }
    private val fixed=setOf("community/summary","community/support","community/read","friends",
        "friends/respond","dm/threads","admin/email-status","admin/bot-status","posts?receipt=1")
    private val pages=Regex("""community/events\?kind=(posts|feedback)(?:&before=[1-9][0-9]{0,15})?""")
    private val directory=Regex("""admin/contacts\?offset=[0-9]{1,6}&q=(?:[a-zA-Z0-9*+._-]|%[0-9A-F]{2}){0,256}""")
    private val dialog=Regex("""dm/($ID)(?:/read|\?view=app(?:&before=[1-9][0-9]{0,15})?)?""")
    fun accepts(path:String):Boolean {
        if(path.length>825)return false
        if(path in fixed||pages.matches(path)||directory.matches(path))return true
        return dialog.matchEntire(path)?.groupValues?.get(1)?.let{it!="threads"&&it!="unread"}==true
    }
}

internal fun communityRank(role:String,level:Int):String=when(role) {
    "conductor"->"首脑"
    "translator"->"眼线"
    "navigator"->"爪牙"
    "manager"->"清道夫"
    else -> (9-(level.coerceIn(1,100)-1)/10).let{if(it>0)"${it}阶收尾人" else "特色收尾人"}
}

internal data class InboxSummary(
    val messages:Int=0,val likes:Int=0,val comments:Int=0,val feedback:Int=0,val requests:Int=0,
    val latest:Long=0,val event:Long=0,val requestStamp:String=""
) {
    val activity get()=likes+comments
    val total get()=messages+activity+feedback+requests
    val mark get()="$latest/$event/$requestStamp"
    val overview get()=listOfNotNull(
        "$messages 条私信".takeIf{messages>0},"$activity 条互动".takeIf{activity>0},
        "$feedback 条反馈更新".takeIf{feedback>0},"$requests 条好友申请".takeIf{requests>0}
    ).joinToString(" · ")
}

internal data class CommunityPeer(val id:String,val name:String,val role:String,val level:Int,val code:String) {
    val rank get()=communityRank(role,level)
    val admin get()=role=="conductor"
}
internal data class InboxThread(val peer:CommunityPeer,val preview:String,val time:String,val unread:Int)
internal data class FriendBook(val accepted:List<CommunityPeer> = emptyList(),val incoming:List<CommunityPeer> = emptyList())
internal data class CommunityMessage(val id:Long,val body:String,val mine:Boolean,val time:String,
    val sharedCode:String,val postId:String,val postTitle:String)
internal data class CommunityEvent(val id:Long,val kind:String,val time:String,val unread:Boolean,val title:String,
    val detail:String,val postId:String,val ticket:Long)
internal data class CommunityPage<T>(val rows:List<T> = emptyList(),val next:Long?=null)
internal data class MailStatus(val provider:String,val state:String,val used:Int,val daily:Int,val failed:Int,val month:Int,val monthly:Int,val hourly:Int)
internal data class BotGroup(val label:String,val inbound:String,val reply:String,val failure:String,val filtered:String)
internal data class PublishedTeam(val id:String,val existing:Boolean) {
    val url get()=PortalHttp.SITE+"/configs/"+id
}

internal fun JSONObject.clean(key:String,limit:Int=128)=if(isNull(key))"" else optString(key).trim().take(limit)
private fun JSONObject.count(key:String)=optInt(key).coerceIn(0,1_000_000)
private fun JSONObject.rows(key:String,max:Int=512):List<JSONObject> {
    val array=getJSONArray(key)
    return (0 until minOf(array.length(),max)).mapNotNull(array::optJSONObject)
}
private fun JSONObject.readPeer():CommunityPeer? {
    val id=runCatching{CommunityPaths.peer(getString("id"))}.getOrNull()?:return null
    return CommunityPeer(id,clean("username",64).ifBlank{"社区成员"},clean("role",32),optInt("level",1).coerceAtLeast(1),clean("user_code",32))
}
private fun JSONObject.cursor()=optLong("next").takeIf{it in 1L..9007199254740991L}
private val validPost=Regex("[a-zA-Z0-9_-]{1,100}")
private fun JSONObject.postId(key:String)=clean(key,110).takeIf(validPost::matches).orEmpty()

internal class CommunityApi(private val http:PortalTransport=PortalHttp) {
    private fun request(key:String,path:String,body:JSONObject?=null):JSONObject {
        require(CommunityPaths.accepts(path))
        return http.request(path,body,key).result
    }
    fun summary(key:String,owner:String):InboxSummary {
        val data=request(key,"community/summary")
        require(data.getString("owner")==owner)
        return InboxSummary(data.count("unread"),data.count("likes"),data.count("comments"),
            data.count("feedback"),data.count("incoming"),data.optLong("latest"),data.optLong("newestEvent"),
            data.clean("newestRequest",36))
    }
    fun threads(key:String):List<InboxThread> = request(key,"dm/threads").rows("threads").mapNotNull{row->
        val peer=row.optJSONObject("peer")?.readPeer()?:return@mapNotNull null
        InboxThread(peer,row.clean("lastMessage",240),row.clean("lastAt"),row.count("unread"))
    }.sortedByDescending{it.peer.admin}
    fun friends(key:String):FriendBook {
        val data=request(key,"friends")
        return FriendBook(data.rows("accepted").mapNotNull{it.readPeer()},data.rows("incoming").mapNotNull{it.readPeer()})
    }
    fun respond(key:String,friend:String,accept:Boolean) {
        request(key,"friends/respond",JSONObject().put("friendId",CommunityPaths.peer(friend))
            .put("action",if(accept)"accept" else "decline"))
    }
    fun directory(key:String,admin:Boolean,filter:String="",offset:Long=0):CommunityPage<CommunityPeer> {
        val q=URLEncoder.encode(filter.trim().take(60),"UTF-8")
        val data=request(key,if(admin)"admin/contacts?offset=${offset.coerceIn(0,100000)}&q=$q" else "community/support")
        return CommunityPage(data.rows("people",30).mapNotNull{it.readPeer()},data.cursor())
    }
    fun messages(key:String,owner:String,peer:String,before:Long?=null):CommunityPage<CommunityMessage> {
        val data=request(key,"dm/${CommunityPaths.peer(peer)}?view=app"+(before?.let{"&before=$it"}?:""))
        val rows=data.rows("messages",32).mapNotNull { item ->
            val id=item.optLong("id")
            val from=item.clean("sender_id")
            val to=item.clean("recipient_id")
            if(id<=0 || !((from==owner&&to==peer)||(to==owner&&from==peer)))return@mapNotNull null
            CommunityMessage(id,item.clean("body",1200),from==owner,item.clean("created_at"),
                item.clean("shared_code",65536),item.postId("postId"),item.clean("postTitle",60))
        }.distinctBy{it.id}.sortedBy{it.id}
        return CommunityPage(rows,data.cursor())
    }
    fun send(key:String,peer:String,message:String):CommunityMessage? {
        val text=message.trim()
        require(text.length in 1..1200)
        val reply=request(key,"dm/${CommunityPaths.peer(peer)}",JSONObject().put("body",text))
        val id=reply.optLong("messageId")
        return if(id>0)CommunityMessage(id,text,true,reply.clean("createdAt"),"","","") else null
    }
    fun receipt(key:String,peer:String,through:Long){
        require(through>0)
        request(key,"dm/${CommunityPaths.peer(peer)}/read",JSONObject().put("through",through))
    }
    fun events(key:String,feedback:Boolean,before:Long?=null):CommunityPage<CommunityEvent>{
        val channel=if(feedback)"feedback" else "posts"
        val data=request(key,"community/events?kind=$channel"+(before?.let{"&before=$it"}?:""))
        val rows=data.rows("items",40).mapNotNull { event ->
            val kind=event.clean("kind")
            val id=event.optLong("id")
            val ticket=event.optLong("feedback_id")
            val post=event.postId("post_id")
            if(id<1 || feedback && (kind!="feedback"||ticket<1) || !feedback && (kind !in setOf("like","comment")||post.isEmpty()))return@mapNotNull null
            val title=when(kind) {
                "feedback"->"反馈 #$ticket · "+(portalLabels[event.clean("status")]?:"有新进展")
                "like"->event.clean("actor",64)+" 赞了你的配置"
                else->event.clean("actor",64)+" 评论了你的配置"
            }
            val detail=if(feedback)event.clean("reply",240).ifEmpty{"查看反馈记录"} else
                listOf(event.clean("title",60),event.clean("comment",200)).filter(String::isNotEmpty).joinToString(" · ")
            CommunityEvent(id,kind,event.clean("created_at"),event.isNull("read_at"),title,detail,post,ticket)
        }
        return CommunityPage(rows,data.cursor())
    }
    fun mark(key:String,ids:List<Long>) {
        require(ids.size in 1..40 && ids.all{it>0})
        request(key,"community/read",JSONObject().put("ids",JSONArray(ids.distinct())))
    }
    fun channels(key:String):List<MailStatus> = request(key,"admin/email-status").rows("providers",12).map{row->
        MailStatus(row.clean("label",24),row.clean("state",24),row.count("sentToday"),row.count("dailyLimit"),
            row.count("failedToday"),row.count("sentMonth"),row.count("monthlyLimit"),row.count("hourlyLimit"))
    }.filter { it.state!="unconfigured" || it.provider=="Mailjet" }
    fun bot(key:String):List<BotGroup>? {
        val data=request(key,"admin/bot-status")
        if(!data.optBoolean("configured"))return null
        return data.rows("groups",12).map { row-> BotGroup(row.clean("label",32),row.clean("last_inbound"),
            row.clean("last_reply"),row.clean("last_failure"),row.clean("last_filtered")) }
    }
    fun publish(key:String,body:JSONObject):PublishedTeam {
        val res=request(key,"posts?receipt=1",body)
        val id=res.postId("postId")
        check(id.isNotEmpty()){"未收到帖子编号，请先在官网查看我的分享"}
        return PublishedTeam(id,res.optBoolean("existing"))
    }
}
internal fun communityWebLink(url:String):Boolean =
    url==PortalHttp.SITE+"/profile?tab=friends" || url==PortalHttp.SITE+"/configs" ||
        url.startsWith(PortalHttp.SITE+"/configs/") && validPost.matches(url.removePrefix(PortalHttp.SITE+"/configs/"))
