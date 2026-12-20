package com.example.limbuszhcn.automation

import org.json.JSONObject

/** An explicit, bounded Continue waits for a new real foreground capture, never a parked snapshot. */
internal object CruiseNotificationResume {
    const val KEY="notificationResume"
    const val ACTION="io.github.gravere.bybus.CRUISE_RESUME"
    private const val LIMIT=60_000L
    private const val WINDOW_FRESH=2_000L
    enum class Decision { NONE, WAIT, READY, EXPIRED }
    class Launch private constructor(val openedAt:Long,val window:JSONObject,
        private val task:String,private val host:String) {
        private var consumed=false
        fun consumeFor(state:JSONObject):Boolean {
            if(consumed||task!=state.optString("id")||host!=state.optString("hostSession"))return false
            consumed=true
            return true
        }
        companion object {
            internal fun take(state:JSONObject,frame:CruiseFrame,window:JSONObject?,now:Long):Launch? {
                if(window==null||CruiseNotificationResume.decision(state,frame,window,now)!=Decision.READY)return null
                val opened=state.getLong(KEY)
                state.remove(KEY)
                return Launch(opened,JSONObject(window.toString()),state.optString("id"),state.optString("hostSession"))
            }
        }
    }

    fun eligible(state:JSONObject,taskId:String):Boolean =
        taskId.isNotBlank()&&taskId==state.optString("id")&&state.optString("status")=="paused"&&
            !state.has("teamDuplicate")&&!state.has(CruiseTeamChanges.TASK)

    fun request(state:JSONObject,taskId:String,now:Long):Boolean {
        if(!eligible(state,taskId)||state.has(KEY)||now<=0)return false
        state.put(KEY,now).put("label","正在返回游戏")
        return true
    }

    fun decision(state:JSONObject,frame:CruiseFrame?,window:JSONObject?,now:Long):Decision {
        if(state.optString("status")!="paused"||!state.has(KEY))return Decision.NONE
        val requestedAt=state.optLong(KEY,-1)
        if(requestedAt<=0||now-requestedAt !in 0 until LIMIT)return Decision.EXPIRED
        if(frame==null||window==null||!window.optBoolean("foreground")||!window.optBoolean("focused")||
            frame.pid!=window.optInt("pid")||!frame.raw.optBoolean("focused")||frame.raw.optBoolean("privateDisplay")||
            frame.raw.optBoolean("displayTransition")||frame.raw.optBoolean("touchActive")||
            frame.raw.optLong("capturedElapsed",-1) !in requestedAt..now ||
            now-frame.raw.optLong("capturedElapsed",-1)>2_500L)return Decision.WAIT
        val observedAt=window.optLong("observedElapsed",-1)
        if(observedAt !in requestedAt..now || now-observedAt>WINDOW_FRESH)return Decision.WAIT
        // A new Unity process can be rendering a valid surface before it has
        // any scene at all. Leave the original foreground request pending.
        // An empty frame never counts as title, window or guest input proof.
        val raw=frame.raw
        if (CruiseColdSavedTitle.needed(state,frame) && raw.opt("status")=="observing" &&
            raw.optInt("totalControls",-1)==0 && raw.optJSONArray("controls")?.length()==0 &&
            raw.optJSONArray("models")?.length()==0 && raw.opt("truncated")==false &&
            raw.optJSONObject("battle")?.opt("active")==false &&
            raw.optJSONObject("inventory")?.opt("ready")==false &&
            raw.opt("teamCodeEditor")==false && !raw.has("lastUserInput")) return Decision.WAIT
        return Decision.READY
    }
}
