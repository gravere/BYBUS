package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseFrameLoss137ReplayTest {
    private fun task()=JSONObject().put("id","same-cruise").put("status","running")
        .put("startedElapsed",1_000).put("completedInStep",1)
        .put("pending",JSONObject().put("id","exact-input"))
        .put("mirrorRewardTx",JSONObject().put("phase","sent"))

    @Test fun noNewSnapshotAfterBackgroundLossCannotLeaveCruiseRecoveringForever() {
        val s=task()
        assertEquals(CruiseFrameLoss.Result.WAIT,CruiseFrameLoss.observe(s,false,10_000,9_500,10_000,true))
        assertEquals(CruiseFrameLoss.Result.RECOVER,CruiseFrameLoss.observe(s,false,17_000,9_500,10_000,true))
        assertEquals("recovering",s.getString("status"))
        assertEquals(CruiseFrameLoss.Result.WAIT,CruiseFrameLoss.observe(s,false,25_000,9_500,10_000,true))
        assertEquals(CruiseFrameLoss.Result.PAUSE,CruiseFrameLoss.observe(s,false,129_500,9_500,10_000,true))
        assertEquals("paused",s.getString("status"))
        assertFalse(s.has("takeoverRequested"))
        assertEquals("exact-input",s.getJSONObject("pending").getString("id"))
        assertEquals("sent",s.getJSONObject("mirrorRewardTx").getString("phase"))
        assertEquals(1,s.getInt("completedInStep"))
        val alert=CruiseAlertPolicy.observe("recovering",s,null,129_500)
        assertEquals(CruiseAlertPolicy.Kind.Paused,alert?.kind)
        assertTrue(alert?.reason?.contains("进度") == true)
        assertNull(CruiseAlertPolicy.observe("paused",s,null,130_000))
    }

    @Test fun anActuallyRecoveredDisplayResetsTheGapWithoutTouchingTheCurrentInput() {
        val s=task()
        assertEquals(CruiseFrameLoss.Result.RECOVER,CruiseFrameLoss.observe(s,false,17_000,9_500,10_000,true))
        assertEquals(CruiseFrameLoss.Result.NONE,CruiseFrameLoss.observe(s,true,18_000,18_000,10_000,false))
        assertEquals("exact-input",s.getJSONObject("pending").getString("id"))
        s.remove("takeoverRequested");s.put("status","running")
        assertEquals(CruiseFrameLoss.Result.WAIT,CruiseFrameLoss.observe(s,false,128_000,127_000,10_000,true))
        assertEquals("running",s.getString("status"))
    }

    @Test fun aFreshCaptureTimestampAloneDoesNotProveThePrivateRendererIsAlive() {
        val raw=JSONObject().put("privateDisplay",true).put("displayFrames",22)
            .put("displayLastFrameElapsed",10_000).put("capturedElapsed",17_000)
        assertFalse(CruiseFrameLoss.rendering(raw,17_000))
        assertFalse(CruiseFrameLoss.rendering(raw.put("displayLastFrameElapsed",17_001),17_000))
        assertTrue(CruiseFrameLoss.rendering(raw.put("displayLastFrameElapsed",16_990),17_000))
        assertFalse(CruiseFrameLoss.rendering(raw.put("displayFrames",0),17_000))
        assertTrue(CruiseFrameLoss.rendering(raw.put("privateDisplay",false),17_000))
    }

    @Test fun freshFramesInAnOngoingDisplayTransitionDoNotResetTheLossDeadline() {
        val s=task()
        val raw=JSONObject().put("privateDisplay",true).put("displayTransition",true)
            .put("displayFrames",1).put("displayLastFrameElapsed",10_000)
        fun tick(now:Long,draws:Int):CruiseFrameLoss.Result {
            raw.put("displayFrames",draws).put("displayLastFrameElapsed",now)
            assertTrue("renderer observations are still available", CruiseFrameLoss.rendering(raw,now))
            return CruiseFrameLoss.observe(s,CruiseFrameLoss.usableForRecovery(raw,true),now,9_500,10_000,true)
        }
        assertEquals(CruiseFrameLoss.Result.WAIT,tick(10_000,1))
        assertEquals(CruiseFrameLoss.Result.RECOVER,tick(17_000,2))
        assertEquals(CruiseFrameLoss.Result.WAIT,tick(25_000,3))
        assertEquals(CruiseFrameLoss.Result.PAUSE,tick(129_500,4))
        assertEquals("exact-input",s.getJSONObject("pending").getString("id"))
        assertEquals("sent",s.getJSONObject("mirrorRewardTx").getString("phase"))
        assertEquals(1,s.getInt("completedInStep"))
    }

    @Test fun settledFocusReadAllowsOneResumeWithoutDiscardingThePendingInput() {
        val s=task().put("status","paused")
        val requested=17_000L
        assertTrue(CruiseNotificationResume.request(s,"same-cruise",requested))
        val window=JSONObject().put("foreground",true).put("focused",true)
            .put("pid",9).put("observedElapsed",17_050)
        val raw=JSONObject().put("focused",false).put("privateDisplay",true)
            .put("displayFrames",47).put("displayLastFrameElapsed",17_055)
            .put("capturedElapsed",17_060).put("displayTransition",true)
        val f=CruiseFrame(9,50,17_060,3096,2064,emptyList(),"background-handoff",raw)
        assertTrue(CruiseFrameLoss.rendering(raw,17_100))
        assertFalse(CruiseFrameLoss.usableForRecovery(raw,true))
        assertEquals(CruiseNotificationResume.Decision.WAIT,
            CruiseNotificationResume.decision(s,f,window,17_100))
        raw.put("focused",true).put("privateDisplay",false)
        assertFalse(CruiseFrameLoss.usableForRecovery(raw,true))
        assertEquals(CruiseNotificationResume.Decision.WAIT,
            CruiseNotificationResume.decision(s,f,window,17_100))
        assertTrue(s.has(CruiseNotificationResume.KEY))
        assertEquals("exact-input",s.getJSONObject("pending").getString("id"))

        raw.put("displayTransition",false).put("capturedElapsed",17_180)
        window.put("observedElapsed",17_170)
        assertTrue(CruiseFrameLoss.usableForRecovery(raw,true))
        assertEquals(CruiseNotificationResume.Decision.READY,
            CruiseNotificationResume.decision(s,f,window,17_200))
        // The service consumes the one user request, independently of receipts.
        s.remove(CruiseNotificationResume.KEY)
        assertEquals(CruiseNotificationResume.Decision.NONE,
            CruiseNotificationResume.decision(s,f,window,17_210))
        assertEquals("exact-input",s.getJSONObject("pending").getString("id"))
        assertFalse(CruiseFrameLoss.usableForRecovery(raw,false))
    }

    @Test fun ordinaryLongBattleLoadKeepsTheExistingNinetySecondGrace() {
        val s=task()
        assertEquals(CruiseFrameLoss.Result.WAIT,CruiseFrameLoss.observe(s,false,99_499,9_500,90_000,false))
        assertEquals("running",s.optString("status"))
        assertEquals(CruiseFrameLoss.Result.RECOVER,CruiseFrameLoss.observe(s,false,99_501,9_500,90_000,false))
        assertEquals(CruiseFrameLoss.Result.PAUSE,CruiseFrameLoss.observe(s,false,129_500,9_500,90_000,false))
    }

    @Test fun aPreviousBootOrStoppedTaskCannotBorrowTheOutageDeadline() {
        val s=task().put("frameLossSince",999_999)
        assertEquals(CruiseFrameLoss.Result.WAIT,CruiseFrameLoss.observe(s,false,11_000,999_990,10_000,true))
        assertEquals("running",s.getString("status"))
        s.put("status","paused")
        assertEquals(CruiseFrameLoss.Result.NONE,CruiseFrameLoss.observe(s,false,900_000,9_500,10_000,true))
    }
}
