package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Replays the completed receipt followed by a still-open service panel. */
class CruiseShopCloseTest {
    private class Visit(val kind:String="enhance") {
        val tx=JSONObject().put("kind",kind).put("phase","select").put("at",4_300)
        val progress=JSONObject().put("spent",330).put("enhanced",2).put("sold",2)
        val s=JSONObject().put("shopTransaction",tx).put("shopProgress",progress)
        val panel=JSONObject().put("type",if(kind=="enhance")CruiseShopServices.UPGRADE else CruiseShopServices.SELL)
            .put("instance",-141).put("close",5).put("upgrade",2).put("sell",3)
        val shop=JSONObject().put("type","Dungeon.Shop.MirrorDungeonShopUIController").put("cost",422)
            .put("shopMode",true).put("instance",88)
        val strat=MirrorStrategy(shop=CruiseShopOptions(maxEnhancements=2,maxSales=2))
        var touch=30L
        var epoch=20L
        var submit=false
        var visible=true
        var duplicate=false
        var observed=true
        fun step(n:Long,now:Long):Int? {
            val rows=JSONArray().put(shop)
            if(visible)rows.put(panel)
            if(duplicate)rows.put(JSONObject(panel.toString()))
            if(submit)rows.put(JSONObject().put("type",CruiseShopServices.UPGRADE_CONFIRM).put("close",4).put("confirm",1))
            val raw=JSONObject().put("models",rows).put("displayState","background").put("displayEpoch",epoch)
                .put("capturedElapsed",now-50).put("lastUserInput",JSONObject().put("at",touch))
            val f=CruiseFrame(17,n,now,1200,800,if(observed)listOf(CruiseControl(5,"Shop/Close",emptyList(),12.0,25.0)) else emptyList(),"shop",raw)
            return CruiseShopServices.pending(s,f,strat,progress,shop,tx,now).action?.control?.id
        }
        fun receipt(gen:Long,now:Long) {
            s.put("lastInput",JSONObject().put("purpose","plan_navigate").put("pid",17)
                .put("generation",gen).put("at",now).put("attempted",true).put("delivered",true))
        }
        fun begin(){
            assertEquals(5,step(7351,5000));assertEquals("closing",tx.optString("phase"))
            receipt(7351,5150)
        }
    }
    @Test fun deliveredButNoTransitionRetriesOnlyTheProvenCloseAndKeepsTheLedger(){
        for(kind in listOf("enhance","sell"))with(Visit(kind)){
            begin()
            assertNull(step(7352,5300))
            assertNull(step(7352,7200)) // same frame
            assertEquals(5,step(7355,7800))
            assertNull(step(7356,9500)) // still the first receipt
            receipt(7355,8000)
            assertNull(step(7357,10000))
            assertEquals(5,step(7358,11000))
            receipt(7358,11100)
            repeat(10){assertNull(step(7360L+it,12000L+it*600L))}
            assertEquals(2,progress.getInt("enhanced"));assertEquals(330,progress.getInt("spent"))
            assertEquals("closing",tx.getString("phase"))
        }
    }
    @Test fun oneNormalCloseClearsWithoutAnotherAction(){
        with(Visit()){
            begin()
            visible=false
            assertNull(step(7353,5800));assertFalse(s.has("shopTransaction"))
            assertEquals(330,progress.getInt("spent"))
        }
    }
    @Test fun noCloseWhenReceiptOrContextIsAmbiguous(){
        val changes=listOf<Visit.()->Unit>(
            {epoch++},{touch++},{submit=true},{duplicate=true},{observed=false},
            {panel.put("instance",99)},{panel.put("upgrade",5)},{shop.put("cost",423)},
            {s.put("pending",JSONObject())},{s.put("unconfirmedInput",JSONObject())},
            {s.getJSONObject("lastInput").put("purpose","plan_shop_service")},
            {s.getJSONObject("lastInput").put("pid",99)},
            {s.getJSONObject("lastInput").put("generation",7350)},
            {s.getJSONObject("lastInput").put("delivered",false)}
        )
        changes.forEachIndexed {i,mutate->with(Visit()){
            begin();mutate()
            repeat(5){assertNull("case $i",step(7355L+it,7700L+it*1000))}
            assertTrue("case $i",s.has("shopTransaction"))
        }}
    }
}
