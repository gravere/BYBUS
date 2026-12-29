package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Count a purchase from changed game data, never from a delivered tap or a preview label. */
internal object CruiseEnergy {
    // A selected Lobby tab is not a clickable destination. The same unique
    // resource control used by execution is evidence for resuming that job.
    fun stamina(f:CruiseFrame) = f.controls.singleOrNull {
        it.path.contains("LowerControlUIPanelLeftMenuView") && it.path.endsWith("/[Button]Stamina")
    }

    fun atEntry(s:JSONObject,f:CruiseFrame,job:AutomationJob?):Boolean {
        if (job!=AutomationJob.RefillEnergy && job!=AutomationJob.MakeModules && !CruiseSupply.pending(s)) return false
        if (f.raw.optBoolean("displayTransition") || f.raw.optBoolean("truncated") ||
            CruiseEntranceSafety.protectedSurface(f) || CruiseEntranceSafety.knownInspection(f) ||
            CruisePopups.present(f) || CruiseMirrorScenes.eventPresent(f)) return false
        return CruiseEntranceTargets.selected(f,"Lobby") && stamina(f)!=null
    }

    private const val MODULE="MainUI.PurchaseEnkephalinModulePanel"
    private const val LUNACY="MainUI.ChargeEnkephalinByLunacyPanel"
    private const val BOX="MainUI.ChargeEnkephalinByEnkephalinBoxPanel"
    private val receipts=listOf("pending","unconfirmedInput","planTransaction","supplyTransaction","supplyState",
        "dailySkipTx","mirrorRewardTx","existingMirrorTx","shopTransaction","expectedBattleEntry",
        "observationTx","startBuffConfirm","themeRefreshTx",CruisePackObservation.KEY)

    /** The previous task can finish while the module tab is still visible.
     * Only its real success receipt and a unique Cancel can release that tab.
     * Never let navigation interpret a quote or a delivered tap as a purchase. */
    fun completedPanel(s:JSONObject,f:CruiseFrame):CruiseControl? {
        val index=s.optInt("planStep",-1)
        if(index<1 || s.optInt("completedInStep")!=0 || receipts.any(s::has) ||
            f.raw.optBoolean("truncated") || f.raw.optBoolean("touchActive") || f.raw.optBoolean("displayTransition"))return null
        val steps=s.optJSONObject("plan")?.optJSONArray("steps")?:return null
        val previous=steps.optJSONObject(index-1)?:return null
        if(steps.optJSONObject(index)==null)return null
        val receipt=s.optJSONObject("stepResults")?.optJSONObject((index-1).toString())?:return null
        if(receipt.optString("status")!="success" || receipt.optInt("completed")<=0)return null
        val expected=when(previous.optString("job")){
            "MakeModules"->MODULE
            "RefillEnergy"->if(previous.optJSONObject("options")?.optString("source")=="boxes")BOX else LUNACY
            else->return null
        }
        if(!CruiseEntranceSafety.onlyEnergyPanel(f,expected))return null
        return f.controls.singleOrNull {
            it.id!=0 && it.path.endsWith("/[Button]Cancel") &&
                it.path.split('/').any{part->part.substringAfterLast(']').removeSuffix("(Clone)")=="PurchaseEnkephalinUIPopup"}
        }
    }

