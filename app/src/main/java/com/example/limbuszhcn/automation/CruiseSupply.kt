package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Read live quotes, touch normal controls, and reconcile every resource exchange once. */
internal object CruiseSupply {
    private const val MODULE="MainUI.PurchaseEnkephalinModulePanel"
    private const val BOX="MainUI.ChargeEnkephalinByEnkephalinBoxPanel"
    private const val LUNACY="MainUI.ChargeEnkephalinByLunacyPanel"
    private const val REWARD="MainUI.MirrorDungeonRewardPopup_Season4"
    fun pending(s:JSONObject)=s.has("supplyState")
    /** Drain the reward receipt before opening stamina. This one-shot job owns
     * no refill authority, even if the next mirror run allows boxes or lunacy. */
    fun levelReady(s:JSONObject,f:CruiseFrame,plan:AutomationPlan,now:Long):Boolean {
        if(s.optJSONObject("supplyState")?.optString("mode")=="level")return true
        val request=s.optJSONObject("levelModuleRequest")?:return false
        val index=request.optInt("step",-1)
        val step=plan.steps.getOrNull(index)
        if(f.pid!=request.optInt("pid") || step?.job!=AutomationJob.Mirror ||
            step.options.optJSONObject("supply")?.opt("levelModules")!=true ||
            s.optInt("planStep") !in index..index+1 || now-request.optLong("at") !in 0..120000L) {
            s.remove("levelModuleRequest")
            return false
        }
        if(pending(s)||s.has("supplyTransaction")||s.has("pending")||s.has("planTransaction")||
            s.has("levelNotice")||s.has("mirrorRewardTx")||s.has("mirrorEarlyExit")||
            f.elapsed<=request.optLong("at")||f.raw.optBoolean("truncated")||
            CruiseEntranceSafety.activeBattle(f)||CruiseEntranceSafety.protectedSurface(f)||
            CruiseNotices.present(f)||models(f,REWARD).isNotEmpty()||
            models(f,"Dungeon.Mirror.MirrorDungeonUIManager").isNotEmpty()||
            models(f,"MainUI.BattleResultUIPanel").isNotEmpty()||
            models(f,"Cruise.UserResources").size!=1||f.controls.count {
                it.path.contains("LowerControlUIPanelLeftMenuView") && it.path.endsWith("/[Button]Stamina")
            }!=1)return false
        s.remove("levelModuleRequest")
        s.put("supplyState",JSONObject().put("mode","level").put("phase","module").put("at",now))
        s.remove("planNavigation");s.remove("planWait")
        return true
    }
    fun begin(s:JSONObject,cost:Int,options:JSONObject,now:Long):Boolean {
        require(cost>0)
        val plan=AutomationPlan.parse(s.getJSONObject("plan"))
        if(!options.optBoolean("useRemainingStock")&&cost.toLong()+s.optInt("modulesUsed")>plan.budget.maxModules) {
            CruisePlanRunner.stopRepeating(s,"已达到模块使用上限，探索奖励已保留",true);return false
        }
        if(!pending(s)) {
            s.put("supplyState",JSONObject().put("mode","mirror").put("target",cost).put("phase","module")
                .put("policy",CruiseSupplySettings.parse(options.optJSONObject("supply")).json()).put("at",now))
            s.remove("planNavigation");s.remove("planWait")
        }
        return true
    }
    fun boxes(s:JSONObject,f:CruiseFrame,step:AutomationStep,now:Long):CruiseBattle.Action? {
        if(!pending(s))s.put("supplyState",JSONObject().put("mode","boxes").put("phase","box")
            .put("targetBoxes",step.count-s.optInt("completedInStep")).put("usedBoxes",0).put("at",now))
        return next(s,f,now)
    }
    private fun models(f:CruiseFrame,type:String)=CruisePlanRunner.data(f,type)
    private fun wait(s:JSONObject,now:Long,label:String)=CruisePlanRunner.waitOrPause(s,now,label)
    private fun pause(s:JSONObject,label:String)=CruisePlanRunner.stop(s,label)
    private fun phase(s:JSONObject,state:JSONObject,value:String) {
        state.put("phase",value);s.remove("planNavigation");s.remove("planWait")
    }
    private fun close(f:CruiseFrame)=f.controls.singleOrNull{it.path.contains("PurchaseEnkephalinUIPopup")&&it.path.endsWith("/[Button]Cancel")}
    private fun send(s:JSONObject,f:CruiseFrame,c:CruiseControl?,label:String,now:Long,purpose:String="plan_navigate")=
        CruisePlanRunner.send(s,f,c,label,now,purpose)

