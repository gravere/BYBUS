package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** A direct Continue on an already open hand may bind a new fight to the
 * existing plan. Never initiate an entry, authorize a price or invent a result. */
internal object CruiseBattleRejoin {
    private const val KEY = "battleHandReview"
    private const val PROOF = "dailyEntryProof"
    private val unresolved = listOf("pending", "unconfirmedInput", "planTransaction", "expectedBattleEntry",
        "dailySkipTx", "supplyTransaction", "teamTransfer", "mirrorRewardTx", "shopTransaction",
        "existingMirrorTx", "teamDuplicate", CruiseTeamChanges.TASK, CruiseTeamRestoration.KEY,
        "mirrorEarlyExit", "observationTx", "startBuffConfirm", "themeRefreshTx", "failedMirror",
        "mirrorRewardReviewRestart", CruisePackObservation.KEY, CruiseMirrorMapRecovery.SCOPE,
        CruiseBattleReceipt.KEY, HelmBough.INTENT)

    // Keep a controller's initial lineup through later casualties. Never copy
    // it across an entry, node change or a recycled controller on another stage.
    fun record(cp: JSONObject, b: JSONObject?, previous: JSONObject?) {
        if (b == null || cp.optInt("battle") == 0) return
        val previousOwner = previous?.takeIf {
            it.optInt("pid") == cp.optInt("pid") && it.optInt("battle") == cp.optInt("battle") &&
                it.optInt("battleStage") > 0 && it.optString("mirrorRun") == cp.optString("mirrorRun") &&
                (!b.has("stageType") || it.optString("battleKind") == b.optString("stageType")) &&
                (!b.has("battleStage") || it.optInt("battleStage") == b.optInt("battleStage")) &&
                (!b.has("battleNode") || it.optInt("battleNode",-1) == b.optInt("battleNode"))
        }
        val id = b.optInt("battleStage",previousOwner?.optInt("battleStage") ?: 0)
        val kind = b.optString("stageType",previousOwner?.optString("battleKind").orEmpty())
        if (id <= 0 || kind.isBlank()) return
        cp.put("battleStage",id).put("battleKind",kind)
        if (kind == "MIRROR_DUNGEON")
            cp.put("battleNode",b.opt("battleNode") ?: previousOwner?.opt("battleNode"))
        val round = cp.optInt("battleRound")
        val priorRound = previousOwner?.optInt("battleRound") ?: 0
        val prior = previousOwner?.takeUnless { round == 1 && priorRound > 1 }
        cp.put("openingRoster",prior?.optJSONArray("openingRoster"))
        cp.put("liveRoster",prior?.optJSONArray("liveRoster"))
        if (round <= 0 || b.opt("defenseComplete") != true || b.optInt("unusableSlots") > 0) return
        if (round == priorRound && cp.has("liveRoster") && (round != 1 || cp.has("openingRoster"))) return
        val slots = b.optJSONArray("defenseSlots") ?: return
        if (slots.length() !in 1..12 || slots.length() != b.optInt("slotCount")) return
        val ids = linkedSetOf<Int>()
        for (i in 0 until slots.length()) {
            val row = slots.optJSONObject(i) ?: return
            val identity = row.optInt("identity")
            if (identity <= 0 || row.optBoolean("unableToAct")) return
            ids.add(identity)
        }
        val roster = JSONArray(ids.toList())
        cp.put("liveRoster",roster)
        if (round == 1 && b.opt("firstRound") == true) cp.put("openingRoster",roster)
    }

    fun rememberRoster(s: JSONObject, f: CruiseFrame) {
        val proof = s.optJSONObject(PROOF) ?: return
        proof.remove("deployed")
        CruiseFormation.dailyFront(f)?.let { proof.put("deployed", JSONArray(it.sorted())) }
    }

