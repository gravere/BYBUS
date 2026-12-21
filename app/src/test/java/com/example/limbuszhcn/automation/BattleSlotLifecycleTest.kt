package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusEgoInput
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Modern captures, not legacy hand-less fixtures. Exercises the real host
 * entry point without an Android device, inputs, or any account state. */
class BattleSlotLifecycleTest {
    private val captain = 10415
    private val caster = 10101
    private val egoId = 20107
    private val start = 900
    private val p = 901
    private val choiceId = 902
    private val animId = 904
    private val equippedId = 905

    private fun slot(action: Int, identity: Int, unit: Int = 100 + action, view: Int = action) =
        JSONObject().put("action", action).put("unit", unit).put("identity", identity)
            .put("playable", true).put("picked", view * 10 + 1).put("portrait", 100 + view)
            .put("defense", 200 + view).put("selectedDefense", false).put("equipped", false)
            .put("targetAction", 0).put("hp", 90).put("maxHp", 100).put("sanity", 30)
            .put("hand", JSONArray((1..2).map { tier ->
                JSONObject().put("id", view * 10 + tier).put("skill", identity * 100 + tier).put("tier", tier)
            }))

    private fun inactive(row: JSONObject, staggered: Boolean) = JSONObject()
        .put("action", row.getInt("action")).put("unit", row.getInt("unit"))
        .put("identity", row.getInt("identity")).put("unableToAct", true).put("staggered", staggered)
        .put("playable", false).put("picked", 0).put("selectedDefense", false).put("hand", JSONArray())

    private fun guard(row: JSONObject) = row
        .put("equipped", true).put("selectedDefense", true).put("picked", row.getInt("defense"))

    private fun board(round: Int, vararg slots: JSONObject, reported: Int = slots.size,
                      all: Boolean = true, detail: Boolean = all) = JSONObject()
        .put("active", true).put("supported", true).put("turnKnown", true).put("controllerId", 77)
        .put("round", round).put("firstRound", round == 1).put("barRead", 7)
        .put("tactics", true).put("focused", false).put("tacticsDetail", detail)
        .put("defenseComplete", true).put("slotCount", reported).put("defenseSlots", JSONArray(slots.toList()))
        .put("selectedAll", all).put("endEnabled", true)

    private fun policy(identity: Int = captain, move: SmartMove = SmartMove.Defense) =
        SmartPolicy(enabled = true, rules = listOf(SmartRule(identity, move)))

    private fun list(array: JSONArray?): List<JSONObject> =
        (0 until (array?.length() ?: 0)).mapNotNull { array?.optJSONObject(it) }

    private fun mode(available: Boolean = true, sanity: Int = 25) = JSONObject()
        .put("known", true).put("availabilityKnown", true).put("available", available)
        .put("canEquip", available).put("resourceAvailable", available)
        .put("sanityKnown", true).put("sanityAfter", sanity)
        .put("friendlyFireKnown", true).put("friendlyFire", false).put("stable", true)
        .put("stableTeamKill", false).put("unstableAvailable", false)

