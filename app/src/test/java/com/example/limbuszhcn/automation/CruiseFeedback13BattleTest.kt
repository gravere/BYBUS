package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Redacted structural replay: after delivered P, R3 retained selected/end flags,
 *  lost the operation bar, and did not publish an automatic Start. */
class CruiseFeedback13BattleTest {
    private val after = 100_000L
    private val touch = after + 2_087L
    private fun state(): JSONObject {
        val s = JSONObject().put("status", "running").put("turns", 28)
            .put("pending", JSONObject().put("id", "select").put("pid", 12)
                .put("purpose", "select").put("createdAt", after - 120).put("generation", 40)
                .put("battleController", 54).put("battleRound", 3).put("displayEpoch", 1))
        assertTrue(CruiseReceipts.settle(s, JSONObject().put("id", "select")
            .put("attempted", true).put("delivered", true).put("at", after)))
        return s
    }

    private fun frame(n: Long, at: Long, round: Int = 3, manualAt: Long = touch,
                      mode: String = "animation", epoch: Int = 1): CruiseFrame {
        val rawControls = JSONArray()
        val controls = mutableListOf<CruiseControl>()
        if (mode != "empty") {
            val decorate = CruiseControl(8, "Battle/AnimationControl", emptyList(), 120.0, 160.0)
            controls += decorate
            rawControls.put(JSONObject().put("id", decorate.id).put("path", JSONArray().put("Battle").put("AnimationControl"))
                .put("enabled", true).put("located", true).put("centered", true))
        }
        if (mode in setOf("ready", "disabledStart", "ambiguousStart")) {
            val start = CruiseControl(5, "Battle/Start", emptyList(), 220.0, 190.0, "battle_start")
            val enabled = mode != "disabledStart"
            if (enabled) controls += start
            if (mode == "ambiguousStart") controls += start.copy(id = 6)
            for (id in if (mode == "ambiguousStart") listOf(5, 6) else listOf(5))
                rawControls.put(JSONObject().put("id", id).put("role", start.role)
                    .put("path", JSONArray().put("Battle").put("Start")).put("enabled", enabled)
                    .put("located", true).put("centered", true))
        }
        val battle = JSONObject().put("active", true).put("supported", true).put("turnKnown", true)
            .put("round", round).put("controllerId", 54).put("slotCount", 7).put("listedSlots", 12).put("barRead", 7)
            .put("selectedAll", true).put("endEnabled", true).put("defenseComplete", false).put("defenseSlots", JSONArray())
        if (mode == "ego") battle.put("ego", JSONObject().put("open", true))
        val raw = JSONObject().put("pid", 12).put("generation", n).put("status", "observing")
            .put("focused", true).put("displayEpoch", epoch).put("capturedElapsed", at).put("receivedElapsed", at)
            .put("battle", battle).put("controls", rawControls).put("lastUserInput", JSONObject().put("at", manualAt))
        return CruiseFrame(12,n,at,2800,1260,controls,"battle",raw)
    }

    @Test fun feedback13SelectionClockDoesNotCountAHiddenBarDuringTheSameTurnAnimation() {
        val s = state()
        for (n in 1L..80) {
            val at = touch + 500 + n * 750
            assertNull("must not issue P or Start in animation", CruiseBattle.next(s, frame(40+n,at), at))
            assertEquals("generation "+(40+n), "running", s.getString("status"))
        }
        assertEquals(28, s.getInt("turns"))
        assertFalse(s.has("battleStartEvidence"))
        val at = touch + 61_000
        assertNull(CruiseBattle.next(s, frame(121,at,round=4,mode="ready"), at))
        assertEquals("ready", s.getString("battlePhase"))
        assertFalse(s.has(CruiseBattleWait.KEY))
        assertEquals(28, s.getInt("turns"))
    }

    @Test fun trueStallWithoutFreshManualAndHiddenBarEvidenceStillPauses() {
        for (mode in listOf("noManual", "empty", "disabledStart", "ambiguousStart", "foreignEpoch")) {
            val s = state()
            for (n in 1L..15) {
                val at = touch + n * 750
                assertNull(mode, CruiseBattle.next(s, frame(40+n,at,
                    manualAt = if (mode == "noManual") after-1 else touch,
                    mode = if (mode in setOf("noManual","foreignEpoch")) "animation" else mode,
                    epoch = if (mode == "foreignEpoch") 2 else 1), at))
                if (s.optString("status") == "paused") break
            }
            assertEquals(mode, "paused", s.getString("status"))
            assertEquals(mode, "unchanged", s.getJSONObject(CruiseBattleWait.KEY).optString("limit"))
        }
    }

    @Test fun transientReturnOfStartDoesNotReplayAndASustainedReadyBarReturnsToThePlanner() {
        val s = state()
        for (n in 1L..2) {
            val at = touch + n * 740
            assertNull(CruiseBattle.next(s,frame(40+n,at),at))
        }
        val first = touch+2220
        assertNull("single visible Start is a transient frame", CruiseBattle.next(s,frame(43,first,mode="ready"),first))
        val hidden = touch+2960
        assertNull(CruiseBattle.next(s,frame(44,hidden),hidden))
        val ready = touch+3700
        assertNull(CruiseBattle.next(s,frame(45,ready,mode="ready"),ready))
        val second = touch+4440
        assertEquals("start", CruiseBattle.next(s,frame(46,second,mode="ready"),second)?.purpose)
        assertEquals(28, s.getInt("turns")) // only the issued receipt can count
    }

    @Test fun passiveAnimationHasADeadlineEvenWhenTheRendererKeepsPublishingFrames() {
        val s = state()
        for (n in 1L..130) {
            val at = touch + n * 740
            assertNull(CruiseBattle.next(s,frame(40+n,at),at))
            if (s.optString("status") == "paused") {
                assertTrue("past usual 6-second timeout but bounded", at-after in 90_000..91_000)
                assertEquals(28,s.getInt("turns"))
                return
            }
        }
        fail("waiting indefinitely must not leave cruise running")
    }
}
