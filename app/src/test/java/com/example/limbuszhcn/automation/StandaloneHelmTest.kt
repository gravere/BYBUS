package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class StandaloneHelmTest {
    private fun hand(at: Long, id: Int = 55, pid: Int = 11, round: Int = 1, draws: Int = 0): CruiseFrame {
        val b = JSONObject().put("active", true).put("supported", true).put("controllerId", id)
            .put("turnKnown", true).put("round", round).put("selectedAll", false).put("endEnabled", false)
        val raw = JSONObject().put("battle", b).put("capturedElapsed", at).put("focused", draws == 0)
            .put("privateDisplay", draws > 0).put("displayFrames", draws).put("displayLastFrameElapsed", at)
            .put("displayEpoch", 2)
        val p = CruiseControl(123, "Battle/Win", listOf("胜率"), 20.0, 50.0, "battle_winrate")
        return CruiseFrame(pid, 5L, at, 1600, 900, listOf(p), "Battle", raw)
    }

    private fun session() = JSONObject().put("id", "helm").put("status", "running").put("smartOnly", true)
        .put("policy", "winrate").put("turns", 3).put("seenBattle", true)
        .put("battleOptions", CruiseBattleOptions(smart = SmartPolicy(enabled = true)).json())
        .put("checkpoint", hand(1000, 44, round = 3).checkpoint())
        .put("battlePhase", "await_transition").put("smartHand", JSONObject().put("scope", "11/44/3"))
        .put("egoLedger", JSONObject()).put("defenseRunScope", "old")
        .put(CruiseBattleWait.KEY, JSONObject().put("start", true))
        .put("lastInput", JSONObject().put("purpose", "start"))

    @Test fun resultRetiresOldControllerEvenWhenRecoveryWasArmed() {
        for (type in listOf("MainUI.BattleResultUIPanel", "AskAfterDefeatBattlePopup")) {
            val s = session()
            val f = hand(1300, 44, round = 3)
            f.raw.put("models", JSONArray().put(JSONObject().put("type", type)))
            assertTrue(CruiseResume.begin(s, f, null, 1200, automatic = true))
            assertTrue(s.has("battleRejoin"))
            assertNull(CruiseResume.next(s, f, 1300))
            assertEquals("waiting", s.optString("status"))
            assertTrue(s.optBoolean("smartBetweenBattles"))
            assertTrue(SmartBattle.enabled(s))
            assertFalse(SmartBattle.canStart(f))
            for (k in listOf("battleRejoin", "checkpoint", "egoLedger", "defenseRunScope", "lastInput",
                "smartHand", CruiseBattleWait.KEY)) assertFalse(k, s.has(k))
            val next = hand(1500, 44)
            assertTrue(SmartBattle.canStart(next))
            CruisePlanRunner.observeCheckpoint(s, next)
            s.put("status", "running")
            assertEquals("select", CruiseBattle.next(s, next, 1500)?.purpose)
            assertEquals(3, s.getInt("turns"))
        }
    }

    @Test fun nextBattleWithoutAnObservedResultUsesFreshCardsAndNewController() {
        for (pid in listOf(11, 12)) {
            val s = session()
            val first = hand(1500, pid = pid)
            assertTrue(CruiseResume.begin(s, first, null, 1300, automatic = true))
            assertNull(CruiseResume.next(s, first, 1500))
            assertNull(CruiseResume.next(s, first, 1550))
            assertEquals(44, s.getJSONObject("checkpoint").getInt("battle"))
            assertTrue(s.has("battleRejoin"))
            assertNull(CruiseResume.next(s, hand(1700, pid = pid), 1700))
            assertEquals("running", s.getString("status"))
            assertFalse(CruiseResume.battleRecoveryPending(s))
            assertEquals(55, s.getJSONObject("checkpoint").getInt("battle"))
            assertEquals(pid, s.getJSONObject("checkpoint").getInt("pid"))
            assertNull(s.opt("smartHand"))
            assertTrue(SmartBattle.enabled(s))
            assertEquals("select", CruiseBattle.next(s, hand(1800, pid = pid), 1800)?.purpose)
        }
    }

    @Test fun neverCarryPendingStartThroughAControllerChangeOrConsumePausedState() {
        val s = session().put("pending", JSONObject().put("purpose", "start"))
        for (time in listOf(1200L, 1400L)) assertTrue(StandaloneHelm.hold(s, hand(time), time))
        assertTrue(s.has("pending"))
        s.remove("pending")
        s.put("status", "paused")
        for (time in listOf(1600L, 1800L)) assertTrue(StandaloneHelm.hold(s, hand(time), time))
        assertEquals("paused", s.optString("status"))
        assertEquals(44, s.getJSONObject("checkpoint").getInt("battle"))
        assertTrue(s.has("smartHand"))
    }

    @Test fun frozenOrAmbiguousSurfaceDoesNotRetireAnOldHand() {
        val s = session().put("battleNetworkInterrupted", hand(1000, 44).checkpoint())
        for (time in listOf(1200L, 1300L)) assertTrue(StandaloneHelm.hold(s, hand(time, draws = 4), time))
        assertTrue(s.has("egoLedger"))
        val cut = hand(1400, id = 0)
        cut.raw.getJSONObject("battle").put("active", false)
        assertTrue(StandaloneHelm.hold(s, cut, 1400))
        assertTrue(StandaloneHelm.hold(s, hand(1600, draws = 5), 1600))
        assertTrue(s.has("egoLedger"))
        assertTrue(StandaloneHelm.hold(s, hand(1700, draws = 6), 1700))
        assertFalse(s.has("egoLedger"))
        assertFalse(s.has("battleNetworkInterrupted"))
        assertEquals("running", s.optString("status"))
    }

    @Test fun sameBattleAndPlannedCruiseStillUseOriginalGuards() {
        val s = session()
        assertFalse(StandaloneHelm.hold(s, hand(1500, 44, round = 4), 1500))
        assertTrue(s.has("egoLedger"))
        s.put("plan", AutomationPlan(listOf(AutomationStep(AutomationJob.Mirror, 1)), AutomationBudget(0, 0)).json())
        assertFalse(StandaloneHelm.hold(s, hand(1700), 1700))
        assertTrue(CruiseResume.begin(s, hand(1800), null, 1800, automatic = true))
        assertNull(CruiseResume.next(s, hand(2000), 2000))
        assertEquals("paused", s.optString("status"))
        assertTrue(s.optString("label").contains("不是原战斗"))
    }
}