    private fun ego(b: JSONObject, owner: JSONObject, open: Boolean = false,
                    form: String = "Awakening", preview: Boolean = false,
                    equipped: Boolean = false, available: Boolean = true,
                    sanity: Int = 25): JSONObject {
        val action = owner.getInt("action")
        val skill = egoId * 100 + if (form == "Awakening") 11 else 21
        // Match the actual capture: restore points to the selected visible ordinary
        // card, or the first visible ordinary card when no ordinary card is selected.
        val cards = list(owner.getJSONArray("hand"))
        val originalOrdinary = cards.singleOrNull { it.getInt("id") == owner.getInt("picked") } ?: cards.first()
        val ordinary = originalOrdinary.getInt("skill")
        val card = JSONObject()
            .put("id", egoId).put("awakeId", egoId * 100 + 11).put("erosionId", egoId * 100 + 21)
            .put("overclock", mode(available, sanity)).put("awakening", mode(available, sanity))
            .put("equippedKnown", true).put("equipped", equipped)
        if (equipped) card.put("equippedSlot", equippedId).put("equippedSkill", skill).put("equippedMode", form)
        val slot = JSONObject().put("action", action).put("unit", owner.getInt("unit")).put("identity", caster)
            .put("portrait", owner.getInt("portrait")).put("holdMs", 600).put("restore", originalOrdinary.getInt("id"))
            .put("selected", if (equipped) egoId else 0).put("selectedSkill", if (equipped) skill else ordinary)
            .put("mode", form).put("candidates", JSONArray().put(card))
        val pick = JSONObject(card.toString()).put("action", action).put("ego", egoId).put("control", choiceId)
            .put("holdMs", 700).put("equipReady", preview)
            .put("previewOverclock", preview && form != "Awakening").put("mode", if (preview) form else "Unknown")
        val chain = list(b.getJSONArray("defenseSlots")).map { row ->
            val id = row.getInt("action")
            val selected = if (equipped && id == action) equippedId else row.getInt("picked")
            val s = if (equipped && id == action) skill
                else if (row.optBoolean("selectedDefense")) row.getInt("identity") * 100 + 5
                else list(row.optJSONArray("hand")).find { it.optInt("id") == selected }?.optInt("skill") ?: 0
            JSONObject().put("action", id).put("unit", row.getInt("unit")).put("selectedControl", selected)
                .put("selectedSkill", s).put("choices", if (s > 0)
                    JSONArray().put(JSONObject().put("control", selected).put("skill", s)
                        .put("defense", row.optBoolean("selectedDefense"))
                        .put("ordinaryAttack", !row.optBoolean("selectedDefense") && s / 100 == row.getInt("identity")))
                    else JSONArray())
                .apply { if (row.optBoolean("unableToAct")) put("inactiveUnit", row.getInt("unit")) }
        }
        return b.put("ego", JSONObject().put("open", open).put("focused", false).put("encounterKnown", true)
            .put("slots", JSONArray().put(slot)).put("choices", if (open) JSONArray().put(pick) else JSONArray())
            .put("chain", JSONArray(chain)))
    }

