package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusCruiseLifecycle
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CruiseBackgroundLifecycleTest {
    @Test fun onlyOneFailedResumeCanRebuildTheStalledBackgroundPresentation(){
        assertTrue(LimbusCruiseLifecycle.rebuildStalled(false,1,753L,3890505501L,3890548809L))
        assertFalse(LimbusCruiseLifecycle.rebuildStalled(true,1,753L,3890505501L,3890548809L))
        assertFalse(LimbusCruiseLifecycle.rebuildStalled(false,0,10L,1000L,20000L))
        assertFalse(LimbusCruiseLifecycle.rebuildStalled(false,1,10L,1000L,5000L))
        assertFalse(LimbusCruiseLifecycle.rebuildStalled(false,2,10L,1000L,20000L))
    }
    @Test fun displayRepairRequiresStoppedOwnerAndHasBoundedAttempts() {
        assertTrue(LimbusCruiseLifecycle.canRepair(true,true,false,false,0,3000,2000))
        assertFalse(LimbusCruiseLifecycle.canRepair(true,true,true,false,0,3000,2000))
        assertFalse(LimbusCruiseLifecycle.canRepair(false,true,false,false,0,3000,2000))
        assertFalse(LimbusCruiseLifecycle.canRepair(true,false,false,false,0,3000,2000))
        assertFalse(LimbusCruiseLifecycle.canRepair(true,true,false,true,0,3000,2000))
        assertFalse(LimbusCruiseLifecycle.canRepair(true,true,false,false,2,3000,2000))
        assertFalse(LimbusCruiseLifecycle.canRepair(true,true,false,false,1,1000,2000))
    }

    private fun background(pid:Int=13)=JSONObject().put("pid",pid).put("receivedElapsed",10000L)
        .put("privateDisplay",true)

    @Test fun automaticPauseKeepsOnlyItsExistingLeaseAcrossLongBackgroundSessions() {
        val w=CruiseBackgroundPauseWindow()
        assertFalse(w.keep("a",13,null,null,10000L))
        w.arm("a",13,background(),10000L)
        assertTrue(w.keep("a",13,parked(13,11000L),null,14000L))
        assertTrue(w.keep("a",13,null,null,135000L))
        w.arm("a",13,background().put("receivedElapsed",180000L),180000L)
        assertTrue(w.keep("a",13,null,null,309999L))
        // #138: the player returned ~10 min after the automatic pause.
        assertTrue(w.keep("a",13,null,null,610000L))
        assertTrue(w.keep("a",13,null,null,1809999L))
        assertTrue(w.keep("a",13,null,null,1810000L))
        assertTrue(w.keep("a",13,null,null,86_410_000L))
        assertTrue(w.keep("a",13,null,null,30L*86_400_000L))
        assertFalse(w.keep("a",13,null,null,9999L))
        assertFalse(w.keep("b",13,null,null,30L*86_400_000L))
        w.reset()
        assertFalse(w.keep("a",13,null,null,30L*86_400_000L))
    }
    @Test fun shopPauseThenHomeRetainsSameGuestWhileTheForegroundSnapshotIsFrozen() {
        val w=CruiseBackgroundPauseWindow()
        val frame=background().put("privateDisplay",false).put("focused",true)
        w.arm("shop",13,frame,10000L)
        assertTrue(w.keep("shop",13,frame,null,15000L))
        val home=JSONObject().put("pid",13).put("observedElapsed",20000L).put("foreground",false)
        assertTrue(w.keep("shop",13,frame,home,20001L))
        assertTrue(w.keep("shop",13,frame,null,850000L))
        assertTrue(w.keep("shop",13,frame,null,1810000L))
        assertTrue(w.keep("shop",13,frame,null,86_410_000L))
        assertFalse(w.keep("shop",13,frame,home.put("observedElapsed",86_411_000L).put("foreground",true),86_411_000L))
    }
    @Test fun foregroundPauseCannotBindAnotherTaskOrGameOrSurviveAnExplicitReturn() {
        val w=CruiseBackgroundPauseWindow()
        val frame=background().put("privateDisplay",false).put("focused",true)
        w.arm("shop",13,frame,10000L)
        assertFalse(w.keep("other",13,frame,null,11000L))
        assertFalse(w.keep("shop",14,frame,null,11000L))
        assertFalse(w.keep("shop",13,background(14),null,11000L))
        assertTrue(w.keep("shop",13,frame.put("focused",false).put("receivedElapsed",12000L),null,12000L))
        assertFalse(w.keep("shop",13,frame.put("focused",true).put("receivedElapsed",14000L),null,14000L))
        w.reset()
        assertFalse(w.keep("shop",13,frame,null,15000L))
    }
    @Test fun noLeaseForWrongProcessMissingFocusOrStalePause() {
        for(f in listOf(null,background(14),background().put("privateDisplay",false),
            background().put("displayTransition",true),background().put("receivedElapsed",10))) {
            val w=CruiseBackgroundPauseWindow()
            w.arm("a",13,f,10000L)
            assertFalse(w.keep("a",13,null,null,15000L))
        }
    }
    @Test fun pauseProtectionStopsOnUserReturnChangeStopOrDisconnect() {
        val w=CruiseBackgroundPauseWindow()
        w.arm("a",13,background(),10000L)
        assertFalse(w.keep("b",13,null,null,11000L))
        assertFalse(w.keep("",13,null,null,11000L))
        assertFalse(w.keep("a",14,null,null,11000L))
        assertFalse(w.keep("a",13,background(14),null,11000L))
        assertFalse(w.keep("a",13,null,JSONObject().put("pid",13).put("observedElapsed",11000L).put("foreground",true),11000L))
        w.reset()
        assertFalse(w.keep("a",13,null,null,12000L))
    }
    @Test fun resumeWithoutFocusCannotRestoreAudioOverAnotherTaskOrModal() {
        assertFalse(LimbusCruiseLifecycle.foregroundAudio(false,false,false,true))
        assertFalse(LimbusCruiseLifecycle.foregroundAudio(true,true,false,true))
        assertFalse(LimbusCruiseLifecycle.foregroundAudio(true,false,true,true))
        assertFalse(LimbusCruiseLifecycle.foregroundAudio(true,false,false,false))
        assertTrue(LimbusCruiseLifecycle.foregroundAudio(true,false,false,true))
    }
    private fun parked(pid:Int,at:Long) = JSONObject().put("pid",pid).put("receivedElapsed",at)
        .put("displayState","parked").put("privateDisplay",false).put("displayTransition",false)

    @Test fun onlyRunningPhasesHoldTheGuestAndEnableActions() {
        for(phase in listOf("waiting","running","recovering"))assertTrue(LimbusCruiseLifecycle.active(phase))
        for(phase in listOf(null,"","idle","paused","ended","done","Running"))assertFalse(LimbusCruiseLifecycle.active(phase))
    }

    @Test fun parkingDoesNotAcquireANewLeaseOrKeepTheOldOneIndefinitely() {
        val drain=CruiseBindingDrain()
        assertFalse(drain.holdExisting(false,42,null,1000))
        assertTrue(drain.holdExisting(true,42,null,1000))
        assertTrue(drain.holdExisting(true,42,null,4999))
        assertFalse(drain.holdExisting(true,42,null,5000))
    }

    @Test fun onlyFreshParkedReceiptFromSameGuestReleasesAnExistingLeaseEarly() {
        val drain=CruiseBindingDrain()
        assertTrue(drain.holdExisting(true,42,parked(42,999),1000))
        assertTrue(drain.holdExisting(true,42,parked(43,1000),1001))
        assertTrue(drain.holdExisting(true,42,parked(42,1001).put("privateDisplay",true),1002))
        assertTrue(drain.holdExisting(true,42,parked(42,1002).put("displayTransition",true),1003))
        assertTrue(drain.holdExisting(true,42,parked(42,2000),1004))
        assertFalse(drain.holdExisting(true,42,parked(42,1004),1004))
    }

    @Test fun continueClearsPreviousParkingDeadline() {
        val drain=CruiseBindingDrain()
        assertTrue(drain.holdExisting(true,42,null,1000))
        assertTrue(drain.reset())
        assertFalse(drain.reset())
        assertTrue(drain.holdExisting(true,42,null,8000))
    }
}
