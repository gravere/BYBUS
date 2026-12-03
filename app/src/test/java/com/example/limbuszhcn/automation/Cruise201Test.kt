package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Cruise201Test {
    private fun state(job:AutomationJob=AutomationJob.Mirror)=JSONObject().put("schema",1).put("id","run")
        .put("status","paused").put("hostSession","host").put("startedAt",1000).put("startedElapsed",1000)
        .put("planStep",0).put("plan",AutomationPlan(listOf(AutomationStep(job,1)),AutomationBudget(20,0)).json())
    private fun frame(vararg models:JSONObject,controls:List<CruiseControl> = emptyList(),at:Long=5000)=
        CruiseFrame(12,4,at,1200,800,controls,"formation",JSONObject().put("models",JSONArray(models)))
    @Test fun sameMirrorFormationResumesInPlaceWithoutBacktracking() {
        val s=state();val panel=JSONObject().put("type","MainUI.FormationUIPanel").put("battle",true).put("mirrorFormation",true)
        val f=frame(panel,controls=listOf(CruiseControl(1,"Formation/[Button]Back",emptyList(),100.0,100.0)))
        assertTrue(CruiseResume.begin(s,f,null,5000));assertNull(CruiseResume.next(s,f,5000))
        assertNull(CruiseResume.next(s,f.copy(elapsed=6500),6500))
        assertEquals("running",s.getString("status"));assertFalse(s.has("resumeNavigation"))
    }
    @Test fun liveDailySelectionCanResumeButDifferentBatchCannot() {
        val step=AutomationStep(AutomationJob.Experience,3,JSONObject().put("stageNumber",8).put("continuous",true).put("batchCount",3))
        val s=state(AutomationJob.Experience)
        val panel=JSONObject().put("battle",true).put("stage",108).put("dailyKind","exp")
        val stage=JSONObject().put("type","MainUI.ExpDungeonItem").put("stage",108).put("numberText","8")
            .put("unlocked",true).put("count",3).put("minCount",1).put("maxCount",10).put("cost",6).put("unitCost",2).put("usesModules",true)
        val f=frame(stage)
        assertTrue(CruiseDaily.resumeEntry(s,f,panel,step,5000));assertEquals(3,s.getInt("selectedBatch"))
        stage.put("count",10);assertFalse(CruiseDaily.resumeEntry(s,f,panel,step,5500))
        stage.put("count",3);panel.put("stage",109);assertFalse(CruiseDaily.resumeEntry(s,f,panel,step,6000))
    }
    @Test fun freshObservationWithSameGenerationDoesNotWaitForeverForTeam() {
        val s=state().put("status","running").put("teamSnapshot",JSONObject().put("_gameFormationId",5).put("profileId","p"))
        val m=JSONObject().put("type","MainUI.FormationUIPanel").put("instance",6).put("formationId",1)
        val slot=JSONObject().put("type","MainUI.FormationUIDeckToggle").put("formationId",5).put("selected",false).put("select",50)
        val f=frame(m,slot,controls=listOf(CruiseControl(50,"Formation/Slot5",emptyList(),100.0,100.0)))
        assertNotNull(CruiseTeamApply.next(s,f,m,5000))
        assertNull(CruiseTeamApply.next(s,f.copy(elapsed=126000),m,126000))
        assertEquals("paused",s.getString("status"));assertTrue(s.getString("label").contains("尚未切到"))
    }
    @Test fun authoritativeFormationIdWorksWhenSelectedToggleIsOutsideViewport() {
        val members=(1..12).map{FormationMember(it,10000+it*100+1,if(it<=6)it else 0,List(5){0})}
        val team=JSONObject().put("_gameFormationId",6).put("team_code",FormationCode.write(Formation("bitset-553",members)))
        val actual=members.map{JSONObject().put("type","MainUI.FormationPersonalityUI").put("hasData",true).put("identity",it.identity)}
        val panel=JSONObject().put("type","MainUI.FormationUIPanel").put("formationId",6)
        val s=state().put("teamSnapshot",team);val f=frame(*(actual+panel).toTypedArray())
        assertTrue(CruiseTeamApply.matches(s,f));panel.put("formationId",7);assertFalse(CruiseTeamApply.matches(s,f))
    }
    @Test fun historyKeepsSubtasksUnderOneRunAndIncludesPendingSteps() {
        val s=state().put("status","running").put("startedAt",System.currentTimeMillis()-1000)
            .put("plan",AutomationPlan(listOf(AutomationStep(AutomationJob.Experience,2),AutomationStep(AutomationJob.Thread,3)),AutomationBudget(20,0)).json())
        val now=System.currentTimeMillis();CruiseHistory.track(null,s,now)
        val source=CruiseHistory.update(null,s,now)!!
        val runs=CruiseHistory.runs(CruiseHistory.today(source,now))
        assertEquals(1,runs.size);assertEquals(2,runs.single().steps.size)
        assertEquals("pending",runs.single().steps.last().status);assertEquals(1,runs.single().number)
    }
    @Test fun timingFreezesOnPauseAndDoesNotCountAnAppRestartGap() {
        val a=state().put("status","running");CruiseHistory.track(null,a,1000)
        val b=JSONObject(a.toString()).put("status","paused");CruiseHistory.track(a,b,4000)
        assertEquals(3000,b.getLong("runElapsedMs"));assertFalse(b.getBoolean("runTimed"))
        val c=JSONObject(b.toString()).put("status","running");CruiseHistory.track(b,c,7000)
        val d=JSONObject(c.toString()).put("hostSession","new").put("status","paused");CruiseHistory.track(c,d,60_000)
        assertEquals(3000,d.getLong("runElapsedMs"))
    }
    @Test fun legacyTimingIsUnknownAndStockIsNotAnIterationTarget() {
        val old=state().put("status","paused")
        val current=JSONObject(old.toString());CruiseHistory.track(old,current,4000)
        assertEquals(-1,current.getLong("runElapsedMs"));assertFalse(current.getBoolean("runTimed"))
        current.put("plan",AutomationPlan(listOf(AutomationStep(AutomationJob.MakeModules,54,JSONObject().put("targetStock",54))),AutomationBudget(54,0)).json())
        CruiseHistory.result(current,0,1,true,now=4000)
        val entry=CruiseHistory.project(current,4000).single()
        assertEquals(1,entry.getInt("target"));assertEquals(1,entry.getInt("completed"))
    }
    @Test fun themeCodeRoundtripKeepsFloorChoices() {
        val strategy=MirrorStrategy(floorThemes=mapOf("hard:1" to listOf(1002,1003)))
        val exported=CruiseThemeExport.build("卡包",strategy,false)
        val imported=AalcImport(JSONObject()).read(CruiseShareCode.encode(exported.text).toByteArray())
        assertEquals(AalcImportKind.ThemeWeights,imported.kind)
        assertEquals(strategy.floorThemes,MirrorThemeImport.apply(MirrorStrategy(),imported.data).floorThemes)
    }
    @Test fun emptyLoginSaveDoesNotSkipExistingExplorationCheck() {
        val s=state().put("status","running").put("plan",AutomationPlan(listOf(AutomationStep(AutomationJob.Mirror,1,
            JSONObject().put("existingMirror","Discard"))),AutomationBudget(0,0)).json())
        val empty=JSONObject().put("type","Cruise.MirrorSave").put("running",false)
        CruiseExistingMirror.next(s,frame(empty),5000)
        assertFalse(s.optBoolean("existingMirrorChecked"))
        val entrance=JSONObject().put("type","MainUI.MirrorDungeonEntranceScrollUIPanel").put("running",false)
        CruiseExistingMirror.next(s,frame(empty,entrance,at=6000),6000)
        assertTrue(s.getBoolean("existingMirrorChecked"))
    }
    @Test fun existingShopExplorationUsesItsSettingsWithoutBuying() {
        val s=state().put("status","running").put("plan",AutomationPlan(listOf(AutomationStep(AutomationJob.Mirror,1,
            JSONObject().put("existingMirror","Discard"))),AutomationBudget(0,0)).json())
        val save=JSONObject().put("type","Cruise.MirrorSave").put("running",true).put("hard",true)
        val menu=CruiseControl(19,"[Script]FixedUICanvas/[Button]DungeonSetting",emptyList(),100.0,100.0)
        assertEquals(menu,CruiseExistingMirror.next(s,frame(save,controls=listOf(menu)),5000)?.control)
        assertFalse(s.has("shopTransaction"))
    }
    @Test fun abandonedExplorationAcknowledgesDefeatWithoutClaimingRewards() {
        val s=state().put("status","running").put("plan",AutomationPlan(listOf(AutomationStep(AutomationJob.Mirror,1,
            JSONObject().put("existingMirror","Discard"))),AutomationBudget(0,0)).json())
        val save=JSONObject().put("type","Cruise.MirrorSave").put("running",true).put("hard",true).put("ended",true)
        val result=JSONObject().put("type","MainUI.BattleResultUIPanel").put("defeat",true).put("victory",false).put("confirm",20)
        val confirm=CruiseControl(20,"[Canvas]MirrorDungeonPanels/BattleResultPanel_renewal/[Rect]Right/Button_OK",emptyList(),100.0,100.0)
        assertEquals(confirm,CruiseExistingMirror.next(s,frame(save,result,controls=listOf(confirm)),5000)?.control)
        assertEquals("ending",s.getJSONObject("existingMirrorTx").getString("phase"))
        assertFalse(s.optBoolean("existingMirrorChecked"));assertFalse(s.has("mirrorRewardTx"))
    }
    @Test fun explorationEndingDoesNotClickCoveredShopMenu() {
        val s=state().put("status","running").put("plan",AutomationPlan(listOf(AutomationStep(AutomationJob.Mirror,1,
            JSONObject().put("existingMirror","Discard"))),AutomationBudget(0,0)).json())
        val save=JSONObject().put("type","Cruise.MirrorSave").put("running",true).put("hard",true).put("ended",true)
        val menu=CruiseControl(19,"[Script]FixedUICanvas/[Button]DungeonSetting",emptyList(),100.0,100.0)
        val f=frame(save,controls=listOf(menu))
        s.put("existingMirrorTx",JSONObject().put("pid",f.pid).put("mode","Discard").put("hard",true).put("phase","ending"))
        assertNull(CruiseExistingMirror.next(s,f,5000));assertEquals("running",s.getString("status"))
        assertFalse(s.has("planNavigation"))
    }
    @Test fun unrelatedDefeatCannotConfirmExistingExploration() {
        val s=state().put("status","running").put("plan",AutomationPlan(listOf(AutomationStep(AutomationJob.Mirror,1,
            JSONObject().put("existingMirror","Discard"))),AutomationBudget(0,0)).json())
        val save=JSONObject().put("type","Cruise.MirrorSave").put("running",true).put("hard",true).put("ended",true)
        val result=JSONObject().put("type","MainUI.BattleResultUIPanel").put("defeat",true).put("confirm",20)
        val other=CruiseControl(20,"Daily/BattleResultPanel/Button_OK",emptyList(),100.0,100.0)
        assertNull(CruiseExistingMirror.next(s,frame(save,result,controls=listOf(other)),5000))
        assertFalse(s.optBoolean("existingMirrorChecked"))
    }
    @Test fun discardUsesCancelNotReturnToListOrReceive() {
        val s=state().put("status","running").put("plan",AutomationPlan(listOf(AutomationStep(AutomationJob.Mirror,1,
            JSONObject().put("existingMirror","Discard"))),AutomationBudget(0,0)).json())
        val reward=JSONObject().put("type","MainUI.MirrorDungeonRewardPopup_Season4").put("instance",-45876)
            .put("hard",true).put("close",1).put("cancel",2).put("confirm",3)
        val money=JSONObject().put("type","Cruise.UserResources").put("modules",62)
        val controls=(1..3).map{CruiseControl(it,"Reward/Button$it",emptyList(),100.0,100.0)}
        assertEquals(2,CruiseExistingMirror.next(s,frame(reward,money,controls=controls),5000)?.control?.id)
        assertEquals("discardReview",s.getJSONObject("existingMirrorTx").getString("phase"))
        assertFalse(s.has("mirrorRewardTx"))
    }
    @Test fun missingDiscardDoesNotFallBackToClosingRewardPanel() {
        val s=state().put("status","running").put("plan",AutomationPlan(listOf(AutomationStep(AutomationJob.Mirror,1,
            JSONObject().put("existingMirror","Discard"))),AutomationBudget(0,0)).json())
        val reward=JSONObject().put("type","MainUI.MirrorDungeonRewardPopup_Season4").put("hard",true).put("close",1)
        val money=JSONObject().put("type","Cruise.UserResources").put("modules",62)
        assertNull(CruiseExistingMirror.next(s,frame(reward,money,controls=listOf(
            CruiseControl(1,"Reward/ReturnToList",emptyList(),100.0,100.0))),5000))
        assertFalse(s.has("planNavigation"))
    }
    @Test fun discardConfirmationRequiresSameRewardOwner() {
        val s=state().put("status","running").put("plan",AutomationPlan(listOf(AutomationStep(AutomationJob.Mirror,1,
            JSONObject().put("existingMirror","Discard"))),AutomationBudget(0,0)).json())
            .put("existingMirrorTx",JSONObject().put("pid",12).put("mode","Discard").put("phase","discardReview")
                .put("rewardOwner",-45876).put("modulesBefore",62))
        val save=JSONObject().put("type","Cruise.MirrorSave").put("running",true).put("hard",true).put("ended",true)
        val popup=JSONObject().put("type","MainUI.TextOkUIPopup").put("confirmationOwner",-123).put("receive",2)
        val control=CruiseControl(2,"Popup/Confirm",emptyList(),100.0,100.0)
        assertNull(CruiseExistingMirror.next(s,frame(save,popup,controls=listOf(control)),5000))
        popup.put("confirmationOwner",-45876)
        assertEquals(control,CruiseExistingMirror.next(s,frame(save,popup,controls=listOf(control),at=6000),6000)?.control)
        assertEquals("discardSent",s.getJSONObject("existingMirrorTx").getString("phase"))
    }
}