    private inner class Run(smart: SmartPolicy = policy(), rule: CruiseEgoRule? = null, speed: Boolean = false) {
        val s = JSONObject().put("status", "running").put("battlePhase", "selecting")
            .put("battleOptions", CruiseBattleOptions(smart = smart, egoRules = listOfNotNull(rule),
                accelerateEgo = speed).json())
        var gen = 10L
        var at = 10_000L
        lateinit var frame: CruiseFrame

        fun tick(b: JSONObject, ms: Long = 650L, bar: Boolean = true, fresh: Boolean = true,
                 animation: Boolean = false, privateDisplay: Boolean = false): CruiseBattle.Action? {
            at += ms
            if (fresh) gen++
            val controls = mutableListOf<CruiseControl>()
            fun control(id: Int, role: String, x: Double = 200.0, y: Double = 300.0) {
                if (id != 0) controls += CruiseControl(id, "BattleUI/Slot/$id", emptyList(), x, y, role)
            }
            if (bar) {
                control(start, "battle_start", 720.0, 420.0)
                control(p, "battle_winrate", 700.0, 420.0)
                list(b.optJSONArray("defenseSlots")).forEachIndexed { index, row ->
                    if (!row.optBoolean("unableToAct")) {
                        val x = 80.0 + index * 75
                        control(row.optInt("portrait"), "battle_defense_portrait", x, 430.0)
                        control(row.optInt("defense"), "battle_defense_skill", x, 340.0)
                        list(row.optJSONArray("hand")).forEach { item -> control(item.optInt("id"), "battle_smart_skill", x, 360.0) }
                    }
                }
            }
            if (b.optJSONObject("ego")?.optBoolean("open") == true) {
                control(choiceId, "battle_ego_choice")
                control(b.getJSONObject("ego").getJSONArray("slots").getJSONObject(0).getInt("restore"), "battle_ego_restore")
            }
            if (animation) control(animId, "battle_ego_hold")
            val capture = if (fresh || !::frame.isInitialized) at - 20 else frame.elapsed
            val raw = JSONObject().put("battle", JSONObject(b.toString())).put("status", "observing")
                .put("pid", 12).put("generation", gen).put("capturedElapsed", capture).put("receivedElapsed", at)
                .put("displayEpoch", 2).put("displayFrames", gen).put("displayLastFrameElapsed", capture)
                .put("privateDisplay", privateDisplay).put("focused", true).put("width", 1600).put("height", 720)
                .put("controls", JSONArray(controls.map { c -> JSONObject().put("id", c.id).put("role", c.role)
                    .put("path", JSONArray(c.path.split('/'))).put("x", c.x).put("y", c.y)
                    .put("enabled", true).put("located", true).put("centered", true) }))
            frame = CruiseFrame(12, gen, capture, 1600, 720, controls, "battle", raw)
            return CruiseBattle.next(s, frame, at)
        }

        fun nextAction(b: JSONObject, max: Int = 8): CruiseBattle.Action {
            repeat(max) {
                tick(b)?.let { return it }
                assertEquals("Planner paused while live board was stable: ${s.optString("label")}",
                    "running", s.optString("status"))
            }
            throw AssertionError("No action after stable complete snapshots: ${s.optString("label")}")
        }

        fun startSent() {
            val b = frame.raw.getJSONObject("battle")
            val req = JSONObject().put("purpose", "start").put("pid", frame.pid)
                .put("generation", frame.generation).put("createdAt", at).put("displayEpoch", 2)
                .put("battleController", b.getInt("controllerId")).put("battleRound", b.getInt("round"))
            CruiseBattleWait.delivered(s, req, JSONObject().put("at", at + 1))
            s.put("battlePhase", "await_transition").put("phaseSince", at)
        }

        fun egoReceipt(purpose: String, delivered: Boolean) {
            s.put("pending", JSONObject().put("purpose", purpose).put("id", "fixture").put("control", choiceId))
            assertTrue(CruiseEgo.receipt(s, JSONObject().put("attempted", true).put("delivered", delivered)
                .put("reason", if (delivered) "delivered" else "touch_cancelled").put("id", "fixture").put("at", at + 1)))
            s.remove("pending")
        }

        fun restoreReceipt(action: CruiseBattle.Action, delivered: Boolean) {
            assertEquals("battle_ego_restore", action.purpose)
            val battle = frame.raw.getJSONObject("battle")
            val intent = s.getJSONObject("egoIntent")
            val id = "restore-fixture-${frame.generation}"
            val pending = JSONObject().put("schema", 1).put("id", id)
                .put("purpose", action.purpose).put("control", action.control.id).put("path", action.control.path)
                .put("pid", frame.pid).put("generation", frame.generation)
                .put("displayEpoch", frame.raw.getLong("displayEpoch"))
                .put("createdAt", at).put("battleController", battle.getInt("controllerId"))
                .put("battleRound", battle.getInt("round"))
            assertEquals(action.control.id, intent.getInt("restore"))
            assertEquals(frame.generation, intent.getLong("generation"))
            assertEquals(at, intent.getLong("sentAt"))
            assertTrue(intent.getLong("slotCaptureAt") < pending.getLong("createdAt"))
            s.put("pending", pending)
            val receipt = JSONObject().put("id", id).put("attempted", true).put("delivered", delivered)
                .put("reason", if (delivered) "delivered" else "touch_cancelled").put("at", at + 1)
            val foreign = JSONObject(receipt.toString()).put("id", "old-request")
            assertFalse(CruiseEgo.receipt(s, foreign))
            assertFalse(CruiseReceipts.settle(s, foreign))
            assertEquals(id, s.getJSONObject("pending").getString("id"))
            assertFalse(intent.has("restoreDeliveredAt"))
            // Same callers/order as the service's matching battle_ego_restore result path.
            assertTrue(CruiseEgo.receipt(s, receipt))
            assertTrue(CruiseReceipts.settle(s, receipt))
            assertFalse(s.has("pending"))
            if (delivered) {
                assertEquals(receipt.getLong("at"), intent.getLong("restoreDeliveredAt"))
                assertEquals(pending.getLong("generation"), intent.getLong("restoreGeneration"))
                assertEquals(pending.getLong("displayEpoch"), intent.getLong("restoreEpoch"))
            } else assertFalse(intent.has("restoreDeliveredAt"))
        }


        fun uses() = s.optJSONObject("egoLedger")?.optJSONObject("uses")?.optInt("0") ?: 0
        fun chosen() = s.optJSONObject("egoLedger")?.optJSONObject("done")?.optString("0")
        fun demandGuard(b: JSONObject, row: JSONObject) {
            val c = nextAction(b)
            assertEquals(SmartBattle.PURPOSE, c.purpose)
            assertEquals(row.getInt("portrait"), c.control.id)
            guard(row) // a pose change may directly select the default ordinary guard
        }
    }

