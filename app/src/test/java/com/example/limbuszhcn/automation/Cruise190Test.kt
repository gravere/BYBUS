package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Cruise190Test {
    private fun control(id:Int,role:String="")=CruiseControl(id,"UI/Button$id",emptyList(),100.0+id,100.0,role)
    private fun frame(vararg models:JSONObject)=CruiseFrame(7,3,3000,1200,800,listOf(control(2),control(3,"daily_counter_toggle"),control(4)),
        "daily",JSONObject().put("models",JSONArray(models.toList())))
    private fun stage(type:String="MainUI.ThreadDungeonSelectStageButton")=JSONObject().put("type",type)
        .put("instance",20).put("stage",33).put("index",4).put("unlocked",true).put("enter",4)
        .put("count",3).put("unitCost",2).put("cost",2).put("usesModules",true)
    @Test fun observedThreadPerRunPriceIsMultipliedOnceAndStillBudgeted() {
        val item=stage();assertEquals(6,CruiseDaily.totalCost(item,3))
        val s=JSONObject().put("status","running").put("plan",CruisePlanSettings(daily=true,exp=0,thread=3,threadStage=5,threadContinuous=false,maxModules=6).plan().json())
            .put("jobScene","daily").put("jobSceneSince",1000).put("jobGeneration",1)
        val plan=s.getJSONObject("plan");plan.getJSONArray("steps").getJSONObject(0).getJSONObject("options").put("continuous",true)
        item.put("minCount",1).put("maxCount",10)
        assertEquals(4,CruisePlanRunner.next(s,frame(item),3000)?.control?.id)
        assertEquals(6,s.getInt("selectedCost"));assertEquals(3,s.getInt("selectedBatch"))
        s.remove("planNavigation");s.put("modulesUsed",1)
        assertNull(CruisePlanRunner.next(s,frame(item),4000));assertEquals("paused",s.optString("status"))
    }
    @Test fun costEvidenceCannotRelaxExperienceMismatchOrWrongCurrency() {
        val item=stage("MainUI.ExpDungeonItem")
        assertNull(CruiseDaily.totalCost(item,3))
        item.put("cost",6);assertEquals(6,CruiseDaily.totalCost(item,3))
        for(batch in listOf(-1,0,2,1001))assertNull(CruiseDaily.totalCost(item,batch))
        item.put("usesModules",false);assertNull(CruiseDaily.totalCost(item,3))
        val thread=stage().put("cost",4);assertNull(CruiseDaily.totalCost(thread,3))
        thread.put("cost",2).put("skip",true);assertNull(CruiseDaily.totalCost(thread,3))
    }
    @Test fun formationUsesThreadTotalAndCannotAcceptAnotherStage() {
        val form=JSONObject().put("stage",33).put("dailyKind","thread").put("cost",20)
        assertTrue(CruisePlanRunner.dailyCostMatches(form,frame(stage()),33,6,false,3))
        assertFalse(CruisePlanRunner.dailyCostMatches(form,frame(stage()),33,2,false,3))
        assertFalse(CruisePlanRunner.dailyCostMatches(form,frame(stage()),34,6,false,3))
    }
    @Test fun formationKeepsVerifiedBatchAfterItsSelectionPopupIsHidden() {
        val s=JSONObject().put("planStep",3).put("inputEpochStartedAt",2000)
        CruiseDaily.rememberEntry(s,frame(),stage().put("costText","-6"),6,3,3100)
        // Observed on the tablet: StageStaticData says 40 energy; the hidden popup
        // had actually shown 3 runs at 2 modules each. It is not a new 40-unit charge.
        val form=JSONObject().put("stage",33).put("dailyKind","thread").put("cost",40).put("usesModules",false)
        val current=frame(form).copy(elapsed=5000)
        assertTrue(CruisePlanRunner.dailyCostMatches(form,current,33,6,false,3,s,5000))
        assertFalse(CruisePlanRunner.dailyCostMatches(form,current,33,6,false,3,null,5000))
        assertFalse(CruisePlanRunner.dailyCostMatches(form,current,33,2,false,3,s,5000))
        assertFalse(CruisePlanRunner.dailyCostMatches(form,current,33,6,true,3,s,5000))
        assertFalse(CruisePlanRunner.dailyCostMatches(form,current,34,6,false,3,s,5000))
        // Conflicting visible evidence takes precedence over the carried selection.
        val changed=stage().put("count",1).put("costText","-2")
        assertFalse(CruisePlanRunner.dailyCostMatches(form,frame(changed).copy(elapsed=5000),33,6,false,3,s,5000))
    }
    @Test fun carriedEntryCannotSurviveManualChangesRestartResumeOrAnotherTaskStep() {
        val initial=JSONObject().put("planStep",3).put("inputEpochStartedAt",2000)
        CruiseDaily.rememberEntry(initial,frame(),stage().put("costText","-6"),6,3,3100)
        val f=frame().copy(elapsed=5000)
        fun matches(s:JSONObject=initial,frame:CruiseFrame=f,now:Long=5000)=CruiseDaily.entryStillMatches(s,frame,33,6,false,3,now)
        assertTrue(matches())
        assertFalse(matches(frame=f.copy(pid=8)))
        assertFalse(matches(frame=f.copy(elapsed=2999)))
        assertFalse(matches(now=183001))
        assertFalse(matches(s=JSONObject(initial.toString()).put("planStep",4)))
        assertFalse(matches(s=JSONObject(initial.toString()).put("inputEpochStartedAt",4000)))
        val touched=f.copy(raw=JSONObject(f.raw.toString()).put("lastUserInput",JSONObject().put("at",4000)))
        assertFalse(matches(frame=touched))
    }
    @Test fun sharedRequiredItemBaseIsCheckedAgainstActualDisplayedTotalInBothModes() {
        for(type in listOf("MainUI.ExpDungeonItem","MainUI.ThreadDungeonSelectStageButton")) {
            val item=stage(type).put("costText","<color=#ffffff>-6</color>")
            assertEquals(6,CruiseDaily.totalCost(item,3))
            item.put("costText","-2");assertNull(CruiseDaily.totalCost(item,3))
            item.put("costText","6/2");assertNull(CruiseDaily.totalCost(item,3))
            item.put("costText","-6").put("cost",9);assertNull(CruiseDaily.totalCost(item,3))
        }
    }
    @Test fun counterUsesArrowAndNeverFallsBackToTheMiddleText() {
        val item=stage().put("count",1).put("counter",40)
        val counter=JSONObject().put("type","MainUI.ContMineCounterUI").put("instance",40)
            .put("open",2).put("toggle",3).put("count",1).put("minCount",1).put("maxCount",10).put("increase",4)
        val f=frame(item,counter);val s=JSONObject()
        assertEquals(3,CruiseDaily.setCount(s,f,item,3,3000)?.control?.id)
        assertNull(CruiseDaily.setCount(s,f,item,3,3200))
        counter.put("openState",true)
        assertEquals(4,CruiseDaily.setCount(s,f,item,3,3400)?.control?.id)
        assertNull(CruiseDaily.setCount(s,f,item,3,3500))
        counter.put("count",2)
        assertEquals(4,CruiseDaily.setCount(s,f,item,3,3600)?.control?.id)
        counter.put("count",3)
        assertEquals(3,CruiseDaily.setCount(s,f,item,3,4000)?.control?.id)
        counter.remove("toggle")
        assertNull(CruiseDaily.setCount(JSONObject(),f,item,3,4200))
    }
    @Test fun promptReceiptsStillWaitForPostTouchFrames() {
        val s=JSONObject().put("status","running").put("lastInput",JSONObject().put("purpose","plan_module").put("delivered",true).put("at",3000))
        assertFalse(CruisePacing.fresh(s,frame()))
        assertTrue(CruisePacing.fresh(s,frame().copy(elapsed=3001)))
        assertEquals(150L,CruisePacing.interval(s,3100))
        assertEquals(400L,CruisePacing.interval(s,6100))
        s.put("status","paused");assertEquals(650L,CruisePacing.interval(s,3100))
        s.put("inputEpochStartedAt",100)
        assertTrue(CruisePacing.fresh(s,frame().copy(elapsed=200))) // resumed after reboot
    }
    @Test fun confirmedModuleKeepsSettledSceneButNeverReplaysAnUnconfirmedTransaction() {
        val panel=JSONObject().put("type","MainUI.PurchaseEnkephalinModulePanel").put("owned",10)
            .put("quantity",1).put("energy",100).put("unitEnergy",20).put("confirm",2)
        val s=JSONObject().put("status","running").put("plan",CruisePlanSettings(modules=true,moduleCount=3).plan().json())
            .put("jobScene","daily").put("jobSceneSince",1000).put("jobGeneration",1)
        val f=frame(panel)
        assertNotNull(CruisePlanRunner.next(s,f,3000))
        assertNull(CruisePlanRunner.next(s,f,3250))
        assertEquals(0,s.optInt("completedInStep"))
        panel.put("owned",11).put("energy",80)
        assertNull(CruisePlanRunner.next(s,f.copy(generation=4),3400))
        assertEquals(1,s.getInt("completedInStep"))
        assertEquals("daily",s.getString("jobScene"))
        assertNotNull(CruisePlanRunner.next(s,f.copy(generation=5),3600))
        assertEquals(11,s.getJSONObject("planTransaction").getInt("before"))
    }
    @Test fun onlyTypedLevelNoticeIsAcknowledgedOnceWithPlanUntouched() {
        val m=JSONObject().put("type","MainUI.BattleResult.PlayerLevelUpUIPopup").put("instance",40).put("confirm",2)
        val f=frame(m);val s=JSONObject().put("status","recovering").put("planStep",3).put("modulesUsed",6)
        assertTrue(CruiseNotices.present(f))
        assertEquals(2,CruiseNotices.next(s,f,3000)?.control?.id)
        assertNull(CruiseNotices.next(s,f,4000))
        assertEquals(3,s.getInt("planStep"));assertEquals(6,s.getInt("modulesUsed"))
        CruiseNotices.cleared(s,5000);assertFalse(s.has("levelNotice"))
        assertFalse(CruiseNotices.present(frame(JSONObject().put("type","PurchasePopup").put("confirm",2))))
        assertNull(CruiseNotices.next(JSONObject(),f.copy(controls=emptyList()),6000))
        s.put("status","paused").put("levelNotice","old").put("levelNoticeAt",3000)
        assertTrue(CruiseResume.begin(s,f,null,7000))
        assertFalse(s.has("levelNotice")) // an explicit resume may retry the still-visible informational popup
    }
    @Test fun foregroundHeartbeatSurvivesFocusChangesButNotLeavingOrStaleness() {
        val window=JSONObject().put("schema",1).put("foreground",true).put("focused",false).put("observedElapsed",1000)
        assertTrue(CruiseProgress.showOverlay(window,1200))
        assertTrue(CruiseProgress.showOverlay(window,4000))
        assertFalse(CruiseProgress.showOverlay(window,11001))
        window.put("foreground",false).put("focused",true)
        assertFalse(CruiseProgress.showOverlay(window,1200))
    }
    @Test fun passWithoutItemSheetNeedsTwoFreshDisabledSamplesFromTheSameButton() {
        val step=AutomationStep(AutomationJob.ClaimPass,1)
        val panel=JSONObject().put("type","MainUI.BattlePassUIPopup").put("passVisible",true)
            .put("instance",17).put("claim",4).put("claimEnabled",true)
            .put("waitingExtraReward",false).put("usingReceiveAll",false)
        val s=JSONObject().put("planStep",5)
        fun take(at:Long,buttons:List<CruiseControl> = emptyList()) =
            CruiseRewards.next(s,frame(panel).copy(elapsed=at,controls=buttons),step,at)
        assertNull(take(3000)) // occluded, not an empty pass
        assertEquals(5,s.getInt("planStep"))
        assertEquals("plan_reward",take(3300,listOf(control(4)))?.purpose)
        panel.put("claimEnabled",false)
        assertNull(take(4000))
        panel.put("instance",18)
        assertNull(take(5000))
        panel.put("instance",17)
        assertNull(take(5500))
        assertNull(take(6500,listOf(control(2).copy(path=CruiseMirrorRewardNotices.POPUP_ROOT+"Other/Confirm"))))
        assertNull(take(6700))
        assertNull(take(6750))
        assertEquals(5,s.getInt("planStep"))
        assertNull(take(7750))
        assertEquals(6,s.getInt("planStep"))
        assertFalse(s.has("passClaim"))
    }

    @Test fun claimIsNotRecordedWhenTheRunnerSuppressesADuplicateInput() {
        val step=AutomationStep(AutomationJob.ClaimPass,1)
        val panel=JSONObject().put("type","MainUI.BattlePassUIPopup").put("passVisible",true).put("claim",4)
        val s=JSONObject().put("planNavigation",JSONObject().put("scene","daily").put("id",4).put("at",2900))
        assertNull(CruiseRewards.next(s,frame(panel),step,3000))
        assertFalse(s.has("claimSent"))
        s.put("claimSent",true).put("claimObserved",true).put("planStep",5)
        assertNull(CruiseRewards.next(s,frame(panel),step,3700))
        assertEquals(6,s.getInt("planStep"))
    }

    @Test fun passReceiptWithUnderlyingPassButtonsNeedsAnOwnedFrontmostConfirm() {
        val prefix=CruiseMirrorRewardNotices.POPUP_ROOT
        val owner=prefix+"[UIPopup]BattlePassUIPopup(Clone)"
        val popup=prefix+"ElementListPopup(Clone)"
        val ok=control(2).copy(path=popup+"/MainPanel/Button_TypeA_Ok")
        val back=control(1).copy(path=owner+"/MainPanel/Claim")
        val panel=JSONObject().put("type","MainUI.BattlePassUIPopup").put("instance",14)
            .put("passVisible",true).put("passRoot",JSONArray(owner.split("/")))
        val notice=JSONObject().put("type","ElementListUIPopup").put("instance",24)
            .put("root",JSONArray(popup.split("/"))).put("confirm",2)
        val f=frame(panel).copy(controls=listOf(back,ok))
        f.raw.getJSONArray("models").put(notice)
        val step=AutomationStep(AutomationJob.ClaimPass,1)
        val s=JSONObject().put("claimSent",true).put("planStep",2)
        assertNull(CruiseRewards.next(s,f,step,3000))
        notice.put("confirmReachable",true)
        assertNull(CruiseRewards.next(s,f.copy(controls=f.controls+control(5).copy(path=prefix+"Foreign/OK")),step,3500))
        assertFalse(s.has("claimObserved"))
        assertEquals(2,CruiseRewards.next(s,f,step,4000)?.control?.id)
        assertTrue(s.optBoolean("claimObserved"))
        assertNull(CruiseRewards.next(s,frame(panel),step,4500))
        assertEquals(3,s.getInt("planStep"))
    }

    @Test fun observedRewardSheetClosesWithoutClaimingAgainAndThenCompletes() {
        val popup="[Canvas]RatioMainUI/[Rect]PopupRoot/ElementListPopup(Clone)/MainPanel/Button_TypeA_Ok"
        val ok=control(2).copy(path=popup)
        val panel=JSONObject().put("type","MainUI.BattlePassUIPopup").put("passVisible",true)
        val f=frame(panel).copy(controls=listOf(ok))
        val step=AutomationStep(AutomationJob.ClaimPass,1)
        val s=JSONObject().put("claimSent",true).put("planStep",5)
        assertEquals(2,CruiseRewards.next(s,f,step,3000)?.control?.id)
        assertTrue(s.getBoolean("claimObserved"))
        assertEquals(5,s.getInt("planStep"))
        assertNull(CruiseRewards.next(s,f,step,3500))
        assertNull(CruiseRewards.next(s,f.copy(controls=emptyList(),scene="closed"),step,4000))
        assertEquals(6,s.getInt("planStep"))
        for(path in listOf(popup,"OtherPopup/MainPanel/Button_TypeA_Ok")) {
            val fresh=JSONObject().put("planStep",5)
            assertNull(CruiseRewards.next(fresh,f.copy(controls=listOf(ok.copy(path=path))),step,3000))
            assertFalse(fresh.has("claimObserved"))
        }
        val pending=JSONObject().put("claimSent",true).put("planStep",5)
        assertNull(CruiseRewards.next(pending,f.copy(controls=listOf(ok.copy(path="OtherPopup/MainPanel/Button_TypeA_Ok"))),step,3000))
        assertFalse(pending.has("claimObserved"));assertEquals(5,pending.getInt("planStep"))
    }
    @Test fun threadEventCanSkipNarrationWithoutAClickableDialogueRectangle() {
        val root="[Script]BattleUIRoot/[Canvas]BattleFrontUI/rect_choiceEventController/Prefab_ChoiceEventController(Clone)"
        val controller=JSONObject().put("type","ChoiceEvent.ChoiceEventController").put("instance",-463424)
            .put("root",JSONArray(root.split('/'))).put("active",true).put("event",132001).put("eventType","COIN_EVENT")
            .put("judgementVisible",true).put("participantsVisible",false).put("canSelectPersonality",true)
            .put("judgementReady",false).put("selectedPeople",0).put("resultVisible",false)
        val skip=CruiseControl(-472720,"$root/active/[Script]SkipButton/[Button]ButtonPanel",listOf("SKIP"),100.0,100.0)
        val f=frame(controller).copy(controls=listOf(skip))
        val s=JSONObject().put("status","running")
        assertNull(CruiseMirrorScenes.event(s,f,3000))
        assertEquals(skip.id,CruiseMirrorScenes.event(s,f.copy(generation=4),4500)?.control?.id)
        assertNull(CruiseMirrorScenes.event(s,f.copy(generation=5),5000)) // no repeated tap before a new state
        // Exercise the actual typed route as well. The old task gate rejected
        // every daily event before the event implementation was even reached.
        val typed=frame(controller).copy(controls=listOf(skip))
        val battle=JSONObject().put("active",true).put("controllerId",55).put("liveControllers",1)
            .put("stageType","THREAD_DUNGEON").put("round",2)
        typed.raw.put("navigationSchema",1).put("battle",battle)
        val daily=JSONObject().put("plan",AutomationPlan(listOf(AutomationStep(AutomationJob.Thread,1)),
            AutomationBudget()).json()).put("status","running").put("seenBattle",true).put("checkpoint",typed.checkpoint())
        assertTrue(CruiseMirrorScenes.combatEvent(typed,AutomationJob.Thread,true))
        assertFalse(CruiseMirrorScenes.combatEvent(typed,AutomationJob.Thread,false))
        assertFalse(CruiseMirrorScenes.combatEvent(typed,AutomationJob.Experience,true))
        assertNull(CruisePlanRunner.next(daily,typed,3000))
        assertEquals(skip.id,CruisePlanRunner.next(daily,typed.copy(generation=4,elapsed=4500),4500)?.control?.id)
        battle.put("stageType","STORY_DUNGEON")
        assertFalse(CruiseMirrorScenes.combatEvent(typed,AutomationJob.Thread,true))
        // A Skip outside this controller and a hidden/missing Skip cannot authorize advancement.
        for(controls in listOf(emptyList(),listOf(skip.copy(path="Other/SkipButton/ButtonPanel")))) {
            val other=JSONObject().put("status","running");val changed=f.copy(controls=controls)
            CruiseMirrorScenes.event(other,changed,3000)
            assertNull(CruiseMirrorScenes.event(other,changed.copy(generation=4),4500))
        }
    }
}
