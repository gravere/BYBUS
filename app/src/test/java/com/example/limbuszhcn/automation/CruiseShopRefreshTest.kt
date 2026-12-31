package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseShopRefreshTest {
    private val plan=MirrorStrategy(buy=false,shop=CruiseShopOptions(refreshLimit=3))
    private val s=JSONObject().put("status","running")
    private val progress get()=s.getJSONObject("shopProgress")
    private val tx get()=s.getJSONObject("shopTransaction")
    private fun frame(gen:Long,at:Long,cost:Int=956,count:Int=1,price:Int=30,free:Int=0,gift:Int=9012,pamphlet:Boolean=false):CruiseFrame {
        val shop=JSONObject().put("type",CruiseShopPayment.SHOP).put("shopMode",true).put("instance",33)
            .put("itemsVisible",true).put("cost",cost).put("refreshCount",count).put("freeRefreshCount",free)
            .put("freeKeywordRefreshCount",0).put("mainText","离开").put("main",1)
        val inventory=JSONArray()
        if(pamphlet)inventory.put(JSONObject().put("gift",9186).put("slot",0).put("tier",2))
        shop.put("inventory",inventory)
        val entry=JSONObject().put("type",CruiseShopPayment.ITEM).put("kind","refresh").put("instance",44)
            .put("clickable",true).put("sold",false).put("usesCost",true).put("priceVerified",true)
            .put("select",2).put("price",price)
        val product=JSONObject().put("type",CruiseShopPayment.ITEM).put("kind","gift").put("gift",gift).put("sold",false)
        return CruiseFrame(4009,gen,at,1280,720,(1..2).map{CruiseControl(it,"Shop/$it",emptyList(),it*50.0,50.0)},
            "shop",JSONObject().put("models",JSONArray().put(shop).put(entry).put(product)).put("capturedElapsed",at))
    }
    private fun act(f:CruiseFrame)=CruiseShop.next(s,f,plan,f.elapsed)?.control?.id
    private fun send(f:CruiseFrame=frame(1871,1000)) {
        assertEquals(2,act(f))
        s.put("lastInput",JSONObject().put("pid",4009).put("generation",f.generation).put("attempted",true)
            .put("delivered",true).put("at",f.elapsed+200).put("purpose","plan_shop_service"))
    }

    @Test fun freeCounterCanAdvanceBeforeStockAndNextQuoteSettle() {
        send(frame(1868,1000,count=0,price=0,free=1))
        assertNull(act(frame(1869,1300,gift=9012)))
        assertNull(act(frame(1871,1801,gift=9234)))
        assertEquals(0,progress.optInt("refresh"))
        assertNull(act(frame(1871,2300,gift=9234)))
        assertTrue(s.has("shopTransaction"))
        assertNull(act(frame(1872,2400,gift=9234)))
        assertEquals(1,progress.getInt("refresh"));assertFalse(s.has("shopTransaction"))
        send(frame(1873,2600,gift=9234))
        assertEquals(30,tx.getInt("price"))
        assertNull(act(frame(1874,3200,cost=926,gift=9240)))
        assertNull(act(frame(1875,3800,cost=926,count=2,gift=9240)))
        assertEquals(0,progress.getInt("spent"))
        assertNull(act(frame(1876,4400,cost=926,count=2,gift=9240)))
        assertEquals(30,progress.getInt("spent"));assertEquals(2,progress.getInt("refresh"))
    }

    @Test fun discountedRestockUsesDisplayedPriceOnceIncludingRounding() {
        fun discounted(gen:Long,at:Long,cost:Int,count:Int,price:Int):CruiseFrame {
            val current=frame(gen,at,cost=cost,count=count,price=price)
            current.models(CruiseShopPayment.SHOP).single().getJSONArray("inventory")
                .put(JSONObject().put("gift",9188).put("slot",0).put("tier",2))
            return current
        }
        send(discounted(1871,1000,956,1,21))
        assertEquals(21,tx.getInt("price"))
        assertNull(act(discounted(1872,1500,935,2,32)))
        assertNull(act(discounted(1873,2100,935,2,32)))
        assertFalse(s.has("shopTransaction"))
        assertEquals(1,progress.getInt("refresh"));assertEquals(21,progress.getInt("spent"))
        assertFalse(progress.has("refreshRefund"))
    }

    @Test fun unresponsiveFreeRefreshSkipsOnlyThisVisitWithoutCountingOrRepaying() {
        fun frozen(g:Long,at:Long)=frame(g,at,cost=185,count=0,price=0,free=1)
        send(frozen(37412,1000))
        for(i in 1..7)assertNull(act(frozen(37412L+i,1000L+1000*i)))
        assertFalse(s.has("shopTransaction"))
        assertTrue(progress.getBoolean("refreshDone"))
        assertEquals(0,progress.optInt("spent"))
        assertEquals(0,progress.optInt("refresh"))
        assertNotEquals(2,act(frozen(37422,9000)))
    }
    @Test fun changingFreeRefreshCannotBeSkippedAsUnchanged() {
        send(frame(10,1000,count=0,price=0,free=1))
        for(i in 1..8)assertNull(act(frame(10L+i,1000L+1000*i,count=0,price=0,free=1,gift=9240)))
        assertTrue(s.has("shopTransaction"))
        assertFalse(progress.has("refreshDone"))
    }
    @Test fun unacknowledgedDeliveryCannotRefreshAgainOrCountAsSuccess() {
        send()
        for(i in 0L..6)assertNull(act(frame(1872+i,1500+1000*i)))
        assertTrue(s.has("shopTransaction"));assertFalse(progress.has("recoverLeaveOnly"))
        assertEquals(0,progress.optInt("spent"));assertEquals(0,progress.optInt("refresh"))
        assertNull(act(frame(1890,125000)));assertEquals("paused",s.getString("status"))
    }

    private fun returned(gen:Long,at:Long,cost:Int=956)=frame(gen,at,cost=cost,count=2,price=45,gift=9128,pamphlet=true)

    @Test fun pamphletReturnsThirtyWithoutReplayingOrUsingSpendLimit() {
        send(frame(1871,1000,pamphlet=true))
        progress.put("refresh",1).put("spent",200).put("skillDone_7",true)
        assertNull(act(returned(1872,1500)))
        assertNull(act(returned(1873,2300)))
        assertEquals(1,progress.getInt("refresh"))
        assertNull(act(returned(1874,3100)))
        assertEquals(2,progress.getInt("refresh"));assertEquals(200,progress.getInt("spent"))
        assertEquals(30,progress.getInt("refreshRefund"));assertFalse(s.has("shopTransaction"))
        assertFalse(progress.has("skillDone_7"))
    }

    @Test fun paidBalanceCanLagCountAndQuote() {
        send(frame(1871,1000,pamphlet=true))
        assertNull(act(returned(1872,1400)))
        assertNull(act(returned(1873,2100)))
        assertNull(act(returned(1874,2250,926)))
        assertNull(act(returned(1875,3900,926)))
        assertEquals(1,progress.getInt("refresh"));assertEquals(30,progress.getInt("spent"))
        assertFalse(progress.has("refreshRefund"))
    }

    @Test fun countAndBalanceAloneDoNotProveRefund() {
        send(frame(1871,1000,pamphlet=true))
        for(i in 0L..4) {
            assertNull(act(frame(1872+i,2000+1000*i,count=2,pamphlet=true)))
            assertTrue(s.has("shopTransaction"))
        }
        for(i in 0L..4) {
            assertNull(act(frame(1877+i,7000+1000*i,count=2,price=45,gift=9128)))
            assertTrue(s.has("shopTransaction"))
        }
        for(i in 0L..4) {
            assertNull(act(frame(1882+i,12000+1000*i,count=3,price=45,gift=9128,pamphlet=true)))
            assertTrue(s.has("shopTransaction"))
        }
    }

    @Test fun legacyRefundCanBeInspectedOnceAfterTimeoutInSameSavedShop() {
        s.put("shopVisit","2:5:1:0")
        send(frame(1871,1000,pamphlet=true))
        tx.remove("stock");tx.remove("refundEligible")
        fun reopened(gen:Long,at:Long)=returned(gen,at).copy(pid=4011).apply {
            raw.getJSONArray("models")
                .put(JSONObject().put("type","Dungeon.Mirror.MirrorDungeonUIManager").put("running",true).put("floor",2))
                .put(JSONObject().put("type","Dungeon.Mirror.Map.UI.MirrorDungeonNodeUI").put("sector",5)
                    .put("room",1).put("visited",true).put("next",true).put("encounterName","MIRROR_SHOP"))
        }
        assertNull(act(reopened(1,150000)));assertTrue(tx.optBoolean("inspectAfterRestart"))
        assertNull(act(reopened(2,150450)));assertEquals(1000,tx.getInt("at"))
        assertNull(act(reopened(3,152000)))
        assertEquals("running",s.optString("status"));assertFalse(s.has("shopTransaction"))
        assertEquals(1,progress.getInt("refresh"));assertEquals(0,progress.optInt("spent"))
    }

    private fun startSavedVisit() {
        s.put("shopVisit","2:5:1:0")
        send(frame(1871,1000,pamphlet=true))
        tx.remove("stock");tx.remove("refundEligible")
        s.put("resumeTouchAt",125000L).put("inputEpochStartedAt",140000L)
    }

    private fun restoredFrame(gen:Long,at:Long,touch:Long=125000,ready:Boolean=true)=
        returned(gen,at).copy(pid=4011).apply {
            raw.put("lastUserInput",JSONObject().put("at",touch))
            if(!ready)models(CruiseShopPayment.SHOP).single().remove("inventory")
            raw.getJSONArray("models")
                .put(JSONObject().put("type","Dungeon.Mirror.MirrorDungeonUIManager").put("running",true).put("floor",2))
                .put(JSONObject().put("type","Dungeon.Mirror.Map.UI.MirrorDungeonNodeUI").put("sector",5)
                    .put("room",1).put("visited",true).put("next",true).put("encounterName","MIRROR_SHOP"))
        }

    @Test fun manualLoginBeforeResumeDoesNotInvalidateRefundWhenInventoryArrivesLate() {
        startSavedVisit()
        assertNull(act(restoredFrame(1,150000,ready=false)))
        assertFalse(tx.has("inspectAfterRestart"));assertEquals("running",s.optString("status"))
        assertNull(act(restoredFrame(2,151000)))
        assertTrue(tx.optBoolean("inspectAfterRestart"))
        assertNull(act(restoredFrame(3,151450)))
        assertNull(act(restoredFrame(4,153000)))
        assertFalse(s.has("shopTransaction"))
        assertEquals(1,progress.getInt("refresh"));assertEquals(30,progress.getInt("refreshRefund"))
        assertEquals(0,progress.optInt("spent"))
    }

    @Test fun touchAfterRebindingStillInvalidatesReadbackEvenIfTouchObserverHasAdvanced() {
        startSavedVisit()
        assertNull(act(restoredFrame(1,150000)))
        assertNull(act(restoredFrame(2,150500)))
        s.put("resumeTouchAt",150700L)
        assertNull(act(restoredFrame(3,150900,touch=150700)))
        assertTrue(s.has("shopTransaction"));assertFalse(progress.has("refreshRefund"))
        assertEquals(0,progress.optInt("refresh"))
    }

    @Test fun missingPricesOnReopenDoNotRenewTheDeadlineOrResendPayment() {
        startSavedVisit()
        for(i in 0L..6)assertNull(act(restoredFrame(i+1,150000+1000*i,ready=false)))
        assertTrue(s.has("shopTransaction"));assertEquals("paused",s.getString("status"))
        assertFalse(tx.has("inspectAfterRestart"));assertEquals(1000L,tx.getLong("at"))
    }

    @Test fun matchingPricesInAnotherShopCannotRebindTheJournal() {
        s.put("shopVisit","2:5:1:0")
        send(frame(1871,1000,pamphlet=true))
        assertNull(act(returned(1,150000).copy(pid=4011)))
        assertEquals("paused",s.optString("status"));assertTrue(s.has("shopTransaction"))
        assertFalse(tx.has("inspectAfterRestart"))
    }

    @Test fun noTimeoutInferenceFromStalePartialCoveredManualOrDebitedFrames() {
        val changes=listOf<(CruiseFrame)->Unit>(
            { it.raw.put("truncated",true) },{ it.raw.put("displayTransition",true) },
            { it.raw.put("lastUserInput",JSONObject().put("at",1210)) },
            { it.models(CruiseShopPayment.SHOP).single().put("confirm",1) },
            { it.models(CruiseShopPayment.SHOP).single().put("cost",926) },
            { it.models(CruiseShopPayment.ITEM).last().put("gift",9456) },
            { it.models(CruiseShopPayment.ITEM).first().put("price",31) },
            { it.models(CruiseShopPayment.ITEM).first().remove("priceVerified") },
            { it.raw.put("capturedElapsed",1201) },
            { it.raw.getJSONArray("models").put(JSONObject().put("type","NetworkingUI").put("connecting",true)) },
            { s.getJSONObject("lastInput").put("generation",1868) }
        )
        send()
        for((index,change) in changes.withIndex())for(i in 0L..7) {
            val f=frame(1872+8*index+i,1500+8000*index+1000*i)
            change(f);assertNull(act(f));assertTrue(s.has("shopTransaction"))
            assertFalse(progress.has("recoverLeaveOnly"));assertEquals(0,progress.optInt("spent"))
        }
    }

    @Test fun confirmedKeywordPaymentUsesSameRefundRuleWithoutReopeningPicker() {
        send(frame(1871,1000,pamphlet=true))
        tx.put("kind","keywordRefresh").put("keywordFlow",1)
        for(i in 0L..2) {
            val f=returned(1872+i,1500+900*i)
            f.models(CruiseShopPayment.ITEM).first().put("kind","keywordRefresh").put("price",30)
            assertNull(act(f))
        }
        assertEquals(1,progress.getInt("keywordRefresh"));assertFalse(progress.has("refresh"))
        assertEquals(30,progress.getInt("refreshRefund"));assertEquals(0,progress.optInt("spent"))
    }

    @Test fun staleOrInterruptedRefundCannotBeCredited() {
        send(frame(1871,1000,pamphlet=true))
        for(i in 0L..2)assertNull(act(returned(1872,1500+900*i)))
        assertTrue(s.has("shopTransaction"))
        for(i in 0L..3)assertNull(act(returned(1873+i,4000+900*i).apply {
            raw.put("lastUserInput",JSONObject().put("at",3500))
        }))
        assertTrue(s.has("shopTransaction"));assertFalse(progress.has("refreshRefund"))
    }

    @Test fun duplicateSuppressedByNavigationDoesNotInventPayment() {
        s.put("planNavigation",JSONObject().put("scene","shop").put("id",2).put("at",980))
        assertNull(act(frame(1871,1000)));assertFalse(s.has("shopTransaction"))
    }

    @Test fun diagnosticsReportAmountsButNoInventoryOrControlText() {
        send(frame(1871,1000,pamphlet=true))
        val f=frame(1872,1600,cost=926,count=2,gift=9234,pamphlet=true)
        assertNull(act(f))
        val info=CruiseDiagnostics.snapshot(s,f.raw,null,null,1600).getJSONObject("shopRefresh")
        assertEquals(956,info.getInt("before"));assertEquals(30,info.getInt("price"))
        assertEquals(926,info.getJSONObject("current").getInt("cost"))
        assertEquals(2,info.getJSONObject("current").getInt("refreshCount"))
        assertFalse(info.getBoolean("sameStock"))
        for(text in listOf("9012","9234","离开","Shop/"))assertFalse(info.toString().contains(text))
    }
}