    @Test fun lengthMismatchBeyondTransientBudgetCannotStartAndRecoveredSlotGetsItsOrder() {
        val left = slot(1, caster)
        val tail = slot(2, captain)
        val run = Run(policy(move = SmartMove.Second))
        val partial = board(2, left, reported = 2)
        // > 1.6 s, with stale selectedAll and a still-clickable Start. The missing
        // row is not evidence that slot 2 is gone, and must not become a partial plan.
        repeat(5) { assertNull("Do not start/change a partial slot set", run.tick(partial)) }
        val full = board(2, left, tail)
        val a = run.nextAction(full)
        assertEquals(SmartBattle.PURPOSE, a.purpose)
        assertEquals(22, a.control.id)
        tail.put("picked", 22)
        assertEquals("start", run.nextAction(full).purpose)
    }

    @Test fun trueSameRoundDropRetiresTheOldGuardObligationAndPreservesSurvivor() {
        val survivor = slot(1, caster)
        val dead = slot(2, captain)
        val run = Run()
        val before = board(2, survivor, dead)
        run.demandGuard(before, dead)
        assertEquals("start", run.nextAction(before).purpose) // don't deliver this snapshot's Start
        val after = board(2, survivor)
        assertNull("One changed capture cannot prove a legitimate drop", run.tick(after))
        assertNull("Repeated generation cannot confirm a drop", run.tick(after, fresh = false))
        assertEquals("start", run.nextAction(after).purpose)
        assertEquals(11, survivor.getInt("picked"))
    }

    @Test fun sameCountReserveWithRecycledControlsCannotInheritDeadActorsGuardProof() {
        val survivor = slot(1, caster)
        val previous = slot(2, captain)
        val run = Run()
        val before = board(2, survivor, previous)
        run.demandGuard(before, previous)
        assertEquals("start", run.nextAction(before).purpose)
        // Action/unit are new even though the view control IDs and appearance are reused.
        val replacement = slot(7, captain, unit = 917, view = 2)
        val after = board(2, survivor, replacement)
        assertNull(run.tick(after))
        run.demandGuard(after, replacement)
        assertEquals(7, run.s.getJSONObject("smartInput").getInt("action"))
        assertEquals("start", run.nextAction(after).purpose)
    }

    @Test fun positiveStaggerCanRetireAnObligationButUnknownHoleCannotAndRecoveryIsReplanned() {
        val survivor = slot(1, caster)
        val temporarilyLost = slot(2, captain)
        val run = Run()
        val before = board(1, survivor, temporarilyLost)
        run.demandGuard(before, temporarilyLost)
        assertEquals("start", run.nextAction(before).purpose)
        val unknown = JSONObject(temporarilyLost.toString()).put("playable", false)
            .put("equipped", false).put("selectedDefense", false).put("picked", 0).put("hand", JSONArray())
        repeat(3) { assertNull(run.tick(board(1, survivor, unknown))) }
        val explicit = board(1, survivor, inactive(temporarilyLost, staggered = true))
        assertNull(run.tick(explicit))
        assertEquals("start", run.nextAction(explicit).purpose)
        run.startSent()
        val restored = slot(2, captain)
        val next = board(2, survivor, restored)
        assertNull(run.tick(next)) // prior-round receipt is retired, no new action this tick
        run.demandGuard(next, restored)
        assertEquals("start", run.nextAction(next).purpose)
    }

