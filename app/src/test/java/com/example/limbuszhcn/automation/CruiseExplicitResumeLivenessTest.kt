package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseExplicitResumeLivenessTest {
    private fun observation(now:Long, privateDisplay:Boolean)=JSONObject()
        .put("pid",9).put("generation",50).put("status","observing")
        .put("receivedElapsed",now-5).put("capturedElapsed",now-10)
        .put("privateDisplay",privateDisplay).put("focused",!privateDisplay)

    @Test fun explicitPauseContinueRejectsFreshHeartbeatWithNoCurrentPrivateRender() {
        val now=20_000L
        val raw=observation(now,true).put("displayFrames",12)
            .put("displayLastFrameElapsed",now-6_501)
        assertTrue("the observer JSON is current", CruiseFrame.current(raw,now))
        assertFalse("its private renderer is not", CruiseFrameLoss.usableForExplicitResume(raw,true,now))
        raw.put("displayLastFrameElapsed",now-40).put("displayFrames",0)
        assertFalse("timestamp alone is not a rendering receipt", CruiseFrameLoss.usableForExplicitResume(raw,true,now))
        raw.put("displayFrames",12).put("displayLastFrameElapsed",now+1)
        assertFalse("timestamps in the future are not rendering receipts", CruiseFrameLoss.usableForExplicitResume(raw,true,now))
    }

    @Test fun explicitPauseContinueWaitsForInProgressTouchToFinish() {
        val now=20_000L
        val raw=observation(now,false).put("touchActive",true)
        assertFalse(CruiseFrameLoss.usableForExplicitResume(raw,true,now))
        assertTrue(CruiseFrameLoss.usableForExplicitResume(raw.put("touchActive",false),true,now))
    }

    @Test fun explicitPauseContinueAcceptsRenderedPrivateOrOrdinaryFocusedFrameButNotHandoff() {
        val now=20_000L
        val focused=observation(now,false) // Foreground frames need no private-renderer fields.
        assertTrue(CruiseFrameLoss.usableForExplicitResume(focused,true,now))
        assertFalse(CruiseFrameLoss.usableForExplicitResume(focused,false,now))
        assertFalse(CruiseFrameLoss.usableForExplicitResume(focused.put("displayTransition",true),true,now))

        val privateFrame=observation(now,true).put("displayFrames",12)
            .put("displayLastFrameElapsed",now-40)
        assertTrue(CruiseFrameLoss.usableForExplicitResume(privateFrame,true,now))
        assertFalse(CruiseFrameLoss.usableForExplicitResume(privateFrame.put("displayTransition",true),true,now))
    }
}
