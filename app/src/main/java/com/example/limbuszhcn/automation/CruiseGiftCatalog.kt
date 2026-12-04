package com.example.limbuszhcn.automation

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal data class CruiseGift(val id:Int,val name:String,val english:String,val image:String,val keyword:String,val tier:Int)

/** Display metadata only. Runtime selection always uses the current game's own observation list. */
internal object CruiseGiftCatalog {
    const val FILE="observation-catalog.json"
    internal fun isGiftTable(path:String)=Regex("^(?:(?:EN|JP|KR)_)?EGOgift[^/]*\\.json$",RegexOption.IGNORE_CASE)
        .matches(path.substringAfterLast('/'))
    internal fun isMirrorGiftTable(path:String)=Regex("^(?:(?:EN|JP|KR)_)?EGOgift_MirrorDungeon(?:[-_][^/]*)?\\.json$",RegexOption.IGNORE_CASE)
        .matches(path.substringAfterLast('/'))
    internal fun translatedNames(path:String,document:JSONObject):Map<Int,String> {
        if(!isGiftTable(path))return emptyMap()
        val a=document.optJSONArray("dataList")?:return emptyMap()
        require(a.length()<=4000)
        val names=mutableMapOf<Int,String>()
        for(i in 0 until a.length()) {
            val row=a.optJSONObject(i)?:continue
            val name=row.optString("name").replace(Regex("<[^>]*>"),"").trim()
            if(row.optInt("id")>0&&name.length in 1..200&&'\uFFFD' !in name)names[row.getInt("id")]=name
        }
        return names
    }
    fun parse(o:JSONObject):List<CruiseGift> {
        val a=o.getJSONArray("gifts");require(a.length() in 1..2000)
        return (0 until a.length()).map {i->val r=a.getJSONObject(i)
            val id=r.getInt("id");val name=r.getString("name");val image=r.optString("image")
            require(id>0&&name.length in 1..200&&image.length<=180&&image.none{it=='/'||it=='\\'||it.code<32})
            CruiseGift(id,name,r.optString("english"),image,r.optString("keyword","None"),r.optInt("tier"))
        }.also{require(it.map{g->g.id}.distinct().size==it.size)}
    }
    fun load(context:Context,live:JSONObject?,includeUnobserved:Boolean=false):List<CruiseGift> {
        val rows=parse(context.assets.open("automation/gift-catalog.json").bufferedReader().use{JSONObject(it.readText())}).associateBy{it.id}.toMutableMap()
        if(includeUnobserved)parse(context.assets.open("automation/gift-crafting-catalog.json").bufferedReader().use{JSONObject(it.readText())}).forEach{rows.putIfAbsent(it.id,it)}
        val names=mutableMapOf<Int,String>()
        val mirrorNames=mutableMapOf<Int,String>()
        runCatching {
            val cache=context.filesDir.toPath().resolve("translation-cache")
            val repository=com.example.limbuszhcn.update.TranslationRepository(cache)
            val version=repository.cachedVersions().firstOrNull()?:return@runCatching
            val manifest=repository.cachedManifest(version);val root=cache.resolve("patch-cache/$version").toRealPath()
            manifest.entries.filter{isGiftTable(it.targetPath)}.take(80).forEach {entry->
                runCatching {
                    val path=root.resolve(entry.cachePath).toRealPath();require(path.startsWith(root)&&java.nio.file.Files.size(path)<=2*1024*1024)
                    val translated=translatedNames(entry.targetPath,JSONObject(String(java.nio.file.Files.readAllBytes(path),Charsets.UTF_8)))
                    names.putAll(translated)
                    if(isMirrorGiftTable(entry.targetPath))mirrorNames.putAll(translated)
                }
            }
        }
        live?.optJSONArray("gifts")?.let{a->for(i in 0 until minOf(a.length(),2000)) {
            val g=a.optJSONObject(i)?:continue;val id=g.optInt("gift");if(id<=0)continue
            if(id !in rows)rows[id]=CruiseGift(id,names[id]?:"饰品 #$id","","",g.optString("keyword","None"),g.optInt("tier"))
        }}
        // The observation catalog intentionally omits IV/V gifts. Shop settings also need
        // their translated names, without pretending they are observable or inventing tiers.
        if(includeUnobserved)mirrorNames.entries.filter{it.key in 1..99999}.take(2000).forEach{(id,name)->
            if(id !in rows)rows[id]=CruiseGift(id,name,"","","",0)
        }
        return rows.values.map{it.copy(name=names[it.id]?:it.name)}.sortedWith(compareBy<CruiseGift>{it.tier.takeIf{tier->tier in 1..5}?:Int.MAX_VALUE}.thenBy{it.id})
    }
    fun saved(context:Context)=AutomationStore(File(context.filesDir,"automation-runtime")).read(FILE)
    fun capture(previous:JSONObject?,f:CruiseFrame,at:Long):JSONObject? {
        val panel=CruisePlanRunner.data(f,CruiseObservation.PANEL).singleOrNull()?:return null
        val maximum=panel.optInt("maximum");val gifts=panel.optJSONArray("catalog")?:return null
        if(maximum !in 1..16||gifts.length() !in 1..2000||!panel.optBoolean("catalogComplete"))return null
        val rows=JSONArray((0 until gifts.length()).map{gifts.getJSONObject(it)})
        if(previous?.optJSONArray("gifts")?.toString()==rows.toString()&&previous.optInt("maximum")==maximum&&
            previous.optString("session")==f.raw.optJSONObject("inventory")?.optString("session")&&
            previous.optInt("mirrorDungeon",-1)==f.raw.optJSONObject("inventory")?.optInt("mirrorDungeon",-2))return null
        return JSONObject().put("schema",1).put("maximum",maximum).put("gifts",rows).put("capturedAt",at)
            .put("mirrorDungeon",f.raw.optJSONObject("inventory")?.optInt("mirrorDungeon",-1))
            .put("session",f.raw.optJSONObject("inventory")?.optString("session"))
    }
}
