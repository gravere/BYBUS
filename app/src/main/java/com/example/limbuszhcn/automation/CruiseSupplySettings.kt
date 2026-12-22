package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Limits belong to the whole cruise, not to each refill attempt or dungeon round. */
internal data class CruiseSupplySettings(val boxes:Boolean=false,val boxLimit:Int=1,
    val lunacy:Boolean=false,val refillLimit:Int=1,val boxesFirst:Boolean=true,val levelModules:Boolean=false) {
    init {require(boxLimit in 0..10000&&refillLimit in 0..10000)}
    fun json()=JSONObject().put("boxes",boxes).put("boxLimit",boxLimit).put("lunacy",lunacy)
        .put("refillLimit",refillLimit).put("boxesFirst",boxesFirst).apply { if(levelModules)put("levelModules",true) }
    fun boxAvailable(used:Int)=boxes&&(boxLimit==0||used<boxLimit)
    fun refillAvailable(used:Int)=lunacy&&(refillLimit==0||used<refillLimit)
    companion object {
        fun parse(o:JSONObject?)=if(o==null)CruiseSupplySettings()else CruiseSupplySettings(
            o.optBoolean("boxes"),o.optInt("boxLimit",1),o.optBoolean("lunacy"),o.optInt("refillLimit",1),o.optBoolean("boxesFirst",true),o.opt("levelModules")==true)
    }
}
