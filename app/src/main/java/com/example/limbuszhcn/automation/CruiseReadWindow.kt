package com.example.limbuszhcn.automation

import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

/** Applies only to the read side of a tick. No planner, receipt or input is retried. */
internal class CruiseReadWindow {
    private var task:String?=null
    private var first=0L
    private var failedAt=0L
    private var attempts=0
    fun retry(id:String,now:Long,error:Exception):Boolean {
        if(error !is JSONException && error !is IOException || id.isBlank())return false
        if(task!=id){task=id;first=now;attempts=0}
        failedAt=now
        return ++attempts<=3 && now-first in 0..1600
    }
    fun waiting(id:String,now:Long,raw:JSONObject?):Boolean {
        if(task==null)return false
        if(task==id) {
            // After the grace window the standard frame-loss policy may see a
            // missing/stale frame, but never execute an old command on it.
            val older=raw==null || raw.optLong("capturedElapsed",raw.optLong("receivedElapsed"))<=failedAt
            if(older && (now-first in 0..1600 || CruiseFrame.current(raw,now)))return true
        }
        task=null
        return false
    }
}

/** Presentation only. A missing heartbeat hides controls. This must never be
 * used for decisions, input receipts, or the durable task. */
internal fun AutomationStore.overlayHeartbeat():JSONObject? = try {
    read("window.json")
} catch (_:JSONException) {
    null
} catch (_:IOException) {
    null
} catch (_:IllegalArgumentException) {
    // Old or oversized window format. Do not reuse a previous visible window.
    null
}
