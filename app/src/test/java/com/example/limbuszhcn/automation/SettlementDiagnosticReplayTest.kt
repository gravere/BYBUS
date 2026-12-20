package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Original #9 diagnostic values, normalized IDs/times and synthetic controls/balances.
 * The selected archived summaries are not full frames: JVM structural checks, not a device replay. */
class SettlementDiagnosticReplayTest {
    private val evidence=JSONObject(requireNotNull(javaClass.getResourceAsStream("/feedback/desk9-settlement-diagnostic.json"))
        .bufferedReader().use { it.readText() })
    private val rejected=evidence.getJSONArray("rejectedReviews")
    private val afterReject=evidence.getJSONArray("samples").getJSONObject(1)
    private val afterRecovery=evidence.getJSONArray("samples").getJSONObject(2)
    private val firstReceipt=afterReject.getJSONObject("lastInput")
    private val pid=firstReceipt.getInt("pid")
    private val cfg=CruisePlanSettings(mirror=true,hard=false,saveRewards=false,weeklyBonus=0,maxModules=5,automaticModules=false)
    private val step=cfg.plan().steps.single()
    private val review=CruiseControl(1,"[Canvas]MirrorDungeonPanels/MirrorDungeonRewardPopup/Confirm",emptyList(),600.0,600.0)
    private val ok=review.copy(id=3,path="[Canvas]MirrorDungeonPanels/TextOkPopup(Clone)/MainPanel/[Button]Ok")
    private val cancel=ok.copy(id=4,path="[Canvas]MirrorDungeonPanels/TextOkPopup(Clone)/MainPanel/[Button]Cancel")
    private fun state()=JSONObject().put("status","running").put("plan",cfg.plan().json())
        .put("planStep",0).put("completedInStep",1)
    private fun panel():JSONObject {
        val original=afterReject.getJSONObject("settlement")
        return JSONObject().put("type","MainUI.MirrorDungeonRewardPopup_Season4").put("instance",20)
            .put("confirm",review.id).put("receiveExpectedText","SYNTHETIC expected description").apply {
                for(key in listOf("moduleCost","selectedBonus","rewardBonus","remainingBonus","starlightCost","hard","confirmable"))
                    put(key,original.get(key))
            }
    }
    private fun popup()=JSONObject().put("type","MainUI.TextOkUIPopup").put("instance",30)
        .put("confirmationOwner",20).put("description","SYNTHETIC different description")
        .put("hasConfirmAction",true).put("confirmReachable",true).put("cancelReachable",true)
        .put("confirm",ok.id).put("cancel",cancel.id).put("receive",ok.id)
    private fun frame(at:Long,generation:Long,popup:JSONObject?=null,controls:List<CruiseControl> =listOf(review,ok,cancel)):CruiseFrame {
        val raw=JSONObject().put("pid",pid).put("generation",generation).put("receivedElapsed",at)
            .put("focused",true).put("privateDisplay",false).put("displayEpoch",2)
            .put("capturedMs",at).put("capturedElapsed",at).put("models",JSONArray().put(panel()).apply { if(popup!=null)put(popup) }
                .put(JSONObject().put("type","Cruise.UserResources").put("modules",62))
                .put(JSONObject().put("type","Cruise.MirrorSave").put("running",true)))
            .put("inventory",JSONObject().put("ready",true).put("session","synthetic-session").put("sampledAt",at)
                .put("starlight",2460).put("personalityPoints",JSONArray()))
        return CruiseFrame(pid,generation,at,1200,800,controls,"settlement",raw)
    }
    private fun settleRejected(s:JSONObject,r:JSONObject) {
        val id="synthetic-rejected-${r.getLong("generation")}"
        s.put("pending",JSONObject().put("id",id).put("pid",pid).put("createdAt",r.getLong("at")-1)
            .put("purpose","plan_mirror_review").put("generation",r.getLong("generation")))
        assertTrue(CruiseReceipts.settle(s,JSONObject().put("id",id).put("attempted",false)
            .put("delivered",false).put("reason","occluded").put("at",r.getLong("at"))))
        s.put("lastInput",JSONObject().put("pid",pid).put("at",r.getLong("at")).put("generation",r.getLong("generation"))
            .put("purpose","plan_mirror_review").put("attempted",false).put("delivered",false).put("reason","occluded"))
        assertFalse(s.has("mirrorRewardTx"))
    }
    private fun armed():JSONObject {
        val s=state();val at=firstReceipt.getLong("at")-1
        assertEquals("plan_mirror_review",CruiseMirrorRewards.next(s,frame(at,firstReceipt.getLong("generation")),step,at)?.purpose)
        settleRejected(s,firstReceipt);return s
    }
    @Test fun archiveFactsKeepReceiptAndCallbackSemanticsSeparate() {
        assertEquals("diagnostic-derived-normalized",evidence.getString("evidenceKind"))
        assertEquals(95,rejected.length())
        assertEquals(149153L,rejected.getJSONObject(94).getLong("at")-rejected.getJSONObject(0).getLong("at"))
        assertEquals("occluded",firstReceipt.getString("reason"))
        assertFalse(firstReceipt.getBoolean("attempted"));assertFalse(firstReceipt.getBoolean("delivered"))
        assertEquals(0,afterReject.getJSONObject("settlement").getJSONObject("review").length())
        val confirmation=afterRecovery.getJSONObject("settlement").getJSONArray("confirmation").getJSONObject(0)
        assertTrue(confirmation.getBoolean("ownerMatches"));assertTrue(confirmation.getBoolean("receiveBound"))
        assertFalse(confirmation.getBoolean("textMatches"))
        assertEquals("recover",afterRecovery.getJSONObject("lastInput").getString("purpose"))
    }
    @Test fun rejectedBeforeDownExportsSurvivingIntentInsteadOfAnEmptyReviewOnly() {
        val s=armed();val at=afterReject.getLong("collectedElapsed");val before=s.toString()
        val output=CruiseDiagnostics.snapshot(s,frame(at,afterReject.getJSONObject("capture").getLong("generation")).raw,null,null,at)
        assertEquals(0,output.getJSONObject("settlement").getJSONObject("review").length())
        val intent=output.getJSONObject("settlementReviewIntent")
        assertEquals(1,intent.getInt("reviewAttempts"));assertEquals(pid,intent.getInt("pid"))
        assertEquals(firstReceipt.getLong("at")-1,intent.getLong("reviewIntentAt"))
        assertEquals(firstReceipt.getLong("generation"),intent.getLong("reviewGeneration"))
        assertEquals(before,s.toString())
    }
    @Test fun sameOwnerPopupAfterTheArchivedRecoveryCannotBecomeAClaim() {
        val s=armed().put("lastInput",JSONObject(afterRecovery.getJSONObject("lastInput").toString()))
        val at=afterRecovery.getLong("collectedElapsed")
        assertNull(CruiseMirrorRewards.next(s,frame(at,afterRecovery.getJSONObject("capture").getLong("generation"),popup()),step,at))
        assertFalse(s.has("mirrorRewardTx"));assertEquals(0,s.optInt("modulesUsed"))
        assertEquals(1,s.getJSONObject("mirrorRewardReviewIntent").getInt("reviewAttempts"))
    }
    @Test fun typedRewardPageCannotBeClosedByGenericRecovery() {
        val s=armed().put("status","recovering").put("resumeStartedAt",firstReceipt.getLong("at")-2000)
            .put("resumeScene","settlement").put("resumeSceneAt",firstReceipt.getLong("at")-2000)
            .put("resumeFrameAt",firstReceipt.getLong("at")-2000)
            .put("blockedNavigation",JSONObject().put("pid",pid).put("scene","settlement"))
        val close=cancel.copy(id=5,path="[Canvas]MirrorDungeonPanels/MirrorDungeonRewardPopup/Cancel")
        val at=afterReject.getLong("collectedElapsed")
        assertNull(CruiseResume.next(s,frame(at,afterReject.getJSONObject("capture").getLong("generation"),controls=listOf(close)),at))
        assertEquals("running",s.getString("status"));assertEquals(0,s.optInt("recoverySteps"))
    }
    @Test fun historicalNinetyFiveReceiptCadenceCannotCreateNinetyFiveReviewAttempts() {
        // Counterfactual current-code run. Stable intermediate captures and controls are synthetic,
        // while the rejected receipt cadence/generation deltas come from the original archive.
        val s=state();var sent=0
        for(i in 0 until rejected.length()) {
            if(s.optString("status")!="running")break
            val r=rejected.getJSONObject(i);val at=r.getLong("at");val gen=r.getLong("generation")
            val action=CruiseMirrorRewards.next(s,frame(at-6,gen),step,at-6)
                ?:CruiseMirrorRewards.next(s,frame(at-1,gen),step,at-1)
            if(action!=null) { assertEquals("plan_mirror_review",action.purpose);sent++;settleRejected(s,r) }
        }
        assertEquals(3,sent);assertEquals(3,s.getJSONObject("mirrorRewardReviewIntent").getInt("reviewAttempts"))
        assertNotEquals("running",s.getString("status"));assertFalse(s.has("mirrorRewardTx"))
        assertEquals(0,s.optInt("modulesUsed"))
    }
    @Test fun retainedIntentIsVisibleWithoutAPanelAndExportsOnlyTypedOperationalFields() {
        val s=armed();val tx=s.getJSONObject("mirrorRewardReviewIntent")
        tx.put("secret","PRIVATE-CONTENT").put("reviewLastTouch","PRIVATE-TOUCH")
            .put("before",62).put("starBefore",2460).put("retrySample",JSONObject().put("signature","PRIVATE-PATH"))
        val original=s.toString()
        val intent=CruiseDiagnostics.snapshot(s,null,null,null,firstReceipt.getLong("at")+5000).getJSONObject("settlementReviewIntent")
        assertFalse(intent.toString().contains("PRIVATE"));assertFalse(intent.has("before"));assertFalse(intent.has("starBefore"))
        assertFalse(intent.has("retrySample"));assertEquals(original,s.toString())
        assertTrue(intent.keySet().all { it in setOf("pid","at","reviewPanel","reviewGeneration","reviewIntentAt","reviewAttempts","planStep","completedInStep") })
    }
    @Test fun absentIntentDoesNotInventAReviewAndStringFieldsDoNotBecomeAuthority() {
        assertFalse(CruiseDiagnostics.snapshot(state(),null,null,null,1).has("settlementReviewIntent"))
        val s=state().put("mirrorRewardReviewIntent",JSONObject().put("pid","16760").put("reviewAttempts","3")
            .put("phase","PRIVATE").put("description","PRIVATE").put("reviewIntentAt",620255454L))
        val before=s.toString()
        val intent=CruiseDiagnostics.snapshot(s,null,null,null,1).getJSONObject("settlementReviewIntent")
        assertEquals(setOf("reviewIntentAt"),intent.keySet());assertEquals(before,s.toString())
    }
}
