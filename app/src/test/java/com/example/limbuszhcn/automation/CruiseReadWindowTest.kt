package com.example.limbuszhcn.automation

import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class CruiseReadWindowTest {
    @Test fun rejectFramesFromBeforeReadFailure() {
        val gate=CruiseReadWindow()
        assertTrue(gate.retry("trial",1000,IOException()))
        assertTrue(gate.waiting("trial",1170,JSONObject().put("capturedElapsed",990).put("receivedElapsed",1090)))
        assertFalse(gate.waiting("trial",1280,JSONObject().put("capturedElapsed",1200)))
        assertTrue(gate.retry("trial",1320,JSONException("bad")))
        assertFalse(gate.waiting("other",1330,null))
    }
    @Test fun persistentCorruptionIsBoundedAndDoesNotRetryContractErrors() {
        val gate=CruiseReadWindow()
        repeat(3){assertTrue(gate.retry("t",1000L+it,JSONException("not recorded")))}
        assertFalse(gate.retry("t",1250,JSONException("invalid")))
        assertFalse(gate.retry("t",1260,IllegalArgumentException()))
        assertFalse(gate.retry("t",1260,IllegalStateException()))
        val evidence=CruiseDiagnostics.fault("task",JSONException("not recorded"),false)
        assertEquals("json",evidence.getString("kind"))
        assertFalse(evidence.toString().contains("not recorded"))
    }
}
