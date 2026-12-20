package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Synthetic replay of feedback #9's exact structural evidence; no private archive content. */
class SettlementRecoveryTest {
    private val cfg=CruisePlanSettings(mirror=true,hard=false,saveRewards=false,weeklyBonus=0,maxModules=5,automaticModules=false)
    private val step=cfg.plan().steps.single()
    private val root="[Canvas]MirrorDungeonPanels/TextOkPopup(Clone)/MainPanel"
    private val ok=CruiseControl(3,"$root/[Button]Ok",emptyList(),500.0,400.0)
    private val cancel=ok.copy(id=4,path="$root/[Button]Cancel",x=300.0)
    private fun panel()=JSONObject().put("type","MainUI.MirrorDungeonRewardPopup_Season4").put("instance",20)
        .put("hard",false).put("selectedBonus",0).put("rewardBonus",0).put("remainingBonus",0)
        .put("moduleCost",5).put("starlightCost",0).put("confirmable",true).put("confirm",1)
        .put("receiveExpectedText","Original expected description")
    private fun popup()=JSONObject().put("type","MainUI.TextOkUIPopup").put("instance",30)
        .put("confirmationOwner",20).put("description","Translated confirmation description")
        .put("hasConfirmAction",true).put("confirmReachable",true).put("cancelReachable",true)
        .put("confirm",3).put("cancel",4).put("receive",3)
    private fun frame(at:Long,p:JSONObject=panel(),q:JSONObject?=popup(),gen:Long=at,modules:Int=62,
        controls:List<CruiseControl> =listOf(CruiseControl(1,"[Canvas]MirrorDungeonPanels/MirrorDungeonRewardPopup/Confirm",emptyList(),600.0,600.0),ok,cancel)) =
        CruiseFrame(7,gen,at,1200,800,controls,"settlement",JSONObject().put("focused",true).put("displayEpoch",2)
            .put("capturedMs",at).put("capturedElapsed",at).put("models",JSONArray().put(p).apply{if(q!=null)put(q)}
                .put(JSONObject().put("type","Cruise.UserResources").put("modules",modules))
                .put(JSONObject().put("type","Cruise.MirrorSave").put("running",true)))
            .put("inventory",JSONObject().put("ready",true).put("session","7-1").put("sampledAt",at)
                .put("starlight",2460).put("personalityPoints",JSONArray())))
    private fun state()=JSONObject().put("status","running").put("plan",cfg.plan().json())
    private fun armed():JSONObject {
        val s=state()
        assertEquals("plan_mirror_review",CruiseMirrorRewards.next(s,frame(3000,q=null),step,3000)?.purpose)
        s.put("pending",JSONObject().put("id","rejected-review").put("pid",7).put("createdAt",3000)
            .put("purpose","plan_mirror_review").put("generation",3000))
        assertTrue(CruiseReceipts.settle(s,JSONObject().put("id","rejected-review").put("attempted",false)
            .put("delivered",false).put("reason","occluded").put("at",3100)))
        assertFalse(s.has("mirrorRewardTx"))
        s.put("lastInput",JSONObject().put("pid",7).put("purpose","plan_mirror_review").put("delivered",false)
            .put("attempted",false).put("reason","occluded").put("at",3100).put("generation",3000))
        return s
    }
    private fun retry():JSONObject {
        val s=armed()
        assertNull(CruiseMirrorRewards.next(s,frame(4000,q=null),step,4000))
        assertEquals("plan_mirror_review",CruiseMirrorRewards.next(s,frame(5000,q=null),step,5000)?.purpose)
        assertTrue(s.getJSONObject("mirrorRewardTx").getBoolean("retriedReview"))
        return s
    }
    private fun delivered():JSONObject = retry().put("lastInput",JSONObject().put("pid",7)
        .put("purpose","plan_mirror_review").put("delivered",true).put("attempted",true).put("at",5200).put("generation",5000))