    private fun step(s: JSONObject) = s.optJSONObject("plan")?.optJSONArray("steps")?.optJSONObject(s.optInt("planStep"))
    private fun venue(step: JSONObject?) = when (step?.optString("job")) {
        "Experience" -> "EXP_DUNGEON"
        "Thread" -> "THREAD_DUNGEON"
        else -> null
    }

    fun atLobby(s: JSONObject, f: CruiseFrame) = venue(step(s)) != null && s.optBoolean("seenBattle") &&
        s.has(PROOF) && !CruiseEntranceSafety.protectedSurface(f) &&
        (CruiseEntranceTargets.selected(f,"Lobby") || CruiseEntranceTargets.selected(f,"Stage"))

    fun conflicts(s: JSONObject, a: JSONObject, f: CruiseFrame): Boolean {
        val b = f.raw.optJSONObject("battle") ?: return false
        val expected = venue(step(s)) ?: a.optString("battleKind")
        val actual = b.optString("stageType")
        val id = b.optInt("battleStage")
        val selected = if (venue(step(s)) != null) s.optInt("selectedStage") else a.optInt("battleStage")
        if (actual.isNotBlank() && expected.isNotBlank() && actual != expected) return true
        if (id > 0 && selected > 0 && id != selected) return true
        return actual == "MIRROR_DUNGEON" && a.has("battleNode") && b.has("battleNode") &&
            a.optInt("battleNode") != b.optInt("battleNode")
    }

    private fun sameStage(a: JSONObject, b: JSONObject, f: CruiseFrame, job: String): Boolean {
        if (job != "Mirror" && job != "Battle" || a.optInt("battleStage") <= 0 ||
            b.optInt("battleStage") != a.optInt("battleStage") || a.optString("battleKind").isBlank() ||
            b.optString("stageType") != a.optString("battleKind")) return false
        if (b.optString("stageType") != "MIRROR_DUNGEON") return job == "Battle" && SmartVenue.Outside.accepts(b)
        val save = f.models("Cruise.MirrorSave").singleOrNull() ?: return false
        return a.optInt("mirrorDungeon") > 0 && a.optInt("mirrorDungeon") == save.optInt("dungeon") &&
            a.optString("mirrorRun") == CruiseNavigation.mirrorRun(save) &&
            a.optInt("battleNode",-1) >= 0 && a.optInt("battleNode") == b.optInt("battleNode",-2)
    }

    private fun paidEntry(s: JSONObject, a: JSONObject, step: JSONObject, kind: String): Boolean {
        val proof = s.optJSONObject(PROOF) ?: return false
        val entry = proof.optJSONObject("entry") ?: return false
        val options = step.optJSONObject("options") ?: return false
        val type = if (kind == "EXP_DUNGEON") "MainUI.ExpDungeonItem" else "MainUI.ThreadDungeonSelectStageButton"
        if (options.optBoolean("skip") || entry.optString("type") != type || entry.opt("unlocked") != true ||
            entry.optBoolean("skip") || entry.optInt("stage") <= 0 || entry.optInt("stage") != s.optInt("selectedStage") ||
            proof.has("number") && proof.optInt("number") != options.optInt("stageNumber",1)) return false

        val done = s.optInt("completedInStep")
        if (a.optInt("step",-1) != s.optInt("planStep") || a.optInt("completed",-1) != done ||
            proof.optInt("planStep",-1) != a.optInt("step") || proof.optInt("completed",done) != done ||
            proof.optInt("pid") <= 0 || proof.optInt("pid") != s.optInt("selectedPid") ||
            proof.optInt("ownerPid",proof.optInt("pid")) != a.optInt("pid") ||
            proof.optLong("selectedAt") <= 0 || proof.optLong("selectedAt") != s.optLong("selectedAt")) return false

        val batch = s.optInt("selectedBatch")
        val cost = s.optInt("selectedCost")
        return done >= 0 && batch in 1..(step.optInt("count") - done) && (batch == 1 || options.optBoolean("continuous")) &&
            cost > 0 && s.optInt("modulesUsed") >= cost && CruiseDaily.totalCost(entry,batch) == cost
    }

