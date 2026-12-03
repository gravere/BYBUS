package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Count a purchase from changed game data, never from a delivered tap or a preview label. */
internal object CruiseEnergy {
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
