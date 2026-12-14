package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseOverlayStateTest {
    private fun row(s:JSONObject)=CruiseProgress.tasks(CruiseProgress.uiSnapshot(s)).single()
    private fun battle()=AutomationPlan(listOf(AutomationStep(AutomationJob.Battle,1)),AutomationBudget()).json()

    @Test fun onlyAnActiveBattleAnimates() {
        val s=JSONObject().put("status","idle")
        assertTrue(CruiseProgress.tasks(s).isEmpty())
        for(plan in listOf(null,battle())) {
            s.put("plan",plan)
            for((phase,mark) in mapOf("running" to "current","waiting" to "waiting","paused" to "paused",
                "ended" to "ended","done" to "done")) {
                val task=row(s.put("status",phase))
                assertEquals(phase,mark,task.state)
                if(phase=="ended"||phase=="done")assertNotEquals("当前战斗",task.title)
            }
        }
    }
    @Test fun resultLeavesNavigatorArmedWithoutSpinningOrClaimingVictory() {
        val s=JSONObject().put("smartOnly",true).put("status","waiting")
        assertEquals("waiting",row(s).state)
        assertEquals("current",row(s.put("status","running")).state)
        val raw=JSONObject().put("models",JSONArray().put(JSONObject().put("type","MainUI.BattleResultUIPanel")))
        raw.put("battle",JSONObject().put("active",true))
        val f=CruiseFrame(5,1,2000,1280,720,emptyList(),"result",raw)
        assertFalse(SmartBattle.isBattle(f))
        assertFalse(SmartBattle.canStart(f))
        assertNull(CruiseBattle.next(s,f,2000))
        assertEquals("waiting",s.optString("status"))
        assertEquals("领航待命",CruiseProgress.notificationTitle(s))
        assertEquals("上一场战斗",row(s).title)
        assertEquals("finished",row(s).state)
        assertFalse(row(s).detail.contains("胜利"))
        assertEquals("current",row(s.put("status","running")).state)
    }
    @Test fun onlyASingleObservedFightFinishesOnTheResultScreen() {
        val result=JSONObject().put("type","MainUI.BattleResultUIPanel").put("victory",true)
        val f=CruiseFrame(5,1,2000,1280,720,emptyList(),"result",JSONObject().put("models",JSONArray().put(result)))
        val s=JSONObject().put("status","running").put("plan",battle())
        assertFalse(CruiseBattle.finishedSingle(s,f))
        s.put("seenBattle",true)
        val plan=AutomationPlan(listOf(AutomationStep(AutomationJob.Mirror,2)),AutomationBudget())
        assertFalse(CruiseBattle.finishedSingle(s.put("plan",plan.json()),f))
        assertEquals("current",row(s).state)
        assertTrue(CruiseBattle.finishedSingle(s.put("plan",battle()),f))
        assertEquals("done",row(s).state)
        assertEquals("finished",row(s).icon)
        result.put("victory",false)
        assertTrue(CruiseBattle.finishedSingle(s.put("status","running"),f))
        assertEquals("ended",row(s).state)
    }
    @Test fun syncAndRestoreNeverAppearAsBattle() {
        val s=JSONObject().put("teamSyncOnly",true).put("status","done")
        assertEquals("同步游戏队伍",row(s).title)
        assertEquals("done",row(s).icon)
        assertEquals("恢复编队",row(s.put("teamRestoreOnly",true)).title)
    }
}
