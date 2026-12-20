package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Time the *game* has had to respond to an already delivered action. A polling
 * heartbeat or one capture after a frozen display is not sustained failure. */
internal object CruiseBattleWait {
    const val KEY = "battleResponse"
    private const val MAX_WAIT = 35_000L
    private const val MAX_SAMPLE_GAP = 1_600L // two normal 750 ms capture periods plus jitter

    fun delivered(state: JSONObject, pending: JSONObject, receipt: JSONObject) {
        val sent = pending.optLong("createdAt")
        state.remove(KEY)
        if (pending.optInt("pid") <= 0 || !pending.has("generation")) return
        state.put(KEY, JSONObject().put("pid", pending.getInt("pid"))
            .put("generation", pending.getLong("generation")).put("since", sent)
            .put("after", maxOf(sent, receipt.optLong("at")))
            .put("requestEpoch", pending.optLong("displayEpoch", -1))
            .put("requestWave", pending.opt("battleWave"))
            .put("controller", pending.optInt("battleController"))
            .put("round", pending.optInt("battleRound", -1))
            .put("start", pending.optString("purpose") == "start")
            .put("guardStart",pending.has("guardChain")||pending.has("selectionChain"))
            .put("mixedStart",pending.has("selectionChain")))
        if(pending.optString("purpose")=="start"&&(pending.has("guardChain")||pending.has("selectionChain"))&&
            !pending.optBoolean("guardStartRetry")){
            val linked=JSONObject()
            for(k in listOf("pid","createdAt","battleController","battleRound","displayEpoch","control","path","guardChain","selectionChain"))
                if(pending.has(k))linked.put(k,pending.opt(k))
            state.getJSONObject(KEY).put("linkedStart",linked)
        }
    }

    fun nextRound(state: JSONObject, frame: CruiseFrame, afterStart: Boolean = true): Boolean {
        val check = state.optJSONObject(KEY) ?: return false
        val battle = frame.raw.optJSONObject("battle") ?: return false
        return check.optBoolean("start") == afterStart && check.optInt("pid") == frame.pid &&
            check.optInt("controller") != 0 && check.optInt("controller") == battle.optInt("controllerId") &&
            battle.optBoolean("turnKnown") && check.optInt("round") >= 0 &&
            battle.optInt("round") > check.optInt("round") && frame.generation > check.optLong("generation") &&
            frame.raw.optLong("capturedElapsed", frame.elapsed) > check.optLong("after")
    }

    /** One unbound operation bar during a rebuild cannot prove an animation.
     * A real round change or two different captures with the bar gone can. */
    fun transitioned(state: JSONObject, frame: CruiseFrame, changed: Boolean): Boolean {
        if(nextRound(state,frame))return true
        val check=state.optJSONObject(KEY) ?: return changed
        val battle=frame.raw.optJSONObject("battle")
        // Old guests did not report which controls could be read.
        // A proven full guard hand also needs two observations if one
        // snapshot loses the operation-bar field during the transition.
        if(battle==null){check.remove("closedGeneration");return !check.optBoolean("mixedStart")&&changed}
        if(!battle.has("barRead")&&!check.optBoolean("guardStart"))return changed
        if(!changed || check.optInt("pid")!=frame.pid || frame.raw.optBoolean("displayTransition") ||
            frame.raw.optBoolean("truncated") || (battle.optBoolean("active") &&
                check.optInt("controller")!=0 && check.optInt("controller")!=battle.optInt("controllerId"))) {
            check.remove("closedGeneration")
            return false
        }
        // Losing selected/end flags or disabled controls is not acceptance.
        if(check.optBoolean("mixedStart")&&CruiseMixedStart.transition(frame,check.optInt("controller"),check.optInt("round"))==null){
            check.remove("closedGeneration");return false
        }
        val captured=frame.raw.optLong("capturedElapsed",frame.elapsed)
        if(frame.generation<=check.optLong("generation") || captured<=check.optLong("after"))return false
        val sameClosedDisplay=check.optLong("closedEpoch")==frame.raw.optLong("displayEpoch")
        if(check.optBoolean("mixedStart")&&frame.raw.optBoolean("privateDisplay")&&
            (frame.raw.optLong("displayFrames")<=(if(sameClosedDisplay)check.optLong("closedDraws") else 0L)||
                frame.raw.optLong("displayLastFrameElapsed")<=maxOf(check.optLong("after"),
                    if(sameClosedDisplay)check.optLong("closedAt") else 0L)))return false
        if(!check.has("closedGeneration")||!sameClosedDisplay||
            check.optBoolean("mixedStart")&&captured-check.optLong("closedAt")>MAX_SAMPLE_GAP){
            check.put("closedGeneration",frame.generation).put("closedAt",captured)
                .put("closedEpoch",frame.raw.optLong("displayEpoch"))
                .put("closedDraws",frame.raw.optLong("displayFrames"))
            return false
        }
        return frame.generation>check.optLong("closedGeneration") && captured>check.optLong("closedAt")&&
            (!check.optBoolean("mixedStart")||captured-check.optLong("closedAt")>=500)
    }

    fun expired(state: JSONObject, frame: CruiseFrame, now: Long, budget: Long): Boolean {
        val since = state.optLong("phaseSince", now)
        val wall = CruiseWaitClock.elapsed(state, since, now)
        val check = state.optJSONObject(KEY) ?: return wall > budget // sessions saved by an older build
        if (wall > MAX_WAIT) {
            check.put("limit", "stalled")
            return true
        }
        if (check.optInt("pid") != frame.pid || frame.generation <= check.optLong("generation")) return false
        val battle=frame.raw.optJSONObject("battle")
        if(check.optInt("controller")!=0 && (battle==null || !battle.optBoolean("active") ||
            check.optInt("controller")!=battle.optInt("controllerId") ||
            check.optInt("round",-1)>=0 && (!battle.optBoolean("turnKnown") ||
                battle.optInt("round",-1)!=check.optInt("round"))))return false
        val at = frame.raw.optLong("capturedElapsed", frame.elapsed)
        val old = maxOf(since, check.optLong("after"), check.optLong("sample"))
        if (at <= old || at > now || frame.raw.optBoolean("truncated")) return false
        if (frame.raw.optBoolean("displayTransition")) return false
        // Each new ImageReader starts counting from zero. Its elapsed timestamps,
        // unlike the draw counter, remain comparable with the previous display.
        val epoch = frame.raw.optLong("displayEpoch")
        val sameDisplay = check.optLong("epoch") == epoch
        val draws = frame.raw.optLong("displayFrames")
        if (frame.raw.optBoolean("privateDisplay") && (draws <= 0 || (sameDisplay && draws <= check.optLong("draws")) ||
                frame.raw.optLong("displayLastFrameElapsed") <= old)) return false
        val continuous = check.optLong("since") == since && sameDisplay
        if (!continuous) {
            check.remove("limit")
            check.remove("samples")
            check.remove("maxGapMs")
        }
        val span = if (continuous) CruiseWaitClock.elapsed(state, old, at) else 0L
        val prior = if (continuous) check.optLong("observedMs") else 0L
        val credit = if (continuous && span <= MAX_SAMPLE_GAP) span else 0L
        check.put("generation", frame.generation).put("sample", at).put("since", since)
            .put("epoch", epoch).put("draws", draws)
            .put("observedMs", prior + credit).put("samples", check.optInt("samples") + 1)
            .put("maxGapMs", maxOf(span, check.optLong("maxGapMs")))
        if (prior + credit <= budget) return false
        check.put("limit", "unchanged")
        return true
    }
}
