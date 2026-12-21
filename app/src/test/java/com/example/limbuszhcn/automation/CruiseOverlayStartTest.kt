package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseOverlayStartTest {
    private val team=AutomationProfile("t","测试",AalcImportKind.Team,1,
        JSONObject().put("_gameFormationId",0).put("team_number",1).put("use_team_code",false),emptyList())
    private val draft=CruisePresetSelection.Draft("t","damage",CruisePlanSettings(
        mirror=true,saveRewards=false,weeklyBonus=1,existingMirror=ExistingMirrorAction.Discard))
    private fun session(status:String)=JSONObject().put("id","last").put("status",status)
    private fun rejects(run:()->Unit){assertThrows(IllegalArgumentException::class.java){run()}}

    @Test fun claimingPreviousRunAndSavingNewRewardsDoesNotCarryOverTheAllowance() {
        val keep=draft.copy(plan=draft.plan.copy(saveRewards=true,weeklyBonus=0,existingMirror=ExistingMirrorAction.Claim))
        val first=CruiseOverlayStart.prepare(keep,team,null).withSettlementLimit(7)
        assertTrue(CruiseSettlementConsent.reviewHint(first.settings,first.settlementLimit).contains("上次探索"))
        assertTrue(CruiseSettlementConsent.reviewHint(draft.plan,7).contains("所有轮次"))
        val reopened=CruiseOverlayStart.prepare(keep,team,null)
        assertEquals(0,reopened.settlementLimit)
        assertFalse(reopened.plan.steps.single().options.has(CruiseSettlementConsent.LIMIT))
        assertTrue(CruiseSettlementConsent.reviewHint(reopened.settings,0).contains("已核实"))
    }

    @Test fun netStarsBelongOnlyToThisReviewAndDoNotReplaceThePlanOrTeamChecks() {
        val review=CruiseOverlayStart.prepare(draft,team,null)
        val approved=review.withSettlementLimit(118)
        approved.validate(draft,team,null)
        val step=AutomationPlan.parse(approved.plan.json()).steps.single()
        assertTrue(CruiseSettlementConsent.permits(JSONObject(),step,118))
        assertFalse(CruiseSettlementConsent.permits(JSONObject(),step,119))
        assertFalse(CruiseSettlementConsent.permits(JSONObject().put(CruiseSettlementConsent.SPENT,100),step,19))
        assertEquals(118,approved.settlementLimit)
        assertEquals(0,review.settlementLimit)
        assertFalse(approved.withSettlementLimit(0).plan.steps.single().options.has(CruiseSettlementConsent.LIMIT))
        assertFalse(approved.settings.json().has(CruiseSettlementConsent.LIMIT))
        assertEquals(0,CruiseOverlayStart.prepare(draft,team,null).settlementLimit)
        rejects{approved.validate(draft.copy(policy="winrate"),team,null)}
        rejects{approved.withSettlementLimit(-1)}
        rejects{approved.withSettlementLimit(100001)}
        val save=draft.copy(plan=draft.plan.copy(saveRewards=true,existingMirror=ExistingMirrorAction.Continue))
        rejects{CruiseOverlayStart.prepare(save,team,null).withSettlementLimit(100)}
    }

    @Test fun idleOrCompletedTasksAcceptOnlyTheReviewedPlan() {
        for(previous in listOf(null,session("done"),session("ended"))) {
            val review=CruiseOverlayStart.prepare(draft,team,previous)
            val reloaded=team.copy(configuration=JSONObject(team.configuration.toString()))
            review.validate(draft.copy(plan=CruisePlanSettings.parse(JSONObject(draft.plan.json().toString()))),reloaded,previous)
            assertEquals(team.id,review.plan.profileId)
            assertEquals(AutomationJob.Mirror,review.plan.steps.single().job)
            assertFalse(review.plan.steps.single().options.has(CruiseSettlementConsent.LIMIT))
            assertFalse(review.plan.steps.single().options.has(CruiseSettlementConsent.PREVIEW))
            rejects{review.validate(draft.copy(policy="winrate"),reloaded,previous)}
            rejects{review.validate(draft.copy(plan=draft.plan.copy(refill=true)),reloaded,previous)}
            rejects{review.validate(draft,reloaded.copy(configuration=reloaded.configuration.put("_gameFormationId",1)),previous)}
            rejects{review.validate(draft,team,session("done").put("id","different"))}
        }
    }

    @Test fun busyOrInvalidSelectionsNeverReplaceAPlan() {
        val old=CruiseOverlayStart.prepare(draft,team,session("done"))
        for(status in listOf("paused","waiting","running","recovering","unknown")) {
            rejects{CruiseOverlayStart.prepare(draft,team,session(status))}
            rejects{old.validate(draft,team,session(status))}
        }
        rejects{CruiseOverlayStart.prepare(draft,null,null)}
        rejects{CruiseOverlayStart.prepare(draft.copy(profile="other"),team,null)}
        rejects{CruiseOverlayStart.prepare(draft.copy(plan=CruisePlanSettings(battle=false)),team,null)}
        rejects{CruiseOverlayStart.prepare(draft,team.copy(configuration=JSONObject(team.configuration.toString())
            .put(CruiseTeamChanges.SAVED,JSONObject())),null)}
    }

    @Test fun doNotOverwriteLastRewardBeforeItIsCounted() {
        val last=session("done").put("earningsStart",JSONObject()).put("plan",JSONObject())
        val review=CruiseOverlayStart.prepare(draft,team,last)
        rejects{review.validate(draft,team,last)}
        review.validate(draft,team,last.put("earningsSettled",true))
    }

    @Test fun overlayAndHostShareSpendingAndDiscardWarnings() {
        val settings=draft.plan.copy(refill=true,boxes=true,boxCount=3)
        val lines=cruiseResourceReview(settings,null,0).associateBy{it.label}
        assertTrue(lines.getValue("狂气上限").warning)
        assertEquals("3 个",lines.getValue("启动时使用盒子").value)
        assertEquals(ExistingMirrorAction.Discard.title,lines.getValue("已有探索").value)
        assertTrue(lines.getValue("已有探索").warning)
        assertEquals("每轮 1 次",lines.getValue("每周加成").value)
        assertFalse("本次领奖" in lines)
        assertTrue(cruiseResourceReview(settings,null,18).any{it.label=="本次领奖" && it.warning})
        assertTrue(cruiseResourceReview(CruisePlanSettings(),null,0).isEmpty())
    }
}
