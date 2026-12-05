package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** Missing/stale data never authorizes spending. These values are game observations, not estimates. */
internal object CruiseStarlight {
    fun balance(inventory:JSONObject?):Int?=inventory?.takeIf{it.optBoolean("ready")&&it.has("starlight")}
        ?.optInt("starlight",-1)?.takeIf{it>=0}
    fun maximum(inventory:JSONObject?,catalog:JSONObject?=null):Int?=
        inventory?.optInt("observationMaximum")?.takeIf{it in 1..16}
            ?:catalog?.takeIf{it.optInt("mirrorDungeon",-1)>0&&
                it.optInt("mirrorDungeon")==inventory?.optInt("mirrorDungeon",-2)}?.optInt("maximum")?.takeIf{it in 1..16}
    fun cost(inventory:JSONObject?,count:Int):Int? {
        if(count==0)return 0
        if(count !in 1..16)return null
        val a=inventory?.optJSONArray("observationPrices")?:return null
        if(a.length()>16)return null
        return (0 until a.length()).mapNotNull(a::optJSONObject).filter{it.optInt("count")==count}
            .singleOrNull()?.takeIf{it.has("cost")}?.optInt("cost",-1)?.takeIf{it>=0}
    }
    fun points(inventory:JSONObject?,identity:Int):JSONObject? {
        if(CruiseInventory.owned(inventory,identity)!=true)return null
        val a=inventory?.optJSONArray("personalityPoints")?:return null
        if(a.length()>2048)return null
        return (0 until a.length()).mapNotNull(a::optJSONObject).singleOrNull{it.optInt("id")==identity}
            ?.takeIf{it.has("starlight")&&it.optInt("starlight",-1)>=0&&it.has("startBonus")&&it.optInt("startBonus",-1)>=0}
    }
    fun fresh(f:CruiseFrame):Boolean {
        val i=f.raw.optJSONObject("inventory")?:return false
        return i.optBoolean("ready")&&i.optString("session").startsWith("${f.pid}-")&&
            f.raw.optLong("capturedMs",-10001)-i.optLong("sampledAt",-1) in -1000..10_000&&i.optLong("sampledAt")>0
    }
    fun issue(inventory:JSONObject?,strategy:MirrorStrategy,maximum:Int?=maximum(inventory),requireMaximum:Boolean=true,
        available:Int?=balance(inventory)):String? {
        if(strategy.skipGiftObservation||strategy.observedGifts.isEmpty())return null
        if(maximum==null&&requireMaximum)return "等待观测数量上限"
        if(maximum!=null&&strategy.observedGifts.size>maximum)return "饰品观测超出 $maximum 件上限，请重新配置任务"
        val cost=cost(inventory,strategy.observedGifts.size)?:return "等待观测价格读取"
        val balance=available?.takeIf{it>=0}?:return "等待星芒余额读取"
        if(cost>balance)return "星芒不足：需要 $cost，剩余 $balance；请重新配置任务"
        if(cost>strategy.observationBudget)return "观测需要 $cost 星芒，超出本轮预算；请重新配置任务"
        return null
    }
    fun beforeRound(s:JSONObject,f:CruiseFrame,strategy:MirrorStrategy,now:Long):Boolean {
        if(strategy.skipGiftObservation||strategy.observedGifts.isEmpty())return true
        if(!fresh(f)){CruisePlanRunner.waitOrPause(s,now,"刷新星芒余额");return false}
        // On a fresh game process the observation UI may not exist until entry.
        // Validate the real price/balance now; its instance limit is mandatory again
        // inside CruiseObservation before selecting or submitting any purchase.
        val error=issue(f.raw.optJSONObject("inventory"),strategy,requireMaximum=false)?:return true
        if(error.startsWith("等待"))CruisePlanRunner.waitOrPause(s,now,error)else CruisePlanRunner.stop(s,error)
        return false
    }
    /** After the server reward result, wait for a newer complete inventory sample. */
    fun settleRound(s:JSONObject,f:CruiseFrame,tx:JSONObject,now:Long):Boolean {
        val i=f.raw.optJSONObject("inventory")
        if(!tx.has("starSample"))tx.put("starSample",i?.optLong("sampledAt",-1)?:-1).put("starWaitAt",now)
        if(!fresh(f)||i==null||i.optLong("sampledAt",-1)<=tx.optLong("starSample")||
            balance(i)==null||!i.has("personalityPoints")) {
            s.put("label","刷新本轮星芒与人格贡献")
            if(CruiseWaitClock.expired(s,tx.optLong("starWaitAt"),now))CruisePlanRunner.stop(s,"未能刷新本轮星芒，领奖已完成；请恢复后重新核对")
            return false
        }
        // The consumption quote can clamp a net credit to zero. A separately awarded
        // positive balance is valid; a debit beyond the approved quote never is.
        if(tx.has("starBefore")&&balance(i)!!.toLong()<tx.getLong("starBefore")-tx.getLong("starlightCost")) {
            s.put("label","核对星芒结算结果")
            if(CruiseWaitClock.expired(s,tx.optLong("starWaitAt"),now))CruisePlanRunner.stop(s,"星芒结算与报价不一致，领奖已完成；不会重复领取")
            return false
        }
        val rows=s.optJSONArray("starlightRounds")?:JSONArray()
        val entry=JSONObject().put("round",s.optInt("mirrorRoundsDone")+1).put("starlight",balance(i))
            .put("personalityPoints",JSONArray(i.getJSONArray("personalityPoints").toString())).put("at",now)
        rows.put(entry);while(rows.length()>20)rows.remove(0)
        s.put("starlightRounds",rows).put("latestStarlight",balance(i));return true
    }
}
