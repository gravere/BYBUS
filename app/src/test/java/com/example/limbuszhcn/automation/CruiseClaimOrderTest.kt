package com.example.limbuszhcn.automation

import org.junit.Assert.*
import org.junit.Test

class CruiseClaimOrderTest {
    private val claims = listOf(AutomationJob.ClaimMissions, AutomationJob.ClaimPass, AutomationJob.ClaimMail)
    @Test fun beforeMirrorRunsOnceAfterDailyAndPreservesTheBudget() {
        for(runs in listOf(0,1,4)) for(mask in 0..7) {
            val base=CruisePlanSettings(daily=true,mirror=true,saveRewards=false,mirrorRuns=runs,
                missions=mask and 1!=0,pass=mask and 2!=0,mail=mask and 4!=0)
            val selected=claims.filterIndexed { i,_-> mask and (1 shl i)!=0 }
            val daily=listOf(AutomationJob.Experience, AutomationJob.Thread)
            val old=base.plan()
            val early=CruisePlanSettings.parse(base.copy(rewardsBeforeMirror=true).json()).plan()
            assertEquals(daily+AutomationJob.Mirror+selected,old.steps.map{it.job})
            assertEquals(daily+selected+AutomationJob.Mirror,early.steps.map{it.job})
            assertEquals(old.budget,early.budget)
            assertEquals(runs==0,early.steps.last().options.optBoolean("repeatUntilNoReward"))
            assertEquals(early.steps.map{it.job},AutomationPlan.parse(early.json()).steps.map{it.job})
        }
    }
    @Test fun noDungeonStillCollectsOnceAndOldPlansKeepTheirOrder() {
        val p=CruisePlanSettings(missions=true,pass=true,mail=true)
        assertFalse(p.json().has("rewardsBeforeMirror"))
        assertFalse(CruisePlanSettings.parse(p.json()).rewardsBeforeMirror)
        assertEquals(claims,p.copy(rewardsBeforeMirror=true).plan().steps.map{it.job})
    }
}
