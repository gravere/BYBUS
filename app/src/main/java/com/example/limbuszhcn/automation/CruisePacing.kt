package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Input delivery is followed by a newer game observation and the normal outcome checks. */
internal object CruisePacing {
    // The scene/choice signature is checked by each caller. A second, live
    // observation of the same controls is stronger evidence than a sleep.
    fun settled(frame:CruiseFrame,firstGeneration:Long,since:Long,now:Long):Boolean {
        if(now<since)return false
        if(now-since>=1200)return true // legacy frames still use the caller's change checks
        return firstGeneration>0 && frame.generation>firstGeneration && frame.controls.isNotEmpty() &&
            frame.raw.optLong("capturedElapsed") in (since+1)..now &&
            frame.raw.optInt("pid")==frame.pid && frame.raw.optLong("generation")==frame.generation &&
            !frame.raw.optBoolean("displayTransition") && !frame.raw.optBoolean("touchActive") &&
            CruiseFrame.current(frame.raw,now)
    }

    fun fresh(state:JSONObject,frame:CruiseFrame):Boolean {
        val input=state.optJSONObject("lastInput")?:return true
        if(input.optInt("pid",frame.pid)!=frame.pid ||
            input.optLong("epoch")!=state.optLong("inputEpochStartedAt",state.optLong("startedElapsed")))return true
        // A retryable rejection may itself come from a newer hit-test than
        // the planner saw. Do not replan against the same pre-rejection hand.
        if(!input.optBoolean("delivered") && !(input.opt("attempted")==false &&
            (state.has("mirrorRejected")||input.optString("purpose") in setOf("battle_smart","select","start","plan_battle_entry"))))return true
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
