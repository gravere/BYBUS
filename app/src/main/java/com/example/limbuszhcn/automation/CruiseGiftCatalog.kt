package com.example.limbuszhcn.automation

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal data class CruiseGift(
    val id:Int,val name:String,val english:String,val image:String,val keyword:String,val tier:Int,
    val rarity:String="",val aliases:List<String> = emptyList()
) {
    val displayOnly:Boolean get()=rarity=="EX"
    val tierFilterKey:Int get()=if(displayOnly) -1 else tier.takeIf{it in 1..5}?:0
    val tierLabel:String get()=CruiseGiftCatalog.tierLabel(tierFilterKey)
    val materialOnly:Boolean get()=id in CruiseGiftCatalog.fusionMaterialsOnly
}

/** Display metadata only. Runtime selection always uses the current game's own observation list. */
internal object CruiseGiftCatalog {
    const val FILE="observation-catalog.json"
    // Duplicate-gift Vestiges are fusion inputs, not normal rolled or fixed-recipe outputs.
    internal val fusionMaterialsOnly=setOf(9991,9992,9993,9994,9995)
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
    // The crafting catalogue uses display terms, while the game UI expects enum keys.
    // Normalize only known aliases; an unknown keyword is not a random target.
    internal fun fusionKeyword(keyword:String):String=when(keyword) {
        "Burn" -> MirrorSystem.Burn.keyword
        "Bleed" -> MirrorSystem.Bleed.keyword
        "Tremor" -> MirrorSystem.Tremor.keyword
        "Rupture" -> MirrorSystem.Rupture.keyword
        "Poise" -> MirrorSystem.Poise.keyword
        "Pierce" -> MirrorSystem.Pierce.keyword
        "Blunt" -> MirrorSystem.Blunt.keyword
        "Keywordless" -> "None"
        else -> keyword
    }
    internal fun targetFusionGifts(gifts:List<CruiseGift>):List<CruiseGift> {
        val keywords=MirrorSystem.entries.filter{it!=MirrorSystem.Any}.map{it.keyword}.toSet()+"None"
        return catalogueRows(gifts).filter{!it.displayOnly&&!it.materialOnly&&it.tier in 1..5&&it.keyword in keywords}
    }
    internal fun catalogueRows(gifts:List<CruiseGift>)=gifts.map{it.copy(keyword=fusionKeyword(it.keyword))}
    internal fun tierLabel(tier:Int?):String=when(tier) {
        null -> "全部等级"
        -1 -> "EX"
        0 -> "等级未知"
        else -> "${tier} 级"
    }
    internal fun visibleGifts(gifts:List<CruiseGift>,category:String,query:String,tier:Int?):List<CruiseGift> {
        val trimmed=query.trim()
        return gifts.filter{(category.isBlank()||fusionKeyword(it.keyword)==category)&&
            (tier==null||it.tierFilterKey==tier)&&matchesFusionQuery(it,trimmed)}
    }
    internal fun matchesFusionQuery(gift:CruiseGift,query:String):Boolean =
        query.isBlank()||gift.name.contains(query,true)||gift.english.contains(query,true)||
            gift.id.toString().contains(query)||gift.aliases.any{if(it.all(Char::isDigit))it==query else it.contains(query,true)}||
            (gift.id==9070&&"明镜止水".contains(query,true))||
            (query.length>=2 && gift.name.contains('的') && gift.name.replace("的","").contains(query,true))
    fun parse(o:JSONObject):List<CruiseGift> {
        val a=o.getJSONArray("gifts");require(a.length() in 1..2000)
        return (0 until a.length()).map {i->val r=a.getJSONObject(i)
            val id=r.getInt("id");val name=r.getString("name");val image=r.optString("image")
            require(id>0&&name.length in 1..200&&image.length<=180&&image.none{it=='/'||it=='\\'||it.code<32})
            val tier=r.optInt("tier");val rarity=r.optString("rarity")
            require(rarity.isEmpty()||rarity=="EX"&&tier==0)
            val aliases=r.optJSONArray("aliases")?.let{aliases->
                require(aliases.length()<=16)
                (0 until aliases.length()).map{aliases.getString(it).trim()}.also{list->
                    require(list.all{it.length in 1..200&&it.none{ch->ch.code<32||ch=='\uFFFD'}})
                }.distinct().filterNot{it==name}
            }.orEmpty()
            CruiseGift(id,name,r.optString("english"),image,r.optString("keyword","None"),tier,rarity,aliases)
        }.also{require(it.map{g->g.id}.distinct().size==it.size)}
    }
    /** A translated string is a label, not proof of an independently obtainable base gift. */
    fun registry(context:Context):List<CruiseGift> =
        catalogueRows(load(context,saved(context),includeUnobserved=true,registryOnly=true,includeObservedRegistry=true))

