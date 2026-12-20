package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Read-only entrance trial. Never loads or alters the user's saved cruise plan. */
internal object CruiseEntranceTrial {
    const val FILE = "entrance-qa-task.json"
    const val WINDOW_MS = 24_000L
    fun start(id: String, f: CruiseFrame, now: Long): JSONObject = JSONObject()
        .put("schema", 1).put("id", id).put("status", "running")
        .put("started", now).put("expires", now + WINDOW_MS).put("pid", f.pid)

    sealed interface Decision {
        data class Navigate(val action: CruiseBattle.Action) : Decision
        data class Stop(val reason: String) : Decision
        data object Wait : Decision
    }
    fun next(s: JSONObject, f: CruiseFrame?, now: Long, receipt: JSONObject?): Decision {
        if (now !in s.optLong("started") until s.optLong("expires")) return Decision.Stop("timeout")
        if (f == null) return Decision.Wait
        if (f.pid != s.optInt("pid")) return Decision.Stop("process_changed")
        if (f.raw.opt("focused") != true || f.raw.opt("privateDisplay") == true ||
            f.raw.optBoolean("touchActive") ||
            (f.raw.optJSONObject("lastUserInput")?.optLong("at") ?: 0) > s.optLong("started"))
            return Decision.Stop("manual_or_unfocused")
        if (CruiseEntranceSafety.protectedSurface(f)) return Decision.Stop("protected_surface")
        val pending = s.optJSONObject("pending")
        if (pending != null) {
            if (receipt?.optString("id") == pending.optString("id")) {
                if (!receipt.optBoolean("delivered")) return Decision.Stop("input_rejected")
                if (f.generation <= pending.optLong("generation")) return Decision.Wait
                s.remove("pending")
            } else {
                if (now > pending.optLong("expires") + 1_500L) return Decision.Stop("receipt_missing")
                return Decision.Wait
            }
        }
        if (CruisePlanRunner.mirrorEntranceReady(f)) return Decision.Stop("mirror_entrance")
        val action = CruisePlanRunner.goDrive(s, f, "mirror", now) ?: return Decision.Wait
        if (action.purpose != "plan_navigate" || action.dragX != 0.0 || action.dragY != 0.0 ||
            action.holdMs != 0 || !CruiseEntranceTargets.qaAllows(f, action.control))
            return Decision.Stop("unverified_control")
        if (s.optInt("clicks") >= 6) return Decision.Stop("navigation_bound")
        return Decision.Navigate(action)
    }
}
