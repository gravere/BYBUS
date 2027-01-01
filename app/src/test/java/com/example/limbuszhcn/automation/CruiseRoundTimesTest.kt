package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseRoundTimesTest {
    private fun state(job:AutomationJob=AutomationJob.Mirror) = JSONObject()
        .put("schema",1).put("id","run").put("startedAt",1000L)
        .put("status","running").put("hostSession","a").put("planStep",0)
        .put("plan",AutomationPlan(listOf(AutomationStep(job,3)),AutomationBudget(10)).json())

    private fun copy(source:JSONObject) = JSONObject(source.toString())

    @Test fun pauseAndProcessGapsDoNotInflateIndividualRounds() {
        val original=state()
        CruiseHistory.track(null,original,1000,10000)
        val first=copy(original)
        CruiseHistory.result(first,0,1,false,now=2000)
        CruiseHistory.track(original,first,2000,11000)
        val paused=copy(first).put("status","paused")
        CruiseHistory.track(first,paused,2400,11400)
        val continued=copy(paused).put("status","running").put("hostSession","b")
        CruiseHistory.track(paused,continued,95_000,600)
        val second=copy(continued)
        CruiseHistory.result(second,0,2,false,now=96_000)
        CruiseHistory.track(continued,second,96_000,1600)
        val last=copy(second).put("status","done").put("planStep",1).put("updatedAt",97_000)
        CruiseHistory.result(last,0,3,true,now=97_000)
        CruiseHistory.track(second,last,97_000,2600)
        val result=CruiseLastRun.from(CruiseProgress.uiSnapshot(last))!!
        assertEquals(3400L,result.elapsedMs)
        assertEquals(listOf(1000L,1400L,1000L), result.laps.map{it.ms})
        assertEquals(listOf(1,2,3),result.laps.map{it.first})
        assertEquals(result,CruiseLastRun.read(result.json()))
        assertEquals(result.laps.take(2),CruiseHistory.page(null,CruiseProgress.uiSnapshot(second)).laps)
        assertFalse(result.laps.any{it.wall})
    }
    @Test fun oneBatchHasOneReceiptAndDuplicatesAreIgnored() {
        val s=state(AutomationJob.Thread)
        CruiseHistory.track(null,s,1000)
        val v=copy(s).put("status","done").put("planStep",1)
        CruiseHistory.result(v,0,3,true,now=61000)
        CruiseHistory.track(s,v,61000)
        val repeated=copy(v)
        CruiseHistory.track(v,repeated,120000)
        val entry=CruiseLastRun.from(repeated)!!.laps.single()
        assertEquals("纺锤采光 · 第 1–3 轮合计",entry.label)
        assertEquals(60000L,entry.ms)
        assertEquals(60000L,repeated.getLong("runElapsedMs"))
    }
    @Test fun setupAndClaimsAreInTotalOnly() {
        val s=state().put("plan",AutomationPlan(listOf(AutomationStep(AutomationJob.MakeModules,1),
            AutomationStep(AutomationJob.Thread,1),AutomationStep(AutomationJob.ClaimPass,1)),AutomationBudget(3)).json())
        CruiseHistory.track(null,s,1000)
        var prior=s
        for(i in 0..2) {
            val v=copy(prior).put("planStep",i+1)
            if(i==2)v.put("status","done")
            CruiseHistory.result(v,i,1,true,now=2000L+i*1000)
            CruiseHistory.track(prior,v,2000L+i*1000)
            prior=v
        }
        assertEquals(1000L,CruiseLastRun.from(prior)!!.laps.single().ms)
        assertEquals(3000L,CruiseLastRun.from(prior)!!.elapsedMs)
    }
    @Test fun elapsedUsesMonotonicTickAcrossDateAndWallClockChange() {
        val s=state()
        CruiseHistory.track(null,s,1000,1200)
        val v=copy(s).put("updatedAt",86_402_000L)
        CruiseHistory.track(s,v,86_402_000L,2400)
        assertEquals(1200L,v.getLong("runElapsedMs"))
        assertEquals("00:00:01",CruiseRoundTimes.duration(1200))
        assertEquals("112:01:02",CruiseRoundTimes.duration(403262000))
        assertEquals("未记录",CruiseRoundTimes.duration(-1))
    }
    @Test fun legacyOnlyUsesAdjacentRealReceiptsAndNeverInventsMissingRounds() {
        val old=state().put("status","done").put("updatedAt",818000)
            .put("plan",AutomationPlan(listOf(AutomationStep(AutomationJob.MakeModules,1),
                AutomationStep(AutomationJob.Experience,1),AutomationStep(AutomationJob.Thread,3)),AutomationBudget(9)).json())
        CruiseHistory.result(old,0,1,true,now=10000)
        CruiseHistory.result(old,1,1,true,now=363000)
        CruiseHistory.result(old,2,3,true,now=796000)
        val laps=CruiseLastRun.from(old)!!.laps
        assertEquals(listOf(353000L,433000L),laps.map{it.ms})
        assertTrue(laps.all{it.wall})
        assertEquals(3,laps.last().count)
        old.getJSONObject("stepResults").remove("1")
        assertTrue(CruiseLastRun.from(old)!!.laps.isEmpty())
    }
    @Test fun sameReceiptNeverCreatesCrossTaskLaps() {
        val old=state()
        CruiseHistory.track(null,old,1000)
        val replacement=state().put("id","another")
        CruiseHistory.track(old,replacement,5100)
        assertEquals(0L,replacement.optLong(CruiseRoundTimes.BASE,-1))
        assertFalse(replacement.has(CruiseRoundTimes.KEY))
        val partial=copy(replacement).put("completedInStep",1)
        CruiseHistory.result(partial,0,1,false,now=6100)
        CruiseHistory.track(replacement,partial,6100)
        val stopped=copy(partial).put("status","ended")
        CruiseHistory.result(stopped,0,1,false,"停止",7200)
        CruiseHistory.track(partial,stopped,7200)
        assertEquals(1000L,CruiseLastRun.from(stopped)!!.laps.single().ms)
    }
    @Test fun changingDayDoesNotDropTheBoundaryOrDuplicateTheReceipt() {
        val at = 1798732799000L
        val a=state().put("startedAt",at)
        CruiseHistory.track(null,a,at,5000)
        val b=copy(a).put("status","done").put("updatedAt",at+5400)
        CruiseHistory.result(b,0,1,true,now=at+5400)
        CruiseHistory.track(a,b,at+5400,10400)
        val page=CruiseHistory.page(null,CruiseProgress.uiSnapshot(b),at+5400)
        val result=page.previous!!
        assertEquals(at,result.startedAt)
        assertEquals(at+5400,result.finishedAt)
        assertEquals(5400,result.laps.single().ms)
        assertEquals("00:00:05",CruiseRoundTimes.duration(result.elapsedMs))
    }
    @Test fun unfinishedLegacyTaskAcquiresANewBoundaryOnlyAtTheNextReceipt() {
        val prior=state().put("completedInStep",1).put("runElapsedMs",1200)
            .put("runTimerAt",2200).put("runTimed",true).put("runTimingComplete",true)
        CruiseHistory.result(prior,0,1,false,now=2200)
        val b=copy(prior).put("completedInStep",2)
        CruiseHistory.result(b,0,2,false,now=3200)
        CruiseHistory.track(prior,b,3200)
        val c=copy(b).put("status","done").put("planStep",1).put("completedInStep",0).put("updatedAt",4400L)
        CruiseHistory.result(c,0,3,true,now=4400)
        CruiseHistory.track(b,c,4400)
        val last=CruiseLastRun.from(c)!!
        assertEquals(3,last.laps.single().first)
        assertEquals(1200L,last.laps.single().ms)
        assertEquals(3400L,last.elapsedMs)
    }
}
