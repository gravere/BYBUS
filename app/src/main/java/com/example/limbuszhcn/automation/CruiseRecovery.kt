package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Recovery never advances a checkpoint or settles a game operation. */
internal object CruiseRecovery {
    fun gameAction(running:Boolean?)=when(running){true->"返回游戏";false->"启动游戏";null->"检查中"}
    fun unfinished(task: JSONObject?): Boolean = task != null &&
        task.optString("id").isNotBlank() &&
        task.optString("status") in setOf("waiting", "running", "recovering", "paused")

    fun restoreSession(task: JSONObject, session: String, systemRestart:Boolean=false): Boolean {
        if (!unfinished(task) || task.optString("hostSession") == session) return false
        if(systemRestart && task.optString("status") in setOf("running","recovering","waiting")) {
            task.put("hostSession",session).put("status","recovering").put("takeoverRequested",true)
                .put("label","服务已恢复，正在核对任务进度")
            return true
        }
        task.remove(CruiseNotificationResume.KEY)
        task.put("hostSession", session).put("status", "paused")
            .put("label", "应用已重新启动，进度已保留")
        return true
    }

    fun shouldRemind(task: JSONObject?, dismissed: String?, launching: String?): Boolean =
        unfinished(task) && task!!.optString("id") != dismissed &&
            !(task.optString("id") == launching && task.optString("status") == "waiting")
}