    private fun visibleHand(f: CruiseFrame, now: Long): Boolean {
        val visible = if (f.raw.optBoolean("privateDisplay")) f.raw.optString("displayState") == "embedded"
            else f.raw.opt("focused") == true || com.lody.virtual.client.automation.LimbusPlayWindow.multi(f.raw)
        return f.pid > 0 && f.generation > 0 && f.raw.optLong("displayEpoch",-1) >= 0 &&
            now - f.raw.optLong("capturedElapsed", f.elapsed) in 0..2000 &&
            CruiseFrameLoss.usableForExplicitResume(f.raw,visible,now) && !f.raw.optBoolean("truncated") &&
            !CruisePopups.present(f) && f.controls.none { it.path.contains("OptionPopUp",true) } &&
            f.models("MainUI.BattleResultUIPanel").isEmpty() && !CruiseMirrorScenes.eventPresent(f)
    }

    private fun candidate(s: JSONObject, a: JSONObject, f: CruiseFrame, now: Long): Boolean {
        val step = step(s) ?: return false
        val kind = venue(step)
        val b = f.raw.optJSONObject("battle") ?: return false
        if (s.optString("id").isBlank() || s.optBoolean("smartOnly") || !s.optBoolean("seenBattle") ||
            s.has("resultCount") || s.optString("jobState") == "result_seen" ||
            unresolved.any(s::has) || a.has("uncertain") || a.has("startCheck")) return false
        if (a.optInt("pid") <= 0 || a.optInt("battle") == 0 || a.opt("battleActive") != true ||
            f.pid == a.optInt("pid") && b.optInt("controllerId") == a.optInt("battle")) return false
        if (b.opt("active") != true || b.optInt("controllerId") == 0 || b.optInt("liveControllers") != 1 ||
            b.opt("turnKnown") != true || !visibleHand(f,now) || conflicts(s,a,f)) return false
        val first = b.optInt("round") == 1 && b.opt("firstRound") == true
        if (kind != null) return first && b.optString("stageType") == kind &&
            b.optInt("battleStage") == s.optInt("selectedStage") && paidEntry(s,a,step,kind)
        // A new controller can represent a freshly re-entered stage or a
        // restored turn. A partial hand is never replayed onto either one.
        return (first || b.optInt("round") > 1 && b.optInt("round") == a.optInt("battleRound") &&
            !s.has("defenseStarted") && !s.has("egoIntent")) && sameStage(a,b,f,step.optString("job"))
    }

    fun arm(s: JSONObject, a: JSONObject, f: CruiseFrame, direct: Boolean, now: Long) {
        a.remove(KEY)
        if (direct && candidate(s,a,f,now)) {
            a.put(KEY, JSONObject().put("task",s.getString("id")).put("pid",f.pid)
                .put("controller",f.raw.getJSONObject("battle").getInt("controllerId"))
                .put("round",f.raw.getJSONObject("battle").getInt("round"))
                .put("touch",f.raw.optJSONObject("lastUserInput")?.optLong("at") ?: 0L)
                .put("epoch",f.raw.getLong("displayEpoch")).put("at",now))
        }
    }

    fun armed(s: JSONObject, a: JSONObject, f: CruiseFrame, now: Long): Boolean {
        val mark = a.optJSONObject(KEY) ?: return false
        return mark.optString("task") == s.optString("id") && mark.optInt("pid") == f.pid &&
            mark.optLong("epoch",-1) == f.raw.optLong("displayEpoch",-2) &&
            mark.optLong("touch",-1) == (f.raw.optJSONObject("lastUserInput")?.optLong("at") ?: 0L) &&
            mark.optInt("controller") == f.raw.optJSONObject("battle")?.optInt("controllerId") &&
            mark.optInt("round") == f.raw.optJSONObject("battle")?.optInt("round") &&
            now - mark.optLong("at") in 0..10_000 && candidate(s,a,f,now)
    }