    @Test fun recoveryNeverClosesTheRewardPageEvenAfterAnOccludedReview() {
        val s=armed().put("status","recovering").put("resumeStartedAt",1000).put("resumeScene","settlement")
            .put("resumeSceneAt",1000).put("resumeFrameAt",1000)
            .put("blockedNavigation",JSONObject().put("pid",7).put("scene","settlement"))
        val close=ok.copy(id=5,path="[Canvas]MirrorDungeonPanels/MirrorDungeonRewardPopup/Cancel")
        val f=frame(5000,q=null,controls=listOf(close))
        assertNull(CruiseResume.next(s,f,5000))
        assertEquals("running",s.getString("status"))
        assertEquals(0,s.optInt("recoverySteps"))
    }
    @Test fun unrelatedPageStillUsesItsReversibleClose() {
        val s=state().put("status","recovering").put("resumeStartedAt",1000).put("resumeScene","settlement")
            .put("resumeSceneAt",1000).put("resumeFrameAt",1000)
            .put("blockedNavigation",JSONObject().put("pid",7).put("scene","settlement"))
        val close=ok.copy(id=5,path="[Canvas]RatioMainUI/OtherPanel/Close")
        val f=frame(5000,q=null,controls=listOf(close)).apply{raw.put("models",JSONArray())}
        assertEquals("recover",CruiseResume.next(s,f,5000)?.purpose)
    }
    @Test fun sameOwnerRecoveryPopupIsNotProofOfReceiveEvenIfItsTextMatches() {
        for(q in listOf(popup(),popup().put("description",panel().getString("receiveExpectedText")))) {
            val s=armed().put("lastInput",JSONObject().put("pid",7).put("purpose","recover")
                .put("delivered",true).put("at",3500).put("generation",3500))
            assertNull(CruiseMirrorRewards.next(s,frame(4000,q=q),step,4000))
            assertFalse(s.has("mirrorRewardTx"))
        }
    }
    @Test fun barePopupNeverCreatesAClaimOrClicksItsUnderlyingPage() {
        val s=state();assertNull(CruiseMirrorRewards.next(s,frame(4000),step,4000));assertFalse(s.has("mirrorRewardTx"))
    }
    @Test fun rejectedReviewRetriesTheReviewOnlyAfterTwoStableCaptures() {
        val s=retry();assertEquals("review",s.getJSONObject("mirrorRewardTx").getString("phase"))
        assertEquals(3000L,s.getJSONObject("mirrorRewardTx").getLong("reviewIntentAt"))
    }
    @Test fun sameCaptureCannotRetryButAnewCaptureWithinSameUiEpochCan() {
        val s=armed();assertNull(CruiseMirrorRewards.next(s,frame(4000,q=null),step,4000))
        assertNull(CruiseMirrorRewards.next(s,frame(4000,q=null),step,4500))
        assertEquals("plan_mirror_review",CruiseMirrorRewards.next(s,frame(5000,q=null,gen=4000),step,5000)?.purpose)
    }
    @Test fun attemptedUnknownOrOtherInputCannotBeRetried() {
        for(last in listOf(JSONObject().put("purpose","recover").put("delivered",true),
            JSONObject().put("purpose","plan_mirror_receive").put("attempted",false),
            JSONObject().put("purpose","plan_mirror_review").put("attempted",true).put("delivered",false),
            JSONObject().put("purpose","plan_mirror_review").put("attempted",false).put("delivered",false).put("generation",2999))) {
            val s=armed();val base=s.getJSONObject("lastInput")
            for(k in last.keys())base.put(k,last.get(k))
            assertNull(CruiseMirrorRewards.next(s,frame(4000,q=null),step,4000));assertFalse(s.has("mirrorRewardTx"))
        }
    }
    @Test fun quoteBalanceBudgetRoundOrDiscardChangeCannotRetry() {
        for((s,f)in listOf(armed() to frame(4000,q=null,modules=61),armed() to frame(4000,q=null,p=panel().put("moduleCost",4)),
            armed().put("modulesUsed",5) to frame(4000,q=null),armed().put("completedInStep",1) to frame(4000,q=null),
            armed().put("existingMirrorTx",JSONObject().put("phase","discardReview")) to frame(4000,q=null))) {
            assertNull(CruiseMirrorRewards.next(s,f,step,4000));assertFalse(s.has("mirrorRewardTx"))
        }
    }
    @Test fun freshFrameAndUnchangedUserInputAreRequiredForRetry() {
        for(f in listOf(frame(123001,q=null),frame(4000,q=null).copy(pid=8),
            frame(4000,q=null).apply{raw.put("lastUserInput",JSONObject().put("at",3500))},
            frame(4000,q=null).apply{raw.put("truncated",true)},frame(4000,q=null).apply{raw.put("focused",false)})) {
            val s=armed();assertNull(CruiseMirrorRewards.next(s,f,step,f.elapsed));assertFalse(s.has("mirrorRewardTx"))
        }
        val s=armed();assertNull(CruiseMirrorRewards.next(s,frame(4000,q=null),step,8001));assertFalse(s.has("mirrorRewardTx"))
    }
    @Test fun movingTheReviewButtonOrEpochInvalidatesTheSavedSample() {
        for(f in listOf(frame(5000,q=null,controls=listOf(CruiseControl(1,"[Canvas]MirrorDungeonPanels/MirrorDungeonRewardPopup/Confirm",emptyList(),620.0,600.0))),
            frame(5000,q=null).apply{raw.put("displayEpoch",3)})) {
            val s=armed();assertNull(CruiseMirrorRewards.next(s,frame(4000,q=null),step,4000))
            assertNull(CruiseMirrorRewards.next(s,f,step,5000));assertFalse(s.has("mirrorRewardTx"))
        }
    }
    @Test fun confirmedDeliveredReviewCanBindTranslatedPopupThenSubmitOnce() {
        val s=delivered();assertNull(CruiseMirrorRewards.next(s,frame(6000),step,6000))
        val action=CruiseMirrorRewards.next(s,frame(7000),step,7000)
        assertEquals("plan_mirror_receive",action?.purpose);assertEquals(3,action?.control?.id)
        assertEquals("sent",s.getJSONObject("mirrorRewardTx").getString("phase"))
    }
    @Test fun noDeliveredReviewReceiptMeansNoPopupConfirmation() {
        val s=retry();assertNull(CruiseMirrorRewards.next(s,frame(6000),step,6000))
        assertNull(CruiseMirrorRewards.next(s,frame(7000),step,7000))
        assertEquals("review",s.getJSONObject("mirrorRewardTx").getString("phase"))
    }
    @Test fun repeatedConfirmationCaptureCannotSubmit() {
        val s=delivered();assertNull(CruiseMirrorRewards.next(s,frame(6000),step,6000))
        assertNull(CruiseMirrorRewards.next(s,frame(6000),step,6500))
        assertEquals("plan_mirror_receive",CruiseMirrorRewards.next(s,frame(7000,gen=6000),step,7000)?.purpose)
    }
    @Test fun changedOrUnownedPopupCannotSubmitEvenWithDirectBinding() {
        for(f in listOf(frame(7000,q=popup().put("confirmationOwner",21)),frame(7000,q=popup().put("instance",31)),
            frame(7000,q=popup().put("description","Discard rewards")),frame(7000).copy(controls=listOf(ok.copy(x=520.0),cancel)),
            frame(7000,p=panel().put("moduleCost",4)),frame(7000,modules=61),
            frame(7000,p=panel().put("receive",3),q=popup().put("confirmationOwner",21)),
            frame(7000).apply{raw.put("lastUserInput",JSONObject().put("at",6500))},frame(7000).apply{raw.put("displayEpoch",3)})) {
            val s=delivered();assertNull(CruiseMirrorRewards.next(s,frame(6000),step,6000))
            assertNull(CruiseMirrorRewards.next(s,f,step,7000));assertEquals("review",s.getJSONObject("mirrorRewardTx").getString("phase"))
        }
    }
    @Test fun budgetAndPreserveRewardPermissionRemainInForceAtConfirmation() {
        val s=delivered();assertNull(CruiseMirrorRewards.next(s,frame(6000),step,6000));s.put("modulesUsed",5)
        assertNull(CruiseMirrorRewards.next(s,frame(7000),step,7000))
        val other=delivered();assertNull(CruiseMirrorRewards.next(other,frame(6000),step,6000))
        assertNull(CruiseMirrorRewards.next(other,frame(7000),cfg.copy(saveRewards=true).plan().steps.single(),7000))
        assertEquals("review",other.getJSONObject("mirrorRewardTx").getString("phase"))
    }
    @Test fun originalExpiryIsNotRenewedByRetryOrResume() {
        val s=delivered();s.getJSONObject("mirrorRewardTx").put("at",123000)
        assertNull(CruiseMirrorRewards.next(s,frame(123001),step,123001))
        assertNull(CruiseMirrorRewards.next(s,frame(124001),step,124001))
        assertEquals(3000L,s.getJSONObject("mirrorRewardTx").getLong("reviewIntentAt"))
        assertEquals("review",s.getJSONObject("mirrorRewardTx").getString("phase"))
    }
    @Test fun missingClaimReceiptNeverCausesDuplicateSubmission() {
        val s=delivered();CruiseMirrorRewards.next(s,frame(6000),step,6000)
        assertEquals("plan_mirror_receive",CruiseMirrorRewards.next(s,frame(7000),step,7000)?.purpose)
        for(t in listOf(8000L,15000L,130001L))assertNull(CruiseMirrorRewards.next(s,frame(t),step,t))
        assertEquals("sent",s.getJSONObject("mirrorRewardTx").getString("phase"));assertEquals("paused",s.getString("status"))
    }
    @Test fun saveRewardsDoesNotStartRetry() {
        val s=armed();assertNull(CruiseMirrorRewards.next(s,frame(4000,q=null),cfg.copy(saveRewards=true).plan().steps.single(),4000))
        assertFalse(s.has("mirrorRewardTx"));assertFalse(s.has("mirrorRewardReviewIntent"))
    }
    @Test fun verifiedProcessRestartUsesItsOwnExistingQuoteRevalidation() {
        val s=state();CruiseMirrorRewards.next(s,frame(3000,q=null),step,3000)
        assertTrue(s.has("mirrorRewardReviewIntent"))
        s.put("lastInput",JSONObject().put("pid",7).put("purpose","plan_mirror_review").put("delivered",true))
            .put("mirrorFloor",4).put("mirrorClearedFloor",4)
        CruiseMirrorRewards.restartUnsubmittedReview(s,8)
        assertFalse(s.has("mirrorRewardTx"));assertFalse(s.has("mirrorRewardReviewIntent"))
        assertTrue(s.has("mirrorRewardReviewRestart"))
    }

