package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

internal enum class MirrorSystem(val title:String,val keyword:String,val aalc:Int) {
    Any("通用","",-1), Burn("烧伤","Combustion",0), Bleed("流血","Laceration",1),
    Tremor("震颤","Vibration",2), Rupture("破裂","Burst",3), Sinking("沉沦","Sinking",5),
    Poise("呼吸","Breath",4), Charge("充能","Charge",6), Slash("斩击","Slash",7),
    Pierce("突刺","Penetrate",8), Blunt("打击","Hit",9)
}
internal enum class CruiseRoute(val title:String) { Events("事件优先"), Short("少战速通"), Shop("商店优先"), Battle("普通战优先") }
internal enum class FusionPolicy(val title:String) { Off("不合成"), Spare("合成非体系低阶饰品"), System("优先固定配方"), Fixed("仅固定配方"), Aggressive("合成低阶饰品") }
internal data class MirrorStrategy(
    val system:MirrorSystem=MirrorSystem.Any, val route:CruiseRoute=CruiseRoute.Events,
    val buy:Boolean=false, val reserve:Int=100, val spendLimit:Int=1000,
    val maxPurchases:Int=6, val fusion:FusionPolicy=FusionPolicy.Off,
    val maxFusions:Int=3, val protectUpgraded:Boolean=true,
    val protectedGifts:Set<Int> = emptySet(), val preferredGifts:Set<Int> = emptySet(),
    val themeWeights:Map<Int,Int> = emptyMap(),val themeRules:List<CruiseThemeRule> = emptyList(),
    val themeThreshold:Int=0,val themeRefreshLimit:Int=0,
    val floorThemes:Map<String,List<Int>> = emptyMap(), val shop:CruiseShopOptions=CruiseShopOptions(),
    val startBuffs:List<Int> = listOf(100,103,104), val useAvailableSubstitutes:Boolean=false,
    val skipGiftObservation:Boolean=false,
    val observedGifts:List<Int> = emptyList(), val observationBudget:Int=0,
    val convertRemainingPoints:Boolean=false, val manualStartBuffs:Boolean=false,
    val purchasePriority:List<Int> = emptyList(),
    val systems:Set<MirrorSystem> = emptySet(),
    val fusionGoals:List<CruiseFusionGoal> = emptyList(),
    val eventChoices:List<CruisePackEventChoice> = emptyList(),
    val startBuffLevels:Map<Int,Int> = emptyMap(),
    val spendStartStarlight:Boolean = false,
    val preferShop:Boolean=false,
    val guide:MirrorGuide?=null, val guideBattle:CruiseBattleOptions?=null,
    val rabbitReserve:Boolean=false,
    val picks:MirrorPicks=MirrorPicks(),
    val possibilityGifts:List<Int> = emptyList(),
    val fusionStars:Int=0, val fusionTriplesOnly:Boolean=false
) {
    // Legacy Shop meant "one shop, then a low-risk route".
    val travelMode get()=if(route==CruiseRoute.Shop)CruiseRoute.Short else route
    val visitShop get()=preferShop||route==CruiseRoute.Shop
    fun routing(mode:CruiseRoute=travelMode,shop:Boolean=visitShop)=copy(route=mode,preferShop=shop)
    val selectedSystems:Set<MirrorSystem> get()=systems.ifEmpty{setOf(system)}.filterTo(linkedSetOf()){it!=MirrorSystem.Any}
    val hasAdvancedStartBuffs:Boolean get()=startBuffLevels.isNotEmpty()||spendStartStarlight
    fun toggleStartBuff(id:Int)=if(id in startBuffs)copy(startBuffs=startBuffs-id,startBuffLevels=startBuffLevels-id)
        else copy(startBuffs=startBuffs+id)
    fun withStartBuffLevel(id:Int,level:Int):MirrorStrategy {
        require(id in startBuffs && level in 1..3)
        return copy(startBuffLevels=if(level==1)startBuffLevels-id else startBuffLevels+(id to level))
    }
    val keywords:Set<String> get()=selectedSystems.mapTo(linkedSetOf()){it.keyword}
    fun accepts(keyword:String)=keyword in keywords || selectedSystems.isEmpty()&&keyword=="None"
    fun withSystem(value:MirrorSystem):MirrorStrategy {
        val next=if(value==MirrorSystem.Any)emptySet() else selectedSystems.toMutableSet().apply{if(!add(value))remove(value)}
        return copy(system=next.firstOrNull()?:MirrorSystem.Any,systems=next)
    }
    init { require(guide!=null||guideBattle==null)
        require(reserve in 0..100000 && spendLimit in 0..100000 && maxPurchases in 0..30 && maxFusions in 0..20)
        require(protectedGifts.size<=200 && preferredGifts.size<=200 && themeWeights.size<=500 && themeRules.size<=3000)
        require(themeThreshold in -1000000..1000000&&themeRefreshLimit in 0..99)
        require(startBuffs.size<=10&&startBuffs.distinct()==startBuffs&&startBuffs.all{it in 100..109})
        require(startBuffLevels.keys.all{it in startBuffs} && startBuffLevels.values.all{it in 2..3})
        require(fusionStars in 0..1000)
        require(possibilityGifts.size<=200&&possibilityGifts.distinct()==possibilityGifts&&possibilityGifts.all{it>0})
        require(observedGifts.size<=16&&observedGifts.distinct()==observedGifts&&observedGifts.all{it>0})
        require(observationBudget in 0..100000)
        require(purchasePriority.size<=200&&purchasePriority.distinct()==purchasePriority&&purchasePriority.all{it>0})
        require(fusionGoals.size<=20&&fusionGoals.map{it.gift}.distinct().size==fusionGoals.size)
        CruiseFloorThemes.validate(floorThemes); CruisePackEventChoices.validate(eventChoices) }
    fun json()=JSONObject().put("system",system.name).put("route",route.name).put("buy",buy)
        .put("reserve",reserve).put("spendLimit",spendLimit).put("maxPurchases",maxPurchases)
        .put("fusion",fusion.name).put("maxFusions",maxFusions).put("protectUpgraded",protectUpgraded)
        .put("protectedGifts",JSONArray(protectedGifts.sorted())).put("preferredGifts",JSONArray(preferredGifts.sorted()))
        .put("themeWeights",JSONObject().apply {themeWeights.forEach{(k,v)->put(k.toString(),v)}})
        .put("themeRules",JSONArray(themeRules.map{it.json()}))
        .put("themeThreshold",themeThreshold).put("themeRefreshLimit",themeRefreshLimit)
        .put("floorThemes",JSONObject().apply{floorThemes.forEach{(key,ids)->put(key,JSONArray(ids))}})
        .put("shop",shop.json()).put("startBuffs",JSONArray(startBuffs)).put("useAvailableSubstitutes",useAvailableSubstitutes)
        .put("skipGiftObservation",skipGiftObservation)
        .put("observedGifts",JSONArray(observedGifts)).put("observationBudget",observationBudget)
        .put("convertRemainingPoints",convertRemainingPoints).put("manualStartBuffs",manualStartBuffs)
        .put("purchasePriority",JSONArray(purchasePriority)).put("systems",JSONArray(systems.map{it.name}))
        .put("fusionGoals",JSONArray(fusionGoals.map{it.json()}))
        .apply {
            if(fusionStars>0)put("fusionStars",fusionStars)
            if(fusionTriplesOnly)put("fusionTriplesOnly",true)
        if(possibilityGifts.isNotEmpty())put("possibilityGifts",JSONArray(possibilityGifts))
            if(picks!=MirrorPicks())put("picks",picks.json())
            guide?.let{put("guide",it.name)}
            guideBattle?.let{options->
                // A missing smart field identifies a pre-unification export.
                put("guideBattle",options.json().apply{if(!has("smart"))put("smart",options.smart.json())})
            }
            if(guide==MirrorGuide.Rabbit&&rabbitReserve)put("rabbitReserve",true)
            if(preferShop)put("preferShop",true)
            if(eventChoices.isNotEmpty())put("eventChoices",JSONArray(eventChoices.map{it.json()}))
            if(startBuffLevels.isNotEmpty())put("startBuffLevels",JSONObject().apply{startBuffLevels.forEach{(id,level)->put(id.toString(),level)}})
            if(spendStartStarlight)put("spendStartStarlight",true).put("startStarlightUncapped",true)
        }
    fun themeScore(id:Int,labels:List<String>,hard:Boolean)=themeWeights[id]?:CruiseThemeRules.score(themeRules,labels,hard)
    companion object {
        fun fromAalc(team:JSONObject):MirrorStrategy = MirrorStrategy(
            system=MirrorSystem.entries.firstOrNull{it.aalc==team.optInt("team_system",-1)}?:MirrorSystem.Any,
            systems=MirrorSystem.entries.filterTo(linkedSetOf()){it!=MirrorSystem.Any && team.optBoolean("system_${it.name.lowercase()}")},
            buy=!team.optBoolean("do_not_buy"),
            fusion=when {
                team.optBoolean("do_not_fuse") || team.optInt("shop_strategy",0)==0->FusionPolicy.Off
                team.optBoolean("only_system_fuse")->FusionPolicy.Fixed
                team.optBoolean("only_aggressive_fuse") || team.optInt("shop_strategy")==2->FusionPolicy.Aggressive
                team.optBoolean("do_not_system_fuse")->FusionPolicy.Spare
                else->FusionPolicy.System
            },shop=CruiseShopOptions.fromAalc(team),
            skipGiftObservation=team.has("observe_ego_gift")&&!team.optBoolean("observe_ego_gift") ||
                AalcTeamTemplate.desktopObservation(team)
        ).let {base->if(team.optBoolean("use_custom_theme_pack_weight"))team.optJSONObject("custom_theme_pack_weight")?.let{MirrorThemeImport.apply(base,it)}?:base else base}
        fun parse(o:JSONObject?):MirrorStrategy {
            if(o==null)return MirrorStrategy()
            fun ids(k:String)=o.optJSONArray(k)?.let{a->require(a.length()<=200);(0 until a.length()).map{a.getInt(it).also{v->require(v>0)}}.toSet()}.orEmpty()
            val weights=o.optJSONObject("themeWeights")?.let{a->require(a.length()<=500);a.keys().asSequence().associate{k->k.toInt() to a.getInt(k).coerceIn(-1000,1000)}}.orEmpty()
            val themes=CruiseFloorThemes.parse(o.optJSONObject("floorThemes"))
            val picks=MirrorPicks.parse(o.optJSONObject("picks"))
            val floors=MirrorGuide.savedFloors(o.optString("guide"),themes,picks.common,weights)
            return MirrorStrategy(MirrorSystem.valueOf(o.optString("system","Any")),CruiseRoute.valueOf(o.optString("route","Events")),
                o.optBoolean("buy"),o.optInt("reserve",100),o.optInt("spendLimit",1000),o.optInt("maxPurchases",6),
                FusionPolicy.valueOf(o.optString("fusion","Off")),o.optInt("maxFusions",3),o.optBoolean("protectUpgraded",true),ids("protectedGifts"),ids("preferredGifts"),weights,
                o.optJSONArray("themeRules")?.let(CruiseThemeRules::parse).orEmpty(),o.optInt("themeThreshold"),o.optInt("themeRefreshLimit"),
                floors,CruiseShopOptions.parse(o.optJSONObject("shop")),
                o.optJSONArray("startBuffs")?.let{a->require(a.length()<=10);(0 until a.length()).map(a::getInt)}?:listOf(100,103,104),
                o.optBoolean("useAvailableSubstitutes"),o.optBoolean("skipGiftObservation"),
                o.optJSONArray("observedGifts")?.let{a->require(a.length()<=16);(0 until a.length()).map(a::getInt)}.orEmpty(),
                o.optInt("observationBudget"),o.optBoolean("convertRemainingPoints"),o.optBoolean("manualStartBuffs"),
                o.optJSONArray("purchasePriority")?.let{a->require(a.length()<=200);(0 until a.length()).map(a::getInt)}.orEmpty(),
                o.optJSONArray("systems")?.let{a->require(a.length()<=10);(0 until a.length()).map{MirrorSystem.valueOf(a.getString(it))}.toSet()}.orEmpty(),
                o.optJSONArray("fusionGoals")?.let{a->require(a.length()<=20);(0 until a.length()).map{CruiseFusionGoal.parse(a.getJSONObject(it))}}.orEmpty(),
                possibilityGifts=if(!o.has("possibilityGifts")) emptyList() else o.getJSONArray("possibilityGifts").let { a ->
                    require(a.length()<=200)
                    (0 until a.length()).map{i->
                        val id=a.get(i)
                        require((id is Int||id is Long)&&(id as Number).toLong() in 1L..Int.MAX_VALUE.toLong()){"随机饰品编号无效"}
                        (id as Number).toInt()
                    }
                },
                fusionTriplesOnly=o.opt("fusionTriplesOnly")==true,
                fusionStars=if(o.has("fusionStars")) o.getInt("fusionStars") else 0,
                picks=picks,
                preferShop=o.optBoolean("preferShop"),
                guide=if(o.has("guide"))MirrorGuide.valueOf(o.getString("guide")) else null,
                guideBattle=HelmBattle.saved(o.optString("guide"),o.optJSONObject("guideBattle")),
                rabbitReserve=o.optString("guide")==MirrorGuide.Rabbit.name&&o.opt("rabbitReserve")==true,
                eventChoices=CruisePackEventChoices.parse(o.optJSONArray("eventChoices")),
                startBuffLevels=o.optJSONObject("startBuffLevels")?.let { levels ->
                    require(levels.length()<=10)
                    levels.keys().asSequence().associate{ id ->
                        require(id.toInt().toString()==id)
                        id.toInt() to levels.getInt(id)
                    }
                }.orEmpty(),
                // A legacy fixed cap or zero budget did not authorize uncapped spending.
                spendStartStarlight=o.optBoolean("spendStartStarlight")&&o.optBoolean("startStarlightUncapped"))
        }
    }
}

internal fun FusionPolicy.aalcShopStrategy():Int=when(this) {
    FusionPolicy.Off->0
    FusionPolicy.Aggressive->2
    else->1
}
