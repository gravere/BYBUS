package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Input delivery is followed by a newer game observation and the normal outcome checks. */
internal object CruisePacing {
    fun fresh(state:JSONObject,frame:CruiseFrame):Boolean {
        val input=state.optJSONObject("lastInput")?:return true
        if(input.optInt("pid",frame.pid)!=frame.pid ||
            input.optLong("epoch")!=state.optLong("inputEpochStartedAt",state.optLong("startedElapsed")))return true
        // A retryable rejection may itself come from a newer hit-test than
        // the planner saw. Do not replan against the same pre-rejection hand.
        if(!input.optBoolean("delivered") && !(input.opt("attempted")==false &&
            input.optString("purpose") in setOf("battle_smart","select","start","plan_battle_entry")))return true
        return (!input.has("generation") || frame.generation>input.optLong("generation")) &&
            frame.raw.optLong("capturedElapsed",frame.elapsed)>input.optLong("at")
    }
    fun interval(state:JSONObject,now:Long):Long {
        if(state.optString("status") !in setOf("running","recovering"))return 650
        val pending=state.optJSONObject("pending")
        val last=state.optJSONObject("lastInput")
        // Poll receipts promptly without increasing Unity's expensive capture cadence.
        return if(pending!=null || last!=null&&now-last.optLong("at") in 0..3000)150 else 400
    }
}
