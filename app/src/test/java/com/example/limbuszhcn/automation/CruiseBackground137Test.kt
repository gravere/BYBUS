package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseBackground137Test {
    private val at=10_000L
    private val pid=42
    private fun await(now:Long,missing:Boolean=true,candidate:Int=pid,expected:Int=pid,requested:Boolean=true,
                      connected:Boolean=false)=CruiseBindingHandshake.awaitAlreadyRequested(
        missing,candidate,expected,requested,connected,at,now)
    @Test fun hiddenGameDoesNotCancelTheSamePendingBindAtFirstListRefresh() {
        assertTrue(await(at+5000));assertTrue(await(at+10000));assertTrue(await(at+14999))
    }
    @Test fun noDeadlineRenewalAfterRepeatedMissingSamples() {
        assertTrue(await(at+5000));assertTrue(await(at+10000))
        assertFalse(await(at+15000));assertFalse(await(at+20000));assertFalse(await(at-1))
    }
    @Test fun neverKeepsAMissingUnrequestedOrDifferentProcess() {
        assertFalse(await(at+5000,requested=false));assertFalse(await(at+5000,candidate=43))
        assertFalse(await(at+5000,candidate=0,expected=0));assertFalse(await(at+5000,missing=false))
        assertFalse(await(at+5000,connected=true))
    }
    private fun bg()=JSONObject().put("pid",pid).put("generation",7).put("status","observing")
        .put("receivedElapsed",9900L).put("capturedElapsed",9850L)
        .put("privateDisplay",true).put("displayFrames",128L).put("displayLastFrameElapsed",9840L)
    private fun state(f:JSONObject?,modified:Long=1500L,installed:Long=1000L)=
        CruiseBackgroundEvidence.classify(f,modified,installed,at)
    @Test fun redmiArchiveDoesNotTurnAPreupdateFrameIntoAHealthyNewBuild() {
        val archived=bg().put("pid",24292).put("receivedElapsed",140561575L).put("capturedElapsed",50945046L)
        assertEquals(CruiseBackgroundEvidence.BEFORE_UPDATE,CruiseBackgroundEvidence.classify(archived,
            1797510943000L,1797552917645L,23754520L))
        assertEquals(CruiseBackgroundEvidence.CLOCK_MISMATCH,CruiseBackgroundEvidence.classify(archived,
            0L,0L,23754520L))
    }
    @Test fun missingOrStaleCaptureCannotBeMistakenForLiveVideo() {
        assertEquals(CruiseBackgroundEvidence.NO_FRAME,state(null))
        assertEquals(CruiseBackgroundEvidence.STALE,state(bg().put("pid",0)))
        assertEquals(CruiseBackgroundEvidence.STALE,state(bg().put("receivedElapsed",100L)))
        assertEquals(CruiseBackgroundEvidence.STALE,state(bg().put("capturedElapsed",100L)))
        assertEquals(CruiseBackgroundEvidence.STALE,state(bg().put("status","unavailable")))
    }
    @Test fun recentReadWithNoNewPrivateImageIsNotHealthy() {
        assertEquals(CruiseBackgroundEvidence.NO_BACKGROUND_FRAMES,state(bg().put("displayFrames",0)))
        assertEquals(CruiseBackgroundEvidence.NO_BACKGROUND_FRAMES,state(bg().put("displayLastFrameElapsed",3400L)))
        assertEquals(CruiseBackgroundEvidence.CLOCK_MISMATCH,state(bg().put("displayLastFrameElapsed",14000L)))
    }
    @Test fun healthyHandoffAndForegroundHaveSeparateStates() {
        assertEquals(CruiseBackgroundEvidence.BACKGROUND,state(bg()))
        assertEquals(CruiseBackgroundEvidence.HANDOFF,state(bg().put("displayTransition",true)))
        assertEquals(CruiseBackgroundEvidence.FOREGROUND,state(bg().put("privateDisplay",false).put("focused",true)))
        assertEquals(CruiseBackgroundEvidence.UNFOCUSED,state(bg().put("privateDisplay",false)))
    }
}
