package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

internal data class CommunityQuery(val text:String="",val keyword:Int?=null,val order:String="active",val page:Int=1) {
    init {require(text.length<=200&&page in 1..10000&&order in setOf("active","top","new"))
        require(keyword==null||keyword in setOf(1,2,3,4,5,6,7,15,16,17))}
    fun body()=JSONObject().put("p_query",text.trim().ifEmpty{null}).put("p_published",true)
        .put("p_ignore_block_discovery",true).put("p_sort_by",order)
        .put("p_offset",(page-1)*24).put("p_limit",24).apply{keyword?.let{put("keyword_filter",JSONArray(listOf(it)))}}
    val cacheKey get()=java.security.MessageDigest.getInstance("SHA-256")
        .digest(body().toString().toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it.toInt() and 255)}
}
internal data class CommunityPage(val teams:List<CommunityTeam>,val page:Int,val returned:Int,val stale:Boolean=false,val savedAt:Long=0) {
    val hasNext get()=returned>=24
    fun fresh(now:Long=System.currentTimeMillis())=now-savedAt in 0 until 6*60*60_000L
}

/** Bounded parsed-memory cache plus a versioned disk projection, shared across tab recreation. */
internal class CommunityTeamCache(private val directory:File) {
    private fun file(query:CommunityQuery)=File(directory,"search-v2-${query.cacheKey}.json")
    fun peek(query:CommunityQuery):CommunityPage?=synchronized(memory){memory[file(query).absolutePath]}
    fun read(query:CommunityQuery):CommunityPage? {
        peek(query)?.let{return it}
        val file=file(query)
        return runCatching {
            require(file.isFile&&file.length() in 1..2*1024*1024)
            val rows=JSONArray(file.readText());require(rows.length()<=24)
            CommunityPage(NativeTeamCatalog.parse(rows),query.page,rows.length(),savedAt=file.lastModified())
                .also{remember(query,it)}
        }.getOrNull()
    }
    fun write(query:CommunityQuery,rows:JSONArray):CommunityPage {
        require(rows.length()<=24)
        val clean=JSONArray((0 until rows.length()).map{i->val row=rows.getJSONObject(i);JSONObject().apply{
            listOf("id","title","username","like_count","comment_count","identity_ids","keyword_ids","deployment_order","active_sinners")
                .forEach{k->if(row.has(k))put(k,row.get(k))}
        }})
        directory.mkdirs()
        val file=file(query)
        com.example.limbuszhcn.translation.TranslationSources.writeAtomic(file.toPath(),clean.toString())
        directory.listFiles{f->f.name.startsWith("search-")}?.sortedByDescending{it.lastModified()}?.drop(80)?.forEach{it.delete()}
        return CommunityPage(NativeTeamCatalog.parse(clean),query.page,clean.length(),savedAt=file.lastModified()).also{remember(query,it)}
    }
    private fun remember(query:CommunityQuery,page:CommunityPage)=synchronized(memory){memory[file(query).absolutePath]=page}
    companion object {
        private val memory=object:LinkedHashMap<String,CommunityPage>(24,.75f,true){
            override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,CommunityPage>?)=size>24
        }
    }
}

/** Same read-only, published-build query used by the community's anonymous search page.
 * Only its public browser publishable key is accepted, never a login JWT or a secret/service key. */
internal class PublicTeamSearch(private val cache:File) {
    private val pages=CommunityTeamCache(cache)
    fun peek(query:CommunityQuery)=pages.peek(query)
    fun cached(query:CommunityQuery)=pages.read(query)
    fun load(query:CommunityQuery,refresh:Boolean=false):CommunityPage {
        val cached=pages.read(query)
        if(!refresh&&cached?.fresh()==true)return cached
        return try {
            fun search(client:JSONObject)=JSONArray(request(client.getString("url")+"/rest/v1/rpc/search_builds_v12",query.body(),client.getString("key")))
            val rows=try{search(client())}catch(e:PublicClientExpired){
                // The website can rotate its anonymous publishable key without an app update.
                File(cache,"public-client.json").delete();search(client())
            }
            require(rows.length()<=24){"社区分页数据已变化，请稍后重试"}
            pages.write(query,rows)
        }catch(e:Exception){cached?.copy(stale=true)?:throw e}
    }
    private fun client():JSONObject {
        val file=File(cache,"public-client.json")
        if(file.isFile&&System.currentTimeMillis()-file.lastModified() in 0 until 24*60*60_000L)
            runCatching{JSONObject(file.readText()).also(::validate)}.getOrNull()?.let{return it}
        val html=request("https://limbus.eldritchtools.com/builds")
        val paths=Regex("<script[^>]+src=\"(/_next/static/[^\"]+)\"").findAll(html).map{it.groupValues[1]}.distinct().take(24)
        var total=0
        for(path in paths) {
            if(!validScriptPath(path))continue
            val script=request("https://limbus.eldritchtools.com$path");total+=script.length
            require(total<=6*1024*1024){"社区接口暂时无法识别"}
            val url=Regex("https://[a-z0-9-]+\\.supabase\\.co").find(script)?.value
            val key=Regex("sb_publishable_[A-Za-z0-9_-]{16,200}").find(script)?.value
            if(url!=null&&key!=null) {
                val value=JSONObject().put("url",url).put("key",key);validate(value)
                com.example.limbuszhcn.translation.TranslationSources.writeAtomic(file.toPath(),value.toString());return value
            }
        }
        error("社区搜索接口已变化，可先打开队伍网页查看")
    }
    private fun validate(o:JSONObject) {
        require(o.getString("url").matches(Regex("https://[a-z0-9-]+\\.supabase\\.co"))){"社区接口地址已变化"}
        require(o.getString("key").matches(Regex("sb_publishable_[A-Za-z0-9_-]{16,200}"))){"社区公开接口已变化"}
    }
    private fun request(address:String,body:JSONObject?=null,key:String?=null):String {
        val c=URL(address).openConnection() as HttpURLConnection
        try {
            c.connectTimeout=12000;c.readTimeout=18000;c.instanceFollowRedirects=false
            c.setRequestProperty("User-Agent","BYBUS/1.1 Public-Team-Catalog")
            if(body!=null){c.requestMethod="POST";c.doOutput=true;c.setRequestProperty("Content-Type","application/json")
                c.setRequestProperty("apikey",requireNotNull(key));c.outputStream.use{it.write(body.toString().toByteArray(Charsets.UTF_8))}}
            if(body!=null&&c.responseCode in setOf(401,403))throw PublicClientExpired()
            require(c.responseCode==200){"社区暂时无法读取，请稍后刷新"}
            return c.inputStream.use{input->val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192)
                while(true){val n=input.read(buffer);if(n<0)break;require(out.size()+n<=2*1024*1024){"社区返回的数据过大，请稍后重试"};out.write(buffer,0,n)};out.toString("UTF-8")}
        }finally{c.disconnect()}
    }
    private class PublicClientExpired:java.io.IOException("社区接口已更新")
    companion object {
        internal fun validScriptPath(path:String)=!path.contains("..")&&
            path.matches(Regex("/_next/static/[A-Za-z0-9_./%~-]+\\.js(?:\\?[^\"]*)?"))
    }
}