    fun next(s:JSONObject,f:CruiseFrame,now:Long):CruiseBattle.Action? {
        val state=s.optJSONObject("supplyState")?:return null
        val resources=models(f,"Cruise.UserResources").singleOrNull()?:return wait(s,now,"读取补给余额")
        val tx=s.optJSONObject("supplyTransaction")
        if(tx!=null) {
            if(tx.optInt("pid")!=f.pid)return pause(s,"游戏已重启，补给结果待核对；不会重复使用")
            val energy=resources.optInt("energy",-1)
            val field=tx.getString("balanceField")
            val balance=resources.optInt(field,-1)
            val received=when(tx.getString("kind")) {
                "module" -> balance==tx.getInt("before")+tx.getInt("quantity")&&energy>=0&&
                    energy<=tx.getInt("energy")-tx.getInt("cost")+1
                else -> balance==tx.getInt("before")-tx.getInt("cost")&&energy>=tx.getInt("expectedEnergy")
            }
            if(!received) {
                if(CruiseWaitClock.expired(s,tx.optLong("at"),now))return pause(s,"补给结果尚未确认，不会重复使用")
                s.put("label","等待补给到账");return null
            }
            when(tx.getString("kind")) {
                "box" -> {
                    if(state.optString("mode")=="boxes")state.put("usedBoxes",state.optInt("usedBoxes")+tx.getInt("quantity"))
                    else s.put("supplyBoxesUsed",s.optInt("supplyBoxesUsed")+tx.getInt("quantity"))
                    s.put("boxesUsed",s.optInt("boxesUsed")+tx.getInt("quantity"))
                }
                "lunacy" -> {
                    s.put("supplyRefillsUsed",s.optInt("supplyRefillsUsed")+1)
                        .put("supplyLunacyUsed",s.optInt("supplyLunacyUsed")+tx.getInt("cost"))
                        .put("lunacyUsed",s.optInt("lunacyUsed")+tx.getInt("cost"))
                }
                "module" -> s.put("modulesMade",s.optInt("modulesMade")+tx.getInt("quantity"))
            }
            s.remove("supplyTransaction")
            phase(s,state,when(state.optString("mode")) {
                "boxes" -> "box"
                "level" -> "done"
                else -> "module"
            })
            return null // Quotes on the receipt frame may still describe the old balance.
        }
        for(type in listOf("MainUI.ChargeEnkephalinSuccessPanel","MainUI.ChargeEnkephalinBoxSuccessPanel")) {
            val notice=models(f,type).singleOrNull()
            if(notice!=null)return send(s,f,CruisePlanRunner.button(f,notice,"confirm"),"确认补给到账",now)
        }
        if(state.optString("phase")=="done") {
            close(f)?.let{return send(s,f,it,"返回巡航",now)}
            s.remove("supplyState");s.remove("planNavigation");s.remove("planWait")
            if(state.optString("mode")=="boxes") {
                val step=AutomationPlan.parse(s.getJSONObject("plan")).steps[s.optInt("planStep")]
                CruisePlanRunner.finishStep(s,step.copy(count=1))
            }
            return null
        }
        if(state.optString("mode")=="boxes"&&state.optInt("usedBoxes")>=state.optInt("targetBoxes")) {
            phase(s,state,"done");return null
        }
        return when(state.optString("phase")) {
            "module" -> convert(s,f,state,resources,now)
            "box" -> useBox(s,f,state,resources,now)
            "lunacy" -> useLunacy(s,f,state,resources,now)
            else -> pause(s,"补给状态无效，已暂停")
        }
    }
    private fun exhausted(s:JSONObject,state:JSONObject,kind:String):CruiseBattle.Action? {
        if(state.optString("mode")=="boxes")return pause(s,"脑啡肽盒子不足或达到游戏上限")
        state.put("unavailable_$kind",true);phase(s,state,"module");return null
    }
    private fun convert(s:JSONObject,f:CruiseFrame,state:JSONObject,r:JSONObject,now:Long):CruiseBattle.Action? {
        val panel=models(f,MODULE).singleOrNull()?:return page(s,f,"module",now)
        val energy=r.optInt("energy",-1);val owned=r.optInt("modules",-1)
        val unit=panel.optInt("unitEnergy",-1);val maximum=panel.optInt("maximum",-1)
        if(energy<0||owned<0||unit<=0||maximum<0)return wait(s,now,"核对模块制作上限")
        if(maximum>energy/unit)return wait(s,now,"等待模块数量刷新")
        if(maximum>0) {
            if(panel.optInt("quantity",-1)!=maximum) {
                s.remove("planNavigation")
                return send(s,f,CruisePlanRunner.button(f,panel,"maximumButton"),"选择可制作的全部模块",now,"plan_counter")
            }
            val action=send(s,f,CruisePlanRunner.button(f,panel,"confirm"),"制作 $maximum 个模块",now,"plan_supply_module")?:return null
            s.put("supplyTransaction",JSONObject().put("kind","module").put("pid",f.pid).put("at",now)
                .put("balanceField","modules").put("before",owned).put("energy",energy).put("quantity",maximum).put("cost",maximum*unit))
            return action
        }
        if(state.optString("mode")=="level"||owned>=state.getInt("target")){phase(s,state,"done");return null}
        val p=CruiseSupplySettings.parse(state.optJSONObject("policy"))
        val order=if(p.boxesFirst)listOf("box","lunacy")else listOf("lunacy","box")
        val available=order.firstOrNull {kind->!state.optBoolean("unavailable_$kind")&&
            if(kind=="box")p.boxAvailable(s.optInt("supplyBoxesUsed")) else p.refillAvailable(s.optInt("supplyRefillsUsed"))}
        if(available!=null){phase(s,state,available);return null}
        s.remove("supplyState")
        return CruisePlanRunner.stopRepeating(s,"补给不足，巡航已结束；未领取奖励已保留",true)
    }
    private fun useBox(s:JSONObject,f:CruiseFrame,state:JSONObject,r:JSONObject,now:Long):CruiseBattle.Action? {
        val panel=models(f,BOX).singleOrNull()?:return page(s,f,"box",now)
        val owned=r.optInt("boxes",-1);val energy=r.optInt("energy",-1)
        val gain=panel.optInt("unitEnergy",-1);val maximum=panel.optInt("maximum",-1)
        if(owned<0||energy<0||gain<=0||maximum<0)return wait(s,now,"核对盒子数量与补充量")
        if(owned==0||maximum==0)return exhausted(s,state,"box")
        if(panel.optInt("owned",-1)!=owned)return wait(s,now,"等待盒子库存刷新")
        if(panel.optInt("quantity",-1)!=1) {
            s.remove("planNavigation")
            return send(s,f,CruisePlanRunner.button(f,panel,"minimum"),"选择一个脑啡肽盒子",now,"plan_counter")
        }
        val p=CruiseSupplySettings.parse(state.optJSONObject("policy"))
        if(state.optString("mode")!="boxes"&&!p.boxAvailable(s.optInt("supplyBoxesUsed")))return exhausted(s,state,"box")
        if(energy.toLong()+gain>panel.optInt("maxEnergy",-1))return exhausted(s,state,"box")
        val action=send(s,f,CruisePlanRunner.button(f,panel,"confirm"),"使用脑啡肽盒子",now,"plan_supply_box")?:return null
        s.put("supplyTransaction",JSONObject().put("kind","box").put("pid",f.pid).put("at",now)
            .put("balanceField","boxes").put("before",owned).put("energy",energy).put("expectedEnergy",energy+gain).put("quantity",1).put("cost",1))
        return action
    }
    private fun useLunacy(s:JSONObject,f:CruiseFrame,state:JSONObject,r:JSONObject,now:Long):CruiseBattle.Action? {
        val panel=models(f,LUNACY).singleOrNull()?:return page(s,f,"lunacy",now)
        val balance=r.optInt("lunacy",-1);val energy=r.optInt("energy",-1)
        val price=CruiseEnergy.quotedPrice(panel);val today=panel.optInt("purchasedToday",-1);val limit=panel.optInt("dailyLimit",-1)
        if(balance<0||energy<0||today<0||limit<0)return wait(s,now,"核对狂气余额与今日次数")
        val p=CruiseSupplySettings.parse(state.optJSONObject("policy"))
        if(today>=limit||!p.refillAvailable(s.optInt("supplyRefillsUsed")))return exhausted(s,state,"lunacy")
        if(price==null)return wait(s,now,"等待当前兑换价格")
        if(price>balance)return exhausted(s,state,"lunacy")
        val after=panel.optInt("energyAfter",-1)
        if(after<=energy)return exhausted(s,state,"lunacy")
        if(panel.optInt("energyBefore",-1)!=energy||panel.optInt("lunacy",-1)!=balance)return wait(s,now,"等待兑换余额刷新")
        val action=send(s,f,CruisePlanRunner.button(f,panel,"confirm"),"补充脑啡肽 · $price 狂气",now,"plan_supply_lunacy")?:return null
        s.put("supplyTransaction",JSONObject().put("kind","lunacy").put("pid",f.pid).put("at",now)
            .put("balanceField","lunacy").put("before",balance).put("energy",energy).put("expectedEnergy",after).put("quantity",1).put("cost",price))
        return action
    }
    private fun page(s:JSONObject,f:CruiseFrame,kind:String,now:Long):CruiseBattle.Action? {
        val suffix=when(kind){"box"->"/[Button]ChargeAsBox";"module"->"/[Button]ChargeModule";else->"/[Button]ChargeAsLunacy"}
        val tab=f.controls.singleOrNull{it.path.contains("PurchaseEnkephalinUIPopup")&&it.path.endsWith(suffix)}
        if(tab!=null)return send(s,f,tab,"打开脑啡肽补给",now)
        // Neither close nor cancel is proof of a non-destructive return: the
        // reward owner also uses these controls to open its discard dialog.
        // Supply authority is not discard authority. Until an independently
        // witnessed preserve-only control exists, retain the page and pause.
        if(models(f,REWARD).isNotEmpty())
            return pause(s,"领奖模块不足，已暂停并保留奖励；请先补给后继续")
        // A missing model must not expose a retained Stamina/Home behind a
        // reward or confirmation surface. Known supply tabs above are exact.
        if(CruiseEntranceSafety.protectedSurface(f))
            return pause(s,"无法确认安全补给入口，已暂停并保留现有进度")
        val open=f.controls.singleOrNull{it.path.contains("LowerControlUIPanelLeftMenuView")&&it.path.endsWith("/[Button]Stamina")}
        return if(open!=null)send(s,f,open,"打开脑啡肽",now)else CruisePlanRunner.goHome(s,f,now)
    }
}
