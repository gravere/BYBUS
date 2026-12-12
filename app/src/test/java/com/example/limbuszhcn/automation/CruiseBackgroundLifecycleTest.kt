package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusCruiseLifecycle
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CruiseBackgroundLifecycleTest {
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