    fun load(context:Context,live:JSONObject?,includeUnobserved:Boolean=false,registryOnly:Boolean=false,includeObservedRegistry:Boolean=false):List<CruiseGift> {
        val (observed,crafting)=CruiseGiftIndex.load(context)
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
        return mergeGifts(observed,crafting,live,names,mirrorNames,includeUnobserved,registryOnly,includeObservedRegistry)
    }

    internal fun mergeGifts(
        observed:List<CruiseGift>,crafting:List<CruiseGift>,live:JSONObject?,
        names:Map<Int,String>,mirrorNames:Map<Int,String>,includeUnobserved:Boolean,registryOnly:Boolean,includeObservedRegistry:Boolean=false
    ):List<CruiseGift> {
        val viewOnly=crafting.filter{it.displayOnly}.map{it.id}.toSet()
        // A stale observation snapshot or a translated string cannot make a special gift actionable.
        val rows=observed.filter{it.id !in viewOnly&&!it.displayOnly}.associateBy{it.id}.toMutableMap()
        if(includeUnobserved)crafting.filter{registryOnly||!it.displayOnly}.forEach{rows.putIfAbsent(it.id,it)}
        // The read-only catalogue also includes gifts positively identified by a complete game
        // observation snapshot, even if their tiers/keywords make them ineligible for target fusion.
        if(!registryOnly||includeObservedRegistry)live?.optJSONArray("gifts")?.let{a->for(i in 0 until minOf(a.length(),2000)) {
            val g=a.optJSONObject(i)?:continue;val id=g.optInt("gift");if(id<=0)continue
            if(id !in rows&&id !in viewOnly)rows[id]=CruiseGift(id,names[id]?:"饰品 #$id","","",g.optString("keyword","None"),g.optInt("tier"))
        }}
        // Only catalogue/base IDs and observations are selectable. Localisation files also
        // contain story-only names and +/++ captions for the same inventory item.
        return rows.values.map{
            val name=when {
                it.displayOnly -> mirrorNames[it.id]?:it.name
                includeUnobserved -> mirrorNames[it.id]?:names[it.id]?:it.name
                else -> names[it.id]?:it.name
            }
            // Keep the bundled name searchable when the selected translation has another name.
            val gift=it
            val aliases=buildList {
                addAll(gift.aliases)
                if(gift.name!=name)add(gift.name)
                if(includeUnobserved && !gift.displayOnly)for(level in 1..2) {
                    val labelId=gift.id+10_000*level
                    val label=mirrorNames[labelId]?:names[labelId]?:continue
                    // An offset alone is not an identity match. Only expose exact name variants as search terms.
                    if(label==name+"+".repeat(level) && labelId !in rows) {
                        add(label)
                        add(labelId.toString())
                    }
                }
            }
            gift.copy(name=name,aliases=aliases.distinct())
        }.sortedWith(compareBy<CruiseGift>{it.tier.takeIf{tier->tier in 1..5}?:Int.MAX_VALUE}.thenBy{it.id})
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
