package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Advances the existing session through the title only. Never selects an account or accepts terms. */
internal object CruiseLogin {
    private const val ACCOUNT_BUTTONS="[Script]LoginSceneManager/Canvas/[Script]SwitchAccount/MainPanel/[Layout]Buttons/Button_"
    fun choosingAccount(frame:CruiseFrame):Boolean {
        if(frame.models("LoginSceneManager").size!=1)return false
        return frame.controls.asSequence().map { it.path }.filter { it.startsWith(ACCOUNT_BUTTONS) }
            .map { it.removePrefix(ACCOUNT_BUTTONS) }.filter { it=="Google"||it=="Apple"||it=="Guest" }
            .distinct().take(2).count()==2
    }
    fun present(frame:CruiseFrame)=frame.controls.any {it.role=="login_start"||it.path.contains("TitleLogin")||it.path.startsWith("[Script]LoginSceneManager/")||
        it.path.startsWith("GlobalGameManager/AddressableManager/")&&it.path.contains("DownloadUI/")}
    fun next(task:JSONObject,frame:CruiseFrame,now:Long):CruiseBattle.Action? {
        if(CruiseLateColdSavedTitle.owns(task))return null
        if(frame.controls.any { it.path.startsWith("GlobalGameManager/AddressableManager/") && it.path.contains("DownloadUI/") }) {
            task.put("label","等待游戏资源更新").remove("loginSentAt")
            // This overlays the title trigger. Don't tap through it or spend the
            // navigation timeout while the game is waiting to download its resources.
            if(task.optString("status")=="recovering") task.put("resumeStartedAt",now)
            return null
        }
        // A successful touch is not proof that the server finished signing in.
        // Do not spend a retry on an active spinner or use a sample from underneath it.
        if(task.optInt("loginPid")!=frame.pid){
            for(key in listOf("loginSentAt","loginAttempts","loginDeliveredAt","titleConnectingSince","titleNetworkFrame","titleConnectBudget"))task.remove(key)
            task.put("loginPid",frame.pid)
        }
        val trigger=frame.controls.singleOrNull{it.role=="login_start"}
        if(frame.models("NetworkingUI").any { it.optBoolean("connecting") }) {
            if(!task.has("titleConnectingSince"))task.put("titleConnectingSince",now)
            val since=task.getLong("titleConnectingSince")
            val blocked=task.optLong("titleConnectBudget",0L)+(now-since).coerceAtLeast(0)
            task.put("titleNetworkFrame",frame.generation)
            if(blocked>=120_000L) {
                CruisePlanRunner.stop(task,"游戏仍在连接，请检查网络后继续")
                return null
            }
            task.put("label","等待游戏连接")
            return null
        }
        val connectedAt=task.optLong("titleConnectingSince",-1)
        if(connectedAt>=0) {
            if(frame.generation<=task.optLong("titleNetworkFrame"))return null
            task.put("titleConnectBudget",task.optLong("titleConnectBudget",0L)+(now-connectedAt).coerceAtLeast(0))
            if(task.has("loginSentAt")) {
                task.put("loginSentAt",now).put("loginGeneration",frame.generation)
            }
            task.remove("titleConnectingSince")
            task.remove("titleNetworkFrame")
        }
        task.put("label",if(trigger==null)"等待登录完成" else "进入游戏")
        if(task.has("loginSentAt")) {
            val elapsed=now-task.optLong("loginSentAt")
            val input=task.optJSONObject("lastInput")
            val ready=CruisePlanRunner.data(frame,"LoginSceneManager").singleOrNull()?.optBoolean("inputReady")==true
            // Dispatch success only confirms delivery to Unity. Retry the title itself
            // once its blocker has cleared, with a fresh observation and a strict limit.
            if(trigger!=null&&!choosingAccount(frame)&&ready&&elapsed>=5000&&task.optInt("loginAttempts",1)<3&&
                frame.generation>task.optLong("loginGeneration")&&input?.optString("purpose")=="plan_login"&&
                input.optBoolean("delivered")&&frame.elapsed>input.optLong("at")) {
                task.put("loginSentAt",now).put("loginGeneration",frame.generation).put("loginAttempts",task.optInt("loginAttempts",1)+1)
                return CruiseBattle.Action(trigger,"plan_login")
            }
            if(elapsed>120_000)CruisePlanRunner.stop(task,"登录尚未完成，请在游戏中确认后继续")
            return null
        }
        if(trigger!=null && !choosingAccount(frame) &&
            frame.models("LoginSceneManager").singleOrNull()?.opt("inputReady")!=false){task.put("loginSentAt",now).put("loginGeneration",frame.generation).put("loginAttempts",1);return CruiseBattle.Action(trigger,"plan_login")}
        return null
    }
}
