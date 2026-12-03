package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseFusionReceiptTest {
    private fun gift(id:Int,grade:Int=0)=JSONObject().put("gift",id).put("upgrade",grade)
        .put("owned",true).put("empty",false).put("allowed",true).put("instance",id).put("selected",false)
        .put("constraint",false).put("hardship",false).put("noCombine",false).put("tier",1).put("keyword","Charge")
    private fun shop(vararg gifts:JSONObject)=JSONObject().put("cost",2194).put("inventory",JSONArray(gifts.toList()))
        .put("instance",41).put("shopMode",true)
    private fun tx()=JSONObject().put("kind","fusion").put("phase","sent").put("at",1000).put("generation",10)
        .put("gifts",JSONArray(listOf(9005,9156))).put("slots",JSONArray(listOf(9005,9156)))
        .put("beforeCost",2194).put("beforeCount",3)
    private val emptyPanel=JSONObject().put("selectedCount",0)
    private fun captured():JSONObject = tx().also {
        assertTrue(CruiseFusionReceipt.capture(it,shop(gift(9005),gift(9156),gift(9047,2)),listOf(gift(9005),gift(9156))))
    }
    private fun received(t:JSONObject,after:JSONObject,visible:List<JSONObject> = emptyList(),panel:JSONObject?=emptyPanel,
                         confirm:JSONObject?=null,generation:Long=11)=
        CruiseFusionReceipt.received(t,after,visible,panel,confirm,generation)

    @Test fun newRecipePreviewAndCulledSlotsDoNotHideActualFusionReceipt() {
        val t=captured();val after=shop(gift(9047,2),gift(9169))
        // A newly unlocked preview can be visible while real inventory slots are pooled.
        assertTrue(received(t,after,listOf(gift(9094).put("owned",false))))
        assertTrue(received(t,after,panel=null))
    }
    @Test fun sameCountIsInsufficientIfOtherGiftOrGradeChanged() {
        val t=captured()
        assertFalse(received(t,shop(gift(9047,1),gift(9169))))
        assertFalse(received(t,shop(gift(9093,2),gift(9169))))
        assertFalse(received(t,shop(gift(9047,2),gift(9169),gift(9100))))
        assertFalse(received(t,shop(gift(9005),gift(9156),gift(9047,2))))
    }
    @Test fun changedBalancePendingConfirmationAndStaleObservationCannotSettle() {
        val t=captured();val after=shop(gift(9047,2),gift(9169))
        assertFalse(received(t,JSONObject(after.toString()).put("cost",2193)))
        assertFalse(received(t,after,confirm=JSONObject()))
        assertFalse(received(t,after,generation=10))
        assertFalse(received(t,after,panel=JSONObject().put("selectedCount",2)))
        assertFalse(received(t,JSONObject().put("cost",2194)))
    }
    @Test fun fixedRecipeRequiresItsActualResultAndUnchangedInputBeforeSending() {
        val t=captured().put("expectedResult",9094)
        assertFalse(received(t,shop(gift(9047,2),gift(9169))))
        assertTrue(received(t,shop(gift(9047,2),gift(9094))))
        assertTrue(CruiseFusionReceipt.unchanged(t,shop(gift(9156),gift(9047,2),gift(9005))))
        assertFalse(CruiseFusionReceipt.unchanged(t,shop(gift(9047,2),gift(9094))))
    }
    @Test fun previewCannotBeSelectedAsMaterialOrFrozenIntoInventory() {
        val preview=gift(9005).put("owned",false)
        val strategy=MirrorStrategy(fusion=FusionPolicy.Aggressive)
        assertTrue(CruiseShop.ingredients(listOf(preview,gift(9156)),null,strategy,3).isEmpty())
        assertFalse(CruiseFusionReceipt.capture(tx(),shop(gift(9156)),listOf(preview,gift(9156))))
    }
    @Test fun legacyReceiptExcludesPreviewButStillRequiresEveryVisibleGiftInInventory() {
        val t=tx();val after=shop(gift(9047,2),gift(9169))
        val slots=listOf(gift(9047,2),gift(9169),gift(9094).put("owned",false))
        assertTrue(received(t,after,slots))
        assertFalse(received(t,after,slots,panel=null))
        assertFalse(received(t,after,listOf(gift(9047,2),gift(9094))))
        assertFalse(received(t,shop(gift(9047,2),gift(9005)),slots))
    }
    private fun restartFrame()=CruiseFrame(22,20,3000,1200,800,
        listOf(CruiseControl(90,"Shop/Fusion",emptyList(),50.0,50.0)),"shop",JSONObject().put("models",JSONArray()
            .put(shop(gift(9047,2),gift(9169)).put("type","Dungeon.Shop.MirrorDungeonShopUIController"))
            .put(JSONObject().put("type","Dungeon.Shop.MirrorDungeonShopItemSlot").put("kind","fusion").put("clickable",true).put("select",90))
            .put(JSONObject().put("type","Dungeon.Mirror.MirrorDungeonUIManager").put("running",true).put("floor",3))
            .put(JSONObject().put("type","Dungeon.Mirror.Map.UI.MirrorDungeonNodeUI").put("sector",5).put("room",1)
                .put("visited",true).put("next",true).put("encounterName","MIRROR_SHOP"))))
    @Test fun legacyRestartOnlyOpensReadPageAtTheSameShopNeverResendsFusion() {
        val s=JSONObject().put("status","running").put("shopVisit","3:5:1:0")
            .put("shopProgress",JSONObject().put("key","12:3:5:1:0:40").put("fused",2))
            .put("shopTransaction",tx())
        val f=restartFrame()
        val action=CruiseShop.next(s,f,MirrorStrategy(),3000)
        assertEquals("plan_navigate",action?.purpose)
        assertEquals("sent",s.getJSONObject("shopTransaction").getString("phase"))
        assertEquals(2,s.getJSONObject("shopProgress").getInt("fused"))
        f.raw.getJSONArray("models").getJSONObject(3).put("room",2)
        assertFalse(CruiseShop.canInspectFusion(s,f,s.getJSONObject("shopProgress"),f.raw.getJSONArray("models").getJSONObject(0),tx()))
    }
}
