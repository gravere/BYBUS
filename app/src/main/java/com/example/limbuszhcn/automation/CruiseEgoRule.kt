package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

internal enum class CruiseEgoEncounter(val title:String) { Any("所有战斗"), Normal("普通战斗"), Focused("集中战斗") }
internal enum class CruiseEgoMode(val title:String) { Awakening("觉醒"), StableOverclock("稳定超频") }

internal enum class CruiseEgoShortage(val title:String) {
    Skip("跳过本回合"), Retry("资源足够后补放"), Awakening("改用觉醒"), SafeAwakening("缺资源或有友伤时用觉醒")
}

/** IDs bind rules to the requested personality and equipped E.G.O, not a translated label. */
internal data class CruiseEgoRule(
    val identity:Int, val ego:Int,
    val themes:Set<Int> = emptySet(), val encounter:CruiseEgoEncounter=CruiseEgoEncounter.Any,
    val fromTurn:Int=1, val toTurn:Int=1, val maxUses:Int=1,
    val minSanityAfter:Int=0, val mode:CruiseEgoMode=CruiseEgoMode.Awakening,
    val allowFriendlyFire:Boolean=false, val ignoreSanityThreshold:Boolean=false,
    val allowUnstableOverclock:Boolean=false, val shortage:CruiseEgoShortage=CruiseEgoShortage.Skip,
    val soloOnly:Boolean=false, val soloUnstable:Boolean=false
) {
    init {
        require(!soloUnstable || mode==CruiseEgoMode.StableOverclock && !allowUnstableOverclock)
        require(!soloOnly||((ego==20211&&identity==10212||identity==10415&&soloUnstable)&&mode==CruiseEgoMode.StableOverclock&&
            !allowFriendlyFire&&!allowUnstableOverclock&&!ignoreSanityThreshold&&minSanityAfter>=0&&shortage==CruiseEgoShortage.Skip))
        require(CruiseSinners.index(identity)!=null&&identity%100 in 1..99)
        require(ego in 20000..29999&&ego/100%100==identity/100%100){"E.G.O 与人格不属于同一罪人"}
        require(themes.size<=200&&themes.all{it>0})
        require(fromTurn in 1..99&&toTurn in fromTurn..99&&maxUses in 1..30&&minSanityAfter in -45..45)
    }
    fun json()=JSONObject().put("identity",identity).put("ego",ego).put("themes",JSONArray(themes.sorted()))
        .put("encounter",encounter.name).put("fromTurn",fromTurn).put("toTurn",toTurn).put("maxUses",maxUses)
        .put("minSanityAfter",minSanityAfter).put("mode",mode.name).put("allowFriendlyFire",allowFriendlyFire).apply{if(ignoreSanityThreshold)put("ignoreSanityThreshold",true)}
        .apply {
            if(soloOnly)put("soloOnly",true)
            if(soloUnstable)put("soloUnstable",true)
            if(allowUnstableOverclock)put("allowUnstableOverclock",true)
            if(shortage!=CruiseEgoShortage.Skip)put("shortage",shortage.name)
        }
    fun inWindow(round:Int,deferred:Boolean)=round in fromTurn..toTurn ||
        (deferred&&shortage==CruiseEgoShortage.Retry&&round>toTurn)
    fun matches(round:Int,theme:Int?,focused:Boolean?,deferred:Boolean=false)=inWindow(round,deferred)&&
        (themes.isEmpty()||theme in themes)&&when(encounter){
            CruiseEgoEncounter.Any->true;CruiseEgoEncounter.Normal->focused==false;CruiseEgoEncounter.Focused->focused==true}
    companion object {
        fun parse(o:JSONObject)=CruiseEgoRule(o.getInt("identity"),o.getInt("ego"),
            o.optJSONArray("themes")?.let{a->require(a.length()<=200);(0 until a.length()).map(a::getInt).toSet()}.orEmpty(),
            CruiseEgoEncounter.valueOf(o.optString("encounter","Any")),o.optInt("fromTurn",1),o.optInt("toTurn",1),
            o.optInt("maxUses",1),o.optInt("minSanityAfter"),CruiseEgoMode.valueOf(o.optString("mode","Awakening")),o.optBoolean("allowFriendlyFire"),o.optBoolean("ignoreSanityThreshold"),
            o.optBoolean("allowUnstableOverclock"),CruiseEgoShortage.valueOf(o.optString("shortage","Skip")),o.optBoolean("soloOnly"),o.opt("soloUnstable")==true)
    }
}
