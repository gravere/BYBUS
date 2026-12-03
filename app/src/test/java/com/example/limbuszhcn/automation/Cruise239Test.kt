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
