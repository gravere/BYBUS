package com.example.limbuszhcn.automation

import org.json.JSONObject

/** A signed settlement quote, bounded by this round's already approved observation. */
internal object CruiseRewardStarlight {
    enum class Quote { Verified, AwaitingBalance, Rejected }

    fun verified(s:JSONObject,f:CruiseFrame,panel:JSONObject)=verify(s,f,panel)==Quote.Verified

    fun verify(s:JSONObject,f:CruiseFrame,panel:JSONObject):Quote {
        if(!panel.has("starlightCost"))return Quote.Rejected
        val cost=panel.getLong("starlightCost")
        if(cost !in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong())return Quote.Rejected
        if(cost==0L)return Quote.Verified
        val accepted=s.optLong("observationSpent")-s.optLong("settledObservationSpent")
        if(accepted<0||!panel.has("observationConsumed")||panel.getLong("observationConsumed")!=accepted)return Quote.Rejected
        // Other starlight spending has no execution authorization in this flow.
        if(listOf("packStarlightConsumed","skillStarlightConsumed","refreshStarlightConsumed")
                .any{!panel.has(it)||panel.getLong(it)!=0L})return Quote.Rejected
        val start=s.optJSONObject("startBuffObservation")?:return Quote.Rejected
        if(!start.has("charged")||start.getBoolean("charged")||!start.has("quoteStarlightCost")||start.getLong("quoteStarlightCost")>0)return Quote.Rejected
        // Earnings can reduce the net debit (or produce a credit), never authorize
        // an additional charge beyond what this task already observed and accepted.
        if(cost>accepted)return Quote.Rejected
        // Balance refresh is asynchronous. A proven, authorized quote does not
        // become invalid simply because this frame lacks the current balance.
        if(!CruiseStarlight.fresh(f))return Quote.AwaitingBalance
        val before=CruiseStarlight.balance(f.raw.optJSONObject("inventory"))?:return Quote.AwaitingBalance
        return if(before.toLong()-cost in 0..Int.MAX_VALUE.toLong())Quote.Verified else Quote.Rejected
    }
}
