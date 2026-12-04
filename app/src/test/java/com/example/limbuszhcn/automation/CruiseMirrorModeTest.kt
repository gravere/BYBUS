package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseMirrorModeTest {
    private val root="[Canvas]RatioMainUI/[Rect]PanelRoot/[UIPanel]MirrorDungeonEntranceScrollUIPanel(Clone)/"
    private val popup=root+"[Rect]CheckPopup/PanelGroup/PopupBase/Container/[Script]ReEntryPanel/"
    private val toggle=CruiseControl(1,root+"Image_info_back_left_up (3)/[Button]InfinityFloorMode",emptyList(),900.0,450.0)
    private val enter=toggle.copy(id=2,path=root+"button_enter")
    private val resume=toggle.copy(id=3,path=popup+"[Button]ConfirmReEnter")
    private val cancel=toggle.copy(id=4,path=popup+"[Button]CancelReEnter")
    private fun plan(end:Int=15)=CruisePlanSettings(mirror=true,hard=true,endFloor=end,saveRewards=false).plan()
    private fun state(end:Int=15)=JSONObject().put("status","running").put("planStep",0).put("plan",plan(end).json())
    private fun entrance(running:Boolean=true,on:Boolean=false)=JSONObject()
        .put("type","MainUI.MirrorDungeonEntranceScrollUIPanel").put("running",running)
        .put("hard",false).put("cleared",false).put("ended",false).put("theme",0)
        .put("floor",0).put("clearedFloor",-1).put("floors",5)
        .put("infinity",false).put("infinityMode",on).put("infinityToggle",1).put("enter",2)
    private fun frame(panel:JSONObject,prompt:Boolean=false)=CruiseFrame(71,2,3000,1200,800,
        if(prompt)listOf(toggle,enter,resume,cancel)else listOf(toggle,enter),"entrance",
        JSONObject().put("models",JSONArray().put(panel)))

    @Test fun savedPreparationEnablesParallelModeBeforeReentry() {
        val s=state();val panel=entrance()
        assertEquals(1,CruiseMirror.next(s,frame(panel),plan().steps.single(),3000)?.control?.id)
        assertEquals("开启平行叠加",s.optString("label"))
        assertNull(CruiseMirror.next(s,frame(panel).copy(generation=3,elapsed=4000),plan().steps.single(),4000))
        panel.put("infinityMode",true)
        assertEquals(2,CruiseMirror.next(s,frame(panel),plan().steps.single(),5000)?.control?.id)
    }
    @Test fun resumedPopupClosesBeforeSwitchAndDoesNotAbandonTheExploration() {
        val s=state();val panel=entrance().put("resumeConfirm",3).put("resumeCancel",4)
        assertEquals(4,CruiseMirror.next(s,frame(panel,true),plan().steps.single(),3000)?.control?.id)
        panel.remove("resumeConfirm");panel.remove("resumeCancel")
        assertEquals(1,CruiseMirror.next(s,frame(panel),plan().steps.single(),4000)?.control?.id)
        panel.put("infinityMode",true).put("resumeConfirm",3).put("resumeCancel",4)
        assertEquals(3,CruiseMirror.next(s,frame(panel,true),plan().steps.single(),5000)?.control?.id)
        assertEquals("running",s.optString("status"))
        assertFalse(s.has("mirrorRewardTx"))
    }
    @Test fun missingModeOrCancelNeverClicksThroughThePrompt() {
        for(missingMode in listOf(true,false)) {
            val panel=entrance().put("resumeConfirm",3)
            if(missingMode)panel.remove("infinityMode")
            assertNull(CruiseMirror.next(state(),frame(panel,true),plan().steps.single(),3000))
        }
    }
    @Test fun activeHardRunAlsoRepairsModeBeforeReturning() {
        val panel=entrance().put("hard",true).put("theme",1002).put("floor",3).put("clearedFloor",2)
        assertEquals(1,CruiseMirror.next(state(),frame(panel),plan().steps.single(),3000)?.control?.id)
    }
    @Test fun extendedSaveResumesWhenEntranceSwitchIsOffOrUnavailable() {
        for(boundary in listOf(5,10))for(prompt in listOf(false,true))for(missingMode in listOf(false,true)) {
            val s=state()
            val panel=entrance().put("hard",true).put("hardOnly",false).put("infinity",true)
                .put("theme",1116).put("floor",boundary-1).put("clearedFloor",boundary-1)
                .put("floors",boundary+5)
            if(missingMode)panel.remove("infinityMode")
            if(prompt)panel.put("resumeConfirm",3).put("resumeCancel",4)
            val f=frame(panel,prompt).let{it.copy(controls=it.controls.filter{c->c.id!=toggle.id})}
            assertEquals(if(prompt)3 else 2,CruiseMirror.next(s,f,plan().steps.single(),3000)?.control?.id)
            assertEquals("running",s.optString("status"))
            assertFalse(s.has("mirrorRewardTx"))
        }
    }
    @Test fun inactiveSaveStillUsesEntrancePreference() {
        val panel=entrance(false).put("hard",true).put("infinity",true)
        assertEquals(1,CruiseMirror.next(state(),frame(panel),plan().steps.single(),3000)?.control?.id)
    }
    @Test fun freshAndRepeatedFiveFloorPlansDisableModeButFifteenNeverDoes() {
        for(running in listOf(false,true)) {
            val panel=entrance(running,true)
            assertEquals(1,CruiseMirror.next(state(5),frame(panel),plan(5).steps.single(),3000)?.control?.id)
            assertEquals(2,CruiseMirror.next(state(),frame(panel),plan().steps.single(),3000)?.control?.id)
        }
    }
    @Test fun incompatibleExistingDifficultyIsStillNotChanged() {
        val s=state();val panel=entrance().put("theme",1002).put("floor",2).put("clearedFloor",1)
        assertNull(CruiseMirror.next(s,frame(panel),plan().steps.single(),3000))
        assertEquals("paused",s.optString("status"))
    }
    @Test fun extendedRunKeepsSelectingGiftsAtFiveAndTenFloorBoundaries() {
        for(boundary in listOf(5,10)) {
            val s=state()
            val model=entrance(true,true).put("type","Dungeon.Mirror.MirrorDungeonUIManager")
                .put("hard",true).put("hardOnly",false).put("infinity",true)
                .put("theme",1116).put("floor",boundary-1).put("clearedFloor",boundary-1)
                .put("floors",boundary+5)
            val gift=toggle.copy(id=11,path="[Canvas]MirrorDungeonPanels/SelectEgoGiftPanel_CoinLocker/SelectEgoItem_CoinLocker")
            val raw=JSONObject().put("models",JSONArray().put(model)
                .put(JSONObject().put("type","MainUI.SelectEgoGiftPanel").put("maximum",1).put("selectedCount",0))
                .put(JSONObject().put("type","MainUI.SelectEgoGiftScrollViewItem").put("gift",9068)
                    .put("selected",false).put("select",11)))
            val f=frame(model).copy(controls=listOf(gift),raw=raw)
            assertEquals(11,CruiseMirror.next(s,f,plan().steps.single(),3000)?.control?.id)
            assertEquals("running",s.optString("status"))
            assertEquals("选择饰品",s.optString("label"))
        }
    }
    @Test fun extendedDifficultyStillRejectsNormalPlans() {
        val normal=CruisePlanSettings(mirror=true,hard=false,endFloor=5).plan()
        val s=JSONObject().put("status","running").put("planStep",0).put("plan",normal.json())
        val model=entrance(true,true).put("hard",true).put("hardOnly",false).put("infinity",true)
            .put("theme",1116).put("floor",5).put("clearedFloor",4).put("floors",10)
        assertNull(CruiseMirror.next(s,frame(model),normal.steps.single(),3000))
        assertEquals("paused",s.optString("status"))
        assertTrue(s.optString("label").contains("难度与计划不同"))
    }
    @Test fun plannedFifteenIsNotReportedAsFiveBeforeExtension() {
        val s=state()
        val model=entrance(true,true).put("type","Dungeon.Mirror.MirrorDungeonUIManager").put("hard",true).put("theme",1002)
        CruiseProgress.observe(s,frame(model))
        assertEquals(5,s.getInt("mirrorFloors"))
        assertEquals("镜像迷宫 · 第 1 层 / 目标 15 层",CruiseProgress.location(CruiseProgress.uiSnapshot(s)))
        model.put("floors",10).put("floor",5)
        CruiseProgress.observe(s,frame(model))
        assertEquals("镜像迷宫 · 第 6 层 / 目标 15 层",CruiseProgress.location(s))
    }
}
