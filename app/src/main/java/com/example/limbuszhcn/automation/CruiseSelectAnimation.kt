package com.example.limbuszhcn.automation

import org.json.JSONObject

/** A player's touch during P readback can start combat without our Start receipt.
 * Hidden controls are only grounds for passive observation, never for crediting a turn. */
internal object CruiseSelectAnimation {
    const val KEY = "manualAnimation"
    private const val MAX_WAIT = 90_000L
    private const val MIN_PAIR = 400L
    private const val MAX_PAIR = 1_600L

    fun defer(s: JSONObject, f: CruiseFrame, now: Long): Boolean {
        if (s.has("pending") || s.has("egoIntent") || s.has(CruiseBattleReceipt.KEY)) return false
        val check = s.optJSONObject(CruiseBattleWait.KEY) ?: return false
        val b = f.raw.optJSONObject("battle") ?: return false
        val raw = f.raw
        val after = check.optLong("after")
        val epoch = raw.optLong("displayEpoch", -1)
        val round = check.optInt("round", -1)
        val controller = check.optInt("controller")
        if (check.opt("start") != false || check.optInt("pid") != f.pid || after <= 0 || now < after ||
            controller == 0 || b.optInt("controllerId") != controller || round < 0 ||
            b.opt("turnKnown") != true || b.optInt("round", -1) != round || b.opt("active") != true ||
            epoch <= 0 || epoch != check.optLong("requestEpoch", -2)) {
            check.remove(KEY)
            return false
        }

        val at = raw.optLong("capturedElapsed")
        val manual = raw.optJSONObject("lastUserInput")?.optLong("at") ?: 0
        val privateDisplay = raw.optBoolean("privateDisplay")
        val draws = raw.optLong("displayFrames")
        val drawnAt = raw.optLong("displayLastFrameElapsed")
        val evidence = check.optJSONObject(KEY)
        fun hold(): Boolean {
            if (now-after >= MAX_WAIT) {
                check.put("limit","manual_animation")
                s.put("status","paused").put("label","战斗画面长时间未恢复，已保留当前选招")
            } else s.put("label","等待当前战斗画面恢复")
            return true
        }

        val live = CruiseFrame.current(raw, now) && f.elapsed >= at && now-at in 0..MAX_PAIR &&
            f.generation >= check.optLong("generation") &&
            manual > after && manual <= at && !raw.optBoolean("touchActive") && !raw.optBoolean("displayTransition") &&
            (raw.optBoolean("focused") || privateDisplay) &&
            (!privateDisplay || draws > 0 && drawnAt > manual && now-drawnAt in 0..MAX_PAIR)
        if (!live) return evidence?.optBoolean("confirmed") == true && hold()

        // A blank capture, a disabled/unlocated Start, or a modal is not animation evidence.
        val hidden = b.opt("selectedAll") == true && b.opt("endEnabled") == true &&
            f.controls.isNotEmpty() && (raw.optJSONArray("controls")?.length() ?: 0) > 0 &&
            CruiseMixedStart.transition(f, controller, round) == "battle_animation"
        fun stamp() = JSONObject().put("at",at).put("generation",f.generation).put("manual",manual)
            .put("draws",draws).put("drawnAt",drawnAt).put("privateDisplay",privateDisplay)
        fun sameInput(sample: JSONObject) = manual == sample.optLong("manual") &&
            privateDisplay == sample.optBoolean("privateDisplay")
        fun later(sample: JSONObject) = f.generation >= sample.optLong("generation") &&
            at-sample.optLong("at") in MIN_PAIR..MAX_PAIR &&
            (!privateDisplay || draws > sample.optLong("draws") && drawnAt > sample.optLong("drawnAt"))

        if (evidence == null) {
            if (!hidden || now-after >= MAX_WAIT) return false
            check.put(KEY,stamp())
            // Wait for a second independent capture before giving this hand the longer deadline.
            return hold()
        }
        if (!evidence.optBoolean("confirmed")) {
            if (!hidden || !sameInput(evidence) || now-evidence.optLong("at") > 2_400 ||
                at-evidence.optLong("at") > MAX_PAIR) {
                check.remove(KEY)
                return false
            }
            if (later(evidence)) evidence.put("confirmed",true)
            return hold()
        }
        if (now-after >= MAX_WAIT) return hold()

        // A brief return of the bar during animation/resume is not a new Start.
        // If it really is selectable again, let the ordinary planner revalidate the hand.
        val start = if (hidden || CruisePopups.present(f) || b.optJSONObject("ego")?.optBoolean("open")==true) null
            else CruiseNavigation.battleControl(f,s.optString("policy","winrate"),true)
        if (start == null) {
            evidence.remove("ready")
            return hold()
        }
        val ready = evidence.optJSONObject("ready")
        if (ready == null || !sameInput(ready) || at-ready.optLong("at") > MAX_PAIR ||
            start.id != ready.optInt("control") || start.path != ready.optString("path")) {
            evidence.put("ready",stamp().put("control",start.id).put("path",start.path))
            return hold()
        }
        if (!later(ready)) return hold()
        check.remove(KEY)
        return false
    }
}
