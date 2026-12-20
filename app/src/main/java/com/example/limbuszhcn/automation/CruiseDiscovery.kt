package com.example.limbuszhcn.automation

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import org.json.JSONObject

internal data class CruiseQuery(val search:String="", val system:String="全部", val order:String="active", val page:Int=1) {
    init {
        require(search.length<=120 && system.length<=12 && order in setOf("active","top","new") && page in 1..10000)
    }
    private fun encode(s:String)=URLEncoder.encode(s,"UTF-8")
    val url:String get()="https://bybus.org/api/posts?view=cruise&page=$page&sort=$order"+
        "&system="+encode(system.takeUnless{it=="全部"}.orEmpty())+"&q="+encode(search.trim())
    val cacheKey:String get()=MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).take(16).joinToString(""){"%02x".format(it)}
}

internal data class CruisePost(
    val id:String,val title:String,val code:String,val system:String,val floor:String,val author:String,
    val description:String,val portraits:List<Int>,val likes:Int,val copies:Int,val featured:Boolean
) {
    fun read(importer:AalcImport, online:CruiseOnlineShare=CruiseOnlineShare()):AalcImportResult {
        val result=online.preview(importer,code,false)
        require(result.kind in setOf(AalcImportKind.Team,AalcImportKind.TeamCode) && AalcTeamTemplate.find(result)==null) {
            "这份配置缺少完整编队，未导入"
        }
        result.data.put("remark_name",title)
        return result
    }
}

internal data class CruisePage(val posts:List<CruisePost>,val hasNext:Boolean,val savedAt:Long=0L,val bundled:Boolean=false) {
    fun fresh()=!bundled && System.currentTimeMillis()-savedAt in 0L..300000L
}

/** Only public BYBUS configuration fields are read. Never follow links in a post. */
internal class CruiseDiscovery(
    private val directory:File, private val archive:()->String,
    private val request:(String)->String=::getCruiseFeed
) {
    private fun file(q:CruiseQuery)=File(directory,"feed-"+q.cacheKey+".json")

    fun cached(q:CruiseQuery):CruisePage? {
        val f=file(q)
        if(!f.isFile || f.length() !in 1L..MAX_FEED_BYTES.toLong())return null
        return runCatching { parse(f.readText(),q.page).copy(savedAt=f.lastModified()) }.getOrNull()
    }

    fun offline(q:CruiseQuery):CruisePage {
        val all=cached(CruiseQuery()) ?: parse(archive(),1).copy(bundled=true)
        val found=all.posts.filter { p->
            (q.system=="全部" || p.system.contains(q.system)) &&
                listOf(p.title,p.system,p.floor,p.author,p.description).any { it.contains(q.search.trim(),ignoreCase=true) }
        }
        val posts=when(q.order) {
            "top"->found.sortedWith(compareByDescending<CruisePost>{it.likes}.thenByDescending{it.copies})
            else->found
        }
        return all.copy(posts=if(q.page==1)posts else emptyList(),hasNext=false)
    }

    fun load(q:CruiseQuery):CruisePage {
        val text=request(q.url)
        val page=parse(text,q.page).copy(savedAt=System.currentTimeMillis())
        // A cache failure must not discard a valid response or replace it with a partial file.
        runCatching {
            directory.mkdirs()
            val tmp=File.createTempFile("feed-", ".tmp", directory)
            try {
                tmp.writeText(text)
                Files.move(tmp.toPath(),file(q).toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE)
            } finally { tmp.delete() }
            val keep=file(CruiseQuery()).name
            directory.listFiles().orEmpty().filter { it.name!=keep && it.name.matches(Regex("feed-[0-9a-f]{32}\\.json")) }
                .sortedByDescending{it.lastModified()}.drop(12).forEach{it.delete()}
        }
        return page
    }

    companion object {
        private val supported=Regex("(?:BYBUS[1-5]:|H4sI)[A-Za-z0-9+/=_-]+")
        fun parse(text:String,page:Int):CruisePage {
            require(text.length<=MAX_FEED_BYTES)
            val json=JSONObject(text)
            require(json.opt("ok")==true && json.getInt("page")==page && json.opt("hasNext") is Boolean)
            val rows=json.getJSONArray("posts")
            require(rows.length()<=12)
            val posts=(0 until rows.length()).mapNotNull { pos->
                val row=rows.optJSONObject(pos)?:return@mapNotNull null
                fun field(key:String,length:Int)=(row.opt(key) as? String).orEmpty().trim().take(length)
                val id=field("id",128)
                val code=(row.opt("code") as? String)?.trim()?:return@mapNotNull null
                val title=field("title",80)
                if(id.isBlank() || title.isBlank() || code.length !in 12..65536)return@mapNotNull null
                if(CruiseOnlineShare.isOnline(code)){
                    if(runCatching{CruiseOnlineShare.id(code)}.isFailure)return@mapNotNull null
                } else if(!supported.matches(code))return@mapNotNull null
                val ids=row.optJSONArray("portraitIds")?.let { ar->
                    (0 until minOf(12,ar.length())).map{ar.optInt(it)}.filter{it in 10101..11299 && it%100!=0}.distinct()
                }.orEmpty()
                CruisePost(id,title,code,field("archetype",12),field("floorTag",24),field("authorName",32),
                    field("description",800),ids,row.optInt("likes").coerceAtLeast(0),row.optInt("copies").coerceAtLeast(0),
                    row.optBoolean("pinned") || row.optBoolean("featured"))
            }.distinctBy{it.id}
            require(rows.length()==0 || posts.isNotEmpty())
            return CruisePage(posts,json.getBoolean("hasNext"))
        }
    }
}

private const val MAX_FEED_BYTES=1024*1024
private fun getCruiseFeed(url:String):String {
    val connection=URL(url).openConnection() as HttpURLConnection
    try {
        connection.instanceFollowRedirects=false
        connection.useCaches=false
        connection.connectTimeout=6000
        connection.readTimeout=9000
        connection.setRequestProperty("Accept","application/json")
        val status=connection.responseCode
        if(status==503)throw IOException("主站维护中")
        if(status!=200)throw IOException()
        require(connection.contentLengthLong<=MAX_FEED_BYTES)
        return connection.inputStream.use { input->
            val out=ByteArrayOutputStream()
            val buffer=ByteArray(8192)
            while(true){
                val n=input.read(buffer)
                if(n<0)break
                require(out.size()+n<=MAX_FEED_BYTES)
                out.write(buffer,0,n)
            }
            out.toString("UTF-8")
        }
    } finally {connection.disconnect()}
}