    @Test fun awakeningOwnsPopupAndPartialReadThenRealAnimationCreditsOnceBeforeShrink() {
        val owner = slot(1, caster)
        val leaving = guard(slot(2, captain))
        val third = slot(3, 10614)
        val run = Run(rule = CruiseEgoRule(caster, egoId), speed = true)
        val first = ego(board(1, owner, leaving, third), owner)
        assertEquals("battle_ego_open", run.nextAction(first).purpose)
        assertNull(run.tick(board(1, owner, reported = 3).put("active", false), bar = false))
        assertTrue(run.s.has("egoIntent"))
        val popup = ego(board(1, owner, reported = 3), owner, open = true)
        val select = run.tick(popup, bar = false)
        assertEquals("battle_ego_select", select?.purpose)
        assertEquals(0, select?.holdMs)
        val preview = ego(board(1, owner, reported = 3), owner, open = true, preview = true)
        assertEquals("battle_ego_confirm", run.tick(preview, bar = false)?.purpose)
        run.egoReceipt("battle_ego_confirm", delivered = true)
        owner.put("picked", equippedId)
        val stillReading = ego(board(1, owner, leaving, reported = 3), owner, equipped = true)
        repeat(3) { assertNull("Observed E.G.O alone cannot certify the other slots", run.tick(stillReading)) }
        val equipped = ego(board(1, owner, leaving, third), owner, equipped = true)
        assertEquals("start", run.nextAction(equipped).purpose)
        assertEquals("selected", run.chosen())
        assertEquals(0, run.uses())
        run.startSent()
        val animation = board(1, reported = 3, detail = false).put("egoAnimation", animId)
        assertEquals("battle_ego_speed", run.tick(animation, bar = false, animation = true)?.purpose)
        assertEquals(1, run.uses())
        assertEquals("battle_ego_speed", run.tick(animation, bar = false, animation = true)?.purpose)
        assertEquals(1, run.uses())
        val next = ego(board(2, slot(1, caster), third), slot(1, caster))
        assertEquals("start", run.nextAction(next).purpose)
        assertEquals(1, run.uses())
    }

    @Test fun overclockPreviewRechecksSanityAndActualGameAvailabilityBeforeRestoring() {
        for (ignore in listOf(false, true)) {
            val owner = slot(1, caster).apply { if (ignore) put("picked", 12) }
            val original = owner.getInt("picked")
            val other = slot(3, 10614)
            val run = Run(rule = CruiseEgoRule(caster, egoId, mode = CruiseEgoMode.StableOverclock,
                ignoreSanityThreshold = ignore))
            val stable = "StableOverclock"
            assertEquals("battle_ego_open", run.nextAction(ego(board(1, owner, other), owner, form = stable)).purpose)
            val opened = ego(board(1, owner, reported = 2), owner, open = true, form = stable)
            val hold = run.tick(opened, bar = false)
            assertEquals("battle_ego_select", hold?.purpose)
            assertEquals(700, hold?.holdMs)
            // In the normal case projected sanity fell. Opting out only of that
            // policy still does not make a game-disabled card selectable.
            val insufficient = ego(board(1, owner, reported = 2), owner, open = true, form = stable,
                preview = true, available = !ignore, sanity = -20)
            val request = JSONObject().put("purpose", "battle_ego_confirm").put("control", choiceId)
                .put("holdMs", 0).put("battleController", 77).put("battleRound", 1)
            val restore = run.tick(insufficient, bar = false)
            assertEquals("battle_ego_restore", restore?.purpose)
            assertEquals(original, restore?.control?.id)
            assertFalse(LimbusEgoInput.allowed(run.s, run.frame.raw, request))
            assertEquals(0, run.uses())
            run.restoreReceipt(requireNotNull(restore), delivered = true)
            val partial = ego(board(1, owner, reported = 2), owner, form = stable)
            repeat(3) {
                assertNull(run.tick(partial))
                assertTrue(run.s.has("egoIntent"))
            }
            val whole = ego(board(1, owner, other), owner, form = stable)
            assertNull(run.tick(whole))
            assertTrue(run.s.has("egoIntent")) // One authoritative sample is not enough.
            assertEquals("start", run.nextAction(whole).purpose)
            assertEquals(original, owner.getInt("picked"))
            assertEquals("skipped", run.chosen())
            run.startSent()
            assertNull(run.tick(whole)) // No second Start while awaiting transition.
            assertEquals(0, run.uses())
        }
    }

