package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.json.JSONArray

internal data class CruiseBattleOptions(val firstRoundDefense:Boolean=false,val soloDefenseTurns:Int=0,val requireEvade:Boolean=false,
    val egoRules:List<CruiseEgoRule> = emptyList(),val accelerateEgo:Boolean=false,val smart:SmartPolicy=SmartPolicy(),
    val helmMode:HelmMode=HelmMode.Legacy,val adjustedFrom:SmartPolicy?=null) {
    val scope get()=if(helmMode!=HelmMode.Legacy)helmMode
        else if(smart==SmartPolicy()) HelmMode.Follow else HelmMode.Local
    fun inherit(global:SmartPolicy?)=when {
        global==null && helmMode==HelmMode.Follow -> copy(smart=SmartPolicy())
        global==null || scope==HelmMode.Local -> this
        scope==HelmMode.Tune && adjustedFrom!=null -> copy(smart=HelmDefaults.merge(adjustedFrom,smart,global),adjustedFrom=global)
        else -> copy(smart=global,helmMode=HelmMode.Follow,adjustedFrom=null)
    }
    fun freeze()=copy(helmMode=HelmMode.Legacy,adjustedFrom=null)
    init { require((helmMode==HelmMode.Tune)==(adjustedFrom!=null)) }
    fun needsSceneFormat()=smart.needsSceneFormat() || adjustedFrom?.needsSceneFormat()==true
    fun hasSoloUnstable()=egoRules.any{it.soloUnstable} || smart.rules.any{it.soloUnstable} ||
        (smart.floors.values+smart.scenes.values).any{floor->floor.rules.any{it.soloUnstable}}
    init{require(soloDefenseTurns in 0..30&&egoRules.size<=24)}
    val fixedGuard get()=firstRoundDefense||soloDefenseTurns>0
    // Fixed turns are handled once by CruiseDefense, with its run quota.
    // Never restart that quota via the built-in per-fight solo opener.
    fun turnPolicy()=if(!smart.enabled||!fixedGuard)smart else smart.copy(rules=smart.rules.map{
        if(it.family==SmartFamily.Solo)it.copy(threshold=0) else it
    })
    fun json()=JSONObject().put("firstRoundDefense",firstRoundDefense).put("soloDefenseTurns",soloDefenseTurns).put("requireEvade",requireEvade)
        .apply{
            if(smart!=SmartPolicy()) put("smart",smart.json())
            if(helmMode!=HelmMode.Legacy) put("helmMode",helmMode.name)
            adjustedFrom?.let{put("adjustedFrom",it.json())}
        }
        .put("egoRules",JSONArray(egoRules.map{it.json()})).put("accelerateEgo",accelerateEgo)
    companion object {
        fun parse(o:JSONObject?)=if(o==null)CruiseBattleOptions() else CruiseBattleOptions(o.optBoolean("firstRoundDefense"),o.optInt("soloDefenseTurns"),o.optBoolean("requireEvade"),
            o.optJSONArray("egoRules")?.let{a->require(a.length()<=24);(0 until a.length()).map{CruiseEgoRule.parse(a.getJSONObject(it))}}.orEmpty(),o.optBoolean("accelerateEgo"),SmartPolicy.parse(o.optJSONObject("smart")),
            HelmMode.valueOf(o.optString("helmMode","Legacy")),o.optJSONObject("adjustedFrom")?.let(SmartPolicy::parse))
        fun fromAalc(o:JSONObject)=CruiseBattleOptions(o.optBoolean("defense_first_round"),
            if(o.optBoolean("defense_for_solo"))o.optInt("defense_for_solo_turns",5).also{require(it in 1..30)} else 0)
    }
}
