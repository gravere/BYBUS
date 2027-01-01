package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files
import java.util.Calendar

class CruiseLastRunTest {
    private val today = Calendar.getInstance().apply {
        set(2027, Calendar.JANUARY, 1, 10, 30, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    private val yesterday = today - 12 * 3_600_000L
    private fun session(id: String, state: String, at: Long) = JSONObject()
        .put("schema", 1).put("id", id).put("status", state).put("startedAt", at - 68000L)
        .put("updatedAt", at).put("runElapsedMs", 65000L).put("runTimerAt", at)
        .put("runTimed", state in setOf("running", "waiting", "recovering"))

    private fun completed(id: String = "daily") = session(id, "done", yesterday)
        .put("plan", AutomationPlan(listOf(AutomationStep(AutomationJob.Experience, 1),
            AutomationStep(AutomationJob.Thread, 3)), AutomationBudget(87, 8)).json())
        .put("planStep", 2).put("lunacyUsed", 78).put("modulesUsed", 9)
        .put("earningsStart", JSONObject().put("passLevel", 4).put("experienceTickets", 100).put("thread", 42))
        .put("earningsNow", JSONObject().put("passLevel", 5).put("experienceTickets", 116).put("thread", 78))
        .apply {
            CruiseHistory.result(this, 0, 1, true, now = yesterday - 5000)
            CruiseHistory.result(this, 1, 3, true, now = yesterday)
        }

    @Test fun expiredWaitIsNotTodaysTaskAndLegacySavedStateProvidesTheReceipt() {
        val idle = session("old", "waiting", today - 71 * 3_600_000L)
        val stale = CruiseHistory.update(null, idle, idle.getLong("updatedAt"))
        val task = completed()
        val archived = CruiseHistory.update(stale, task, yesterday)!!
        archived.remove(CruiseLastRun.KEY) // old app didn't save a separate receipt
        val before = archived.toString()
        val page = CruiseHistory.page(archived, CruiseProgress.uiSnapshot(task), today)
        assertTrue(page.today.isEmpty())
        val last = page.previous!!
        assertEquals(yesterday, last.finishedAt)
        assertEquals("done", last.status)
        assertEquals(listOf("经验采光" to "1 次", "纺锤采光" to "3 次"), last.battles)
        assertEquals(listOf("狂气" to "78", "模块" to "9 个"), last.spent)
        assertEquals(listOf("通行证等级变化" to "+1 级", "经验卡" to "+16 张", "纺锤" to "+36 个"), last.gains)
        assertEquals(before, archived.toString())
    }

    @Test fun onlyTheCurrentRunCanCrossMidnightAndAccrueTime() {
        for (phase in listOf("running","recovering","paused","waiting")) {
            val active = session("day:42", phase, yesterday)
            val log = CruiseHistory.update(null, active, yesterday)
            val projected = CruiseProgress.uiSnapshot(active)
            val entry = CruiseHistory.page(log, projected, today).today.single()
            assertEquals(phase, entry.runStatus)
            assertEquals(phase != "paused", entry.timed)
            assertTrue(CruiseHistory.page(log, null, today).today.isEmpty())
            assertTrue(CruiseHistory.page(log, session("other","running",today), today).today.isEmpty())
        }
    }

    @Test fun replacingTodaysWaitingTaskFreezesItsOwnTimerButKeepsTheEntry() {
        val abandoned = session("old", "waiting", today - 2000)
        val source = CruiseHistory.update(null,abandoned,today - 2000)
        val live = session("new","running",today)
        val log = CruiseHistory.update(source,live,today)
        val entries = CruiseHistory.page(log,live,today+40_000).today
        assertEquals(2,entries.size)
        val old = CruiseHistory.runs(entries).single { it.steps.first().key == "old:0" }
        assertEquals("ended",old.state)
        assertEquals("stopped",old.steps.single().status)
        assertEquals(65000L,old.elapsed(today+100_000))
        assertTrue(entries.single { it.key == "new:0" }.timed)
    }

    @Test fun aNewPlanOrStandaloneSessionCannotEraseOrBorrowThePreviousResult() {
        val paid = completed().put("teamSnapshot",JSONObject().put("private", "private-team"))
            .put("hostSession","user-session").put("supplyLunacyUsed",26).put("boxesUsed",3).put("supplyBoxesUsed",2)
        var data = CruiseHistory.update(null,paid,yesterday)!!
        val saved = data.getJSONObject(CruiseLastRun.KEY).toString()
        assertFalse(saved.contains("private-team"))
        assertFalse(saved.contains("user-session"))
        assertFalse(saved.contains("maxModules"))
        val lookup=session("roster","done",today).put("teamSyncOnly",true)
        val nav=session("pilot","done",today).put("smartOnly",true)
        val active=completed("new").put("status","running").put("lunacyUsed",0)
        for (task in listOf(lookup,nav,active)) {
            data = CruiseHistory.update(data,task,today)!!
            val last = CruiseHistory.page(data,CruiseProgress.uiSnapshot(task),today).previous!!
            assertEquals(yesterday,last.finishedAt)
            assertEquals("78",last.spent.toMap()["狂气"])
            assertEquals("3 个",last.spent.toMap()["脑啡肽盒子"])
            assertEquals(saved,data.getJSONObject(CruiseLastRun.KEY).toString())
        }
    }

    @Test fun noInventedCostsAndNoReservationOrSnapshotDoubleCount() {
        val v = completed().put("fusionStarsSpent",20).put("packSpent",20)
            .put("supplyLunacyUsed",78).put("planTransaction",JSONObject().put("cost",99))
        v.remove("modulesUsed");v.remove("lunacyUsed")
        assertTrue(CruiseLastRun.from(v)!!.spent.isEmpty())
        v.put("modulesUsed",0).put("lunacyUsed",0).put("observationSpent",160).put("packObservationTotal",40)
        val costs = CruiseLastRun.from(CruiseProgress.uiSnapshot(v))!!.spent.toMap()
        assertEquals(mapOf("狂气" to "0","模块" to "0 个","饰品观测" to "160 星芒","卡包观测" to "40 星芒"),costs)
    }

    @Test fun moduleProductionAndConsumptionAreSeparate() {
        val task = completed()
        CruiseLastRun.moduleReceipt(task,JSONObject().put("quantity",9).put("cost",180))
        CruiseLastRun.moduleReceipt(task,JSONObject().put("cost",20))
        val result = CruiseLastRun.from(CruiseProgress.uiSnapshot(task))!!
        assertEquals("200",result.spent.toMap()["制作模块消耗的脑啡肽"])
        assertEquals("+10 个",result.gains.toMap()["制作模块"])
        assertEquals("9 个",result.spent.toMap()["模块"])
        assertEquals(result,CruiseLastRun.read(JSONObject(result.json().toString())))
    }

    @Test fun stopDoesNotReportThePlannedCountOrPreviewAsPaid() {
        val partial=completed().put("status","ended").put("planStep",1)
        CruiseHistory.result(partial,1,1,false,"结束",yesterday)
        val row=CruiseLastRun.from(partial)!!
        assertEquals("ended",row.status)
        assertEquals("1 次",row.battles.toMap()["纺锤采光"])
        val preview=completed().put("plan",AutomationPlan(listOf(
            AutomationStep(AutomationJob.Mirror,1,JSONObject().put(CruiseSettlementConsent.PREVIEW,true))), AutomationBudget()).json())
        assertNull(CruiseLastRun.from(preview))
    }

    @Test fun diskRoundTripKeepsLatestPlanAcrossASecondLaunch() {
        val dir=Files.createTempDirectory("history-archive").toFile()
        try {
            val store=AutomationStore(dir)
            val s=completed()
            store.write("cruise.json",s)
            val before=store.read(CruiseHistory.FILE)!!.getJSONObject(CruiseLastRun.KEY)
            val new=session("lookup","done",System.currentTimeMillis()).put("teamSyncOnly",true)
            store.write("cruise.json",new)
            val disk=AutomationStore(dir).read(CruiseHistory.FILE)
            assertEquals(CruiseLastRun.read(before),CruiseHistory.page(disk,new).previous)
        } finally {dir.deleteRecursively()}
    }
}
