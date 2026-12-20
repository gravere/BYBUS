package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RabbitMaterialsTest {
    private val strategy=MirrorGuide.Rabbit.strategy(160)
    private val target=strategy.fusionGoals.first{it.gift==9065}
    private fun row(id:Int,tier:Int)=JSONObject().put("gift",id).put("instance",id).put("tier",tier)
        .put("owned",true).put("allowed",true).put("empty",false).put("noCombine",false)
        .put("constraint",false).put("hardship",false).put("upgrade",0).put("keyword","Vibration")
    private fun panel(hard:Boolean=false):JSONObject {
        val floors=if(hard)listOf(6,10,15,22,1000)else listOf(6,11,17,25,1000)
        return JSONObject().put("maximum",3).put("poolIds",JSONArray(listOf(9065)))
            .put("fusionScores",JSONArray(listOf(3,6,10,15,30).mapIndexed{i,v->JSONObject().put("tier",i+1).put("points",v)}))
            .put("fusionTiers",JSONArray((1..4).map{i->JSONObject().put("tier",i).put("min",floors[i-1]).put("max",floors[i]-1)}))
    }
    private fun gifts(vararg tiers:Int)=tiers.mapIndexed{i,t->row(600+i,t)}
    @Test fun preferThreeBeforeReservingAnotherPairAndRespectLiveTierThresholds() {
        val strict=strategy.copy(fusionTriplesOnly=true)
        assertTrue(MirrorStrategy.parse(strict.json()).fusionTriplesOnly)
        fun pick(policy:MirrorStrategy,hard:Boolean,vararg tiers:Int)=
            CruiseTargetFusion.materials(panel(hard),gifts(*tiers),policy,target)?.items?.map{it.getInt("tier")}?.sortedDescending()
        for(policy in listOf(strategy,MirrorStrategy(fusionGoals=listOf(target)))) {
            assertEquals(listOf(4,3,1),pick(policy,false,4,3,1))
            assertEquals(listOf(4,2,2),pick(policy,false,4,3,2,2))
            assertEquals(listOf(3,2,2),pick(policy,true,3,2,2))
            assertEquals(listOf(4,3),pick(policy,false,4,3))
        }
        assertNull(pick(strict,false,4,3))
        assertNull(pick(strict,false,3,2,2))
        assertEquals(listOf(3,2,2),pick(strict,true,3,2,2))
    }
    @Test fun useOnlyLiveScoringAndOnlyPrepareForAReachableFour(){
        fun choose(vararg tiers:Int)=CruiseTargetFusion.materials(panel(),gifts(*tiers),strategy,target)
        assertEquals(4,choose(3,3,2)!!.resultTier)
        assertNull(choose(2,2,2,2,2,2))
        assertNull(choose(3,2,2,2))
        assertEquals(3,choose(3,2,2,2,2)!!.resultTier)
        assertEquals(3,choose(2,2,2,2,2,2,2)!!.resultTier)
        assertEquals(4,CruiseTargetFusion.materials(panel(true),gifts(3,2,2),strategy,target)!!.resultTier)
        assertNull(CruiseTargetFusion.materials(panel(),gifts(3,2,2,2,2),strategy,target,1))
        assertNull(CruiseTargetFusion.materials(panel().put("poolIds",JSONArray()),gifts(3,3,2),strategy,target))
        assertNull(CruiseTargetFusion.materials(panel(),gifts(3,3)+row(9145,2),strategy,target))
        val last=gifts(3,2,2,2,2)
        last.last().put("upgrade",1)
        assertNull(CruiseTargetFusion.materials(panel(),last,strategy,target))
    }
    @Test fun doNotBurnAnotherFixedRecipeOrLoseTheSecondBatch(){
        val table=panel().put("recipes",JSONArray().put(JSONObject().put("result",750)
            .put("ingredients",JSONArray(listOf(600,601,602)))))
        val alt=CruiseTargetFusion.materials(table,gifts(3,3,2,2),strategy,target)!!
        assertEquals(setOf(600,601,603),alt.items.map{it.optInt("gift")}.toSet())
        val gifts=gifts(4,4,3,3)
        val first=CruiseTargetFusion.materials(panel(),gifts,strategy,target)!!
        assertNotNull(CruiseTargetFusion.materials(panel(),gifts-first.items.toSet(),strategy,target))
    }
    @Test fun materialReceiptNeverCountsAsAMissedCore(){
        val s=JSONObject()
        val tx=JSONObject().put("fusionGoal",9065).put("preparingMaterial",true).put("targetTier",3)
            .put("targetKeyword","Sinking")
        val preview=panel().put("fixedResult",false).put("resultTier",3).put("resultKeyword","Sinking")
        assertTrue(CruiseTargetFusion.previewMatches(tx,preview))
        assertFalse(CruiseTargetFusion.previewMatches(tx,preview.put("resultTier",2)))
        repeat(5){CruiseTargetFusion.credited(s,tx,null)}
        assertEquals(target,CruiseTargetFusion.nextGoal(s,emptyList(),strategy.copy(fusionGoals=listOf(target))))
    }
    @Test fun keepDirectAndIntermediateBatchesButNotAFixedNumberOfTierTwoGifts(){
        fun limits(vararg levels:Int)=RabbitMaterials.saleLimits(levels.toList(),2)
        assertTrue(limits(3,3,2,2).any{it.second==1})
        assertTrue(limits(3,3,2).all{it.second==0})
        assertTrue(limits(3,2,2,2,2).all{it.second==0})
        assertTrue(limits(2,2,2,2,2,2,2).all{it.second==0})
        assertTrue(limits(2,2,2,2,2,2,2,2).any{it.second==1})
        assertTrue(limits(3,3,1).all{it.first==0})
        assertTrue(limits(4,4,3,3,2,2,2).any{it.second==3})
        assertTrue(limits(4,2,2,1,1).all{it.second==0})
        assertTrue(limits(3,3,3,3,2,2).all{it.second==0})
        assertTrue(limits(2,1,1).all{it.second==0})
    }

    @Test fun buyTheMissingCoreBeforeAnyOtherItemOrUpgradeButRespectUserReserve(){
        val inventory=JSONArray().put(row(9145,2).put("upgrade",2))
        fun product(id:Int,price:Int)=row(id,4).put("kind","gift").put("price",price)
            .put("sold",false).put("clickable",true)
        val core=product(9131,259)
        val items=listOf(product(9037,140),core)
        assertSame(core,CruiseShop.purchase(items,strategy,259,0,inventory))
        assertNull(CruiseShop.purchase(listOf(core),strategy.copy(reserve=5),263,0,inventory))
        assertSame(core,CruiseShop.purchase(items,strategy.copy(reserve=5),264,0,inventory))
        val p=JSONObject()
        val shop=JSONObject().put("inventory",inventory).put("cost",259)
        RabbitWorkbench.funding(strategy,p,shop,items)
        assertFalse(p.has("rabbitFund"))
        RabbitWorkbench.funding(strategy,p,shop.put("cost",220),items)
        assertEquals(259,p.getInt("rabbitFund"))
    }
    @Test fun readActualShopProductFieldsAndRestockToMakeAReachableBatch(){
        val stock=JSONArray().put(row(9145,2).put("upgrade",2))
        repeat(5){stock.put(row(700+it,2))}
        val second=row(880,2).put("kind","gift").put("price",135).put("sold",false).put("clickable",true)
        second.remove("upgrade") // Shop products expose static data, not owned levels.
        assertSame(second,CruiseShop.purchase(listOf(second),strategy,600,0,stock))
        assertNull(CruiseShop.purchase(listOf(second.put("noCombine",true)),strategy,600,0,stock))
        second.put("noCombine",false)
        assertNull(CruiseShop.purchase(listOf(second.put("constraint",true)),strategy,600,0,stock))
        second.put("constraint",false)
        assertEquals(2,RabbitMaterials.restock(listOf(3,3),1).first())
        assertEquals(3,RabbitMaterials.restock(listOf(4),1).first())
        assertTrue(RabbitMaterials.restock(listOf(4,3,4,3),2).isEmpty())
        val p=JSONObject().put("fusionDone",true).put("fused",1)
        stock.remove(5);stock.remove(4)
        for(i in 0 until stock.length())stock.getJSONObject(i).put("slot",i)
        val shop=JSONObject().put("cost",550).put("inventory",stock)
        assertTrue(CruiseShop.rabbitRestock(strategy,shop,p,30))
        assertFalse(CruiseShop.rabbitRestock(strategy,shop,p.put("fused",strategy.maxFusions),30))
    }
    @Test fun sellOnlyVerifiedLowTierSurplusAndStopAfterPurchaseIsFunded(){
        val s=JSONObject().put("mirrorFloor",3).put("mirrorGuide","Rabbit")
        val p=JSONObject()
        val stock=JSONArray()
        for(id in listOf(9070,9126,9145,9991,882,883,884)){
            stock.put(row(id,when(id){9070,9126->4;9145,884->2;else->1})
                .put("upgrade",if(id==9145||id==9070)2 else 0).put("slot",stock.length()))
        }
        val shop=JSONObject().put("inventory",stock).put("cost",6)
        val item=row(9059,3).put("kind","gift").put("price",259)
            .put("sold",false).put("clickable",true)
        fun short()=RabbitWorkbench.shortfall(s,strategy,p,shop)
        assertNull(short())
        RabbitWorkbench.funding(strategy,p,shop,listOf(item))
        val gap=short()!!
        assertTrue(9991 in gap.spares)
        assertTrue(882 in gap.spares)
        assertFalse(884 in gap.spares)
        assertFalse(9145 in gap.spares)
        fun offer(id:Int)=row(id,1).put("stack",1).put("price",60)
        assertEquals(253,gap.need)
        assertNull(RabbitWorkbench.sale(listOf(offer(9145),offer(882),offer(9991)),gap))
        val twoSales=listOf(offer(882).put("price",130),offer(9991).put("price",125))
        assertEquals(9991,RabbitWorkbench.sale(twoSales,gap)?.getInt("gift"))
        assertNull(RabbitWorkbench.sale(twoSales,gap.copy(left=1)))
        assertEquals(882,RabbitWorkbench.sale(twoSales,gap.copy(need=128))?.getInt("gift"))
        assertNull(RabbitWorkbench.sale(listOf(offer(9991).put("stack",2),offer(882).put("upgrade",1)),gap))
        p.put("sold",1);shop.put("cost",66);assertNotNull(short())
        p.put("sold",strategy.shop.maxSales);assertNull(short())
        p.put("sold",1);shop.put("cost",258);assertEquals(1,short()?.need)
        shop.put("cost",259);assertNull(short())
        stock.getJSONObject(2).put("upgrade",0)
        RabbitWorkbench.funding(strategy,p,shop,listOf(item))
        assertEquals(180,short()?.need)
        assertTrue(strategy.picks.restrict(strategy,4,false).buy)
        assertTrue(strategy.picks.restrict(strategy,4,false).fusionGoals.isNotEmpty())
    }
}
