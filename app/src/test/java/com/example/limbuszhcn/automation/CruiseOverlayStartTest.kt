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

    @Test fun floatingReviewMayOnlyTakeTheExactReviewedStandaloneBattle() {
        assertTrue(CruiseOverlayStart.eligible(null))
        assertTrue(CruiseOverlayStart.eligible(session("idle")))
        for(status in listOf("waiting","running","paused","recovering")){
            val active=session(status)
            assertFalse(CruiseOverlayStart.eligible(active))
            val solo=session(status).put("smartOnly",true)
            assertTrue(CruiseOverlayStart.eligible(solo))
            val review=CruiseOverlayStart.prepare(draft,team,solo,allowSolo=true)
            assertTrue(CruiseOverlayStart.permits(solo,review,null))
            assertTrue(CruiseOverlayStart.permits(solo,null,review))
            assertFalse(CruiseOverlayStart.permits(solo,review,review))
            assertFalse(CruiseOverlayStart.permits(active,review,null))
            assertFalse(CruiseOverlayStart.permits(solo.put("id","new"),review,null))
            assertFalse(CruiseOverlayStart.eligible(solo.put("plan",JSONObject())))
        }
    }

    @Test fun menuAndRailFitEvenAtTheSmallestGameHeight(){
        for((w,h) in listOf(720 to 284, 284 to 720, 320 to 240, 1240 to 680, 246 to 190))
            for(edge in listOf("auto","top","bottom","left","right"))
                for(page in FloatPage.entries)for(active in listOf(true,false))for(big in listOf(true,false)){
                    val box=FloatLayout.fit(w,h,edge,page,false,active,active,false,big)
                    assertTrue(box.width in 1..w && box.height in 1..h)
                    if(page==FloatPage.Bar && !box.vertical && w>=300){
                        assertTrue(box.width-48-48-(if(box.tight)48 else 56)-(if(active && box.tight)48 else if(active)96 else 0)>=94)
                    }
                    val mini=FloatLayout.fit(w,h,edge,page,true,active,false,false,big)
                    assertEquals(FloatLayout(48,48),mini)
                }
    }

    @Test fun embeddedReviewOnlyReplacesTheSameStandaloneHelmAfterConfirmation() {
        val solo=session("running").put("smartOnly",true)
        rejects { CruiseOverlayStart.prepare(draft,team,solo) }
        val review=CruiseOverlayStart.prepare(draft,team,solo,allowSolo=true).withSettlementLimit(12)
        assertTrue(review.replacesSolo)
        assertTrue(review.retiringSolo(solo))
        review.validate(draft,team,solo)
        assertEquals("running",solo.getString("status"))
        assertFalse(solo.has("plan"))
        rejects { review.validate(draft,team,session("waiting").put("smartOnly",true).put("id","other")) }
        rejects { review.validate(draft,team,session("done").put("smartOnly",true)) }
        rejects { review.validate(draft,team,session("running").put("plan",JSONObject())) }
        rejects { CruiseOverlayStart.prepare(draft,team,session("paused").put("smartOnly",true).put("plan",JSONObject()),true) }
        rejects { CruiseOverlayStart.prepare(draft,team,session("recovering"),true) }
    }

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
