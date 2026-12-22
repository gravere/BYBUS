package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Informational player/pass-level notices only; never a purchase or generic confirmation. */
internal object CruiseNotices {
    private val types=listOf("MainUI.BattleResult.PlayerLevelUpUIPopup","MainUI.BattlePassLevelExpPopup")
    private fun notices(f:CruiseFrame)=types.flatMap{CruisePlanRunner.data(f,it)}
        .filter{!it.has("confirmReachable")||it.optBoolean("confirmReachable")}
    fun present(f:CruiseFrame)=notices(f).isNotEmpty()
    fun next(s:JSONObject,f:CruiseFrame,now:Long):CruiseBattle.Action? {
        s.optJSONObject("mirrorRewardTx")?.remove("clearSince")
        val model=notices(f).singleOrNull()
            ?:return CruisePlanRunner.waitOrPause(s,now,"等待升级提示就绪")
        val key="${f.pid}:${model.optString("type")}:${model.optInt("instance")}:${model.optInt("confirm")}"
        if(s.optString("levelNotice")==key) {
            s.put("label","等待升级提示关闭")
            if(CruiseWaitClock.elapsed(s,s.optLong("levelNoticeAt",now),now)<8000||f.elapsed<=s.optLong("levelNoticeAt"))return null
            if(s.optInt("levelNoticeAttempts")>=3)return CruisePlanRunner.stop(s,"升级提示连续三次未响应，已暂停")
        } else {
            s.remove("levelNoticeAttempts")
        }
        val button=CruisePlanRunner.button(f,model,"confirm")
            ?:return CruisePlanRunner.waitOrPause(s,now,"等待升级提示就绪")
        s.put("levelNotice",key).put("levelNoticeAt",now).put("levelNoticeAttempts",s.optInt("levelNoticeAttempts")+1).put("label","确认等级提升")
        if(model.optString("type")==types.first() && !s.has("levelModuleRequest")) {
            // A late level popup may arrive after the last summary advanced the plan.
            val steps=runCatching { AutomationPlan.parse(s.getJSONObject("plan")).steps }.getOrNull()
            val current=s.optInt("planStep")
            val index=if(steps?.getOrNull(current)?.job==AutomationJob.Mirror)current else current-1
            val step=steps?.getOrNull(index)
            if(step?.job==AutomationJob.Mirror && !step.options.optBoolean("saveRewards") &&
                step.options.optJSONObject("supply")?.opt("levelModules")==true)
                s.put("levelModuleRequest",JSONObject().put("pid",f.pid).put("step",index).put("at",now))
        }
        return CruiseBattle.Action(button,"plan_level_notice")
    }
    fun cleared(s:JSONObject,now:Long) {
        if(!s.has("levelNotice"))return
        s.remove("levelNotice");s.remove("levelNoticeAt");s.remove("levelNoticeAttempts")
        s.put("jobSceneSince",now).put("phaseSince",now)
    }
}
