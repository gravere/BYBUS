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
                if(CruiseNotificationResume.decision(state,frame,window,now)!=Decision.READY)return null
                val opened=state.getLong(KEY)
                state.remove(KEY)
                return Launch(opened,if(frame.raw.optBoolean("privateDisplay"))JSONObject() else JSONObject(requireNotNull(window).toString()),state.optString("id"),state.optString("hostSession"))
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

    // In embedded mode Unity is on a private display, so its window is deliberately
    // not foreground. Only the visible home TextureView can attest its own frames.
    private data class VisibleFrame(val ticket:Long,val elapsed:Long)
    @Volatile private var visible:VisibleFrame?=null
    fun seen(ticket:Long,elapsed:Long){if(ticket>0)visible=VisibleFrame(ticket,elapsed)}
    fun hidden(ticket:Long){if(visible?.ticket==ticket)visible=null}
    internal fun visibleAt(raw:JSONObject,since:Long,now:Long):Long? {
        val current=visible?:return null
        val draw=raw.optLong("displayLastFrameElapsed",-1)
        if(raw.opt("privateDisplay")!=true || raw.optString("displayState")!="embedded" ||
            raw.optLong("previewTicket")!=current.ticket || current.elapsed !in since..now ||
            now-current.elapsed>900 || raw.optLong("displayFrames")<=0 ||
            draw !in since..now || now-draw>1500)return null
        return current.elapsed
    }
    fun decision(state:JSONObject,frame:CruiseFrame?,window:JSONObject?,now:Long):Decision {
        if(state.optString("status")!="paused"||!state.has(KEY))return Decision.NONE
        val requestedAt=state.optLong(KEY,-1)
        if(requestedAt<=0||now-requestedAt !in 0 until LIMIT)return Decision.EXPIRED
        if(frame==null || frame.pid<=0 || frame.raw.optBoolean("displayTransition")||frame.raw.optBoolean("touchActive")||
            frame.raw.optLong("capturedElapsed",-1) !in requestedAt..now ||
            now-frame.raw.optLong("capturedElapsed",-1)>2_500L)return Decision.WAIT
        if(frame.raw.optBoolean("privateDisplay")){
            if(visibleAt(frame.raw,requestedAt,now)==null || frame.raw.opt("displayTransition")!=false ||
                frame.raw.opt("touchActive")!=false || frame.raw.optInt("pid")!=frame.pid)return Decision.WAIT
            // Keep the explicit intent alive during a cold boot. Never click through a
            // login chooser, terms dialog, resource prompt or an incomplete title.
            if(CruiseColdSavedTitle.needed(state,frame) && CruiseLogin.present(frame) &&
                !CruiseLogin.choosingAccount(frame) && CruiseColdSavedTitle.exactTitle(frame,now)==null)return Decision.WAIT
        }else{
            if(window==null||!window.optBoolean("foreground")||!window.optBoolean("focused")||
                frame.pid!=window.optInt("pid")||!frame.raw.optBoolean("focused"))return Decision.WAIT
            val observedAt=window.optLong("observedElapsed",-1)
            if(observedAt !in requestedAt..now || now-observedAt>WINDOW_FRESH)return Decision.WAIT
        }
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
