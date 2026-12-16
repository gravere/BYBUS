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
        for (i in 2..5)assertEquals(MirrorPicks.ALL,strategy.picks.mask(i))
        val finishOnly=MirrorPicks.OTHER or MirrorPicks.ENHANCE
        val custom=strategy.picks.copy(shops=mapOf(5 to finishOnly)).restrict(strategy,4,false)
        assertFalse(custom.buy)
        assertTrue(custom.fusionGoals.isEmpty())
        assertTrue(custom.shop.enhance)
        assertEquals(0,custom.shop.refreshLimit)
        assertEquals(2,strategy.shop.enhancementTarget(9070))
        assertEquals(2,strategy.shop.enhancementTarget(9145))
        assertEquals(listOf(9070,9126,9065,9131),strategy.fusionGoals.map{it.gift})
        assertEquals(MirrorPicks.BUY,MirrorPicks.staged[2])
    }
    @Test fun guideKeepsSinIncomeAndCanFinishMirrorOnTheNextVisit(){
        val mirror=gift(9070,4).put("maximum",2)
        for(id in listOf(9037,9833,9021)){
            assertTrue(id in guide.protectedGifts&&id in guide.preferredGifts)
            val supply=gift(id)
            assertSame(supply,CruiseShop.purchase(listOf(gift(9014),supply),guide,550,0))
        }
        fun target(balance:Int)=CruiseShopServices.enhancementLevel(guide,mirror,balance,0)
        assertEquals(1,target(139))
        assertEquals(1,target(299))
        assertEquals(2,target(300))
        mirror.put("upgrade",1)
        assertEquals(2,target(200))
        assertEquals(1,CruiseShopServices.enhancementLevel(guide,mirror.put("maximum",1),350,0))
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
    private fun rewardPanel(stock:List<Int>,kinds:Int=2,gain:Int=6)=JSONObject()
        .put("type","MirrorDungeonBattleRewardPopup").put("selectedCount",0).put("maximum",1).put("confirm",7)
        .put("rewardTypes",JSONArray(listOf("EGOGIFT","EGOSTOCK","COST")))
        .put("rewardStock",JSONArray(stock)).put("leastStockOffers",JSONArray()
            .put(JSONObject.NULL).put(JSONObject().put("kinds",kinds).put("gain",gain)).put(JSONObject.NULL))

    @Test fun stockRewardMustCoverAtLeastOneMissingColorRegardlessOfTies(){
        val debt=listOf(-3,12,-2,4,7,18,19)
        fun supply(p:JSONObject=rewardPanel(debt),floor:Int=3,mode:MirrorGuide?=MirrorGuide.Rabbit,preference:Int=3)=
            CruiseTeamChoices.hollowSupply(p,mode,floor,preference)
        assertEquals(1,supply()?.index)
        val onePlusAwake=rewardPanel(listOf(5,10,5,10,12,14,16))
        assertNull(supply(onePlusAwake,2))
        for(floor in 3..4){
            assertNotNull(supply(onePlusAwake,floor))
            assertNull(supply(rewardPanel(listOf(6,12,6,15,16,17,18)),floor))
            for(i in 0..2){
                val stock=mutableListOf(6,12,6,15,16,17,18)
                stock[i]--
                // If only Pride is short, both lower colors are already funded.
                // A two-color offer cannot feed it but a three-color offer will.
                if(i==1)assertNull(supply(rewardPanel(stock,2),floor))
                assertNotNull(supply(rewardPanel(stock,3),floor))
            }
        }
        assertNull(supply(rewardPanel(listOf(2,12,8,1,2,3,19))))
        assertNotNull(supply(rewardPanel(listOf(2,12,8,1,2,3,19),3)))
        assertNull(supply(rewardPanel(debt.take(3))))
        assertNull(supply(rewardPanel(debt,0)))
        assertNull(supply(rewardPanel(debt,2,0)))
        assertNull(supply(rewardPanel(debt).put("leastStockOffers",JSONArray())))
        assertNull(supply(rewardPanel(debt).put("selectedCount",1)))
        assertNull(supply(rewardPanel(debt).put("rewardTypes",JSONArray(listOf("EGOGIFT","COST","EGOSTOCK")))))
        assertNull(supply(floor=0));assertNull(supply(floor=5))
        assertNull(supply(mode=null));assertNull(supply(mode=MirrorGuide.Thrill));assertNull(supply(preference=2))
    }
    @Test fun battleRewardsReactToCurrentSupplyAndNeverChangeAnAlreadyFullChoice(){
        val debt=listOf(-3,12,-2,4,7,18,19)
        fun choose(floor:Int,p:JSONObject,preference:Int=3):Int? {
            val state=JSONObject().put("mirrorGuide","Rabbit").put("mirrorFloor",floor-1)
                .put("teamSnapshot",JSONObject().put("reward_cards",true).put("reward_cards_select",preference))
            val models=JSONArray().put(p)
            for(i in 0..2)models.put(JSONObject().put("type","MirrorDungeonBattleRewardCardUI")
                .put("selected",false).put("index",i).put("select",i+1))
            val frame=CruiseFrame(7,2000L,2000L,1280,720,(1..7).map{CruiseControl(it,"panel/$it",emptyList(),80.0,90.0)},
                "reward",JSONObject().put("models",models))
            return CruiseMirrorScenes.reward(state,frame,2000L)?.control?.id
        }
        assertEquals(1,choose(2,rewardPanel(debt)))
        assertEquals(2,choose(3,rewardPanel(debt)))
        assertEquals(2,choose(4,rewardPanel(debt)))
        assertEquals(1,choose(4,rewardPanel(listOf(5,10,5,0,0,0,0))))
        assertEquals(1,choose(4,rewardPanel(debt).put("leastStockOffers",JSONObject.NULL)))
        assertEquals(3,choose(4,rewardPanel(debt),2))
        assertEquals(7,choose(4,rewardPanel(debt).put("selectedCount",1)))
        assertEquals(1,choose(5,rewardPanel(debt)))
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
