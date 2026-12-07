package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseBattleReceiptTest {
    private fun state()=JSONObject().put("status","running").put("turns",4).put("pending",JSONObject()
        .put("id","start-1").put("purpose","start").put("pid",12).put("displayEpoch",1)
        .put("generation",20).put("createdAt",1000).put("battleController",44).put("battleRound",3))
    private fun receipt()=JSONObject().put("id","start-1").put("delivered",false).put("attempted",true)
        .put("reason","touch_cancelled").put("at",2200)
    private fun frame(generation:Long=21,round:Int=3,bar:Boolean=true,ended:Boolean=false)=CruiseFrame(
        12,generation,3000,1600,720,
        if(ended)listOf(CruiseControl(2,"Map Canvas/MirrorDungeonFloorUI_ScrollRect/MirrorDungeonNodeUI",emptyList(),10.0,10.0))
        else if(bar)listOf(CruiseControl(1,"Battle/Start",emptyList(),10.0,10.0,role="battle_start")) else emptyList(),
        "battle",JSONObject().put("privateDisplay",true).put("displayEpoch",1)
            .put("battle",JSONObject().put("active",!ended).put("controllerId",44).put("turnKnown",true).put("round",round)))
    private fun begin(s:JSONObject=state()):JSONObject {
        assertTrue(CruiseBattleReceipt.begin(s,frame(),receipt(),3000))
        CruiseReceipts.settle(s,receipt())
        assertFalse(s.has("pending"));assertEquals(4,s.getInt("turns"))
        return s
    }
    @Test fun cancelledUpCanBeReconciledByActualBattleCompletionWithoutReplayingStart() {
        val s=begin();CruiseBattleReceipt.next(s,frame(22,ended=true),3200)
        assertFalse(s.has(CruiseBattleReceipt.KEY));assertEquals(5,s.getInt("turns"))
        assertEquals("battle_ended",s.getJSONObject("battleStartEvidence").getString("result"))
        CruiseBattleReceipt.next(s,frame(23,ended=true),3300);assertEquals(5,s.getInt("turns"))
        assertFalse(receipt().getBoolean("delivered"))
    }
    @Test fun hiddenBarMustRemainAbsentAcrossFreshFramesBeforeAcceptingAnimation() {
        val s=begin();CruiseBattleReceipt.next(s,frame(22,bar=false),3200)
        CruiseBattleReceipt.next(s,frame(22,bar=false),3800);assertEquals(4,s.getInt("turns"))
        CruiseBattleReceipt.next(s,frame(23,bar=false),3900);assertEquals(5,s.getInt("turns"))
    }
    @Test fun unchangedOrUnknownBattlePausesWithoutCountingOrRetrying() {
        val s=begin();CruiseBattleReceipt.next(s,frame(23),11001)
        assertEquals("paused",s.getString("status"));assertEquals(4,s.getInt("turns"))
        assertTrue(s.has(CruiseBattleReceipt.KEY));assertFalse(s.has("pending"))
    }
    @Test fun networkRecoveryPreservesTheUncertainBattleAndDoesNotSpendItsDeadline() {
        val s=begin()
        fun network(at:Long,connecting:Boolean)=frame(at,bar=false).let { base ->
            base.raw.put("models",org.json.JSONArray().put(JSONObject().put("type","NetworkingUI")
                .put("instance",77).put("errorActive",!connecting).put("connecting",connecting)
                .put("retry",8).put("retryEnabled",true)))
            base.copy(elapsed=at,controls=listOf(CruiseControl(8,"Canvas/NetworkingUI/Retry",emptyList(),10.0,10.0)))
        }
        val reconnect=CruisePopups.next(s,network(3500,false),3500)
        assertTrue(reconnect.handled);assertEquals(CruisePopups.RECONNECT,reconnect.action?.purpose)
        s.put("pending",JSONObject().put("id","retry-1").put("purpose",CruisePopups.RECONNECT)
            .put("pid",12).put("createdAt",3500))
        CruiseReceipts.settle(s,JSONObject().put("id","retry-1").put("delivered",true).put("at",3600))
        for(at in listOf(4000L,15000L,45000L)) {
            assertTrue(CruisePopups.next(s,network(at,true),at).handled)
            assertTrue(s.has(CruiseBattleReceipt.KEY));assertEquals(4,s.getInt("turns"))
        }
        val recovered=frame(46000).copy(elapsed=46000)
        assertFalse(CruisePopups.next(s,recovered,46000).handled)
        CruiseBattleReceipt.next(s,recovered,46000)
        assertEquals("running",s.getString("status"));assertEquals(4,s.getInt("turns"))
        assertEquals(500,CruiseWaitClock.elapsed(s,3000,46000))
        CruiseBattleReceipt.next(s,frame(47000,round=4).copy(elapsed=47000),47000)
        assertFalse(s.has(CruiseBattleReceipt.KEY));assertEquals(5,s.getInt("turns"))
    }
    @Test fun nextRoundInTheSameControllerIsProgressButAReusedDifferentControllerIsNot() {
        val s=begin();CruiseBattleReceipt.next(s,frame(22,round=4),3200);assertEquals(5,s.getInt("turns"))
        val other=begin();val changed=frame(22,round=4);changed.raw.getJSONObject("battle").put("controllerId",45)
        CruiseBattleReceipt.next(other,changed,3200);assertEquals(4,other.getInt("turns"))
    }
    @Test fun manualTouchDisplayChangeTruncationOrOldFrameCannotProveTheResult() {
        for(kind in listOf("touch","display","truncated","old")) {
            val s=begin();val f=frame(if(kind=="old")20 else 22,ended=true)
            when(kind) {
                "touch"->f.raw.put("lastUserInput",JSONObject().put("at",1500))
                "display"->f.raw.put("displayEpoch",2)
                "truncated"->f.raw.put("truncated",true)
            }
            CruiseBattleReceipt.next(s,f,3200);assertEquals(kind,4,s.getInt("turns"))
        }
    }
    private fun stalled(): JSONObject = state().also { state ->
        state.getJSONObject("pending").put("control", 1).put("path", "Battle/Start")
        val result = receipt().put("reason", "game_frames_stalled")
        assertTrue(CruiseBattleReceipt.begin(state, frame(), result, 3000))
        CruiseReceipts.settle(state, result)
    }

    private fun readyFrame(generation: Long, at: Long, frames: Long, round: Int = 3): CruiseFrame =
        frame(generation, round = round).copy(elapsed = at).also { f ->
            f.raw.put("displayFrames", frames).put("displayLastFrameElapsed", at - 100)
            f.raw.getJSONObject("battle").put("supported", true).put("selectedAll", true).put("endEnabled", true)
        }

    @Test fun issue111FrameStallWaitsForFreshRenderingThenReplansSameReadyRoundOnlyOnce() {
        val state = stalled()
        assertNull(CruiseBattleReceipt.next(state, readyFrame(22, 3000, 79).also {
            it.raw.put("displayLastFrameElapsed", 2100)
        }, 10_000))
        assertEquals("running", state.optString("status"))
        val recovered = readyFrame(24, 17_000, 90)
        assertNull(CruiseBattleReceipt.next(state, recovered, 17_000))
        assertNull(CruiseBattleReceipt.next(state, recovered, 17_800))
        val next = CruiseBattleReceipt.next(state, readyFrame(25, 17_900, 93), 17_900)
        assertEquals("start", next?.purpose)
        assertEquals("Battle/Start", next?.control?.path)
        assertEquals(4, state.getInt("turns"))
        assertFalse(state.has(CruiseBattleReceipt.KEY))
        state.put(CruiseBattleReceipt.KEY, stalled().getJSONObject(CruiseBattleReceipt.KEY))
        assertNull(CruiseBattleReceipt.next(state, readyFrame(26, 18_100, 95), 18_100))
        assertNull(CruiseBattleReceipt.next(state, readyFrame(27, 19_000, 98), 19_000))
        assertEquals(4, state.getInt("turns"))
    }

    @Test fun recoveredAdvanceConfirmsWithoutRetryAndUnknownResultStillPauses() {
        val state = stalled()
        assertNull(CruiseBattleReceipt.next(state, readyFrame(22, 17_000, 90, round = 4), 17_000))
        assertEquals(5, state.getInt("turns"))
        assertEquals("next_round", state.getJSONObject("battleStartEvidence").getString("result"))
        val unknown = stalled()
        assertNull(CruiseBattleReceipt.next(unknown, readyFrame(22, 38_001, 91).also {
            it.raw.getJSONObject("battle").put("turnKnown", false)
        }, 38_001))
        assertEquals("paused", unknown.getString("status"))
        assertEquals(4, unknown.getInt("turns"))
    }

    @Test fun recoveredButCoveredChangedOrUnknownStartIsNotRetried() {
        for (kind in listOf("popup", "display", "manual", "round", "target", "draw")) {
            val state = stalled()
            assertNull(CruiseBattleReceipt.next(state, readyFrame(22, 17_000, 90), 17_000))
            var frame = readyFrame(23, 17_900, 93)
            when (kind) {
                "popup" -> frame = frame.copy(controls = frame.controls +
                    CruiseControl(2, "Battle/Popup(Clone)", emptyList(), 3.0, 3.0))
                "display" -> frame.raw.put("displayEpoch", 2)
                "manual" -> frame.raw.put("lastUserInput", JSONObject().put("at", 16_000))
                "round" -> frame.raw.getJSONObject("battle").put("turnKnown", false)
                "target" -> frame = frame.copy(controls = listOf(frame.controls.first().copy(id = 2)))
                "draw" -> frame.raw.put("displayFrames", 90)
            }
            assertNull(kind, CruiseBattleReceipt.next(state, frame, 17_900))
            assertEquals(kind, 4, state.getInt("turns"))
            assertTrue(kind, state.has(CruiseBattleReceipt.KEY))
        }
    }

    @Test fun purchasesAndUntouchedOrUnrelatedReceiptsNeverEnterBattleReconciliation() {
        for(purpose in listOf("plan_shop_buy","plan_refill","plan_mirror_receive","select")) {
            val s=state();s.getJSONObject("pending").put("purpose",purpose)
            assertFalse(CruiseBattleReceipt.begin(s,frame(),receipt(),3000))
        }
        assertFalse(CruiseBattleReceipt.begin(state(),frame(),receipt().put("attempted",false),3000))
        assertFalse(CruiseBattleReceipt.begin(state(),frame(),receipt().put("id","another"),3000))
    }
}
