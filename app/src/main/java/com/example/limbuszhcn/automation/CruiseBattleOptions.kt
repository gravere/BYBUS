package com.example.limbuszhcn.automation

import org.json.JSONObject

internal data class CruiseBattleOptions(val firstRoundDefense:Boolean=false,val soloDefenseTurns:Int=0,val requireEvade:Boolean=false) {
    init{require(soloDefenseTurns in 0..30)}
    fun json()=JSONObject().put("firstRoundDefense",firstRoundDefense).put("soloDefenseTurns",soloDefenseTurns).put("requireEvade",requireEvade)
    companion object {
        fun parse(o:JSONObject?)=if(o==null)CruiseBattleOptions() else CruiseBattleOptions(o.optBoolean("firstRoundDefense"),o.optInt("soloDefenseTurns"),o.optBoolean("requireEvade"))
        fun fromAalc(o:JSONObject)=CruiseBattleOptions(o.optBoolean("defense_first_round"),
            if(o.optBoolean("defense_for_solo"))o.optInt("defense_for_solo_turns",5).also{require(it in 1..30)} else 0)
    }
}
