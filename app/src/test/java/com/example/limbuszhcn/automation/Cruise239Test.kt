package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Cruise239Test {
    private val cfg=CruisePlanSettings(mirror=true,hard=true,saveRewards=false,weeklyBonus=0,maxModules=5,automaticModules=false)
    private val step=cfg.plan().steps.single()
    private fun state()=JSONObject().put("status","running").put("plan",cfg.plan().json())
        .put("observationSpent",270).put("startBuffObservation",JSONObject().put("charged",false).put("quoteStarlightCost",0))
    private fun panel(cost:Int=170)=JSONObject().put("type","MainUI.MirrorDungeonRewardPopup_Season4")
        .put("hard",true).put("selectedBonus",0).put("rewardBonus",0).put("remainingBonus",3)
        .put("moduleCost",5).put("starlightCost",cost).put("confirmable",true).put("confirm",1)
        .put("observationConsumed",270).put("packStarlightConsumed",0).put("skillStarlightConsumed",0).put("refreshStarlightConsumed",0)
    private fun frame(p:JSONObject?,time:Long=3000,star:Int=2630,modules:Int=62)=CruiseFrame(7,time,time,1200,800,
        (1..3).map{CruiseControl(it,"UI/Button$it",emptyList(),it*100.0,100.0)},"settlement",
        JSONObject().put("capturedMs",time).put("models",JSONArray().apply {
            if(p!=null)put(p)
            put(JSONObject().put("type","Cruise.UserResources").put("modules",modules))
            put(JSONObject().put("type","Cruise.MirrorSave").put("running",p!=null))
        }).put("inventory",JSONObject().put("ready",true).put("session","7-1").put("sampledAt",time)
            .put("starlight",star).put("personalityPoints",JSONArray())))

    @Test fun realDeferredObservationQuoteIsConfirmedOnceAndReceiptedExactly() {
        val s=state()
        assertEquals("plan_mirror_review",CruiseMirrorRewards.next(s,frame(panel()),step,3000)?.purpose)
        assertEquals(170,s.getJSONObject("mirrorRewardTx").getInt("starlightCost"))
        assertEquals("plan_mirror_receive",CruiseMirrorRewards.next(s,frame(panel().put("receive",2),4000),step,4000)?.purpose)
        assertNull(CruiseMirrorRewards.next(s,frame(panel().put("receive",2),4500),step,4500))
        assertNull(CruiseMirrorRewards.next(s,frame(null,5000,2460,57),step,5000))
        assertNull(CruiseMirrorRewards.next(s,frame(null,9000,2460,57),step,9000))
        assertEquals(1,s.optInt("planStep"));assertEquals(5,s.optInt("modulesUsed"))
        assertEquals(0,s.optInt("weeklyBonusesUsed"));assertEquals(3,s.optInt("mirrorBonusRemaining"))
        assertEquals(270,s.optInt("settledObservationSpent"));assertFalse(s.has("mirrorRewardTx"))
    }
    @Test fun live118PackObservationQuoteRequiresAndHonorsExplicitTaskConsent() {
        val p=panel(118).put("hard",false).put("observationConsumed",0).put("packStarlightConsumed",140)
        val normal=cfg.copy(hard=false).plan()
        fun approved(cap:Int)=CruiseSettlementConsent.freeze(normal,cap,false)
        fun task(plan:AutomationPlan)=JSONObject().put("status","running").put("plan",plan.json())
        val plan=approved(118); val mirror=plan.steps.single()
        assertFalse(normal.steps.single().options.has(CruiseSettlementConsent.LIMIT))
        for(cap in listOf(0,117)) {
            val tooLow=approved(cap); val stopped=task(tooLow)
            assertNull(CruiseMirrorRewards.next(stopped,frame(p,star=3019,modules=81),tooLow.steps.single(),3000))
            assertFalse(stopped.has("mirrorRewardTx"));assertEquals("paused",stopped.optString("status"))
        }
        val s=task(plan)
        assertNull(CruiseMirrorRewards.next(s,frame(p,star=117,modules=81),mirror,3000))
        assertFalse(s.has("mirrorRewardTx"))
        s.put("status","running").remove("planNavigation")
        assertEquals("plan_mirror_review",CruiseMirrorRewards.next(s,frame(p,4000,3019,81),mirror,4000)?.purpose)
        assertNull(CruiseMirrorRewards.next(JSONObject(s.toString()),frame(panel(119).put("hard",false).put("receive",2),5000,3019,81),mirror,5000))
        assertEquals("plan_mirror_receive",CruiseMirrorRewards.next(s,frame(p.put("receive",2),5000,3019,81),mirror,5000)?.purpose)
        assertNull(CruiseMirrorRewards.next(s,frame(p,5200,3019,81),mirror,5200))
        assertNull(CruiseMirrorRewards.next(s,frame(null,6000,2901,76),mirror,6000))
        assertNull(CruiseMirrorRewards.next(s,frame(null,10000,2901,76),mirror,10000))
        assertEquals(118,s.getInt(CruiseSettlementConsent.SPENT))
        assertEquals(5,s.getInt("modulesUsed"))
        assertFalse(CruiseSettlementConsent.permits(s,mirror,1))
    }

    @Test fun previewFromRealNegativeQuoteCannotSendAnyGameInput() {
        val configured=cfg.copy(hard=false,saveRewards=true).plan()
        val plan=CruiseSettlementConsent.freeze(configured,118,true)
        val s=JSONObject().put("status","running").put("plan",plan.json())
        assertEquals(0,plan.budget.maxModules)
        val p=panel(118).put("hard",false).put("packStarlightConsumed",140).put("receive",2)
        assertNull(CruisePlanRunner.next(s,frame(p,star=3019,modules=81),3000))
        assertEquals("paused",s.getString("status"))
        assertFalse(s.has("mirrorRewardTx"));assertFalse(s.has("pending"))
        assertFalse(s.has(CruiseSettlementConsent.SPENT))
    }

    @Test fun authorizedNetLossWaitsForFreshBalanceAtReviewAndReceive() {
        fun stale(f:CruiseFrame)=f.apply{raw.getJSONObject("inventory").put("sampledAt",1)}
        val s=state()
        assertNull(CruiseMirrorRewards.next(s,stale(frame(panel(),15000)),step,15000))
        assertEquals("running",s.getString("status"));assertFalse(s.has("mirrorRewardTx"))
        assertEquals("plan_mirror_review",CruiseMirrorRewards.next(s,frame(panel(),16000),step,16000)?.purpose)
        assertNull(CruiseMirrorRewards.next(s,stale(frame(panel().put("receive",2),17000)),step,17000))
        assertEquals("running",s.getString("status"));assertEquals("review",s.getJSONObject("mirrorRewardTx").getString("phase"))
        assertEquals("plan_mirror_receive",CruiseMirrorRewards.next(s,frame(panel().put("receive",2),18000),step,18000)?.purpose)
        assertNull(CruiseMirrorRewards.next(s,frame(null,19000,2460,57),step,19000))
        assertNull(CruiseMirrorRewards.next(s,frame(null,23000,2460,57),step,23000))
        assertEquals(1,s.getInt("planStep"));assertEquals(2460,s.getInt("latestStarlight"))
        assertFalse(s.has("mirrorRewardTx"))
    }

    @Test fun missingBalanceTimesOutAndInvalidLedgerIsNotTreatedAsTransient() {
        val s=state()
        fun missing(p:JSONObject,t:Long)=frame(p,t).apply{raw.getJSONObject("inventory").remove("starlight")}
        assertNull(CruiseMirrorRewards.next(s,missing(panel(),3000),step,3000))
        assertEquals("running",s.getString("status"));assertFalse(s.has("mirrorRewardTx"))
        val expired=3000L+CruiseWaitClock.RESPONSE_LIMIT+1
        assertNull(CruiseMirrorRewards.next(s,missing(panel(),expired),step,expired))
        assertEquals("paused",s.getString("status"));assertFalse(s.has("mirrorRewardTx"))
        val invalid=state()
        assertNull(CruiseMirrorRewards.next(invalid,missing(panel().put("packStarlightConsumed",1),3000),step,3000))
        assertEquals("paused",invalid.getString("status"));assertFalse(invalid.has("mirrorRewardTx"))
    }

    @Test fun changedQuoteCannotSlipThroughWhileBalanceRefreshes() {
        val s=state()
        assertEquals("plan_mirror_review",CruiseMirrorRewards.next(s,frame(panel()),step,3000)?.purpose)
        val changed=frame(panel(171).put("receive",2),4000).apply{raw.remove("inventory")}
        assertNull(CruiseMirrorRewards.next(s,changed,step,4000))
        assertEquals("paused",s.getString("status"))
        assertEquals("review",s.getJSONObject("mirrorRewardTx").getString("phase"))
    }

    @Test fun previousRoundsCannotAuthorizeANewDebit() {
        val s=state().put("settledObservationSpent",270)
        assertFalse(CruiseRewardStarlight.verified(s,frame(panel()),panel()))
        s.put("observationSpent",540)
        assertTrue(CruiseRewardStarlight.verified(s,frame(panel()),panel()))
    }
    @Test fun UnknownDebitsMissingLedgerAndOverspendRemainBlocked() {
        val bad=listOf(panel(271),panel().put("observationConsumed",271),
            panel().apply{remove("observationConsumed")},panel().put("packStarlightConsumed",1),
            panel().put("skillStarlightConsumed",1),panel().apply{remove("refreshStarlightConsumed")},
            panel().put("starlightCost",Long.MAX_VALUE))
        for(p in bad) {
            val s=state();assertNull(CruiseMirrorRewards.next(s,frame(p),step,3000))
            assertEquals("paused",s.optString("status"));assertFalse(s.has("mirrorRewardTx"))
        }
    }
    @Test fun staleBalanceAndUnapprovedOpeningChargeCannotAuthorizeSettlement() {
        val p=panel();val s=state();val stale=frame(p).apply{raw.getJSONObject("inventory").put("session","6-1")}
        assertFalse(CruiseRewardStarlight.verified(s,stale,p))
        assertFalse(CruiseRewardStarlight.verified(s,frame(p,star=169),p))
        s.getJSONObject("startBuffObservation").put("charged",true)
        assertFalse(CruiseRewardStarlight.verified(s,frame(p),p))
    }
    @Test fun quoteOrBalanceChangingAfterReviewDoesNotSubmit() {
        for(f in listOf(frame(panel(171).put("receive",2),4000),frame(panel().put("receive",2),4000,star=2631))) {
            val s=state();CruiseMirrorRewards.next(s,frame(panel()),step,3000)
            assertNull(CruiseMirrorRewards.next(s,f,step,4000))
            assertEquals("paused",s.optString("status"));assertEquals("review",s.getJSONObject("mirrorRewardTx").optString("phase"))
        }
    }
    @Test fun wrongStarlightReceiptCannotFinishOrReplayClaim() {
        val s=state();CruiseMirrorRewards.next(s,frame(panel()),step,3000)
        CruiseMirrorRewards.next(s,frame(panel().put("receive",2),4000),step,4000)
        CruiseMirrorRewards.next(s,frame(null,5000,2459,57),step,5000)
        CruiseMirrorRewards.next(s,frame(null,125001,2459,57),step,125001)
        assertEquals("paused",s.optString("status"));assertEquals(0,s.optInt("planStep"))
        assertEquals("sent",s.getJSONObject("mirrorRewardTx").optString("phase"))
    }
    @Test fun rewardCreditAndZeroDebitDoNotRequireSpendingAuthorization() {
        val p=panel(-100).put("observationConsumed",0);val s=state().put("observationSpent",0)
        assertTrue(CruiseRewardStarlight.verified(s,frame(p),p))
        assertTrue(CruiseRewardStarlight.verified(JSONObject(),frame(panel()),panel(0)))
    }
    @Test fun normalNegativeRewardWithDeliveredOpeningDebitSettlesOnce() {
        val normal=cfg.copy(hard=false)
        val step=normal.plan().steps.single()
        val s=JSONObject().put("status","running").put("plan",normal.plan().json())
        val p=panel(10).put("hard",false).put("observationConsumed",0).put("remainingBonus",0)
        val pending=JSONObject().put("id","grace").put("pid",7).put("purpose","plan_start_buffs_confirm")
        s.put("pending",pending).put("startBuffConfirm",JSONObject()
            .put("phase","sent").put("pid",7).put("extra",10).put("starBefore",894))
        assertEquals(CruiseRewardStarlight.Quote.Rejected,CruiseRewardStarlight.verify(s,frame(p,star=894),p))
        assertTrue(CruiseReceipts.settle(s,JSONObject().put("id","grace").put("delivered",true)))
        // Outgoing UI may lose its preview and the navigation code removes the confirmation.
        s.remove("startBuffConfirm")
        assertEquals(CruiseRewardStarlight.Quote.Rejected,CruiseRewardStarlight.verify(s,frame(p,star=884),p))
        assertEquals(CruiseRewardStarlight.Quote.Rejected,CruiseRewardStarlight.verify(s,frame(p,star=894),panel(11).put("observationConsumed",0)))
        assertEquals("plan_mirror_review",CruiseMirrorRewards.next(s,frame(p,3000,894),step,3000)?.purpose)
        assertEquals("plan_mirror_receive",CruiseMirrorRewards.next(s,frame(p.put("receive",2),4000,894),step,4000)?.purpose)
        assertNull(CruiseMirrorRewards.next(s,frame(null,5000,884,57),step,5000))
        assertNull(CruiseMirrorRewards.next(s,frame(null,9000,884,57),step,9000))
        assertEquals(1,s.getInt("planStep"));assertEquals(884,s.getInt("latestStarlight"))
        assertFalse(s.has("openingStarlightReceipt"))
        assertFalse(s.has("mirrorRewardTx"))
    }

    @Test fun creditIsNotADebitAndUnprovenOpeningCannotAuthorizeSpending() {
        val credit=panel(-10).apply {
            listOf("observationConsumed","packStarlightConsumed","skillStarlightConsumed","refreshStarlightConsumed").forEach { remove(it) }
        }
        assertTrue(CruiseRewardStarlight.verified(JSONObject(),frame(credit,star=894),credit))
        val debit=panel(10).put("observationConsumed",0)
        val s=JSONObject().put("openingStarlightReceipt",JSONObject().put("extra",10)
            .put("planStep",0).put("round",1).put("starBefore",894))
        assertFalse(CruiseRewardStarlight.verified(s,frame(debit,star=894),debit))
        s.getJSONObject("openingStarlightReceipt").put("round",0).remove("starBefore")
        assertFalse(CruiseRewardStarlight.verified(s,frame(debit,star=894),debit))
    }

    @Test fun positiveRewardWithZeroConsumptionCompletesUsingTheActualBalance() {
        val p=panel(0).put("observationConsumed",0);val s=state().put("observationSpent",0)
        CruiseMirrorRewards.next(s,frame(p,3000,2460,57),step,3000)
        CruiseMirrorRewards.next(s,frame(p.put("receive",2),4000,2460,57),step,4000)
        assertNull(CruiseMirrorRewards.next(s,frame(null,5000,2520,52),step,5000))
        assertNull(CruiseMirrorRewards.next(s,frame(null,9000,2520,52),step,9000))
        assertEquals(1,s.getInt("planStep"));assertEquals(5,s.getInt("modulesUsed"))
        assertEquals(2520,s.getInt("latestStarlight"));assertEquals(0,s.getInt("weeklyBonusesUsed"))
    }
    @Test fun observedClaimCanFinishReadOnlyAfterRestartWithoutAnotherReceive() {
        val p=panel(0).put("observationConsumed",0);val s=state().put("observationSpent",0)
        CruiseMirrorRewards.next(s,frame(p,3000,2460,57),step,3000)
        CruiseMirrorRewards.next(s,frame(p.put("receive",2),4000,2460,57),step,4000)
        CruiseMirrorRewards.next(s,frame(null,5000,2520,52),step,5000)
        assertTrue(s.getJSONObject("mirrorRewardTx").getBoolean("observed"))
        fun restarted(time:Long,modules:Int=52)=frame(null,time,2520,modules).copy(pid=8).apply {
            raw.getJSONObject("inventory").put("session","8-1")
        }
        val unproven=JSONObject(s.toString()).apply{getJSONObject("mirrorRewardTx").remove("observed")}
        assertNull(CruiseMirrorRewards.next(unproven,restarted(6000),step,6000))
        assertEquals("paused",unproven.getString("status"));assertEquals(0,unproven.optInt("modulesUsed"))
        val changed=JSONObject(s.toString())
        assertNull(CruiseMirrorRewards.next(changed,restarted(6000,51),step,6000))
        assertEquals("paused",changed.getString("status"));assertEquals(0,changed.optInt("modulesUsed"))
        assertNull(CruiseMirrorRewards.next(s,restarted(6000),step,6000))
        assertEquals("sent",s.getJSONObject("mirrorRewardTx").getString("phase"))
        assertNull(CruiseMirrorRewards.next(s,restarted(10000),step,10000))
        assertEquals(1,s.getInt("planStep"));assertEquals(5,s.getInt("modulesUsed"))
        assertEquals(2520,s.getInt("latestStarlight"))
    }
}
