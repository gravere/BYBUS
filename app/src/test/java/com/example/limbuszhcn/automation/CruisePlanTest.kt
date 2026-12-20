package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruisePlanTest {
    @Test fun navigationAwaitingItsTransitionDoesNotClickHomeAsAFallback() {
        val s=JSONObject()
        val drive=CruiseControl(10,"UI/[Script]LowerMenuButtonSlot (2)",emptyList(),500.0,100.0)
        val home=drive.copy(id=11,path="UI/[Script]LowerMenuButtonSlot")
        val f=frame().copy(controls=listOf(drive,home),raw=JSONObject())
        assertEquals(10,CruisePlanRunner.goDrive(s,f,"mirror",3000)?.control?.id)
        assertNull(CruisePlanRunner.goDrive(s,f,"mirror",5000))
        assertEquals(10,s.getJSONObject("planNavigation").getInt("id"))
        assertEquals("打开镜像迷宫",s.optString("label"))
    }
    @Test fun sharedTypedHelpClosesOnDifferentCanvasesButUnknownPopupsDoNot() {
        val known="[Script]UIFrontCanvas/[Rect]ManualDungeon/[Button]BackButton"
        val f=frame().copy(controls=listOf(CruiseControl(22,known,emptyList(),500.0,100.0)),
            raw=JSONObject().put("models",JSONArray().put(JSONObject().put("type","Manual.ManualPanelBase").put("close",22))))
        assertEquals(22,CruisePlanRunner.informationalClose(f)?.id)
        assertNull(CruisePlanRunner.informationalClose(f.copy(raw=JSONObject())))
        assertNull(CruisePlanRunner.informationalClose(f.copy(controls=listOf(f.controls[0].copy(id=23,path="PurchasePopup/Button_OK")))))
        val s=state()
        assertEquals("plan_notice",CruisePlanRunner.next(s,f,3000)?.purpose)
        assertFalse(s.has("planTransaction"))
    }
    private fun portrait(id:Int,selected:Boolean)=JSONObject().put("type","MainUI.FormationPersonalityUI")
        .put("index",id).put("select",id).put("selected",selected).put("blocked",false).put("hasData",true)
    @Test fun formationFillsOnlyUnselectedSlotsAndDoesNotAcceptInconsistentMarkers() {
        val m=JSONObject().put("maximum",2).put("selectedCount",1).put("canStart",true)
        val f=frame().copy(controls=listOf(CruiseControl(3,"Formation/portrait",emptyList(),400.0,200.0)),
            raw=JSONObject().put("models",JSONArray().put(portrait(2,true)).put(portrait(3,false)).put(teamSlot())))
        val s=JSONObject().put("status","running").put("teamSnapshot",JSONObject().put("team_number",1))
        assertFalse(CruiseFormation.ready(s,f,m))
        assertEquals(3,CruiseFormation.select(s,f,m,3000)?.control?.id)
        val selected=f.copy(raw=JSONObject().put("models",JSONArray().put(portrait(2,true)).put(portrait(3,true)).put(teamSlot())))
        assertFalse(CruiseFormation.ready(s,selected,m))
        m.put("selectedCount",2)
        assertTrue(CruiseFormation.ready(s,selected,m))
        assertNull(CruiseFormation.select(s,selected,m,5000))
    }
    private fun teamSlot()=JSONObject().put("type","MainUI.FormationUIDeckToggle").put("index",0).put("selected",true)
    @Test fun dailyRefillAndRewardsComposeWithoutReplacingOneAnother() {
        val v=CruisePlanSettings(daily=true,exp=2,thread=3,refill=true,modules=true,missions=true)
        val p=v.plan()
        assertEquals(listOf(AutomationJob.RefillEnergy,AutomationJob.MakeModules,AutomationJob.Experience,
            AutomationJob.Thread,AutomationJob.ClaimMissions),p.steps.map{it.job})
        assertEquals(2,p.steps[2].count);assertEquals(3,p.steps[3].count)
        assertEquals(p.json().toString(),AutomationPlan.parse(p.json()).json().toString())
    }
    @Test fun savedPlanRetainsEachIndependentParameter() {
        val v=CruisePlanSettings(daily=true,thread=8,refill=true,refillTarget=3,lunacyLimit=156,
            modules=true,moduleCount=4,mirror=true,hard=true,endFloor=15,constraints=15,maxModules=32,mail=true)
        assertEquals(v,CruisePlanSettings.parse(v.json()))
        val running=v.plan().json()
        v.copy(refillTarget=9,maxModules=1000).plan()
        assertEquals(3,running.getInt("maxLunacyRefills"));assertEquals(32,running.getInt("maxModules"))
    }
    @Test fun preservedRewardsCannotImplicitlyStartMultipleRuns() {
        assertThrows(IllegalArgumentException::class.java){CruisePlanSettings(mirror=true,mirrorRuns=2,saveRewards=true).plan()}
    }
    private fun state()=JSONObject().put("status","running").put("plan",CruisePlanSettings(refill=true).plan().json())
        .put("jobScene","refill").put("jobSceneSince",1000).put("jobGeneration",1)
    private fun frame(today:Int=0,energy:Int=10,price:String="26",now:Long=3000)=CruiseFrame(1,4,now,1200,800,
        listOf(CruiseControl(2,"Energy/Confirm",emptyList(),1.0,1.0)),"refill",JSONObject()
            .put("models",JSONArray().put(JSONObject().put("type","MainUI.ChargeEnkephalinByLunacyPanel")
                .put("purchasedToday",today).put("lunacy",200-today*26).put("energyBefore",energy).put("price",26).put("priceText",price).put("confirm",2))))
    @Test fun dailyRefillTargetIncludesPurchasesAlreadyMadeElsewhere() {
        val s=state();assertNull(CruisePlanRunner.next(s,frame(today=1),3000))
        assertEquals(1,s.getInt("planStep"));assertFalse(s.has("planTransaction"))
    }
    @Test fun anUnconfirmedSpendIsNeverRetriedAfterPauseOrRestart() {
        val s=state();assertEquals("plan_refill",CruisePlanRunner.next(s,frame(),3000)?.purpose)
        val restored=JSONObject(s.toString())
        assertNull(CruisePlanRunner.next(restored,frame(now=124_000),124_000))
        assertEquals("paused",restored.getString("status"));assertTrue(restored.has("planTransaction"))
    }
    @Test fun onlyAnObservedPurchaseAdvancesTheLedger() {
        val s=state();CruisePlanRunner.next(s,frame(),3000)
        assertEquals(0,s.optInt("refillsUsed"))
        CruisePlanRunner.next(s,frame(today=1,energy=134,now=5000),5000)
        assertEquals(1,s.getInt("refillsUsed"));assertEquals(26,s.getInt("lunacyUsed"))
        assertFalse(s.has("planTransaction"))
    }
    @Test fun priceMustBeUnambiguousAndWithinExplicitBudget() {
        for(p in listOf("52","26 / 52","-26","0","26.0")) {
            val s=state();assertNull(CruisePlanRunner.next(s,frame(price=p),3000))
            assertFalse(s.has("planTransaction")) // wait for the bounded price-refresh window, never spend
            assertNull(CruisePlanRunner.next(s,frame(price=p,now=6100),6100));assertEquals("paused",s.getString("status"))
            assertFalse(s.has("planTransaction"))
        }
    }
    @Test fun rejectedInputDoesNotLeaveAPhantomPurchaseToReconcile() {
        val s=state();CruisePlanRunner.next(s,frame(),3000)
        s.put("pending",JSONObject().put("id","a").put("purpose","plan_refill"))
        CruiseReceipts.settle(s,JSONObject().put("id","a").put("delivered",false).put("attempted",false))
        assertFalse(s.has("planTransaction"));assertFalse(s.has("planNavigation"))
    }
    @Test fun aPartiallyDeliveredTouchKeepsTheUncertainTransaction() {
        val s=state();CruisePlanRunner.next(s,frame(),3000)
        s.put("pending",JSONObject().put("id","a").put("purpose","plan_refill"))
        CruiseReceipts.settle(s,JSONObject().put("id","a").put("delivered",false).put("attempted",true))
        assertTrue(s.has("planTransaction"))
    }
    @Test fun constraintTargetIsDistributedAcrossFloors() {
        assertEquals(setOf(2),CruiseMirror.selectConstraints(listOf(1,2,3),1,15))
        assertEquals(setOf(1),CruiseMirror.selectConstraints(listOf(1,2,3),1,2))
        assertEquals(emptySet<Int>(),CruiseMirror.selectConstraints(listOf(1,2,3),1,0))
        assertNull(CruiseMirror.selectConstraints(listOf(3),1,2))
        val scores=listOf(4,3,3)
        assertEquals(6,CruiseMirror.selectConstraints(scores,2,6)!!.sumOf{scores[it]})
    }
    @Test fun shopConfirmationMustBelongToTheObservedShopAndAskToLeave() {
        for(text in listOf("要离开商店吗？","是否购买？","")) {
            val s=JSONObject().put("status","running")
            val f=frame().copy(raw=JSONObject().put("models",JSONArray().put(JSONObject()
                .put("type","Dungeon.Shop.MirrorDungeonShopUIController").put("shopMode",true)
                .put("confirmText",text).put("confirm",2))))
            val action=CruiseMirror.next(s,f,CruisePlanSettings(mirror=true).plan().steps.single(),3000)
            if(text=="要离开商店吗？")assertEquals("plan_leave_shop",action?.purpose)
            else {assertNull(action);assertEquals("paused",s.optString("status"))}
        }
    }
    @Test fun lossIsNotACompletedDailyAndDoesNotStartAnotherRun() {
        val s=JSONObject().put("status","running").put("plan",CruisePlanSettings(daily=true).plan().json())
            .put("seenBattle",true).put("jobScene","result").put("jobSceneSince",1000).put("jobGeneration",1)
        val f=frame().copy(scene="result",raw=JSONObject().put("models",JSONArray().put(JSONObject()
            .put("type","MainUI.BattleResultUIPanel").put("confirm",2).put("defeat",true).put("victory",false))))
        assertNull(CruisePlanRunner.next(s,f,3000));assertEquals("paused",s.optString("status"));assertEquals(0,s.optInt("planStep"))
    }
    @Test fun observedEntryCanResumeOnlyWithoutInterveningUserNavigation() {
        val s=state().put("checkpoint",JSONObject().put("pid",1)).put("teamSnapshot",JSONObject().put("team_number",1))
            .put("planTransaction",JSONObject().put("kind","daily_entry").put("at",4000))
        val f=frame().copy(raw=JSONObject().put("battle",JSONObject().put("active",true))
            .put("lastUserInput",JSONObject().put("at",2000)))
        assertEquals(90_000L,CruisePlanRunner.loadingGrace(s))
        assertTrue(CruisePlanRunner.expectedBattleEntry(s,f))
        assertFalse(CruisePlanRunner.expectedBattleEntry(s,f.copy(pid=2)))
        f.raw.getJSONObject("lastUserInput").put("at",5000)
        assertFalse(CruisePlanRunner.expectedBattleEntry(s,f))
    }
    @Test fun rejectedRewardTouchCanBeRetriedButPartialDeliveryCannot() {
        for(attempted in listOf(false,true)) {
            val s=state().put("rewardMission",123).put("claimSent",true)
                .put("pending",JSONObject().put("id","a").put("purpose","plan_reward"))
            CruiseReceipts.settle(s,JSONObject().put("id","a").put("delivered",false).put("attempted",attempted))
            assertEquals(attempted,s.has("rewardMission"));assertEquals(attempted,s.has("claimSent"))
        }
    }
    @Test fun nodeDetailsTakePriorityOverTheMapBehindThem() {
        val s=JSONObject().put("status","running")
        val overlay=CruiseControl(10,"[Script]UIFrontCanvas/[UIPanel]StageInfoUI/[UIPanel]StageInfoUIRenewal2/[Rect]Pivot/[Button]EnterButton",emptyList(),100.0,100.0)
        val node=CruiseControl(20,"Map Canvas/Map/MirrorDungeonNodeUI/[Button]Node",emptyList(),200.0,200.0)
        val models=JSONArray().put(JSONObject().put("type","Dungeon.Mirror.MirrorDungeonUIManager").put("running",true).put("hard",true))
            .put(JSONObject().put("type","Dungeon.Mirror.Map.UI.MirrorDungeonNodeUI").put("shown",true).put("next",true)
                .put("interactable",true).put("visited",false).put("sector",3).put("room",0).put("enter",20))
        val f=frame().copy(controls=listOf(overlay,node),raw=JSONObject().put("models",models))
        val step=CruisePlanSettings(mirror=true).plan().steps.single()
        assertEquals(10,CruiseMirror.next(s,f,step,3000)?.control?.id)
    }
    @Test fun mirrorBattleEntryGetsTheSameBoundedLoadingGraceAsDaily() {
        val s=JSONObject().put("status","running").put("checkpoint",JSONObject().put("pid",1)).put("teamSnapshot",JSONObject().put("team_number",1))
        val button=CruiseControl(10,"UI/Formation/[Button]StartBattle",emptyList(),100.0,100.0)
        val formation=JSONObject().put("type","MainUI.FormationUIPanel").put("battle",true)
            .put("maximum",1).put("selectedCount",1).put("canStart",true)
        val f=frame().copy(controls=listOf(button),raw=JSONObject().put("models",JSONArray().put(formation).put(portrait(2,true)).put(teamSlot())))
        assertEquals("plan_battle_entry",CruiseMirror.next(s,f,CruisePlanSettings(mirror=true).plan().steps.single(),4000)?.purpose)
        assertEquals(90_000L,CruisePlanRunner.loadingGrace(s))
        assertTrue(CruisePlanRunner.expectedBattleEntry(s,f.copy(raw=JSONObject().put("battle",JSONObject().put("active",true)))))
        s.put("pending",JSONObject().put("id","b").put("purpose","plan_battle_entry"))
        CruiseReceipts.settle(s,JSONObject().put("id","b").put("delivered",false).put("attempted",false))
        assertFalse(s.has("expectedBattleEntry"))
    }
    @Test fun enteredButUnfinishedNodeRemainsReachableAfterRestart() {
        val s=JSONObject().put("status","running")
        val node=CruiseControl(20,"Map/Node",emptyList(),200.0,200.0)
        val models=JSONArray().put(JSONObject().put("type","Dungeon.Mirror.MirrorDungeonUIManager").put("running",true).put("hard",true))
            .put(JSONObject().put("type","Dungeon.Mirror.Map.UI.MirrorDungeonNodeUI").put("shown",true).put("next",true)
                .put("interactable",true).put("visited",true).put("sector",6).put("room",0).put("enter",20))
        val f=frame().copy(controls=listOf(node),raw=JSONObject().put("models",models))
        assertEquals(20,CruiseMirror.next(s,f,CruisePlanSettings(mirror=true).plan().steps.single(),3000)?.control?.id)
        models.getJSONObject(1).put("next",false)
        assertNull(CruiseMirror.next(JSONObject(),f,CruisePlanSettings(mirror=true).plan().steps.single(),3000))
    }
    @Test fun anEnteredBattleCannotFallBackToLobbyNavigationDuringLoading() {
        for(daily in listOf(false,true)) {
            val s=JSONObject().put("status","running")
                .put("plan",CruisePlanSettings(daily=daily,mirror=!daily).plan().json())
                .put("jobScene","loading").put("jobSceneSince",1000).put("jobGeneration",1)
            val entry=JSONObject().put("at",2000).put("pid",1).put("kind","daily_entry")
            s.put(if(daily)"planTransaction" else "expectedBattleEntry",entry)
            val f=frame().copy(scene="loading",generation=4,controls=listOf(CruiseControl(22,"UI/[Button]Home",emptyList(),100.0,100.0)))
            assertNull(CruisePlanRunner.next(s,f,4000))
            assertEquals("正在载入战斗",s.optString("label"));assertFalse(s.has("planNavigation"))
            assertNull(CruisePlanRunner.next(s,f,123_000));assertEquals("paused",s.optString("status"))
            assertTrue(s.has(if(daily)"planTransaction" else "expectedBattleEntry"))
        }
    }
    @Test fun floorRewardsRequireConsistentCountsAndPreferLowerEnemyLevels() {
        val panel=JSONObject().put("type","MainUI.SelectEgoGiftWithEnemyBuffPanel").put("countText","0/2").put("confirm",12)
        val items=(0..2).map{i->JSONObject().put("type","MainUI.SelectEgoGiftWithEnemyBuffScrollViewItem")
            .put("selected",false).put("enemyLevels",3-i).put("index",i).put("select",i+8)}
        val models=JSONArray().put(panel);items.forEach(models::put)
        val controls=(8..12).map{CruiseControl(it,"FloorRewards/Card$it",emptyList(),100.0,100.0)}
        val f=frame().copy(controls=controls,raw=JSONObject().put("models",models))
        assertEquals(10,CruiseMirrorScenes.floorReward(JSONObject(),f,3000)?.control?.id)
        items[2].put("selected",true);panel.put("countText","1/2")
        assertEquals(9,CruiseMirrorScenes.floorReward(JSONObject(),f,3000)?.control?.id)
        panel.put("countText","2/2")
        assertNull(CruiseMirrorScenes.floorReward(JSONObject(),f,3000))
        items[1].put("selected",true)
        assertEquals(12,CruiseMirrorScenes.floorReward(JSONObject(),f,3000)?.control?.id)
        panel.put("countText","—")
        val s=JSONObject();assertNull(CruiseMirrorScenes.floorReward(s,f,3000));assertEquals("paused",s.optString("status"))
    }
    @Test fun acquiredGiftNoticesAdvanceEachObservedItemWithoutTouchingTheRewardPanel() {
        val popup=JSONObject().put("type","MainUI.EgoGiftPopup").put("instance",30).put("index",0).put("name","石版字符").put("acquired",true).put("close",31)
        val f=frame().copy(raw=JSONObject().put("models",JSONArray().put(popup)),
            controls=listOf(CruiseControl(31,"Popup/Close",emptyList(),100.0,100.0)))
        val s=JSONObject().put("status","running")
        assertNull(CruiseMirrorScenes.giftNotice(s,f,3000))
        assertNull(CruiseMirrorScenes.giftNotice(s,f,5000))
        assertEquals(31,CruiseMirrorScenes.giftNotice(s,f.copy(generation=f.generation+1),5000)?.control?.id)
        assertNull(CruiseMirrorScenes.giftNotice(s,f.copy(generation=f.generation+2),6000))
        popup.put("index",1)
        assertNull(CruiseMirrorScenes.giftNotice(s,f.copy(generation=f.generation+3),7000))
        assertEquals(31,CruiseMirrorScenes.giftNotice(s,f.copy(generation=f.generation+4),8500)?.control?.id)
        popup.put("name","刺穿破绽")
        assertNull(CruiseMirrorScenes.giftNotice(s,f.copy(generation=f.generation+5),9000))
        assertEquals(31,CruiseMirrorScenes.giftNotice(s,f.copy(generation=f.generation+6),10_500)?.control?.id)
        popup.put("acquired",false)
        assertNull(CruiseMirrorScenes.giftNotice(s,f.copy(generation=f.generation+7),12_000))
        assertEquals("running",s.optString("status"))
    }
    @Test fun vanishedEntranceCanAdvanceOnlyToTheMatchingExplorationWithoutManualInput() {
        val s=JSONObject().put("status","running").put("plan",CruisePlanSettings(mirror=true).plan().json())
            .put("pending",JSONObject().put("id","entry").put("pid",1).put("generation",1).put("createdAt",2000)
                .put("purpose","plan_navigate").put("path","Root/MirrorDungeonEntranceScrollUIPanel(Clone)/button_enter"))
        val saved=JSONObject().put("type","Dungeon.Mirror.MirrorDungeonUIManager").put("running",true).put("hard",true)
        val raw=JSONObject().put("focused",true).put("models",JSONArray().put(saved))
        val f=frame().copy(controls=listOf(CruiseControl(31,"Mirror/SelectEgoGiftWithEnemyBuffPanel/Card",emptyList(),100.0,100.0)),raw=raw)
        val receipt=JSONObject().put("id","entry").put("attempted",false).put("delivered",false)
        assertTrue(CruiseReceipts.retryNavigation(s,f,receipt,3000))
        assertFalse(CruiseReceipts.retryNavigation(s,f.copy(controls=listOf(f.controls[0].copy(path="UnknownPopup/Card"))),receipt,3000))
        saved.put("hard",false);assertFalse(CruiseReceipts.retryNavigation(s,f,receipt,3000))
        saved.put("hard",true);raw.put("lastUserInput",JSONObject().put("at",2500))
        assertFalse(CruiseReceipts.retryNavigation(s,f,receipt,3000))
        raw.remove("lastUserInput");receipt.put("attempted",true)
        assertFalse(CruiseReceipts.retryNavigation(s,f,receipt,3000))
    }
    private fun eventFrame(choices:Boolean=false,judgement:Boolean=false,skip:Boolean=false):CruiseFrame {
        val models=JSONArray().put(JSONObject().put("type","ChoiceEvent.ChoiceEventController").put("instance",100)
            .put("root",JSONArray(listOf("[Script]UIFrontCanvas","[Script]ChoiceEventController")))
            .put("event",901016).put("active",true).put("eventType",if(judgement)"COIN_EVENT" else "EVENT")
            .put("judgementVisible",judgement).put("canSelectPersonality",true))
        val controls=mutableListOf<CruiseControl>()
        for(i in 1..2) {
            models.put(JSONObject().put("type","ChoiceEvent.PersonalityChoiceButton").put("select",i)
                .put("success",i*.4).put("selected",false).put("blocked",false))
            controls.add(CruiseControl(i,"Event/Portrait$i",emptyList(),100.0*i,700.0))
        }
        if(choices) {
            models.put(JSONObject().put("type","ActionChoiceButton").put("select",3).put("index",0).put("text","点头。"))
            // An action option belongs to the same active controller as its skip button.
            controls.add(CruiseControl(3,"[Script]UIFrontCanvas/[Script]ChoiceEventController/active/Option",emptyList(),900.0,300.0))
        }
        if(skip)controls.add(CruiseControl(4,"[Script]UIFrontCanvas/[Script]ChoiceEventController/active/[Script]SkipButton/[Button]ButtonPanel",emptyList(),1100.0,700.0))
        return frame().copy(scene="event",controls=controls,raw=JSONObject().put("models",models))
    }
    private fun eventAction(s:JSONObject,f:CruiseFrame):CruiseBattle.Action? {
        CruiseMirrorScenes.event(s,f.copy(generation=1),100_000)
        return CruiseMirrorScenes.event(s,f.copy(generation=2),101_500)
    }
    @Test fun visiblePortraitsDoNotDisplaceActionOptions() {
        assertEquals(3,eventAction(JSONObject(),eventFrame(choices=true))?.control?.id)
    }
    @Test fun narrativeUsesItsSkipControlAndDoesNotTouchPersistentPortraits() {
        assertEquals(4,eventAction(JSONObject(),eventFrame(skip=true))?.control?.id)
        val base=eventFrame(skip=true)
        val text=CruiseControl(8,"[Script]UIFrontCanvas/[Script]ChoiceEventController/active/Story/Text",listOf("事件正文"),900.0,300.0,"event_dialogue")
        assertEquals(4,eventAction(JSONObject(),base.copy(controls=base.controls+text))?.control?.id)
        assertEquals(8,eventAction(JSONObject(),base.copy(controls=base.controls.filter{it.id!=4}+text))?.control?.id)
        assertEquals(3,eventAction(JSONObject(),eventFrame(choices=true,skip=true))?.control?.id)
        val s=JSONObject().put("status","running").put("jobSceneSince",1)
        assertNull(eventAction(s,eventFrame()))
        assertEquals("running",s.optString("status"))
        CruiseMirrorScenes.event(s,eventFrame().copy(generation=3),233_000)
        assertEquals("paused",s.optString("status"))
    }
    @Test fun judgementSelectsByProbabilityOnlyInsideItsActualSection() {
        assertEquals(2,eventAction(JSONObject(),eventFrame(judgement=true))?.control?.id)
        assertEquals(2,eventAction(JSONObject(),eventFrame(judgement=true,skip=true))?.control?.id)
        val f=eventFrame(judgement=true)
        f.raw.getJSONArray("models").getJSONObject(0).put("canSelectPersonality",false)
        assertNull(eventAction(JSONObject(),f))
    }
    @Test fun ordinaryEventIgnoresStaleJudgementVisibilityAndHiddenPortraits() {
        val base=eventFrame(judgement=true)
        base.raw.getJSONArray("models").getJSONObject(0).put("eventType","EVENT")
        val text=CruiseControl(8,"[Script]UIFrontCanvas/[Script]ChoiceEventController/active/Story/Text",listOf("事件正文"),900.0,300.0,"event_dialogue")
        val f=base.copy(controls=listOf(text))
        assertEquals(8,eventAction(JSONObject(),f)?.control?.id)
    }
    @Test fun lingeringContinueCannotSkipJudgementSelection() {
        val base=eventFrame(judgement=true)
        val confirm=CruiseControl(9,"Event/JudgeButton",listOf("继续"),900.0,700.0)
        base.raw.getJSONArray("models").put(JSONObject().put("type","ChoiceEvent.ChoiceConfirmButton")
            .put("opened",true).put("confirm",9))
        val f=base.copy(controls=base.controls+confirm)
        assertEquals(2,eventAction(JSONObject(),f)?.control?.id)
        val controller=f.raw.getJSONArray("models").getJSONObject(0)
        controller.put("selectedPeople",1).put("judgementReady",true)
        assertEquals(9,eventAction(JSONObject(),f)?.control?.id)
        controller.put("selectedPeople",0)
        assertEquals(2,eventAction(JSONObject(),f)?.control?.id)
    }
    @Test fun hiddenJudgementPortraitsWaitInsteadOfSkippingTheEvent() {
        val base=eventFrame(judgement=true,skip=true)
        val models=JSONArray().put(base.raw.getJSONArray("models").getJSONObject(0))
            .put(JSONObject().put("type","ChoiceEvent.ChoiceConfirmButton").put("opened",true).put("confirm",9))
        val f=base.copy(raw=JSONObject().put("models",models),controls=base.controls.filter{it.id==4}+
            CruiseControl(9,"Event/JudgeButton",listOf("继续"),900.0,700.0))
        assertNull(eventAction(JSONObject(),f))
    }
    @Test fun judgementNarrativeTouchesOnlyItsVerifiedTextAreaBeforePortraitsAppear() {
        val base=eventFrame(judgement=true)
        val controller=base.raw.getJSONArray("models").getJSONObject(0).put("participantsVisible",false)
        val models=JSONArray().put(controller)
        val text=CruiseControl(8,"[Script]UIFrontCanvas/[Script]ChoiceEventController/active/Story/Text",listOf("应该让谁去呢？"),900.0,300.0,"event_dialogue")
        val f=base.copy(raw=JSONObject().put("models",models),controls=listOf(text))
        assertEquals(8,eventAction(JSONObject(),f)?.control?.id)
        controller.put("participantsVisible",true)
        assertNull(eventAction(JSONObject(),f))
        controller.put("participantsVisible",false)
        models.put(JSONObject().put("type","TutorialUIManager").put("blocksEvent",true))
        assertNull(eventAction(JSONObject(),f))
    }
    @Test fun hiddenPooledPortraitModelsDoNotBlockCoinNarrative() {
        val base=eventFrame(judgement=true)
        val controller=base.raw.getJSONArray("models").getJSONObject(0).put("participantsVisible",false)
        val text=CruiseControl(8,"[Script]UIFrontCanvas/[Script]ChoiceEventController/active/Story/Text",listOf("总得有人来做。"),900.0,300.0,"event_dialogue")
        val f=base.copy(controls=listOf(text))
        assertEquals(8,eventAction(JSONObject(),f)?.control?.id)
        controller.put("participantsVisible",true)
        assertNull(eventAction(JSONObject(),f))
        controller.put("participantsVisible",false)
        assertEquals(2,eventAction(JSONObject(),f.copy(controls=f.controls+base.controls))?.control?.id)
    }
    @Test fun battleEventsUseTheirOwnControllerRootAndRejectUnrelatedSkipButtons() {
        val f=eventFrame(skip=true)
        val root=listOf("[Script]BattleUIRoot","[Canvas]BattleFrontUI","rect_choiceEventController","Prefab_ChoiceEventController(Clone)")
        f.raw.getJSONArray("models").getJSONObject(0).put("root",JSONArray(root))
        assertNull(eventAction(JSONObject(),f)) // The map's Skip is not owned by this battle event.
        val controls=f.controls.map{if(it.id==4)it.copy(path=root.joinToString("/")+"/active/[Script]SkipButton/[Button]ButtonPanel") else it}
        assertEquals(4,eventAction(JSONObject(),f.copy(controls=controls))?.control?.id)
        f.raw.getJSONArray("models").getJSONObject(0).remove("root")
        assertNull(eventAction(JSONObject(),f.copy(controls=controls)))
    }
    @Test fun typedResultTriggerAdvancesWithoutSelectingAnyPortrait() {
        val f=eventFrame()
        val next=CruiseControl(5,"[Script]UIFrontCanvas/[Script]ChoiceEventController/active/Result/Trigger",emptyList(),1000.0,500.0,"event_continue")
        assertEquals(5,eventAction(JSONObject(),f.copy(controls=f.controls+next))?.control?.id)
    }
    @Test fun foreignResultCannotPreemptTheCurrentChoiceOrKeepResettingItsWait() {
        val base=eventFrame(choices=true)
        val foreign=CruiseControl(5,"[Script]BattleUIRoot/OtherEvent/Result/Trigger",emptyList(),1000.0,500.0,"event_continue")
        val f=base.copy(controls=base.controls+foreign)
        assertEquals(3,eventAction(JSONObject(),f)?.control?.id)
        val state=JSONObject()
        assertNull(CruiseMirrorScenes.event(state,f.copy(generation=1),100_000))
        val redraw=foreign.copy(id=6,labels=listOf("different page"))
        assertEquals(3,CruiseMirrorScenes.event(state,base.copy(generation=2,controls=base.controls+redraw),101_500)?.control?.id)
        val own="[Script]UIFrontCanvas/[Script]ChoiceEventController/active/Result/"
        assertNull(eventAction(JSONObject(),base.copy(controls=base.controls+foreign.copy(path=own+"A")+redraw.copy(path=own+"B"))))
        f.raw.getJSONArray("models").getJSONObject(0).remove("root")
        val unknown=eventAction(JSONObject(),f)
        assertNotEquals(5,unknown?.control?.id)
    }
    @Test fun resultDialoguePrecedesStaleJudgementFlagsButNeverCrossesControllerOrTutorial() {
        val base=eventFrame(judgement=true)
        val result=CruiseControl(6,"[Script]UIFrontCanvas/[Script]ChoiceEventController/active/Background",listOf("判定成功"),300.0,500.0,"event_result_dialogue")
        val f=base.copy(controls=base.controls+result)
        assertEquals(6,eventAction(JSONObject(),f)?.control?.id)
        assertEquals(2,eventAction(JSONObject(),base.copy(controls=base.controls+result.copy(path="AnotherEvent/Background")))?.control?.id)
        base.raw.getJSONArray("models").put(JSONObject().put("type","TutorialUIManager").put("blocksEvent",true))
        assertNull(eventAction(JSONObject(),f))
    }
    @Test fun completedJudgementUsesItsOpenedConfirmationBeforeTheRetainedNarrative() {
        val root="[Script]UIFrontCanvas/[Script]ChoiceEventController/active"
        for(caption in listOf("继续","Continue","続ける","계속")) {
            val base=eventFrame(judgement=true)
            val models=base.raw.getJSONArray("models")
                .put(JSONObject().put("type","ChoiceEvent.ResultSectionUI").put("blocked",false))
                .put(JSONObject().put("type","ChoiceEvent.ChoiceConfirmButton").put("opened",true).put("confirm",9))
            models.getJSONObject(0).put("selectedPeople",1).put("judgementReady",true)
            val result=CruiseControl(6,"$root/Background",listOf("获得饰品"),300.0,500.0,"event_result_dialogue")
            val confirm=CruiseControl(9,"$root/JudgeButton",listOf(caption),900.0,700.0)
            val f=base.copy(controls=base.controls+result+confirm)
            assertEquals(9,eventAction(JSONObject(),f)?.control?.id)
            assertEquals(6,eventAction(JSONObject(),f.copy(controls=base.controls+result+confirm.copy(path="OtherEvent/JudgeButton")))?.control?.id)
            models.getJSONObject(models.length()-1).put("opened",false)
            assertEquals(6,eventAction(JSONObject(),f)?.control?.id)
        }
    }
    @Test fun blockedResultCannotAdvanceThroughAnOpenedJudgementButton() {
        val base=eventFrame(judgement=true)
        base.raw.getJSONArray("models")
            .put(JSONObject().put("type","ChoiceEvent.ResultSectionUI").put("blocked",true))
            .put(JSONObject().put("type","ChoiceEvent.ChoiceConfirmButton").put("opened",true).put("confirm",9))
        val root="[Script]UIFrontCanvas/[Script]ChoiceEventController/active"
        val f=base.copy(controls=base.controls+
            CruiseControl(6,"$root/Background",listOf("判定成功"),300.0,500.0,"event_result_dialogue")+
            CruiseControl(9,"$root/JudgeButton",listOf("继续"),900.0,700.0))
        assertNull(eventAction(JSONObject(),f))
    }
    @Test fun resultSkipPrecedesNarrativeButNotAnOpenedResultConfirmation() {
        val base=eventFrame(judgement=true,skip=true)
        val root="[Script]UIFrontCanvas/[Script]ChoiceEventController/active"
        val section=JSONObject().put("type","ChoiceEvent.ResultSectionUI").put("blocked",false)
        val models=base.raw.getJSONArray("models").put(section)
        models.getJSONObject(0).put("resultVisible",true)
        val result=CruiseControl(6,"$root/Background",listOf("结果"),300.0,500.0,"event_result_dialogue")
        val f=base.copy(controls=base.controls+result)
        assertEquals(4,eventAction(JSONObject(),f)?.control?.id)
        models.put(JSONObject().put("type","ChoiceEvent.ChoiceConfirmButton").put("opened",true).put("confirm",9))
        val confirm=CruiseControl(9,"$root/Result/Continue",emptyList(),900.0,700.0)
        assertEquals(9,eventAction(JSONObject(),f.copy(controls=f.controls+confirm))?.control?.id)
        section.put("blocked",true)
        assertNull(eventAction(JSONObject(),f))
    }
    @Test fun visibleResultNeverFallsBackToRetainedChoiceNarrativeOrPortraits() {
        val base=eventFrame(judgement=true,skip=true)
        base.raw.getJSONArray("models").getJSONObject(0).put("resultVisible",true)
        val oldText=CruiseControl(8,"[Script]UIFrontCanvas/[Script]ChoiceEventController/active/Story/Text",listOf("旧正文"),900.0,300.0,"event_dialogue")
        assertNull(eventAction(JSONObject(),base.copy(controls=base.controls+oldText)))
    }
    @Test fun dailyStartRechecksTheActualStageCostAndManualNavigation() {
        for(case in listOf("valid","different_stage","different_cost","new_input")) {
            val s=JSONObject().put("status","running").put("plan",CruisePlanSettings(daily=true).plan().json())
                .put("jobScene","formation").put("jobSceneSince",1000).put("jobGeneration",1)
                .put("teamSnapshot",JSONObject().put("team_number",1)).put("selectedStage",16).put("selectedCost",3).put("selectedAt",2000).put("selectedPid",1)
            val formation=JSONObject().put("type","MainUI.FormationUIPanel").put("stage",if(case=="different_stage")17 else 16)
                .put("cost",if(case=="different_cost")6 else 3).put("usesModules",true)
                .put("battle",true).put("maximum",1).put("selectedCount",1).put("canStart",true)
            val f=frame().copy(scene="formation",controls=listOf(CruiseControl(10,"UI/Formation/[Button]StartBattle",emptyList(),100.0,100.0)),
                raw=JSONObject().put("models",JSONArray().put(formation).put(portrait(2,true)).put(teamSlot())).put("lastUserInput",JSONObject().put("at",if(case=="new_input")2500 else 1000)))
            val action=CruisePlanRunner.next(s,f,3000)
            if(case=="valid")assertEquals("plan_daily_entry",action?.purpose)
            else {assertNull(action);assertEquals("paused",s.optString("status"));assertFalse(s.has("planTransaction"))}
        }
    }
    @Test fun ordinaryClearDeclinesOnlyItsOwnOpenedInfinityPrompt() {
        val step=CruisePlanSettings(mirror=true).plan().steps.single()
        for(case in listOf("normal","closed","foreign","confirm_only","duplicate","infinite","uncleared")) {
            val s=JSONObject().put("status","running").put("jobSceneSince",2000)
            val save=JSONObject().put("type","Dungeon.Mirror.MirrorDungeonUIManager")
                .put("running",true).put("cleared",case!="uncleared").put("hard",true)
                .put("infinity",case=="infinite")
            val modal=JSONObject().put("type","InfinityFloorCheckModal").put("opened",case!="closed").put("cancel",71)
            val models=JSONArray().put(save).put(modal)
            if(case=="duplicate")models.put(JSONObject(modal.toString()))
            val cancel=CruiseControl(71,if(case=="foreign")"OtherModal/Cancel" else
                "[Canvas]MirrorDungeonPanels/InfinityFloorCheckModal/MainPanel/[Rect]LayoutGroup/[Button]Cancel",emptyList(),400.0,500.0)
            val confirm=cancel.copy(id=72,path="[Canvas]MirrorDungeonPanels/InfinityFloorCheckModal/MainPanel/[Rect]LayoutGroup/[Button]Confirm")
            val f=frame().copy(raw=JSONObject().put("models",models),controls=if(case=="confirm_only")listOf(confirm) else listOf(cancel,confirm))
            val action=CruiseMirror.next(s,f,step,3000)
            if(case=="normal") {
                assertEquals(71,action?.control?.id)
                assertNull(CruiseMirror.next(s,f,step,5000)) // Do not resend while the modal closes.
            } else assertNull(action)
            assertEquals(0,s.optInt("planStep"))
        }
    }
    @Test fun clearedSavedRunReopensBeforeWaitingForResults() {
        val step=CruisePlanSettings(mirror=true).plan().steps.single()
        val root="[Canvas]RatioMainUI/[Rect]PanelRoot/[UIPanel]MirrorDungeonEntranceScrollUIPanel(Clone)/"
        val check=root+"[Rect]CheckPopup/"
        val enter=CruiseControl(31,root+"Prefab_MirrorDungeonEntranceItemView/[Rect]Selectable/[Button]Stage Frame",emptyList(),300.0,400.0)
        val resume=CruiseControl(32,check+"PanelGroup/PopupBase/Container/[Script]ReEntryPanel/[Button]ConfirmReEnter",emptyList(),400.0,500.0)
        val giveUp=resume.copy(id=33,path=check+"PanelGroup/PopupBase/Container/[Script]ReEntryPanel/[Button]GiveUp")
        val model=JSONObject().put("type","MainUI.MirrorDungeonEntranceScrollUIPanel").put("running",true)
            .put("cleared",true).put("hard",true).put("infinity",false).put("enter",31)
        val f=frame().copy(raw=JSONObject().put("models",JSONArray().put(model)),controls=listOf(enter))
        fun run(controls:List<CruiseControl>)=CruiseMirror.next(JSONObject().put("status","running"),f.copy(controls=controls),step,3000)
        assertEquals(31,run(listOf(enter))?.control?.id)
        assertEquals(32,run(listOf(enter,resume,giveUp))?.control?.id)
        assertNull(run(listOf(enter,giveUp)))
        assertNull(run(listOf(enter.copy(path="AnotherPanel/Stage Frame"))))
    }
    @Test fun restoredClearConfirmsOnlyItsOwnVictoriousBattleResult() {
        val step=CruisePlanSettings(mirror=true).plan().steps.single()
        for(case in listOf("normal","defeat","unknown","duplicate","foreign","uncleared","infinite")) {
            val s=JSONObject().put("status","running").put("jobSceneSince",2000)
            val saved=JSONObject().put("type","Dungeon.Mirror.MirrorDungeonUIManager")
                .put("running",true).put("cleared",case!="uncleared").put("hard",true).put("infinity",case=="infinite")
            val result=JSONObject().put("type","MainUI.BattleResultUIPanel").put("confirm",31)
                .put("victory",case!="unknown").put("defeat",case=="defeat")
            val models=JSONArray().put(saved).put(result)
            if(case=="duplicate")models.put(JSONObject(result.toString()))
            val confirm=CruiseControl(31,if(case=="foreign")"OtherCanvas/BattleResult/Button_OK" else
                "[Canvas]MirrorDungeonPanels/BattleResultPanel_renewal/[Rect]Right/Button_OK",emptyList(),400.0,500.0)
            val f=frame().copy(raw=JSONObject().put("models",models),controls=listOf(confirm))
            val action=CruiseMirror.next(s,f,step,3000)
            if(case=="normal") {
                assertEquals(31,action?.control?.id)
                assertNull(CruiseMirror.next(s,f,step,5000))
            } else assertNull(action)
            assertEquals(0,s.optInt("planStep"))
            assertFalse(s.optBoolean("seenBattle")) // A restored result does not invent another battle.
        }
    }
    @Test fun terminalMirrorRewardsNeverReenterOrClaimAndDoNotInventConstraintScore() {
        for(terminal in listOf("popup","ended","unread_popup"))for(target in listOf(0,15)) {
            val s=JSONObject().put("status","running").put("jobSceneSince",2000)
            val save=JSONObject().put("type","MainUI.MirrorDungeonEntranceScrollUIPanel")
                .put("running",true).put("cleared",true).put("ended",terminal=="ended").put("hard",true).put("enter",31)
            val models=JSONArray().put(save)
            if(terminal=="popup")models.put(JSONObject(save.toString()).put("type","MainUI.MirrorDungeonRewardPopup_Season4"))
            val root="[Canvas]RatioMainUI/[Rect]PanelRoot/[UIPanel]MirrorDungeonEntranceScrollUIPanel(Clone)/"
            val enter=CruiseControl(31,root+"Prefab_MirrorDungeonEntranceItemView/[Rect]Selectable/[Button]Stage Frame",emptyList(),300.0,400.0)
            val claim=enter.copy(id=32,path=root+"[Canvas]OverEffectLayer/MirrorDungeonRewardPopup_Season7_MD7/[Button]Confirm")
            val f=frame().copy(raw=JSONObject().put("models",models),controls=listOf(enter,claim))
            val step=CruisePlanSettings(mirror=true).plan().steps.single()
            step.options.put("endFloor",15).put("constraints",target)
            assertNull(CruiseMirror.next(s,f,step,3000))
            if(target==0&&terminal!="unread_popup")assertEquals(1,s.optInt("planStep"))
            else {
                assertEquals(0,s.optInt("planStep"))
                if(terminal!="unread_popup")assertTrue(s.optString("label").contains("制约分数"))
            }
            assertFalse(s.has("planNavigation"))
        }
    }
    @Test fun earlyClearFlagWaitsForTheActualResultsPanel() {
        val s=JSONObject().put("status","running").put("jobSceneSince",2000)
        val models=JSONArray().put(JSONObject().put("type","Dungeon.Mirror.MirrorDungeonUIManager")
            .put("running",true).put("cleared",true).put("hard",true).put("infinity",false))
        val f=frame().copy(raw=JSONObject().put("models",models),controls=emptyList())
        val step=CruisePlanSettings(mirror=true).plan().steps.single()
        assertNull(CruiseMirror.next(s,f,step,3000))
        assertEquals("running",s.optString("status"))
        assertEquals("等待通关结果",s.optString("label"))
        assertNull(CruiseMirror.next(s,f,step,123001))
        assertEquals("paused",s.optString("status"))
    }
    @Test fun clearedMirrorIsNotACompletedConstraintTargetWithoutFinalScore() {
        for(score in listOf(-1,12,15)) {
            val s=JSONObject().put("status","running")
            val models=JSONArray().put(JSONObject().put("type","MainUI.MirrorDungeonFinishedPanel")
                .put("page",5).put("lastPage",5).put("nextAvailable",false))
            if(score>=0)models.put(JSONObject().put("type","MirrorDungeonFinishedPanelPage_Constraint").put("scoreText",score.toString()))
            CruiseMirror.next(s,frame().copy(raw=JSONObject().put("models",models)),CruisePlanSettings(mirror=true,endFloor=15,constraints=15).plan().steps.single(),3000)
            if(score==15)assertEquals(1,s.optInt("planStep"))
            else {assertEquals(0,s.optInt("planStep"));assertEquals("paused",s.optString("status"))}
        }
    }
    @Test fun battleOmenUsesItsOwnHandlerAndDoesNotRepeatWhileWaiting() {
        val next=CruiseControl(30,"Battle/Announcer/Omen",listOf("粉红色的缎带接近了。"),500.0,600.0,"battle_description")
        val choose=CruiseControl(31,"Battle/WinRate",emptyList(),700.0,600.0,"battle_winrate")
        val f=frame().copy(controls=listOf(next,choose),raw=JSONObject().put("focused",true)
            .put("battle",JSONObject().put("active",true).put("supported",true).put("controllerId",20).put("selectedAll",false).put("slotCount",7)))
        val s=JSONObject().put("status","running").put("policy","winrate")
        assertNull(CruiseBattle.next(s,f,3000))
        assertEquals(30,CruiseBattle.next(s,f.copy(generation=f.generation+1),4500)?.control?.id)
        assertNull(CruiseBattle.next(s,f.copy(generation=f.generation+2),6000))
        assertEquals(31,CruiseBattle.next(s,f.copy(controls=listOf(choose)),7000)?.control?.id)
        val placeholder=next.copy(role="",labels=emptyList(),path="Battle/Tutorial/ClickArea")
        assertNull(CruiseBattle.descriptionControl(f.copy(controls=listOf(placeholder,choose))))
        assertNull(CruiseBattle.descriptionControl(f.copy(controls=listOf(next.copy(labels=emptyList()),choose))))
    }
}
