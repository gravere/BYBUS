package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** No private feedback data: regression of navigation authority versus reward intent. */
class RewardAbandonSafetyTest {
    private val rewardType="MainUI.MirrorDungeonRewardPopup_Season4"
    private fun control(id:Int=7,path:String)=CruiseControl(id,path,emptyList(),240.0,360.0)
    private fun state(job:AutomationJob=AutomationJob.Mirror,keep:Boolean?=true):JSONObject {
        val options=JSONObject().apply { if(keep!=null)put("saveRewards",keep) }
        return JSONObject().put("status","recovering").put("resumeStartedAt",1000)
            .put("resumeScene","reward").put("resumeSceneAt",1000).put("resumeFrameAt",1000)
            .put("modulesUsed",2).put("plan",AutomationPlan(listOf(AutomationStep(job,1,options)),AutomationBudget(0,5)).json())
    }
    private fun frame(controls:List<CruiseControl>,models:List<JSONObject> =emptyList())=
        CruiseFrame(7,5,5000,1200,800,controls,"reward",JSONObject().put("models",JSONArray(models)))
    private fun panel()=JSONObject().put("type",rewardType).put("instance",88)
    private fun rewardPath(name:String="MirrorDungeonRewardPopup_Season7_MD7",button:String="Cancel")=
        "[Canvas]MirrorDungeonPanels/$name(Clone)/MainPanel/[Button]$button"
    private fun untouched(s:JSONObject,f:CruiseFrame) {
        assertNull(CruiseResume.next(s,f,5000))
        assertEquals(0,s.optInt("recoverySteps"));assertEquals(2,s.getInt("modulesUsed"))
        assertFalse(s.has("resumeNavigation"));assertFalse(s.has("existingMirrorTx"))
    }

