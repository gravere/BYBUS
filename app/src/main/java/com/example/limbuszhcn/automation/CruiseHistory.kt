package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/** Durable, bounded outcome records; no inventory, credentials or scene snapshots. */
internal object CruiseHistory {
    const val FILE="task-history.json"
    data class Entry(val key:String,val title:String,val status:String,val reason:String,val completed:Int,val target:Int,val at:Long,
        val startedAt:Long=0,val elapsedMs:Long=-1,val timerAt:Long=0,val timed:Boolean=false,val runStatus:String="")
    data class Run(val number:Int,val steps:List<Entry>) {
        val state:String get()=if(steps.any{it.status=="failed"})"failed" else steps.first().runStatus.takeIf{it.isNotBlank()}?:when {
            steps.any{it.status=="paused"}->"paused";steps.any{it.status=="running"}->"running"
            steps.any{it.status=="failed"}->"failed";steps.all{it.status=="success"}->"done";else->"ended"
        }
        fun elapsed(now:Long):Long {
            val e=steps.maxBy{it.timerAt}
            return if(e.elapsedMs<0)-1 else e.elapsedMs+if(e.timed)(now-e.timerAt).coerceAtLeast(0) else 0
        }
    }
    private val timedStates=setOf("waiting","running","recovering")
    private fun historyKey(s:JSONObject)=s.optString("historySegment").ifBlank{s.optString("id")}
    fun track(previous:JSONObject?,s:JSONObject,now:Long, tick: Long? = null) {
        val prior = previous?.takeIf { historyKey(it) == historyKey(s) }
        val complete = prior?.optBoolean("runTimingComplete") ?: true
        var elapsed = if (complete) prior?.optLong("runElapsedMs",0) ?: 0L else -1L
        if (complete && prior != null && prior.optBoolean("runTimed") &&
            prior.optString("hostSession") == s.optString("hostSession")) {
            val previousTick = prior.optLong(CruiseRoundTimes.MONOTONIC,-1)
            val delta = if (tick != null && previousTick >= 0) tick - previousTick
                else now - prior.optLong("runTimerAt", now)
            elapsed += delta.coerceAtLeast(0L)
        }
        if (tick != null) s.put(CruiseRoundTimes.MONOTONIC,tick)
        s.put("runTimingComplete",complete).put("runElapsedMs",elapsed).put("runTimerAt",now)
            .put("runTimed",complete && s.optString("status") in timedStates)
        CruiseRoundTimes.track(prior, s, elapsed)
    }
    private fun rows(a:JSONArray?)=(0 until (a?.length()?:0)).mapNotNull{a!!.optJSONObject(it)}
    fun result(s:JSONObject,index:Int,completed:Int,finished:Boolean,reason:String="",now:Long=System.currentTimeMillis()) {
        val results=s.optJSONObject("stepResults")?:JSONObject().also{s.put("stepResults",it)}
        results.put(index.toString(),JSONObject().put("completed",completed).put("status",if(finished)"success" else if(reason.isNotBlank())"stopped" else "running")
            .put("reason",reason).put("at",now))
    }
    fun project(s:JSONObject,now:Long):List<JSONObject> {
        val id=historyKey(s);if(id.isBlank())return emptyList()
        val plan=runCatching{AutomationPlan.parse(s.getJSONObject("plan"))}.getOrNull()
        val current=s.optInt("planStep");val phase=s.optString("status")
        val total=plan?.steps?.size?:1
        return (0 until total).map {i->
            val step=plan?.steps?.get(i);val result=s.optJSONObject("stepResults")?.optJSONObject(i.toString())
            val title=when {
                s.has("historySegment")->"既有探索 · 单回合验收"
                step?.job==AutomationJob.RefillEnergy&&step.options.optString("source")=="boxes"->"使用脑啡肽盒子"
                step!=null->step.job.title
                s.optBoolean("inventoryOnly")->"读取观测数据"
                s.optBoolean("catalogOnly")->"读取采光关卡"
                s.optBoolean("syncOnly")||s.optBoolean("teamSyncOnly")->"同步游戏编队"
                else->"自动战斗"
            }
            val status=when {
                result?.optString("status") in setOf("success","stopped")->result!!.getString("status")
                plan!=null&&i<current->"success"
                phase=="ended"&&s.has("planStoppedAt")&&i>s.getInt("planStoppedAt")->"pending"
                i>current->"pending"
                phase=="done"&&plan==null->"success"
                phase=="ended"&&s.optString("failureReason").isNotBlank()->"failed"
                phase=="ended"->"stopped"
                phase=="paused"->"paused"
                else->"running"
            }
            val reason=when(status) {
                "failed"->s.optString("failureReason")
                "paused"->s.optString("label").removeSuffix("，已暂停")
                "stopped"->result?.optString("reason")?.takeIf{it.isNotBlank()}?:s.optString("stopReason","手动结束")
                else->""
            }.take(160)
            val stock=step?.job==AutomationJob.MakeModules&&step.options.optInt("targetStock")>0
            val target=if(stock)1 else step?.count?:1
            val completed=if(stock)if(status=="success")1 else 0 else result?.optInt("completed")?:if(status=="success")target else if(i==current)s.optInt("completedInStep") else 0
            JSONObject().put("key","$id:$i").put("title",title).put("status",status).put("reason",reason)
                .put("completed",completed).put("target",if(step?.options?.optBoolean("repeatUntilNoReward")==true)0 else target)
                .put("at",result?.optLong("at")?:s.optLong("updatedAt",s.optLong("startedAt",now)))
                .put("startedAt",s.optLong("startedAt")).put("runElapsedMs",s.optLong("runElapsedMs",-1))
                .put("runTimerAt",s.optLong("runTimerAt")).put("runTimed",s.optBoolean("runTimed"))
                .put("runStatus",phase)
        }
    }
    fun update(old:JSONObject?,s:JSONObject,now:Long):JSONObject? {
        val previous=rows(old?.optJSONArray("entries"))
        val incoming=project(s,now)
        if(incoming.isEmpty())return null
        val kept=previous.filter {now-it.optLong("at") in 0..7*24*60*60*1000L}.associateBy{it.optString("key")}.toMutableMap()
        for(item in incoming) {
            val before=kept[item.getString("key")]
            // Polling and label changes are not new events; don't move timestamps on every tick.
            val unchanged=before!=null&&listOf("title","status","reason","completed","target","runStatus","runTimed").all{before.opt(it)==item.opt(it)}
            if(unchanged&&item.optLong("runTimerAt")-before!!.optLong("runTimerAt")<5000)continue
            if(before!=null)item.put("at",if(unchanged)before.optLong("at") else now)
            kept[item.getString("key")]=item
        }
        val entries=kept.values.sortedWith(compareBy<JSONObject>{it.optLong("at")}.thenBy{it.optString("key")}).takeLast(500)
        val value=JSONObject().put("schema",1).put("entries",JSONArray(entries))
        // A standalone navigator or a roster sync must not displace a paid plan receipt.
        val last = CruiseLastRun.from(s)?.json() ?: old?.optJSONObject(CruiseLastRun.KEY)
        if (last != null) value.put(CruiseLastRun.KEY, last)
        return value.takeUnless{it.toString()==old?.toString()}
    }
    data class Page(val today: List<Entry> = emptyList(), val previous: CruiseLastRun? = null,
        val liveId: String? = null, val laps: List<CruiseRoundTimes.Lap> = emptyList())

