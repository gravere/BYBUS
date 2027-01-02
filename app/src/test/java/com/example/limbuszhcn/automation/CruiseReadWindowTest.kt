package com.example.limbuszhcn.automation

import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class CruiseReadWindowTest {
    @get:org.junit.Rule val folder=org.junit.rules.TemporaryFolder()

    @Test fun brokenDisplayHeartbeatCannotDamageCommittedTaskOrAuthorizeAStart() {
        val store=AutomationStore(folder.root)
        val tick=JSONObject().put("schema",1).put("id","task").put("status","running")
        store.write("cruise.json",tick)
        val committed=folder.root.resolve("cruise.json").readBytes()
        val window=folder.root.resolve("window.json")
        for(bad in listOf("{","{\"schema\":2}")) {
            window.writeText(bad)
            assertNull(store.overlayHeartbeat())
            assertFalse(CruiseProgress.showOverlay(store.overlayHeartbeat(),500))
            assertThrows(Exception::class.java){store.read("window.json")}
            assertArrayEquals(committed,folder.root.resolve("cruise.json").readBytes())
        }
        store.write("window.json",JSONObject().put("schema",1).put("foreground",true).put("observedElapsed",490))
        assertTrue(CruiseProgress.showOverlay(store.overlayHeartbeat(),500))
        folder.root.resolve("cruise.json").writeText("{")
        assertThrows(JSONException::class.java){store.read("cruise.json")}
    }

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