    @Test fun missingOrCancelledRestoreDoesNotStartAfterTheSameHandReappears() {
        for (receipt in listOf("missing", "cancelled")) {
            val owner = slot(1, caster)
            val other = slot(3, 10614)
            val run = Run(rule = CruiseEgoRule(caster, egoId, mode = CruiseEgoMode.StableOverclock))
            val stable = "StableOverclock"
            assertEquals("battle_ego_open", run.nextAction(ego(board(1, owner, other), owner, form = stable)).purpose)
            val opened = ego(board(1, owner, reported = 2), owner, open = true, form = stable)
            assertEquals("battle_ego_select", run.tick(opened, bar = false)?.purpose)
            val insufficient = ego(board(1, owner, reported = 2), owner, open = true, form = stable,
                preview = true, sanity = -20)
            val restore = requireNotNull(run.tick(insufficient, bar = false))
            assertEquals("battle_ego_restore", restore.purpose)
            if (receipt == "cancelled") run.restoreReceipt(restore, delivered = false)
            // With missing transport proof (whether the restore command was lost or
            // its result was), never infer delivery from a later selectedAll frame.
            assertFalse(run.s.getJSONObject("egoIntent").has("restoreDeliveredAt"))
            val partial = ego(board(1, owner, reported = 2), owner, form = stable)
            repeat(3) { assertNull(run.tick(partial)) }
            val whole = ego(board(1, owner, other), owner, form = stable)
            repeat(14) { assertNull(receipt, run.tick(whole)) }
            assertTrue(receipt, run.s.has("egoIntent"))
            assertEquals(receipt, "paused", run.s.optString("status"))
            assertEquals(0, run.uses())
        }
    }


    @Test fun cancelledConfirmAlreadyEquippedNeverResendsWhileHandReflows() {
        val owner = slot(1, caster)
        val other = slot(2, 10614)
        val run = Run(rule = CruiseEgoRule(caster, egoId))
        assertEquals("battle_ego_open", run.nextAction(ego(board(1, owner, other), owner)).purpose)
        val preview = ego(board(1, owner, reported = 2), owner, open = true, preview = true)
        assertEquals("battle_ego_confirm", run.tick(preview, bar = false)?.purpose)
        run.egoReceipt("battle_ego_confirm", delivered = false)
        owner.put("picked", equippedId)
        val settledChoiceButNotHand = ego(board(1, owner, reported = 2), owner, equipped = true)
        repeat(4) { assertNull("Preserve the selected awakening, but hold Start", run.tick(settledChoiceButNotHand)) }
        assertEquals("start", run.nextAction(ego(board(1, owner, other), owner, equipped = true)).purpose)
        assertEquals(equippedId, owner.getInt("picked"))
        assertEquals(0, run.uses()) // confirmation/cancelled touch is not a played round
    }


