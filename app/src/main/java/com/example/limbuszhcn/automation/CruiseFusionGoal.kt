package com.example.limbuszhcn.automation

import org.json.JSONObject

/** A random target is a bounded attempt, never a promised fixed recipe or success rate. */
internal data class CruiseFusionGoal(val gift:Int,val tier:Int,val keyword:String,val attempts:Int=2) {
    init {require(gift>0&&tier in 1..5&&attempts in 1..20)
        require(keyword in MirrorSystem.entries.map{it.keyword}.filter{it.isNotBlank()}+"None")}
    fun json()=JSONObject().put("gift",gift).put("tier",tier).put("keyword",keyword).put("attempts",attempts)
    companion object {fun parse(o:JSONObject)=CruiseFusionGoal(o.getInt("gift"),o.getInt("tier"),o.getString("keyword"),o.optInt("attempts",2))}
}
