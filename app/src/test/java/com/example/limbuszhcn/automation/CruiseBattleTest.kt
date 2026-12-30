package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseBattleTest {
    private fun frame(selected: Boolean, end: Boolean = true) = CruiseFrame(1, 1, 1000, 1200, 800,
        listOf(CruiseControl(1,"BattleUI/Win",emptyList(),100.0,100.0,"battle_winrate"),
            CruiseControl(2,"BattleUI/Start",emptyList(),200.0,100.0,"battle_start")),"battle",
        JSONObject().put("battle",JSONObject().put("supported",true).put("active",true)
            .put("selectedAll",selected).put("endEnabled",end)))
    private fun receipt(state: JSONObject, purpose: String) {
        state.put("pending",JSONObject().put("id","a").put("purpose",purpose).put("createdAt",1000))
        CruiseReceipts.settle(state,JSONObject().put("id","a").put("delivered",true))
    }
    @Test fun loadingFramesCannotStartAnActiveTaskBeforeControlsAreReady() {
        assertFalse(CruiseBattle.readyToBegin(frame(false).copy(controls=emptyList()),"winrate"))
        val loading=frame(false).copy(controls=listOf(CruiseControl(9,"BattleUI/[Button]Pause",emptyList(),1.0,1.0)))
        assertFalse(CruiseBattle.readyToBegin(loading,"winrate"))
        assertTrue(CruiseBattle.readyToBegin(frame(false),"winrate"))
    }
    @Test fun recognizedManualSetupCanExplainItsRequiredStepWithoutWaitingForBattle() {
        val setup=frame(false).copy(controls=listOf(CruiseControl(9,"Formation/[Button]StartBattle",emptyList(),1.0,1.0)),raw=JSONObject())
        assertTrue(CruiseBattle.readyToBegin(setup,"winrate"))
    }
    @Test fun deliveredSelectionWaitsForGameAndDoesNotCountAsSelectedSkills() {
        val state=JSONObject().put("status","running")
        receipt(state,"select")
        assertNull(CruiseBattle.next(state,frame(false),2000))
        assertEquals("start",CruiseBattle.next(state,frame(true),2500)?.purpose)
    }
    @Test fun startCannotRepeatUntilGameLeavesTheSelectedTurn() {
        val state=JSONObject().put("status","running")
        receipt(state,"start")
        assertNull(CruiseBattle.next(state,frame(true),2500))
        assertNull(CruiseBattle.next(state,frame(true),4000))
        assertNull(CruiseBattle.next(state,frame(false,false),5000))
        assertEquals("select",CruiseBattle.next(state,frame(false),6000)?.purpose)
        assertEquals(1,state.getInt("turns"))
    }
    @Test fun unconfirmedSelectionPausesInsteadOfRetryingBlindly() {
        val state=JSONObject().put("status","running")
        receipt(state,"select")
        assertNull(CruiseBattle.next(state,frame(false),8000))
        assertEquals("paused",state.getString("status"))
    }
    @Test fun hiddenOperationBarConfirmsTransitionEvenWhenGameRetainsSelectionFlags() {
        val state=JSONObject().put("status","running")
        receipt(state,"start")
        val animation=frame(true).copy(controls=listOf(CruiseControl(9,"BattleUI/[Button]Pause",emptyList(),1.0,1.0)))
        assertNull(CruiseBattle.next(state,animation,10000))
        assertEquals("running",state.getString("status"))
        assertEquals("ready",state.getString("battlePhase"))
        assertNull(CruiseBattle.next(state,animation,11000))
    }
    @Test fun existingMirrorSetupIsPreservedAndExplained() {
        val state=JSONObject().put("status","running")
        val page=frame(false).copy(controls=listOf(CruiseControl(1,"MirrorDungeon_SelectTheme_Panel/button",emptyList(),1.0,1.0)),raw=JSONObject())
        assertNull(CruiseBattle.next(state,page,1000))
        assertEquals("running",state.getString("status"))
        assertNull(CruiseBattle.next(state,page.copy(generation=2),2700))
        assertEquals("paused",state.getString("status"))
        assertTrue(state.getString("label").contains("主题卡包"))
        assertFalse(state.has("pending"))
    }
    @Test fun completedBattleAtMapFinishesWithoutClaimingOrStartingAnotherNode() {
        val state=JSONObject().put("status","recovering").put("turns",2)
        val map=frame(false).copy(controls=listOf(CruiseControl(9,
            "Map Canvas/MirrorDungeonFloorUI_ScrollRect/Map/MirrorDungeonNodeUI/[Button]Node",emptyList(),1.0,1.0)),raw=JSONObject())
        assertNull(CruiseBattle.next(state,map,10000))
        assertEquals("done",state.getString("status"))
        assertFalse(state.has("pending"))
        val unstarted=JSONObject().put("status","running").put("turns",0)
        assertNull(CruiseBattle.next(unstarted,map,10000))
        assertNull(CruiseBattle.next(unstarted,map.copy(generation=2),12000))
        assertEquals("paused",unstarted.getString("status"))
        assertTrue(unstarted.getString("label").contains("路线"))
    }
    @Test fun emptyTransitionCannotBeReportedAsCompletedBattle() {
        val state=JSONObject().put("status","running").put("turns",1)
        assertFalse(CruiseBattle.finishedAtMap(state,frame(false).copy(controls=emptyList(),raw=JSONObject())))
        assertEquals("running",state.getString("status"))
    }
    @Test fun mapToolbarAndInventoryCannotMasqueradeAsManualSetup() {
        val state=JSONObject().put("status","running").put("turns",2)
        val loading=frame(false).copy(controls=listOf(
            CruiseControl(7,"[Script]FixedUICanvas/Button_Formation",emptyList(),1.0,1.0),
            CruiseControl(8,"[Script]FixedUICanvas/EgoGiftInventoryPanel/EgoInventorySlotUI",emptyList(),1.0,1.0)
        ),raw=JSONObject())
        assertFalse(CruiseBattle.readyToBegin(loading,"winrate"))
        assertNull(CruiseBattle.next(state,loading,1000))
        assertEquals("running",state.getString("status"))
        val map=loading.copy(generation=2,controls=listOf(CruiseControl(9,
            "Map Canvas/MirrorDungeonFloorUI_ScrollRect/Map/MirrorDungeonNodeUI/[Button]Node",emptyList(),1.0,1.0)))
        assertNull(CruiseBattle.next(state,map,2000))
        assertEquals("done",state.getString("status"))
    }
    @Test fun aSinglePooledPanelFrameCannotPauseTheTaskWhileReturningToMap() {
        val state=JSONObject().put("status","running").put("turns",2)
        val loading=frame(false).copy(controls=listOf(CruiseControl(7,"EgoGiftCombineExplain/Button_ok",emptyList(),1.0,1.0)),raw=JSONObject())
        assertNull(CruiseBattle.next(state,loading,1000))
        assertNull(CruiseBattle.next(state,loading,3000)) // Same generation must not settle the page.
        assertEquals("running",state.getString("status"))
        val map=loading.copy(generation=2,controls=listOf(CruiseControl(9,
            "Map Canvas/MirrorDungeonFloorUI_ScrollRect/Map/MirrorDungeonNodeUI/[Button]Node",emptyList(),1.0,1.0)))
        assertNull(CruiseBattle.next(state,map,3200))
        assertEquals("done",state.getString("status"))
    }

    @Test fun combatOnlyAtFormationPageDoesNotPauseOrStartAPaidStage() {
        val step=AutomationStep(AutomationJob.Battle,1)
        val state=JSONObject().put("status","running").put("plan",AutomationPlan(listOf(step),AutomationBudget()).json())
        val screen=frame(false).copy(controls=emptyList(),raw=JSONObject().put("battle",JSONObject().put("active",false))
            .put("models",org.json.JSONArray().put(JSONObject().put("type","MainUI.FormationUIPanel").put("battle",false))))
        assertTrue(CruisePlanRunner.battleOnly(state))
        assertFalse(CruisePlanRunner.invalidPlan(state))
        assertTrue(step.cruiseSummary().contains("手动进关"))
        assertNull(CruiseBattle.next(state,screen,2000L))
        assertTrue(state.getString("label").contains("退出编队页"))
        assertNull(CruiseBattle.next(state,screen.copy(generation=200L,elapsed=18000L),18000L))
        assertEquals("running",state.getString("status"))
        val report=CruiseDiagnostics.snapshot(state,screen.raw,null,null,2000L).getJSONObject("task")
        assertTrue(report.getBoolean("battleOnly"))
        assertEquals("Battle",report.getString("job"))
        state.getJSONObject("plan").getJSONArray("steps").getJSONObject(0).put("job","unknown")
        assertTrue(CruisePlanRunner.invalidPlan(state))
        assertFalse(CruisePlanRunner.battleOnly(state))
    }
}