    fun quotedPrice(panel:JSONObject):Int? {
        val shown=CruisePlanRunner.plainNumber(panel.optString("priceText"))?:return null
        return shown.takeIf{it>0&&it==panel.optInt("price",-1)}
    }
    fun refill(s:JSONObject,f:CruiseFrame,step:AutomationStep,now:Long):CruiseBattle.Action? {
        val panel=CruisePlanRunner.data(f,"MainUI.ChargeEnkephalinByLunacyPanel").singleOrNull()
        val resources=CruisePlanRunner.data(f,"Cruise.UserResources").singleOrNull()
        val tx=s.optJSONObject("planTransaction")
        if(tx!=null) {
            if(tx.optString("kind")!="refill" || tx.optInt("pid",f.pid)!=f.pid)
                return CruisePlanRunner.stop(s,"兑换尚未确认，请核对游戏中的体力与狂气")
            val energy=resources?.optInt("energy",-1)?.takeIf{it>=0}?:panel?.optInt("energyBefore",-1)?:-1
            val balance=resources?.optInt("lunacy",-1)?.takeIf{it>=0}?:panel?.optInt("lunacy",-1)?:-1
            val charged=tx.has("balance") && balance==tx.getInt("balance")-tx.getInt("cost")
            val countChanged=panel?.optInt("purchasedToday",-1)==tx.getInt("before")+1
            val received=energy>=tx.optInt("expectedEnergy",tx.getInt("energy")+1)
            if(received && (charged || !tx.has("balance")&&countChanged)) {
                val count=tx.getInt("before")+1
                s.put("lunacyUsed",s.optInt("lunacyUsed")+tx.getInt("cost"))
                    .put("refillsUsed",s.optInt("refillsUsed")+1).put("refillConfirmed",count)
                s.remove("planTransaction");s.remove("planNavigation")
                if(count>=step.options.getInt("dailyTarget")) {CruisePlanRunner.finishStep(s,step);return null}
            } else {
                if(CruiseWaitClock.expired(s,tx.optLong("at"),now))return CruisePlanRunner.stop(s,"兑换结果尚未确认，不会重复扣费")
                s.put("label","等待体力到账")
                // Some entry points close the panel after a successful purchase. Reopening
                // is navigation only; the outstanding confirmation is never sent twice.
                return if(panel==null)CruisePlanRunner.energyPage(s,f,false,now) else null
            }
        }
        if(panel==null)return CruisePlanRunner.energyPage(s,f,false,now)
        if(!panel.has("purchasedToday"))return CruisePlanRunner.waitOrPause(s,now,"等待兑换次数")
        val used=panel.getInt("purchasedToday")
        if(used<s.optInt("refillConfirmed")) {
            val close=f.controls.singleOrNull{it.path.contains("PurchaseEnkephalinUIPopup")&&it.path.endsWith("/[Button]Cancel")}
            return CruisePlanRunner.send(s,f,close,"刷新兑换结果",now)
        }
        if(used>=step.options.getInt("dailyTarget")){CruisePlanRunner.finishStep(s,step);return null}
        val price=quotedPrice(panel)
        if(price==null) {
            if(!s.has("priceWaitAt"))s.put("priceWaitAt",now)
            if(now-s.optLong("priceWaitAt")<3000){s.put("label","等待兑换价格刷新");return null}
            if(s.optInt("priceRefreshCount",-1)!=used) {
                val close=f.controls.singleOrNull{it.path.contains("PurchaseEnkephalinUIPopup")&&it.path.endsWith("/[Button]Cancel")}
                if(close!=null) {
                    s.put("priceRefreshCount",used);s.remove("priceWaitAt");s.remove("planNavigation")
                    return CruisePlanRunner.send(s,f,close,"刷新兑换价格",now)
                }
            }
            return CruisePlanRunner.stop(s,"兑换价格未就绪，已暂停")
        }
        s.remove("priceWaitAt")
        val balance=resources?.optInt("lunacy",-1)?.takeIf{it>=0}?:panel.optInt("lunacy",-1)
        val energy=resources?.optInt("energy",-1)?.takeIf{it>=0}?:panel.optInt("energyBefore",-1)
        if(balance<0||energy<0||used<0)return CruisePlanRunner.waitOrPause(s,now,"等待体力与狂气余额")
        if(panel.has("dailyLimit") && used>=panel.getInt("dailyLimit"))return CruisePlanRunner.stop(s,"已达到游戏今日兑换上限")
        if(price>step.options.getInt("maxLunacy")-s.optInt("lunacyUsed") || price>balance)
            return CruisePlanRunner.stop(s,"达到狂气上限或余额不足，已停止兑换")
        val button=CruisePlanRunner.button(f,panel,"confirm")?:return CruisePlanRunner.waitOrPause(s,now,"等待兑换按钮")
        val action=CruisePlanRunner.send(s,f,button,"兑换体力 · ${used+1}/${step.options.getInt("dailyTarget")}",now,"plan_refill")?:return null
        s.put("planTransaction",JSONObject().put("kind","refill").put("before",used).put("energy",energy)
            .put("balance",balance).put("expectedEnergy",panel.optInt("energyAfter",energy+1).coerceAtLeast(energy+1))
            .put("cost",price).put("pid",f.pid).put("at",now))
        return action
    }
}
