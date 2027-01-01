package com.example.limbuszhcn.automation

import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/** A segment ends at a confirmed result. A single receipt for consecutive battles
 * has one duration, never N invented per-battle durations. No plan or user data is saved. */
internal object CruiseRoundTimes {
    const val KEY = "runLaps"
    const val BASE = "runLapBase"
    const val MONOTONIC = "runTickRealtime"
    private const val MAX = 10000
    private val jobs = setOf("Experience", "Thread", "Mirror")
    data class Lap(val job: String, val first: Int, val count: Int, val ms: Long, val wall: Boolean = false) {
        val label: String get() {
            val title = when(job) { "Experience" -> "经验采光"; "Thread" -> "纺锤采光"; else -> "镜像迷宫" }
            return if (count == 1) "$title · 第 ${first} 轮"
                else "$title · 第 $first–${first+count-1} 轮合计"
        }
        fun json(): JSONArray = JSONArray().put(job).put(first).put(count).put(ms).put(wall)
    }
    fun duration(ms: Long): String {
        if (ms < 0) return "未记录"
        val seconds = ms / 1000
        return String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    }

    fun read(times: JSONArray?): List<Lap> = buildList {
        if (times == null) return@buildList
        for (i in maxOf(0,times.length()-MAX) until times.length()) {
            val row = times.optJSONArray(i) ?: continue
            val job = row.optString(0)
            val start = row.optInt(1)
            val count = row.optInt(2)
            val elapsed = row.optLong(3,-1)
            if (job in jobs && start > 0 && count > 0 && elapsed >= 0 && start.toLong()+count-1<=Int.MAX_VALUE)
                add(Lap(job,start,count,elapsed,row.optBoolean(4)))
        }
    }
    /** Called inside the same atomic write as runElapsedMs. Compare the persisted
     * receipt, not the current label, so reads, pauses and a repeated result are free. */
    fun track(previous: JSONObject?, state: JSONObject, elapsed: Long) {
        if (elapsed < 0 || state.has("historySegment")) return
        val steps = state.optJSONObject("plan")?.optJSONArray("steps") ?: return
        if (previous == null) {
            if (state.optInt("planStep")==0 && state.optInt("completedInStep")==0 && !state.has("stepResults"))
                state.put(BASE,elapsed)
            return
        }
        val step = previous.optInt("planStep")
        val job = steps.optJSONObject(step)?.optString("job") ?: return
        val result = state.optJSONObject("stepResults")?.optJSONObject(step.toString())
        val prior = previous.optJSONObject("stepResults")?.optJSONObject(step.toString())?.optInt("completed")
            ?: previous.optInt("completedInStep")
        val count = result?.optInt("completed") ?: prior
        val base = previous.optLong(BASE,-1L)
        if (count > prior && prior >= 0 && job in jobs && base in 0..elapsed) {
            val times = state.optJSONArray(KEY) ?: JSONArray().also { state.put(KEY,it) }
            if (times.length() >= MAX) times.remove(0)
            times.put(Lap(job,prior+1,count-prior,elapsed-base).json())
        }
        if (count > prior || state.optInt("planStep") != step) state.put(BASE,elapsed)
    }

    fun previous(state: JSONObject): List<Lap> {
        val saved = read(state.optJSONArray(KEY))
        if (saved.isNotEmpty()) return saved
        // Older builds retain only the timestamp at each step's last receipt.
        // Use only adjacent real bounds. Never attribute an unobserved step to the next one.
        val results = state.optJSONObject("stepResults") ?: return emptyList()
        val steps = state.optJSONObject("plan")?.optJSONArray("steps") ?: return emptyList()
        val end = state.optLong("updatedAt",Long.MAX_VALUE)
        return buildList {
            for (i in 0 until steps.length()) {
                val job = steps.optJSONObject(i)?.optString("job") ?: continue
                if (job !in jobs) continue
                val r = results.optJSONObject(i.toString()) ?: continue
                val count = r.optInt("completed")
                val at = r.optLong("at")
                val start = if (i == 0) state.optLong("startedAt") else results.optJSONObject((i-1).toString())?.optLong("at") ?: 0L
                if (r.optString("status")=="success" && count > 0 && start > 0 && at in start..end)
                    add(Lap(job,1,count,at-start,true))
            }
        }
    }
}
