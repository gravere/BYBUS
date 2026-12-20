package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseBattleWaitTest {
    private val sent = 15_483_285L
    private fun state(purpose: String = "start"): JSONObject {
        val pending = JSONObject().put("id", "one").put("pid", 30824).put("createdAt", sent - 130)
            .put("generation", 3630).put("battleController", 7649902).put("battleRound", 3).put("purpose", purpose)
        return JSONObject().put("status", "running").put("pending", pending).also {
            CruiseReceipts.settle(it, JSONObject().put("id", "one").put("at", sent).put("delivered", true))
        }
    }
    private fun frame(gen: Long, at: Long, draws: Long, turn: Int = 3, selected: Boolean = true) =
        CruiseFrame(30824, gen, at, 1600, 709, listOf(CruiseControl(2, "BattleUI/Start", emptyList(),
            100.0, 100.0, "battle_start")), "battle", JSONObject().put("privateDisplay", true)
            .put("displayEpoch", 12884901894L).put("displayFrames", draws).put("displayLastFrameElapsed", at - 66)
            .put("capturedElapsed", at).put("battle", JSONObject().put("controllerId", 7649902)
                .put("active", true).put("turnKnown", true).put("round", turn).put("selectedAll", selected)
                .put("endEnabled", selected).put("supported", true)))

    @Test fun backgroundGap136DoesNotPauseOrStartTwice() {
        val s = state()
        val stale = frame(3631, 15_482_894, 51136)
        assertFalse(CruisePacing.fresh(s.put("lastInput", JSONObject().put("delivered", true).put("at", sent)), stale))
        val recovery = frame(3632, 15_491_185, 51140)
        assertNull(CruiseBattle.next(s, recovery, sent + 8_300))
        assertNull(CruiseBattle.next(s, recovery, sent + 9_100))
        assertEquals("running", s.getString("status"))
        assertEquals(1, s.getJSONObject(CruiseBattleWait.KEY).getInt("samples"))
        val animation = frame(3633, 15_492_011, 51143).copy(controls = emptyList())
        assertNull(CruiseBattle.next(s, animation, sent + 9_300))
        assertEquals("ready", s.getString("battlePhase"))
        assertEquals(1, s.getInt("turns"))
        assertFalse(s.has(CruiseBattleWait.KEY))
    }

    @Test fun provesNextRoundEvenIfSelectedBarIsAlreadyBack() {
        val s = state()
        assertNull(CruiseBattle.next(s, frame(3632, sent + 9_100, 51140, turn = 4), sent + 9_200))
        assertEquals("ready", s.getString("battlePhase"))
        assertEquals(1, s.getInt("turns"))
    }

    @Test fun unchangedFreshDrawsStillPauseAndBoundStaleOrDuplicateFrames() {
        val running = state()
        for (step in 1L..12) {
            val t = sent + 800 * step
            assertNull(CruiseBattle.next(running, frame(3631 + step, t, 51136 + step), t))
            if (running.getString("status") == "paused") break
        }
        assertEquals("paused", running.getString("status"))
        assertEquals("unchanged", running.getJSONObject(CruiseBattleWait.KEY).getString("limit"))
        val stalled = state()
        for (step in 1L..13) {
            val t = sent + 800 * step
            assertNull(CruiseBattle.next(stalled, frame(3631 + step, t, 51137), t))
        }
        assertEquals("running", stalled.getString("status"))
        assertNull(CruiseBattle.next(stalled, frame(3700, sent + 36_000, 51137), sent + 36_000))
        assertEquals("paused", stalled.getString("status"))
        assertEquals("stalled", stalled.getJSONObject(CruiseBattleWait.KEY).getString("limit"))
    }

    @Test fun backgroundDisplayRecreationStartsItsOwnDrawCountWithoutReplayingTheHand() {
        val s=state("select")
        val check=s.getJSONObject(CruiseBattleWait.KEY)
        for(step in 1L..6) {
            val t=sent+800*step
            assertFalse(CruiseBattleWait.expired(s,frame(3630+step,t,51136+step),t,6000))
        }
        val original=check.getLong("after")
        // ImageReader.frames starts over when Android hands off to a new display.
        val epoch=12884901894L+(1L shl 32)
        fun next(step:Long,draws:Long) {
            val t=sent+800*step
            val f=frame(3630+step,t,draws)
            f.raw.put("displayEpoch",epoch)
            assertFalse(CruiseBattleWait.expired(s,f,t,6000))
        }
        next(7,1)
        assertEquals(epoch,check.getLong("epoch"))
        assertEquals(0,check.getLong("observedMs"))
        next(8,1)
        assertEquals(3637,check.getLong("generation"))
        next(9,2)
        assertEquals(1600,check.getLong("observedMs"))
        assertEquals(original,check.getLong("after"))
        assertEquals("selecting",s.getString("battlePhase"))
    }

    @Test fun pausedResponseIsNotTheNewWindowsTimeoutAndZeroDrawIsNotEvidence() {
        val s=state("select")
        val check=s.getJSONObject(CruiseBattleWait.KEY)
        check.put("limit","unchanged").put("observedMs",6606L).put("draws",4062)
            .put("sample",sent+6606L).put("epoch",1L)
        s.put("phaseSince",sent+7000L)
        val empty=frame(3640,sent+8000L,0)
        assertFalse(CruiseBattleWait.expired(s,empty,sent+8000L,6000))
        assertEquals(3630,check.getLong("generation"))
        val resumed=frame(3641,sent+8800L,43)
        assertFalse(CruiseBattleWait.expired(s,resumed,sent+8800L,6000))
        assertFalse(check.has("limit"))
        assertEquals(0L,check.getLong("observedMs"))
        assertEquals(43L,check.getLong("draws"))
    }

    @Test fun selectAndNetworkWaitsUseTheSameEvidenceClock() {
        val s = state("select")
        CruiseWaitClock.observe(s, true, sent + 100)
        CruiseWaitClock.observe(s, false, sent + 40_000)
        val f = frame(3633, sent + 40_500, 51144, selected = false)
        assertNull(CruiseBattle.next(s, f, sent + 40_600))
        assertEquals("running", s.getString("status"))
        s.getJSONObject(CruiseBattleWait.KEY).put("limit", "unknown").put("text", "PRIVATE_TEXT")
        val evidence = CruiseDiagnostics.snapshot(s, f.raw, null, null, sent + 40_700)
        assertFalse(evidence.getJSONObject("battleResponse").has("limit"))
        assertFalse(evidence.toString().contains("PRIVATE_TEXT"))
    }

    @Test fun singleUnboundBarOrDuplicateDoesNotFinishTheSameTurn() {
        val s=state()
        fun poll(gen:Long,offset:Long,gone:Boolean) {
            val f=frame(gen,sent+offset,gen)
            f.raw.getJSONObject("battle").put("barRead",if(gone)1 else 7)
            assertNull(CruiseBattle.next(s,if(gone)f.copy(controls=emptyList()) else f,sent+offset))
        }
        poll(3631,350,true)
        poll(3631,550,true)
        assertEquals("await_transition",s.getString("battlePhase"))
        poll(3632,780,false)
        poll(3633,1360,true)
        assertEquals("await_transition",s.getString("battlePhase"))
        poll(3634,1930,true)
        assertEquals("ready",s.getString("battlePhase"))
        assertEquals(1,s.getInt("turns"))
    }

    @Test fun retryMustSeeANewCaptureTakenAfterTheRejection() {
        val s=state().put("lastInput",JSONObject().put("purpose","battle_smart").put("attempted",false)
            .put("pid",30824).put("at",sent).put("generation",3630))
        assertFalse(CruisePacing.fresh(s,frame(3630,sent+300,12)))
        assertFalse(CruisePacing.fresh(s,frame(3631,sent-1,13)))
        assertTrue(CruisePacing.fresh(s,frame(3631,sent+1,13)))
        val stale=JSONObject().put("pid",30824).put("generation",4).put("status","observing")
            .put("capturedElapsed",sent-4200).put("receivedElapsed",sent-1)
        assertFalse(CruiseFrame.current(stale,sent))
        assertTrue(CruiseFrame.current(stale.put("capturedElapsed",sent-700),sent))
    }
}
