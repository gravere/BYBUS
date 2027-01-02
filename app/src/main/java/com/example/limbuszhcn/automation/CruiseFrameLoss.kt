package com.example.limbuszhcn.automation

import org.json.JSONObject

/** No usable game surface must become a resumable pause, never a new launch. */
internal object CruiseFrameLoss {
    fun playable(raw: JSONObject) = com.lody.virtual.client.automation.LimbusPlayWindow.playable(raw)

    private const val KEY = "frameLossSince"
    private const val RENDER_FRESH_MS = 6_500L
    enum class Result { NONE, WAIT, RECOVER, PAUSE }

    fun rendering(raw: JSONObject, now: Long): Boolean {
        if (!raw.optBoolean("privateDisplay")) return true
        val rendered = raw.optLong("displayLastFrameElapsed", -1)
        // A renderer's own frame, not the observer JSON heartbeat, proves liveness.
        return raw.optLong("displayFrames") > 0 && rendered > 0 &&
            now-rendered in 0..RENDER_FRESH_MS
    }

    /** A presentation may draw while its window/buffer still belongs to a handoff.
     * Keep such snapshots for receipts and observation, not recovery authority. */
    fun usableForRecovery(raw: JSONObject, owned: Boolean): Boolean =
        owned && !raw.optBoolean("displayTransition")

    // The in-game Continue control is explicit, but a frozen private surface
    // can send fresh observer JSON. Require a real draw before reconciling input.
    fun usableForExplicitResume(raw: JSONObject, owned: Boolean, now: Long): Boolean =
        usableForRecovery(raw, owned) && rendering(raw, now) && !raw.optBoolean("touchActive")

    fun observe(s: JSONObject, usable: Boolean, now: Long, last: Long,
                grace: Long, notForeground: Boolean): Result {
        if (usable) {
            s.remove(KEY)
            return Result.NONE
        }
        if (now<=0 || s.optString("status") !in setOf("running","recovering")) return Result.NONE
        val floor = s.optLong("startedElapsed").takeIf { it in 1..now } ?: 1L
        val since = s.optLong(KEY).takeIf { it in floor..now } ?: (last.takeIf { it in floor..now } ?: now)
            .also { s.put(KEY,it) }
        val missingFor = now-since
        if (missingFor >= maxOf(grace, CruiseWaitClock.RESPONSE_LIMIT) && !s.has(CruiseTouch.KEY)) {
            // Keep any original pending gesture/transaction. Receipt and resume
            // reconciliation still own their results; don't infer process death.
            s.remove("takeoverRequested")
            s.put("status","paused").put("label","游戏画面长时间未恢复，任务已暂停，进度已保留")
            return Result.PAUSE
        }
        val recoverAfter = if (notForeground) minOf(grace,RENDER_FRESH_MS) else grace
        if (missingFor > recoverAfter) {
            // E.G.O acceleration holds the animation surface for up to 15s. The
            // observer can stop emitting UI frames before the touch lease ends.
            // Wait for this exact hold only. Never extend a paid action or the
            // frame watchdog itself, and never synthesize a successful input.
            val hold=s.optJSONObject("pending")
            if (hold?.optString("purpose")=="battle_ego_speed" && hold.optString("task").isNotBlank() &&
                hold.optString("task")==s.optString("id") && hold.optInt("pid")>0 &&
                hold.optInt("pid")==s.optJSONObject("checkpoint")?.optInt("pid") &&
                now-hold.optLong("createdAt") in 0L..com.lody.virtual.client.automation.LimbusGestureFrames.ANIMATION_LIMIT_MS.toLong()) {
                s.put("label","等待 E.G.O 动画结束")
                return Result.WAIT
            }
            if (s.optBoolean("takeoverRequested") && s.optString("status")=="recovering") return Result.WAIT
            CruiseTakeover.request(s,"等待游戏画面恢复")
            return Result.RECOVER
        }
        s.put("label","等待游戏加载")
        return Result.WAIT
    }
}
