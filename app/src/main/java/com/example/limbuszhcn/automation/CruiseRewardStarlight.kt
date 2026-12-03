package com.example.limbuszhcn.automation

import org.json.JSONObject

/** A signed settlement quote, bounded by this round's already approved observation. */
internal object CruiseRewardStarlight {
    fun verified(s:JSONObject,f:CruiseFrame,panel:JSONObject):Boolean {
        if(!panel.has("starlightCost"))return false
        val cost=panel.getLong("starlightCost")
        if(cost !in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong())return false
        if(cost==0L)return true
        if(!CruiseStarlight.fresh(f))return false
        val before=CruiseStarlight.balance(f.raw.optJSONObject("inventory"))?:return false
        if(before.toLong()-cost !in 0..Int.MAX_VALUE.toLong())return false
        val accepted=s.optLong("observationSpent")-s.optLong("settledObservationSpent")
        if(accepted<0||!panel.has("observationConsumed")||panel.getLong("observationConsumed")!=accepted)return false
        // Other starlight spending has no execution authorization in this flow.
        if(listOf("packStarlightConsumed","skillStarlightConsumed","refreshStarlightConsumed")
                .any{!panel.has(it)||panel.getLong(it)!=0L})return false
        val start=s.optJSONObject("startBuffObservation")?:return false
        if(!start.has("charged")||start.getBoolean("charged")||!start.has("quoteStarlightCost")||start.getLong("quoteStarlightCost")>0)return false
        // Earnings can reduce the net debit (or produce a credit), never authorize
        // an additional charge beyond what this task already observed and accepted.
        return cost<=accepted
    }
}
