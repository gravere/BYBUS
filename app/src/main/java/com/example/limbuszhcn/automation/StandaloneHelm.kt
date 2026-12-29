package com.example.limbuszhcn.automation

import org.json.JSONObject

/** The floating Helm owns a stream of battles, never a route, entry or result button. */
internal object StandaloneHelm {
    private const val SAMPLE = "helmNextBattle"

    private fun standalone(s: JSONObject) = s.opt("smartOnly") == true && !s.has("plan")

    /** Called before a new checkpoint can overwrite the old controller or settle its Start.
     * A new controller may appear without any observed result during a display handoff. */
    fun hold(s: JSONObject, f: CruiseFrame, now: Long): Boolean {
        if (!standalone(s)) return false
        val status = s.optString("status")
        if (status != "running" && status != "recovering" || s.has("pending") || s.has(CruiseTouch.KEY)) {
            s.remove(SAMPLE)
            return true
        }
        val raw = f.raw
        val captured = raw.optLong("capturedElapsed", f.elapsed)
        if (raw.optBoolean("touchActive") || raw.optBoolean("truncated") || raw.optBoolean("displayTransition") ||
            !CruiseFrameLoss.playable(raw) || now - captured !in 0..2000 ||
            !CruiseFrameLoss.rendering(raw, now)) {
            s.remove(SAMPLE)
            return true
        }
        if (!SmartBattle.isBattle(f)) {
            s.remove(SAMPLE)
            if (CruiseResume.battleRecoveryPending(s) && CruisePopups.present(f)) return false
            SmartBattle.standby(s, f, now)
            return true
        }
        s.remove("smartAbsent")
        if (CruiseBattle.outro(f) != null) {
            s.remove(SAMPLE)
            return status == "recovering"
        }
        val previous = s.optJSONObject("battleRejoin") ?: s.optJSONObject("battleNetworkInterrupted")
            ?: s.optJSONObject("checkpoint")
        val battle = raw.optJSONObject("battle") ?: return false
        val controller = battle.optInt("controllerId")
        if (controller == 0 && battle.optInt("egoAnimation") != 0) {
            s.remove(SAMPLE)
            return status == "recovering"
        }
        if (previous == null || previous.optInt("battle") == 0 || previous.optInt("pid") <= 0 ||
            (previous.optInt("pid") == f.pid && previous.optInt("battle") == controller) ||
            CruisePopups.present(f)) {
            s.remove(SAMPLE)
            return false
        }
        // Never use a camera cut, the old outro, or a single early snapshot as a fresh hand.
        s.put("label", "正在核对下一场战斗")
        val round = battle.optInt("round", -1)
        val description = CruiseBattle.descriptionControl(f)
        val selector = CruiseNavigation.battleControl(f, s.optString("policy", "winrate"), false)
        val manual = raw.optJSONObject("lastUserInput")?.optLong("at") ?: 0L
        if (controller == 0 || f.pid <= 0 || battle.opt("active") != true || battle.optInt("egoAnimation") != 0 ||
            battle.optJSONObject("ego")?.optBoolean("open") == true ||
            captured <= manual || previous.optInt("pid") == f.pid && captured <= previous.optLong("capturedAt") ||
            (description == null && (selector == null || battle.opt("turnKnown") != true || round < 0))) {
            s.remove(SAMPLE)
            return true
        }
        val key = "${f.pid}/$controller/$round/${raw.optLong("displayEpoch")}/$manual/${(description ?: selector)?.id}"
        val sample = s.optJSONObject(SAMPLE)
        val draws = raw.optLong("displayFrames")
        if (sample == null || sample.optString("key") != key || captured - sample.optLong("at") !in 0..2000) {
            s.put(SAMPLE, JSONObject().put("key", key).put("at", captured).put("draws", draws))
            return true
        }
        if (captured <= sample.optLong("at") || raw.optBoolean("privateDisplay") &&
            (draws <= sample.optLong("draws") || raw.optLong("displayLastFrameElapsed") <= sample.optLong("at")))
            return true
        // No synthetic success, turn credit or old action is carried to the new battle.
        retire(s)
        s.put("checkpoint", f.checkpoint()).put("status", "running").put("label", "正在读取当前战斗")
        return true
    }

    fun retire(s: JSONObject) {
        if (!standalone(s)) return
        SmartBattle.finished(s)
        HelmRecognition.retire(s)
        CruiseReopenedHand.forgetOldHand(s)
        for (key in listOf(SAMPLE, "checkpoint", "battleNetworkInterrupted", "takeoverRequested",
            "unconfirmedInput", "resumeNavigation", "recoveryFrom", "lastInput", "blockedNavigation",
            "seenBattle", "outroSent", "descriptionSignature", "descriptionSent", "unknownBattlePopup",
            "unknownBattlePopupAt", "phaseSince", "roundUnreadSince", "battleInputRetry", "battleResponse",
            "defenseRunScope", "soloDefenseUsed", "defenseStarted", "defenseInput", "defenseWaitingAt",
            "defenseAim", "defenseControlSince", "defenseReadSince", "egoIntent", "egoLedger", "egoTimeout", "boughTurn", "boughFreePick", HelmBough.INTENT,
            "floorReadAt", "smartAbsent", "smartBetweenBattles", CruiseBattleReceipt.KEY)) s.remove(key)
    }
}
