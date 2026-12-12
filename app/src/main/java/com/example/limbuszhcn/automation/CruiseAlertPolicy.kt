package com.example.limbuszhcn.automation

import org.json.JSONObject

/** An alert is an edge, not something to re-post on every service tick. */
internal object CruiseAlertPolicy {
    enum class Kind { Paused, Error }
    data class Alert(val kind:Kind,val reason:String)
    private val active=setOf("waiting","running","recovering")
    private val manual=setOf("已暂停","已暂停 · 你正在操作游戏",CruiseTeamRestoration.COMPLETED)
    private const val NETWORK="alertNetworkOpen"
    private const val CLEAR="alertNetworkClearAt"

    // Pass null for an unverified frame: a capture gap is not a reconnection.
    fun observe(before:String,task:JSONObject,networkError:Boolean?,now:Long):Alert? {
        if(task.optString("id").isBlank()||before !in active)return null
        val status=task.optString("status")
        val reason=task.optString("label").lineSequence().firstOrNull().orEmpty().trim().take(120)
        val known=task.optBoolean(NETWORK)
        if(networkError==true) {
            task.remove(CLEAR)
            task.put(NETWORK,true)
        } else if(networkError==false&&known&&status in active) {
            if(!task.has(CLEAR))task.put(CLEAR,now)
            else if(now-task.optLong(CLEAR)>=5000) {
                task.remove(NETWORK)
                task.remove(CLEAR)
            }
        } else if(networkError==null)task.remove(CLEAR)
        if(status=="paused"&&reason !in manual) {
            // A network error may already have alerted while retrying. Do not
            // ring again for the same episode when retries eventually stop.
            if(known && (networkError==true || reason.contains("网络") || reason.contains("重连")))return null
            return Alert(Kind.Paused,reason.ifEmpty{"巡航已自动暂停，点按查看原因。"})
        }
        if(status=="failed")return Alert(Kind.Error,reason.ifEmpty{"巡航出现异常，点按查看详情。"})
        if(status in active && networkError==true && !known)
            return Alert(Kind.Error,"游戏连接异常，点按查看巡航状态。")
        return null
    }

    fun serviceError()=Alert(Kind.Error,"读取巡航状态时出错，进度已保留。")
}