    fun page(source: JSONObject?, task: JSONObject?, now: Long = System.currentTimeMillis()): Page {
        // b454 and older still hold their most recent full receipt in cruise.json.
        // Read it without writing or restarting a task on an app upgrade.
        val last = CruiseLastRun.from(task) ?: CruiseLastRun.read(source?.optJSONObject(CruiseLastRun.KEY))
        val live = task?.takeIf { it.optString("status") in timedStates || it.optString("status") == "paused" }
        return Page(today(source, now, task), last, live?.let(::historyKey), CruiseRoundTimes.read(live?.optJSONArray(CruiseRoundTimes.KEY)))
    }

    fun today(source: JSONObject?, now: Long = System.currentTimeMillis(), task: JSONObject? = null): List<Entry> {
        val start = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val all = rows(source?.optJSONArray("entries"))
        val live = task?.takeIf { it.optString("status") in timedStates || it.optString("status") == "paused" }
            ?.let(::historyKey)?.takeIf(String::isNotBlank)
        fun key(row: JSONObject) = row.optString("key").substringBeforeLast(':')
        // History is append-only evidence. Only the current task can stay live past
        // midnight. A replaced waiting task must neither resurface nor keep ticking.
        val visible = all.asSequence().filter { it.optLong("at") in start..now || key(it) == live }
            .map(::key).toSet()
        return all.filter { key(it) in visible }.sortedByDescending { it.optLong("at") }.map { row ->
            val current = key(row) == live
            val phase = row.optString("runStatus")
            val archived = !current && (phase in timedStates || phase == "paused" || row.optBoolean("runTimed"))
            val step = row.optString("status")
            val interrupted = archived && (step == "running" || step == "paused")
            Entry(row.optString("key"), row.optString("title"), if (interrupted) "stopped" else step,
                if (interrupted) "" else row.optString("reason"), row.optInt("completed"), row.optInt("target"), row.optLong("at"),
                row.optLong("startedAt"), row.optLong("runElapsedMs", -1), row.optLong("runTimerAt"),
                current && task?.optString("status") in timedStates && row.optBoolean("runTimed"),
                if (archived) "ended" else phase)
        }
    }
    fun runs(entries:List<Entry>):List<Run> = entries.groupBy{it.key.substringBeforeLast(':')}.values
        .sortedBy{list->list.minOf{it.startedAt.takeIf{n->n>0}?:it.at}}
        .mapIndexed{i,list->Run(i+1,list.sortedBy{it.key.substringAfterLast(':').toIntOrNull()?:0})}.reversed()
}
