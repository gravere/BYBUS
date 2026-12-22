package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseShopDiscountTest {
    private val plan=MirrorGuide.Rabbit.strategy(160).copy(reserve=0,spendLimit=300)
    private val tx=JSONObject().put("kind","enhance").put("phase","selected").put("gift",9070)
        .put("at",1000).put("before",235)
    private val s=JSONObject().put("status","running").put("shopTransaction",tx)
    private val p=JSONObject().put("spent",10)
    private fun row(id:Int,slot:Int,grade:Int=0)=JSONObject().put("slot",slot).put("gift",id)
        .put("tier",if(id==9070)4 else 2).put("upgrade",grade)
    private fun model(type:String)=JSONObject().put("type",type)
    private fun shop(cost:Int=235,grade:Int=0,rebate:Boolean=true):JSONObject {
        val stock=JSONArray().put(row(9070,0,grade)).put(row(9189,1)).put(row(9191,2))
        if(rebate)stock.put(row(9185,3))
        return model(CruiseShopPayment.SHOP).put("instance",14).put("shopMode",true)
            .put("cost",cost).put("refreshCount",1).put("inventory",stock)
    }
    private fun frame(generation:Long,at:Long,vararg rows:JSONObject)=CruiseFrame(22,generation,at,1200,800,
        (1..6).map{CruiseControl(it,"Shop/$it",emptyList(),it*100.0,200.0)},"shop",
        JSONObject().put("capturedElapsed",at).put("models",JSONArray(rows.toList())))
    private fun quote(level:Int,cost:Int)=model(CruiseShopServices.UPGRADE_CONFIRM).put("instance",44)
        .put("gift",9070).put("upgrade",0).put("target",level).put("beforeCost",235).put("afterCost",235-cost)
        .put("confirm",3).put("close",4).put("levels",JSONArray().put(JSONObject().put("level",1).put("select",5))
            .put(JSONObject().put("level",2).put("select",6)))
    private fun step(gen:Long,at:Long,store:JSONObject,modal:JSONObject?=null,grade:Int=0):Int? {
        val panel=model(CruiseShopServices.UPGRADE).put("gift",9070).put("upgradeLevel",grade)
        val slot=model(CruiseShopServices.UPGRADE_SLOT).put("gift",9070).put("upgrade",grade).put("maximum",2)
        val f=frame(gen,at,*listOfNotNull(panel,slot,modal).toTypedArray())
        return CruiseShopServices.pending(s,f,plan,p,store,tx,at).action?.control?.id
    }
    private fun pay(rebate:Boolean=true) {
        val store=shop(rebate=rebate)
        assertEquals(6,step(1,1100,store,quote(1,70)))
        assertNull(step(2,1700,store,quote(2,210)))
        assertEquals(3,step(3,2150,store,quote(2,210)))
        assertEquals(210,tx.getInt("price"))
        s.put("lastInput",JSONObject().put("pid",22).put("purpose","plan_shop_service").put("generation",3L)
            .put("at",2300).put("attempted",true).put("delivered",true))
    }

    @Test fun doubleUpgradeUnder300UsesDiscountedQuoteAndCanReceiveFullRefund() {
        pay()
        assertNull(step(4,2600,shop(235,2),grade=2))
        assertEquals("sent",tx.getString("phase"))
        assertNull(step(5,4200,shop(235,2),grade=2))
        assertEquals("select",tx.getString("phase"))
        assertEquals(1,p.getInt("enhanced"));assertEquals(10,p.getInt("spent"))
        assertEquals(210,p.getInt("enhanceRefund"))
        assertEquals(235,s.getJSONObject(CruiseShopServices.LAST_ENHANCEMENT_READBACK).getInt("afterCost"))
    }

    @Test fun transientUnchangedCostBeforeLateDebitDoesNotMeanRefund() {
        pay()
        assertNull(step(4,2500,shop(235,2),grade=2))
        assertNull(step(5,3200,shop(25,2),grade=2))
        assertNull(step(6,4800,shop(25,2),grade=2))
        assertEquals(220,p.getInt("spent"));assertEquals(1,p.getInt("enhanced"))
        assertFalse(p.has("enhanceRefund"))
    }

    @Test fun voucherDoesNotProveOutcomeWhenTargetOrQuoteDisagrees() {
        pay()
        for(i in 0L..2)assertNull(step(4+i,2600+1000*i,shop(235,1),grade=2))
        for(i in 0L..2)assertNull(step(7+i,6000+1000*i,shop(235,2),grade=1))
        tx.getJSONObject("enhancementWindow").put("after",26)
        for(i in 0L..2)assertNull(step(10+i,9000+1000*i,shop(235,2),grade=2))
        assertEquals("sent",tx.getString("phase"));assertFalse(p.has("enhanced"));assertEquals(10,p.optInt("spent"))
    }

    @Test fun noRebateWhenOnlyDiscountIsOwned() {
        pay(false)
        for(i in 0L..2)assertNull(step(4+i,2600+1000*i,shop(235,2,false),grade=2))
        assertEquals("sent",tx.getString("phase"));assertFalse(p.has("enhanced"))
        assertNull(step(7,5700,shop(25,2,false),grade=2))
        assertEquals(220,p.getInt("spent"));assertFalse(p.has("enhanceRefund"))
    }

    @Test fun insufficientDoubleQuoteCanFallBackToFirstGradeWithoutOscillation() {
        val store=shop()
        assertEquals(6,step(1,1100,store,quote(1,70)))
        assertEquals(5,step(2,1700,store,quote(2,250)))
        assertNull(step(3,2150,store,quote(1,70)))
        assertEquals(3,step(4,2600,store,quote(1,70)))
        assertEquals(70,tx.getInt("price"))
    }

    @Test fun discountedSkillExchangeUsesTheVerifiedChoiceAndChangedPool() {
        val policy=MirrorStrategy(shop=CruiseShopOptions(skillExchange=SkillExchange.OneToThree,skillSinnerCount=1))
        tx.put("kind","skill").put("phase","enter").put("entry",7).remove("gift")
        s.put("teamSnapshot",CruiseSinners.set(JSONObject(),listOf(0)))
        val panel=model(CruiseShopServices.SKILL).put("personality",10101).put("usesCost",true).put("selected",0)
            .put("confirm",3).put("close",5).put("confirming",false).put("skillPool",JSONArray(listOf(3,2,1)))
            .put("choices",JSONArray().put(JSONObject().put("index",0).put("allowed",true).put("from",1).put("to",3).put("price",84)))
        fun exchange(gen:Long,balance:Int):Int? {
            val store=shop(balance)
            store.getJSONArray("inventory").put(row(9190,4))
            val now=1000L*gen
            return CruiseShopServices.pending(s,frame(gen,now,panel),policy,p,store,tx,now).action?.control?.id
        }
        assertEquals(3,exchange(2,235))
        panel.put("confirming",true)
        assertEquals(3,exchange(3,235));assertEquals(84,tx.getInt("price"))
        assertNull(exchange(4,151));assertFalse(p.has("exchanged"))
        panel.put("skillPool",JSONArray(listOf(2,2,2)))
        assertEquals(5,exchange(5,151));assertEquals(94,p.getInt("spent"))
        assertEquals(1,p.getInt("exchanged"))
    }

    @Test fun estimatesDiscountFutureItemsOnlyAndNeverAssumeARandomRebate() {
        val rows=shop().getJSONArray("inventory")
        assertEquals(210,CruiseShopPayment.upgradeBudget(rows,300))
        assertEquals(140,CruiseShopPayment.purchaseBudget(rows,200))
        val rebatesOnly=JSONArray().put(row(9185,0)).put(row(9186,1))
        assertEquals(300,CruiseShopPayment.upgradeBudget(rebatesOnly,300))
        assertEquals(200,CruiseShopPayment.purchaseBudget(rebatesOnly,200))
        assertEquals(300,CruiseShopPayment.upgradeBudget(JSONArray().put(row(9189,1)),300))
    }

    @Test fun discountAtPurchaseBindsSameProductAndChargesFinalQuoteExactlyOnce() {
        val state=JSONObject().put("status","running")
        val policy=MirrorStrategy(system=MirrorSystem.Burn,buy=true,reserve=100,spendLimit=100)
        fun act(gen:Long,at:Long,listed:Int,after:Int?,paid:Boolean=false):Int? {
            val store=shop(if(paid)165 else 235)
            val item=model(CruiseShopPayment.ITEM).put("kind","gift").put("instance",-10).put("gift",9224)
                .put("price",listed).put("sold",paid).put("clickable",!paid).put("priceVerified",true)
                .put("usesCost",true).put("keyword","Combustion").put("tier",1).put("select",1)
            val modal=after?.let{model("Dungeon.Shop.EgoGiftPurchasePopupUI").put("gift",9224)
                .put("beforeCost",235).put("afterCost",it).put("bindingMatches",1).put("productSlot",-10).put("confirm",2)}
            return CruiseShop.next(state,frame(gen,at,*listOfNotNull(store,item,modal).toTypedArray()),policy,at)?.control?.id
        }
        assertEquals(1,act(1,1000,100,null));assertNull(act(2,1500,70,165))
        assertEquals(2,act(3,2000,70,165));assertEquals(70,state.getJSONObject("shopTransaction").getInt("price"))
        assertNull(act(4,2400,70,null,true))
        assertEquals(70,state.getJSONObject("shopProgress").getInt("spent"))
        assertEquals(1,state.getJSONObject("shopProgress").getInt("bought"))
    }

    @Test fun appliedDiscountIsNotStackedAndMisboundOrMoreExpensiveQuotesFailClosed() {
        val request=JSONObject().put("gift",9224).put("entry",-10).put("before",235).put("price",100)
        val product=JSONObject().put("instance",-10).put("gift",9224).put("price",100).put("sold",false)
            .put("clickable",true).put("priceVerified",true).put("usesCost",true)
        val popup=JSONObject().put("gift",9224).put("beforeCost",235).put("afterCost",165)
            .put("bindingMatches",1).put("productSlot",-10)
        fun amount()=CruiseShopPayment.purchasePrice(shop(),request,product,popup)
        assertEquals(70,amount())
        popup.put("productSlot",10);assertNull(amount())
        popup.put("productSlot",-10).put("afterCost",134);assertNull(amount())
        popup.put("afterCost",165);product.put("price",70);request.put("price",70)
        assertEquals(70,amount())
        product.put("priceVerified",false);assertNull(amount())
    }
}
