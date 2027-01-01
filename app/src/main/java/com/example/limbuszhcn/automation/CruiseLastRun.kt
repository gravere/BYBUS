package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** One local receipt kept independently of the daily activity list. Never stores the plan,
 * raw inventory, game session, IDs, credentials or the user's formation. */
internal data class CruiseLastRun(
    val startedAt: Long,
    val finishedAt: Long,
    val elapsedMs: Long,
    val status: String,
    val battles: List<Pair<String, String>>,
    val spent: List<Pair<String, String>>,
    val gains: List<Pair<String, String>>,
    val laps: List<CruiseRoundTimes.Lap> = emptyList()
) {
    fun json(): JSONObject = JSONObject()
        .put("startedAt", startedAt).put("finishedAt", finishedAt)
        .put("elapsedMs", elapsedMs).put("status", status)
        .put("battles", encode(battles)).put("spent", encode(spent)).put("gains", encode(gains))
        .put(CruiseRoundTimes.KEY, JSONArray(laps.map { it.json() }))

    companion object {
        const val KEY = "lastPlanResult"
        private const val MAX_ROWS = 512
        private fun encode(rows: List<Pair<String, String>>) = JSONArray().apply {
            for ((name, value) in rows.take(MAX_ROWS)) put(JSONArray().put(name.take(112)).put(value.take(96)))
        }

        private fun decode(array: JSONArray?) = buildList {
            if (array == null) return@buildList
            for (i in 0 until minOf(array.length(), MAX_ROWS)) {
                val pair = array.optJSONArray(i) ?: continue
                val label = pair.opt(0) as? String ?: continue
                val value = pair.opt(1) as? String ?: continue
                if (label.isNotBlank() && value.isNotBlank()) add(label.take(112) to value.take(96))
            }
        }

        fun read(row: JSONObject?): CruiseLastRun? {
            if (row == null || row.optString("status") !in setOf("done", "ended", "failed")) return null
            return CruiseLastRun(row.optLong("startedAt"), row.optLong("finishedAt"),
                row.optLong("elapsedMs", -1), row.getString("status"), decode(row.optJSONArray("battles")),
                decode(row.optJSONArray("spent")), decode(row.optJSONArray("gains")),
                CruiseRoundTimes.read(row.optJSONArray(CruiseRoundTimes.KEY)))
        }

        private fun count(s: JSONObject, key: String): Long? = when (val raw = s.opt(key)) {
            is Int -> raw.toLong()
            is Long -> raw
            else -> null
        }?.takeIf { it >= 0 }

        /** Amounts are cumulative *confirmed* counters. Never add the supply subtotals,
         * a quoted price or a reservation to the same debit a second time. */
        fun from(s: JSONObject?): CruiseLastRun? {
            if (s == null || s.optString("status") !in setOf("done", "ended", "failed") ||
                s.optBoolean("smartOnly") || s.has("historySegment")) return null
            val steps = s.optJSONObject("plan")?.optJSONArray("steps") ?: return null
            if (steps.length() == 0 || (0 until steps.length()).all {
                    val step = steps.optJSONObject(it)
                    step == null || step.optString("job") == "Battle" ||
                        step.optJSONObject("options")?.optBoolean(CruiseSettlementConsent.PREVIEW) == true
                }) return null

            val battles = buildList {
                val results = s.optJSONObject("stepResults")
                for (i in 0 until steps.length()) {
                    val job = steps.optJSONObject(i)?.optString("job")
                    val name = when (job) {
                        "Experience" -> "经验采光"
                        "Thread" -> "纺锤采光"
                        "Mirror" -> "镜像迷宫"
                        else -> continue
                    }
                    val result = results?.optJSONObject(i.toString()) ?: continue
                    val done = count(result, "completed") ?: continue
                    if (done > 0) add(name to if (job == "Mirror") "$done 轮" else "$done 次")
                }
            }
            val spent = buildList {
                fun row(key: String, label: String, unit: String = "", includeZero: Boolean = false) {
                    val n = count(s, key) ?: return
                    if (n > 0 || includeZero) add(label to "$n$unit")
                }
                row("lunacyUsed", "狂气", includeZero = true)
                row("modulesUsed", "模块", " 个", includeZero = true)
                row("boxesUsed", "脑啡肽盒子", " 个")
                row("moduleEnergySpent", "制作模块消耗的脑啡肽")
                row("weeklyBonusesUsed", "每周加成", " 次")
                row("observationSpent", "饰品观测", " 星芒")
                row("packObservationTotal", "卡包观测", " 星芒")
                row(CruiseSettlementConsent.SPENT, "结算净扣", " 星芒")
            }
            val gains = buildList {
                count(s, "modulesMade")?.takeIf { it > 0 }?.let { add("制作模块" to "+$it 个") }
                addAll(CruiseEarnings.summary(s))
                count(s, "latestStarlight")?.let { add("本轮结算后星芒" to it.toString()) }
            }
            val state = if (s.optString("failureReason").isNotBlank()) "failed" else s.getString("status")
            return CruiseLastRun(s.optLong("startedAt"), s.optLong("updatedAt").takeIf { it > 0 }
                ?: s.optLong("runTimerAt"), s.optLong("runElapsedMs", -1), state, battles, spent, gains,
                CruiseRoundTimes.previous(s))
        }

        fun moduleReceipt(state: JSONObject, receipt: JSONObject) {
            val quantity = count(receipt, "quantity") ?: if (!receipt.has("quantity")) 1L else return
            val energy = count(receipt, "cost") ?: return
            if (quantity <= 0 || energy <= 0) return
            state.put("modulesMade", state.optLong("modulesMade") + quantity)
            state.put("moduleEnergySpent", state.optLong("moduleEnergySpent") + energy)
        }
    }
}
