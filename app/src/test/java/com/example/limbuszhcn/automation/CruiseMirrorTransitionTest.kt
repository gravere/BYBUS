package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseMirrorTransitionTest {
    private val plan=CruisePlanSettings(mirror=true,mirrorRuns=0,saveRewards=false,endFloor=3).plan()
    private fun state()=JSONObject().put("status","running").put("planStep",0).put("plan",plan.json())
        .put("mirrorFloor",2).put("mirrorFloors",5).put("completedInStep",4)
    private fun model(type:String)=JSONObject().put("type",type)
    private fun frame(vararg rows:JSONObject)=CruiseFrame(71,5,3500,1200,800,listOf(
        CruiseControl(20,"[Canvas]MirrorDungeonPanels/BattleResultPanel_renewal/[Rect]Right/Button_OK",emptyList(),100.0,100.0),
        CruiseControl(21,"settings",emptyList(),150.0,120.0),
        CruiseControl(22,"selection",emptyList(),180.0,130.0)),"mirror",JSONObject().put("models",JSONArray(rows.toList())))
    private fun ticket()=JSONObject().put("pid",71).put("at",1000).put("generation",2)
        .put("freeStage",2060304).put("delivered",true).put("originFloor",2).put("dungeon",8)

    @Test fun earlyExitDismissesOnlyTheConfirmedResultAboveThePicker() {
        fun next(pid:Int=71,ended:Boolean=true,button:Int=20,victory:Boolean=false):Int? {
            val s=state().put("mirrorEarlyExit",JSONObject().put("pid",pid).put("at",500).put("clearedFloor",2))
            val f=frame(model("Cruise.MirrorSave").put("ended",ended),
                model("MainUI.BattleResultUIPanel").put("defeat",!victory).put("victory",victory).put("confirm",button),
                model("MirrorDungeonSelectThemeUIPanel").put("settings",21))
            val action=CruiseMirror.next(s,f,plan.steps.single(),3500)
            assertEquals(4,s.optInt("completedInStep"))
            assertFalse(s.has("mirrorRewardTx"))
            return action?.control?.id
        }
        assertEquals(20,next())
        assertNull(next(72))
        assertNull(next(ended=false))
        assertNull(next(button=21))
        assertNull(next(victory=true))
    }

    @Test fun onlyAnAdvancedLivePickerRetiresTheDeliveredEntry() {
        fun accepted(tx:JSONObject,cleared:Int=2):Boolean {
            val s=state().put("expectedBattleEntry",tx)
            val f=frame(model("Dungeon.Mirror.MirrorDungeonUIManager").put("floor",3).put("clearedFloor",cleared)
                .put("running",true).put("dungeon",8),model("MirrorDungeonSelectThemeUIPanel"),
                model("MirrorDungeonSelectThemeItemUI").put("theme",1001).put("select",22))
            val result=CruiseMirrorEntry.atNextTheme(s,f,tx)
            assertEquals(!result,s.has("expectedBattleEntry"))
            assertEquals(4,s.optInt("completedInStep"))
            return result
        }
        assertTrue(accepted(ticket()))
        assertFalse(accepted(ticket(),1))
        assertFalse(accepted(ticket().put("delivered",false)))
        assertFalse(accepted(ticket().put("generation",5)))
        assertFalse(accepted(ticket().put("dungeon",9)))
        assertFalse(accepted(ticket().put("pid",72)))
    }

    @Test fun loadingControllerWaitsOnlyForInitialEmptySample() {
        val s=state().put("expectedBattleEntry",ticket())
        val f=frame()
        val b=JSONObject().put("liveControllers",1).put("active",false).put("controllerId",0).put("slotCount",0)
        f.raw.put("battle",b)
        assertTrue(CruiseMirrorEntry.loadingController(s,f,3500))
        assertFalse(CruiseMirrorEntry.loadingController(s,f,32000))
        b.put("active",true).put("controllerId",1829816).put("slotCount",7)
        assertFalse(CruiseMirrorEntry.loadingController(s,f,5500))
        assertTrue(s.has("expectedBattleEntry"))
    }

    @Test fun endingUnlimitedRunsKeepsRoundCountAndNotificationUsesThisFloor() {
        val s=state()
        assertEquals(3 to 3,CruiseProgress.notificationProgress(s))
        assertEquals(3 to 1,CruiseProgress.notificationProgress(s.put("mirrorFloor",0)))
        assertEquals(3 to 0,CruiseProgress.notificationProgress(s.put("mirrorProgressStale",true)))
        CruisePlanRunner.stopRepeating(s,"本次已结束",true)
        val task=CruiseProgress.tasks(CruiseProgress.uiSnapshot(s)).single()
        assertTrue(task.detail,task.detail.contains("4 轮"))
    }
}
