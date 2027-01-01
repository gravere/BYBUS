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

    @Test fun fullConversionSendsOneCheckedBatchAndNeedsBothBalances() {
        val plan=CruisePlanSettings(modules=true,makeAllModules=true,battle=false)
        assertEquals(plan,CruisePlanSettings.parse(plan.json()))
        val s=JSONObject().put("plan",plan.plan().json()).put("planStep",0).put("status","running")
        val base=frame(3000)
        fun tick(at:Long,count:Int,owned:Int=129,energy:Int=455,limit:Int=22):CruiseBattle.Action? {
            val f=frame(at,owned,energy).copy(controls=base.controls+CruiseControl(7,"UI/Maximum",emptyList(),200.0,200.0))
            f.models("MainUI.PurchaseEnkephalinModulePanel").single()
                .put("maximum",limit).put("maximumButton",7).put("quantity",count)
            return CruisePlanRunner.next(s,f.copy(generation=at),at)
        }
        assertNull(tick(3000,1))
        assertEquals(7,tick(4400,1)?.control?.id)
        assertNull(tick(4500,1))
        assertNull(tick(4800,23,limit=23))
        assertEquals("plan_module",tick(5200,22)?.purpose)
        assertEquals(440,s.getJSONObject("planTransaction").getInt("cost"))
        assertNull(tick(6200,1,151))
        assertEquals(0,s.getInt("planStep"))
        assertFalse(s.has("modulesMade") || s.has("moduleEnergySpent"))
        assertNull(tick(7800,1,151,16))
        assertEquals(1,s.getInt("planStep"))
        assertEquals(22L,s.getLong("modulesMade"))
        assertEquals(440L,s.getLong("moduleEnergySpent"))
        assertFalse(s.has("planTransaction"))
        assertFalse(CruisePlanSettings.parse(JSONObject()).makeAllModules)
    }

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

    private fun legacy()=paused().apply { put("unconfirmedInput",remove("pending")) }
    private fun live(at:Long,owned:Int=129,energy:Int=455)=frame(at,owned,energy).copy(pid=11).also {
        it.raw.put("capturedElapsed",at).getJSONArray("models").getJSONObject(0).put("owned",owned).put("energy",energy)
    }
    private fun resumedLegacy():JSONObject {
        val s=legacy()
        assertTrue(CruiseResume.begin(s,live(264000),null,264000))
        assertNull(CruiseResume.next(s,live(264000),264000))
        assertNull(CruiseResume.next(s,live(265300),265300))
        assertEquals("running",s.optString("status"))
        assertNull(CruisePlanRunner.next(s,live(265500),265500))
        assertNull(CruisePlanRunner.next(s,live(267000),267000))
        return s
    }
    @Test fun freshProcessNeedsTwoIndependentReadsAndReplansOnlyOnce() {
        val s=resumedLegacy()
        assertNull(CruisePlanRunner.next(s,live(267000).copy(elapsed=268300),268300))
        assertEquals("plan_module",CruisePlanRunner.next(s,live(268500),268500)?.purpose)
        assertEquals(2,s.optInt("completedInStep"))
        assertTrue(s.getJSONObject("planTransaction").getBoolean("replanned"))
        assertFalse(s.has("unconfirmedInput"))
        assertNull(CruisePlanRunner.next(s,live(270000),270000))
        assertNull(CruisePlanRunner.next(s,live(271500,130,435),271500))
        assertEquals(3,s.optInt("completedInStep"))
    }
    @Test fun noRetryForAutomaticContinuationDeliveredInputOrAnotherTask() {
        val cases=listOf<(JSONObject)->Unit>(
            {it.getJSONObject("unconfirmedInput").put("task","other")},
            {it.getJSONObject("unconfirmedInput").put("attempted",true)},
            {it.getJSONObject("planTransaction").put("requestId","other")},
            {it.getJSONObject("planTransaction").put("replanned",true)},
            {it.getJSONObject("unconfirmedInput").put("expires",265000)}
        )
        for(change in cases) {
            val s=legacy().also(change)
            CruiseModuleRecovery.begin(s,live(264000),null,264000,false)
            assertFalse(s.getJSONObject("planTransaction").has(CruiseModuleRecovery.CHECK))
        }
        for(auto in listOf(false,true)) {
            val s=legacy()
            CruiseModuleRecovery.begin(s,live(264000),if(auto)null else receipt(true,true),264000,auto)
            assertFalse(s.getJSONObject("planTransaction").has(CruiseModuleRecovery.CHECK))
        }
    }
    @Test fun ambiguousBalanceOrMissingCorroborationNeverSubmits() {
        for(f in listOf(live(268500,129,435),live(268500,130,455),
            live(268500).also{it.raw.getJSONArray("models").getJSONObject(0).remove("energy")},
            live(268500).also{it.raw.getJSONArray("models").getJSONObject(0).put("owned",0)},
            live(268500).also{it.raw.put("focused",false)},live(268500).copy(pid=13))) {
            val s=resumedLegacy()
            assertNull(CruisePlanRunner.next(s,f,268500))
            assertTrue(s.has("unconfirmedInput"));assertEquals(2,s.optInt("completedInStep"))
            assertFalse(s.getJSONObject("planTransaction").optBoolean("replanned"))
        }
    }
    @Test fun aLateDeliveryReceiptVetoesReplanEvenOnTheNextExplicitResume() {
        val s=resumedLegacy()
        CruiseModuleRecovery.lateReceipt(s,receipt(true,true).put("id","elsewhere"))
        assertTrue(s.getJSONObject("planTransaction").has(CruiseModuleRecovery.CHECK))
        CruiseModuleRecovery.lateReceipt(s,receipt(true,true))
        assertNull(CruisePlanRunner.next(s,live(268500),268500))
        assertEquals("paused",s.optString("status"))
        CruiseModuleRecovery.begin(s,live(270000),null,270000,false)
        assertFalse(s.getJSONObject("planTransaction").has(CruiseModuleRecovery.CHECK))
    }
    @Test fun lateSuccessDuringObservationWinsOverReplanning() {
        val s=resumedLegacy()
        assertNull(CruisePlanRunner.next(s,live(268500,130,435),268500))
        assertEquals(3,s.optInt("completedInStep"))
        assertFalse(s.has("planTransaction"));assertFalse(s.has("unconfirmedInput"))
    }
}
