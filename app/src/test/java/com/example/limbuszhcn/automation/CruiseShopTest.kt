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
}
