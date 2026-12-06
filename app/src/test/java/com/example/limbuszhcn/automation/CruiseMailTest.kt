package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseMailTest {
    private val step=AutomationStep(AutomationJob.ClaimMail,1)
    private val claim=CruiseControl(4,"MailUIPopup/[Button]ReceiveAll",listOf("全部领取"),100.0,100.0)
    private fun frame(panel:JSONObject,controls:List<CruiseControl> = emptyList())=
        CruiseFrame(7,3,1000,1200,800,controls,"mail",
            JSONObject().put("models",JSONArray().put(panel.put("type","MainUI.MailUIPopup"))))

    @Test fun confirmedEmptyAdvancesWithoutPressingClaimEvenIfRegistered() {
        val state=JSONObject().put("status","running")
        val f=frame(JSONObject().put("empty","邮箱内没有邮件").put("claim",4),listOf(claim))
        assertNull(CruiseRewards.next(state,f,step,1000))
        assertEquals(1,state.getInt("planStep"))
        assertEquals("已跳过空邮箱",state.getString("label"))
    }

    @Test fun unavailableClaimDuringLoadingIsBoundedAndDoesNotAdvance() {
        val state=JSONObject().put("status","running")
        val f=frame(JSONObject().put("claim",4).put("empty",""))
        assertNull(CruiseRewards.next(state,f,step,1000))
        assertEquals("running",state.getString("status"))
        assertEquals(0,state.optInt("planStep"))
        assertNull(CruiseRewards.next(state,f,step,1001+CruiseWaitClock.RESPONSE_LIMIT))
        assertEquals("paused",state.getString("status"))
        assertEquals(0,state.optInt("planStep"))
    }

    @Test fun readyMailCanBeClaimedAfterLoadingButEmptyAloneCannotAcknowledgeClaim() {
        val state=JSONObject().put("status","running")
        assertNull(CruiseRewards.next(state,frame(JSONObject()),step,1000))
        assertEquals("plan_reward",CruiseRewards.next(state,
            frame(JSONObject().put("claim",4),listOf(claim)),step,1500)?.purpose)
        assertNull(CruiseRewards.next(state,frame(JSONObject().put("empty","邮箱内没有邮件")),step,2000))
        assertEquals(0,state.optInt("planStep"))
        state.put("claimObserved",true)
        assertNull(CruiseRewards.next(state,frame(JSONObject()),step,2500))
        assertEquals(1,state.getInt("planStep"))
    }

    @Test fun mailOnlyPlanReachesDoneAfterObservedEmptyInbox() {
        val state=JSONObject().put("status","running")
            .put("plan",AutomationPlan(listOf(step),AutomationBudget()).json())
        val entry=CruiseControl(8,"Lobby/[Button]Mail",emptyList(),100.0,100.0)
        val lobby=CruiseFrame(7,1,1000,1200,800,listOf(entry),"lobby",JSONObject())
        assertNull(CruisePlanRunner.next(state,lobby,1000))
        assertEquals(entry,CruisePlanRunner.next(state,lobby.copy(elapsed=2300),2300)?.control)

        val close=CruiseControl(9,"MailUIPopup(Clone)/Button_Close",emptyList(),150.0,150.0)
        val inbox=frame(JSONObject().put("empty","No mail").put("close",9),listOf(close))
        assertNull(CruisePlanRunner.next(state,inbox.copy(elapsed=2600),2600))
        assertNull(CruisePlanRunner.next(state,inbox.copy(elapsed=3900),3900))
        assertEquals(1,state.optInt("planStep"))
        assertNull(CruisePlanRunner.next(state,inbox.copy(elapsed=4200),4200))
        assertEquals("done",state.optString("status"))
    }

    @Test fun staleBlockedNavigationDoesNotCloseCurrentMailTask() {
        val state=JSONObject().put("status","running")
            .put("plan",AutomationPlan(listOf(step),AutomationBudget()).json())
            .put("blockedNavigation",JSONObject().put("pid",7).put("scene","mail"))
        // Prefab hierarchy does not need to contain its managed class name.
        val close=CruiseControl(9,"PopupRoot/Inbox/Panel/Button_Close",emptyList(),150.0,150.0)
        val inbox=frame(JSONObject().put("empty","No mail").put("close",9),listOf(close))
        assertTrue(CruiseResume.begin(state,inbox,null,1000,automatic=true))
        assertNull(CruiseResume.next(state,inbox,1000))
        assertNull(CruiseResume.next(state,inbox.copy(elapsed=2300),2300))
        assertEquals("running",state.optString("status"))

        assertNull(CruisePlanRunner.next(state,inbox.copy(elapsed=2600),2600))
        assertNull(CruisePlanRunner.next(state,inbox.copy(elapsed=3900),3900))
        assertEquals(1,state.optInt("planStep"))
        assertNull(CruisePlanRunner.next(state,inbox.copy(elapsed=4200),4200))
        assertEquals("done",state.optString("status"))
    }

    @Test fun mailboxDiagnosticsExposeOnlyStructuralEvidence() {
        val task=JSONObject().put("plan",AutomationPlan(listOf(step),AutomationBudget()).json())
        val panel=JSONObject().put("type","MainUI.MailUIPopup")
            .put("empty","private-example-text").put("claim",4).put("close",9)
        val close=JSONObject().put("id",9).put("enabled",true).put("located",true)
            .put("centered",true).put("navigationReachable",true).put("path","private-example-path")
        val evidence=CruiseMailDiagnostics.capture(task,listOf(panel),JSONArray().put(close))!!
        assertEquals(1,evidence.getInt("models"))
        assertTrue(evidence.getBoolean("emptyNotice"))
        assertTrue(evidence.getBoolean("claimBound"))
        assertFalse(evidence.getBoolean("claimReachable"))
        assertTrue(evidence.getBoolean("closeReachable"))
        assertFalse(evidence.toString().contains("private-example"))
        assertEquals(0,CruiseMailDiagnostics.capture(task,emptyList(),null)?.optInt("models"))
        task.put("planStep",1)
        assertNull(CruiseMailDiagnostics.capture(task,listOf(panel),JSONArray().put(close)))
    }
}
