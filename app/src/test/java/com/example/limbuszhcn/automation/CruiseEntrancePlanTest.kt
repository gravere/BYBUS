package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseEntrancePlanTest {
    private fun model(type:String)=JSONObject().put("type",type)
    private fun tabModel(id:Int,phase:String="Stage",selected:Boolean=false)=model("MainUI.LowerMenuButtonSlot")
        .put("instance",id).put("navigationPhase",phase).put("navigationSelected",selected)
    private fun control(id:Int,path:String,reachable:Boolean=true,route:String?=null)=JSONObject()
        .put("id",id).put("path",JSONArray(path.split('/'))).put("enabled",true)
        .put("located",true).put("centered",true).put("x",100).put("y",100)
        .put("navigationReachable",reachable).apply { route?.let { put("navigationStageRoute",it) } }
    private fun frame(controls:List<JSONObject>,rows:List<JSONObject> = emptyList(),at:Long=4000,g:Int=4):CruiseFrame {
        val raw=JSONObject().put("status","observing").put("pid",7).put("generation",g)
            .put("receivedElapsed",at).put("capturedElapsed",at).put("width",1200).put("height",800)
            .put("navigationSchema",1).put("models",JSONArray(rows)).put("controls",JSONArray(controls))
        return requireNotNull(CruiseFrame.read(raw,at))
    }
    private fun task(job:AutomationJob=AutomationJob.Mirror)=JSONObject().put("status","waiting")
        .put("modulesUsed",2).put("lunacyUsed",3).put("plan",
            AutomationPlan(listOf(AutomationStep(job,1)),AutomationBudget(0,5)).json())

    private fun directory(t:Long,selected:Boolean=true,extra:List<JSONObject> = emptyList())=frame(
        listOf(control(7,"Tabs/Drive"),control(8,"Tabs/Lobby")),
        listOf(tabModel(7,"Stage",selected),tabModel(8,"Lobby",!selected))+extra,at=t,g=11)

    @Test fun stuckDirectoryReopensViaOneVerifiedHomePerIterationAndNeverStartsABattle(){
        val state=task().put("status","running")
        assertNull(CruisePlanRunner.goDrive(state,directory(1000),"mirror",1000))
        assertNull(CruisePlanRunner.goDrive(state,directory(2250),"mirror",2250))
        val reset=CruisePlanRunner.goDrive(state,directory(4000),"mirror",4000)
        assertEquals(8,reset?.control?.id);assertEquals("plan_navigate",reset?.purpose)
        val lobby=directory(4400,false)
        assertEquals(directory(4000).scene,lobby.scene)
        assertEquals(7,CruisePlanRunner.goDrive(state,lobby,"mirror",4400)?.control?.id)
        repeat(8){val time=5000+it*1200L;assertNull(CruisePlanRunner.goDrive(state,directory(time),"mirror",time))}
        assertEquals(2,state.getInt("modulesUsed"));assertEquals(3,state.getInt("lunacyUsed"))
        assertFalse(state.has("expectedBattleEntry"));assertFalse(state.has("planTransaction"))
        state.put("completedInStep",1)
        assertNull(CruisePlanRunner.goDrive(state,directory(18000),"mirror",18000))
        assertNull(CruisePlanRunner.goDrive(state,directory(19400),"mirror",19400))
        assertEquals(8,CruisePlanRunner.goDrive(state,directory(21100),"mirror",21100)?.control?.id)
    }

    @Test fun directoryResetNeverConsumesAPendingReceiptOrCountsOneFrozenFrameTwice(){
        for(key in listOf("pending","planTransaction","shopTransaction","dailySkipTx","mirrorRewardTx","expectedBattleEntry","unconfirmedInput")){
            val s=task().put("status","running").put(key,JSONObject())
            for(t in 1000L..6100L step 1000)assertNull(key,CruiseLocation.resetTab(s,directory(t),"mirror",t))
            assertTrue(s.has(key))
        }
        val s=task().put("status","running")
        for(t in 1000L..6000L step 1000) {
            val f=directory(t)
            f.raw.put("privateDisplay",true).put("displayFrames",133).put("displayLastFrameElapsed",t)
            assertNull(CruiseLocation.resetTab(s,f,"mirror",t))
        }
        for(t in 7000L..12000L step 1000)
            assertNull(CruiseLocation.resetTab(s,directory(t,true,listOf(model("MainUI.FormationUIPanel"))),"mirror",t))
    }

    @Test fun inPlaceSelectionCannotTriggerTheOldSceneRetryLimit(){
        val s=task().put("status","recovering").put("resumeStartedAt",1000)
        val stage=directory(2000)
        assertNull(CruiseResume.next(s,stage,2000))
        s.put("resumeNavigation",JSONObject().put("scene",stage.scene).put("at",2050).put("attempts",2))
        val home=directory(3100,false)
        assertEquals(stage.scene,home.scene)
        assertNotEquals(CruiseLocation.stamp(stage),CruiseLocation.stamp(home))
        assertNull(CruiseResume.next(s,home,3100));assertFalse(s.has("resumeNavigation"))
        assertNull(CruiseResume.next(s,directory(4240,false),4240))
        assertEquals("running",s.getString("status"))
    }

    private val daily="[Canvas]RatioMainUI/[Rect]PanelRoot/[UIPanel]RewardDungeonUIPanel(Clone)/"
    private fun picker(owner:Int=10, reachable:Boolean=true, skip:Boolean=false, extra:List<JSONObject> = emptyList()) =
        frame(listOf(control(21,daily+"[Script]CheckPopup/Background",reachable,"ThreadPickerDismiss")
            .put("navigationOwner",owner), control(22,daily+"[Button]Back",false),
            control(23,daily+"[Script]CheckPopup/Enter")),
            listOf(model("MainUI.ThreadDungeonItem"),
                model("MainUI.ThreadDungeonCheckPopup").put("instance",10).put("stages",JSONArray(listOf(11))),
                model("MainUI.ThreadDungeonSelectStageButton").put("instance",11).put("enter",23).put("skip",skip)) + extra)

    @Test fun mirrorPreflightUnwindsTheReadOnlyDailyPickerBeforeReturningToDrive() {
        val s=task().put("status","running").put("plan",AutomationPlan(listOf(
            AutomationStep(AutomationJob.Mirror,1,JSONObject().put("existingMirror","Discard"))),AutomationBudget(0,5)).json())
        val f=picker()
        assertTrue(CruiseEntranceSafety.protectedSurface(f))
        assertNull(CruiseEntranceSafety.verifiedClose(f))
        assertEquals(21,CruiseExistingMirror.next(s,f,4000)?.control?.id)
        assertNull(CruiseExistingMirror.next(s,f,4100))
        val list=frame(listOf(control(22,daily+"[Button]Back")),listOf(model("MainUI.ThreadDungeonItem")),4500,5)
        assertEquals(22,CruiseExistingMirror.next(s,list,4500)?.control?.id)
        val drive=frame(listOf(control(24,"UI/Mirror",route="MirrorDirectory")),at=5100,g=6)
        assertEquals(24,CruiseExistingMirror.next(s,drive,5100)?.control?.id)
        assertFalse(s.has("existingMirrorChecked"))
        assertFalse(s.has("existingMirrorTx"))
        assertEquals(2,s.optInt("modulesUsed"))
        assertEquals(3,s.optInt("lunacyUsed"))
    }

    @Test fun passAfterThreadUsesTheVerifiedReadOnlyBackAndNeverClosesItsOwnPanel() {
        val after=task(AutomationJob.ClaimMissions)
        val f=picker()
        assertEquals(21,CruisePlanRunner.goHome(after,f,4000)?.control?.id)
        val list=frame(listOf(control(22,daily+"[Button]Back")),listOf(model("MainUI.ThreadDungeonItem")),4500,5)
        assertEquals(22,CruisePlanRunner.goHome(after,list,4500)?.control?.id)
        assertNull(CruisePlanRunner.goHome(task(AutomationJob.ClaimPass).put("claimSent",true),f,4000))
        assertNull(CruisePlanRunner.goHome(task(AutomationJob.Thread),f,4000))
        val pass=frame(listOf(control(33,"[Canvas]RatioMainUI/[Rect]PopupRoot/BattlePassUIPopup(Clone)/[Button]Close")),
            listOf(model("MainUI.BattlePassUIPopup").put("close",33).put("instance",333)))
        val s=task(AutomationJob.ClaimPass).put("status","recovering").put("resumeStartedAt",3900)
        assertNull(CruiseResume.next(s,pass,4000))
        assertNull(CruiseResume.next(s,pass.copy(elapsed=5400,generation=6),5400))
        assertEquals("running",s.optString("status"))
    }

    @Test fun mirrorStartAndResumeAgreeOnDailyExitAndLeaveTheThreadJobInPlace() {
        val f=picker()
        assertEquals(21,CruisePlanRunner.goDrive(task(),f,"mirror",4000)?.control?.id)
        assertNull(CruisePlanRunner.goDrive(task(AutomationJob.Thread),f,"daily",4000))
        for(job in listOf(AutomationJob.Mirror,AutomationJob.Thread)) {
            val s=task(job).put("status","recovering").put("resumeStartedAt",3900)
            assertNull(CruiseResume.next(s,f,4000))
            val step=CruiseResume.next(s,f.copy(elapsed=5100,generation=5),5100)
            if(job==AutomationJob.Mirror)assertEquals(21,step?.control?.id) else assertNull(step)
        }
        val exp=frame(listOf(control(22,daily+"[Button]Back")),listOf(model("MainUI.ExpDungeonItem")))
        assertEquals(22,CruisePlanRunner.goDrive(task(),exp,"mirror",4000)?.control?.id)
    }

    @Test fun dailyExitDoesNotGuessTheOwnerOrLeaveAnUnfinishedTransaction() {
        val costs=listOf("MainUI.RewardDungeon.RewardDungeonCheckSkipPopup","MainUI.FormationUIPanel",
            "MainUI.PurchaseEnkephalinModulePanel","MainUI.TextOkUIPopup","MainUI.MirrorDungeonRewardPopup_Season4")
        for(f in listOf(picker(owner=12),picker(reachable=false),picker(skip=true),
            picker(extra=listOf(model("MainUI.ThreadDungeonCheckPopup"))),
            frame(listOf(control(22,daily+"[Button]Back",false)),listOf(model("MainUI.ExpDungeonItem"))),
            frame(listOf(control(22,"UI/[Button]Back")),listOf(model("MainUI.ThreadDungeonItem")))) +
            costs.map { picker(extra=listOf(model(it))) }) {
            assertNull(CruiseEntranceSafety.dailyExitForMirror(task(),f,4000))
        }
        for (key in listOf("pending","dailySkipTx","planTransaction","mirrorRewardTx","expectedBattleEntry","failedMirror"))
            assertNull(CruiseEntranceSafety.dailyExitForMirror(task().put(key,JSONObject()),picker(),4000))
        assertNull(CruiseEntranceSafety.dailyExitForMirror(task(),picker(),6600))
    }
    @Test fun lateControllerAfterOutroKeepsTheGateAndTheOriginalWaitClock() {
        val touch=JSONObject().put("purpose","battle_outro").put("at",3000L)
            .put("delivered",true).put("pid",7).put("generation",3)
        val s=task().put("status","running").put("seenBattle",true).put("lastInput",touch)
        val f=frame(emptyList())
        assertNull(CruisePlanRunner.waitForBattleTransition(s,f,4000))
        assertEquals("等待战斗结算画面切换",s.getString("label"))
        for (bad in listOf("pid" to 8,"delivered" to false,"generation" to 4,"purpose" to "start")) {
            s.put("lastInput",JSONObject(touch.toString()).put(bad.first,bad.second))
            assertNull(CruisePlanRunner.waitForBattleTransition(s,f,4100))
            assertTrue(s.getString("label").contains("不属于本任务"))
        }
        s.put("lastInput",touch)
        assertNull(CruisePlanRunner.waitForBattleTransition(s,f,12000))
        assertTrue(s.getString("label").contains("不属于本任务"))
        assertEquals(4000L,s.getJSONObject("planWait").getLong("since"))
    }

    @Test fun slowMirrorOutroOnlyChangesTheMessageForTheSameControllerAndRound() {
        val old=JSONObject().put("step",0).put("at",2300L).put("battle",94).put("round",3)
        val checkpoint=JSONObject().put("pid",7).put("mirrorDungeon",8).put("battleActive",false)
            .put("defeatOrigin",old).put("lastInputAt",60L)
        val input=JSONObject().put("pid",7).put("purpose","battle_outro").put("delivered",true)
            .put("at",3000L).put("generation",3)
        val s=task().put("status","running").put("seenBattle",true).put("mirrorFloor",2)
            .put("lastInput",input).put("checkpoint",checkpoint)
        val save=model("Cruise.MirrorSave").put("dungeon",8).put("floor",2).put("clearedFloor",2)
        val f=frame(emptyList(),listOf(save),at=12500)
        val battle=JSONObject().put("active",true).put("stageType","MIRROR_DUNGEON").put("controllerId",94).put("round",3)
        f.raw.put("battle",battle).put("lastUserInput",JSONObject().put("at",60L))
        assertFalse(CruisePlanRunner.navigationBattleReady(s,f))
        assertNull(CruisePlanRunner.waitForBattleTransition(s,f,12500))
        assertEquals("等待战斗结算画面切换",s.getString("label"))
        for ((key,value) in listOf("controllerId" to 95,"round" to 4,"stageType" to "STORY")) {
            f.raw.put("battle",JSONObject(battle.toString()).put(key,value))
            assertNull(CruisePlanRunner.waitForBattleTransition(s,f,12600))
            assertTrue(s.getString("label").contains("不属于本任务"))
        }
        f.raw.put("battle",battle).getJSONObject("lastUserInput").put("at",70L)
        assertNull(CruisePlanRunner.waitForBattleTransition(s,f,12700))
        assertTrue(s.getString("label").contains("不属于本任务"))
        assertEquals(12500L,s.getJSONObject("planWait").getLong("since"))
        assertNull(CruisePlanRunner.waitForBattleTransition(s,f,12501+CruiseWaitClock.RESPONSE_LIMIT))
        assertEquals("paused",s.getString("status"))
    }

    private fun settled(s:JSONObject,f:CruiseFrame):CruiseBattle.Action? {
        assertNull(CruisePlanRunner.next(s,f,4000))
        val next=f.copy(elapsed=5300,generation=f.generation+1)
        return CruisePlanRunner.next(s,next,5300)
    }

    @Test fun singleTypedTabStartsTaskButInputWaitsForFreshScene() {
        val s=task()
        val btn=control(41,"UI/RenamedStage")
        val f=frame(listOf(btn),listOf(tabModel(41)))
        assertFalse(CruisePlanRunner.ready(f))
        assertTrue(CruisePlanRunner.readyForPlan(s,f))
        assertFalse(s.has("planNavigation"))
        val a=settled(s,f)
        assertEquals(41,a?.control?.id)
        assertEquals("plan_navigate",a?.purpose)
        assertNull(CruisePlanRunner.next(s,f.copy(elapsed=5500),5500))
        assertEquals(2,s.optInt("modulesUsed")); assertEquals(3,s.optInt("lunacyUsed"))
    }
    @Test fun routeReadsStageMapBackThenCorrectDirectoryAndNotOtherMode() {
        val s=task()
        val map=frame(listOf(control(51,"S/Map/Back",route="StageMapBack")))
        assertTrue(CruisePlanRunner.readyForPlan(s,map))
        assertEquals(51,settled(s,map)?.control?.id)
        val chapter=frame(listOf(control(61,"S/Chapter/MirrorArt",route="MirrorDirectory"),
            control(62,"S/Chapter/MiningArt",route="MiningDirectory")),listOf(tabModel(7,selected=true)))
        assertEquals(61,CruisePlanRunner.goDrive(task(),chapter,"mirror",5500)?.control?.id)
        assertEquals(62,CruisePlanRunner.goDrive(task(AutomationJob.Thread),chapter,"daily",5500)?.control?.id)
        val own=frame(listOf(control(73,"[Canvas]RatioMainUI/[Rect]PanelRoot/[UIPanel]MirrorDungeonEntranceScrollUIPanel(Clone)/[Button]Stage Frame")),
            listOf(model("MainUI.MirrorDungeonEntranceScrollUIPanel").put("enter",73)))
        assertTrue(CruisePlanRunner.readyForPlan(s,own))
        assertFalse(CruisePlanRunner.readyForPlan(task(AutomationJob.Thread),own))
    }
    @Test fun typedStageWithNoBannerDoesNotToggleTheSelectedTabOrLoopThroughHome() {
        val stage=control(41,"UI/[Script]LowerMenuButtonSlot (2)")
        val home=control(42,"UI/[Script]LowerMenuButtonSlot")
        val f=frame(listOf(stage,home),listOf(tabModel(41,selected=true),tabModel(42,"Lobby")))
        val s=task()
        assertNull(CruisePlanRunner.goDrive(s,f,"mirror",5500))
        assertEquals("等待驶入任务入口",s.getString("label"))
        assertFalse(s.has("planNavigation"))
    }
    @Test fun ambiguousCoveredAndUnwitnessedStageNeverUseTheOldSlotNumber() {
        for (f in listOf(
            frame(listOf(control(41,"UI/[Script]LowerMenuButtonSlot (2)")),emptyList()),
            frame(listOf(control(41,"UI/[Script]LowerMenuButtonSlot (2)",false)),listOf(tabModel(41))),
            frame(listOf(control(41,"UI/[Script]LowerMenuButtonSlot (2)")),listOf(tabModel(41),tabModel(42))),
            frame(listOf(control(41,"UI/EnterMirrorDungeon")),listOf(tabModel(41,selected=true)))
        )) {
            val s=task()
            assertFalse(CruisePlanRunner.readyForPlan(s,f))
            assertNull(CruisePlanRunner.goDrive(s,f,"mirror",5300))
            assertFalse(s.has("planNavigation"))
        }
    }
    @Test fun rewardAndFloorConfirmDoNotFallThroughToCloseOrBottomTabs() {
        val home=control(11,"UI/[Script]LowerMenuButtonSlot")
        val stage=control(12,"UI/[Script]LowerMenuButtonSlot (2)")
        val cancel=control(13,"[Canvas]MirrorDungeonPanels/MirrorDungeonRewardPopup_Season4/[Button]Cancel")
        val reward=frame(listOf(cancel,home),listOf(tabModel(11,"Lobby"),
            model("MainUI.MirrorDungeonRewardPopup_Season4").put("cancel",13)))
        val s=task(AutomationJob.ClaimMail)
        assertNull(settled(s,reward))
        assertFalse(s.has("planNavigation")); assertEquals(2,s.optInt("modulesUsed"))
        assertFalse(CruisePlanRunner.readyForPlan(s,reward))
        val floor=frame(listOf(home,stage),listOf(tabModel(11,"Lobby"),tabModel(12),model("InfinityFloorCheckModal")))
        assertNull(CruisePlanRunner.goHome(s,floor,7000))
        assertNull(CruisePlanRunner.goDrive(s,floor,"mirror",7000))
        assertFalse(s.has("planNavigation"))
    }
    @Test fun outstandingResourceQuoteIsNotAnEscapeEvenWithAReachableCancelAndHome() {
        val cancel=control(11,"[Canvas]RatioMainUI/PurchaseEnkephalinUIPopup(Clone)/[Button]Cancel")
        val home=control(12,"UI/[Script]LowerMenuButtonSlot")
        val f=frame(listOf(cancel,home),listOf(tabModel(12,"Lobby"),
            model("MainUI.ChargeEnkephalinByEnkephalinBoxPanel").put("confirm",33)))
        val s=task(AutomationJob.ClaimMail).put("supplyTransaction",JSONObject().put("kind","box").put("pid",7))
        assertNull(CruisePlanRunner.goHome(s,f,4000))
        assertNull(CruisePlanRunner.goDrive(s,f,"daily",4500))
        assertFalse(s.has("planNavigation")); assertEquals("box",s.getJSONObject("supplyTransaction").getString("kind"))
    }

    @Test fun unreadableKnownCloseAndUnknownCancelDoNotBecomeEscapeActions() {
        val cancel=control(11,"DarkPane/[Button]Cancel")
        val unknown=frame(listOf(cancel))
        val s=task()
        assertFalse(CruisePlanRunner.readyForPlan(s,unknown))
        assertNull(CruisePlanRunner.goHome(s,unknown,4000))
        val pass=model("MainUI.BattlePassUIPopup").put("close",31)
        val close=control(31,"[Canvas]RatioMainUI/BattlePass/[Button]Back")
        val f=frame(listOf(close),listOf(pass))
        assertTrue(CruisePlanRunner.readyForPlan(s,f))
        assertEquals(31,CruisePlanRunner.goDrive(task(),f,"mirror",4500)?.control?.id)
        val covered=frame(listOf(control(31,"[Canvas]RatioMainUI/BattlePass/[Button]Back",false),
            control(41,"UI/RenamedStage")),listOf(pass,tabModel(41)))
        assertFalse(CruisePlanRunner.readyForPlan(s,covered))
        assertNull(CruisePlanRunner.goDrive(task(),covered,"mirror",4500))
    }
    @Test fun threeOrdinaryControlsDoNotAuthorizeAForeignBattle() {
        val f=frame(listOf(control(31,"Battle/UI/A"),control(32,"Battle/UI/B"),control(33,"Battle/UI/C")))
        f.raw.put("battle",JSONObject().put("active",true).put("controllerId",71))
        val s=task()
        assertTrue(CruisePlanRunner.ready(f))
        assertFalse(CruisePlanRunner.readyForPlan(s,f))
        assertNull(CruisePlanRunner.next(s,f,4000))
        assertFalse(s.optBoolean("seenBattle")); assertEquals(2,s.getInt("modulesUsed"))
        val previous=JSONObject().put("pid",7).put("battle",71).put("battleActive",false)
        s.put("seenBattle",true).put("checkpoint",previous)
        assertFalse(CruisePlanRunner.readyForPlan(s,f))
        previous.put("battleActive",true)
        assertTrue(CruisePlanRunner.readyForPlan(s,f))
        previous.put("battle",72)
        assertFalse(CruisePlanRunner.readyForPlan(s,f))
        // Unity may assign negative nonzero instance IDs to runtime objects.
        f.raw.getJSONObject("battle").put("controllerId",-42)
        previous.put("battle",-42)
        assertTrue(CruisePlanRunner.readyForPlan(s,f))
        f.raw.getJSONObject("battle").put("controllerId",0)
        previous.put("battle",0)
        assertFalse(CruisePlanRunner.readyForPlan(s,f))
    }
    @Test fun positiveExpectedEntryOnlyBelongsToSameProcessWithoutChangedUserInput() {
        val f=frame(listOf(control(31,"Battle/UI/A"),control(32,"Battle/UI/B"),control(33,"Battle/UI/C")))
        f.raw.put("battle",JSONObject().put("active",true).put("controllerId",71))
        val s=task().put("checkpoint",JSONObject().put("pid",7))
            .put("expectedBattleEntry",JSONObject().put("pid",7).put("at",3500))
        assertTrue(CruisePlanRunner.readyForPlan(s,f))
        f.raw.put("lastUserInput",JSONObject().put("at",3501))
        assertFalse(CruisePlanRunner.readyForPlan(s,f))
        f.raw.remove("lastUserInput")
        s.getJSONObject("expectedBattleEntry").put("pid",9)
        assertFalse(CruisePlanRunner.readyForPlan(s,f))
    }
    @Test fun sameDefeatCanFollowAnEmptyAnnouncerFrameButCannotOwnAnotherTurn() {
        val save=model("Cruise.MirrorSave").put("running",true).put("ended",false).put("cleared",false)
            .put("floor",3).put("clearedFloor",2).put("theme",1012).put("hard",true).put("infinity",false).put("dungeon",8)
        val panel=model("AskAfterDefeatBattlePopup").put("selection","None").put("instance",-16).put("retry",11)
        val s=task().put("status","running").put("seenBattle",true)
        fun live(at:Long,loss:Boolean=false):CruiseFrame {
            val f=frame(emptyList(),if(loss)listOf(save,panel)else listOf(save),at,at.toInt())
            f.raw.put("battle",JSONObject().put("active",true).put("controllerId",37).put("round",2)
                .put("turnKnown",true).put("stageType","MIRROR_DUNGEON"))
            return f
        }
        // The 5th floor on a slow device took over 8 seconds to expose
        // the result controls. Keep the same owner through that gap.
        val sparse=JSONObject(s.toString()).put("checkpoint",live(4000).checkpoint())
        CruisePlanRunner.observeCheckpoint(sparse,frame(emptyList(),listOf(save),12437,5))
        sparse.put("outroSent",true).put("lastInput",JSONObject().put("pid",7).put("at",12593)
            .put("delivered",true).put("purpose","battle_outro"))
        assertTrue(CruisePlanRunner.navigationBattleReady(sparse,live(14054,true)))
        assertFalse(CruisePlanRunner.navigationBattleReady(sparse,live(130000,true)))
        s.put("checkpoint",live(4000).checkpoint())
        val empty=frame(emptyList(),listOf(save),4200,5)
        CruisePlanRunner.observeCheckpoint(s,empty)
        CruisePlanRunner.observeCheckpoint(s,empty.copy(elapsed=4300,generation=6))
        val loss=live(4500,true)
        assertFalse(CruisePlanRunner.navigationBattleReady(s,loss))
        s.put("outroSent",true).put("lastInput",JSONObject().put("pid",7).put("at",4350)
            .put("delivered",true).put("purpose","battle_outro"))
        assertFalse(CruisePlanRunner.navigationBattleReady(s,live(4600)))
        assertFalse(CruisePlanRunner.navigationBattleReady(s,live(130000,true)))
        assertTrue(CruisePlanRunner.navigationBattleReady(s,loss))
        val battle=loss.raw.getJSONObject("battle")
        battle.put("controllerId",38)
        assertFalse(CruisePlanRunner.navigationBattleReady(s,loss))
        battle.put("controllerId",37).put("round",3)
        assertFalse(CruisePlanRunner.navigationBattleReady(s,loss))
        battle.put("round",2)
        loss.raw.put("lastUserInput",JSONObject().put("at",4420))
        assertFalse(CruisePlanRunner.navigationBattleReady(s,loss))
        loss.raw.remove("lastUserInput")
        CruisePlanRunner.observeCheckpoint(s,loss)
        assertNull(CruisePlanRunner.next(s,loss,4510))
        assertTrue(s.has("battleRetry"))
        assertFalse(s.has("failedMirror"))
    }
}