    @Test fun legacyKeepAndUnknownIntentCannotCloseARewardWhoseModelWasNotRead() {
        for(keep in listOf<Boolean?>(true,null)) for(name in listOf("MirrorDungeonRewardPopup","MirrorDungeonRewardPopup_Season4","MirrorDungeonRewardPopup_Season7_MD7")) {
            untouched(state(keep=keep),frame(listOf(control(path=rewardPath(name)))))
        }
    }
    @Test fun rejectedLegacyNavigationDoesNotGrantPermissionToDiscard() {
        val s=state().put("blockedNavigation",JSONObject().put("pid",7).put("scene","reward"))
        untouched(s,frame(listOf(control(path=rewardPath(button="btn_cancel")))))
    }
    @Test fun nonMirrorLegacyTaskCannotCloseAnExistingReward() {
        for(job in listOf(AutomationJob.ClaimMail,AutomationJob.Experience)) {
            untouched(state(job,keep=null),frame(listOf(control(path=rewardPath())),listOf(panel())))
        }
    }
    @Test fun genericCloseRejectsProtectedOwnerEvenWhenItsControlWasRenamed() {
        val f=frame(listOf(control(path="Canvas/NewRewardLayout/Cancel")),listOf(panel()))
        assertNull(CruiseNavigation.close(f))
    }
    @Test fun rewardPathsAreNeverRecordedAsReversibleNavigation() {
        for(name in listOf("MirrorDungeonRewardPopup","MirrorDungeonRewardPopup_Season4","MirrorDungeonRewardPopup_Season7_MD7"))
            for(button in listOf("Cancel","btn_cancel","Close","Back"))
                assertFalse(rewardPath(name,button),CruiseNavigation.reversible(rewardPath(name,button)))
    }
    @Test fun missingDialogModelCannotTurnAConfirmationCancelIntoNavigation() {
        for(name in listOf("TextOkPopup","TextOkPopup_Canvas Variant","TextOkUIPopup","MinimalTextOkPopup")) {
            val path="[Canvas]RatioMainUI/[Rect]PopupRoot/$name(Clone)/MainPanel/[Button]Cancel"
            untouched(state(keep=null),frame(listOf(control(path=path))))
            assertFalse(path,CruiseNavigation.reversible(path))
        }
    }
    @Test fun underlyingSettingsBackCannotEscapeThroughARewardOwnedDialog() {
        val dialog=JSONObject().put("type","MainUI.TextOkUIPopup").put("confirmationOwner",88)
            .put("hasConfirmAction",true).put("receive",9).put("confirm",9).put("cancel",10)
        val f=frame(listOf(control(path="UI/Settings/Back")),listOf(dialog,panel()))
        untouched(state(),f)
    }
    @Test fun storedLegacyEdgeCannotReplayUnderAProtectedConfirmation() {
        val back=control(path="UI/Settings/Back")
        val q=JSONObject().put("type","MainUI.TextOkUIPopup").put("confirmationOwner",88)
        val f=frame(listOf(back),listOf(q))
        val checkpoint=JSONObject().put("pid",7).put("scene","previous")
        val routes=JSONArray().put(JSONObject().put("pid",7).put("from","reward")
            .put("to","previous").put("control",back.path))
        assertNull(CruiseNavigation.route(checkpoint,f,routes))
        assertNull(CruiseResume.next(state().put("checkpoint",checkpoint),f,5000,routes))
    }
    @Test fun harmlessLegacyBackStillReturnsToTheTask() {
        val s=state();val back=control(path="[Canvas]RatioMainUI/OtherPanel/[Button]Back")
        val a=CruiseResume.next(s,frame(listOf(back)),5000)
        assertEquals("recover",a?.purpose);assertEquals(back.id,a?.control?.id)
        assertTrue(CruiseNavigation.reversible(back.path));assertEquals(2,s.getInt("modulesUsed"))
    }
    @Test fun harmlessShopCloseIsNotConfusedWithAShopPurchase() {
        val c=control(path="[Canvas]RatioMainUI/PurchaseShop/[Button]Close")
        assertTrue(CruiseNavigation.reversible(c.path));assertEquals(c,CruiseNavigation.close(frame(listOf(c))))
    }
    @Test fun callbackOwnerAloneCannotGrantPermissionToClaimOrDiscard() {
        val cfg=CruisePlanSettings(mirror=true,hard=false,saveRewards=false,weeklyBonus=0,maxModules=5,automaticModules=false)
        val p=panel().put("hard",false).put("selectedBonus",0).put("rewardBonus",0).put("remainingBonus",0)
            .put("moduleCost",5).put("starlightCost",0).put("confirmable",true).put("confirm",1)
            .put("receiveExpectedText","Receive rewards?")
        val q=JSONObject().put("type","MainUI.TextOkUIPopup").put("instance",89).put("confirmationOwner",88)
            .put("hasConfirmAction",true).put("confirm",9).put("receive",9).put("cancel",10)
            .put("description","Discard rewards?").put("confirmReachable",true).put("cancelReachable",true)
        val f=frame(listOf(control(1,rewardPath(button="Confirm")),control(9,"UI/TextOkPopup/Ok"),control(10,"UI/TextOkPopup/Cancel")),
            listOf(p,q,JSONObject().put("type","Cruise.UserResources").put("modules",40)))
        val s=JSONObject().put("status","running").put("plan",cfg.plan().json())
        assertFalse(CruisePopups.next(s,f,5000).handled)
        assertNull(CruiseMirrorRewards.next(s,f,cfg.plan().steps.single(),5000))
        assertFalse(s.has("mirrorRewardTx"));assertFalse(s.has("existingMirrorTx"))
    }
    @Test fun explicitDiscardRemainsSeparateAndRequiresTheMatchingCallbackOwner() {
        val s=JSONObject().put("status","running").put("plan",AutomationPlan(listOf(
            AutomationStep(AutomationJob.Mirror,1,JSONObject().put("existingMirror","Discard"))),AutomationBudget(0,0)).json())
            .put("existingMirrorTx",JSONObject().put("pid",7).put("mode","Discard").put("phase","discardReview")
                .put("rewardOwner",88).put("modulesBefore",40))
        val q=JSONObject().put("type","MainUI.TextOkUIPopup").put("confirmationOwner",99).put("receive",9)
        val f=frame(listOf(control(9,"UI/TextOkPopup/Ok")),listOf(q))
        assertNull(CruiseExistingMirror.next(s,f,5000))
        q.put("confirmationOwner",88)
        val a=CruiseExistingMirror.next(s,f.copy(generation=6,elapsed=6000),6000)
        assertEquals("plan_existing_discard",a?.purpose);assertEquals(9,a?.control?.id)
    }
    @Test fun existingSupplyWithKeepUnknownOrClaimIntentNeverBorrowsTheDiscardControl() {
        for(keep in listOf<Boolean?>(true,null,false)) {
            val s=state(keep=keep).put("status","running").put("supplyState",JSONObject()
                .put("mode","mirror").put("target",5).put("phase","module").put("at",1000))
            val p=panel().put("cancel",3).put("close",2).put("confirm",1)
            val r=JSONObject().put("type","Cruise.UserResources").put("modules",0).put("energy",10)
            val f=frame(listOf(control(3,rewardPath(button="Cancel")),control(2,rewardPath(button="Close"))),listOf(p,r))
            assertNull(CruiseSupply.next(s,f,5000));assertEquals("paused",s.getString("status"))
            assertTrue(s.getString("label").contains("保留奖励"));assertEquals(0,r.getInt("modules"))
            assertFalse(s.has("existingMirrorTx"));assertFalse(s.has("mirrorRewardTx"))
            assertFalse(s.has("supplyTransaction"));assertFalse(s.has("planNavigation"))
        }
    }
    @Test fun unreadRewardModelCannotExposeAnUnderlyingStaminaButtonForSupply() {
        val s=state().put("status","running").put("supplyState",JSONObject()
            .put("mode","mirror").put("target",5).put("phase","module").put("at",1000))
        val r=JSONObject().put("type","Cruise.UserResources").put("modules",0).put("energy",10)
        val f=frame(listOf(control(3,rewardPath(button="Cancel")),
            control(2,"UI/LowerControlUIPanelLeftMenuView/[Button]Stamina")),listOf(r))
        assertNull(CruiseSupply.next(s,f,5000));assertEquals("paused",s.getString("status"))
        assertFalse(s.has("planNavigation"));assertFalse(s.has("supplyTransaction"))
    }
    @Test fun keepOrMissingRewardIntentDoesNotEvenStartSupplyOrAClaim() {
        for(keep in listOf<Boolean?>(true,null)) {
            val options=JSONObject().put("hard",false).put("weeklyBonus",0).apply { if(keep!=null)put("saveRewards",keep) }
            val step=AutomationStep(AutomationJob.Mirror,1,options)
            val s=JSONObject().put("status","running").put("plan",AutomationPlan(listOf(step),AutomationBudget(0,5)).json())
            val p=panel().put("cancel",3).put("moduleCost",5).put("starlightCost",0).put("confirmable",false)
            val r=JSONObject().put("type","Cruise.UserResources").put("modules",0)
            assertNull(CruiseMirrorRewards.next(s,frame(listOf(control(3,rewardPath())),listOf(p,r)),step,5000))
            assertFalse(s.has("supplyState"));assertFalse(s.has("mirrorRewardTx"));assertFalse(s.has("existingMirrorTx"))
            assertTrue(s.getString("label").contains("奖励已保留"))
        }
    }
}
