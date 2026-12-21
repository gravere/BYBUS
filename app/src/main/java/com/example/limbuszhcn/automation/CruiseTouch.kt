package com.example.limbuszhcn.automation

import org.json.JSONObject

/** A finger owns a gesture, not the task. Never use a touch to manufacture
 * a checkpoint or to acknowledge an operation already sent to the guest. */
internal object CruiseTouch {
    const val KEY = "touchReadback"
    private val activeStates = setOf("waiting","running","recovering")

    fun released(s: JSONObject, raw: JSONObject?, seen: Long, now: Long): Boolean {
        if (s.optString("status") !in activeStates || raw == null) return false
        val at = raw.optJSONObject("lastUserInput")?.optLong("at") ?: return false
        if (raw.optInt("pid") <= 0 || at !in 1..now || !CruiseResume.manualInput(s,at,seen)) return false
        s.put(KEY, JSONObject().put("pid",raw.getInt("pid")).put("at",at))
            .put("label","正在读取当前画面")
        return true
    }

    /** Receipt handling stays live while the finger is down. Two independently
     * captured frames are required after UP (the UI generation need not change). */
    fun waiting(s: JSONObject, f: CruiseFrame?, now: Long): Boolean {
        val touch = s.optJSONObject(KEY)
        if (s.optString("status") !in activeStates) {
            s.remove(KEY)
            return f?.raw?.optBoolean("touchActive") == true
        }
        if (touch == null) return f?.raw?.optBoolean("touchActive") == true
        if (f == null) return true
        if (touch.optInt("pid") != f.pid) {
            // A different guest requires the regular recovery checks.
            s.remove(KEY)
            if (!s.optBoolean("smartOnly")) CruiseTakeover.request(s,"正在确认游戏进程")
            return true
        }
        val raw = f.raw
        val at = touch.getLong("at")
        val captured = raw.optLong("capturedElapsed", f.elapsed)
        if (captured <= at || now-captured !in 0..2000 || raw.optBoolean("touchActive") ||
            raw.optBoolean("displayTransition") || raw.optBoolean("truncated") ||
            (!raw.optBoolean("focused") && !raw.optBoolean("privateDisplay")) ||
            raw.optJSONObject("lastUserInput")?.optLong("at") != at ||
            !CruiseFrameLoss.rendering(raw,now)) {
            touch.remove("sample")
            return true
        }
        val epoch = raw.optLong("displayEpoch",-1)
        val battle = raw.optJSONObject("battle")
        val controller = battle?.optInt("controllerId")?:0
        val round = battle?.takeIf{it.opt("turnKnown")==true}?.optInt("round",-1)?:-1
        val emptySelection = controller!=0 && round>=0 && battle?.opt("active")==true &&
            battle.opt("selectedAll")==false && battle.opt("endEnabled")==false &&
            battle.optJSONObject("ego")?.optBoolean("open")!=true && !s.has("egoIntent") &&
            f.controls.any{it.role=="battle_winrate" || it.role=="battle_damage"}
        val sample = touch.optLong("sample")
        if (sample == 0L || captured-sample > 2000 || epoch != touch.optLong("epoch") ||
            touch.optString("scene") != f.scene || controller!=touch.optInt("controller") ||
            round!=touch.optInt("round") || emptySelection!=touch.optBoolean("emptySelection")) {
            touch.put("sample",captured).put("epoch",epoch).put("scene",f.scene)
                .put("draws",raw.optLong("displayFrames")).put("controller",controller)
                .put("round",round).put("emptySelection",emptySelection)
            return true
        }
        if (captured <= sample || raw.optBoolean("privateDisplay") &&
            (raw.optLong("displayFrames") <= touch.optLong("draws") ||
                raw.optLong("displayLastFrameElapsed") <= sample)) return true
        // A matching receipt or the normal expiry reconciler still owns this action.
        if (s.has("pending")) return !s.optBoolean("takeoverRequested")
        s.remove(KEY)
        s.put("resumeTouchAt",at).put("touchPid",f.pid)
        val previous = s.optJSONObject("checkpoint")
        if (s.optString("status")=="waiting") return false
        val sameController = battle != null && battle.optInt("controllerId") != 0 &&
            previous?.optInt("pid") == f.pid && previous.opt("battleActive") == true &&
            previous.optInt("battle") == battle.optInt("controllerId")
        // If a real touch interrupted Start, only a positively unready bar
        // in the very same hand can supersede the interrupted request. Never
        // turn it into a delivery, a turn count or a replay of Start.
        val check=s.optJSONObject(CruiseBattleReceipt.KEY)
        if (sameController && check!=null && at>=check.optLong("createdAt")) {
            if (emptySelection && check.optInt("pid")==f.pid && check.optInt("battleController")==controller &&
                check.optInt("battleRound",-1)==round && check.optLong("displayEpoch",-1)==epoch &&
                check.optString("purpose")=="start" && !check.optBoolean("guardStartRetry") &&
                !s.has("unconfirmedInput") && !s.has("battleRejoin")) {
                s.remove(CruiseBattleReceipt.KEY)
            } else if(s.optString("status")=="running") {
                CruiseTakeover.request(s,"核对当前回合进度")
            }
        }
        if (sameController && !s.has(CruiseBattleReceipt.KEY) && s.optString("battlePhase") != "await_transition") {
            // Do not continue a pre-touch drag on a different hand. Preserve the
            // round ledger, delivered Start, and the outcome of any E.G.O intent.
            SmartBattle.clear(s)
            for (key in listOf("defenseWaiting","defenseInput","defenseAimedTargets","defenseTargetSince",
                "defenseReadySince","defenseControlSince","defenseReadSince","roundUnreadSince")) s.remove(key)
            if (battle?.opt("turnKnown") == true && battle.optInt("round") == previous?.optInt("battleRound") &&
                battle.optJSONObject("ego")?.optBoolean("open") != true && !s.has("egoIntent") &&
                f.controls.any { it.role == "battle_winrate" || it.role == "battle_damage" }) {
                s.remove("selected")
                s.remove(CruiseBattleWait.KEY)
                s.put("battlePhase","ready")
            }
        }
        if (previous?.optInt("pid") == f.pid && previous.optString("scene") != f.scene) {
            s.remove("blockedNavigation")
            s.remove("planWait")
        }
        // The result, shop, map and event planners read their own live models.
        // Calling begin() for every UP incorrectly treated a normal outro as
        // reconnecting to an abandoned fight, and restarted transaction timers.
        CruiseMirrorMapRecovery.recheckTouch(s,f,at)
        if (s.optString("status") == "running" && sameController &&
            f.controls.count { CruiseNavigation.battleMenuResume(it.path) } == 1)
            CruiseTakeover.request(s,"正在返回当前战斗")
        else if (s.optString("status") == "running" && !s.optBoolean("smartOnly") &&
            !CruiseEntranceSafety.activeBattle(f) && CruiseEntranceSafety.knownInspection(f) &&
            !CruiseEntranceSafety.protectedSurface(f) && !CruiseShop.present(f) && !CruisePopups.present(f))
            CruiseTakeover.request(s,"正在返回任务位置")
        return false
    }
}
