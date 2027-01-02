package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Recovery never advances a checkpoint or settles a game operation. */
internal object CruiseRecovery {
    fun gameAction(running:Boolean?)=when(running){true->"返回游戏";false->"启动游戏";null->"检查中"}
    fun unfinished(task: JSONObject?): Boolean = task != null &&
        task.optString("id").isNotBlank() &&
        task.optString("status") in setOf("waiting", "running", "recovering", "paused")

    fun restoreSession(task: JSONObject, session: String, systemRestart:Boolean=false): Boolean {
        // Older versions launched a library-wide background import on login.
        // Retire only its pre-reservation no-slot warning, never a user's run or a sent edit.
        if (task.optString("status")=="paused" && task.optBoolean("teamSyncOnly") &&
            task.optBoolean("prepareTeams") && task.optString("profileId").isBlank() &&
            listOf("pending","plan","teamSnapshot","teamDuplicate","transferTeamSnapshot","appliedTeamCode",
                "teamCodeInput","verifiedGameSlot",CruiseTeamRestoration.KEY).none(task::has) &&
            task.optJSONObject("teamTransfer")?.let { !it.has("slot") && !it.has("beforeCode") && !it.has("duplicateChoice") }==true &&
            task.optString("label") in setOf("空编队栏已被本机队伍占用，请先同步编队或解除原绑定",
                "没有匹配队伍，请在游戏中留出一个空编队栏后继续")) {
            task.put("status","ended").put("label","队伍保留在本机，可单独同步").remove("prepareTeams")
            return true
        }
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
