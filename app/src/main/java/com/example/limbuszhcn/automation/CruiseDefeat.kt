package com.example.limbuszhcn.automation

import org.json.JSONObject

/** A defeat popup outlives the battle controller. Never treat it as a running turn. */
internal object CruiseDefeat {
    private const val TYPE="AskAfterDefeatBattlePopup"
    private const val ROOT="[Script]BattleUIRoot/[Canvas]BattleFrontUI/AskAfterDefeatBattlePopup(Clone)/"
    fun present(f:CruiseFrame)=CruisePlanRunner.data(f,TYPE).isNotEmpty()||f.controls.any{it.path.startsWith(ROOT)}

    fun next(s:JSONObject,f:CruiseFrame,now:Long):CruiseBattle.Action? {
        val panel=CruisePlanRunner.data(f,TYPE).singleOrNull()
            ?:return CruisePlanRunner.stop(s,"战斗未通关，探索已保留")
        val battle=f.raw.optJSONObject("battle")
        val controller=battle?.optInt("controllerId")?:0
        val step=runCatching{AutomationPlan.parse(s.getJSONObject("plan")).steps.getOrNull(s.optInt("planStep"))}.getOrNull()
        if(step?.job!=AutomationJob.Mirror||controller==0||!panel.has("selection"))
            return CruisePlanRunner.stop(s,"战斗未通关，探索已保留")
        if(s.has("planTransaction")||s.has("shopTransaction")||s.has("mirrorRewardTx"))
            return CruisePlanRunner.stop(s,"上次操作尚待核对，未重试战斗")
        val key="${f.pid}:$controller"
        var retry=s.optJSONObject("battleRetry")
        if(retry==null||retry.optString("battle")!=key) {
            retry=JSONObject().put("battle",key).put("at",now).put("observedAt",f.elapsed)
            s.put("battleRetry",retry)
        }
        if(retry.optBoolean("sent")) {
            if(CruiseWaitClock.expired(s,retry.getLong("at"),now))return CruisePlanRunner.stop(s,"重试尚未开始，未重复确认")
            s.put("label","等待重新进入战斗");return null
        }
        // At most one automatic retry per failed battle; a new controller after a retry
        // does not grant another attempt until a victory/map transition is observed.
        val repeated=s.optInt("battleRetries")>=1
        val limit=step.options.optJSONObject("strategy")?.optJSONObject("picks")?.optInt("restartLimit")?:0
        if(repeated&&(limit !in 1..10||s.optInt("failedRestarts")>=limit||s.has("existingMirrorTx")||
            s.has(CruisePackObservation.KEY)||s.has("observationTx")||s.optInt("mirrorFloor",-1) !in 0..14))
            return CruisePlanRunner.stop(s,"本场重试仍未通关，探索已保留")
        if(f.elapsed<=retry.getLong("observedAt")||now-retry.getLong("at")<1000) {
            s.put("label","正在核对战斗结果");return null
        }
        fun button(name:String)=CruisePlanRunner.button(f,panel,name)?.takeIf{it.path.startsWith(ROOT)}
        if(repeated) {
            // Exit restores the team. Accept instead keeps casualties: never select it.
            if(panel.optString("selection")!="Exit")
                return CruisePlanRunner.send(s,f,button("exit"),"准备返回地图重开",now,"plan_retry_select")
            return CruisePlanRunner.send(s,f,button("confirm"),"返回地图，不领取失败奖励",now,"plan_retry_confirm")?.also{
                MirrorDispatch.mark(retry,f,it,"exit")
                retry.put("sent",true).put("at",now)
                s.put("failedMirror",JSONObject().put("pid",f.pid).put("floor",s.getInt("mirrorFloor"))
                    .put("step",s.optInt("planStep")).put("at",now))
            }
        }
        if(panel.optString("selection")!="Retry")
            return CruisePlanRunner.send(s,f,button("retry"),"准备重试本场战斗",now,"plan_retry_select")
        val confirm=button("confirm")?:return CruisePlanRunner.waitOrPause(s,now,"等待重试确认")
        return CruisePlanRunner.send(s,f,confirm,"重新挑战本场战斗",now,"plan_retry_confirm")?.also {
            CruiseMirrorLink.mark(s,f,retry)
            MirrorDispatch.mark(retry,f,it,"retry")
            retry.put("sent",true).put("at",now)
            s.put("battleRetries",s.optInt("battleRetries")+1)
            s.remove("battlePhase");s.remove("selected")
        }
    }
}
