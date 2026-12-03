package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class CruisePhoneFlowTest {
    @Test fun pausedDailyCanContinueItsObservedResultWithoutAcceptingAnotherBattleOrManualNavigation() {
        val plan=AutomationPlan(listOf(AutomationStep(AutomationJob.Experience,1)),AutomationBudget(3,0),"team")
        val state=JSONObject().put("plan",plan.json()).put("seenBattle",true).put("planStep",0)
            .put("checkpoint",JSONObject().put("pid",7).put("battle",81).put("lastInputAt",100))
        val confirm=CruiseControl(12,"BattleResultPanel/Button_OK",listOf("确认"),200.0,150.0)
        val result=JSONObject().put("type","MainUI.BattleResultUIPanel").put("victory",true).put("defeat",false).put("confirm",12)
        val raw=JSONObject().put("models",JSONArray().put(result)).put("battle",JSONObject().put("active",false))
            .put("lastUserInput",JSONObject().put("at",100))
        val frame=CruiseFrame(7,2,200,1000,500,listOf(confirm),"result",raw)
        assertTrue(CruisePlanRunner.expectedBattleResult(state,frame))
        result.put("victory",false).put("defeat",true)
        assertTrue(CruisePlanRunner.expectedBattleResult(state,frame)) // daily() must still stop on defeat.
        result.put("defeat",false)
        assertFalse(CruisePlanRunner.expectedBattleResult(state,frame))
        result.put("victory",true)
        assertFalse(CruisePlanRunner.expectedBattleResult(state,frame.copy(pid=8)))
        assertFalse(CruisePlanRunner.expectedBattleResult(state,frame.copy(controls=emptyList())))
        raw.getJSONObject("lastUserInput").put("at",101)
        assertFalse(CruisePlanRunner.expectedBattleResult(state,frame))
        raw.getJSONObject("lastUserInput").put("at",100)
        raw.getJSONObject("battle").put("active",true)
        assertFalse(CruisePlanRunner.expectedBattleResult(state,frame))
        raw.getJSONObject("battle").put("active",false)
        state.put("seenBattle",false)
        assertFalse(CruisePlanRunner.expectedBattleResult(state,frame))
    }
    @Test fun windowHeartbeatUsesTheRealStoreAndIsOptionalBeforeGameLaunch() {
        val directory=Files.createTempDirectory("cruise-window").toFile()
        try {
            val store=AutomationStore(directory)
            assertFalse(CruiseProgress.showOverlay(store.read("window.json"),200))
            store.write("window.json",JSONObject().put("schema",1).put("focused",true).put("observedElapsed",100))
            assertTrue(CruiseProgress.showOverlay(store.read("window.json"),200))
        }finally{directory.deleteRecursively()}
    }
    @Test fun dailyChoosesLatestUnlockedIndependentlyWithoutFallingBackToAnOlderVisibleButton() {
        fun item(type:String,stage:Int,open:Boolean=true,skip:Boolean=false)=JSONObject()
            .put("type",type).put("stage",stage).put("unlocked",open).put("skip",skip)
        val exp="MainUI.ExpDungeonItem";val thread="MainUI.ThreadDungeonSelectStageButton"
        val list=JSONArray().put(item(exp,15).put("enter",12)).put(item(exp,16)).put(item(exp,17,false))
            .put(item(thread,3)).put(item(thread,4)).put(item(thread,5,false)).put(item(thread,6,true,true))
        val frame=CruiseFrame(7,1,100,1000,500,emptyList(),"daily",JSONObject().put("models",list))
        assertEquals(16,CruisePlanRunner.latestDailyStage(frame,true)?.getInt("stage"))
        assertEquals(4,CruisePlanRunner.latestDailyStage(frame,false)?.getInt("stage"))
        list.put(item(exp,18))
        assertEquals(18,CruisePlanRunner.latestDailyStage(frame,true)?.getInt("stage"))
    }
    @Test fun overlayOnlyFollowsFreshForegroundGameAndNotItsBackgroundPresentation() {
        val frame=JSONObject().put("schema",1).put("observedElapsed",100).put("focused",true)
        assertTrue(CruiseProgress.showOverlay(frame,200))
        assertTrue(CruiseProgress.showOverlay(frame,3000))
        assertFalse(CruiseProgress.showOverlay(frame,10101))
        frame.put("status","waiting_for_capture")
        assertTrue(CruiseProgress.showOverlay(frame,200)) // Render pauses must not blink the bar.
        frame.put("focused",false).put("privateDisplay",true)
        assertFalse(CruiseProgress.showOverlay(frame,200))
        frame.put("observedElapsed",500)
        assertFalse(CruiseProgress.showOverlay(frame,200))
        assertFalse(CruiseProgress.showOverlay(null,200))
    }
    @Test fun overlayDocksToAllFourEdgesAcrossPhoneAndTabletSizes() {
        for((w,h) in listOf(360 to 800,800 to 360,1600 to 2560,2560 to 1600)) {
            assertEquals("left",CruiseOverlayPlacement.edge(0,h/3,120,100,w,h,10))
            assertEquals("right",CruiseOverlayPlacement.edge(w-120,h/3,120,100,w,h,10))
            assertEquals("top",CruiseOverlayPlacement.edge(w/3,0,120,100,w,h,10))
            assertEquals("bottom",CruiseOverlayPlacement.edge(w/3,h-100,120,100,w,h,10))
            assertEquals("auto",CruiseOverlayPlacement.edge(w/3,h/3,120,100,w,h,10))
            assertTrue(CruiseOverlayPlacement.horizontal("top",w,h))
            assertTrue(CruiseOverlayPlacement.horizontal("bottom",w,h))
            assertFalse(CruiseOverlayPlacement.horizontal("left",w,h))
            assertFalse(CruiseOverlayPlacement.horizontal("right",w,h))
        }
    }
    @Test fun handoffOnlyRetriesAnExplicitNeverAttemptedEpochRejection() {
        val pending=JSONObject().put("id","a").put("pid",7).put("createdAt",100).put("purpose","plan_daily_entry")
        val task=JSONObject().put("pending",pending)
        val frame=CruiseFrame(7,1,100,1000,500,emptyList(),"daily",JSONObject())
        val receipt=JSONObject().put("id","a").put("reason","display_changed").put("delivered",false).put("attempted",false)
        assertTrue(CruiseReceipts.retryHandoff(task,frame,receipt,200))
        receipt.put("attempted",true)
        assertFalse(CruiseReceipts.retryHandoff(task,frame,receipt,200))
        receipt.remove("attempted")
        assertFalse(CruiseReceipts.retryHandoff(task,frame,receipt,200))
        receipt.put("attempted",false)
        frame.raw.put("lastUserInput",JSONObject().put("at",150))
        assertFalse(CruiseReceipts.retryHandoff(task,frame,receipt,200))
    }
    private fun code(identity:Int=10101)=FormationCode.write(Formation("bitset-553",(1..12).map {
        FormationMember(it,if(it==1)identity else 10000+it*100+1,if(it<=6)it else 0,List(5){0})
    }))
    @Test fun syncPreservesStrategyAndProfileIdentityWithoutDuplicates() {
        val directory=Files.createTempDirectory("cruise-sync").toFile()
        try {
            val store=AutomationStore(directory)
            fun rows(code:String)=JSONArray().put(JSONObject().put("id",0).put("code",code).put("name","流血"))
            assertEquals(1,store.syncGameTeams(rows(code()),1))
            val first=store.profiles().single()
            store.update(first.id,first.name,first.configuration,CruisePlanSettings(daily=true))
            assertEquals(1,store.syncGameTeams(rows(code(10102)),2))
            val next=store.profiles().single()
            assertEquals(first.id,next.id);assertEquals("流血",next.name)
            assertTrue(next.configuration.getJSONObject("_bybus_team_plan").has("strategy"))
            assertEquals(code(10102),next.configuration.getString("team_code"))
            assertThrows(IllegalArgumentException::class.java){store.syncGameTeams(JSONArray().put(JSONObject().put("id",90).put("code",code())))}
            assertEquals(next.id,store.profiles().single().id)
        } finally {directory.deleteRecursively()}
    }
    @Test fun quickDailyPreparesOnlyMissingModulesAndHasNoLunacyBudget() {
        val plan=quickCruisePlan("每日").plan("team")
        assertEquals(AutomationJob.MakeModules,plan.steps.first().job)
        assertTrue(plan.steps.first().options.optInt("targetStock")>0)
        assertFalse(plan.steps.any{it.job==AutomationJob.RefillEnergy})
    }
    @Test fun titleStartsOnceAndNeverSelectsAnAccount() {
        val trigger=CruiseControl(12,"[Script]LoginSceneManager/[Canvas]/Start",emptyList(),100.0,100.0,"login_start")
        val frame=CruiseFrame(7,1,100,1000,500,listOf(trigger),"title",JSONObject())
        val task=JSONObject()
        assertEquals("plan_login",CruiseLogin.next(task,frame,100)?.purpose)
        assertNull(CruiseLogin.next(task,frame,200))
        val choice=frame.copy(controls=listOf(trigger.copy(role="",path="TitleLogin/Google")))
        val unauthenticated=JSONObject()
        assertNull(CruiseLogin.next(unauthenticated,choice,100))
        assertEquals("等待登录完成",unauthenticated.getString("label"))
        assertFalse(unauthenticated.has("loginSentAt"))
        assertTrue(CruiseLogin.present(frame))
        assertFalse(CruisePlanRunner.ready(frame))
    }
    @Test fun dailyUsesBoundModulePriceInsteadOfRawStageEnergy() {
        val formation=JSONObject().put("stage",16).put("cost",60).put("usesModules",false).put("dailyKind","exp")
        val item=JSONObject().put("type","MainUI.ExpDungeonItem").put("stage",16).put("cost",3)
            .put("unitCost",3).put("usesModules",true).put("count",1).put("unlocked",true)
        fun frame()=CruiseFrame(7,1,100,1000,500,emptyList(),"formation",JSONObject().put("models",JSONArray().put(item)))
        assertTrue(CruisePlanRunner.dailyCostMatches(formation,frame(),16,3,true))
        assertFalse(CruisePlanRunner.dailyCostMatches(formation,frame(),15,3,true))
        assertFalse(CruisePlanRunner.dailyCostMatches(formation,frame(),16,3,false))
        item.put("count",2)
        assertFalse(CruisePlanRunner.dailyCostMatches(formation,frame(),16,3,true))
        item.put("count",1).put("usesModules",false)
        assertFalse(CruisePlanRunner.dailyCostMatches(formation,frame(),16,3,true))
    }
    @Test fun rejectedTitleTouchCanResumeWithoutWaitingForAnUnsentLogin() {
        val state=JSONObject().put("loginSentAt",100).put("pending",JSONObject().put("id","a").put("purpose","plan_login"))
        CruiseReceipts.settle(state,JSONObject().put("id","a").put("attempted",false).put("delivered",false))
        assertFalse(state.has("loginSentAt"))
    }
    @Test fun syncedTeamNeverPastesOverAnotherSavedFormation() {
        val target=CruiseControl(12,"Formation/TeamToggle",emptyList(),100.0,100.0)
        val slot=JSONObject().put("type","MainUI.FormationUIDeckToggle").put("index",1).put("selected",false).put("select",12)
        val frame=CruiseFrame(7,1,100,1000,500,listOf(target),"formation",JSONObject().put("models",JSONArray().put(slot)))
        val task=JSONObject().put("teamSnapshot",JSONObject().put("_gameFormationId",1).put("team_code",code()))
        assertEquals(target,CruiseTeamApply.next(task,frame,JSONObject(),100)?.control)
        slot.put("selected",true)
        assertNull(CruiseTeamApply.next(task,frame,JSONObject(),200))
        assertNotEquals("paused",task.optString("status"))
        assertNull(CruiseTeamApply.next(task,frame.copy(generation=2,elapsed=2000),JSONObject(),2000))
        assertEquals("paused",task.getString("status"))
        assertFalse(task.has("appliedTeamCode"))
    }
}
