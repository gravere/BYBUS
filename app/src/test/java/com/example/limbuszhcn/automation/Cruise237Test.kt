package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Cruise237Test {
    private val rule=MirrorStrategy(system=MirrorSystem.Burn,shop=CruiseShopOptions(keywordRefreshLimit=2))
    private val root="Canvas/MirrorDungeonKeywordRefreshPopup"
    private fun tx()=JSONObject().put("kind","keywordRefresh").put("phase","open").put("keywordFlow",1)
        .put("before",354).put("price",0).put("at",1000).put("refreshCount",0).put("freeKeywordRefreshCount",1)
    private fun shop(cost:Int=354,count:Int=0,free:Int=1)=JSONObject().put("cost",cost).put("refreshCount",count).put("freeKeywordRefreshCount",free)
    private fun frame(selected:Int=-1,price:Int=0,cost:Int=354,keyword:String="Combustion"):CruiseFrame {
        val models=JSONArray().put(JSONObject().put("type",CruiseKeywordRefresh.TYPE).put("selectedIndex",selected)
            .put("root",JSONArray(root.split('/'))).put("price",price).put("cost",cost).put("confirm",2))
            .put(JSONObject().put("type","MirrorDungeonKeywordButton").put("keyword",keyword).put("index",7).put("select",1))
        return CruiseFrame(5,4,3000,1200,800,listOf(CruiseControl(1,"$root/Choice",emptyList(),50.0,50.0),
            CruiseControl(2,"$root/Confirm",emptyList(),90.0,90.0)),"shop-keyword",JSONObject().put("models",models))
    }
    @Test fun keywordEntryRequiresSelectionReadbackThenSeparatePayment() {
        val tx=tx();val s=JSONObject().put("shopTransaction",tx)
        assertEquals(1,CruiseKeywordRefresh.next(s,frame(),rule,shop(),tx,2000)?.control?.id)
        assertEquals("open",tx.getString("phase"))
        assertEquals(2,CruiseKeywordRefresh.next(s,frame(7),rule,shop(),tx,3000)?.control?.id)
        assertEquals("sent",tx.getString("phase"))
        val p=JSONObject()
        CruiseShopServices.pending(s,frame(7),rule,p,shop(),tx,4000)
        assertEquals(0,p.optInt("keywordRefresh"));assertTrue(s.has("shopTransaction"))
    }
    @Test fun priceMismatchMissingModelAndWrongKeywordDoNotConfirm() {
        for(f in listOf(frame(7,price=30),frame(7,cost=353),frame(7,keyword="Sinking"))) {
            val tx=tx();val s=JSONObject().put("status","running")
            assertNull(CruiseKeywordRefresh.next(s,f,rule,shop(),tx,2000));assertEquals("open",tx.getString("phase"))
        }
        val f=frame(7);f.raw.getJSONArray("models").getJSONObject(0).remove("price")
        assertNull(CruiseKeywordRefresh.next(JSONObject(),f,rule,shop(),tx(),2000))
    }
    @Test fun freeRefreshUsesActualFreeCounterAndPaidCounterIsExact() {
        val tx=tx()
        assertFalse(CruiseKeywordRefresh.receipt(shop(),tx))
        assertTrue(CruiseKeywordRefresh.receipt(shop(free=0),tx))
        assertFalse(CruiseKeywordRefresh.receipt(shop(cost=353,free=0),tx))
        assertFalse(CruiseKeywordRefresh.receipt(shop(count=2),tx))
        tx.put("price",30)
        assertTrue(CruiseKeywordRefresh.receipt(shop(cost=324,count=1),tx))
        assertFalse(CruiseKeywordRefresh.receipt(shop(cost=324,free=0),tx))
    }
    @Test fun oldOpeningJournalIsMigratedButNewSubmittedPaymentsRemainSent() {
        val old=tx().put("phase","sent");old.remove("keywordFlow")
        CruiseKeywordRefresh.migrateOpening(old);assertEquals("open",old.getString("phase"))
        val submitted=tx().put("phase","sent");CruiseKeywordRefresh.migrateOpening(submitted)
        assertEquals("sent",submitted.getString("phase"))
        val normal=tx().put("phase","sent").put("kind","refresh");normal.remove("keywordFlow")
        CruiseKeywordRefresh.migrateOpening(normal);assertEquals("sent",normal.getString("phase"))
    }
}
