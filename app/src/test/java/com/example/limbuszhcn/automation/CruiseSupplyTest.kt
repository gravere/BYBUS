package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseSupplyTest {
    private fun model(type:String)=JSONObject().put("type",type)
    private fun frame(vararg models:JSONObject,pid:Int=7)=CruiseFrame(pid,3,3000,1200,800,
        (1..8).map{CruiseControl(it,"UI/Button$it",emptyList(),50.0*it,100.0)},"energy",JSONObject().put("models",JSONArray(models.toList())))
    private fun resources(energy:Int=10,modules:Int=0,boxes:Int=3,lunacy:Int=300)=model("Cruise.UserResources")
        .put("energy",energy).put("modules",modules).put("boxes",boxes).put("lunacy",lunacy)
    private fun module(energy:Int=10,quantity:Int=0)=model("MainUI.PurchaseEnkephalinModulePanel")
        .put("unitEnergy",20).put("maximum",energy/20).put("quantity",quantity).put("maximumButton",1).put("confirm",2)
    private fun box(owned:Int=3)=model("MainUI.ChargeEnkephalinByEnkephalinBoxPanel")
        .put("owned",owned).put("quantity",1).put("unitEnergy",60).put("maximum",owned).put("maxEnergy",999).put("confirm",3).put("minimum",4)
    private fun lunacy()=model("MainUI.ChargeEnkephalinByLunacyPanel").put("purchasedToday",0).put("dailyLimit",10)
        .put("price",26).put("priceText","26").put("energyBefore",10).put("energyAfter",140).put("lunacy",300).put("confirm",4)
    private fun state(policy:CruiseSupplySettings=CruiseSupplySettings(),target:Int=5):JSONObject {
        val plan=CruisePlanSettings(mirror=true,mirrorRuns=0,saveRewards=false,constraints=0,mirrorSupply=policy).plan()
        return JSONObject().put("status","running").put("planStep",0).put("plan",plan.json()).also{
            assertTrue(CruiseSupply.begin(it,target,plan.steps.single().options,1000))}
    }
    @Test fun onlyPlayerUpgradeWithExplicitConsentConvertsOnceAfterSettlement() {
        for(enabled in listOf(true,false))for(player in listOf(true,false)) {
            val s=state(CruiseSupplySettings(boxes=true,lunacy=true,levelModules=enabled))
            s.remove("supplyState")
            val plan=AutomationPlan.parse(s.getJSONObject("plan"))
            val notice=model(if(player)"MainUI.BattleResult.PlayerLevelUpUIPopup" else "MainUI.BattlePassLevelExpPopup")
                .put("instance",3).put("confirm",1)
            assertEquals("plan_level_notice",CruiseNotices.next(s,frame(notice),1000)?.purpose)
            val home=frame(resources(90)).let { f -> f.copy(controls=f.controls+
                CruiseControl(10,"LowerControlUIPanelLeftMenuView/[Button]Stamina",emptyList(),20.0,30.0)) }
            assertFalse(CruiseSupply.levelReady(s,home,plan,2000))
            CruiseNotices.cleared(s,2100)
            s.put("mirrorRewardTx",JSONObject())
            assertFalse(CruiseSupply.levelReady(s,home,plan,2200))
            s.remove("mirrorRewardTx")
            assertEquals(enabled&&player,CruiseSupply.levelReady(s,home,plan,3000))
            if(!enabled||!player)continue
            assertEquals("plan_supply_module",CruiseSupply.next(s,frame(resources(90),module(90,4)),3100)?.purpose)
            assertNull(CruiseSupply.next(s,frame(resources(90),module(90,4)),3200))
            CruiseSupply.next(s,frame(resources(10,4),module(10)),3300)
            CruiseSupply.next(s,frame(resources(10,4)),3400)
            assertFalse(CruiseSupply.pending(s))
            assertFalse(CruiseSupply.levelReady(s,home,plan,3500))
            assertEquals(4,s.getInt("modulesMade"))
            assertFalse(s.has("supplyBoxesUsed") || s.has("supplyLunacyUsed"))
        }
    }
    @Test fun currentEnergyIsConvertedAtMaximumEvenWithBothSuppliesOff() {
        val s=state(target=2)
        assertEquals(1,CruiseSupply.next(s,frame(resources(90),module(90,1)),1100)?.control?.id)
        s.remove("planNavigation")
        assertEquals("plan_supply_module",CruiseSupply.next(s,frame(resources(90),module(90,4)),1200)?.purpose)
        assertEquals(4,s.getJSONObject("supplyTransaction").getInt("quantity"))
        assertNull(CruiseSupply.next(s,frame(resources(90),module(90,4)),1300))
        CruiseSupply.next(s,frame(resources(10,4),module(10)),1400)
        assertEquals(4,s.getInt("modulesMade"));assertFalse(s.has("supplyTransaction"))
        CruiseSupply.next(s,frame(resources(10,4),module(10)),1500)
        CruiseSupply.next(s,frame(resources(10,4)),1600)
        assertFalse(CruiseSupply.pending(s));assertEquals("running",s.getString("status"))
        assertEquals(80L,s.getLong("moduleEnergySpent"))
        assertEquals(4L,s.getLong("modulesMade"))
        assertEquals(0,s.optInt("completedInStep"));assertEquals(0,s.optInt("modulesUsed"))
    }
    @Test fun shortageEndsCruiseWithoutDiscardingOrClaiming() {
        val s=state();assertNull(CruiseSupply.next(s,frame(resources(),module()),1100))
        assertEquals("ended",s.getString("status"));assertFalse(s.has("mirrorRewardTx"))
        assertFalse(s.has("existingMirrorTx"));assertFalse(s.has("supplyTransaction"))
    }
    @Test fun boxedEnergyIsConfirmedBeforeReturningToMaximumModuleConversion() {
        val s=state(CruiseSupplySettings(boxes=true,boxLimit=1))
        CruiseSupply.next(s,frame(resources(),module()),1100)
        assertEquals("plan_supply_box",CruiseSupply.next(s,frame(resources(),box()),1200)?.purpose)
        assertNull(CruiseSupply.next(s,frame(resources(),box()),1300))
        assertEquals(0,s.optInt("supplyBoxesUsed"))
        CruiseSupply.next(s,frame(resources(70,boxes=2),box(2)),1400)
        assertEquals(1,s.getInt("supplyBoxesUsed"));assertEquals("module",s.getJSONObject("supplyState").getString("phase"))
        assertEquals(1,CruiseSupply.next(s,frame(resources(70,boxes=2),module(70,1)),1500)?.control?.id)
    }
    @Test fun limitsPersistAcrossRoundsAndZeroDoesNotOverrideGameDailyLimit() {
        val s=state(CruiseSupplySettings(boxes=true,boxLimit=2,lunacy=true,refillLimit=0))
        s.put("supplyBoxesUsed",2).put("supplyRefillsUsed",23)
        CruiseSupply.next(s,frame(resources(),module()),1100)
        assertEquals("lunacy",s.getJSONObject("supplyState").getString("phase"))
        CruiseSupply.next(s,frame(resources(),lunacy().put("purchasedToday",10)),1200)
        CruiseSupply.next(s,frame(resources(),module()),1300)
        assertEquals("ended",s.getString("status"));assertEquals(23,s.getInt("supplyRefillsUsed"))
        assertTrue(CruiseSupplySettings(boxes=true,boxLimit=0).boxAvailable(12000))
    }
    @Test fun exhaustedPreferredBoxesFallBackToExplicitlyEnabledLunacy() {
        val s=state(CruiseSupplySettings(boxes=true,lunacy=true))
        CruiseSupply.next(s,frame(resources(boxes=0),module()),1100)
        CruiseSupply.next(s,frame(resources(boxes=0),box(0)),1200)
        CruiseSupply.next(s,frame(resources(boxes=0),module()),1300)
        assertEquals("plan_supply_lunacy",CruiseSupply.next(s,frame(resources(boxes=0),lunacy()),1400)?.purpose)
        CruiseSupply.next(s,frame(resources(140,boxes=0,lunacy=274)),1500)
        assertEquals(26,s.getInt("supplyLunacyUsed"));assertEquals(1,s.getInt("supplyRefillsUsed"))
    }
    @Test fun unknownQuoteAndChangedProcessCannotSubmitAnotherPurchase() {
        val s=state(CruiseSupplySettings(lunacy=true))
        CruiseSupply.next(s,frame(resources(),module()),1100)
        assertNull(CruiseSupply.next(s,frame(resources(),lunacy().put("priceText","?")),1200))
        assertFalse(s.has("supplyTransaction"))
        CruiseSupply.next(s,frame(resources(),lunacy()),1300)
        assertNull(CruiseSupply.next(s,frame(resources(),lunacy(),pid=8),1400))
        assertEquals("paused",s.getString("status"));assertTrue(s.has("supplyTransaction"))
    }
    @Test fun manualModuleBudgetBlocksAdditionalSpendingFirst() {
        val p=CruisePlanSettings(mirror=true,saveRewards=false,maxModules=2,automaticModules=false).plan()
        val s=JSONObject().put("plan",p.json()).put("planStep",0)
        assertFalse(CruiseSupply.begin(s,5,p.steps.single().options,1000));assertFalse(CruiseSupply.pending(s))
        assertEquals("ended",s.getString("status"))
    }
    @Test fun boxOnlyTaskDoesNotMakeModulesOrAdvanceTwice() {
        val p=CruisePlanSettings(boxes=true,boxCount=1).plan();val s=JSONObject().put("plan",p.json()).put("planStep",0).put("status","running")
        assertEquals("plan_supply_box",CruiseSupply.boxes(s,frame(resources(),box()),p.steps.single(),1000)?.purpose)
        CruiseSupply.next(s,frame(resources(70,boxes=2)),1100)
        CruiseSupply.next(s,frame(resources(70,boxes=2)),1200)
        CruiseSupply.next(s,frame(resources(70,boxes=2)),1300)
        assertEquals(1,s.getInt("planStep"));assertFalse(CruiseSupply.pending(s));assertEquals(0,s.optInt("modulesMade"))
    }
    @Test fun unattemptedReceiptOnlyClearsItsOwnTransaction() {
        val s=state(CruiseSupplySettings(boxes=true));CruiseSupply.next(s,frame(resources(),module()),1100)
        CruiseSupply.next(s,frame(resources(),box()),1200)
        s.put("pending",JSONObject().put("id","a").put("purpose","plan_supply_box"))
        CruiseReceipts.settle(s,JSONObject().put("id","a").put("delivered",false).put("attempted",true))
        assertTrue(s.has("supplyTransaction"))
        s.put("pending",JSONObject().put("id","b").put("purpose","plan_navigate"))
        CruiseReceipts.settle(s,JSONObject().put("id","b").put("delivered",false).put("attempted",false))
        assertTrue(s.has("supplyTransaction"))
    }
    @Test fun rewardShortagePausesWithoutGuessingWhichButtonPreservesTheReward() {
        val p=CruisePlanSettings(mirror=true,saveRewards=false,mirrorRuns=0,constraints=0).plan()
        val s=JSONObject().put("plan",p.json()).put("planStep",0).put("status","running")
        val reward=model("MainUI.MirrorDungeonRewardPopup_Season4").put("hard",true).put("remainingBonus",3)
            .put("selectedBonus",0).put("rewardBonus",0).put("moduleCost",5).put("starlightCost",0)
            .put("confirmable",false).put("confirm",1).put("close",2).put("cancel",3)
        assertNull(CruiseMirrorRewards.next(s,frame(resources(),reward),p.steps.single(),1000))
        assertTrue(CruiseSupply.pending(s));assertFalse(s.has("mirrorRewardTx"))
        assertEquals("paused",s.getString("status"));assertTrue(s.getString("label").contains("保留奖励"))
        assertFalse(s.has("existingMirrorTx"));assertFalse(s.has("planNavigation"));assertFalse(s.has("supplyTransaction"))
    }
}
