package com.example.limbuszhcn.automation

import kotlin.math.floor
import kotlin.math.sqrt

/** One strategy, scenario and device condition. Never combine unrelated versions or devices. */
internal data class MirrorBenchmarkScope(
    val strategyRevision:String,
    val scenarioRevision:String,
    val deviceConditions:String
) {
    init {require(listOf(strategyRevision,scenarioRevision,deviceConditions).all {it.isNotBlank()&&it.length<=256})}
}

internal enum class MirrorRunOutcome { Completed, Defeated, Stalled, ProcessExit, UserStopped, Unresolved }
internal enum class MirrorEvidence { NoRecords, Limited, Observed, StableOnThisDevice }

/** Values come from confirmed observations. null means unknown, never an implicit zero. */
internal data class MirrorRunRecord(
    val id:String,
    val sessionId:String,
    val scope:MirrorBenchmarkScope,
    val endedAtMillis:Long,
    val outcome:MirrorRunOutcome,
    val wallMillis:Long?,
    val pausedMillis:Long=0,
    val manualTakeovers:Int=0,
    val passExperience:Long?=null,
    val modulesSpent:Long?=null,
    val starlightDelta:Long?=null
) {
    init {
        require(id.isNotBlank()&&sessionId.isNotBlank()&&id.length<=128&&sessionId.length<=128)
        require(endedAtMillis>=0 && manualTakeovers>=0 && pausedMillis>=0)
        require(wallMillis==null||wallMillis>0 && pausedMillis<=wallMillis)
        require(passExperience==null||passExperience>=0)
        require(modulesSpent==null||modulesSpent>=0)
        // A completion with no confirmed reward is still an unresolved attempt.
        require(outcome!=MirrorRunOutcome.Completed || passExperience!=null)
    }
    val unattended:Boolean get()=outcome==MirrorRunOutcome.Completed && manualTakeovers==0 && pausedMillis==0L
    val resolved:Boolean get()=outcome!=MirrorRunOutcome.Unresolved && wallMillis!=null
}

internal data class MirrorBenchmarkResult(
    val attempts:Int,
    val completed:Int,
    val unattendedCompleted:Int,
    val outcomeCounts:Map<MirrorRunOutcome,Int>,
    val evidence:MirrorEvidence,
    val unattendedRate:Double?,
    val unattendedLower95:Double?,
    val medianCompletedMillis:Double?,
    val p90CompletedMillis:Double?,
    val passExperiencePerHour:Double?,
    val passExperiencePerModule:Double?,
    val netStarlightPerAttempt:Double?,
    val totalConfirmedModules:Double?,
    val unresolved:Int,
    val pausedAttempts:Int,
    val manualTakeovers:Long,
    val recentUnattendedFailures:Int
)

/** Local calculation only. No uploads, invented ratings or claim that an imported team was tested. */
internal object MirrorBenchmark {
    fun evaluate(scope:MirrorBenchmarkScope,records:List<MirrorRunRecord>,capabilitiesCurrent:Boolean):MirrorBenchmarkResult {
        require(records.size<=100_000)
        require(records.all {it.scope==scope}) {"不同版本、方案或设备条件的记录必须分开统计"}
        require(records.map {it.id}.toSet().size==records.size) {"运行记录重复，不能重复计分"}
        val count=records.size
        val unattended=records.count {it.unattended}
        val unresolved=records.count {!it.resolved}
        val recent=records.sortedWith(compareBy<MirrorRunRecord> {it.endedAtMillis}.thenBy {it.id}).takeLast(20)
        val recentFailures=recent.count {!it.unattended||!it.resolved}
        val lower=if(count>0)wilsonLower95(unattended,count) else null
        val enoughEvidence=count>=100 && unresolved==0 && records.map {it.sessionId}.distinct().size>=3
        val evidence=when {
            count==0->MirrorEvidence.NoRecords
            count<30->MirrorEvidence.Limited
            enoughEvidence && lower!!>=0.95 && recentFailures==0 && capabilitiesCurrent->MirrorEvidence.StableOnThisDevice
            else->MirrorEvidence.Observed
        }
        val times=records.filter {it.unattended&&it.wallMillis!=null}.map {it.wallMillis!!.toDouble()}.sorted()
        val totalWall=if(count>0&&records.all {it.wallMillis!=null}) records.sumOf {it.wallMillis!!.toDouble()} else null
        val totalXp=if(count>0&&records.all {it.passExperience!=null}) records.sumOf {it.passExperience!!.toDouble()} else null
        val modules=if(count>0&&records.all {it.modulesSpent!=null}) records.sumOf {it.modulesSpent!!.toDouble()} else null
        val star=if(count>0&&records.all {it.starlightDelta!=null}) records.sumOf {it.starlightDelta!!.toDouble()}/count else null
        return MirrorBenchmarkResult(count,records.count {it.outcome==MirrorRunOutcome.Completed},unattended,
            MirrorRunOutcome.entries.associateWith {outcome->records.count {it.outcome==outcome}},evidence,
            if(count>0)unattended.toDouble()/count else null,lower,
            percentile(times,0.5),if(times.size>=20)percentile(times,0.9) else null,
            if(unresolved==0&&totalXp!=null&&totalWall!=null)totalXp*3_600_000.0/totalWall else null,
            if(unresolved==0&&totalXp!=null&&modules!=null&&modules>0)totalXp/modules else null,
            if(unresolved==0)star else null,modules,unresolved,records.count {it.pausedMillis>0},records.sumOf {it.manualTakeovers.toLong()},recentFailures)
    }

    /** Two-sided 95% Wilson lower endpoint (not a guarantee or a community star rating). */
    fun wilsonLower95(successes:Int,count:Int):Double {
        require(count>0&&successes in 0..count)
        val z=1.959963984540054
        val n=count.toDouble();val p=successes/n;val z2=z*z
        return ((p+z2/(2*n)-z*sqrt(p*(1-p)/n+z2/(4*n*n)))/(1+z2/n)).coerceIn(0.0,1.0)
    }

    private fun percentile(sorted:List<Double>,fraction:Double):Double? {
        if(sorted.isEmpty())return null
        val index=(sorted.size-1)*fraction;val lo=floor(index).toInt();val hi=(lo+1).coerceAtMost(sorted.lastIndex)
        return sorted[lo]+(sorted[hi]-sorted[lo])*(index-lo)
    }
}