    @Test fun nativeSevenToEightThenSevenAcrossTurnsNeverUsesOldSlotIntent() {
        val first=(1..7).map { n->slot(n,10101+n) }
        val additional=slot(8,captain)
        val run=Run(policy(move=SmartMove.Second))
        val seven=board(1,*first.toTypedArray())
        assertEquals("start",run.nextAction(seven).purpose)
        run.startSent()

        val eight=board(2,*(first+additional).toTypedArray())
        assertNull(run.tick(eight))
        val edit=run.nextAction(eight)
        assertEquals(SmartBattle.PURPOSE,edit.purpose)
        assertEquals(82,edit.control.id)
        val live=run.s.getJSONObject("smartInput")
        assertEquals(8,live.getInt("action"))
        val current=JSONObject().put("id","round-two").put("purpose",SmartBattle.PURPOSE)
        run.s.put("pending",current)
        assertFalse(CruiseReceipts.settle(run.s,JSONObject().put("id","round-one")
            .put("delivered",true).put("attempted",true).put("at",run.at+5)))
        assertEquals("round-two",run.s.getJSONObject("pending").getString("id"))
        assertEquals(8,run.s.getJSONObject("smartInput").getInt("action"))
        run.s.remove("pending")
        additional.put("picked",82)
        assertEquals("start",run.nextAction(eight).purpose)
        run.startSent()

        val reduced=board(3,*first.toTypedArray())
        assertNull(run.tick(reduced))
        assertEquals("start",run.nextAction(reduced).purpose)
        assertFalse(run.s.has("smartInput"))
    }

    @Test fun forcedCorrosionCanAskGameToLinkButCannotStartUnlinked() {
        val run=Run(policy(10212))
        run.s.put("battlePhase","ready")
        val slot=slot(1,10212).put("sanity",-45).put("playable",false).put("erodedThisTurn",true).put("picked",0)
        val before=board(1,slot,all=false)
        assertNull(com.lody.virtual.client.automation.LimbusBattleSlots.layout(before))
        assertEquals("select",run.nextAction(before).purpose)
        run.s.put("battlePhase","selecting").put("phaseSince",run.at)
        assertNull(run.tick(before))
        assertNull(run.tick(board(1,slot)))
        slot.put("picked",912)
        assertEquals("start",run.nextAction(board(1,slot)).purpose)
        assertFalse(run.s.has("defenseInput"))
    }

    @Test fun lockedSlotNeedsGameEvidenceEvenAtMinimumSanity() {
        val run=Run()
        run.s.put("battlePhase","ready")
        val locked=slot(1,10212).put("sanity",-45).put("playable",false).put("picked",0)
        val b=board(1,locked,all=false)
        assertNull(run.tick(b))
        locked.put("erodedThisTurn","true")
        assertNull(run.tick(b))
        locked.put("controlLocked",true)
        assertEquals("select",run.nextAction(b).purpose)
    }

    @Test fun provenCorrosionCannotExcuseMissingOrDuplicateActions() {
        val run=Run()
        run.s.put("battlePhase","ready")
        val locked=slot(1,10212).put("playable",false).put("picked",0).put("erodedThisTurn",true)
        assertNull(run.tick(board(1,locked,reported=2,all=false)))
        assertNull(run.tick(board(1,locked,slot(1,captain),all=false)))
        assertNull(run.tick(board(1,locked,slot(2,captain).put("picked",0).put("playable",false),all=false)))
        assertNull(run.tick(board(1,locked,all=false).put("guardDrawing",true)))
        assertNull(run.tick(board(1,locked,all=false).put("defenseComplete",false)))
        assertEquals("select",run.nextAction(board(1,locked,slot(2,captain).put("picked",0),all=false)).purpose)
    }

    @Test fun corrosionWithStaleCaptureOrAnOutstandingPlanIsNotAFreeRetry() {
        val run=Run()
        run.s.put("battlePhase","ready")
        val locked=slot(1,10212).put("playable",false).put("picked",0).put("erodedThisTurn",true)
        val b=board(1,locked,all=false)
        assertNull(run.tick(b.put("guardDrawing",true)))
        b.remove("guardDrawing")
        assertNull(run.tick(b,ms=1801L,fresh=false))
        run.s.put("smartHand",JSONObject())
        assertNull(run.tick(b))
        run.s.remove("smartHand")
        assertEquals("select",run.nextAction(b).purpose)
    }
}
