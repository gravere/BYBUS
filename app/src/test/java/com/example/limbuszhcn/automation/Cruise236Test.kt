package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Cruise236Test {
    private val rule=MirrorStrategy(system=MirrorSystem.Burn,buy=true,reserve=100,spendLimit=1000)
    private fun tx()=JSONObject().put("kind","buy").put("phase","open").put("gift",9087)
        .put("price",141).put("before",735).put("at",3000)
    private fun frame(popup:Boolean=true):CruiseFrame {
        val rows=JSONArray().put(JSONObject().put("type","Dungeon.Shop.MirrorDungeonShopUIController")
            .put("instance",44).put("shopMode",true).put("cost",735))
            .put(JSONObject().put("type","Dungeon.Shop.MirrorDungeonShopItemSlot").put("instance",1)
                .put("gift",9087).put("kind","gift").put("price",141).put("sold",false).put("clickable",true)
                .put("keyword","Combustion").put("select",1))
            .put(JSONObject().put("type","Dungeon.Mirror.MirrorDungeonUIManager").put("running",true).put("floor",0))
            .put(JSONObject().put("type","Dungeon.Mirror.Map.UI.MirrorDungeonNodeUI").put("sector",5).put("room",1)
                .put("visited",true).put("next",true).put("encounterName","MIRROR_SHOP"))
        if(popup)rows.put(JSONObject().put("type","Dungeon.Shop.EgoGiftPurchasePopupUI").put("gift",9087)
            .put("confirm",2).put("beforeCost",735).put("afterCost",594))
        return CruiseFrame(5,4,3000,1200,800,listOf(CruiseControl(1,"Shop/Item",emptyList(),50.0,50.0),
            CruiseControl(2,"Shop/Confirm",emptyList(),90.0,90.0)),"shop",JSONObject().put("models",rows))
    }
    private fun state(key:String="5:0:5:1:0:44")=JSONObject().put("status","running").put("shopVisit","0:5:1:0")
        .put("shopProgress",JSONObject().put("key",key).put("instance",44).put("spent",100).put("healDone",true))
        .put("shopTransaction",tx())
    @Test fun unreadPopupIdentityOrQuoteIsNotAChangedProductOrPermissionToPay() {
        for(field in listOf("gift","beforeCost","afterCost")) {
            val f=frame();f.raw.getJSONArray("models").getJSONObject(4).remove(field)
            val s=state()
            assertNull(CruiseShop.next(s,f,rule,4000))
            assertEquals("open",s.getJSONObject("shopTransaction").getString("phase"))
            assertEquals("正在核对商品与报价",s.getString("label"))
        }
    }
    @Test fun popupAndProductMustAgreeOnBothBalanceAndIdentity() {
        for((field,value) in listOf("gift" to 9172,"beforeCost" to 736,"afterCost" to 593)) {
            val f=frame();f.raw.getJSONArray("models").getJSONObject(4).put(field,value)
            val s=state();assertNull(CruiseShop.next(s,f,rule,4000))
            assertEquals("paused",s.getString("status"));assertEquals("open",s.getJSONObject("shopTransaction").getString("phase"))
        }
        val s=state();assertEquals("plan_shop_buy",CruiseShop.next(s,frame(),rule,4000)?.purpose)
        assertEquals("sent",s.getJSONObject("shopTransaction").getString("phase"))
        assertNull(CruiseShop.next(s,frame(),rule,5000))
    }
    @Test fun restartOnlyReopensAnUnsubmittedPurchaseAtTheUnchangedSavedShop() {
        val s=state("2:0:5:1:0:90");val f=frame(false);val shop=f.raw.getJSONArray("models").getJSONObject(0)
        val pending=s.getJSONObject("shopTransaction");val progress=s.getJSONObject("shopProgress")
        assertTrue(CruiseShop.canRestartPurchase(s,f,progress,shop,pending))
        pending.put("phase","sent");assertFalse(CruiseShop.canRestartPurchase(s,f,progress,shop,pending));pending.put("phase","open")
        shop.put("cost",594);assertFalse(CruiseShop.canRestartPurchase(s,f,progress,shop,pending));shop.put("cost",735)
        val item=f.raw.getJSONArray("models").getJSONObject(1)
        item.put("sold",true);assertFalse(CruiseShop.canRestartPurchase(s,f,progress,shop,pending));item.put("sold",false)
        val node=f.raw.getJSONArray("models").getJSONObject(3)
        node.put("room",2);assertFalse(CruiseShop.canRestartPurchase(s,f,progress,shop,pending));node.put("room",1)
        assertEquals(1,CruiseShop.next(s,f,rule,4000)?.control?.id)
        assertEquals(100,s.getJSONObject("shopProgress").getInt("spent"))
        assertEquals("open",s.getJSONObject("shopTransaction").getString("phase"))
    }
}
