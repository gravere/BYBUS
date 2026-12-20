package com.example.limbuszhcn.automation

import org.json.JSONObject

/**
 * An explicit Continue on an already reopened mirror hand may start a fresh
 * selection. A floor/theme tuple alone is not a battle ID. Never carry a card,
 * input receipt, turn credit or purchase from one controller to the next.
 */
internal object CruiseReopenedHand {
    private const val KEY = "manualHandReview"
    private val journals = listOf("pending", "unconfirmedInput", "planTransaction", "expectedBattleEntry",
        "existingMirrorTx", "shopTransaction", "mirrorRewardTx", "mirrorEarlyExit", "supplyTransaction",
        "observationTx", "startBuffConfirm", "themeRefreshTx", CruisePackObservation.KEY,
        "egoIntent", "defenseStarted", "defenseInput", CruiseBattleReceipt.KEY, CruiseMirrorMapRecovery.SCOPE)

    private fun candidate(s: JSONObject, a: JSONObject, f: CruiseFrame): Boolean {
        val old = a.optInt("pid")
        val b = f.raw.optJSONObject("battle") ?: return false
        val save = f.models("Cruise.MirrorSave").singleOrNull() ?: return false
        val hand = s.optJSONObject("smartHand") ?: return false
        val receipt = s.optJSONObject("lastInput") ?: return false
        val plan = s.optJSONObject("plan") ?: return false
        val step = plan.optJSONArray("steps")?.optJSONObject(s.optInt("planStep")) ?: return false
        val wait = s.optJSONObject(CruiseBattleWait.KEY)
        return old > 0 && f.pid > 0 && old != f.pid && a.optInt("battle") != 0 &&
            a.opt("battleActive") == true && a.optInt("battleRound") == 1 &&
            !a.has("uncertain") && !a.has("startCheck") && journals.none(s::has) &&
            step.optString("job") == "Mirror" && s.optBoolean("seenBattle") && !s.optBoolean("smartOnly") &&
            a.optInt("mirrorDungeon") > 0 && a.optInt("mirrorDungeon") == save.optInt("dungeon") &&
            a.optString("mirrorRun") == CruiseNavigation.mirrorRun(save) &&
            a.optInt("step") == s.optInt("planStep") && a.optInt("completed") == s.optInt("completedInStep") &&
            receipt.optInt("pid") == old && receipt.optString("purpose") == "battle_smart" &&
            receipt.opt("attempted") == false && receipt.opt("delivered") == false &&
            (wait == null || wait.opt("start") == false && wait.optInt("pid") == old &&
                wait.optInt("controller") == a.optInt("battle") && wait.optInt("round") == 1) &&
            hand.optString("scope") == "$old/${a.optInt("battle")}/1" && hand.opt("focused") == false &&
            f.raw.opt("focused") == true && !f.raw.optBoolean("privateDisplay") &&
            b.opt("active") == true && b.optInt("controllerId") != 0 && b.optInt("liveControllers") == 1 &&
            b.opt("turnKnown") == true && b.optInt("round") == 1 && b.opt("selectedAll") == false &&
            b.opt("endEnabled") == true && b.optInt("slotCount") in 1..12 &&
            b.optInt("slotCount") == hand.optJSONArray("links")?.length() &&
            f.controls.none { it.path.contains("OptionPopUp", true) }
    }

    fun arm(s: JSONObject, a: JSONObject, f: CruiseFrame, direct: Boolean) {
        a.remove(KEY)
        if (direct && candidate(s,a,f)) {
            val b = f.raw.getJSONObject("battle")
            a.put(KEY, JSONObject().put("pid", f.pid).put("controller", b.getInt("controllerId"))
                .put("epoch", f.raw.optLong("displayEpoch",-1)))
        }
    }

    fun armed(s: JSONObject, a: JSONObject, f: CruiseFrame): Boolean {
        val mark = a.optJSONObject(KEY) ?: return false
        return f.pid == mark.optInt("pid") && mark.optLong("epoch",-1) >= 0 &&
            f.raw.optLong("displayEpoch",-2) == mark.optLong("epoch") &&
            f.raw.optJSONObject("battle")?.optInt("controllerId") == mark.optInt("controller") && candidate(s,a,f)
    }

    // Order can change at equal speed. Match the actual deployed units and
    // actions independent of X, then require two stable new layouts.
    fun freshRoster(s: JSONObject, b: JSONObject): String? {
        if (b.opt("tactics") != true || b.opt("focused") != false || b.opt("defenseComplete") != true) return null
        val links = s.optJSONObject("smartHand")?.optJSONArray("links") ?: return null
        val slots = b.optJSONArray("defenseSlots") ?: return null
        if (links.length() != slots.length() || slots.length() != b.optInt("slotCount")) return null
        val expected = mutableMapOf<Int,Pair<Int,Int>>()
        for (i in 0 until links.length()) {
            val row = links.optJSONObject(i) ?: return null
            val action = row.optInt("action")
            val identity = row.optInt("identity")
            val unit = row.optInt("unit")
            if (action == 0 || unit == 0 || identity <= 0 || expected.put(action,identity to unit) != null) return null
        }
        val order = mutableListOf<Int>()
        for (i in 0 until slots.length()) {
            val row = slots.optJSONObject(i) ?: return null
            val action = row.optInt("action")
            if (expected.remove(action) != (row.optInt("identity") to row.optInt("unit")) ||
                row.opt("picked") != 0 || row.opt("selectedDefense") != false || row.opt("equipped") != false ||
                row.optInt("targetAction",-1) != 0 || row.optInt("portrait") == 0 ||
                row.optBoolean("unableToAct") || (row.optJSONArray("hand")?.length() ?: 0) < 1) return null
            order.add(action)
        }
        return order.joinToString(",")
    }

    fun forgetOldHand(s: JSONObject) {
        SmartBattle.clear(s)
        for (key in listOf(CruiseBattleWait.KEY,"battlePhase","selected","battleRejoin","smartGuardEvidence",
            "battleCardOcclusion","failureReason","descriptionBattle","descriptionCount","defenseRound",
            "defenseWaiting","defenseTargets","defenseReadySince","defenseAimedTargets","defenseTargetSince")) s.remove(key)
    }
}
