package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruisePopupsTest {
    private fun state()=JSONObject().put("status","running")
    private fun popup(type:String="MainUI.TextOkUIPopup")=JSONObject().put("type",type).put("instance",33)
        .put("confirm",7).put("description","购买失败").put("hasConfirmAction",false)
    private fun net(error:Boolean=true,connecting:Boolean=false)=JSONObject().put("type","NetworkingUI")
        .put("instance",45).put("errorActive",error).put("connecting",connecting).put("retry",7)
        .put("retryEnabled",true).put("description","网络连接失败")
    private fun frame(at:Long=1000,vararg m:JSONObject,enabled:Boolean=true)=CruiseFrame(99,at,at,1200,800,
        (1..8).filter{enabled||it!=7}.map{CruiseControl(it,"Canvas/Popup/Button$it",emptyList(),100.0,100.0)},
        "scene",JSONObject().put("models",JSONArray(m.toList())).put("focused",true))
    private fun deliver(s:JSONObject,action:CruiseBattle.Action,at:Long,delivered:Boolean=true,attempted:Boolean=delivered) {
        s.put("pending",JSONObject().put("id","input-$at").put("purpose",action.purpose).put("createdAt",at).put("pid",99))
        assertTrue(CruiseReceipts.settle(s,JSONObject().put("id","input-$at").put("delivered",delivered)
            .put("attempted",attempted).put("at",at)))
    }
    @Test fun paymentErrorAndPureInformationAreAcknowledgedWithoutChangingJobJournals() {
        for(type in listOf("GlobalPopupUI","MainUI.AlarmUIPopup","MainUI.MinimalTextOkUIPopup","MainUI.TextOkUIPopup")) {
            val s=state().put("shopTransaction",JSONObject().put("before",100).put("phase","sent"))
            val action=CruisePopups.next(s,frame(1000,popup(type)),1000).action!!
            assertEquals(7,action.control.id);assertEquals(CruisePopups.ACK,action.purpose)
            deliver(s,action,1100)
            assertEquals("sent",s.getJSONObject("shopTransaction").getString("phase"))
            assertNull(CruisePopups.next(s,frame(3000,popup(type)),3000).action)
            assertEquals("running",s.getString("status"))
        }
    }
    @Test fun recommendationAcknowledgesItsActualCallbackWithoutAnyLevelThreshold() {
        for(level in listOf(1,20,60,100)) {
            val m=popup().put("description","推荐等级 $level").put("hasConfirmAction",true).put("cancel",8)
                .put("confirmMethod","<OpenStageRecommendLevelAlramPopup>b__0")
                .put("confirmDeclaringType","LimbusCompany.WarningUILibs.WarningStageRecommendLevel+<>c__DisplayClass2_0")
            assertEquals(CruisePopups.ACK,CruisePopups.next(state(),frame(1000,m),1000).action?.purpose)
        }
    }
    @Test fun levelDescriptionIdentityWorksWithTheActualFormationCallbackAndAnyLocale() {
        for(id in listOf("stage_recommend_level_popup_battle_participant_desc",
                "stage_recommend_level_popup_dungeon_entrance_desc","mirror_hard_recommended_level_popup_desctiption")) {
            val m=popup().put("hasConfirmAction",true).put("cancel",8).put("descriptionId",id)
                .put("description","현재 평균 레벨: 39 / 65")
                .put("confirmMethod","<OpenSelectFormation>b__2")
                .put("confirmDeclaringType","MainUI.MirrorDungeonEntranceScrollUIPanel+<>c__DisplayClass64_1")
            assertEquals(CruisePopups.ACK,CruisePopups.next(state(),frame(1000,m),1000).action?.purpose)
            m.put("descriptionId","mainui_stageinfo_recommendlevel")
            assertEquals(8,CruisePopups.next(state(),frame(1000,m),1000).action?.control?.id)
        }
    }
    @Test fun unknownActionCannotBorrowTheLevelWarningCaptionOrCallbackName() {
        for(m in listOf(popup().put("hasConfirmAction",true),
                popup().put("hasConfirmAction",true).put("confirmMethod","<OpenStageRecommendLevelAlramPopup>b__0")
                    .put("confirmDeclaringType","PaidShop+<>c__DisplayClass2_0"))) {
            val s=state();assertNull(CruisePopups.next(s,frame(1000,m),1000).action)
            assertNull(CruisePopups.next(s,frame(3000,m),3000).action)
            assertEquals("paused",s.getString("status"));assertTrue(s.has("popupLast"))
        }
    }
    @Test fun missingCallbackReadDoesNotMeanThereIsNoAction() {
        val m=popup().apply{remove("hasConfirmAction")}
        assertNull(CruisePopups.next(state(),frame(1000,m),1000).action)
    }
    @Test fun playerAndPassLevelPopupsRemainHandledBeforeJobs() {
        for(type in listOf("MainUI.BattleResult.PlayerLevelUpUIPopup","MainUI.BattlePassLevelExpPopup")) {
            val f=frame(1000,popup(type));val s=state()
            assertTrue(CruisePopups.present(f));assertEquals("plan_level_notice",CruisePopups.next(s,f,1000).action?.purpose)
        }
    }
    @Test fun unknownDialogCanBeDetectedBeforeTheTitleIsReady() {
        assertTrue(CruisePopups.present(frame(1000,popup().put("hasConfirmAction",true))))
        assertTrue(CruisePopups.present(frame(1000,net(),enabled=false)))
    }
    @Test fun aPooledAcknowledgementCanBeUsedAgainAfterDisappearing() {
        val s=state();CruisePopups.next(s,frame(1000,popup()),1000)
        CruisePopups.next(s,frame(2000),2000)
        assertNotNull(CruisePopups.next(s,frame(3000,popup()),3000).action)
    }
    @Test fun aDialogThatNeverClosesRetriesWithFreshFramesThenPauses() {
        val s=state()
        for(now in listOf(1000L,10000L,19000L)) {
            val a=CruisePopups.next(s,frame(now,popup()),now).action!!
            deliver(s,a,now+100)
            assertNull(CruisePopups.next(s,frame(now+1000,popup()),now+1000).action)
        }
        assertNull(CruisePopups.next(s,frame(28000,popup()),28000).action)
        assertEquals("paused",s.getString("status"))
    }
    @Test fun authorizedShopAndRewardConfirmationsAreDelegatedToTheirExistingHandlers() {
        val m=popup().put("hasConfirmAction",true)
        val shop=JSONObject().put("type","Dungeon.Shop.MirrorDungeonShopUIController").put("confirm",7)
        assertFalse(CruisePopups.next(state(),frame(1000,m,shop),1000).handled)
        val reward=JSONObject().put("type","MainUI.MirrorDungeonRewardPopup_Season4").put("instance",44)
        assertFalse(CruisePopups.next(state(),frame(1000,m.put("confirmationOwner",44),reward),1000).handled)
        // A different alert over the same shop must not inherit that confirmation.
        assertTrue(CruisePopups.next(state(),frame(1000,popup().put("confirm",8).put("hasConfirmAction",true),shop),1000).handled)
    }
    @Test fun observationConfirmationsStayWithTheirBudgetAndSelectionHandler() {
        for(key in listOf("purchaseConfirm","cancelConfirm")) {
            val owner=JSONObject().put("type","MainUI.ObservationEgoGiftUI").put(key,7)
            val s=state().put("observationTx",JSONObject().put("phase","review").put("cost",20))
            val m=popup().put("hasConfirmAction",true)
            assertFalse(CruisePopups.next(s,frame(1000,m,owner),1000).handled)
            assertEquals("review",s.getJSONObject("observationTx").getString("phase"))
            assertTrue(CruisePopups.next(state(),frame(1000,popup().put("confirm",8).put("hasConfirmAction",true),owner),1000).handled)
        }
    }
    @Test fun retryIsCountedOnceOnDeliveryNotOnPollingAndSurvivesSerialization() {
        var s=state();val a=CruisePopups.next(s,frame(1000,net()),1000).action!!
        assertEquals(CruisePopups.RECONNECT,a.purpose)
        for(i in 1..5)assertNull(CruisePopups.next(s,frame(1000+i*100L,net()),1000+i*100L).action)
        assertEquals(0,s.getJSONObject("popupNetwork").getInt("attempts"))
        deliver(s,a,1600);s=JSONObject(s.toString())
        for(i in 1..5)assertNull(CruisePopups.next(s,frame(1600+i*100L,net()),1600+i*100L).action)
        assertEquals(1,s.getJSONObject("popupNetwork").getInt("attempts"))
        assertEquals(0,s.getJSONObject("popupNetwork").getInt("failures"))
    }
    @Test fun pausesOnEleventhFailedReconnectAndDoesNotSendTwelfth() {
        val s=state();var now=1000L
        for(attempt in 1..11) {
            val a=CruisePopups.next(s,frame(now,net()),now).action!!
            deliver(s,a,now+100)
            CruisePopups.next(s,frame(now+1000,net(false,true),enabled=false),now+1000)
            val failed=CruisePopups.next(s,frame(now+2000,net()),now+2000)
            assertNull(failed.action);assertEquals(attempt,s.getJSONObject("popupNetwork").getInt("failures"))
            assertEquals(if(attempt==11)"paused" else "running",s.getString("status"))
            now+=13000
        }
        assertNull(CruisePopups.next(s,frame(now,net()),now).action)
        assertEquals(11,s.getJSONObject("popupNetwork").getInt("attempts"))
        CruisePopups.resumed(s,now)
        assertNotNull(CruisePopups.next(s,frame(now,net()),now).action)
    }
    @Test fun aRetryPanelThatStaysVisibleDoesNotRequireADifferentInstanceToRetry() {
        val s=state();val a=CruisePopups.next(s,frame(1000,net()),1000).action!!;deliver(s,a,1100)
        assertNull(CruisePopups.next(s,frame(10000,net()),10000).action)
        assertEquals(1,s.getJSONObject("popupNetwork").getInt("failures"))
        assertNotNull(CruisePopups.next(s,frame(12000,net()),12000).action)
    }
    @Test fun aVisibleOldErrorCannotStartAnotherRetryWhileConnecting() {
        val s=state();deliver(s,CruisePopups.next(s,frame(1000,net()),1000).action!!,1100)
        for(now in listOf(3000L,12000L,20000L)) {
            assertNull(CruisePopups.next(s,frame(now,net(true,true)),now).action)
            assertEquals(1,s.getJSONObject("popupNetwork").getInt("attempts"))
            assertEquals(0,s.getJSONObject("popupNetwork").getInt("failures"))
        }
        assertNull(CruisePopups.next(s,frame(22000,net()),22000).action)
        assertEquals(1,s.getJSONObject("popupNetwork").getInt("failures"))
    }
    @Test fun staleFrameDoesNotCountAsAReconnectionFailure() {
        val s=state();deliver(s,CruisePopups.next(s,frame(1000,net()),1000).action!!,1100)
        assertNull(CruisePopups.next(s,frame(1000,net()),20000).action)
        assertEquals(0,s.getJSONObject("popupNetwork").getInt("failures"))
    }
    @Test fun briefDisappearanceDoesNotResetFailuresButSustainedRecoveryDoes() {
        val s=state();deliver(s,CruisePopups.next(s,frame(1000,net()),1000).action!!,1100)
        assertFalse(CruisePopups.next(s,frame(2000),2000).handled)
        CruisePopups.next(s,frame(3000,net()),3000)
        assertEquals(1,s.getJSONObject("popupNetwork").getInt("failures"))
        CruisePopups.next(s,frame(4000),4000);CruisePopups.next(s,frame(10000),10000)
        assertFalse(s.has("popupNetwork"))
    }
    @Test fun disabledRetryAndUpdateOrReportDialogsNeverGetBlindConfirm() {
        val s=state();assertNull(CruisePopups.next(s,frame(1000,net(),enabled=false),1000).action)
        assertEquals(0,s.getJSONObject("popupNetwork").getInt("attempts"))
        for(m in listOf(net().put("update",8),net().put("autoQuit",true),net().put("reportActive",true))) {
            val t=state();assertNull(CruisePopups.next(t,frame(1000,m),1000).action)
            assertEquals("paused",t.getString("status"))
        }
    }
    @Test fun reportAndUpdateCanOwnTheScreenWithoutTheErrorRoot() {
        for(m in listOf(net(false).put("reportActive",true), net(false).put("update",8).put("updateReachable",true))) {
            val s=state();val f=frame(1000,m)
            assertTrue(CruisePopups.present(f))
            val d=CruisePopups.next(s,f,1000)
            assertTrue(d.handled);assertNull(d.action);assertEquals("paused",s.getString("status"))
        }
        val pooled=frame(1000,net(false).put("update",8).put("updateReachable",false).put("autoQuit",true))
        assertFalse(CruisePopups.present(pooled))
        assertFalse(CruisePopups.next(state(),pooled,1000).handled)
    }
    @Test fun aNetworkRetryThatIsMissingFromTheFrameCannotStarveAReachableAlert() {
        val network=net().put("retryReachable",true)
        val message=popup("GlobalPopupUI").put("confirm",8).put("confirmReachable",true)
        val d=CruisePopups.next(state(),frame(1000,network,message,enabled=false),1000)
        assertEquals(CruisePopups.ACK,d.action?.purpose)
        assertEquals(8,d.action?.control?.id)
    }
    @Test fun rejectedTapDoesNotConsumeNetworkRetryBudgetAndInputRetriesAreBounded() {
        val s=state()
        repeat(4) { i->
            val now=1000+i*3000L;val f=frame(now,net());val a=CruisePopups.next(s,f,now).action!!
            s.put("pending",JSONObject().put("id","r$i").put("pid",99).put("createdAt",now).put("purpose",a.purpose))
            val r=JSONObject().put("id","r$i").put("delivered",false).put("attempted",false).put("reason","occluded")
            assertEquals(i<3,CruisePopups.retry(s,f,r,now+100));CruiseReceipts.settle(s,r)
        }
        assertEquals(0,s.getJSONObject("popupNetwork").getInt("attempts"))
    }
    @Test fun actualOrUnknownAttemptIsNotAutomaticallyReplayed() {
        val s=state().put("pending",JSONObject().put("id","p").put("pid",99).put("createdAt",1000).put("purpose",CruisePopups.ACK))
        for(r in listOf(JSONObject().put("attempted",true),JSONObject())) {
            r.put("id","p").put("delivered",false)
            assertFalse(CruisePopups.retry(s,frame(1000,popup()),r,1100))
        }
    }
    @Test fun unrelatedInputCannotChangeRetryCounters() {
        val s=state();CruisePopups.next(s,frame(1000,net()),1000)
        CruisePopups.receipt(s,JSONObject().put("id","a").put("purpose",CruisePopups.RECONNECT),
            JSONObject().put("id","b").put("delivered",true))
        assertEquals(0,s.getJSONObject("popupNetwork").getInt("attempts"))
    }
    @Test fun lostReconnectReceiptIsReconciledFromFreshErrorAfterTheInputHasExpired() {
        val s=state();val action=CruisePopups.next(s,frame(1000,net()),1000).action!!
        s.put("pending",JSONObject().put("purpose",action.purpose))
        assertNull(CruisePopups.next(s,frame(12000,net()),12000).action)
        s.remove("pending") // recovery retired the expired input; no fabricated receipt
        assertNull(CruisePopups.next(s,frame(1000,net()),13000).action)
        assertNull(CruisePopups.next(s,frame(14000,net()),14000).action)
        assertEquals(1,s.getJSONObject("popupNetwork").getInt("failures"))
        assertEquals(0,s.getJSONObject("popupNetwork").getInt("attempts"))
        assertEquals(CruisePopups.RECONNECT,CruisePopups.next(s,frame(16000,net()),16000).action?.purpose)
    }
    @Test fun uncertainReconnectDoesNotStickOrRepeatWhileTheSlowConnectionIsActive() {
        for(attempted in listOf(true,null)) {
            val s=state();CruisePopups.next(s,frame(1000,net()),1000)
            val p=JSONObject().put("id","n").put("purpose",CruisePopups.RECONNECT).put("createdAt",1000)
            val r=JSONObject().put("id","n").put("delivered",false).put("at",1100)
            if(attempted!=null)r.put("attempted",attempted)
            CruisePopups.receipt(s,p,r)
            for(now in listOf(3000L,20000L,90000L)) {
                assertNull(CruisePopups.next(s,frame(now,net(true,true)),now).action)
                assertEquals("running",s.getString("status"))
                assertEquals(0,s.getJSONObject("popupNetwork").getInt("failures"))
            }
            assertNull(CruisePopups.next(s,frame(91000,net()),91000).action)
            assertEquals(1,s.getJSONObject("popupNetwork").getInt("failures"))
            assertNotNull(CruisePopups.next(s,frame(93000,net()),93000).action)
        }
    }
    @Test fun aNewModalDefersAnOccludedJobClickOnlyWhenItWasNeverAttempted() {
        val s=state().put("pending",JSONObject().put("id","p").put("pid",99).put("createdAt",1000)
            .put("generation",1000).put("purpose","plan_navigate"))
        val r=JSONObject().put("id","p").put("delivered",false).put("attempted",false).put("reason","occluded")
        val f=frame(1100,popup())
        assertTrue(CruisePopups.deferInterruptedInput(s,f,r,1200))
        assertFalse(CruisePopups.deferInterruptedInput(s,f,r.put("attempted",true),1200))
        r.remove("attempted");assertFalse(CruisePopups.deferInterruptedInput(s,f,r,1200))
        r.put("attempted",false);assertFalse(CruisePopups.deferInterruptedInput(s,frame(1100),r,1200))
        s.getJSONObject("pending").put("purpose",CruisePopups.ACK)
        assertFalse(CruisePopups.deferInterruptedInput(s,f,r,1200))
    }
    @Test fun interruptionsFreezeNavigationTimeoutsWithoutRewritingPurchaseEvidence() {
        val s=state().put("phaseSince",1000).put("planTransaction",JSONObject().put("at",1000).put("before",300))
        CruisePopups.holdNavigationClock(s,true,2000);CruisePopups.holdNavigationClock(s,true,12000)
        CruisePopups.holdNavigationClock(s,false,13000)
        assertEquals(12000,s.getLong("phaseSince"));assertEquals(1000,s.getJSONObject("planTransaction").getLong("at"))
        assertFalse(s.has("popupBlockedAt"))
    }
}
