package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MirrorGuideRunTest {
    private val guide=MirrorGuide.Rabbit.strategy(160)
    private fun gift(id:Int,tier:Int=3)=JSONObject().put("kind","gift").put("gift",id).put("tier",tier)
        .put("sold",false).put("price",250).put("clickable",true).put("upgrade",0)
        .put("constraint",false).put("noCombine",false).put("hardship",false)
    @Test fun beltBeforeSecondFloorAndCraftBeforeThird() {
        val strategy=MirrorStrategy.parse(guide.json())
        assertEquals(MirrorPicks.BUY or MirrorPicks.ENHANCE,strategy.picks.mask(1))
        for (i in 2..4)assertEquals(MirrorPicks.ALL,strategy.picks.mask(i))
        assertEquals(MirrorPicks.OTHER,strategy.picks.mask(5))
        assertEquals(1,strategy.shop.enhancementTarget(9070))
        assertEquals(2,strategy.shop.enhancementTarget(9145))
        assertEquals(listOf(9070,9126,9065,9131),strategy.fusionGoals.map{it.gift})
        assertEquals(MirrorPicks.BUY,MirrorPicks.staged[2])
    }
    @Test fun neverSpendTheBeltBudgetOnFodder(){
        val stock=JSONArray().put(gift(9145,2))
        val offers=listOf(gift(9001),gift(9002,2).put("price",135))
        assertNull(CruiseShop.purchase(offers,guide,429,0,stock))
        assertEquals(offers.first(),CruiseShop.purchase(offers,guide,430,0,stock))
        stock.put(gift(9042)).put(gift(9014))
        assertEquals(offers.last(),CruiseShop.purchase(offers,guide,444,0,stock))
        stock.put(gift(9050,2)).put(gift(9051,2)).put(gift(9035)).put(gift(9075))
        assertNull(CruiseShop.purchase(offers,guide,820,0,stock))
        assertNotNull(CruiseShop.purchase(listOf(gift(9070,4)),guide,820,0,stock))
    }
    @Test fun extraHpDoesNotBeatLowRiskMaterialOrExplicitPriority(){
        val hp=gift(9014,2).put("enemyBuff",992016).put("enemyLevels",1).put("keyword","Penetrate")
        val material=gift(9042).put("enemyBuff",992001).put("enemyLevels",1)
        val choices=listOf(hp,material)
        assertEquals(material,choices.minWith(CruiseEnemyBuffRisk.rewardOrder(guide)))
        val custom=guide.copy(picks=guide.picks.copy(hardships=listOf(Hardship.Hp)))
        assertEquals(hp,choices.minWith(CruiseEnemyBuffRisk.rewardOrder(custom)))
        assertEquals(hp.put("gift",9070),choices.minWith(CruiseEnemyBuffRisk.rewardOrder(guide)))
    }
    @Test fun guaranteeFirstThenPreferCombinedStockOnlyInTheGuideCraftingWindow(){
        fun rank(kind:String,floor:Int=2,mode:MirrorGuide?=MirrorGuide.Rabbit)=
            CruiseTeamChoices.guideRank(kind,3,mode,floor)
        val mix="COST_EGOGIFT_START_CATEGORY"
        assertTrue(rank("EGOGIFT")<rank(mix))
        for(floor in 2..4) assertTrue(rank(mix,floor)<rank("COST",floor))
        for(floor in listOf(0,1,5))assertTrue(rank(mix,floor)>rank("COST",floor))
        for(mode in listOf(null,MirrorGuide.Thrill))assertTrue(rank(mix,3,mode)>rank("COST",3,mode))
        assertEquals(99,rank("UNKNOWN"))
        assertEquals(0,CruiseTeamChoices.guideRank("COST",2,MirrorGuide.Rabbit,3))
    }
    @Test fun eventRequiresExactReadback(){
        val panel=JSONObject().put("event",901002).put("eventType","EVENT").put("mirrorPack",1101)
            .put("root",JSONArray().put("event"))
        val choices=(0..2).map{JSONObject().put("index",it).put("text","选项$it") to
            CruiseControl(10+it,"event/$it",listOf("选项$it"),10.0,20.0)}
        assertEquals(10,CruisePackEventChoices.fallback(panel,choices)?.id)
        fun pick(n:Int=3)=CruisePackEventChoices.fallback(panel,choices.take(n),MirrorGuide.Rabbit)?.id
        assertEquals(11,pick())
        assertEquals(10,pick(2))
        choices[1].first.put("text","???")
        assertEquals(10,pick())
    }
}
