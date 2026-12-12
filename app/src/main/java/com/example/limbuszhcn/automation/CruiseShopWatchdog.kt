package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** Fresh frames and delivered touches do not establish shop progress. */
internal object CruiseShopWatchdog {
    const val KEY = "shopWatchdog"
    private const val LIMIT = 120_000L
    private const val MAX_MILESTONES = 64
    private val counters = listOf("spent", "bought", "fused", "sold", "enhanced", "refresh", "keywordRefresh",
        "healDone", "fusionDone", "sellDone", "enhanceDone", "restock", "search", "skill", "exchanged", "skillSearchDone")
    private val txFields = listOf("kind", "phase", "gift", "target", "personality", "entry")
    private val panels = setOf("Dungeon.Shop.MirrorDungeonShopUIController", "Dungeon.Shop.EgoGiftPurchasePopupUI",
        "EGOGift.EgoGiftCombinePanelUI", "EGOGift.EgoGiftCombineConfirmUI")

    fun observe(task: JSONObject, frame: CruiseFrame, shopVisible: Boolean, blocked: Boolean, now: Long): Boolean {
        if (task.optString("id").isBlank() || task.optString("status") !in setOf("running", "recovering")) return false
        val tx = task.optJSONObject("shopTransaction")
        // A stale, unsent journal may outlive the shop. Never interrupt a
        // positively identified battle just because that journal is present.
        if (!shopVisible && frame.raw.optJSONObject("battle")?.optBoolean("active") == true) {
            task.remove(KEY)
            return false
        }
        if (!shopVisible && tx == null && !blocked) {
            task.remove(KEY)
            return false
        }
        if (!shopVisible && tx == null && !task.has(KEY)) return false
        val visit = "${task.optInt("planStep")}:${task.optInt("completedInStep")}:${task.optString("shopVisit").take(48)}"
        val saved = task.optJSONObject(KEY)
        val watch = saved?.takeIf { it.optString("visit") == visit && it.optLong("since", -1) in 0..now }
            ?: JSONObject().put("visit", visit).put("since", now).put("milestones", JSONArray()).also { task.put(KEY, it) }
        if (blocked) return false
        val progress = task.optJSONObject("shopProgress")
        val models = frame.raw.optJSONArray("models")
        val shown = (0 until minOf(models?.length() ?: 0, 512)).mapNotNull { models?.optJSONObject(it) }
            .filter { it.optString("type") in panels }.map { it.optString("type") + ":" +
                it.has("confirm") + ":" + it.optBoolean("shopMode") }.toSortedSet()
        val milestone = buildString {
            append(shown.joinToString(","))
            for (key in counters) append('|').append(progress?.optString(key)?.take(20).orEmpty())
            for (key in txFields) append('|').append(tx?.optString(key)?.take(28).orEmpty())
        }
        val seen = watch.optJSONArray("milestones") ?: JSONArray().also { watch.put("milestones", it) }
        if (seen.length() < MAX_MILESTONES && (0 until seen.length()).none { seen.optString(it) == milestone }) {
            seen.put(milestone)
            watch.put("since", now)
        }
        val idle = CruiseWaitClock.elapsed(task, watch.optLong("since"), now)
        if (idle < LIMIT || task.has("pending")) return false
        // Keep the payment/confirmation journal and stop before another dispatch.
        watch.put("pausedAt", now).put("idleMs", idle)
        val reason = when (tx?.optString("kind")) {
            "buy" -> if (tx.optString("phase") == "sent") "等待购买到账" else "等待商品确认"
            "fusion" -> if (tx.optString("phase") == "sent") "等待合成到账" else "等待合成材料"
            "enhance" -> "等待强化"
            "sell" -> "等待出售"
            "skill", "skillSearch" -> "等待技能替换"
            "refresh", "keywordRefresh" -> "等待刷新"
            "heal" -> "等待治疗"
            else -> when {
                shown.any { it.startsWith("EGOGift.EgoGiftCombine") } -> "合成台未退出"
                progress?.has("productScroll") == true -> "商品列表未到位"
                else -> "未确认商店进展"
            }
        }
        task.put("status", "paused").put("label", "商店超时：${reason}（2 分钟）")
        task.remove("takeoverRequested")
        return true
    }
}
