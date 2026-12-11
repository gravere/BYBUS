package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Stop a recovery loop after independent rejections of the same shop navigation. */
internal object CruiseShopOcclusion {
    const val KEY = "shopOcclusion"
    private const val LIMIT = 3
    private const val RESET_AFTER_MS = 30_000L

    fun rejected(
        state: JSONObject, frame: CruiseFrame, pending: JSONObject, receipt: JSONObject, now: Long
    ): Boolean {
        val id = pending.optString("id")
        if (id.isEmpty() || id != receipt.optString("id")) return false
        if (receipt.optBoolean("delivered")) {
            state.remove(KEY)
            return false
        }
        val path = pending.optString("path")
        val generation = pending.optLong("generation", -1)
        val display = pending.optLong("displayEpoch", -1)
        if (pending.optString("purpose") != "plan_navigate" ||
            receipt.optString("reason") != "occluded" ||
            receipt.opt("attempted") != false || receipt.opt("delivered") != false ||
            pending.optInt("pid") != frame.pid || generation <= 0 || frame.generation < generation ||
            display < 0 || display != frame.raw.optLong("displayEpoch", -1) ||
            frame.raw.optBoolean("truncated") || frame.raw.optBoolean("displayTransition") ||
            frame.raw.optBoolean("touchActive") || (frame.raw.optJSONObject("lastUserInput")?.optLong("at") ?: 0) > pending.optLong("createdAt") ||
            path.isBlank() || path.length > 2048 || !CruiseShop.present(frame) ||
            frame.raw.optJSONObject("battle")?.optBoolean("active") == true) return false

        val visit = "${state.optInt("planStep")}:${state.optInt("completedInStep")}:${state.optString("shopVisit").take(48)}"
        val previous = state.optJSONObject(KEY)
        if (previous?.optString("id") == id) return false
        val same = previous != null && previous.optString("path") == path &&
            previous.optInt("pid") == frame.pid && previous.optLong("displayEpoch") == display &&
            previous.optString("visit") == visit && now - previous.optLong("at") in 0..RESET_AFTER_MS
        if (same && generation <= previous!!.optLong("generation")) return false
        val count = if (same) previous!!.optInt("attempts").coerceIn(0, LIMIT) + 1 else 1
        val record = JSONObject().put("id",id).put("path",path).put("visit",visit)
            .put("pid",frame.pid).put("displayEpoch",display).put("generation",generation).put("at",now)
            .put("attempts",count.coerceAtMost(LIMIT))
        receipt.optJSONObject("occlusionEvidence")?.let { record.put("evidence",it) }
        state.put(KEY,record)
        if (count < LIMIT) return false
        // The raycast rejected DOWN. Preserve spend/receipt journals for ordinary resumption.
        state.put("status","paused").put("label","商店控件反复被遮挡，已暂停")
        state.remove("takeoverRequested")
        return true
    }
}
