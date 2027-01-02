package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class CruiseDiagnosticsTest {
    @Test fun packDecisionExportsReasonsAndLimitsButNoPrivateRuleOrText() {
        val decision=JSONObject().put("preferred",org.json.JSONArray().put(1109)).put("preferredCount",1)
            .put("availableBudget",20).put("observationEnabled",true).put("reason","private_detail")
        val state=JSONObject().put("themeDecision",decision)
        fun snapshot()=CruiseDiagnostics.snapshot(state,null,null,null,1).getJSONObject("themeChoice")
        val report=snapshot()
        assertFalse(report.has("preferred"))
        assertFalse(report.has("reason"))
        assertEquals(1,report.getInt("preferredCount"))
        assertTrue(report.getBoolean("observationEnabled"))
        assertEquals(20,report.getInt("availableBudget"))
        decision.put("reason","wait_balance")
        assertEquals("wait_balance",snapshot().getString("reason"))
    }

    @Test fun transferAndGuardRecoveryExportOnlyCountsAndFlags() {
        val state=JSONObject().put("status","paused")
            .put("teamTransfer",JSONObject().put("missingIdentities",2).put("missingEgos",1)
                .put("afterConfirm",JSONObject().put("code","private-code"))
                .put("fallbackApproved","private-code").put("fallbackSession","private-session"))
            .put("smartHand",JSONObject().put("guardTapReopens",1).put("guardTapLinks",2)
                .put("guardBoard","private-links"))
        val report=CruiseDiagnostics.snapshot(state,JSONObject(),null,null,4100)
        val transfer=report.getJSONObject("teamTransfer")
        assertEquals(2,transfer.getInt("missingIdentities"))
        assertEquals(1,transfer.getInt("missingEgos"))
        assertTrue(transfer.getBoolean("substitutionAccepted"))
        assertTrue(transfer.getBoolean("confirmSampleSeen"))
        assertEquals(1,report.getJSONObject("handCheck").getInt("guardTapReopens"))
        assertEquals(2,report.getJSONObject("handCheck").getInt("guardTapLinks"))
        assertFalse(report.toString().contains("private-"))
    }

    @Test fun interruptedHandoffSurvivesNoisyFramesAndOnlyExportsTypedEvidence() {
        val root=Files.createTempDirectory("cruise-display").toFile()
        try {
            val task=JSONObject().put("status","running")
            val frame=JSONObject().put("pid",9).put("displayEpoch",10).put("focused",true)
            CruiseDiagnostics.noteTransition(task,frame,1000)
            task.put("themeRefreshTx",JSONObject().put("interruptedAt",1100)).put("lastInput",
                JSONObject().put("purpose","plan_navigate").put("reason","touch_cancelled")
                    .put("at",1100).put("path","private-ui").put("attempted",true).put("delivered",false))
            frame.put("privateDisplay",true).put("focused",false).put("displayEpoch",11)
            repeat(600){CruiseDiagnostics.noteTransition(task,frame.put("generation",it+10),1200L+it)}
            val rows=task.getJSONArray("displayHistory")
            assertEquals(2,rows.length())
            assertTrue(rows.getJSONObject(1).getBoolean("interruptedRefresh"))
            assertFalse(rows.toString().contains("private-ui"))
            rows.getJSONObject(1).put("label","not-an-export-field")
            root.resolve("cruise.json").writeText(task.toString())
            val saved=JSONObject(CruiseDiagnostics.collect(root,2000)).getJSONArray("displayHistory")
            assertEquals("touch_cancelled",saved.getJSONObject(1).getJSONObject("receipt").getString("reason"))
            assertFalse(saved.toString().contains("not-an-export-field"))
            repeat(30){CruiseDiagnostics.noteTransition(task,frame.put("displayEpoch",12+it),2100L+it)}
            assertEquals(12,rows.length());assertEquals(41,rows.getJSONObject(11).getInt("displayEpoch"))
        }finally{root.deleteRecursively()}
    }
    @Test fun distinguishesTruncatedStaleAndDisabledCaptureWithoutLeakingGameData() {
        val task=JSONObject("""{"status":"waiting","profileName":"PRIVATE-NAME","teamSnapshot":{"team_code":"PRIVATE-CODE"},"label":"PRIVATE-TEXT","lastInput":{"purpose":"plan_battle","reason":"occluded","delivered":false,"text":"PRIVATE-INPUT"}}""")
        val frame=JSONObject("""{"status":"observing","pid":123,"generation":4,"receivedElapsed":1000,"truncated":true,"truncatedReason":"time_budget","walkMs":23,"walkBudgetMs":20,"controls":[{"enabled":true,"located":true,"centered":true,"labels":["PRIVATE-LABEL"],"path":["PRIVATE-PATH"]}],"inventory":{"session":"PRIVATE-ACCOUNT"},"formations":[{"code":"PRIVATE-CODE"}]}""")
        task.put(CruiseTouch.KEY,JSONObject().put("sample",1000).put("scene","PRIVATE-ROUTE"))
            .put("battleRejoin",JSONObject().put("pid",123).put("mirrorRun","PRIVATE-RUN"))
        val blocked=CruiseDiagnostics.snapshot(task,frame,null,null,1100)
        val recovery=blocked.getJSONObject("recovery")
        assertTrue(recovery.getBoolean("postTouchSample"));assertTrue(recovery.getBoolean("rejoinSameProcess"))
        assertFalse(recovery.getBoolean("touchVerified"))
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

    @Test fun reportsBoundedFormationRejectionCountsWithoutNamesOrCodes() {
        val members=(1..12).map{FormationMember(it,0,0,List(5){0})}
        val inactive=FormationCode.write(Formation("bitset-553",members))
        val active=FormationCode.write(Formation("bitset-553",members.map{
            if(it.sinner==1)it.copy(identity=10101,order=1) else it
        }))
        val rows=org.json.JSONArray("""[null,{"id":43},{"id":1,"empty":true},{"id":2,"code":""},{"id":3,"code":"PRIVATE-CODE"}]""")
            .put(JSONObject().put("id",4).put("code",inactive))
            .put(JSONObject().put("id",5).put("code",active).put("name","PRIVATE-NAME").put("namesReady",true))
            .put(JSONObject().put("id",5).put("code",active).put("empty",true).put("current",true))
        val catalogue=CruiseDiagnostics.snapshot(null,JSONObject().put("formations",rows),null,null,1)
            .getJSONObject("formationCatalogue")
        assertEquals(8,catalogue.getInt("count"))
        assertEquals(1,catalogue.getInt("namesReady"))
        for(key in listOf("malformedRows","invalidSlots","emptySlots","missingCodes","unrecognizedCodes","inactiveRosters","duplicateEligible")) {
            assertEquals(key,1,catalogue.getInt(key))
        }
        assertEquals(2,catalogue.getInt("eligible"))
        assertFalse(catalogue.toString().contains("PRIVATE"))
        assertFalse(catalogue.toString().contains(active))
        assertFalse(catalogue.toString().contains(inactive))
    }

    @Test fun recordsOnlyTypedNetworkRetryControlsAndOnlyDuringAnError() {
        val frame=JSONObject("""{"models":[{"type":"NetworkingUI","errorActive":true}],"controls":[{"role":"network_retry","id":27,"enabled":true,"located":true,"centered":true,"hittable":false,"hitSamples":9,"path":["PRIVATE-PATH"],"labels":["PRIVATE-TEXT"]},{"role":"unknown","id":28}]}""")
        val observed=CruiseDiagnostics.snapshot(null,frame,null,null,1000)
        val controls=observed.getJSONArray("networkRetryControls")
        assertEquals(1,controls.length())
        val c=controls.getJSONObject(0)
        assertEquals(27,c.getInt("id"))
        assertEquals(9,c.getInt("hitSamples"))
        assertFalse(c.getBoolean("hittable"))
        assertFalse(observed.toString().contains("PRIVATE"))
        frame.getJSONArray("models").getJSONObject(0).put("errorActive",false)
        assertFalse(CruiseDiagnostics.snapshot(null,frame,null,null,1000).has("networkRetryControls"))
    }

    @Test fun rejectsUnexpectedTypesAndFreeTextInIdentifiers() {
        val frame=JSONObject("""{"status":"error with private message","pid":"PRIVATE-ACCOUNT","generation":{},"focused":"true","ioError":"IllegalStateException"}""")
        val capture=CruiseDiagnostics.snapshot(null,frame,null,null,10).getJSONObject("capture")
        assertFalse(capture.has("pid"));assertFalse(capture.has("generation"));assertFalse(capture.has("focused"))
        assertFalse(capture.has("status"));assertEquals("IllegalStateException",capture.getString("ioError"))
    }

    private fun guardJournal()=JSONObject("""{
        "pid":91,"controller":1768398,"round":2,"action":12,"identity":10415,"unit":1,
        "generation":223,"epoch":3,"deliveredAt":1000,"stage":"card","status":"blocked",
        "reason":"readback_timeout","board":"PRIVATE-BOARD","profile":"PRIVATE-PROFILE",
        "before":{"action":12,"identity":10415,"unit":1,"equipped":true,"selectedDefense":false,
                  "defense":1763778,"portrait":1753334,"picked":41,"path":["PRIVATE-PATH"]},
        "after":{"action":12,"identity":10415,"unit":1,"equipped":false,"selectedDefense":false,
                 "defense":0,"portrait":1753334,"picked":0,"hand":["PRIVATE-HAND"]}
    }""")

    @Test fun exportsOnlyTypedGuardReadbackEvenAfterPlannerClearsItsHand() {
        val task=JSONObject().put("status","paused").put("smartGuardEvidence",guardJournal())
        val frame=JSONObject("""{"pid":91,"battle":{"controllerId":1768398,"round":2,"turnKnown":true}}""")
        val out=CruiseDiagnostics.snapshot(task,frame,null,null,2000)
        val guard=out.getJSONObject("smartGuardEvidence")
        assertFalse(out.has("helm"))
        assertFalse(out.toString().contains("PRIVATE"))
        assertEquals("readback_timeout",guard.getString("reason"))
        assertEquals(12,guard.getInt("action"))
        assertEquals(10415,guard.getInt("identity"))
        assertTrue(guard.getBoolean("scopeMatchesFrame"))
        val before=guard.getJSONObject("before")
        val after=guard.getJSONObject("after")
        assertTrue(before.getBoolean("equipped"))
        assertEquals(1763778,before.getInt("defense"))
        assertEquals(41,before.getInt("picked"))
        assertFalse(after.getBoolean("equipped"))
        assertFalse(after.getBoolean("selectedDefense"))
        assertEquals(0,after.getInt("defense"))
        assertEquals(0,after.getInt("picked"))
        assertEquals(1753334,after.getInt("portrait"))
        assertFalse(CruiseDiagnostics.snapshot(task,null,null,null,2000).getJSONObject("smartGuardEvidence")
            .has("scopeMatchesFrame"))
    }

    @Test fun doesNotMisattributeGuardEvidenceFromAnotherRoundOrExportUnexpectedFields() {
        val journal=guardJournal().put("status","sent")
        val task=JSONObject().put("smartGuardEvidence",journal)
        val frame=JSONObject("""{"pid":91,"battle":{"controllerId":1768398,"round":3,"turnKnown":true}}""")
        assertFalse(CruiseDiagnostics.snapshot(task,frame,null,null,2000).has("smartGuardEvidence"))
        journal.put("status","blocked").put("reason","PRIVATE-TOKEN")
        journal.getJSONObject("after").put("action",17)
        val history=CruiseDiagnostics.snapshot(task,frame,null,null,2000).getJSONObject("smartGuardEvidence")
        assertFalse(history.getBoolean("scopeMatchesFrame"))
        assertFalse(history.has("after"))
        assertFalse(history.has("reason"))
        journal.put("identity","10415")
        assertFalse(CruiseDiagnostics.snapshot(task,frame,null,null,2000).has("smartGuardEvidence"))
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
