package com.example.limbuszhcn.automation

import org.json.JSONObject

/** This opt-in exists only on the task started from the review dialog, never in presets. */
internal object CruiseSettlementConsent {
    const val MAX=100000
    const val LIMIT="confirmedNetStarlightLimit"
    const val PREVIEW="settlementPreviewOnly"
    const val SPENT="confirmedNetStarlightUsed"

    fun available(plan:CruisePlanSettings) = plan.mirror &&
        (!plan.saveRewards || plan.existingMirror==ExistingMirrorAction.Claim)

    fun reviewHint(plan:CruisePlanSettings,limit:Int):String = when {
        limit==0 -> "仅接受已核实的开局和观测费用。"
        plan.saveRewards -> "只用于领取上次探索的奖励，本轮保留奖励。"
        else -> "所有轮次合计，仅本次有效。"
    }

    fun freeze(plan:AutomationPlan,limit:Int,preview:Boolean):AutomationPlan {
        require(limit in 0..MAX)
        val mirror=plan.steps.singleOrNull{it.job==AutomationJob.Mirror}
        if(preview) {
            requireNotNull(mirror)
            return plan.copy(steps=listOf(mirror.copy(count=1,options=JSONObject()
                .put("hard",mirror.options.optBoolean("hard")).put(LIMIT,limit).put(PREVIEW,true))),
                budget=AutomationBudget(),repeat=false,repeatFromStep=0)
        }
        if(limit==0||mirror==null)return plan
        if(mirror.options.optBoolean("saveRewards",true)&&
            ExistingMirrorAction.parse(mirror.options.optString("existingMirror"))!=ExistingMirrorAction.Claim)return plan
        return plan.copy(steps=plan.steps.map {
            if(it===mirror)it.copy(options=JSONObject(it.options.toString()).put(LIMIT,limit)) else it
        })
    }

    fun previewStep(s:JSONObject):AutomationStep? {
        val step=s.optJSONObject("plan")?.optJSONArray("steps")?.optJSONObject(s.optInt("planStep"))?:return null
        val options=step.optJSONObject("options")?:return null
        if(step.optString("job")!="Mirror"||!options.optBoolean(PREVIEW))return null
        return AutomationStep(AutomationJob.Mirror,1,options)
    }

    fun hasLimit(step:AutomationStep)=step.options.has(LIMIT)
    fun permits(s:JSONObject,step:AutomationStep,cost:Long):Boolean {
        val cap=step.options.optLong(LIMIT,-1)
        val used=s.optLong(SPENT)
        return cap in 1..MAX.toLong()&&used in 0..cap&&cost in 1..(cap-used)
    }
}
