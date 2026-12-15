package com.example.limbuszhcn.automation

import android.content.Context
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Only reads the fixed public catalogue endpoints. No account, inventory or user selections leave the device. */
internal object CruiseCatalogSync {
    private const val LIMIT=2*1024*1024
    fun read(address:String):JSONObject {
        val c=URL(address).openConnection() as HttpURLConnection
        try {
            c.connectTimeout=5500
            c.readTimeout=7000
            c.instanceFollowRedirects=false
            c.useCaches=false
            c.setRequestProperty("Cache-Control","no-cache")
            c.setRequestProperty("User-Agent","BYBUS mirror catalogue")
            require(c.responseCode==200)
            return c.inputStream.use { input ->
                val out=java.io.ByteArrayOutputStream()
                val buf=ByteArray(8192)
                while(true) {
                    val n=input.read(buf)
                    if(n<0)break
                    require(out.size()+n<=LIMIT)
                    out.write(buf,0,n)
                }
                val text=out.toString("UTF-8").removePrefix("\uFEFF")
                require('\uFFFD' !in text)
                JSONObject(text)
            }
        } finally { c.disconnect() }
    }

    private fun file(context:Context,key:String)=AtomicFile(File(context.filesDir,"automation/$key.json"))

    @Synchronized fun cached(context:Context,key:String):JSONObject? = runCatching {
        file(context,key).openRead().use {
            require(it.channel.size() in 1..LIMIT.toLong())
            JSONObject(it.bufferedReader().readText())
        }
    }.getOrNull()

    @Synchronized fun save(context:Context,key:String,value:JSONObject) {
        val bytes=value.toString().toByteArray()
        require(bytes.size in 1..LIMIT)
        val cache=file(context,key)
        val out=cache.startWrite()
        try {
            out.write(bytes)
            cache.finishWrite(out)
        } catch(e:Exception) {
            cache.failWrite(out)
            throw e
        }
        require(cache.openRead().use { it.channel.size()==bytes.size.toLong() && it.readBytes().contentEquals(bytes) })
    }
}

internal object CruiseGiftIndex {
    private const val KEY="gift-catalog.v1"
    private val refreshLock=Any()
    private const val SOURCE="https://limbus-assets.eldritchtools.com/data/gifts.json"
    data class Index(val observed:List<CruiseGift>,val crafting:List<CruiseGift>) {
        val ids=(observed+crafting).mapTo(mutableSetOf()){it.id}
    }

    // Save only display metadata. Tier, category and artwork may change without the ID changing.
    fun compact(source:JSONObject):JSONObject {
        require(source.length() in 1..2000)
        val rows=source.keys().asSequence().map { key ->
            val id=key.toInt()
            require(id in 1..99999 && id.toString()==key)
            val gift=source.getJSONObject(key)
            val tier=gift.getString("tier")
            require(tier=="EX" || tier in listOf("1","2","3","4","5"))
            val name=(gift.getJSONArray("names").get(0) as String).trim()
            val category=gift.get("keyword") as String
            val path=gift.get("srcPath") as String
            require(name.length in 1..200 && name.none(Char::isISOControl) && '\uFFFD' !in name)
            require(category.matches(Regex("[a-zA-Z0-9_-]{1,64}")) && path.isNotBlank() && path !in setOf(".",".."))
            JSONObject().put("id",id).put("name",name).put("image",path).put("keyword",category)
                .put("tier",tier.toIntOrNull()?:0).apply { if(tier=="EX")put("rarity","EX") }
        }.toList()
        return JSONObject().put("schema",1).put("gifts",org.json.JSONArray(rows))
    }

    fun apply(base:Index,update:JSONObject):Index {
        require(update.getInt("schema")==1)
        val previous=(base.observed+base.crafting).associateBy{it.id}
        val result=CruiseGiftCatalog.parse(update).map { row ->
            val prior=previous[row.id]
            require(row.tier in 1..5 || row.displayOnly)
            require(prior?.displayOnly!=true || row.displayOnly)
            val chinese=prior?.name?.takeIf { it!=prior.english }
            row.copy(name=chinese?:row.name,english=row.name,keyword=CruiseGiftCatalog.fusionKeyword(row.keyword),
                aliases=prior?.aliases.orEmpty())
        }
        val (observed,crafting)=result.partition{it.tier in 1..3 && !it.displayOnly}
        return Index(observed,crafting).also { require(it.ids.containsAll(base.ids)) }
    }

    fun load(context:Context):Index {
        fun bundled(file:String)=context.assets.open("automation/$file.json").bufferedReader().use {
            CruiseGiftCatalog.parse(JSONObject(it.readText()))
        }
        val base=Index(bundled("gift-catalog"),bundled("gift-crafting-catalog"))
        return CruiseCatalogSync.cached(context,KEY)?.let { runCatching{apply(base,it)}.getOrNull() }?:base
    }

    fun refresh(context:Context):String=synchronized(refreshLock) {
        val current=load(context)
        val data=compact(CruiseCatalogSync.read(SOURCE))
        val updated=apply(current,data)
        CruiseCatalogSync.save(context,KEY,data)
        val added=updated.ids.size-current.ids.size
        if(added>0)"新增 $added 件饰品 · 共 ${updated.ids.size} 件" else "已核对 ${updated.ids.size} 件饰品"
    }
}
