package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseShopTest {
    private fun item(gift:Int=1,price:Int=90)=JSONObject().put("instance",gift).put("kind","gift").put("gift",gift)
        .put("price",price).put("sold",false).put("clickable",true).put("tier",2).put("keyword","Combustion").put("select",gift)
        .put("owned",true).put("allowed",true).put("empty",false).put("noCombine",false).put("constraint",false).put("hardship",false).put("upgrade",0)
    private val strategy=MirrorStrategy(system=MirrorSystem.Burn,buy=true,reserve=100,spendLimit=200)
    @Test fun tierThreeGatheringNeedsCheckedInventoryAndStopsAtFour() {
        val rule=strategy.copy(shop=CruiseShopOptions(buyFusionMaterials=true,sellSpare=true,sellTierLimit=3))
        val third=item(33).put("keyword","Charge").put("tier",3)
        val stock=JSONArray().put(item(7).put("slot",0))
        fun pick(row:JSONObject=third,inventory:JSONArray?=stock,spent:Int=0)=
            CruiseShop.purchase(listOf(row),rule,190,spent,inventory)
        assertSame(third,CruiseShop.purchase(listOf(item(1),third),rule,190,0,stock))
        assertNull(CruiseShop.purchase(listOf(third),strategy,190,0,stock))
        assertNull(pick(inventory=null));assertNull(pick(inventory=JSONArray().put(JSONObject())))
        assertNull(pick(spent=111));assertNull(pick(JSONObject(third.toString()).put("price",91)))
        for(key in listOf("sold","hardship","constraint","noCombine"))
            assertNull(pick(JSONObject(third.toString()).put(key,true)))
        val shop=JSONObject().put("inventory",stock)
        assertNull(CruiseShopServices.sale(listOf(third),rule,shop))
        stock.put(item(4).put("tier",4).put("slot",1))
        assertNull(pick())
        assertSame(third,CruiseShopServices.sale(listOf(third),rule,shop))
    }

    @Test fun pricesReserveLimitsAndSystemAreEnforced() {
        assertNotNull(CruiseShop.purchase(listOf(item()),strategy,190,0))
        assertNull(CruiseShop.purchase(listOf(item()),strategy,189,0))
        assertNull(CruiseShop.purchase(listOf(item()),strategy,1000,111))
        assertNull(CruiseShop.purchase(listOf(item().put("keyword","Charge")),strategy,1000,0))
        assertNull(CruiseShop.purchase(listOf(item(price=-1)),strategy,1000,0))
    }
    @Test fun fixedRecipesCannotConsumeProtectedUpgradedOrForbiddenGifts() {
        val recipe=JSONArray().put(JSONObject().put("ingredients",JSONArray(listOf(1,2))).put("result",99))
        val gifts=listOf(item(1),item(2),item(3))
        val rule=strategy.copy(fusion=FusionPolicy.System)
        assertEquals(listOf(1,2),CruiseShop.ingredients(gifts,recipe,rule,3).map{it.getInt("gift")})
        assertTrue(CruiseShop.ingredients(gifts,recipe,rule.copy(protectedGifts=setOf(1)),3).isEmpty())
        gifts[0].put("upgrade",1)
        assertTrue(CruiseShop.ingredients(gifts,recipe,rule,3).isEmpty())
        assertTrue(CruiseShop.ingredients(gifts,null,rule,3).isEmpty())
    }
    @Test fun preferredRecipesHaveSpareFallbackWhileFixedOnlyDoesNot() {
        val gifts=listOf(item(1).put("keyword","Charge"),item(2).put("keyword","Charge"))
        assertEquals(2,CruiseShop.ingredients(gifts,null,strategy.copy(fusion=FusionPolicy.System),3).size)
        assertTrue(CruiseShop.ingredients(gifts,null,strategy.copy(fusion=FusionPolicy.Fixed),3).isEmpty())
        val imported=MirrorStrategy.fromAalc(JSONObject().put("team_system",5).put("do_not_buy",true)
            .put("shop_strategy",1).put("only_system_fuse",true))
        assertEquals(MirrorSystem.Sinking,imported.system);assertFalse(imported.buy);assertEquals(FusionPolicy.Fixed,imported.fusion)
        assertEquals(FusionPolicy.Off,MirrorStrategy.fromAalc(JSONObject().put("do_not_fuse",true)).fusion)
    }
    private fun frame(balance:Int,sold:Boolean=false,popup:Boolean=false):CruiseFrame {
        val models=JSONArray().put(JSONObject().put("type","Dungeon.Shop.MirrorDungeonShopUIController").put("instance",44).put("cost",balance))
            .put(item().put("type","Dungeon.Shop.MirrorDungeonShopItemSlot").put("sold",sold))
        if(popup)models.put(JSONObject().put("type","Dungeon.Shop.EgoGiftPurchasePopupUI").put("gift",1).put("confirm",2)
            .put("beforeCost",balance).put("afterCost",balance-90))
        return CruiseFrame(5,4,3000,1200,800,listOf(CruiseControl(1,"Shop/Item",emptyList(),50.0,50.0),
            CruiseControl(2,"Shop/Confirm",emptyList(),90.0,90.0)),"shop",JSONObject().put("models",models))
    }
    @Test fun interruptedPurchaseIsNotReplayedAndOnlyActualReceiptAdvancesBudget() {
        val s=JSONObject().put("status","running")
        assertNotNull(CruiseShop.next(s,frame(400),strategy,3000))
        assertEquals("plan_shop_buy",CruiseShop.next(s,frame(400,popup=true),strategy,5000)?.purpose)
        val restored=JSONObject(s.toString())
        assertNull(CruiseShop.next(restored,frame(400,popup=true),strategy,6000))
        assertEquals(0,restored.getJSONObject("shopProgress").optInt("bought"))
        assertNull(CruiseShop.next(restored,frame(310,sold=true),strategy,7000))
        assertEquals(1,restored.getJSONObject("shopProgress").optInt("bought"))
        assertEquals(90,restored.getJSONObject("shopProgress").optInt("spent"))
        assertFalse(restored.has("shopTransaction"))
    }
    @Test fun changedPriceCannotBeConfirmed() {
        val s=JSONObject().put("status","running")
        CruiseShop.next(s,frame(400),strategy,3000)
        val f=frame(400,popup=true);f.raw.getJSONArray("models").getJSONObject(1).put("price",100)
        assertNull(CruiseShop.next(s,f,strategy,5000));assertEquals("paused",s.optString("status"))
    }
    @Test fun skippedFloorsLeaveEvenWithTargetFusionAndFifthFloorRunsIt() {
        val settings=strategy.copy(buy=false,fusionGoals=listOf(CruiseFusionGoal(9088,4,"Combustion")))
        val step=CruisePlanSettings(mirror=true).plan().steps.single().let {
            it.copy(options=it.options.put("strategy",settings.json()))
        }
        val team=JSONObject().put("ignore_shop",JSONArray(listOf(0,1,1,1,0)))
        fun visit(floor:Int,confirm:Boolean):CruiseFrame {
            val f=frame(400).copy(generation=(10+floor*2+if(confirm)1 else 0).toLong())
            val models=f.raw.getJSONArray("models")
            val shop=models.getJSONObject(0).put("shopMode",true).put("main",3).put("mainText","Leave")
            if(confirm)shop.put("confirm",4).put("confirmText","Leave the shop?")
            models.put(JSONObject().put("type","Dungeon.Mirror.MirrorDungeonUIManager")
                .put("running",true).put("floor",floor).put("clearedFloor",floor-1))
            models.put(JSONObject().put("type","Dungeon.Shop.MirrorDungeonShopItemSlot")
                .put("kind","fusion").put("clickable",true).put("select",5))
            return f.copy(controls=f.controls+listOf(
                CruiseControl(3,"Shop/Leave",emptyList(),90.0,120.0),
                CruiseControl(4,"Shop/ConfirmLeave",emptyList(),120.0,120.0),
                CruiseControl(5,"Shop/Fusion",emptyList(),150.0,120.0)))
        }
        val s=JSONObject().put("status","running").put("teamSnapshot",team)
        for(floor in 1..3) {
            s.put("shopVisit","${floor}:5:1:0")
            val now=3000L*floor*2
            assertEquals(3,CruiseMirror.next(s,visit(floor,false),step,now)?.control?.id)
            assertEquals(4,CruiseMirror.next(s,visit(floor,true),step,now+3000L)?.control?.id)
            assertFalse(s.has("shopTransaction"))
        }
        s.put("shopVisit","4:5:1:0")
        assertEquals(5,CruiseMirror.next(s,visit(4,false),step,24000L)?.control?.id)
    }
    @Test fun onlyUnsubmittedFusionCanRebuildSelectionAtTheSameSavedShop() {
        val tx=JSONObject().put("kind","fusion").put("phase","select").put("beforeCost",400)
            .put("gifts",JSONArray(listOf(1,2)))
        val progress=JSONObject().put("key","12:1:5:1:0:80")
        val s=JSONObject().put("shopVisit","1:5:1:0")
        val f=frame(400)
        val models=f.raw.getJSONArray("models")
        val shop=models.getJSONObject(0).put("shopMode",true)
            .put("inventory",JSONArray(listOf(item(1),item(2))))
        models.put(JSONObject().put("type","Dungeon.Mirror.MirrorDungeonUIManager").put("running",true).put("floor",1))
        val node=JSONObject().put("type","Dungeon.Mirror.Map.UI.MirrorDungeonNodeUI").put("sector",5).put("room",1)
            .put("visited",true).put("next",true).put("encounterName","MIRROR_SHOP")
        models.put(node)
        assertTrue(CruiseShop.canRestartFusionSelection(s,f,progress,shop,tx))
        tx.put("phase","sent");assertFalse(CruiseShop.canRestartFusionSelection(s,f,progress,shop,tx));tx.put("phase","select")
        shop.put("cost",399);assertFalse(CruiseShop.canRestartFusionSelection(s,f,progress,shop,tx));shop.put("cost",400)
        node.put("room",2);assertFalse(CruiseShop.canRestartFusionSelection(s,f,progress,shop,tx));node.put("room",1)
        shop.put("inventory",JSONArray(listOf(item(1))));assertFalse(CruiseShop.canRestartFusionSelection(s,f,progress,shop,tx))
    }

    private fun leavingSaleFrame(prompt:String?=null):CruiseFrame {
        val f=frame(2064)
        val shop=f.raw.getJSONArray("models").getJSONObject(0)
            .put("shopMode",true).put("main",3).put("mainText","Leave")
        if(prompt!=null)shop.put("confirm",4).put("confirmText",prompt)
        return f.copy(controls=f.controls+listOf(
            CruiseControl(3,"Shop/Leave",emptyList(),90.0,120.0),
            CruiseControl(4,"Shop/ConfirmLeave",emptyList(),120.0,120.0)))
    }

    private val fixedOnly=strategy.copy(buy=false,fusion=FusionPolicy.Fixed)
    private fun lowStockFrame(inventory:JSONArray?,panel:Boolean=false,keywordDialog:Boolean=false):CruiseFrame {
        val f=leavingSaleFrame()
        val models=f.raw.getJSONArray("models")
        if(inventory!=null)models.getJSONObject(0).put("inventory",inventory)
        models.put(JSONObject().put("type","Dungeon.Shop.MirrorDungeonShopItemSlot")
            .put("kind","fusion").put("clickable",true).put("select",5))
        if(panel)models.put(JSONObject().put("type","EGOGift.EgoGiftCombinePanelUI")
            .put("instance",6).put("keywordRequired",true).put("selectedCount",0).put("close",6))
        if(keywordDialog)models.put(JSONObject().put("type","EGOGift.EgoGiftCombineKeywordSelectUI")
            .put("instance",7).put("close",7).put("confirm",8))
        return f.copy(controls=f.controls+listOf(
            CruiseControl(5,"Shop/Fusion",emptyList(),150.0,120.0),
            CruiseControl(6,"Shop/Combine/Close",emptyList(),160.0,120.0),
            CruiseControl(7,"Shop/Combine/Keyword/Close",emptyList(),170.0,120.0),
            CruiseControl(8,"Shop/Combine/Keyword/Confirm",emptyList(),180.0,120.0)))
    }
    private fun stock(vararg ids:Int)=JSONArray(ids.mapIndexed{i,id->item(id).put("slot",i)})
    private fun scorePanel()=JSONObject().put("selectedCount",0).put("maximum",3)
        .put("recipes",JSONArray())
        .put("fusionScores",JSONArray().put(JSONObject().put("tier",2).put("points",6)))
        .put("fusionTiers",JSONArray().put(JSONObject().put("tier",4).put("min",19).put("max",30)))

    @Test fun unlistedHardshipsDoNotHideTheScoreBoundOrExcuseMissingGifts() {
        val gifts=stock(9145,9068,9705,9003,9049,992201,9702,9070,992052)
        val tiers=listOf(2,3,3,1,1,0,3,4,0)
        val slots=tiers.mapIndexed{i,t->gifts.getJSONObject(i).put("selected",false).put("tier",t)
            .put("hardship",t==0).put("upgrade",if(i==0)2 else if(i==7)1 else 0)}
        val visible=slots.filter{it.getInt("tier")!=0}
        val shop=JSONObject().put("shopMode",true).put("inventory",gifts)
        val panel=scorePanel()
        for(tier in listOf(1,3,4))panel.getJSONArray("fusionScores")
            .put(JSONObject().put("tier",tier).put("points",tier*3))
        fun skip(items:List<JSONObject>)=CruiseTargetFusion.belowEveryGoal(panel,shop,items,MirrorGuide.Rabbit.strategy())
        assertTrue(skip(visible.reversed()))
        assertTrue(skip(slots))
        assertFalse(skip(visible.drop(1)))
        assertFalse(skip(visible+visible.first()))
        slots[5].remove("hardship")
        assertFalse(skip(visible))
        slots[5].put("constraint",true)
        assertTrue(skip(visible))
        slots[5].put("tier",3)
        assertFalse(skip(visible))
        slots[5].put("tier",0)
        slots[3].put("tier",3)
        assertFalse(skip(visible))
    }

    @Test fun rabbitSkipsEveryKeywordOnlyWhenEvenBestScoreIsTooLow() {
        val rabbit=MirrorGuide.Rabbit.strategy()
        val stock=stock(1,2,3,4,9145)
        val shop=JSONObject().put("shopMode",true).put("inventory",stock)
        val rows=(0 until stock.length()).map{stock.getJSONObject(it).put("selected",false)}
        fun skip(panel:JSONObject,rule:MirrorStrategy=rabbit,slots:List<JSONObject> = rows)=
            CruiseTargetFusion.belowEveryGoal(panel,shop,slots,rule)
        assertTrue(skip(scorePanel(),slots=rows.reversed()))
        val exact=scorePanel()
        exact.getJSONArray("fusionTiers").getJSONObject(0).put("min",18)
        assertFalse(skip(exact))
        assertFalse(skip(scorePanel().put("maximum",4)))
        assertFalse(skip(scorePanel(),slots=rows.drop(1)))
        assertFalse(skip(scorePanel(),slots=rows.drop(1)+rows.last()))
        assertFalse(skip(scorePanel().put("selectedCount",1)))
        assertFalse(skip(scorePanel(),MirrorStrategy(fusionGoals=rabbit.fusionGoals)))
        assertFalse(skip(scorePanel(),rabbit.copy(fusionGoals=rabbit.fusionGoals+CruiseFusionGoal(9050,3,"Breath"))))
        val fixed=scorePanel()
        fixed.getJSONArray("recipes").put(JSONObject().put("result",rabbit.fusionGoals.last().gift))
        assertFalse(skip(fixed))
        for(key in listOf("recipes","fusionScores","fusionTiers","maximum"))
            assertFalse(skip(scorePanel().apply{remove(key)}))
        val duplicate=scorePanel()
        duplicate.getJSONArray("fusionScores").put(JSONObject().put("tier",2).put("points",8))
        assertFalse(skip(duplicate))
        val protected=scorePanel().put("maximum",5)
        protected.getJSONArray("fusionTiers").getJSONObject(0).put("min",25)
        assertTrue(skip(protected))
        assertFalse(skip(protected,rabbit.copy(protectedGifts=emptySet())))
        val huge=scorePanel()
        huge.getJSONArray("fusionScores").getJSONObject(0).put("points",Int.MAX_VALUE)
        assertFalse(skip(huge))
    }

    @Test fun insufficientScoreOnlyDismissesKeywordAndWorkbenchWithoutPayment() {
        val rules=MirrorGuide.Rabbit.strategy()
        val inventory=stock(1,2,9145)
        fun frame(dialog:Boolean):CruiseFrame {
            val frame=lowStockFrame(inventory,true,dialog)
            val models=frame.raw.getJSONArray("models")
            val panel=(0 until models.length()).map(models::getJSONObject)
                .single{it.optString("type")=="EGOGift.EgoGiftCombinePanelUI"}
            val table=scorePanel()
            table.keys().forEach{panel.put(it,table.get(it))}
            for(i in 0 until inventory.length())models.put(item(inventory.getJSONObject(i).getInt("gift"))
                .put("type","EGOGift.EgoGiftCombineSlot_Owned").put("selected",false))
            return frame
        }
        val state=JSONObject().put("status","running")
        assertEquals(7,CruiseShop.next(state,frame(true),rules,3000)?.control?.id)
        assertEquals(6,CruiseShop.next(state,frame(false),rules,4000)?.control?.id)
        assertTrue(state.getJSONObject("shopProgress").getBoolean("fusionDone"))
        assertFalse(state.has("shopTransaction"))
    }

    @Test fun knownShortageSkipsWorkbenchWithoutSpending() {
        for(inventory in listOf(stock(),stock(1))) {
            val s=JSONObject().put("status","running")
            assertEquals(3,CruiseShop.next(s,lowStockFrame(inventory),fixedOnly,3000)?.control?.id)
            assertTrue(s.getJSONObject("shopProgress").optBoolean("fusionDone"))
            assertFalse(s.has("shopTransaction"))
        }
    }
    @Test fun missingOrMalformedInventoryIsNotAShortageAndTwoCopiesRemainEligible() {
        for(inventory in listOf(null,JSONArray().put(item()),stock(1,1))) {
            val s=JSONObject().put("status","running")
            assertEquals(5,CruiseShop.next(s,lowStockFrame(inventory),fixedOnly,3000)?.control?.id)
            assertFalse(s.getJSONObject("shopProgress").optBoolean("fusionDone"))
        }
    }
    @Test fun workbenchWithLockedGiftClosesKeywordBeforeClosingWorkbench() {
        val s=JSONObject().put("status","running")
        val rule=fixedOnly.copy(protectedGifts=setOf(1))
        val inventory=stock(1,2)
        assertEquals(7,CruiseShop.next(s,lowStockFrame(inventory,true,true),rule,3000)?.control?.id)
        assertFalse(s.getJSONObject("shopProgress").optBoolean("fusionDone"))
        assertEquals(6,CruiseShop.next(s,lowStockFrame(inventory,true,false),rule,4000)?.control?.id)
        assertEquals(3,CruiseShop.next(s,lowStockFrame(inventory),rule,5000)?.control?.id)
        assertFalse(s.has("shopTransaction"))
    }

    private fun specialPurchaseFrame(cost:Int,inventory:JSONArray,phase:String,generation:Long):CruiseFrame {
        val f=frame(cost,popup=phase=="popup").copy(generation=generation)
        val m=f.raw.getJSONArray("models")
        m.getJSONObject(0).put("shopMode",true).put("title","特殊商店")
            .put("refreshCount",1).put("inventory",inventory)
        m.getJSONObject(1).put("gift",9013).put("price",144).put("keyword","Burst")
        if(phase=="popup")m.getJSONObject(2).put("gift",9013).put("afterCost",cost-144)
        if(phase=="restocked")m.getJSONObject(1).put("instance",55).put("gift",9920)
        return f
    }

    private val rupturePlan=MirrorStrategy(system=MirrorSystem.Rupture,buy=true,spendLimit=5000,
        purchasePriority=listOf(9013,9023),fusion=FusionPolicy.Off,
        fusionGoals=listOf(CruiseFusionGoal(9060,4,"Burst"),CruiseFusionGoal(9023,3,"Burst"),CruiseFusionGoal(9033,3,"Burst")))

    @Test fun targetedFusionSkipsExplicitlyIneligibleStockEvenWhenGenericFusionIsOff() {
        val s=JSONObject().put("status","running")
        val rows=stock(9013,9061,9062)
        rows.getJSONObject(1).put("noCombine",true)
        rows.getJSONObject(2).put("constraint",true)
        assertEquals(3,CruiseShop.next(s,lowStockFrame(rows),rupturePlan.copy(buy=false),3000)?.control?.id)
        assertTrue(s.getJSONObject("shopProgress").getBoolean("fusionDone"))
        assertFalse(s.has("shopTransaction"))
    }

    @Test fun specialShopRebuiltProductSlotUsesExactInventoryAndCostReceipt() {
        val s=JSONObject().put("status","running")
        assertEquals(1,CruiseShop.next(s,specialPurchaseFrame(2017,stock(9013),"browse",2),rupturePlan,3000)?.control?.id)
        assertEquals("plan_shop_buy",CruiseShop.next(s,specialPurchaseFrame(2017,stock(9013),"popup",3),rupturePlan,5000)?.purpose)
        val restored=JSONObject(s.toString())
        assertNull(CruiseShop.next(restored,specialPurchaseFrame(1873,stock(9013,9013),"restocked",4),rupturePlan,7000))
        assertFalse(restored.has("shopTransaction"))
        assertEquals(1,restored.getJSONObject("shopProgress").getInt("bought"))
        assertEquals(144,restored.getJSONObject("shopProgress").getInt("spent"))
    }

    @Test fun hiddenProductMayNotBeCreditedByBalanceAloneOrAcrossRefresh() {
        val s=JSONObject().put("status","running")
        CruiseShop.next(s,specialPurchaseFrame(2017,stock(9013),"browse",2),rupturePlan,3000)
        CruiseShop.next(s,specialPurchaseFrame(2017,stock(9013),"popup",3),rupturePlan,5000)
        val wrongRefresh=specialPurchaseFrame(1873,stock(9013,9013),"restocked",4)
        wrongRefresh.raw.getJSONArray("models").getJSONObject(0).put("refreshCount",2)
        val duplicatePopup=specialPurchaseFrame(1873,stock(9013,9013),"popup",4)
        duplicatePopup.raw.getJSONArray("models").let{it.put(JSONObject(it.getJSONObject(2).toString()))}
        for(f in listOf(specialPurchaseFrame(1873,stock(9013,9014),"restocked",4),
            specialPurchaseFrame(1873,stock(9013,9013,9014),"restocked",4),
            specialPurchaseFrame(1873,stock(9013,9013),"restocked",3),wrongRefresh,duplicatePopup)) {
            assertNull(CruiseShop.next(s,f,rupturePlan,7000))
            assertEquals("sent",s.getJSONObject("shopTransaction").getString("phase"))
            assertEquals(0,s.getJSONObject("shopProgress").optInt("bought"))
        }
    }

    private fun saleState(phase:String="select",key:String="5:4:5:1:0:44")=JSONObject()
        .put("status","running").put("shopVisit","4:5:1:0")
        .put("shopProgress",JSONObject().put("key",key).put("instance",44).put("spent",71).put("sold",1))
        .put("shopTransaction",JSONObject().put("kind","sell").put("phase",phase).put("at",1000).put("before",2064))

    @Test fun exactFifthFloorExitIsNotBlockedByAnUnsubmittedSale() {
        val s=saleState()
        val action=CruiseShop.next(s,leavingSaleFrame("Leave the shop?"),strategy,3100)
        assertEquals("plan_leave_shop",action?.purpose)
        assertEquals(4,action?.control?.id)
        assertFalse(s.has("shopTransaction"))
        assertEquals(71,s.getJSONObject("shopProgress").getInt("spent"))
        assertEquals(1,s.getJSONObject("shopProgress").getInt("sold"))
    }

    @Test fun confirmedExitAcceptsPrecommitJournalEvenIfOldVisitKeyIsStale() {
        val s=saleState(key="5:3:5:1:0:43")
        assertEquals(4,CruiseShop.next(s,leavingSaleFrame("Leave the shop?"),strategy,3100)?.control?.id)
        assertFalse(s.has("shopTransaction"))
    }

    @Test fun storefrontRecoveryWaitsAndDoesNotKeepReopeningFailedSale() {
        val s=saleState()
        val f=leavingSaleFrame()
        f.raw.getJSONArray("models").put(JSONObject().put("type","Dungeon.Shop.MirrorDungeonShopItemSlot")
            .put("kind","sell").put("clickable",true).put("instance",76).put("select",1))
        val withSales=strategy.copy(buy=false,shop=CruiseShopOptions(sellSpare=true,maxSales=3))
        assertNull(CruiseShop.next(s,f,withSales,5999));assertTrue(s.has("shopTransaction"))
        assertEquals(3,CruiseShop.next(s,f,withSales,6000)?.control?.id)
        assertTrue(s.getJSONObject("shopProgress").getBoolean("sellDone"))
        assertFalse(s.has("shopTransaction"))
    }

    @Test fun rejectedUnattemptedSaleSelectionDoesNotRetainTheTentativeGift() {
        val s=saleState("selected")
        val tx=s.getJSONObject("shopTransaction").put("gift",731)
        s.put("pending",JSONObject().put("id","f5-select").put("purpose","plan_navigate"))
        val rejected=JSONObject().put("id","f5-select").put("reason","occluded")
            .put("attempted",false).put("delivered",false)
        assertTrue(CruiseReceipts.settle(s,rejected))
        assertEquals("select",tx.getString("phase"))
        assertFalse(tx.has("gift"))
        val f=leavingSaleFrame()
        val rules=strategy.copy(buy=false,shop=CruiseShopOptions(sellSpare=true,maxSales=3))
        assertEquals("plan_leave_shop",CruiseShop.next(s,f,rules,6000)?.purpose)
        assertTrue(s.getJSONObject("shopProgress").getBoolean("sellDone"))
        assertEquals(1,s.getJSONObject("shopProgress").getInt("sold"))
    }

    @Test fun legacyRejectedSaleCanLeaveOnlyWithUnchangedQuoteAndNoConfirmationEvidence() {
        val s=saleState()
        s.getJSONObject("shopTransaction").put("gift",731)
        assertEquals(3,CruiseShop.next(s,leavingSaleFrame(),strategy,6000)?.control?.id)
        val changed=saleState()
        changed.getJSONObject("shopTransaction").put("gift",731)
        val changedFrame=leavingSaleFrame("Leave the shop?")
        changedFrame.raw.getJSONArray("models").getJSONObject(0).put("cost",2063)
        assertNull(CruiseShop.next(changed,changedFrame,strategy,6000))
        assertTrue(changed.has("shopTransaction"))
        for (evidence in listOf("generation","price","target")) {
            val uncertain=saleState()
            uncertain.getJSONObject("shopTransaction").put("gift",731).put(evidence,77)
            assertNull(CruiseShop.next(uncertain,leavingSaleFrame("Leave the shop?"),strategy,6000))
            assertTrue(evidence,uncertain.has("shopTransaction"))
        }
    }

    @Test fun onlyExactUnattemptedRabbitSlotMaySeekOneOtherGift() {
        for(case in listOf("match","another","confirmed","receipt","differentVisit","second")) {
            val s=saleState("selected")
            val p=s.getJSONObject("shopProgress")
            val pick=JSONObject().put("key",p.getString("key")).put("pid",5).put("generation",4).put("control",17)
            val tx=s.getJSONObject("shopTransaction").put("gift",731).put("salePick",pick)
            if(case=="receipt")tx.put("price",74)
            if(case=="differentVisit")p.put("key","other")
            if(case=="second")p.put("blockedSaleGift",777)
            s.put("pending",JSONObject().put("id","sale").put("purpose","plan_navigate").put("pid",5)
                .put("generation",4).put("control",if(case=="another")18 else 17))
            assertTrue(CruiseReceipts.settle(s,JSONObject().put("id","sale").put("reason","occluded")
                .put("attempted",case=="confirmed").put("delivered",false)))
            assertEquals(case,case=="match",tx.has("tryAlternateSale"))
            if(case=="match") {
                assertEquals(731,p.getInt("blockedSaleGift"))
                CruiseShop.next(s,leavingSaleFrame(),MirrorGuide.Rabbit.strategy(160),6500)
                assertFalse(p.optBoolean("recoverLeaveOnly"))
            }
            assertEquals(1,p.getInt("sold"))
        }
    }

    @Test fun receiptForAttemptedOrPreviouslySubmittedSalePreservesTheGiftEvidence() {
        for (attempted in listOf(true,false)) {
            val s=saleState("selected")
            val tx=s.getJSONObject("shopTransaction").put("gift",731)
            if(!attempted)tx.put("generation",42).put("price",74)
            s.put("pending",JSONObject().put("id","f5-select").put("purpose","plan_navigate"))
            assertTrue(CruiseReceipts.settle(s,JSONObject().put("id","f5-select")
                .put("attempted",attempted).put("delivered",false).put("reason","occluded")))
            assertEquals(731,tx.getInt("gift"))
        }
    }

    @Test fun historicalWrongVisitKeyRecoversOnlyExitEvenWhenPurchasesAreEnabled() {
        val s=saleState(key="5:4:6:1:0:44")
        assertEquals(3,CruiseShop.next(s,leavingSaleFrame(),strategy,6000)?.control?.id)
        assertFalse(s.has("shopTransaction"))
        assertTrue(s.getJSONObject("shopProgress").getBoolean("recoverLeaveOnly"))
        assertEquals(4,CruiseShop.next(s,leavingSaleFrame("Leave the shop?").copy(generation=5),strategy,9000)?.control?.id)
    }

    @Test fun uncertainSaleOrOtherConfirmationCannotBeTreatedAsAnExit() {
        for(phase in listOf("selected","sent","unknown")) {
            val s=saleState(phase)
            assertNull(CruiseShop.next(s,leavingSaleFrame("Leave the shop?"),strategy,6000))
            assertTrue(phase,s.has("shopTransaction"))
        }
        val unknown=saleState()
        assertNull(CruiseShop.next(unknown,leavingSaleFrame("Sell the gift?"),strategy,6000))
        assertTrue(unknown.has("shopTransaction"))
        val f=leavingSaleFrame("Leave the shop?")
        f.raw.getJSONArray("models").put(JSONObject().put("type",CruiseShopServices.SELL_CONFIRM))
        val occluded=saleState()
        assertNull(CruiseShop.next(occluded,f,strategy,6000))
        assertTrue(occluded.has("shopTransaction"))
        // A verified disappearance can complete the existing cancel route.
        // Still-visible sale confirmation must block exit during cancellation.
        val cancelling=saleState("cancel")
        assertNull(CruiseShop.next(cancelling,f,strategy,6000))
        assertTrue(cancelling.has("shopTransaction"))
        val changed=saleState()
        val storefront=leavingSaleFrame()
        storefront.raw.getJSONArray("models").getJSONObject(0).put("cost",2114)
        assertNull(CruiseShop.next(changed,storefront,strategy,6000))
        assertTrue(changed.has("shopTransaction"))
    }

    @Test fun battleDispatchNeverOverwritesActualShopVisit() {
        val s=JSONObject().put("status","running").put("shopVisit","4:5:1:0")
        val step=CruisePlanSettings(mirror=true,hard=true).plan().steps.single()
        fun map(kind:String,id:Int,sector:Int):CruiseFrame {
            val save=JSONObject().put("type","Dungeon.Mirror.MirrorDungeonUIManager")
                .put("running",true).put("hard",true).put("floor",4).put("clearedFloor",3)
            val node=JSONObject().put("type","Dungeon.Mirror.Map.UI.MirrorDungeonNodeUI")
                .put("shown",true).put("next",true).put("interactable",true).put("visited",true)
                .put("encounterName",kind).put("sector",sector).put("room",1).put("enter",id)
            return CruiseFrame(5,4,3000L,1200,800,listOf(CruiseControl(id,"Map/Node",emptyList(),40.0,50.0)),
                "mirror",JSONObject().put("models",JSONArray(listOf(save,node))))
        }
        assertEquals(5,CruiseMirror.next(s,map("BATTLE",5,6),step,3000)?.control?.id)
        assertEquals("4:5:1:0",s.getString("shopVisit"))
        assertEquals(6,CruiseMirror.next(s,map("MIRROR_SHOP",6,7),step,6000)?.control?.id)
        assertEquals("4:7:1:0",s.getString("shopVisit"))
    }
}