    private fun roster(s: JSONObject, a: JSONObject, round: Int): Set<Int>? {
        val daily = venue(step(s)) != null
        val ids = if (daily) s.optJSONObject(PROOF)?.optJSONArray("deployed")
            else if (round == 1) a.optJSONArray("openingRoster") ?: a.optJSONArray("liveRoster")
            else a.optJSONArray("liveRoster")
        if (ids != null) {
            if (ids.length() !in 1..12) return null
            val set = (0 until ids.length()).map { ids.optInt(it) }.toSet()
            return set.takeIf { it.size in 1..12 && it.size == ids.length() && it.all { id -> id > 0 } }
        }
        if (!daily || s.optJSONObject(PROOF)?.has("completed") == true) return null
        // Older versions saved the participating identities with the hand.
        val old = s.optJSONObject("smartHand") ?: return null
        if (old.optString("scope") != "${a.optInt("pid")}/${a.optInt("battle")}/${a.optInt("battleRound")}") return null
        val links = old.optJSONArray("links") ?: return null
        return (0 until links.length()).map { links.optJSONObject(it)?.optInt("identity") ?: 0 }.toSet()
            .takeIf { it.isNotEmpty() && it.all { id -> id > 0 } }
    }

    fun match(s: JSONObject, a: JSONObject, b: JSONObject): String? {
        val deployed = roster(s,a,b.optInt("round")) ?: return null
        val rows = b.optJSONArray("defenseSlots") ?: return null
        if (venue(step(s)) != null && b.optInt("dailyBatch") != s.optInt("selectedBatch")) return null
        if (b.opt("selectionEmpty") != true ||
            b.opt("defenseComplete") != true || b.opt("selectedAll") != false || b.opt("endEnabled") != true ||
            b.optBoolean("guardDrawing") || b.optInt("egoAnimation") != 0 || b.optJSONObject("ego")?.optBoolean("open") == true ||
            rows.length() !in 1..12 || rows.length() != b.optInt("slotCount")) return null
        val actions = mutableSetOf<Int>()
        val identities = mutableMapOf<Int,Int>()
        val order = mutableListOf<String>()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: return null
            val unit = row.optInt("unit")
            val id = row.optInt("identity")
            val action = row.optInt("action")
            if (unit == 0 || id !in deployed || action == 0 || !actions.add(action) ||
                identities.put(unit,id)?.let { it != id } == true || row.optInt("portrait") == 0 ||
                row.opt("selectedDefense") != false || row.opt("equipped") != false || row.optInt("picked") != 0 ||
                row.optInt("targetAction",-1) != 0 || row.optBoolean("unableToAct")) return null
            order.add("$unit/$id/$action")
        }
        if (identities.size != deployed.size || identities.values.toSet() != deployed) return null
        return order.joinToString(",")
    }

    fun adopt(s: JSONObject, anchor: JSONObject, f: CruiseFrame) {
        // No receipt or limited-use resource is credited by changing battles.
        if (venue(step(s)) != null) s.getJSONObject(PROOF).put("ownerPid",f.pid)
        CruiseReopenedHand.forgetOldHand(s)
        s.remove("boughFreePick")
        if (f.raw.getJSONObject("battle").optInt("round") == anchor.optInt("battleRound")) {
            CruiseEgo.resumeTurn(s,anchor,f)
            HelmBough.resumeTurn(s,anchor,f)
        } else {
            for (key in listOf("egoLedger","boughTurn","defenseCredited","defenseRunScope","soloDefenseUsed"))
                s.remove(key)
        }
        for (key in listOf("egoIntent","outroSent","roundUnreadSince",
                "defenseStarted","defenseInput","defenseControlSince","defenseReadSince",
                "descriptionGeneration","battleRetry","battleRetries"))
            s.remove(key)
    }
}
