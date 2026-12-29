package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.json.JSONArray

internal data class CruiseGiftEnhancement(val gift:Int,val level:Int) {
    init {require(gift>0&&level in 1..2)}
    fun json()=JSONObject().put("gift",gift).put("level",level)
}

internal enum class SkillExchange(val title:String) {
    Off("不替换"), OneToThree("一技能换三技能"), TwoToThree("二技能换三技能"),
    OneToTwo("一技能换二技能"), TwoThenOne("全换三技能 · 先二后一"), OneThenTwo("全换三技能 · 先一后二");
    fun priority(from:Int,to:Int):Int = when(this) {
        Off->Int.MAX_VALUE
        OneToThree->if(from==1&&to==3)0 else Int.MAX_VALUE
        TwoToThree->if(from==2&&to==3)0 else Int.MAX_VALUE
        OneToTwo->if(from==1&&to==2)0 else Int.MAX_VALUE
        TwoThenOne->if(to==3&&from in 1..2)2-from else Int.MAX_VALUE
        OneThenTwo->if(to==3&&from in 1..2)from-1 else Int.MAX_VALUE
    }
}

/** These limits share the shop's existing reserve and spending budget. */
internal data class CruiseShopOptions(
    val enhance:Boolean=false, val maxEnhancements:Int=6, val targetLevel:Int=2,
    val sellSpare:Boolean=false, val maxSales:Int=6,
    val refreshLimit:Int=0, val keywordRefreshLimit:Int=0,
    val skillExchange:SkillExchange=SkillExchange.Off, val skillSinnerCount:Int=1, val maxExchanges:Int=3,
    val heal:Boolean=false,
    val enhancements:List<CruiseGiftEnhancement> = emptyList(),
    val onlySelectedEnhancements:Boolean=false,
    val freeRefreshOnly:Boolean=false,
    /** Null retains deployment-order selection; an empty explicit list selects nobody. */
    val skillPersonalities:List<Int>?=null,
    val sellKeywordless:Boolean=false, val sellTierLimit:Int=2,
    val buyFusionMaterials:Boolean=false,
    val skillOverrides:Map<Int,SkillExchange> = emptyMap()
) {
    init {require(sellTierLimit in 2..4)
        require(maxEnhancements in 0..30&&targetLevel in 1..2&&maxSales in 0..30)
        require(refreshLimit in 0..20&&keywordRefreshLimit in 0..20&&skillSinnerCount in listOf(1,3,7,12)&&maxExchanges in 0..30)
        require(skillOverrides.all { (id,rule)->skillPersonalities?.contains(id)==true && rule!=SkillExchange.Off })
        require(enhancements.size<=200&&enhancements.map{it.gift}.distinct().size==enhancements.size)
        skillPersonalities?.let { ids->require(ids.size<=12&&ids.distinct()==ids&&
            ids.all{CruiseSinners.index(it)!=null&&it%100 in 1..99}) {"技能替换人格无效"} }}
    fun exchangeFor(id:Int)=skillOverrides[id]?:skillExchange
    fun enhancementTarget(gift:Int):Int=enhancements.firstOrNull{it.gift==gift}?.level
        ?:if(onlySelectedEnhancements)0 else targetLevel
    fun customSale()=sellKeywordless||sellTierLimit!=2
    fun usesSpecificRules()=buyFusionMaterials||customSale()||enhancements.isNotEmpty()||onlySelectedEnhancements||freeRefreshOnly||skillPersonalities!=null
    fun json()=JSONObject().put("enhance",enhance).put("maxEnhancements",maxEnhancements).put("targetLevel",targetLevel)
        .put("sellSpare",sellSpare).put("maxSales",maxSales).put("refreshLimit",refreshLimit)
        .put("keywordRefreshLimit",keywordRefreshLimit).put("skillExchange",skillExchange.name)
        .put("skillSinnerCount",skillSinnerCount).put("maxExchanges",maxExchanges).put("heal",heal)
        .put("enhancements",JSONArray(enhancements.map{it.json()}))
        .put("onlySelectedEnhancements",onlySelectedEnhancements).put("freeRefreshOnly",freeRefreshOnly)
        .apply {
            if(skillOverrides.isNotEmpty())put("skillOverrides",JSONObject().apply {
                skillOverrides.toSortedMap().forEach { (id,mode)->put(id.toString(),mode.name) }
            })
            skillPersonalities?.let{put("skillPersonalities",JSONArray(it))}
            if(sellKeywordless)put("sellKeywordless",true)
            if(sellTierLimit!=2)put("sellTierLimit",sellTierLimit)
            if(buyFusionMaterials)put("buyFusionMaterials",true)
        }
    companion object {
        fun parse(o:JSONObject?)=if(o==null)CruiseShopOptions() else CruiseShopOptions(
            o.optBoolean("enhance"),o.optInt("maxEnhancements",6),o.optInt("targetLevel",2),o.optBoolean("sellSpare"),
            o.optInt("maxSales",6),o.optInt("refreshLimit"),o.optInt("keywordRefreshLimit"),
            SkillExchange.valueOf(o.optString("skillExchange","Off")),o.optInt("skillSinnerCount",1),o.optInt("maxExchanges",3),o.optBoolean("heal"),
            o.optJSONArray("enhancements")?.let{a->require(a.length()<=200);(0 until a.length()).map{val r=a.getJSONObject(it);CruiseGiftEnhancement(r.getInt("gift"),r.getInt("level"))}}.orEmpty(),
            o.optBoolean("onlySelectedEnhancements"),o.optBoolean("freeRefreshOnly"),
            if(o.has("skillPersonalities"))o.getJSONArray("skillPersonalities").let{a->
                require(a.length()<=12);(0 until a.length()).map{a.getInt(it)}}else null,
            o.opt("sellKeywordless")==true,if(o.has("sellTierLimit"))o.getInt("sellTierLimit") else 2,
            o.opt("buyFusionMaterials")==true,
            if(!o.has("skillOverrides"))emptyMap() else o.getJSONObject("skillOverrides").let { overrides->
                require(overrides.length()<=12)
                overrides.keys().asSequence().associate { key->
                    val id=key.toInt();require(id.toString()==key)
                    id to SkillExchange.valueOf(overrides.getString(key))
                }
            })
        fun fromAalc(o:JSONObject)=CruiseShopOptions(
            enhance=o.has("do_not_enhance")&&!o.optBoolean("do_not_enhance"),
            sellSpare=o.has("do_not_sell")&&!o.optBoolean("do_not_sell"),
            refreshLimit=o.optInt("max_normal_refresh").coerceIn(0,20),
            keywordRefreshLimit=o.optInt("max_keyword_refresh").coerceIn(0,20),
            skillExchange=if(o.optBoolean("skill_replacement"))SkillExchange.entries.getOrNull(o.optInt("skill_replacement_mode")+1)?:SkillExchange.Off else SkillExchange.Off,
            skillSinnerCount=listOf(1,3,7,12).getOrElse(o.optInt("skill_replacement_select")){12},
            heal=o.has("do_not_heal")&&!o.optBoolean("do_not_heal"))
    }
}
