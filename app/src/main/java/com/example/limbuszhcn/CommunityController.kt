package com.example.limbuszhcn

import androidx.compose.runtime.*
import kotlinx.coroutines.*
import java.io.IOException

internal enum class ChatSize { Closed, Edge, Small, Expanded }

internal enum class InboxPage(val title:String) {
    Chats("私信"),Activity("互动"),Feedback("反馈"),Friends("好友"),Directory("联系用户"),Services("服务状态"),Thread("对话")
}

internal class CommunityController(
    private val scope:CoroutineScope,
    private val session:PortalSession,
    private val api:CommunityApi=CommunityApi()
) {
    var summary by mutableStateOf(InboxSummary())
        private set
    var page by mutableStateOf(InboxPage.Chats)
        private set
    var threads by mutableStateOf<List<InboxThread>>(emptyList())
        private set
    var friends by mutableStateOf(FriendBook())
        private set
    var people by mutableStateOf(CommunityPage<CommunityPeer>())
        private set
    var peer by mutableStateOf<CommunityPeer?>(null)
        private set
    var events by mutableStateOf(CommunityPage<CommunityEvent>())
        private set
    var messages by mutableStateOf(CommunityPage<CommunityMessage>())
        private set
    var channels by mutableStateOf<List<MailStatus>>(emptyList())
        private set
    var groups by mutableStateOf<List<BotGroup>?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var writing by mutableStateOf(false)
        private set
    var issue by mutableStateOf("")
    var filter by mutableStateOf("")
        private set
    var draft by mutableStateOf("")
    var size by mutableStateOf(ChatSize.Closed)
        private set
    var onLeft by mutableStateOf(true)
    var vertical by mutableFloatStateOf(.76f)
    private var hiddenMark by mutableStateOf("")
    private var jumpToUnread=false
    private val drafts=linkedMapOf<String,String>()
    private val anchors=linkedMapOf<String,Pair<Long,Int>>()
    val minimized get()=size==ChatSize.Edge || size==ChatSize.Closed && summary.total>0 && summary.mark!=hiddenMark
    val compact get()=size==ChatSize.Small
    val floating get()=compact || size==ChatSize.Expanded
    fun resizing(target:ChatSize) {
        if(target==ChatSize.Closed)hiddenMark=summary.mark
        if(target!=ChatSize.Small)jumpToUnread=false
        size=target
    }
    fun reveal() {
        val automatic=size==ChatSize.Closed
        resizing(ChatSize.Small)
        if(automatic){
            jumpToUnread=summary.messages>0
            initial()
        }else refresh(quiet=true)
    }
    fun expanded() {
        val keep=size!=ChatSize.Closed || peer!=null && draft.isNotBlank()
        resizing(ChatSize.Closed)
        if(keep)refresh(quiet=true) else initial()
    }
    fun position(id:String)=anchors[id]
    fun rememberPosition(id:String,top:Long?,offset:Int) {
        if(top==null)anchors.remove(id) else {
            anchors[id]=top to offset
            if(anchors.size>24)anchors.remove(anchors.keys.first())
        }
    }
    private fun saveDraft() {
        val id=peer?.id?:return
        if(draft.isNotEmpty()) {
            drafts[id]=draft
            if(drafts.size>24)drafts.remove(drafts.keys.first())
        }else drafts.remove(id)
    }
    var jump by mutableIntStateOf(0)
        private set
    private var owner:String?=null
    private var viewEpoch=0L
    private var summaryEpoch=0L
    private var readJob:Job?=null
    private var writeJob:Job?=null
    private var acknowledged=0L
    private var acknowledging=0L
    private var previous=InboxPage.Chats
    val isChild get()=page==InboxPage.Thread || page==InboxPage.Directory || page==InboxPage.Services
    val heading get()=when(page){
        InboxPage.Thread->"私信"
        InboxPage.Directory->if(session.user?.admin==true)"联系用户" else "联系管理员"
        InboxPage.Services->"服务状态"
        else->"社区消息"
    }
    fun count(tab:InboxPage):Int=when(tab){
        InboxPage.Chats->summary.messages
        InboxPage.Activity->summary.activity
        InboxPage.Feedback->summary.feedback
        InboxPage.Friends->summary.requests
        else->0
    }
    fun account(id:String?) {
        if(owner==id)return
        owner=id
        drafts.clear();anchors.clear();jumpToUnread=false;hiddenMark="";size=ChatSize.Closed
        ++viewEpoch;++summaryEpoch
        readJob?.cancel();writeJob?.cancel()
        page=InboxPage.Chats;previous=page;returnTo=page
        summary=InboxSummary();friends=FriendBook();threads=emptyList();events=CommunityPage()
        channels=emptyList();groups=null;people=CommunityPage()
        messages=CommunityPage();peer=null;draft="";filter=""
        acknowledged=0;acknowledging=0
        busy=false;writing=false;issue=""
    }
    private fun notice(e:Exception):String=when(e){
        is PortalError->e.message?:"暂时无法连接社区"
        is IOException->"网络暂不可用，请稍后刷新"
        else->"没有读到完整数据，请刷新重试"
    }
    fun poll(done:(InboxSummary)->Unit={}) {
        val id=owner?:return
        val version=++summaryEpoch
        scope.launch {
            try {
                val fresh=session.authorized(id){api.summary(it,id)}
                if(owner==id && version==summaryEpoch) {
                    summary=fresh
                    done(fresh)
                }
            } catch (e:CancellationException){throw e}
            catch(_:Exception){ /* Keep the last known badge while offline. */ }
        }
    }
    fun initial() {
        val landing=when {
            summary.messages>0->InboxPage.Chats
            summary.requests>0->InboxPage.Friends
            summary.activity>0->InboxPage.Activity
            summary.feedback>0->InboxPage.Feedback
            else->InboxPage.Chats
        }
        switch(landing)
    }
    fun switch(next:InboxPage) {
        if(next==InboxPage.Thread || next==InboxPage.Services && session.user?.admin!=true)return
        if(next==InboxPage.Directory || next==InboxPage.Services) {
            if(!isChild)previous=page
        } else previous=next
        if(next!=page) {
            if(next==InboxPage.Feedback || next==InboxPage.Activity)events=CommunityPage()
            if(next==InboxPage.Directory && page!=InboxPage.Thread){filter="";people=CommunityPage()}
            if(next==InboxPage.Services){channels=emptyList();groups=null}
        }
        saveDraft()
        if(next!=InboxPage.Chats)jumpToUnread=false
        page=next;peer=null;draft="";messages=CommunityPage()
        refresh()
    }
    private var returnTo=InboxPage.Chats
    fun open(person:CommunityPeer) {
        if(person.id==owner || (page==InboxPage.Thread && peer?.id==person.id))return
        saveDraft()
        jumpToUnread=false
        if(page!=InboxPage.Thread)returnTo=page
        page=InboxPage.Thread;peer=person;draft=drafts.remove(person.id).orEmpty();messages=CommunityPage()
        acknowledged=0;acknowledging=0
        refresh()
    }
    fun back()=switch(if(page==InboxPage.Thread)returnTo else previous)
    fun search(text:String) {
        if(page!=InboxPage.Directory || session.user?.admin!=true)return
        filter=text.take(60);people=CommunityPage()
        refresh(debounce=true)
    }

    fun pauseReads(){
        ++viewEpoch
        ++summaryEpoch
        readJob?.cancel()
        busy=false
    }

    fun refresh(more:Boolean=false,quiet:Boolean=false,debounce:Boolean=false) {
        val id=owner?:return
        if(quiet && (busy || readJob?.isActive==true))return
        val target=page
        val epoch=++viewEpoch
        readJob?.cancel()
        if(!quiet){issue="";busy=true}
        val contact=peer
        val query=filter
        val admin=session.user?.admin==true
        readJob=scope.launch {
            try {
                if(debounce)delay(350)
                suspend fun <T> load(fetch:(String)->T):T {
                    val result=session.authorized(id,fetch)
                    if(epoch!=viewEpoch || owner!=id)throw CancellationException()
                    return result
                }
                when(target) {
                    InboxPage.Chats -> {
                        threads=load{api.threads(it)}
                        if(jumpToUnread && compact) {
                            jumpToUnread=false
                            threads.singleOrNull{it.unread>0}?.let{open(it.peer)}
                        }
                    }
                    InboxPage.Friends -> friends=load{api.friends(it)}
                    InboxPage.Directory -> {
                        val offset=if(more)people.next?:return@launch else 0L
                        val batch=load{api.directory(it,admin,query,offset)}
                        people=if(more)batch.copy(rows=(people.rows+batch.rows).distinctBy{it.id}) else batch
                    }
                    InboxPage.Thread -> if(contact!=null){
                        val before=if(more)messages.next?:return@launch else null
                        val result=load{api.messages(it,id,contact.id,before)}
                        val current=messages
                        val combined=(current.rows+result.rows).distinctBy{it.id}.sortedBy{it.id}
                        messages=when {
                            more -> result.copy(rows=combined)
                            current.rows.isEmpty() -> result
                            result.rows.isEmpty() -> current
                            current.rows.none{it.id==result.rows.first().id} && result.rows.first().id>current.rows.last().id -> result
                            else -> current.copy(rows=combined)
                        }
                    }
                    InboxPage.Activity,InboxPage.Feedback -> {
                        val cursor=if(more)events.next?:return@launch else null
                        val result=load{api.events(it,target==InboxPage.Feedback,cursor)}
                        events=if(more)result.copy(rows=(events.rows+result.rows).distinctBy{it.id}) else result
                    }
                    InboxPage.Services -> if(admin){
                        try { channels=load(api::channels) }
                        catch(e:CancellationException){throw e}
                        catch(_:Exception){if(epoch==viewEpoch)issue="邮件通道暂时无法读取"}
                        groups=load(api::bot)
                    }
                }
                if(quiet && target!=InboxPage.Services && issue=="网络暂不可用，请稍后刷新")issue=""
            } catch(e:CancellationException){throw e}
            catch(e:Exception){if(epoch==viewEpoch)issue=notice(e)}
            finally{if(epoch==viewEpoch)busy=false}
        }
    }
    private fun <T> write(send:(String)->T,success:(T)->Unit) {
        val id=owner?:return
        if(writing)return
        writing=true;issue=""
        val view=page
        val peerId=peer?.id
        writeJob=scope.launch {
            try {
                val result=session.authorized(id,send)
                if(owner==id && page==view && peer?.id==peerId)success(result)
                poll()
            } catch(e:CancellationException){throw e}
            catch(e:Exception){if(owner==id && page==view && peer?.id==peerId)
                issue=if(e is IOException)"未收到操作结果，请先刷新核对" else notice(e)}
            finally{if(owner==id)writing=false}
        }
    }
    fun send(){
        val to=peer?.id?:return
        val text=draft
        if(text.isBlank())return
        write({api.send(it,to,text)}) { saved->
            if(draft==text)draft=""
            // Render only after the server has stored it. A slow history reload must not
            // temporarily remove a sent bubble or make the user send it twice.
            if(saved!=null) {
                pauseReads()
                messages=messages.copy(rows=(messages.rows+saved).distinctBy{it.id}.sortedBy{it.id})
            }
            rememberPosition(to,null,0)
            jump++
            refresh(quiet=saved!=null)
        }
    }
    fun respond(person:CommunityPeer,accept:Boolean) {
        write({api.respond(it,person.id,accept)}){refresh()}
    }
    fun mark(rows:List<CommunityEvent>){
        val ids=rows.filter{it.unread}.map{it.id}.take(40)
        if(ids.isEmpty())return
        write({api.mark(it,ids)}) {
            events=events.copy(rows=events.rows.map{if(it.id in ids)it.copy(unread=false) else it})
        }
    }
    /** Called only from a visible, focused conversation at its newest message. */
    fun confirmVisible(through:Long) {
        val id=owner?:return
        val sender=peer?.id?:return
        if(page!=InboxPage.Thread || through<=maxOf(acknowledged,acknowledging)||messages.rows.none{it.id==through&&!it.mine})return
        acknowledging=through
        scope.launch {
            try {
                session.authorized(id){api.receipt(it,sender,through)}
                if(peer?.id==sender && owner==id) {
                    acknowledged=maxOf(through,acknowledged)
                    poll()
                }
            } catch(e:CancellationException){throw e}
            catch(_:Exception){ /* Re-check on the next foreground visit. */ }
            finally {if(acknowledging==through&&peer?.id==sender)acknowledging=0}
        }
    }
}