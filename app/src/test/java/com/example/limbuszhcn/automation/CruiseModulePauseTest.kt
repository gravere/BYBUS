package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusInputCancellation
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseModulePauseTest {
    private fun paused()=JSONObject().put("id","task").put("status","paused").put("planStep",0)
        .put("completedInStep",2).put("plan",AutomationPlan(
            listOf(AutomationStep(AutomationJob.MakeModules,50)),AutomationBudget()).json())
        .put("planTransaction",JSONObject("""{"kind":"module","before":129,"energy":455,"cost":20,"at":1000}"""))
        .put("pending",JSONObject("""{"id":"third","task":"task","purpose":"plan_module","pid":10,"createdAt":1000,"expires":3500}"""))

    private fun frame(at:Long,owned:Int=129,energy:Int=455)=CruiseFrame(10,768,at,1200,800,
        listOf(CruiseControl(5,"UI/Confirm",emptyList(),300.0,200.0)),"modules",
        JSONObject().put("focused",true).put("models",JSONArray()
            .put(JSONObject().put("type","MainUI.PurchaseEnkephalinModulePanel")
                .put("quantity",1).put("unitEnergy",20).put("confirm",5))
            .put(JSONObject().put("type","Cruise.UserResources").put("modules",owned).put("energy",energy))))

    private fun receipt(attempted:Boolean,delivered:Boolean)=JSONObject().put("id","third")
        .put("attempted",attempted).put("delivered",delivered)

    private fun recoverPanel(s:JSONObject,at:Long) {
        assertNull(CruiseResume.next(s,frame(at),at))
        assertNull(CruiseResume.next(s,frame(at+1300),at+1300))
        assertEquals("running",s.getString("status"))
    }

    @Test fun pausedObserverOnlyAcknowledgesItsOwnUnclaimedCommand() {
        val s=paused()
        val cmd=CruiseReceipts.cancellation(s)
        fun allowed(consumed:String?=null,pid:Int=10,start:Long=10)=
            LimbusInputCancellation.unconsumed(s,cmd,consumed,pid,start,1300)
        assertTrue(allowed("second"))
        assertFalse(allowed("third"))
        assertFalse(allowed(pid=11))
        assertFalse(allowed(start=1200))
        cmd.put("cancelled",false); assertFalse(allowed())
        cmd.put("cancelled",true).put("id","other"); assertFalse(allowed())
        cmd.put("id","third"); s.put("id","different-task"); assertFalse(allowed())
        s.remove("pending"); assertFalse(allowed())
    }

    @Test fun cancellationBeforeDownReplansOnlyTheThirdUnit() {
        val s=paused()
        assertTrue(CruiseResume.begin(s,frame(264000),receipt(false,false),264000))
        assertFalse(s.has("pending")); assertFalse(s.has("planTransaction"))
        recoverPanel(s,264000)
        assertNull(CruisePlanRunner.next(s,frame(265500),265500))
        assertEquals("plan_module",CruisePlanRunner.next(s,frame(267000),267000)?.purpose)
        assertEquals(2,s.getInt("completedInStep"))
        assertEquals(129,s.getJSONObject("planTransaction").getInt("before"))
        assertNull(CruisePlanRunner.next(s,frame(269000),269000))
    }

    @Test fun continueBeforeCancellationKeepsTheSameIdAndOriginalInputDeadline() {
        for(now in listOf(1250L,264000L)) {
            val s=paused()
            assertTrue(CruiseResume.begin(s,frame(now),null,now))
            val pending=s.getJSONObject("pending")
            assertTrue(CruiseResume.awaitingCancellation(pending,now+500))
            assertFalse(CruiseResume.awaitingCancellation(pending,now+2100))
            assertEquals(3500L,pending.getLong("expires"))
            assertEquals("third",CruiseReceipts.cancellation(s).getString("id"))
            assertFalse(CruiseReceipts.settle(s,receipt(false,false).put("id","second")))
            assertTrue(s.has("planTransaction"))
            assertTrue(CruiseReceipts.settle(s,receipt(false,false)))
            assertFalse(s.has("planTransaction"))
            assertEquals(2,s.getInt("completedInStep"))
        }
    }

    @Test fun uncertainOrDeliveredTouchNeverReplaysAndFreshBalancesSettleOnce() {
        for(r in listOf(receipt(true,false),receipt(true,true),JSONObject().put("id","third"))) {
            val s=paused()
            assertTrue(CruiseResume.begin(s,frame(3000),r,3000))
            assertTrue(s.has("planTransaction"))
            recoverPanel(s,3000)
            assertNull(CruisePlanRunner.next(s,frame(4400),4400))
            assertNull(CruisePlanRunner.next(s,frame(5800),5800))
            assertNull(CruisePlanRunner.next(s,frame(6000,130,455),6000))
            assertEquals(2,s.getInt("completedInStep"))
            assertNull(CruisePlanRunner.next(s,frame(7000,130,435),7000))
            assertEquals(3,s.getInt("completedInStep"));assertFalse(s.has("planTransaction"))
        }
    }

    @Test fun oldUnconfirmedModuleDoesNotStartAnotherTwoMinuteWaitOrSpend() {
        val s=paused().apply { put("unconfirmedInput",remove("pending")) }
        assertTrue(CruiseResume.begin(s,frame(264000),null,264000))
        recoverPanel(s,264000)
        assertNull(CruisePlanRunner.next(s,frame(265500),265500))
        assertNull(CruisePlanRunner.next(s,frame(267000),267000))
        assertEquals("paused",s.getString("status"))
        assertEquals(2,s.getInt("completedInStep"));assertTrue(s.has("planTransaction"))
    }

    @Test fun lateConfirmedBalanceWinsEvenAfterOldTimeout() {
        val s=paused().apply { put("unconfirmedInput",remove("pending")) }
        assertTrue(CruiseResume.begin(s,frame(264000),null,264000))
        recoverPanel(s,264000)
        assertNull(CruisePlanRunner.next(s,frame(265500),265500))
        assertNull(CruisePlanRunner.next(s,frame(267000,130,435),267000))
        assertEquals(3,s.getInt("completedInStep"))
        assertFalse(s.has("planTransaction"))
        assertEquals("running",s.getString("status"))
    }

    @Test fun suppressedConfirmationCannotCreatePhantomTransaction() {
        val s=paused().apply { remove("pending");remove("planTransaction") }.put("status","running")
        assertNull(CruisePlanRunner.next(s,frame(5000),5000))
        s.put("planNavigation",JSONObject("""{"scene":"modules","id":5,"at":5100}"""))
        assertNull(CruisePlanRunner.next(s,frame(6700),6700))
        assertFalse(s.has("planTransaction"))
    }

    @Test fun moduleEvidenceHasNoBalancesOrCommandIds() {
        val s=paused()
        val check=CruiseDiagnostics.snapshot(s,frame(2500).raw,null,null,2500).getJSONObject("moduleCheck")
        assertTrue(check.getBoolean("awaitingInput"))
        assertFalse(check.getBoolean("stockMatched"));assertFalse(check.getBoolean("costMatched"))
        assertFalse(check.toString().contains(Regex("455|129|third|task")))
    }
}
