package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseReceiptsTest {
    private fun task() = JSONObject().put("turns", 3).put("pending", JSONObject().put("id", "a").put("purpose", "start"))
    @Test fun missingOrUnrelatedReceiptsKeepUncertaintyAcrossPause() {
        val state = task()
        assertFalse(CruiseReceipts.settle(state, null))
        assertFalse(CruiseReceipts.settle(state, JSONObject().put("id", "other").put("delivered", true)))
        assertTrue(state.has("pending")); assertEquals(3, state.getInt("turns"))
    }
    @Test fun resumedReceiptIsCountedOnlyOnce() {
        val state = task(); val receipt = JSONObject().put("id", "a").put("delivered", true)
        assertTrue(CruiseReceipts.settle(state, receipt)); assertEquals(4, state.getInt("turns"))
        assertTrue(CruiseReceipts.settle(state, receipt)); assertEquals(4, state.getInt("turns"))
        assertFalse(state.has("pending"))
    }
    @Test fun rejectedInputDoesNotCountAsProgress() {
        val state = task()
        assertTrue(CruiseReceipts.settle(state, JSONObject().put("id", "a").put("delivered", false)))
        assertEquals(3, state.getInt("turns")); assertFalse(state.has("pending"))
    }
    @Test fun pauseBeforeGuestConsumesRequestCanResumeWithoutCountingAStart() {
        val state = task()
        val cancelled = CruiseReceipts.cancellation(state)
        assertTrue(cancelled.getBoolean("cancelled"))
        assertTrue(state.has("pending"))
        val receipt = JSONObject().put("id", cancelled.getString("id")).put("delivered", false)
        assertTrue(CruiseReceipts.settle(state, receipt))
        assertEquals(3, state.getInt("turns"))
        assertFalse(state.has("pending"))
    }
    @Test fun cancellationDoesNotDiscardAnAlreadyDeliveredReceipt() {
        val state = task()
        CruiseReceipts.cancellation(state)
        val receipt = JSONObject().put("id", "a").put("delivered", true)
        assertTrue(CruiseReceipts.settle(state, receipt))
        assertEquals(4, state.getInt("turns"))
        assertTrue(CruiseReceipts.settle(state, receipt))
        assertEquals(4, state.getInt("turns"))
    }
    private fun navigationTask()=JSONObject().put("pending",JSONObject().put("id","n").put("pid",12)
        .put("generation",1).put("createdAt",1000).put("path","UI/Drive").put("purpose","plan_navigate"))
    private fun newerFrame()=CruiseFrame(12,2,2000,1200,800,
        listOf(CruiseControl(1,"UI/Drive",emptyList(),500.0,600.0)),"drive",JSONObject().put("focused",true))
    private fun rejectedNavigation()=JSONObject().put("id","n").put("delivered",false).put("attempted",false)
    @Test fun rejectedNavigationHasABoundedRetryAndFreshDelay() {
        val s=navigationTask()
        repeat(3){assertTrue(CruiseReceipts.retryNavigation(s,newerFrame(),rejectedNavigation(),2000))}
        assertEquals(4000L,s.getLong("nextActionAt"))
        assertFalse(CruiseReceipts.retryNavigation(s,newerFrame(),rejectedNavigation(),2000))
    }
    @Test fun navigationRetryCannotRepeatSpendingPartialInputOrAChangedSession() {
        for(purpose in listOf("plan_refill","plan_daily_entry","plan_module","plan_reward","recover")) {
            val s=navigationTask();s.getJSONObject("pending").put("purpose",purpose)
            assertFalse(CruiseReceipts.retryNavigation(s,newerFrame(),rejectedNavigation(),2000))
        }
        assertFalse(CruiseReceipts.retryNavigation(navigationTask(),newerFrame(),rejectedNavigation().put("attempted",true),2000))
        assertFalse(CruiseReceipts.retryNavigation(navigationTask(),newerFrame().copy(pid=13),rejectedNavigation(),2000))
        // generation is the UI epoch, not a frame counter: build 185 allows a rejected,
        // never-attempted navigation to be replanned in the same epoch after its delay.
        assertFalse(CruiseReceipts.retryNavigation(navigationTask(),newerFrame().copy(generation=0),rejectedNavigation(),2000))
        val f=newerFrame();f.raw.put("lastUserInput",JSONObject().put("at",1500))
        assertFalse(CruiseReceipts.retryNavigation(navigationTask(),f,rejectedNavigation(),2000))
        f.raw.remove("lastUserInput");f.raw.put("focused",false)
        assertFalse(CruiseReceipts.retryNavigation(navigationTask(),f,rejectedNavigation(),2000))
    }
    @Test fun replacedRewardSheetReplansWithoutReplayingItsObsoleteConfirm() {
        val state=navigationTask().put("planNavigation",JSONObject().put("path","UI/Drive"))
        val current=newerFrame().copy(controls=listOf(CruiseControl(2,"UI/FloorReward/Card",emptyList(),300.0,400.0)))
        val receipt=rejectedNavigation().put("reason","target_missing")
        assertTrue(CruiseReceipts.retryNavigation(state,current,receipt,2200))
        assertTrue(CruiseReceipts.settle(state,receipt))
        assertFalse(state.has("pending"));assertFalse(state.has("planNavigation"))
        assertEquals(4200L,state.getLong("nextActionAt"))
        assertFalse(CruiseReceipts.retryNavigation(navigationTask(),current,rejectedNavigation().put("reason","unknown"),2200))
    }
    @Test fun missingNavigationNeverRetriesWithAnUnconfirmedTransaction() {
        val current=newerFrame().copy(controls=emptyList())
        for(key in listOf("planTransaction","shopTransaction","mirrorRewardTx")) {
            val state=navigationTask().put(key,JSONObject().put("phase","sent"))
            val receipt=rejectedNavigation().put("reason","target_missing")
            assertFalse(CruiseReceipts.retryNavigation(state,current,receipt,2200))
            CruiseReceipts.settle(state,receipt)
            assertEquals("sent",state.getJSONObject(key).getString("phase"))
        }
    }
}
