package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Sources saved across app updates/reboots are historical until they prove a fresh surface. */
internal enum class CruiseBackgroundEvidence(val message:String) {
    NO_FRAME("正在等待游戏画面"),
    BEFORE_UPDATE("这是更新前的画面，正在等待本版本的游戏画面"),
    CLOCK_MISMATCH("这是上次运行的画面，正在等待当前游戏画面"),
    STALE("还没有收到新的游戏画面"),
    HANDOFF("正在切换后台画面"),
    BACKGROUND("巡航正在后台运行"),
    NO_BACKGROUND_FRAMES("后台已接管，尚未收到新的渲染帧"),
    FOREGROUND("游戏在前台，切出后会尝试进入后台"),
    UNFOCUSED("游戏已离开前台，尚未确认后台画面");

    companion object {
        private const val MAX_AGE_MS=4_500L
        fun classify(frame:JSONObject?,fileModified:Long,installedAt:Long,now:Long):CruiseBackgroundEvidence {
            if(frame==null) return NO_FRAME
            if(fileModified>0L && installedAt>0L && fileModified<installedAt) return BEFORE_UPDATE
            val received=frame.optLong("receivedElapsed",-1)
            val captured=frame.optLong("capturedElapsed",-1)
            val last=frame.optLong("displayLastFrameElapsed",-1)
            if(received>now||captured>now||last>now) return CLOCK_MISMATCH
            if(frame.optInt("pid")<=0 || received<=0 || now-received>MAX_AGE_MS ||
                frame.has("capturedElapsed") && (captured<=0||now-captured>MAX_AGE_MS))return STALE
            if(frame.optBoolean("displayTransition"))return HANDOFF
            if(frame.optString("status")!="observing"||frame.optLong("generation")<=0)return STALE
            if(frame.optBoolean("privateDisplay"))return if(frame.optLong("displayFrames")>0 && last>0 &&
                now-last<=MAX_AGE_MS) BACKGROUND else NO_BACKGROUND_FRAMES
            return if(frame.optBoolean("focused")) FOREGROUND else UNFOCUSED
        }
    }
}
