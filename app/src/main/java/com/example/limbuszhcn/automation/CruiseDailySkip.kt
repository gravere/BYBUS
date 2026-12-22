package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Skip is a separately priced server operation, never a simulated battle victory. */
internal object CruiseDailySkip {
    const val PANEL="MainUI.RewardDungeon.RewardDungeonCheckSkipPopup"
    private fun modules(f:CruiseFrame)=f.raw.optJSONObject("inventory")?.takeIf{it.has("modules")}?.getInt("modules")
    fun settled(tx:JSONObject,frame:CruiseFrame,result:JSONObject?):Boolean =
        tx.optInt("pid")==frame.pid && frame.elapsed>tx.optLong("at") && result!=null &&
            result.optInt("instance")!=0 && result.optInt("instance")!=tx.optInt("oldResult") &&
            modules(frame)?.let{tx.optInt("before",-1)-it==tx.optInt("cost",-2)}==true

    private fun pricedStage(source:JSONObject,exp:Boolean):JSONObject = if(exp)JSONObject(source.toString()).apply {
        val skip=source.optJSONObject("skipData")?:JSONObject()
        for(k in listOf("cost","costText","unitCost","usesModules")){remove(k);if(skip.has(k))put(k,skip.get(k))}
        put("skip",true)
    } else source

    /** Recheck the live card's quote; the popup contains no total-cost field. */
    fun confirmedQuote(review:JSONObject,panel:JSONObject,source:JSONObject?,exp:Boolean):Boolean {
        if(!panel.optBoolean("usesModules") || panel.optInt("multiplier") !in 1..10)return false
        // Thread selection is hidden by this popup. Use only the quote captured for
        // this very click, never catalogue prices. Caller validates its process/time/input epoch.
        val stage=source?.let{pricedStage(it,exp)}?:review.optJSONObject("quote")?.takeIf{!exp}?:return false
        if(!stage.optBoolean("unlocked") || !stage.optBoolean("skip") ||
            stage.optInt("stage",-1)!=review.optInt("stage",-2))return false
        return CruiseDaily.totalCost(stage,review.optInt("count"))==review.optInt("cost",-1)
    }

