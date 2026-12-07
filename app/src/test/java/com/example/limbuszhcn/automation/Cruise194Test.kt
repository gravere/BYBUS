package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Cruise194Test {
    private fun state()=JSONObject().put("status","running")
    private fun panel()=JSONObject().put("type","MirrorDungeonStartBuffCardUIPanel").put("instance",10)
        .put("points",65).put("spent",10).put("charged",false).put("starlightCost",-55)
        .put("purchasable",true).put("confirm",2)
    private fun card()=JSONObject().put("type","MirrorDungeonStartBuffCardUI").put("instance",11)
        .put("key","mirror_dungeon_5_buffs_title_100").put("cost",10).put("selected",true).put("select",1)
    private fun frame(vararg models:JSONObject)=CruiseFrame(7,4,3000,1200,800,
        (1..5).map{CruiseControl(it,"UI/Button$it",emptyList(),100.0+it,100.0)},"opening",
        JSONObject().put("models",JSONArray(models.toList())))
    private val strategy=MirrorStrategy(startBuffs=listOf(100))

    private fun grace(id:Int,cost:Int?,control:Int,selected:Boolean=false)=JSONObject()
        .put("type","MirrorDungeonStartBuffCardUI").put("instance",-100-control)
        .put("key","mirror_dungeon_5_buffs_title_$id").put("select",control).put("selected",selected)
        .apply{if(cost!=null)put("cost",cost)}
    private val three=MirrorStrategy(startBuffs=listOf(103,100,105))

    @Test fun affordableThreeAreAllSelectedInConfiguredOrderAndReadBack() {
        val s=state()
        val panel=panel().put("points",60).put("spent",0).put("starlightCost",-60).put("confirm",4)
        val a=grace(100,10,1);val b=grace(103,20,2);val c=grace(105,30,3)
        fun now(t:Long)=CruiseStartBuffs.next(s,frame(panel,a,b,c),three,t)
        assertEquals(2,now(3000)?.control?.id)
        b.put("selected",true);panel.put("spent",20)
        assertEquals(1,now(4000)?.control?.id)
        a.put("selected",true);panel.put("spent",30)
        assertEquals(3,now(5000)?.control?.id)
        c.put("selected",true);panel.put("spent",60).put("starlightCost",0)
        assertEquals("plan_start_buffs_review",now(6000)?.purpose)
        panel.put("purchaseConfirm",5).put("convertRemainingPoints",false)
            .put("quotePoints",60).put("quoteSpent",60).put("quoteStarlightCost",0)
        assertEquals("plan_start_buffs_confirm",now(7000)?.purpose)
        assertEquals(3,s.getJSONObject("startBuffObservation").getInt("configuredCount"))
    }

    @Test fun notEnoughPointsNeverConfirmsAConfiguredSubsetOrUsesStoredStarlight() {
        val s=state()
        val p=panel().put("points",60).put("spent",60).put("starlightCost",0).put("chargeToggle",5)
        val f=frame(p,grace(100,20,1,true),grace(103,40,2,true),grace(105,40,3))
        assertNull(CruiseStartBuffs.next(s,f,three,3000))
        assertEquals("paused",s.getString("status"));assertFalse(s.has("startBuffConfirm"))
        val quote=s.getJSONObject("startBuffObservation")
        assertEquals(100,quote.getInt("configuredCost"));assertEquals(2,quote.getInt("selectedCount"))
        assertEquals("insufficientFreePoints",quote.getString("decision"))
        val stats=CruiseDiagnostics.snapshot(s,null,null,null,3000).getJSONObject("openingGrace")
        assertEquals(60,stats.getInt("points"));assertEquals(3,stats.getInt("configuredCount"))
        assertEquals(100,stats.getInt("configuredCost"));assertFalse(stats.has("instance"))
    }

    @Test fun zeroCostAndEmptySelectionAreDifferentFromAnUnknownCost() {
        val p=panel().put("points",0).put("spent",0).put("starlightCost",0).put("confirm",4)
        val a=grace(103,null,1)
        val s=state()
        assertNull(CruiseStartBuffs.next(s,frame(p,a),MirrorStrategy(startBuffs=listOf(103)),3000))
        assertEquals("running",s.getString("status"));assertFalse(s.has("startBuffConfirm"))
        assertEquals("awaitingCost",s.getJSONObject("startBuffObservation").getString("decision"))
        a.put("cost",0)
        assertEquals(1,CruiseStartBuffs.next(s,frame(p,a),MirrorStrategy(startBuffs=listOf(103)),4000)?.control?.id)
        a.put("selected",true)
        assertEquals("plan_start_buffs_review",CruiseStartBuffs.next(s,frame(p,a),MirrorStrategy(startBuffs=listOf(103)),5000)?.purpose)
        val empty=MirrorStrategy(startBuffs=emptyList())
        assertEquals(1,CruiseStartBuffs.next(state(),frame(p,a),empty,6000)?.control?.id)
        a.put("selected",false).remove("cost")
        assertEquals("plan_start_buffs_review",CruiseStartBuffs.next(state(),frame(p,a),empty,7000)?.purpose)
    }

    @Test fun clearedQuoteDuringExitWaitsThenAdvancesToGiftSelection() {
        val s=state();val p=panel();val c=card()
        assertEquals("plan_start_buffs_review",CruiseStartBuffs.next(s,frame(p,c),strategy,3000)?.purpose)
        listOf("points","spent","starlightCost").forEach(p::remove)
        assertNull(CruiseStartBuffs.next(s,frame(p),strategy,5000))
        assertEquals("running",s.getString("status"))
        assertEquals("等待开局恩惠确认",s.getString("label"))
        val gifts=JSONObject().put("type","MainUI.SelectEgoGiftCategorySetUIPanel").put("keyword","Rupture")
            .put("maximum",1).put("confirm",3).put("gifts",JSONArray().put(JSONObject().put("index",0).put("selected",true)))
        val step=CruisePlanSettings(mirror=true,constraints=0).plan().steps.single()
        assertEquals(3,CruiseMirror.next(s,frame(gifts),step,6000)?.control?.id)
        assertFalse(s.has("startBuffConfirm"));assertEquals("running",s.getString("status"))
    }
    @Test fun temporarilyMissingQuoteDoesNotPauseOrSubmitAndPersistentLossIsBounded() {
        val s=state();val p=panel().apply{remove("points")}
        assertNull(CruiseStartBuffs.next(s,frame(p,card()),strategy,3000));assertEquals("running",s.getString("status"))
        assertFalse(s.has("startBuffConfirm"))
        assertNull(CruiseStartBuffs.next(s,frame(p,card()),strategy,124000));assertEquals("paused",s.getString("status"))
        assertFalse(s.getJSONObject("startBuffObservation").has("points"))
    }
    @Test fun validQuoteAfterTransientMissingCanProceed() {
        val s=state();val p=panel().apply{remove("points")}
        CruiseStartBuffs.next(s,frame(p,card()),strategy,3000)
        p.put("points",65)
        assertEquals(2,CruiseStartBuffs.next(s,frame(p,card()),strategy,4000)?.control?.id)
        assertFalse(s.has("planWait"))
    }
    @Test fun confirmCannotRepeatWhenSceneChangesOrStateIsReloaded() {
        val s=state();val p=panel();val c=card()
        CruiseStartBuffs.next(s,frame(p,c),strategy,3000)
        assertNull(CruiseStartBuffs.next(s,frame(p,c).copy(scene="animating"),strategy,4000))
        p.put("purchaseConfirm",3).put("convertRemainingPoints",false).put("quotePoints",65).put("quoteSpent",10).put("quoteStarlightCost",-55)
        assertEquals("plan_start_buffs_confirm",CruiseStartBuffs.next(s,frame(p,c),strategy,5000)?.purpose)
        val restored=JSONObject(s.toString())
        assertNull(CruiseStartBuffs.next(restored,frame(p,c).copy(pid=8,scene="restored"),strategy,6000))
        assertEquals("sent",restored.getJSONObject("startBuffConfirm").getString("phase"))
    }
    @Test fun chargedQuoteOrChangedPreviewNeverSubmits() {
        for(p in listOf(panel().put("charged",true),panel().put("starlightCost",1))) {
            val s=state();assertNull(CruiseStartBuffs.next(s,frame(p,card()),strategy,3000))
            assertEquals("paused",s.getString("status"));assertFalse(s.has("startBuffConfirm"))
        }
        val s=state();val p=panel();CruiseStartBuffs.next(s,frame(p,card()),strategy,3000)
        p.put("points",70).put("purchaseConfirm",3).put("convertRemainingPoints",false).put("quotePoints",70).put("quoteSpent",10).put("quoteStarlightCost",-60)
        assertNull(CruiseStartBuffs.next(s,frame(p,card()),strategy,4000));assertEquals("paused",s.getString("status"))
    }
    @Test fun uncertainReceiptRetainsJournalButExplicitlyUntouchedCanRetry() {
        for(attempted in listOf(true,false)) {
            val s=state().put("startBuffConfirm",JSONObject().put("phase","sent"))
                .put("pending",JSONObject().put("id","a").put("purpose","plan_start_buffs_confirm"))
            assertTrue(CruiseReceipts.settle(s,JSONObject().put("id","a").put("delivered",false).put("attempted",attempted)))
            assertEquals(if(attempted)"sent" else "review",s.getJSONObject("startBuffConfirm").getString("phase"))
        }
    }
    @Test fun observationSwitchIsPersistedAndCanBeExportedWithoutTurningOnPurchases() {
        val option=strategy.copy(skipGiftObservation=true)
        assertEquals(option,MirrorStrategy.parse(option.json()))
        assertFalse(MirrorStrategy.parse(JSONObject()).skipGiftObservation)
        assertTrue(MirrorStrategy.fromAalc(JSONObject().put("observe_ego_gift",false)).skipGiftObservation)
        val team=CruiseTeams.writeOptions(JSONObject().put("observe_ego_gift",true),CruisePlanSettings(strategy=option))
        assertFalse(team.getBoolean("observe_ego_gift"))
        assertFalse(CruiseTeams.writeOptions(team,CruisePlanSettings(strategy=strategy)).getBoolean("observe_ego_gift"))
    }
    @Test fun observationMustBeReadBackOffBeforeSelectingGifts() {
        val s=state();val p=JSONObject().put("type","MainUI.SelectEgoGiftCategorySetUIPanel")
            .put("observationEnabled",true).put("observationToggle",4).put("keyword","Rupture")
            .put("maximum",1).put("confirm",3).put("gifts",JSONArray().put(JSONObject().put("index",0).put("selected",true)))
        val option=strategy.copy(skipGiftObservation=true)
        assertEquals(4,CruiseTeamChoices.opening(s,frame(p),p,option,3000)?.control?.id)
        assertNull(CruiseTeamChoices.opening(s,frame(p),p,option,4000))
        p.put("observationEnabled",false)
        assertEquals(3,CruiseTeamChoices.opening(s,frame(p),p,option,5000)?.control?.id)
        val missing=JSONObject(p.toString()).apply{remove("observationEnabled")}
        assertNull(CruiseTeamChoices.opening(state(),frame(missing),missing,option,6000))
        assertEquals(3,CruiseTeamChoices.opening(state(),frame(missing),missing,strategy,6000)?.control?.id)
    }
}
