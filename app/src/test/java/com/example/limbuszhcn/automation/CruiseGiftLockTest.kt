package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseGiftLockTest {
    private val locked = 9005
    private val spare = 9012
    private val product = 9174
    private val strategy = MirrorStrategy(system=MirrorSystem.Burn,protectUpgraded=false)
    private fun gift(id:Int,slot:Int=id,upgrade:Int=0)=JSONObject().put("gift",id).put("instance",slot)
        .put("keyword","Sinking").put("tier",2).put("price",40).put("upgrade",upgrade).put("stack",1)
        .put("owned",true).put("allowed",true).put("empty",false).put("noCombine",false)
        .put("constraint",false).put("hardship",false).put("select",slot)

    @Test fun existingPerTeamProtectionJsonRoundTripsAndOldTeamsStartUnlocked() {
        assertTrue(MirrorStrategy.parse(JSONObject()).protectedGifts.isEmpty())
        val chosen=strategy.copy(protectedGifts=setOf(locked,spare))
        assertEquals(chosen, MirrorStrategy.parse(JSONObject(chosen.json().toString())))
    }

    @Test fun lockProtectsAllCopiesEvenWhenUpgradeProtectionIsOff() {
        val items=listOf(gift(locked),gift(locked,313,upgrade=1),gift(spare))
        val rule=strategy.copy(fusion=FusionPolicy.Aggressive)
        assertEquals(3,CruiseShop.ingredients(items,null,rule,3).size)
        assertTrue(CruiseShop.ingredients(items,null,rule.copy(protectedGifts=setOf(locked)),3).isEmpty())
        assertEquals(locked,CruiseShopServices.sale(items,rule)?.optInt("gift"))
        assertEquals(spare,CruiseShopServices.sale(items,rule.copy(protectedGifts=setOf(locked)))?.optInt("gift"))
    }

    @Test fun locksTakePrecedenceOverExplicitTargetRecipeAndRandomTargetFusion() {
        val rule=strategy.copy(protectedGifts=setOf(locked))
        val goal=CruiseFusionGoal(product,2,"Sinking")
        val recipe=JSONObject().put("result",product).put("ingredients",JSONArray(listOf(locked,spare)))
        val basePanel=JSONObject().put("maximum",3).put("poolIds",JSONArray(listOf(product)))
            .put("fusionScores",JSONArray().put(JSONObject().put("tier",2).put("points",6)))
            .put("fusionTiers",JSONArray().put(JSONObject().put("tier",2).put("min",12).put("max",12)))
        val items=listOf(gift(locked),gift(spare))
        assertNotNull(CruiseTargetFusion.materials(basePanel,items,strategy,goal))
        assertNull(CruiseTargetFusion.materials(basePanel,items,rule,goal))
        val fixed=basePanel.put("recipes",JSONArray().put(recipe))
        assertTrue(CruiseTargetFusion.materials(fixed,items,strategy,goal)!!.fixed)
        assertNull(CruiseTargetFusion.materials(fixed,items,rule,goal))
    }

    private val shop=JSONObject().put("type","Dungeon.Shop.MirrorDungeonShopUIController").put("instance",77).put("cost",400)
    private fun frame(vararg models:JSONObject)=CruiseFrame(5,4,3000,1200,800,
        listOf(CruiseControl(90,"Shop/Confirm",emptyList(),50.0,50.0)),"shop",
        JSONObject().put("models",JSONArray(listOf(shop)+models.toList())))

    @Test fun restoredSelectedSaleStopsBeforeClickEvenWhenConfirmIsVisible() {
        val state=JSONObject().put("status","running")
        val transaction=JSONObject().put("kind","sell").put("phase","selected").put("gift",locked)
        val panel=JSONObject().put("type",CruiseShopServices.SELL).put("gift",locked).put("sell",90)
        val confirm=JSONObject().put("type",CruiseShopServices.SELL_CONFIRM).put("gift",locked).put("confirm",90)
        val slot=gift(locked).put("type",CruiseShopServices.SELL_SLOT)
        assertNull(CruiseShopServices.pending(state,frame(panel,confirm,slot),strategy.copy(protectedGifts=setOf(locked)),
            JSONObject(),shop,transaction,3000).action)
        assertEquals("paused",state.optString("status"))
        assertTrue(state.optString("label").contains("已锁定"))
        assertEquals("selected",transaction.optString("phase"))
    }

    @Test fun restoredFusionStopsBeforeAnyNewSelectionOrConfirmation() {
        val transaction=JSONObject().put("kind","fusion").put("phase","select").put("at",3000)
            .put("slots",JSONArray(listOf(locked,spare))).put("gifts",JSONArray(listOf(locked,spare)))
        val state=JSONObject().put("status","running").put("shopProgress",JSONObject().put("key","5::77"))
            .put("shopTransaction",transaction)
        val confirm=JSONObject().put("type","EGOGift.EgoGiftCombineConfirmUI").put("confirm",90)
        assertNull(CruiseShop.next(state,frame(confirm),strategy.copy(protectedGifts=setOf(locked)),3000))
        assertEquals("paused",state.optString("status"))
        assertTrue(state.optString("label").contains("已锁定"))
        assertEquals("select",transaction.optString("phase"))
    }

    @Test fun entangledFateIsFindableAndProtectedAcrossFloorsAndShopActions(){
        val fate=CruiseGift(9208,"纠缠的缘分","Entangled Fate","","None",2)
        assertTrue(CruiseGiftCatalog.matchesFusionQuery(fate,"纠缠缘分"))
        val rule=MirrorStrategy.parse(strategy.copy(fusion=FusionPolicy.Aggressive,
            protectedGifts=setOf(fate.id)).json())
        val items=listOf(gift(fate.id),gift(fate.id,313,1),gift(spare))
        assertTrue(CruiseShop.ingredients(items,null,rule,3).isEmpty())
        assertEquals(spare,CruiseShopServices.sale(items,rule)?.optInt("gift"))
    }
}
