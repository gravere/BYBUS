package com.example.limbuszhcn.automation

import org.json.JSONObject
import android.os.SystemClock
import androidx.compose.runtime.*
import kotlinx.coroutines.delay

@Composable internal fun rememberCruiseConnection(enabled:Boolean,active:Boolean,frame:JSONObject?):String {
    val label by produceState(CruiseConnection.label(enabled,active,frame,SystemClock.elapsedRealtime()),enabled,active,frame) {
        while(true) {
            value=CruiseConnection.label(enabled,active,frame,SystemClock.elapsedRealtime())
            delay(1500)
        }
    }
    return label
}

/** User-facing connection status; an expired observation is never shown as connected. */
internal object CruiseConnection {
    fun label(enabled:Boolean,active:Boolean,frame:JSONObject?,now:Long):String {
        if(!enabled)return "巡航未启用"
        if(!active)return "等待开始任务"
        if(frame==null)return "等待游戏画面"
        if(now-frame.optLong("receivedElapsed",-1) !in 0..5000)return "画面读取已中断"
        return when(frame.optString("status")) {
            "observing" -> if(frame.optBoolean("truncated"))"正在读取画面" else "画面读取正常"
            "ready" -> "正在准备游戏"
            "game_not_foreground" -> "游戏在后台"
            "waiting_for_game" -> "等待游戏启动"
            "waiting_for_capture" -> "游戏正在加载"
            else -> "连接暂时中断"
        }
    }
}
