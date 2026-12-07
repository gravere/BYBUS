package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Signed net account consumption from the game: positive debits, negative credits. */
internal object CruiseRewardStarlight {
    enum class Quote { Verified, AwaitingBalance, Rejected }
    private val otherDebits=listOf("packStarlightConsumed","skillStarlightConsumed","refreshStarlightConsumed")

    fun verified(s:JSONObject,f:CruiseFrame,panel:JSONObject)=verify(s,f,panel)==Quote.Verified

    // Snapshot the verified confirmation only after its exact touch was delivered.
    // The game clears the opening quote during the outgoing animation.
    fun openingDelivered(s:JSONObject,pending:JSONObject) {
        val confirmation=s.optJSONObject("startBuffConfirm")?:return
        if(confirmation.optString("phase")!="sent"||confirmation.optInt("pid")!=pending.optInt("pid"))return
        val extra=confirmation.optLong("extra",-1)
        if(extra !in 0..100000L)return
        s.put("openingStarlightReceipt",JSONObject().put("extra",extra)
            .put("planStep",s.optInt("planStep")).put("round",s.optInt("completedInStep")).apply {
                confirmation.optInt("starBefore",-1).takeIf{it>=0}?.let{put("starBefore",it)}
            })
    }

    private data class Opening(val extra:Long,val before:Long?)
    private fun openingAuthorization(s:JSONObject):Opening? {
        s.optJSONObject("openingStarlightReceipt")?.let { proof ->
            if(proof.optInt("planStep",-1)==s.optInt("planStep")&&proof.optInt("round",-1)==s.optInt("completedInStep"))
                return proof.optLong("extra",-1).takeIf{it in 0..100000L}
                    ?.let{Opening(it,proof.optLong("starBefore",-1).takeIf{before->before in 0..Int.MAX_VALUE.toLong()})}
        }
        // Compatibility for a round started before this build. Never infer a paid
        // authorization from the toggle or an unsubmitted preview.
        val legacy=s.optJSONObject("startBuffObservation")?:return null
        return Opening(0,null).takeIf{legacy.has("charged")&&!legacy.optBoolean("charged")&&
            legacy.has("quoteStarlightCost")&&legacy.optLong("quoteStarlightCost",1)<=0}
    }

    fun verify(s:JSONObject,f:CruiseFrame,panel:JSONObject,step:AutomationStep?=null):Quote {
        val cost=panel.optLong("starlightCost",Long.MIN_VALUE)
        if(cost !in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong())return Quote.Rejected
        if(cost==0L)return Quote.Verified
        var minimumBalance=0L
        if(cost>0L&&step!=null&&CruiseSettlementConsent.hasLimit(step)) {
            if(!CruiseSettlementConsent.permits(s,step,cost))return Quote.Rejected
        } else if(cost>0L) {
            val spent=s.optLong("observationSpent"); val settled=s.optLong("settledObservationSpent")
            if(spent<0||settled !in 0..spent)return Quote.Rejected
            val accepted=spent-settled
            if(panel.optLong("observationConsumed",-1)!=accepted||
                otherDebits.any{panel.optLong(it,-1)!=0L})return Quote.Rejected
            val opening=openingAuthorization(s)?:return Quote.Rejected
            if(cost>accepted&&cost-accepted>opening.extra)return Quote.Rejected
            // Both immediate and deferred opening charges share the same allowance.
            // Anchor the whole round to the balance before the confirmed opening;
            // otherwise a charge already taken at entry could be counted twice.
            if(opening.extra>0) {
                val anchor=opening.before?.takeIf{it>=opening.extra}?:return Quote.Rejected
                minimumBalance=maxOf(0L,anchor-opening.extra-accepted)
            }
        }
        // A credit has no spending authorization requirement, but still needs
        // a fresh in-process balance and a valid post-settlement amount.
        if(!CruiseStarlight.fresh(f))return Quote.AwaitingBalance
        val before=CruiseStarlight.balance(f.raw.optJSONObject("inventory"))?:return Quote.AwaitingBalance
        return if(before.toLong()-cost in minimumBalance..Int.MAX_VALUE.toLong())Quote.Verified else Quote.Rejected
    }
}
