package com.example.limbuszhcn.automation

import org.json.JSONObject

/** The entrance reports a weekly balance. Only a confirmed claim contributes gains. */
internal object CruiseMirrorEarnings {
    private val metrics = listOf(
        "projectionGain" to "镜像投影度",
        "passGain" to "迷宫通行证经验",
        "accountGain" to "迷宫账号经验"
    )
    private val counter = Regex("""([0-9]{1,9})\s*/\s*([0-9]{1,9})""")

    fun entrance(state: JSONObject, panel: JSONObject?) {
        val raw = panel?.opt("weeklyProjection") as? String ?: return
        if (raw.length > 32) return
        val result = counter.matchEntire(raw.trim()) ?: return
        val current = result.groupValues[1].toInt()
        val limit = result.groupValues[2].toInt()
        if (limit > 0 && current <= limit) state.put("weeklyProjection", "$current / $limit")
    }

    /** Save the selection at the actual receive action, after bonus and cost checks. */
    fun capture(tx: JSONObject, panel: JSONObject) {
        val quote = JSONObject()
        for ((field, _) in metrics) {
            val amount = panel.opt(field) as? Int ?: continue
            if (amount >= 0) quote.put(field, amount)
        }
        tx.put("mirrorGrants", quote)
    }

    /** Invoked at the same commit point as module accounting, after save closure,
     * balance reconciliation and any delayed notices. Never issues an input. */
    fun settle(state: JSONObject, tx: JSONObject, panel: JSONObject?) {
        if (tx.optString("phase") != "sent" || !tx.optBoolean("observed")) return
        val quote = tx.optJSONObject("mirrorGrants") ?: return
        val totals = state.optJSONObject("mirrorEarnings") ?: JSONObject()
        val claim = listOf(tx.optInt("previousPid", tx.optInt("pid")), tx.optLong("claimGeneration"),
            tx.optLong("reviewGeneration"), tx.optLong("at")).joinToString(":")
        if (totals.optString("lastClaim") == claim) return
        totals.put("lastClaim", claim)
        totals.put("claims", totals.optLong("claims") + 1)
        for ((field, _) in metrics) {
            val value = quote.opt(field) as? Int ?: continue
            if (value < 0) continue
            totals.put(field, totals.optLong(field) + value)
            val samples = field + "Samples"
            totals.put(samples, totals.optLong(samples) + 1)
        }
        state.put("mirrorEarnings", totals)
        // Don't carry the pre-claim value over a reward or weekly reset.
        state.remove("weeklyProjection")
        if (panel?.opt("running") == false) entrance(state, panel)
    }

    fun summary(state: JSONObject): List<Pair<String, String>> = buildList {
        val totals = state.optJSONObject("mirrorEarnings")
        if (totals != null) {
            for ((field, label) in metrics) {
                if (!totals.has(field)) continue
                val partial = totals.optLong(field + "Samples") < totals.optLong("claims")
                add((if (partial) "$label（已核对）" else label) to "+${totals.optLong(field)} 点")
            }
        }
        state.optString("weeklyProjection").takeIf { it.length <= 32 && counter.matches(it) }
            ?.let { add("本周投影进度" to it) }
        if (state.has("weeklyBonusesUsed")) add("已用周常加成" to "${state.optInt("weeklyBonusesUsed")} 次")
    }
}
