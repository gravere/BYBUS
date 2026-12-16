package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** Exclude time behind a network overlay or a display handoff from gameplay deadlines. */
internal object CruiseWaitClock {
    const val RESPONSE_LIMIT = 120_000L
    private const val KEY = "networkWaitClock"

    fun observe(state: JSONObject, blocked: Boolean, now: Long) {
        var clock = state.optJSONObject(KEY)
        if (clock == null) {
            if (!blocked) return
            clock = JSONObject().put("spans", JSONArray())
            state.put(KEY, clock)
        }
        if (blocked) {
            if (!clock.has("open") || clock.optLong("open") > now) clock.put("open", now)
            return
        }
        if (!clock.has("open")) return
        val start = clock.getLong("open")
        clock.remove("open")
        if (start !in 0..now || start == now) return
        val spans = clock.optJSONArray("spans") ?: JSONArray()
        spans.put(JSONArray().put(start).put(now))
        while (spans.length() > 64) spans.remove(0)
        clock.put("spans", spans)
    }

    fun elapsed(state: JSONObject, since: Long, now: Long): Long {
        if (since < 0 || now < since) return 0
        val clock = state.optJSONObject(KEY) ?: return now - since
        val spans = clock.optJSONArray("spans") ?: JSONArray()
        var credited = 0L
        var end = since
        fun credit(start: Long, until: Long) {
            if (start < 0 || until < start || until > now) return
            val from = maxOf(since, start, end)
            if (until > from) { credited += until - from; end = until }
        }
        for (i in maxOf(0, spans.length() - 64) until spans.length()) {
            val span = spans.optJSONArray(i) ?: continue
            if (span.length() == 2) credit(span.optLong(0, -1), span.optLong(1, -1))
        }
        if (clock.has("open")) credit(clock.optLong("open", -1), now)
        return (now - since - credited).coerceAtLeast(0)
    }

    fun expired(state: JSONObject, since: Long, now: Long) = elapsed(state, since, now) > RESPONSE_LIMIT
}
