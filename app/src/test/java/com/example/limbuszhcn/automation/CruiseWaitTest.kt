package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseWaitTest {
    private fun state()=JSONObject().put("status","running").put("jobSceneSince",1)
    @Test fun longLivedSceneDoesNotMakeANewWaitImmediatelyExpire() {
        val s=state()
        CruisePlanRunner.waitOrPause(s,100_000,"等待结果")
        assertEquals("running",s.getString("status"))
        CruisePlanRunner.waitOrPause(s,119_999,"等待结果")
        assertEquals("running",s.getString("status"))
        CruisePlanRunner.waitOrPause(s,220_001,"等待结果")
        assertEquals("paused",s.getString("status"))
    }
    @Test fun differentWaitAndRealNavigationStartFreshIntervals() {
        val s=state()
        CruisePlanRunner.waitOrPause(s,100_000,"等待动画")
        CruisePlanRunner.waitOrPause(s,119_000,"等待结算")
        assertEquals(119_000L,s.getJSONObject("planWait").getLong("since"))
        val c=CruiseControl(1,"Result/Continue",emptyList(),400.0,500.0)
        val f=CruiseFrame(7,2,120_000,1200,800,listOf(c),"result",JSONObject())
        assertNotNull(CruisePlanRunner.send(s,f,c,"继续",120_000))
        assertFalse(s.has("planWait"))
        CruisePlanRunner.waitOrPause(s,140_000,"等待结算")
        assertEquals("running",s.getString("status"))
    }
    @Test fun judgementAnimationDoesNotInheritAnEarlierWait() {
        val s=state().put("planWait",JSONObject().put("label","等待事件结果就绪").put("since",1))
        val controller=JSONObject().put("type","ChoiceEvent.ChoiceEventController").put("active",true)
            .put("event",90102001).put("instance",51).put("eventType","COIN_EVENT")
            .put("resultVisible",true).put("root",JSONArray(listOf("Event")))
        val section=JSONObject().put("type","ChoiceEvent.ResultSectionUI").put("blocked",false)
        val f=CruiseFrame(7,1,100_000,1200,800,emptyList(),"event",
            JSONObject().put("models",JSONArray(listOf(controller,section))))
        assertNull(CruiseMirrorScenes.event(s,f,100_000))
        assertNull(CruiseMirrorScenes.event(s,f.copy(generation=2),101_500))
        assertEquals("running",s.getString("status"))
        val text=CruiseControl(5,"Event/Scenario",listOf("判定后正文"),400.0,500.0,"event_result_dialogue")
        val ready=f.copy(generation=3,controls=listOf(text))
        assertNull(CruiseMirrorScenes.event(s,ready,104_000))
        assertEquals(5,CruiseMirrorScenes.event(s,ready.copy(generation=4),105_500)?.control?.id)
        assertFalse(s.has("planWait"))
    }
}
