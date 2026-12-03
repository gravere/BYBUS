package com.example.limbuszhcn.automation

import org.junit.Assert.*
import org.junit.Test

/** Synthetic arithmetic fixtures only; these are not results from any real game team. */
class MirrorBenchmarkTest {
    private val scope=MirrorBenchmarkScope("strategy-v1","rules-v1","device-a-fps60")
    private fun run(n:Int)=MirrorRunRecord("run-$n","session-${n/34}",scope,n.toLong(),MirrorRunOutcome.Completed,
        20*60_000L,passExperience=100,modulesSpent=5,starlightDelta=0)

    @Test fun smallPerfectSamplesCannotEarnStableBadge() {
        assertEquals(0.7224672,MirrorBenchmark.wilsonLower95(10,10),0.000001)
        assertEquals(0.9630065,MirrorBenchmark.wilsonLower95(100,100),0.000001)
        val few=MirrorBenchmark.evaluate(scope,(0 until 10).map(::run),true)
        assertEquals(MirrorEvidence.Limited,few.evidence)
        assertNull(few.p90CompletedMillis)
        val many=(0 until 100).map(::run)
        assertEquals(MirrorEvidence.StableOnThisDevice,MirrorBenchmark.evaluate(scope,many,true).evidence)
        assertEquals(MirrorEvidence.Observed,MirrorBenchmark.evaluate(scope,many,false).evidence)
        assertEquals(MirrorEvidence.Observed,MirrorBenchmark.evaluate(scope,many.map {it.copy(sessionId="one")},true).evidence)
    }
    @Test fun failuresAndPausesRemainInEfficiencyAndCompletionDenominators() {
        val failed=run(2).copy(outcome=MirrorRunOutcome.Defeated,wallMillis=10*60_000L,passExperience=0)
        val paused=run(3).copy(wallMillis=30*60_000L,pausedMillis=10*60_000L)
        val report=MirrorBenchmark.evaluate(scope,listOf(run(1),failed,paused),true)
        assertEquals(3,report.attempts);assertEquals(1,report.unattendedCompleted)
        assertEquals(1.0/3,report.unattendedRate!!,0.00001)
        assertEquals(200.0,report.passExperiencePerHour!!,0.00001)
        assertEquals(200.0/15,report.passExperiencePerModule!!,0.00001)
        assertEquals(1,report.pausedAttempts)
    }
    @Test fun missingValuesAndZeroCostAreNotFabricatedMetrics() {
        val empty=MirrorBenchmark.evaluate(scope,emptyList(),true)
        assertEquals(MirrorEvidence.NoRecords,empty.evidence);assertNull(empty.passExperiencePerHour)
        val unknown=run(2).copy(outcome=MirrorRunOutcome.Unresolved,wallMillis=null,passExperience=null,modulesSpent=null)
        val report=MirrorBenchmark.evaluate(scope,listOf(run(1),unknown),true)
        assertNull(report.passExperiencePerHour);assertNull(report.passExperiencePerModule);assertEquals(1,report.unresolved)
        assertNull(MirrorBenchmark.evaluate(scope,listOf(run(1).copy(modulesSpent=0)),true).passExperiencePerModule)
        val partial=MirrorBenchmark.evaluate(scope,listOf(run(1).copy(outcome=MirrorRunOutcome.Unresolved)),true)
        assertNull(partial.passExperiencePerHour);assertNull(partial.passExperiencePerModule);assertNull(partial.netStarlightPerAttempt)
        assertThrows(IllegalArgumentException::class.java){run(1).copy(passExperience=null)}
    }
    @Test fun mixedConditionsDuplicatesAndNewFailuresCannotKeepGoodBadges() {
        assertThrows(IllegalArgumentException::class.java){MirrorBenchmark.evaluate(scope,listOf(run(1),run(1)),true)}
        assertThrows(IllegalArgumentException::class.java){MirrorBenchmark.evaluate(scope,listOf(run(1).copy(scope=scope.copy(scenarioRevision="new"))),true)}
        val runs=(0 until 200).map(::run)+run(201).copy(outcome=MirrorRunOutcome.Stalled,passExperience=0)
        val report=MirrorBenchmark.evaluate(scope,runs,true)
        assertTrue(report.unattendedLower95!!>0.95)
        assertEquals(MirrorEvidence.Observed,report.evidence)
        assertEquals(1,report.recentUnattendedFailures)
    }
}