    @Test fun republishingOneNativeSnapshotCannotSatisfyEitherTwoFrameGate() {
        val s=armed();assertNull(CruiseMirrorRewards.next(s,frame(4000,q=null),step,4000))
        val repeated=frame(5000,q=null).apply{raw.put("capturedElapsed",4000)}
        assertNull(CruiseMirrorRewards.next(s,repeated,step,5000))
        assertEquals("plan_mirror_review",CruiseMirrorRewards.next(s,frame(6000,q=null),step,6000)?.purpose)
        val other=delivered();assertNull(CruiseMirrorRewards.next(other,frame(6000),step,6000))
        assertNull(CruiseMirrorRewards.next(other,frame(7000).apply{raw.put("capturedElapsed",6000)},step,7000))
        assertEquals("plan_mirror_receive",CruiseMirrorRewards.next(other,frame(8000),step,8000)?.purpose)
    }
    @Test fun nativeCaptureMustExistAndPostdateTheReviewDelivery() {
        val s=armed();assertNull(CruiseMirrorRewards.next(s,frame(4000,q=null).apply{raw.remove("capturedElapsed")},step,4000))
        val other=delivered();assertNull(CruiseMirrorRewards.next(other,frame(6000).apply{raw.put("capturedElapsed",5100)},step,6000))
        assertNull(CruiseMirrorRewards.next(other,frame(7000),step,7000))
        assertEquals("plan_mirror_receive",CruiseMirrorRewards.next(other,frame(8000),step,8000)?.purpose)
    }
    @Test fun transientGeometryAndDisplayChangesMustResampleThenCanProceed() {
        val s=armed();assertNull(CruiseMirrorRewards.next(s,frame(4000,q=null),step,4000))
        val moved=frame(5000,q=null,controls=listOf(CruiseControl(1,"[Canvas]MirrorDungeonPanels/MirrorDungeonRewardPopup/Confirm",emptyList(),620.0,600.0)))
        moved.raw.put("displayEpoch",3)
        assertNull(CruiseMirrorRewards.next(s,moved,step,5000))
        val stable=frame(6000,q=null,controls=moved.controls).apply{raw.put("displayEpoch",3)}
        assertEquals("plan_mirror_review",CruiseMirrorRewards.next(s,stable,step,6000)?.purpose)
        val other=delivered();assertNull(CruiseMirrorRewards.next(other,frame(6000),step,6000))
        assertNull(CruiseMirrorRewards.next(other,frame(7000,controls=listOf(ok.copy(x=520.0),cancel)),step,7000))
        assertEquals("plan_mirror_receive",CruiseMirrorRewards.next(other,frame(8000,controls=listOf(ok.copy(x=520.0),cancel)),step,8000)?.purpose)
    }
    @Test fun changedDialogMeaningDoesNotBecomeAuthorizedByResampling() {
        val s=delivered();assertNull(CruiseMirrorRewards.next(s,frame(6000),step,6000))
        for(t in listOf(7000L,8000L,9000L))assertNull(CruiseMirrorRewards.next(s,frame(t,q=popup().put("description","Discard rewards")),step,t))
        assertEquals("paused",s.getString("status"));assertEquals("review",s.getJSONObject("mirrorRewardTx").getString("phase"))
    }
    @Test fun repeatedPreDownRejectionsHaveAnExplicitThreeAttemptLimit() {
        val s=retry()
        fun reject(at:Long) {
            s.put("pending",JSONObject().put("id","reject-$at").put("pid",7).put("createdAt",at)
                .put("purpose","plan_mirror_review").put("generation",at))
            assertTrue(CruiseReceipts.settle(s,JSONObject().put("id","reject-$at").put("attempted",false)
                .put("delivered",false).put("reason","occluded").put("at",at+100)))
            s.put("lastInput",JSONObject().put("pid",7).put("purpose","plan_mirror_review").put("attempted",false)
                .put("delivered",false).put("reason","occluded").put("at",at+100).put("generation",at))
        }
        reject(5000)
        assertNull(CruiseMirrorRewards.next(s,frame(6000,q=null),step,6000))
        assertEquals("plan_mirror_review",CruiseMirrorRewards.next(s,frame(7000,q=null),step,7000)?.purpose)
        reject(7000)
        for(t in listOf(8000L,9000L,10000L))assertNull(CruiseMirrorRewards.next(s,frame(t,q=null),step,t))
        assertEquals("paused",s.getString("status"));assertEquals(3,s.getJSONObject("mirrorRewardReviewIntent").getInt("reviewAttempts"))
    }

    @Test fun twoFreshCapturesDoNotBypassTheRetryCadence() {
        val s=armed();assertNull(CruiseMirrorRewards.next(s,frame(3200,q=null),step,3200))
        assertNull(CruiseMirrorRewards.next(s,frame(3300,q=null),step,3300))
        assertEquals("plan_mirror_review",CruiseMirrorRewards.next(s,frame(4500,q=null),step,4500)?.purpose)
    }

}
