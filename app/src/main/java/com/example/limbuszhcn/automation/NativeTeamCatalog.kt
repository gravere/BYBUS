package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

internal data class CommunityTeam(val id:String,val title:String,val author:String,val likes:Int,val comments:Int,
    val systems:List<MirrorSystem>,val identities:List<Int>,val originalTitle:String,
    val deploymentOrder:List<Int> = emptyList(),val activeSinners:Int = 0) {
    val source get()="https://limbus.eldritchtools.com/builds/$id"
    val importable get()=identities.any{it>0}
    // The site's order contains sinner numbers, not indices into the equipped list.
    // Missing order means unknown deployment; do not present the first six sinners as active.
    val activeIdentities get()=deploymentOrder.take(activeSinners).mapNotNull{identities.getOrNull(it-1)?.takeIf{v->v>0}}
    val reserveIdentities get()=identities.filter{it>0&&it !in activeIdentities}
}

/** Read only the site's anonymous server-rendered public data, never execute its scripts or use DB keys. */
internal class NativeTeamCatalog(private val cache:File) {
    fun load(refresh:Boolean=false):List<CommunityTeam> {
        val file=File(cache,"teams-public.json")
        val age=System.currentTimeMillis()-file.lastModified()
        if(file.isFile && age in 0 until (if(refresh)60_000 else 6*60*60_000))return parse(JSONArray(file.readText()))
        val data=publicArray(fetch("/builds"),"activeBuilds")
        val rows=parse(data);require(rows.isNotEmpty()) {"社区没有返回可用队伍"}
        cache.mkdirs()
        // Persist a reduced public projection, not author/account metadata or the site's HTML.
        val clean=JSONArray(rows.map {r->JSONObject().put("id",r.id).put("title",r.originalTitle).put("username",r.author)
            .put("like_count",r.likes).put("comment_count",r.comments).put("identity_ids",JSONArray(r.identities))
            .put("deployment_order",JSONArray(r.deploymentOrder)).put("active_sinners",r.activeSinners)
            .put("keyword_ids",JSONArray(r.systems.map{keywordIds.entries.first{x->x.value==it}.key}))})
        com.example.limbuszhcn.translation.TranslationSources.writeAtomic(file.toPath(),clean.toString())
        return rows
    }
    fun import(team:CommunityTeam):AalcImportResult {
        require(UUID.matches(team.id))
        val value=publicObject(fetch("/builds/${team.id}"),team.id)
        require(value.optBoolean("is_published",true)) {"这支队伍已不再公开"}
        val identities=value.getJSONArray("identity_ids");val egos=value.getJSONArray("ego_ids")
        require(identities.length()==12 && egos.length()==12) {"社区队伍数据不完整，未导入"}
        val order=value.getJSONArray("deployment_order").let{a->(0 until a.length()).map(a::getInt)}
        require(order.size in 1..12 && order.distinct().size==order.size && order.all{it in 1..12})
        val count=value.getInt("active_sinners").also{require(it in 1..order.size)}
        val members=(1..12).map {i->
            val equipped=egos.getJSONArray(i-1);require(equipped.length()==5)
            FormationMember(i,identities.optInt(i-1,0),order.take(count).indexOf(i).let{if(it<0)0 else it+1},
                (0..4).map{equipped.optInt(it,0)})
        }
        require(members.filter{it.order>0}.all{it.identity>0}){"社区队伍的参战人格不完整"}
        val code=FormationCode.write(Formation("bitset-553",members))
        return AalcImportResult(AalcImportKind.TeamCode,JSONObject().put("team_code",code).put("use_team_code",true)
            .put("remark_name",team.title).put("source_url",team.source),emptyList(),1)
    }
    private fun fetch(path:String):String {
        val c=URL("https://limbus.eldritchtools.com$path").openConnection() as HttpURLConnection
        try {
            c.connectTimeout=12000;c.readTimeout=18000;c.instanceFollowRedirects=false;c.setRequestProperty("User-Agent","BYBUS/1.1 Public-Team-Catalog")
            require(c.responseCode==200){"社区暂时无法读取，请稍后刷新；已保存队伍仍可使用"}
            return c.inputStream.use{input->val out=java.io.ByteArrayOutputStream();val b=ByteArray(8192)
                while(true){val n=input.read(b);if(n<0)break;require(out.size()+n<=2*1024*1024);out.write(b,0,n)}
                out.toString("UTF-8")}
        }finally{c.disconnect()}
    }
    companion object {
        private val UUID=Regex("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")
        private val keywordIds=mapOf(1 to MirrorSystem.Burn,2 to MirrorSystem.Bleed,3 to MirrorSystem.Tremor,
            4 to MirrorSystem.Rupture,5 to MirrorSystem.Sinking,6 to MirrorSystem.Poise,7 to MirrorSystem.Charge,
            15 to MirrorSystem.Slash,16 to MirrorSystem.Pierce,17 to MirrorSystem.Blunt)
        internal fun flight(html:String):String {
            require(html.length<=2*1024*1024)
            return Regex("self\\.__next_f\\.push\\((.*?)\\)</script>",RegexOption.DOT_MATCHES_ALL).findAll(html).take(512)
                .mapNotNull{runCatching{JSONArray(it.groupValues[1]).opt(1) as? String}.getOrNull()}.joinToString("")
        }
        internal fun publicArray(html:String,key:String):JSONArray {
            require(key=="activeBuilds")
            val text=flight(html);val match=Regex("\"$key\"\\s*:").find(text)?:error("社区页面已变化，请更新 BYBUS 后重试")
            return (JSONTokener(text.substring(match.range.last+1)).nextValue() as? JSONArray)
                ?.also{require(it.length()<=200)}?:error("社区队伍格式无法识别")
        }
        internal fun publicObject(html:String,id:String):JSONObject {
            require(UUID.matches(id));var visited=0
            fun find(v:Any?,depth:Int):JSONObject? {
                require(++visited<=100000 && depth<=40)
                if(v is JSONObject) {
                    if(v.optString("id")==id && v.has("identity_ids") && v.has("ego_ids"))return v
                    v.keys().forEach{find(v.opt(it),depth+1)?.let{return it}}
                }else if(v is JSONArray)for(i in 0 until v.length())find(v.opt(i),depth+1)?.let{return it}
                return null
            }
            for(line in flight(html).lineSequence()) {
                val payload=line.substringAfter(':',"");if(!payload.startsWith('[')&&!payload.startsWith('{'))continue
                val objectValue=runCatching{JSONTokener(payload).nextValue()}.getOrNull()?:continue
                find(objectValue,0)?.let{return it}
            }
            error("队伍详细数据未完整返回，未导入")
        }
        internal fun parse(a:JSONArray):List<CommunityTeam> {
            require(a.length()<=200)
            return (0 until a.length()).mapNotNull {i->runCatching {
                val o=a.getJSONObject(i);val id=o.getString("id");require(UUID.matches(id))
                val ids=o.getJSONArray("identity_ids");require(ids.length()==12)
                val members=(0..11).map{j->ids.optInt(j,0).also{require(it==0||it/100==101+j)}}
                val k=o.optJSONArray("keyword_ids")?:JSONArray();require(k.length()<=30)
                val systems=(0 until k.length()).mapNotNull{keywordIds[k.optInt(it)]}.distinct()
                val deployment=o.optJSONArray("deployment_order")?:JSONArray()
                val order=(0 until minOf(deployment.length(),13)).map{deployment.optInt(it)}
                    .takeIf{it.size<=12&&it.distinct().size==it.size&&it.all{n->n in 1..12}}?:emptyList()
                val count=o.optInt("active_sinners").takeIf{it in 1..order.size&&order.take(it).all{n->members[n-1]>0}}?:0
                CommunityTeam(id,o.optString("title").trim().take(160).ifBlank{"未命名队伍"},
                    o.optString("username","社区作者").take(60),o.optInt("like_count").coerceAtLeast(0),o.optInt("comment_count").coerceAtLeast(0),
                    systems,members,o.optString("title").take(160),order,count)
            }.getOrNull()}
        }
    }
}
