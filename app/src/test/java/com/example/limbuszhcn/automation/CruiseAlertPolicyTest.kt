package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseAlertPolicyTest {
    private fun task(status:String="running",label:String="执行中")=
        JSONObject().put("id","run-1").put("status",status).put("label",label)

    @Test fun automaticPauseAlertsOnTheTransitionOnly() {
        val state=task("paused","等待饰品提示按钮超时")
        val alert=CruiseAlertPolicy.observe("running",state,false,1000)
        assertEquals(CruiseAlertPolicy.Kind.Paused,alert?.kind)
        assertEquals("等待饰品提示按钮超时",alert?.reason)
        assertNull(CruiseAlertPolicy.observe("paused",JSONObject(state.toString()),false,1500))
    }

    @Test fun manualPauseCompletionAndNormalLoadingDoNotAlert() {
        for(label in listOf("已暂停","已暂停 · 你正在操作游戏"))
            assertNull(CruiseAlertPolicy.observe("running",task("paused",label),false,1500))
        assertNull(CruiseAlertPolicy.observe("running",task("done"),false,1500))
        assertNull(CruiseAlertPolicy.observe("running",task("running","等待游戏加载"),null,1500))
        assertNull(CruiseAlertPolicy.observe("idle",JSONObject().put("status","paused"),true,1500))
    }

    @Test fun networkAlertsOnceThroughJitterRestartAndRetryExhaustion() {
        var state=task()
        assertEquals(CruiseAlertPolicy.Kind.Error,CruiseAlertPolicy.observe("running",state,true,1000)?.kind)
        state=JSONObject(state.toString())
        assertNull(CruiseAlertPolicy.observe("running",state,true,2000))
        assertNull(CruiseAlertPolicy.observe("running",state,false,3000))
        assertNull(CruiseAlertPolicy.observe("running",state,null,9000))
        assertNull(CruiseAlertPolicy.observe("running",state,true,10000))
        state.put("status","paused").put("label","网络长时间未响应，已暂停")
        assertNull(CruiseAlertPolicy.observe("running",state,false,11000))
    }

    @Test fun stableRecoveryRearmsForTheNextError() {
        val state=task()
        assertNotNull(CruiseAlertPolicy.observe("waiting",state,true,1000))
        assertNull(CruiseAlertPolicy.observe("running",state,false,2000))
        assertNull(CruiseAlertPolicy.observe("running",state,false,7200))
        assertNotNull(CruiseAlertPolicy.observe("running",state,true,8000))
    }

    @Test fun anUnrelatedPauseStillAlertsAfterANetworkNotice() {
        val state=task()
        CruiseAlertPolicy.observe("running",state,true,1000)
        state.put("status","paused").put("label","无法核对当前编队")
        assertEquals(CruiseAlertPolicy.Kind.Paused,CruiseAlertPolicy.observe("running",state,false,2000)?.kind)
    }
}
