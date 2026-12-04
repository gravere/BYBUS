package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class CruiseDiagnosticsTest {
    @Test fun distinguishesTruncatedStaleAndDisabledCaptureWithoutLeakingGameData() {
        val task=JSONObject("""{"status":"waiting","profileName":"PRIVATE-NAME","teamSnapshot":{"team_code":"PRIVATE-CODE"},"label":"PRIVATE-TEXT","lastInput":{"purpose":"plan_battle","reason":"occluded","delivered":false,"text":"PRIVATE-INPUT"}}""")
        val frame=JSONObject("""{"status":"observing","pid":123,"generation":4,"receivedElapsed":1000,"truncated":true,"truncatedReason":"time_budget","walkMs":23,"walkBudgetMs":20,"controls":[{"enabled":true,"located":true,"centered":true,"labels":["PRIVATE-LABEL"],"path":["PRIVATE-PATH"]}],"inventory":{"session":"PRIVATE-ACCOUNT"},"formations":[{"code":"PRIVATE-CODE"}]}""")
        val blocked=CruiseDiagnostics.snapshot(task,frame,null,null,1100)
        assertFalse(blocked.toString().contains("PRIVATE"))
        assertEquals("time_budget",blocked.getJSONObject("capture").getString("truncatedReason"))
        assertEquals(1,blocked.getJSONObject("capture").getInt("locatedControls"))
        assertFalse(blocked.getJSONObject("capture").getBoolean("usable"))
        assertEquals("occluded",blocked.getJSONObject("lastInput").getString("reason"))
        frame.put("truncated",false)
        assertTrue(CruiseDiagnostics.snapshot(task,frame,null,null,1100).getJSONObject("capture").getBoolean("usable"))
        assertFalse(CruiseDiagnostics.snapshot(task,frame,null,null,4000).getJSONObject("capture").getBoolean("usable"))
        assertFalse(CruiseDiagnostics.snapshot(task,null,null,null,4000).getJSONObject("capture").getBoolean("present"))
    }

    @Test fun rejectsUnexpectedTypesAndFreeTextInIdentifiers() {
        val frame=JSONObject("""{"status":"error with private message","pid":"PRIVATE-ACCOUNT","generation":{},"focused":"true","ioError":"IllegalStateException"}""")
        val capture=CruiseDiagnostics.snapshot(null,frame,null,null,10).getJSONObject("capture")
        assertFalse(capture.has("pid"));assertFalse(capture.has("generation"));assertFalse(capture.has("focused"))
        assertFalse(capture.has("status"));assertEquals("IllegalStateException",capture.getString("ioError"))
    }

    @Test fun collectsOnlyBoundedRuntimeFilesAndSurvivesMissingOrBrokenSnapshots() {
        val root=Files.createTempDirectory("cruise-diagnostics").toFile()
        try {
            root.resolve("cruise.json").writeText("""{"status":"paused","profileName":"PRIVATE"}""")
            root.resolve("snapshot.json").writeText("not json")
            root.resolve("profiles.json").writeText("PRIVATE-DATA")
            root.resolve("input.json").writeText("PRIVATE-COMMAND")
            root.resolve("input-result.json").writeText("""{"reason":"stale","attempted":false,"text":"PRIVATE-TEXT"}""")
            root.resolve("enabled.json").writeText("""{"schema":1,"enabled":true}""")
            root.resolve("observer.json").writeText("""{"pid":321,"at":900,"event":"not_player","activity":"com.google.firebase.MessagingUnityPlayerGameActivity","gamePackage":true,"gatePresent":true,"gateEnabled":true,"path":"PRIVATE-PATH"}""")
            val result=JSONObject(CruiseDiagnostics.collect(root,1000))
            assertEquals("paused",result.getJSONObject("task").getString("status"))
            assertEquals("stale",result.getJSONObject("input").getString("reason"))
            assertTrue(result.getJSONObject("gate").getBoolean("enabled"))
            assertEquals("not_player",result.getJSONObject("observer").getString("event"))
            assertEquals(321,result.getJSONObject("observer").getInt("pid"))
            assertFalse(result.toString().contains("PRIVATE"))
            assertFalse(result.getJSONObject("capture").getBoolean("present"))
            root.resolve("snapshot.json").writeText(" ".repeat(512*1024)+"{}")
            assertFalse(JSONObject(CruiseDiagnostics.collect(root,1000)).getJSONObject("capture").getBoolean("present"))
        } finally {root.listFiles()?.forEach{it.delete()};root.delete()}
    }
}
