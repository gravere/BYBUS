package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusEgoInput
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Modern captures, not legacy hand-less fixtures. Exercises the real host
 * entry point without an Android device, inputs, or any account state. */
class BattleSlotTransitionFenceTest {
    private val captain = 10415
    private val caster = 10101
    private val egoId = 20107
    private val start = 900
    private val p = 901
    private val choiceId = 902
    private val restoreId = 11 // Native exposes the original selected ordinary card.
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
        val ordinary = owner.getJSONArray("hand").getJSONObject(0).getInt("skill")
        val card = JSONObject()
            .put("id", egoId).put("awakeId", egoId * 100 + 11).put("erosionId", egoId * 100 + 21)
            .put("overclock", mode(available, sanity)).put("awakening", mode(available, sanity))
            .put("equippedKnown", true).put("equipped", equipped)
        if (equipped) card.put("equippedSlot", equippedId).put("equippedSkill", skill).put("equippedMode", form)
        val slot = JSONObject().put("action", action).put("unit", owner.getInt("unit")).put("identity", caster)
            .put("portrait", owner.getInt("portrait")).put("holdMs", 600).put("restore", restoreId)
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
                else if (row.optInt("linkedOrdinarySkill") > 0) row.getInt("linkedOrdinarySkill")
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
                 animation: Boolean = false, privateDisplay: Boolean = false, manualAt: Long = 0,
                 displayEpoch:Long=2): CruiseBattle.Action? {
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
                control(restoreId, "battle_ego_restore")
            }
            if (animation) control(animId, "battle_ego_hold")
            val capture = if (fresh || !::frame.isInitialized) at - 20 else frame.elapsed
            val raw = JSONObject().put("battle", JSONObject(b.toString())).put("status", "observing")
                .put("pid", 12).put("generation", gen).put("capturedElapsed", capture).put("receivedElapsed", at)
                .put("displayEpoch", displayEpoch).put("displayFrames", gen).put("displayLastFrameElapsed", capture)
                .put("privateDisplay", privateDisplay).put("focused", true).put("width", 1600).put("height", 720)
                .put("controls", JSONArray(controls.map { c -> JSONObject().put("id", c.id).put("role", c.role)
                    .put("path", JSONArray(c.path.split('/'))).put("x", c.x).put("y", c.y)
                    .put("enabled", true).put("located", true).put("centered", true) }))
            if(manualAt>0)raw.put("lastUserInput",JSONObject().put("at",manualAt))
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

        fun uses() = s.optJSONObject("egoLedger")?.optJSONObject("uses")?.optInt("0") ?: 0
        fun chosen() = s.optJSONObject("egoLedger")?.optJSONObject("done")?.optString("0")
        fun demandGuard(b: JSONObject, row: JSONObject) {
            val c = nextAction(b)
            assertEquals(SmartBattle.PURPOSE, c.purpose)
            assertEquals(row.getInt("portrait"), c.control.id)
            guard(row) // a pose change may directly select the default ordinary guard
        }
    }


    @Test fun missingEgoEvidenceNeverFallsThroughToStartWhileConfirmIsOutstanding() {
        val owner = slot(1, caster)
        val tail = slot(2, 10614)
        val run = Run(rule = CruiseEgoRule(caster, egoId))
        assertEquals("battle_ego_open", run.nextAction(ego(board(1, owner, tail), owner)).purpose)
        assertEquals("battle_ego_confirm", run.tick(ego(board(1, owner, tail), owner,
            open = true, preview = true), bar = false)?.purpose)
        run.egoReceipt("battle_ego_confirm", delivered = true)
        // The layout and stale bar are both readable, but no data says the EGO
        // was selected, cancelled, or still open. Let the full 2.5s read timeout
        // pass without turning it into authorization to start the old attack.
        val temporarilyNoEgoData = board(1, owner, tail)
        repeat(6) { assertNull("Missing EGO outcome is not a cancellation", run.tick(temporarilyNoEgoData)) }
        assertTrue(run.s.has("egoIntent"))
        owner.put("picked", equippedId)
        assertEquals("start", run.nextAction(ego(board(1, owner, tail), owner, equipped = true)).purpose)
        assertEquals("selected", run.chosen())
    }

    @Test fun completeRowCountButUnlinkedSuffixAndPartialEgoChainCannotStart() {
        val owner = slot(1, caster)
        val tail = slot(2, 10614)
        val run = Run(rule = CruiseEgoRule(caster, egoId))
        assertEquals("battle_ego_open", run.nextAction(ego(board(1, owner, tail), owner)).purpose)
        assertEquals("battle_ego_confirm", run.tick(ego(board(1, owner, tail), owner,
            open = true, preview = true), bar = false)?.purpose)
        run.egoReceipt("battle_ego_confirm", delivered = true)
        owner.put("picked", equippedId); tail.put("picked", 0)
        val reflow = ego(board(1, owner, tail), owner, equipped = true)
        reflow.getJSONObject("ego").getJSONArray("chain").remove(1)
        // Native can report two action identities but only one confirmed link;
        // even a stale endEnabled/selectedAll pair is not a complete hand.
        repeat(4) { assertNull("All action identities is not all actions linked", run.tick(reflow)) }
        tail.put("picked", 21)
        assertEquals("start", run.nextAction(ego(board(1, owner, tail), owner, equipped = true)).purpose)
    }

    @Test fun partialNewRoundDoesNotIssueInitialPBeforeAuthoritativeRoster() {
        val first = slot(1, captain)
        val extra = slot(2, captain, unit = first.getInt("unit"))
        val run = Run(SmartPolicy(enabled = true, rules = listOf(SmartRule(identity = captain,
            move = SmartMove.Second, slot = 2))))
        run.s.put("battlePhase", "ready")
        val early = board(2, first, reported = 2, all = false)
        repeat(3) { assertNull("A new partial hand is not a basis for P", run.tick(early)) }
        val complete = board(2, first, extra, all = false)
        assertEquals("select", run.nextAction(complete).purpose)
        run.s.put("battlePhase", "selecting")
        val selected = board(2, first, extra)
        val order = run.nextAction(selected)
        assertEquals(SmartBattle.PURPOSE, order.purpose)
        assertEquals(22, order.control.id)
    }

    @Test fun positiveStableOverclockReadbackCanDisambiguateUnknownModeWithoutRecasting() {
        val owner = slot(1, caster)
        val tail = slot(2, 10614)
        val run = Run(rule = CruiseEgoRule(caster, egoId, mode = CruiseEgoMode.StableOverclock))
        val stable = "StableOverclock"
        assertEquals("battle_ego_open", run.nextAction(ego(board(1, owner, tail), owner, form = stable)).purpose)
        assertEquals(700, run.tick(ego(board(1, owner, tail), owner, form = stable, open = true),
            bar = false)?.holdMs)
        assertEquals("battle_ego_confirm", run.tick(ego(board(1, owner, tail), owner, form = stable,
            open = true, preview = true), bar = false)?.purpose)
        run.egoReceipt("battle_ego_confirm", delivered = true)
        owner.put("picked", equippedId)
        val cast = ego(board(1, owner, tail), owner, form = stable, equipped = true)
        val observed = cast.getJSONObject("ego").getJSONArray("slots").getJSONObject(0)
        observed.put("mode", "Unknown").getJSONArray("candidates").getJSONObject(0).put("equippedMode", "Unknown")
        val active = run.s.getJSONObject("egoIntent")
        val rule = run.s.getJSONObject("battleOptions").getJSONArray("egoRules").getJSONObject(0)
        assertTrue("Existing positive preview+skill evidence resolves the enum fallback",
            LimbusEgoInput.selectedAsRequested(active, observed, rule))
        assertEquals("start", run.nextAction(cast).purpose)
        assertEquals("selected", run.chosen())
    }

    @Test fun rebaseAfterSameRoundLossPreservesAConfirmedCastAndNeverReopensIt() {
        val owner = slot(1, caster)
        val retiring = guard(slot(2, captain))
        val tail = slot(3, 10614)
        val run = Run(rule = CruiseEgoRule(caster, egoId))
        assertEquals("battle_ego_open", run.nextAction(ego(board(1, owner, retiring, tail), owner)).purpose)
        assertEquals("battle_ego_confirm", run.tick(ego(board(1, owner, retiring, tail), owner,
            open = true, preview = true), bar = false)?.purpose)
        run.egoReceipt("battle_ego_confirm", delivered = true)
        owner.put("picked", equippedId)
        val smaller = ego(board(1, owner, tail), owner, equipped = true)
        assertNull("First lower slot count is not a completed rebase", run.tick(smaller))
        assertEquals("start", run.nextAction(smaller).purpose)
        assertEquals("selected", run.chosen())
        assertEquals(equippedId, owner.getInt("picked"))
        assertFalse(run.s.has("egoIntent"))
        assertEquals(0, run.uses())
    }

    @Test fun vanishedEgoOwnerDoesNotTransferItsOutstandingConfirmationToAReserve() {
        val owner = slot(1, caster)
        val tail = slot(3, 10614)
        val run = Run(rule = CruiseEgoRule(caster, egoId))
        assertEquals("battle_ego_open", run.nextAction(ego(board(1, owner, tail), owner)).purpose)
        assertEquals("battle_ego_confirm", run.tick(ego(board(1, owner, tail), owner,
            open = true, preview = true), bar = false)?.purpose)
        run.egoReceipt("battle_ego_confirm", delivered = true)
        val reserve = slot(8, captain, unit = 818, view = 1)
        val after = board(1, reserve, tail).put("ego", JSONObject().put("open", false)
            .put("focused", false).put("encounterKnown", true).put("slots", JSONArray()))
        assertNull(run.tick(after))
        run.demandGuard(after, reserve)
        assertEquals(8, run.s.getJSONObject("smartInput").getInt("action"))
        assertEquals("start", run.nextAction(after).purpose)
        assertFalse(run.s.has("egoIntent"))
        assertEquals(0, run.uses())
    }

    @Test fun detachedSelectedViewWithAnExactModelSkillSurvivesSameRoundShrink() {
        val survivor = slot(1, caster)
        val dead = slot(2, captain)
        val run = Run()
        val before = board(2, survivor, dead)
        run.demandGuard(before, dead)
        assertEquals("start", run.nextAction(before).purpose)
        survivor.put("picked", 915).put("linkedOrdinarySkill", caster * 100 + 1)
        val after = board(2, survivor)
        assertNull(run.tick(after))
        assertEquals("start", run.nextAction(after).purpose)
        assertEquals(915, survivor.getInt("picked"))
    }

    @Test fun detachedSelectedOrdinarySuffixDoesNotBlockAnOtherwiseConfirmedEgo() {
        val owner = slot(1, caster)
        val tail = slot(2, 10614)
        val run = Run(rule = CruiseEgoRule(caster, egoId))
        assertEquals("battle_ego_open", run.nextAction(ego(board(1, owner, tail), owner)).purpose)
        assertEquals("battle_ego_confirm", run.tick(ego(board(1, owner, tail), owner,
            open = true, preview = true), bar = false)?.purpose)
        run.egoReceipt("battle_ego_confirm", delivered = true)
        owner.put("picked", equippedId)
        tail.put("picked", 916).put("linkedOrdinarySkill", 1061401)
        val selected = ego(board(1, owner, tail), owner, equipped = true)
        assertEquals("start", run.nextAction(selected).purpose)
        assertEquals("selected", run.chosen())
        assertEquals(916, tail.getInt("picked"))
    }


    private fun cancelledStablePreview(run:Run,owner:JSONObject,departing:JSONObject,survivor:JSONObject,
                                       delivered:Boolean=true) {
        val stable="StableOverclock"
        fun full()=board(1,owner,departing,survivor).put("waveIndex",0)
        assertEquals("battle_ego_open",run.nextAction(ego(full(),owner,form=stable)).purpose)
        val hold=run.tick(ego(full(),owner,open=true,form=stable),bar=false)!!
        assertEquals("battle_ego_select",hold.purpose)
        assertEquals(700,hold.holdMs)
        val unavailable=ego(full(),owner,open=true,form=stable,preview=true,sanity=-20)
        val restore=run.tick(unavailable,bar=false)!!
        assertEquals("battle_ego_restore",restore.purpose)
        assertEquals(restoreId,restore.control.id)
        val intent=run.s.getJSONObject("egoIntent")
        assertEquals("restoring",intent.optString("phase"))
        assertFalse(intent.has("confirmedPreview"))
        run.s.put("pending",JSONObject().put("purpose","battle_ego_restore").put("id","restore").put("control",restoreId)
            .put("pid",12).put("battleController",77).put("battleRound",1).put("generation",run.gen).put("displayEpoch",2))
        assertTrue(CruiseEgo.receipt(run.s,JSONObject().put("id","restore").put("reason",if(delivered)"delivered" else "touch_cancelled")
            .put("attempted",true).put("delivered",delivered).put("at",run.at+1)))
        run.s.remove("pending")
    }

    @Test fun restoredBeforeConfirmationCanShrinkInSameTurnWithoutChangingEitherSurvivingAttack() {
        val owner=slot(1,caster)
        val departing=guard(slot(2,captain))
        val survivor=slot(3,10614).put("picked",32)
        val run=Run(rule=CruiseEgoRule(caster,egoId,mode=CruiseEgoMode.StableOverclock))
        cancelledStablePreview(run,owner,departing,survivor)
        val after=ego(board(1,owner,survivor).put("waveIndex",0),owner,form="StableOverclock")
        assertNull(run.tick(after))
        val missing=JSONObject(after.toString())
        missing.getJSONObject("ego").getJSONArray("slots").getJSONObject(0).remove("selectedSkill")
        assertNull(run.tick(missing))
        assertTrue(run.s.has("egoIntent"))
        assertNull(run.tick(after)) // A fresh positive pair must start over.
        assertTrue(run.s.has("egoIntent"))
        assertEquals("start",run.nextAction(after).purpose)
        assertEquals(11,owner.getInt("picked"))
        assertEquals(32,survivor.getInt("picked"))
        assertFalse(run.s.has("egoIntent"))
        assertEquals("skipped",run.chosen())
        assertEquals(0,run.uses())
    }

    @Test fun unknownOrUndeliveredRestoreCannotReleaseTheOriginalIntent() {
        for(delivered in listOf(false,true)) {
            val owner=slot(1,caster)
            val departing=guard(slot(2,captain))
            val survivor=slot(3,10614)
            val run=Run(rule=CruiseEgoRule(caster,egoId,mode=CruiseEgoMode.StableOverclock))
            cancelledStablePreview(run,owner,departing,survivor,delivered=delivered)
            val after=ego(board(1,owner,survivor).put("waveIndex",0),owner,form="StableOverclock")
            if(delivered)after.getJSONObject("ego").getJSONArray("slots").getJSONObject(0)
                .getJSONArray("candidates").getJSONObject(0).remove("equippedKnown")
            repeat(14){assertNull("A closed drawer is not sufficient proof",run.tick(after))}
            assertTrue(run.s.has("egoIntent"))
            assertEquals("paused",run.s.optString("status"))
            assertEquals(0,run.uses())
        }
    }

    @Test fun restoreRejectsConflictingCaptureProvenance() {
        for(fault in listOf("epoch","wave","duplicate","conflictingPick","otherRestoreControl","everConfirmed")) {
            val owner=slot(1,caster)
            val departing=guard(slot(2,captain))
            val survivor=slot(3,10614)
            val run=Run(rule=CruiseEgoRule(caster,egoId,mode=CruiseEgoMode.StableOverclock))
            cancelledStablePreview(run,owner,departing,survivor)
            val after=ego(board(1,owner,survivor).put("waveIndex",0),owner,form="StableOverclock")
            val chain=after.getJSONObject("ego").getJSONArray("chain")
            when(fault) {
                "wave"->after.remove("waveIndex")
                "duplicate"->chain.put(JSONObject(chain.getJSONObject(0).toString()).put("unit",789))
                "conflictingPick"->chain.getJSONObject(0).put("selectedControl",999)
                "otherRestoreControl"->run.s.getJSONObject("egoIntent").put("restore",903)
                "everConfirmed"->run.s.getJSONObject("egoIntent").put("confirmEverRequested",true)
            }
            repeat(14){assertNull(fault,run.tick(after,displayEpoch=if(fault=="epoch")3 else 2))}
            assertTrue(fault,run.s.has("egoIntent"))
            assertEquals(fault,"paused",run.s.optString("status"))
        }
    }

    @Test fun originalLayoutReboundCannotBypassRestoreProof() {
        val owner=slot(1,caster)
        val departing=guard(slot(2,captain))
        val survivor=slot(3,10614)
        val run=Run(rule=CruiseEgoRule(caster,egoId,mode=CruiseEgoMode.StableOverclock))
        cancelledStablePreview(run,owner,departing,survivor,delivered=false)
        val smaller=ego(board(1,owner,survivor).put("waveIndex",0),owner,form="StableOverclock")
        assertNull(run.tick(smaller))
        val old=ego(board(1,owner,departing,survivor).put("waveIndex",0),owner,form="StableOverclock")
        repeat(14){assertNull("No Start from an old-layout rebound",run.tick(old))}
        assertTrue(run.s.has("egoIntent"))
        assertEquals("paused",run.s.optString("status"))
    }

    @Test fun changedOriginalSkillAfterTheRestorePairCannotBeAdoptedOrStarted() {
        val owner=slot(1,caster)
        val departing=guard(slot(2,captain))
        val survivor=slot(3,10614)
        val run=Run(rule=CruiseEgoRule(caster,egoId,mode=CruiseEgoMode.StableOverclock))
        cancelledStablePreview(run,owner,departing,survivor)
        val after=ego(board(1,owner,survivor).put("waveIndex",0),owner,form="StableOverclock")
        assertNull(run.tick(after))
        assertNull(run.tick(after))
        assertFalse(run.s.has("egoIntent"))
        assertTrue(run.s.has(BattleSlotTopology.RECOVERY))
        owner.put("picked",12)
        val different=ego(board(1,owner,survivor).put("waveIndex",0),owner,form="StableOverclock")
        different.getJSONObject("ego").getJSONArray("slots").getJSONObject(0).put("selectedSkill",caster*100+2)
        repeat(20){assertNull("Do not replace the positively restored ordinary skill",run.tick(different))}
        assertEquals("paused",run.s.optString("status"))
        assertTrue(run.s.optString("label").contains("恢复后原技能"))
        assertEquals(12,owner.getInt("picked"))
    }

    @Test fun manualInputDuringRestoreRemainsProtectedAcrossAnInactiveSlotAndReplacement() {
        val owner=slot(1,caster)
        val departing=guard(slot(2,captain))
        val survivor=slot(3,10614).put("picked",32)
        val run=Run(rule=CruiseEgoRule(caster,egoId,mode=CruiseEgoMode.StableOverclock))
        cancelledStablePreview(run,owner,departing,survivor)
        val manualAt=run.at+10
        val reserve=slot(2,captain,unit=777,view=2)
        val after=ego(board(1,owner,reserve,inactive(survivor,staggered=true)).put("waveIndex",0),
            owner,form="StableOverclock")
        repeat(20){assertNull("Do not resend P, restore, or Start after a manual choice",run.tick(after,manualAt=manualAt))}
        assertFalse(run.s.has("egoIntent"))
        assertEquals("paused",run.s.optString("status"))
        assertTrue(run.s.optString("label").contains("手动"))
        assertEquals(11,owner.getInt("picked"))
        assertEquals(21,reserve.getInt("picked"))
        assertEquals(0,run.uses())
    }

    @Test fun shortReadThenReboundCannotActOnAnUnprovenRestoreAndChangedOrdinaryCard() {
        val owner=slot(1,caster)
        val departing=guard(slot(2,captain))
        val survivor=slot(3,10614)
        val run=Run(rule=CruiseEgoRule(caster,egoId,mode=CruiseEgoMode.StableOverclock))
        cancelledStablePreview(run,owner,departing,survivor,delivered=false)
        val partial=ego(board(1,owner,survivor,reported=3).put("waveIndex",0),owner,form="StableOverclock")
        assertNull(run.tick(partial))
        assertTrue("A partial board cannot settle the prior E.G.O. intent",run.s.has("egoIntent"))
        owner.put("picked",12)
        val rebound=ego(board(1,owner,departing,survivor).put("waveIndex",0),owner,form="StableOverclock")
        rebound.getJSONObject("ego").getJSONArray("slots").getJSONObject(0).put("selectedSkill",caster*100+2)
        repeat(8){assertNull("Unread frame and old topology do not restore exact original attack",run.tick(rebound))}
    }
    @Test fun tornCaptureThenProvedExactOrdinaryReboundCanContinue() {
        val owner=slot(1,caster)
        val departing=guard(slot(2,captain))
        val survivor=slot(3,10614)
        val run=Run(rule=CruiseEgoRule(caster,egoId,mode=CruiseEgoMode.StableOverclock))
        cancelledStablePreview(run,owner,departing,survivor,delivered=true)
        val partial=ego(board(1,owner,survivor,reported=3).put("waveIndex",0),owner,form="StableOverclock")
        assertNull(run.tick(partial))
        assertTrue("A partial board cannot settle the prior E.G.O. intent",run.s.has("egoIntent"))
        val rebound=ego(board(1,owner,departing,survivor).put("waveIndex",0),owner,form="StableOverclock")
        assertNull(run.tick(rebound))
        assertTrue(run.s.has("egoIntent"))
        assertEquals("start",run.nextAction(rebound).purpose)
        assertEquals("skipped",run.chosen())
        assertEquals(0,run.uses())
    }
}
