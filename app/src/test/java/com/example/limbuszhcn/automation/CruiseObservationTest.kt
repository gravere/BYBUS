package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseObservationTest {
    private fun inventory()=JSONObject().put("ready",true).put("complete",true).put("session","7-1").put("sampledAt",3000)
        .put("starlight",180).put("observationMaximum",3)
        .put("identities",JSONArray(listOf(10101,10201)))
        .put("observationPrices",JSONArray().put(JSONObject().put("count",1).put("cost",50))
            .put(JSONObject().put("count",2).put("cost",150)).put(JSONObject().put("count",3).put("cost",300)))
        .put("personalityPoints",JSONArray().put(JSONObject().put("id",10101).put("starlight",10).put("startBonus",5))
            .put(JSONObject().put("id",10201).put("starlight",20).put("startBonus",8)))
    private val strategy=MirrorStrategy(observedGifts=listOf(901,902),observationBudget=150)
    private fun panel()=JSONObject().put("type",CruiseObservation.PANEL).put("instance",10).put("maximum",3)
        .put("starlight",180).put("cost",150).put("remaining",30).put("canObserve",true).put("confirm",1)
        .put("catalogComplete",true).put("catalog",JSONArray().put(JSONObject().put("gift",901)).put(JSONObject().put("gift",902)))
        .put("selected",JSONArray().put(JSONObject().put("gift",901)).put(JSONObject().put("gift",902))).put("slots",JSONArray())
    private fun frame(i:JSONObject=inventory(),vararg models:JSONObject)=CruiseFrame(7,10,3000,1200,800,
        (1..3).map{CruiseControl(it,"UI/Button$it",emptyList(),100.0,100.0)},"observation",
        JSONObject().put("models",JSONArray(models.toList())).put("inventory",i).put("capturedMs",i.optLong("sampledAt")))
    private fun state()=JSONObject().put("status","running")

    @Test fun onlyReopensAnUnchangedReachableReviewOnceAfterTwoFreshObservations() {
        for(change in listOf("clean","ledger","covered","manual","popup","price","missing")) {
            val p=panel().put("reviewReachable",true)
            val ledger=JSONObject().put("type","Cruise.MirrorSave").put("running",true).put("totalStarlight",180)
                .put("observationConsumed",0)
            val s=state()
            fun read(at:Long)=CruiseObservation.next(s,frame(inventory(),p,ledger).copy(elapsed=at).also{
                if(change=="manual"&&at>3000)it.raw.put("lastUserInput",JSONObject().put("at",3999))
            },strategy,at)
            assertEquals("plan_observation_review",read(3000)?.purpose)
            s.put("lastInput",JSONObject().put("pid",7).put("at",3200).put("delivered",true).put("purpose","plan_observation_review"))
            when(change) {
                "covered"->p.put("reviewReachable",false)
                "price"->p.put("cost",151)
                "popup"->p.put("cancelConfirm",3)
                "missing"->ledger.remove("observationConsumed")
                "ledger"->ledger.put("observationConsumed",150)
            }
            assertNull(read(5300))
            assertNull(read(5300))
            val action=read(5690)
            if(change!="clean"){assertNull(change,action);continue}
            assertEquals("plan_observation_review",action?.purpose)
            assertNull(read(8100));assertNull(read(8700))
            p.put("purchaseConfirm",2)
            assertEquals("plan_observation_confirm",read(9000)?.purpose)
            assertNull(read(9900)); assertNull(read(11500))
        }
    }

    @Test fun usesNonlinearGameQuoteAndBlocksInsufficientBalance() {
        val i=inventory()
        assertEquals(150,CruiseStarlight.cost(i,2));assertEquals(0,CruiseStarlight.cost(null,0))
        assertNull(CruiseStarlight.issue(i,strategy))
        assertTrue(CruiseStarlight.issue(i,strategy.copy(observedGifts=listOf(901,902,903),observationBudget=500))!!.contains("星芒不足"))
        assertTrue(CruiseStarlight.issue(i,strategy.copy(observedGifts=listOf(1,2,3,4)))!!.contains("上限"))
        i.getJSONArray("observationPrices").put(JSONObject().put("count",2).put("cost",10))
        assertNull(CruiseStarlight.cost(i,2)) // Ambiguous prices cannot become a cheap quote.
    }
    @Test fun importedIdentityIsMatchedByFullIdNotSinnerSlot() {
        val i=inventory()
        assertEquals(10,CruiseStarlight.points(i,10101)!!.getInt("starlight"))
        assertNull(CruiseStarlight.points(i,10199))
        i.getJSONArray("personalityPoints").put(JSONObject().put("id",10199).put("starlight",100).put("startBonus",90))
        assertNull(CruiseStarlight.points(i,10199)) // Not owned, even if stale data exists.
        assertEquals(20,CruiseStarlight.points(i,10201)!!.getInt("starlight"))
    }
    @Test fun quoteAndSelectionMustBeReadBackBeforePayment() {
        val s=state();val p=panel()
        assertEquals("plan_observation_review",CruiseObservation.next(s,frame(inventory(),p),strategy,3000)?.purpose)
        assertNull(CruiseObservation.next(s,frame(inventory(),p),strategy,4000))
        p.put("purchaseConfirm",2)
        assertEquals("plan_observation_confirm",CruiseObservation.next(s,frame(inventory(),p),strategy,5000)?.purpose)
        assertNull(CruiseObservation.next(JSONObject(s.toString()),frame(inventory(),p),strategy,6000))
        assertEquals("sent",s.getJSONObject("observationTx").getString("phase"))
    }
    @Test fun changedQuoteAndOldSessionCannotSpend() {
        val s=state();val p=panel();CruiseObservation.next(s,frame(inventory(),p),strategy,3000)
        p.put("purchaseConfirm",2).put("cost",160)
        assertNull(CruiseObservation.next(s,frame(inventory(),p),strategy,5000));assertEquals("paused",s.getString("status"))
        val old=inventory().put("session","6-1")
        assertFalse(CruiseStarlight.fresh(frame(old,p)))
        assertNull(CruiseObservation.next(state(),frame(old,panel()),strategy,6000))
    }
    @Test fun roundSettlementRequiresNewSampleAndNextRoundPausesForBalance() {
        val s=state();val tx=JSONObject();val i=inventory()
        assertFalse(CruiseStarlight.settleRound(s,frame(i),tx,3000))
        assertFalse(CruiseStarlight.settleRound(s,frame(i),tx,6000))
        i.put("sampledAt",6500).put("starlight",30)
        i.getJSONArray("personalityPoints").getJSONObject(0).put("starlight",0)
        assertTrue(CruiseStarlight.settleRound(s,frame(i),tx,6500))
        assertEquals(30,s.getInt("latestStarlight"))
        assertEquals(0,s.getJSONArray("starlightRounds").getJSONObject(0).getJSONArray("personalityPoints").getJSONObject(0).getInt("starlight"))
        assertFalse(CruiseStarlight.beforeRound(s,frame(i),strategy,7000))
        assertEquals("paused",s.getString("status"));assertTrue(s.getString("label").contains("星芒不足"))
    }
    @Test fun onlyExplicitlyUntouchedPaymentCanReturnToReview() {
        for(attempted in listOf(true,false)) {
            val s=state().put("observationTx",JSONObject().put("phase","sent"))
                .put("pending",JSONObject().put("id","p").put("purpose","plan_observation_confirm"))
            CruiseReceipts.settle(s,JSONObject().put("id","p").put("delivered",false).put("attempted",attempted))
            assertEquals(if(attempted)"sent" else "review",s.getJSONObject("observationTx").getString("phase"))
        }
    }
    @Test fun bybusConfigurationPreservesExactGiftIdsBudgetAndToggle() {
        assertEquals(strategy,MirrorStrategy.parse(strategy.json()))
        assertEquals(strategy.copy(skipGiftObservation=true),MirrorStrategy.parse(strategy.copy(skipGiftObservation=true).json()))
        assertNull(CruiseStarlight.issue(null,strategy.copy(skipGiftObservation=true)))
        assertNull(CruiseStarlight.issue(null,MirrorStrategy()))
    }
    @Test fun completeImportedTeamKeepsIdentityAndObservationConfiguration() {
        val members=(1..12).map{FormationMember(it,10000+it*100+if(it==1)99 else 1,if(it<=2)it else 0,listOf(20000+it*100+1,0,0,0,0))}
        val code=FormationCode.write(Formation("bitset-553",members))
        val profile=AutomationProfile("imported","导入队伍",AalcImportKind.TeamCode,0,JSONObject().put("team_code",code),emptyList())
        val export=CruiseConfigExport.build(profile,CruisePlanSettings(mirror=true,battle=false,strategy=strategy),"winrate",false)
        val imported=CruiseConfigExport.read(JSONObject(export.text))
        val importedProfile=AutomationProfile("restored","恢复的队伍",imported.kind,0,imported.data,emptyList())
        assertEquals(code,CruiseTeams.displayCode(CruiseTeams.resolve(importedProfile)))
        assertEquals(strategy,CruiseTeams.selectPlan(importedProfile,CruisePlanSettings()).strategy)
        assertNull(CruiseStarlight.points(inventory(),profileMembers(importedProfile).first().identity))
        val root=JSONObject(export.text)
        assertEquals(strategy,CruisePlanSettings.parse(root.getJSONObject("plan")).strategy)
        val resolved=CruiseTeams.resolve(profile)
        assertEquals(code,CruiseTeams.displayCode(resolved))
        assertEquals(10199,profileMembers(profile).first().identity)
        assertNull(CruiseStarlight.points(inventory(),profileMembers(profile).first().identity))
        assertEquals(code,CruiseTeams.displayCode(JSONObject().put("_gameCode",code).put("team_code","")))
        assertEquals(code,CruiseTeams.displayCode(JSONObject().put("_requestedCode",code).put("team_code","another")))
    }
    @Test fun syncedFormationExportsPortableCodeAndCannotExportFallbackInsteadOfRequest() {
        val members=(1..12).map{FormationMember(it,10000+it*100+1,if(it<=2)it else 0,listOf(20000+it*100+1,0,0,0,0))}
        val code=FormationCode.write(Formation("bitset-553",members))
        val source=JSONObject().put("_gameFormationId",2).put("_gameCode",code).put("use_team_code",false)
        val profile=AutomationProfile("synced","游戏编队",AalcImportKind.Team,0,source,emptyList())
        val imported=CruiseConfigExport.read(JSONObject(CruiseConfigExport.build(profile,CruisePlanSettings(),"winrate",false).text))
        assertTrue(imported.data.getBoolean("use_team_code"));assertEquals(code,imported.data.getString("team_code"))
        assertFalse(imported.data.has("_gameFormationId"))
        val unowned=FormationCode.write(Formation("bitset-553",members.map{if(it.sinner==1)it.copy(identity=10199)else it}))
        source.put("_requestedCode",unowned)
        val exported=JSONObject(CruiseConfigExport.build(profile,CruisePlanSettings(),"winrate",false).text)
        assertEquals(unowned,exported.getJSONObject("team").getString("team_code"))
    }
    @Test fun observationLimitFromOldSeasonCannotAuthorizeSelection() {
        val i=inventory().put("mirrorDungeon",8).apply{remove("observationMaximum")}
        assertNull(CruiseStarlight.maximum(i,JSONObject().put("maximum",3).put("mirrorDungeon",7)))
        assertEquals(3,CruiseStarlight.maximum(i,JSONObject().put("maximum",3).put("mirrorDungeon",8)))
    }
    @Test fun currencyIconLabelUsesQuoteAndStillChecksActualInventory() {
        val p=panel().apply{remove("starlight")};val s=state()
        assertEquals("plan_observation_review",CruiseObservation.next(s,frame(inventory(),p),strategy,3000)?.purpose)
        p.put("purchaseConfirm",2)
        assertEquals("plan_observation_confirm",CruiseObservation.next(s,frame(inventory(),p),strategy,4000)?.purpose)
        p.put("remaining",40)
        assertNull(CruiseObservation.next(state(),frame(inventory(),p),strategy,5000))
    }
    @Test fun filteredOutGiftSelectsItsGameCategoryRatherThanTogglingCurrentCategory() {
        val p=panel().put("selected",JSONArray()).put("catalog",JSONArray()).put("slots",JSONArray())
            .put("filters",JSONArray().put(JSONObject().put("selected",true).put("select",2).put("gifts",JSONArray(listOf(999))))
                .put(JSONObject().put("selected",false).put("select",3).put("gifts",JSONArray(listOf(901)))))
        val s=state()
        assertEquals(3,CruiseObservation.next(s,frame(inventory(),p),strategy,3000)?.control?.id)
        assertEquals("running",s.getString("status"))
    }
    @Test fun matchingActiveCategoryWaitsForLayoutWithoutRepeatedClicks() {
        val p=panel().put("selected",JSONArray()).put("catalog",JSONArray()).put("slots",JSONArray())
            .put("filters",JSONArray().put(JSONObject().put("selected",true).put("select",3).put("gifts",JSONArray(listOf(901)))))
        val s=state()
        assertNull(CruiseObservation.next(s,frame(inventory(),p),strategy,3000))
        assertFalse(s.has("observationTx"));assertEquals("running",s.getString("status"))
        assertNull(CruiseObservation.next(s,frame(inventory(),p),strategy,124000))
        assertEquals("paused",s.getString("status"))
    }
    @Test fun importedPlanCanReachUncreatedObservationUiButCannotSpendWithoutItsLimit() {
        val i=inventory().apply{remove("observationMaximum")};val s=state()
        assertTrue(CruiseStarlight.beforeRound(s,frame(i),strategy,3000))
        val p=panel().apply{remove("maximum")}
        assertNull(CruiseObservation.next(s,frame(i,p),strategy,4000))
        assertFalse(s.has("observationTx"))
        i.put("starlight",10)
        assertFalse(CruiseStarlight.beforeRound(s,frame(i),strategy,5000))
        assertEquals("paused",s.getString("status"))
    }
    @Test fun ownedGiftIsNotPurchasedAgain() {
        val p=panel().put("selected",JSONArray()).put("slots",JSONArray().put(JSONObject().put("gift",901)))
        p.getJSONArray("catalog").getJSONObject(0).put("owned",true)
        val s=state()
        assertNull(CruiseObservation.next(s,frame(inventory(),p),strategy,3000))
        assertEquals("paused",s.getString("status"));assertFalse(s.has("observationTx"))
    }
    @Test fun dungeonLedgerSettlesObservationBeforeBackpackCurrencyChanges() {
        val s=state();val p=panel()
        CruiseObservation.next(s,frame(inventory(),p),strategy,3000)
        s.getJSONObject("observationTx").put("phase","sent").put("acquired",true)
        val ledger=JSONObject().put("type","Cruise.MirrorSave").put("running",true).put("observationConsumed",150)
            .put("inventory",JSONArray().put(JSONObject().put("gift",901)).put(JSONObject().put("gift",902)))
        assertNull(CruiseObservation.next(s,frame(inventory(),ledger),strategy,6000))
        assertFalse(s.has("observationTx"));assertEquals(150,s.getInt("observationSpent"))
    }
    @Test fun dungeonLedgerCannotSettleWrongGiftsCostOrAnotherProcess() {
        for(problem in listOf("gift","cost","pid","baseline")) {
            val s=state();CruiseObservation.next(s,frame(inventory(),panel()),strategy,3000)
            val tx=s.getJSONObject("observationTx").put("phase","sent").put("acquired",true)
            val ledger=JSONObject().put("type","Cruise.MirrorSave").put("running",true).put("observationConsumed",150)
                .put("inventory",JSONArray().put(JSONObject().put("gift",901)).put(JSONObject().put("gift",902)))
            when(problem) {
                "gift"->ledger.getJSONArray("inventory").getJSONObject(1).put("gift",999)
                "cost"->ledger.put("observationConsumed",149)
                "pid"->tx.put("pid",6)
                "baseline"->tx.put("ledgerBefore",50)
            }
            assertNull(CruiseObservation.next(s,frame(inventory(),ledger),strategy,6000))
            assertTrue(problem,s.has("observationTx"));assertFalse(s.has("observationSpent"))
        }
    }
    @Test fun issue115UsesDungeonQuoteIncludingProvisionalStarlightWithoutInventingOffset() {
        for(extra in listOf(30,75,-50)) {
            val inv=inventory().put("starlight",3539)
            inv.getJSONArray("observationPrices").getJSONObject(1).put("cost",270)
            val total=3539+extra
            val p=panel().put("cost",270).put("remaining",total-270).apply{remove("starlight")}
            val ledger=JSONObject().put("type","Cruise.MirrorSave").put("running",true)
                .put("totalStarlight",total).put("observationConsumed",0)
            val plan=strategy.copy(observationBudget=270);val s=state()
            assertEquals("plan_observation_review",CruiseObservation.next(s,frame(inv,p,ledger),plan,3000)?.purpose)
            assertEquals(total,s.getJSONObject("observationTx").getInt("before"))
            p.put("purchaseConfirm",2)
            assertEquals("plan_observation_confirm",CruiseObservation.next(s,frame(inv,p,ledger),plan,4000)?.purpose)
            assertNull(CruiseObservation.next(s,frame(inv,p,ledger),plan,5000))
            s.getJSONObject("observationTx").put("acquired",true)
            ledger.put("observationConsumed",270).put("totalStarlight",total-270)
                .put("inventory",p.getJSONArray("selected"))
            assertNull(CruiseObservation.next(s,frame(inv,ledger),plan,6000))
            assertEquals(270,s.getInt("observationSpent"));assertFalse(s.has("observationTx"))
        }
    }
    @Test fun observationUsesCurrentLedgerForAffordabilityAndStillRejectsMismatch() {
        val inv=inventory().put("starlight",100)
        val ledger=JSONObject().put("type","Cruise.MirrorSave").put("running",true).put("totalStarlight",180)
        assertNotNull(CruiseObservation.next(state(),frame(inv,panel(),ledger),strategy,3000))
        ledger.put("totalStarlight",179)
        val s=state()
        assertNull(CruiseObservation.next(s,frame(inv,panel(),ledger),strategy,3000));assertFalse(s.has("observationTx"))
        ledger.put("totalStarlight",149)
        assertNull(CruiseObservation.next(s,frame(inv,panel(),ledger),strategy,4000));assertEquals("paused",s.getString("status"))
    }
    @Test fun ledgerChangingBetweenReviewAndConfirmationBlocksPayment() {
        val ledger=JSONObject().put("type","Cruise.MirrorSave").put("running",true).put("totalStarlight",180)
        val p=panel();val s=state()
        assertNotNull(CruiseObservation.next(s,frame(inventory(),p,ledger),strategy,3000))
        ledger.put("totalStarlight",179);p.put("purchaseConfirm",2)
        assertNull(CruiseObservation.next(s,frame(inventory(),p,ledger),strategy,4000))
        assertEquals("paused",s.getString("status"));assertEquals("review",s.getJSONObject("observationTx").getString("phase"))
    }
    @Test fun unchangedScrollRetriesOnlyAfterDeliveredReceiptAndStopsAfterTwoRetries() {
        val p=panel().put("selected",JSONArray().put(JSONObject().put("gift",901)))
            .put("scroll",4).put("scrollLeft",0).put("scrollRight",1000).put("scrollTop",100).put("scrollBottom",700).put("scrollPosition",1)
            .put("slots",JSONArray().put(JSONObject().put("gift",902).put("select",2).put("centerX",200).put("centerY",760)))
        var f=frame(inventory(),p).let{it.copy(controls=it.controls+CruiseControl(4,"UI/Scroll",emptyList(),500.0,400.0,"observation_scroll"))}
        val s=state()
        val first=CruiseObservation.next(s,f,strategy,3000)!!
        assertTrue(first.dragY<0);assertEquals("plan_scroll_observation",first.purpose)
        assertNull(CruiseObservation.next(s,f,strategy,20000))
        for(at in listOf(3000L,7000L,11000L)) {
            s.put("lastInput",JSONObject().put("purpose","plan_scroll_observation").put("delivered",true).put("at",at+400))
            f=f.copy(generation=f.generation+1)
            assertNull(CruiseObservation.next(s,f,strategy,at+1000))
            val next=CruiseObservation.next(s,f,strategy,at+4000)
            if(at<11000)assertNotNull(next)else assertNull(next)
        }
        assertEquals("paused",s.getString("status"));assertFalse(s.has("observationTx"))
    }
}