    fun next(s:JSONObject,f:CruiseFrame,step:AutomationStep,budget:AutomationBudget,now:Long):CruiseBattle.Action? {
        val exp=step.job==AutomationJob.Experience
        val result=CruisePlanRunner.data(f,"MainUI.BattleResultUIPanel").singleOrNull()
        val tx=s.optJSONObject("dailySkipTx")
        if(tx!=null) {
            if(tx.optBoolean("accounted")) {
                if(result==null) {
                    s.remove("dailySkipTx");s.remove("dailySkipReview")
                    CruisePlanRunner.finishIterations(s,step,tx.getInt("count"));return null
                }
            } else if(settled(tx,f,result)) {
                tx.put("accounted",true)
                s.put("modulesUsed",s.optInt("modulesUsed")+tx.getInt("cost"))
            } else return CruisePlanRunner.waitOrPause(s,now,"核对采光跳过结果")
            if(result!=null&&tx.optInt("resultId",result.optInt("instance"))==result.optInt("instance")) {
                tx.put("resultId",result.optInt("instance"))
                CruiseEarnings.recordBattleResult(s,result,skip=true)
            }
            return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,result,"confirm"),"收取${step.job.title}奖励",now)
        }
        val panel=CruisePlanRunner.data(f,PANEL).singleOrNull()
        if(panel!=null) {
            val review=s.optJSONObject("dailySkipReview")
            val changed=review==null||review.optInt("pid")!=f.pid||
                f.elapsed-review.optLong("capturedAt",review.optLong("at")) !in 0..180_000 ||
                (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0)>review.optLong("at")
            if(changed) {
                s.remove("dailySkipReview")
                return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,panel,"cancel"),"重新选择采光跳过关卡",now)
            }
            requireNotNull(review)
            val cost=review.getInt("cost");val owned=modules(f)
            val source=CruisePlanRunner.data(f,if(exp)"MainUI.ExpDungeonItem" else "MainUI.ThreadDungeonSelectStageButton")
                .filter{exp||it.optBoolean("skip")}.singleOrNull{it.optInt("stage",-1)==review.optInt("stage",-2)}
            if(!confirmedQuote(review,panel,source,exp) || owned==null)
                return CruisePlanRunner.waitOrPause(s,now,"读取跳过消耗")
            if(cost>owned || s.optInt("modulesUsed").toLong()+cost>budget.maxModules)
                return CruisePlanRunner.stop(s,"模块不足或已达到本次上限，未跳过")
            val confirm=CruisePlanRunner.button(f,panel,"confirm")?:return null
            s.put("dailySkipTx",JSONObject(review.toString()).put("at",now).put("before",owned)
                .put("oldResult",result?.optInt("instance")?:0))
            return CruisePlanRunner.send(s,f,confirm,"跳过${step.job.title} · ${review.getInt("count")} 次",now,"plan_daily_skip")
        }
        // The desired stage is selected from the game's own numbered cards, including skip-only thread cards.
        val number=step.options.optInt("stageNumber",1)
        val source=if(exp) {
            val candidates=CruisePlanRunner.data(f,"MainUI.ExpDungeonItem")
            val selected=candidates.singleOrNull{CruiseDaily.number(it,true)==number}
            if(selected==null&&candidates.isNotEmpty())return CruiseDaily.reveal(s,f,number,now)
            selected
        } else {
            val pick=CruiseThreadPicker.locate(s,f,number,true,now)
            if(pick!=null&&pick.stage==null)return pick.action
            pick?.stage
        }
        if(source!=null) {
            if(!source.optBoolean("unlocked"))return CruisePlanRunner.stop(s,"所选采光关卡尚未解锁")
            val stage=pricedStage(source,exp)
            val counter=CruiseDaily.counter(f,source)
            val batch=CruiseDaily.batch(step.count-s.optInt("completedInStep"),true,counter,stage)
                ?:return CruisePlanRunner.waitOrPause(s,now,"读取游戏允许的跳过次数")
            if(stage.optInt("count",-1)!=batch||counter?.optBoolean("openState")==true||counter!=null&&counter.optInt("count",-1)!=batch)
                return CruiseDaily.setCount(s,f,source,batch,now)
            val cost=CruiseDaily.totalCost(stage,batch)?:return CruisePlanRunner.waitOrPause(s,now,"核对跳过消耗")
            if(s.optInt("modulesUsed").toLong()+cost>budget.maxModules)return CruisePlanRunner.stop(s,"本次模块上限不足，未跳过")
            val button=CruisePlanRunner.button(f,source,if(exp)"skipButton" else "enter")
                ?:return if(exp)CruiseDaily.reveal(s,f,step.options.optInt("stageNumber",1),now) else null
            val quote=JSONObject()
            for(key in listOf("type","stage","unlocked","skip","count","cost","costText","unitCost","usesModules"))
                if(stage.has(key))quote.put(key,stage.get(key))
            s.put("dailySkipReview",JSONObject().put("pid",f.pid).put("at",now).put("stage",stage.optInt("stage"))
                .put("capturedAt",f.elapsed).put("quote",quote).put("count",batch).put("cost",cost))
            return CruisePlanRunner.send(s,f,button,"选择${step.job.title}跳过",now)
        }
        if(!exp)CruisePlanRunner.data(f,"MainUI.ThreadDungeonItem")
            .mapNotNull{CruisePlanRunner.button(f,it,"skipButton")}.singleOrNull()?.let {
            return CruisePlanRunner.send(s,f,it,"打开纺锤采光跳过",now)
        }
        val tab=f.controls.singleOrNull{it.path.contains("RewardDungeonUIPanel")&&it.path.endsWith(if(exp)"/[Button]Exp" else "/[Button]Thread")}
        return if(tab!=null)CruisePlanRunner.send(s,f,tab,"打开${step.job.title}",now) else CruisePlanRunner.goDrive(s,f,if(exp)"exp" else "thread",now)
    }
}
