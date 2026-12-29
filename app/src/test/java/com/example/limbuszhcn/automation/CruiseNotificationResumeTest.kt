package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseNotificationResumeTest {
    private val gate=CruiseNotificationResume
    private fun task()=JSONObject().put("id","current-task").put("status","paused")
    private fun frame(at:Long,privateDisplay:Boolean=false,pid:Int=12,focused:Boolean=true):CruiseFrame {
        val raw=JSONObject().put("status","observing").put("pid",pid).put("generation",1).put("width",100)
            .put("height",100).put("receivedElapsed",3100).put("capturedElapsed",at)
            .put("focused",focused).put("privateDisplay",privateDisplay).put("controls",JSONArray())
        return checkNotNull(CruiseFrame.read(raw,3200))
    }
    private fun window(at:Long,foreground:Boolean=true,pid:Int=12)=JSONObject().put("pid",pid)
        .put("observedElapsed",at).put("foreground",foreground).put("focused",foreground)

    @Test fun ordinaryReturnOrStaleNotificationDoesNotResume() {
        val state=task()
        assertEquals(CruiseNotificationResume.Decision.NONE,gate.decision(state,frame(3100),window(3150),3200))
        assertFalse(gate.request(state,"other-task",3000))
        assertFalse(gate.request(state.put("status","ended"),"current-task",3000))
        assertFalse(state.has(gate.KEY))
    }

    @Test fun onlyFreshForegroundCaptureAndWindowOfTheSameGuestCanContinue() {
        val state=task()
        assertTrue(gate.request(state,"current-task",3000))
        assertEquals("paused",state.optString("status"))
        assertEquals(CruiseNotificationResume.Decision.WAIT,gate.decision(state,frame(2999),window(3150),3200))
        assertEquals(CruiseNotificationResume.Decision.WAIT,gate.decision(state,frame(3100,privateDisplay=true),window(3150),3200))
        assertEquals(CruiseNotificationResume.Decision.WAIT,gate.decision(state,frame(3100),window(3150,pid=13),3200))
        assertEquals(CruiseNotificationResume.Decision.WAIT,gate.decision(state,frame(3100,focused=false),window(3150),3200))
        assertEquals(CruiseNotificationResume.Decision.WAIT,gate.decision(state,frame(3100),window(3150,foreground=false),3200))
        assertEquals(CruiseNotificationResume.Decision.WAIT,gate.decision(state,frame(3100),window(2999),3200))
        assertEquals(CruiseNotificationResume.Decision.WAIT,gate.decision(state,frame(3100).also{it.raw.put("displayTransition",true)},window(3150),3200))
        assertEquals(CruiseNotificationResume.Decision.WAIT,gate.decision(state,frame(3100).also{it.raw.put("touchActive",true)},window(3150),3200))
        assertEquals(CruiseNotificationResume.Decision.READY,gate.decision(state,frame(3100),window(3150),3200))
    }

    @Test fun timeoutRestartAndTeamConsentCannotResumeSilently() {
        val state=task().put("hostSession","old")
        assertTrue(gate.request(state,"current-task",3000))
        assertEquals(CruiseNotificationResume.Decision.EXPIRED,gate.decision(state,null,null,63_000))
        assertTrue(CruiseRecovery.restoreSession(state,"new"))
        assertFalse(state.has(gate.KEY))
        assertFalse(gate.request(state.put("teamDuplicate",JSONObject()),"current-task",3000))
    }

    @Test fun embeddedContinueRequiresTheExactVisibleNewSurfaceAndFreshDraw() {
        val state=task()
        assertTrue(gate.request(state,"current-task",3000))
        val current=frame(3100,privateDisplay=true,focused=false)
        val raw=current.raw.put("displayState","embedded").put("previewTicket",811L)
            .put("displayTransition",false).put("touchActive",false)
            .put("displayFrames",6L).put("displayLastFrameElapsed",3112L)
        fun decision()=gate.decision(state,current,null,3200)
        val wait=CruiseNotificationResume.Decision.WAIT
        try {
            gate.seen(810L,3150)
            assertEquals(wait,decision())
            gate.seen(811L,2999)
            assertEquals(wait,decision())
            gate.seen(811L,3150)
            raw.put("displayState","background")
            assertEquals(wait,decision())
            raw.put("displayState","embedded").put("displayLastFrameElapsed",2999)
            assertEquals(wait,decision())
            raw.put("displayLastFrameElapsed",3112).put("displayTransition",true)
            assertEquals(wait,decision())
            raw.put("displayTransition",false).put("touchActive",true)
            assertEquals(wait,decision())
            raw.put("touchActive",false)
            assertEquals(CruiseNotificationResume.Decision.READY,decision())
            gate.hidden(811L)
            assertEquals(wait,decision())
            gate.seen(811L,3180)
            assertNotNull(CruiseNotificationResume.Launch.take(state,current,null,3200))
            assertNull(CruiseNotificationResume.Launch.take(state,current,null,3200))
        } finally { gate.hidden(811L) }
    }
}
