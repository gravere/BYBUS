package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Cruise241Test {
    @Test fun delayedDeliveryAndWindowUpdatesCannotMakeAPreTouchCaptureFresh() {
        val cache=com.lody.virtual.client.automation.LimbusObservationPayload()
        val old="""{"capturedMs":1000,"generation":1}"""
        val received=cache.read(old,11000,2000).value
        assertEquals(10000,received.getLong("capturedElapsed"))
        val f=frame().copy(elapsed=11000,raw=received)
        val s=JSONObject().put("lastInput",JSONObject().put("delivered",true).put("at",10500))
        assertFalse(CruisePacing.fresh(s,f))
        val repeated=cache.read(old,16000,7000).value
        assertEquals(10000,repeated.getLong("capturedElapsed"))
        assertFalse(CruisePacing.fresh(s,f.copy(elapsed=16000,raw=repeated)))
        val fresh=cache.read("""{"capturedMs":7001,"generation":2}""",16010,7010).value
        assertTrue(CruisePacing.fresh(s,f.copy(elapsed=16010,raw=fresh)))
    }
    private val strategy=MirrorStrategy(system=MirrorSystem.Burn,buy=true,reserve=0,spendLimit=500,
        fusion=FusionPolicy.Fixed,shop=CruiseShopOptions(enhance=true,refreshLimit=1))
    private fun item(kind:String,id:Int)=JSONObject().put("type","Dungeon.Shop.MirrorDungeonShopItemSlot")
        .put("kind",kind).put("instance",id).put("select",id).put("clickable",true).put("sold",false)
    private fun frame(cost:Int=500,sold:Boolean=false,refresh:Int=0,generation:Long=1,popup:Boolean=false):CruiseFrame {
        val shop=JSONObject().put("type","Dungeon.Shop.MirrorDungeonShopUIController").put("instance",40)
            .put("cost",cost).put("shopMode",true).put("refreshCount",refresh).put("mainText","离开").put("main",5)
        val rows=JSONArray().put(shop)
            .put(item("gift",1).put("gift",9001).put("price",90).put("keyword","Combustion").put("sold",sold))
            .put(item("refresh",2).put("usesCost",true).put("price",30))
            .put(item("fusion",3)).put(item("enhance",4))
        if(popup)rows.put(JSONObject().put("type","Dungeon.Shop.EgoGiftPurchasePopupUI")
            .put("gift",9001).put("beforeCost",cost).put("afterCost",cost-90).put("confirm",6))
        return CruiseFrame(1,generation,1000+generation*1000,1200,800,
            (1..6).map{CruiseControl(it,"Shop/$it",emptyList(),it*80.0,100.0)},"shop",JSONObject().put("models",rows))
    }
    @Test fun buysAcrossRefreshesThenOpensFusionAndEnhancementOnce() {
        var state=JSONObject().put("status","running")
        fun act(f:CruiseFrame,at:Long)=CruiseShop.next(state,f,strategy,at)?.control?.id
        assertEquals(1,act(frame(),1000))
        assertEquals(6,act(frame(popup=true,generation=2),2000))
        assertNull(act(frame(cost=410,sold=true,generation=3),3000))
        // Fusion and upgrade entries were already visible, but all restocking comes first.
        assertEquals(2,act(frame(cost=410,sold=true,generation=4),4000))
        state=JSONObject(state.toString()) // stop/restart while refresh receipt is pending
        assertNull(act(frame(cost=410,sold=true,generation=5),4500))
        assertEquals(0,state.getJSONObject("shopProgress").optInt("refresh"))
        assertNull(act(frame(cost=380,refresh=1,generation=6),5000))
        assertEquals(1,state.getJSONObject("shopProgress").getInt("refresh"))
        assertEquals(1,act(frame(cost=380,refresh=1,generation=7),6000))
        assertEquals(6,act(frame(cost=380,refresh=1,popup=true,generation=8),7000))
        assertNull(act(frame(cost=290,sold=true,refresh=1,generation=9),8000))
        assertEquals(3,act(frame(cost=290,sold=true,refresh=1,generation=10),9000))
        assertEquals(210,state.getJSONObject("shopProgress").getInt("spent"))
        assertEquals(2,state.getJSONObject("shopProgress").getInt("bought"))
        state.getJSONObject("shopProgress").put("fusionDone",true)
        state.remove("planNavigation")
        assertEquals(4,act(frame(cost=290,sold=true,refresh=1,generation=11),10000))
    }
    @Test fun refreshCannotExhaustReserveOrStartWhileEarlierPaymentIsUnconfirmed() {
        val state=JSONObject().put("status","running")
        val limited=strategy.copy(reserve=400)
        assertEquals(1,CruiseShop.next(state,frame(),limited,1000)?.control?.id)
        assertEquals(6,CruiseShop.next(state,frame(popup=true,generation=2),limited,2000)?.control?.id)
        assertNull(CruiseShop.next(state,frame(cost=500,sold=false,generation=3),limited,3000))
        assertEquals("buy",state.getJSONObject("shopTransaction").getString("kind"))
        assertNull(CruiseShop.next(state,frame(cost=410,sold=true,generation=4),limited,4000))
        assertEquals(3,CruiseShop.next(state,frame(cost=410,sold=true,generation=5),limited,5000)?.control?.id)
        assertEquals(0,state.getJSONObject("shopProgress").optInt("refresh"))
    }
    @Test fun everyDeliveredActionRequiresPostTouchFrameEvenWhenPollingPromptly() {
        for(purpose in listOf("plan_navigate","plan_shop_buy","plan_shop_fuse","plan_shop_service","plan_mirror_receive")) {
            val f=frame()
            val s=JSONObject().put("status","running").put("lastInput",JSONObject()
                .put("purpose",purpose).put("delivered",true).put("at",f.elapsed).put("pid",f.pid))
            assertFalse(CruisePacing.fresh(s,f))
            assertTrue(CruisePacing.fresh(s,f.copy(elapsed=f.elapsed+1)))
            assertEquals(150L,CruisePacing.interval(s,f.elapsed+10))
            assertEquals(400L,CruisePacing.interval(s,f.elapsed+5000))
            s.put("status","paused")
            assertEquals(650L,CruisePacing.interval(s,f.elapsed+10))
        }
    }
}
