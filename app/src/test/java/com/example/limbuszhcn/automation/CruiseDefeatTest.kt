package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseDefeatTest {
    private val root="[Script]BattleUIRoot/[Canvas]BattleFrontUI/AskAfterDefeatBattlePopup(Clone)/PanelGroup/PopupBase/"
    private fun state()=JSONObject().put("status","running").put("plan",
        CruisePlanSettings(mirror=true,hard=true,constraints=0,weeklyBonus=0).plan().json())
    private fun frame(selection:String?="None",elapsed:Long=3000,controller:Int=42):CruiseFrame {
        val panel=JSONObject().put("type","AskAfterDefeatBattlePopup").put("retry",1).put("confirm",2)
        if(selection!=null)panel.put("selection",selection)
        return CruiseFrame(7,3,elapsed,1200,800,listOf(
            CruiseControl(1,root+"btn_retry",emptyList(),300.0,200.0),
            CruiseControl(2,root+"btn_ok",emptyList(),300.0,400.0)),"defeat",
            JSONObject().put("models",JSONArray().put(panel)).put("battle",JSONObject().put("active",true).put("controllerId",controller)))
    }
    @Test fun defeatOverridesRetainedBattleAndWaitsForFreshObservation() {
        val s=state();assertNull(CruisePlanRunner.next(s,frame(),3000))
        assertEquals("正在核对战斗结果",s.getString("label"))
        assertNull(CruisePlanRunner.next(s,frame(),5000))
        assertEquals("plan_retry_select",CruisePlanRunner.next(s,frame(elapsed=5001),5001)?.purpose)
        assertFalse(s.getJSONObject("battleRetry").optBoolean("sent"))
    }
    @Test fun retrySelectionMustReadBackAndConfirmIsSentOnce() {
        val s=state();CruiseDefeat.next(s,frame(),3000)
        assertEquals(1,CruiseDefeat.next(s,frame(elapsed=5000),5000)?.control?.id)
        assertEquals(2,CruiseDefeat.next(s,frame("Retry",6000),6000)?.control?.id)
        assertEquals(1,s.getInt("battleRetries"))
        assertNull(CruiseDefeat.next(s,frame("Retry",7000),7000))
        assertNull(CruiseDefeat.next(s,frame("Retry",127000),127000))
        assertEquals("paused",s.getString("status"))
    }
    @Test fun changedControllerDoesNotGrantAnotherRetry() {
        val s=state().put("battleRetries",1)
        assertNull(CruiseDefeat.next(s,frame(controller=99),3000))
        assertEquals("paused",s.getString("status"))
    }
    @Test fun missingTypedSelectionDoesNotAcceptDeathsOrGuessAButton() {
        val s=state();assertNull(CruiseDefeat.next(s,frame(null),3000))
        assertEquals("paused",s.getString("status"));assertFalse(s.has("battleRetry"))
    }
    @Test fun resourceTransactionPreventsRetry() {
        for(key in listOf("planTransaction","shopTransaction","mirrorRewardTx")) {
            val s=state().put(key,JSONObject().put("pending",true))
            assertNull(CruiseDefeat.next(s,frame(),3000));assertEquals("paused",s.getString("status"))
            assertTrue(s.has(key));assertFalse(s.has("battleRetry"))
        }
    }
    @Test fun dailyDefeatDoesNotReenterAndConsumeModules() {
        val s=JSONObject().put("status","running").put("plan",CruisePlanSettings(daily=true,thread=0).plan().json())
        assertNull(CruiseDefeat.next(s,frame(),3000));assertEquals("paused",s.getString("status"))
        assertFalse(s.has("battleRetry"))
    }
    @Test fun unknownBattlePopupDoesNotWaitForeverOrTapUnderlyingBattle() {
        val f=frame().copy(controls=listOf(CruiseControl(9,
            "[Script]BattleUIRoot/[Canvas]BattleFrontUI/NewBattlePopup(Clone)/btn_ok",listOf("确认"),300.0,300.0)),
            raw=JSONObject().put("battle",JSONObject().put("active",true)))
        val s=state();assertNull(CruiseBattle.next(s,f,3000));assertEquals("running",s.getString("status"))
        assertNull(CruiseBattle.next(s,f.copy(elapsed=24000),24000));assertEquals("paused",s.getString("status"))
        assertEquals("战斗弹窗尚未处理，已暂停",s.getString("label"))
    }
    @Test fun normalAnimationWithoutPopupHasNoArtificialTwentySecondDeadline() {
        val f=frame().copy(controls=emptyList(),raw=JSONObject().put("battle",JSONObject().put("active",true)))
        val s=state();CruiseBattle.next(s,f,3000);CruiseBattle.next(s,f.copy(elapsed=40000),40000)
        assertEquals("running",s.getString("status"));assertFalse(s.has("unknownBattlePopup"))
    }
}
