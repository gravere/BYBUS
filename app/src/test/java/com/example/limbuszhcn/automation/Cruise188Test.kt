package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Cruise188Test {
    @Test fun floorSelectionsRoundTripAndCatalogueHasUniqueLocalizedCards() {
        val strategy=MirrorStrategy(floorThemes=mapOf("normal:1" to listOf(1001,1003),"hard:5" to listOf(5051)),
            shop=CruiseShopOptions(enhance=true,skillExchange=SkillExchange.OneToThree))
        assertEquals(strategy,MirrorStrategy.parse(strategy.json()))
        assertEquals(listOf(1001,1003),CruiseFloorThemes.choices(strategy,false,1))
        assertTrue(CruiseFloorThemes.choices(strategy,true,1).isEmpty())
        assertEquals(Int.MAX_VALUE,CruiseFloorThemes.rank(999,listOf(1,2)))
        CruiseFloorThemes.validate(mapOf("hard:15" to listOf(1)))
        assertThrows(IllegalArgumentException::class.java){CruiseFloorThemes.validate(mapOf("hard:16" to listOf(1)))}
        assertThrows(IllegalArgumentException::class.java){CruiseFloorThemes.validate(mapOf("normal:6" to listOf(1)))}
        assertThrows(IllegalArgumentException::class.java){CruiseFloorThemes.validate(mapOf("hard:2" to listOf(1,1)))}
        val catalogue=CruiseThemeCatalog.parse(JSONObject(File("src/main/assets/automation/theme-catalog.json").readText()))
        assertTrue(catalogue.size>100);assertEquals(catalogue.size,catalogue.map{it.id}.toSet().size)
        assertTrue(catalogue.all{it.name.isNotBlank()})
        assertTrue(catalogue.first{it.id==1001}.name.any{c->c in '\u4e00'..'\u9fff'})
        assertTrue(catalogue.any{5 in it.hard});assertTrue(catalogue.any{1 in it.normal})
    }
    private fun frame(floor:Int=0,cleared:Int=-1)=CruiseFrame(17,5,1000,1200,800,
        listOf(CruiseControl(1,"Theme/A",emptyList(),10.0,50.0,role="mirror_theme"),CruiseControl(2,"Theme/B",emptyList(),300.0,50.0,role="mirror_theme")),"themes",
        JSONObject().put("models",JSONArray().put(JSONObject().put("type","MirrorDungeonSelectThemeUIPanel"))
            .put(JSONObject().put("type","Dungeon.Mirror.MirrorDungeonUIManager").put("floor",floor).put("clearedFloor",cleared))))
    @Test fun floorSpecificPriorityOverridesGeneralWeightAndMovesAfterClear() {
        val cards=listOf(JSONObject().put("theme",1001).put("normal",true).put("select",1).put("cardHeight",100),JSONObject().put("theme",1002).put("normal",true).put("select",2).put("cardHeight",100))
        val rule=MirrorStrategy(themeWeights=mapOf(1001 to 999),floorThemes=mapOf("normal:1" to listOf(1002,1001),"normal:2" to listOf(1001)))
        assertEquals(2,CruiseThemes.next(JSONObject(),frame(),cards,rule,false,1000)?.control?.id)
        assertEquals(1,CruiseThemes.next(JSONObject(),frame(0,0),cards,rule,false,1000)?.control?.id)
        assertEquals(1,CruiseThemes.next(JSONObject(),frame(2,1),cards,rule,false,1000)?.control?.id)
    }
    private fun gift(id:Int,keyword:String="Combustion",upgrade:Int=0)=JSONObject().put("gift",id).put("allowed",true)
        .put("tier",2).put("keyword",keyword).put("upgrade",upgrade).put("maximum",2).put("price",50).put("constraint",false).put("hardship",false)
    @Test fun spareSaleRequiresExplicitLimitsAndProtectsGoalMaterials() {
        val base=MirrorStrategy(system=MirrorSystem.Burn,systems=setOf(MirrorSystem.Burn,MirrorSystem.Charge),
            protectedGifts=setOf(6),shop=CruiseShopOptions(sellSpare=true))
        val off=gift(7,"Sinking").put("tier",3)
        val plain=gift(8,"None")
        val keep=listOf(gift(1),gift(2,"Charge"),gift(3,"Random"),gift(4,""),gift(5,"Mystery"),
            gift(6,"Sinking"),gift(9,"None",1),gift(10,"None").put("constraint",true),
            gift(11,"Keywordless").put("stack",2),gift(12,"None").put("hardship",true),
            gift(13,"Burn"),gift(14,"None").put("price",0),gift(15,"None").put("tier",4))
        assertNull(CruiseShopServices.sale(keep+off+plain,base))
        val custom=base.copy(shop=base.shop.copy(sellKeywordless=true,sellTierLimit=3))
        assertEquals(custom,MirrorStrategy.parse(custom.json()))
        assertNull(CruiseShopServices.sale(keep,custom))
        assertSame(off,CruiseShopServices.sale(keep+off,custom))
        assertSame(plain,CruiseShopServices.sale(keep+off+plain,custom))
        assertNull(CruiseShopServices.sale(listOf(plain),custom.copy(system=MirrorSystem.Any,systems=emptySet())))
        val target=custom.copy(fusionGoals=listOf(CruiseFusionGoal(7,3,"Sinking")))
        val row=JSONObject().put("gift",7).put("slot",0)
        val inventory=JSONObject().put("inventory",JSONArray().put(row))
        assertNull(CruiseShopServices.sale(listOf(plain),target))
        assertSame(plain,CruiseShopServices.sale(listOf(off,plain),target,inventory))
        assertNull(CruiseShopServices.sale(listOf(off),target,inventory))
        row.put("slot",2)
        assertNull(CruiseShopServices.sale(listOf(plain),target,inventory))
    }

    @Test fun shopServicesPreserveProtectedGiftsAndOneCombinedBudget() {
        val rule=MirrorStrategy(system=MirrorSystem.Burn,protectedGifts=setOf(3),preferredGifts=setOf(4))
        assertEquals(1,CruiseShopServices.enhancement(listOf(gift(1),gift(2,"Charge")),rule)?.getInt("gift"))
        assertNull(CruiseShopServices.sale(listOf(gift(1),gift(2,"None"),gift(3,"Charge"),gift(4,"Charge"),gift(5,"Charge",1)),rule))
        assertEquals(6,CruiseShopServices.sale(listOf(gift(6,"Charge")),rule)?.getInt("gift"))
        assertFalse(CruiseShopServices.affordable(rule,101,200,0))
        assertFalse(CruiseShopServices.affordable(rule,10,1000,995))
        assertTrue(CruiseShopServices.affordable(rule,0,100,1000))
    }
    @Test fun skillExchangeRequiresExactPoolAndRejectsWrongReceipts() {
        val tx=JSONObject().put("from",1).put("to",3).put("pool",JSONArray(listOf(3,2,1)))
        assertTrue(CruiseShopServices.skillReceipt(tx,JSONObject().put("skillPool",JSONArray(listOf(2,2,2)))))
        assertFalse(CruiseShopServices.skillReceipt(tx,JSONObject().put("skillPool",JSONArray(listOf(3,2,1)))))
        assertFalse(CruiseShopServices.skillReceipt(tx,JSONObject().put("skillPool",JSONArray(listOf(2,1,3)))))
        val choices=listOf(JSONObject().put("from",1).put("to",3).put("price",100).put("allowed",true),
            JSONObject().put("from",2).put("to",3).put("price",150).put("allowed",true))
        assertEquals(2,CruiseShopServices.skillChoice(choices,CruiseShopOptions(skillExchange=SkillExchange.TwoThenOne))?.getInt("from"))
        assertNull(CruiseShopServices.skillChoice(choices,CruiseShopOptions()))
    }
    @Test fun explicitNeverAttemptedShopInputCanRetryButUnknownReceiptCannot() {
        fun saved()=JSONObject().put("shopTransaction",JSONObject().put("kind","enhance").put("phase","sent"))
            .put("pending",JSONObject().put("id","action").put("purpose","plan_shop_service"))
        val a=saved();CruiseReceipts.settle(a,JSONObject().put("id","action").put("delivered",false).put("attempted",false))
        assertEquals("selected",a.getJSONObject("shopTransaction").getString("phase"))
        val b=saved();CruiseReceipts.settle(b,JSONObject().put("id","action").put("delivered",false))
        assertEquals("sent",b.getJSONObject("shopTransaction").getString("phase"))
    }
    @Test fun pausedTasksOfferRealGameActionWithoutChangingProgress() {
        assertEquals("返回游戏",CruiseRecovery.gameAction(true));assertEquals("启动游戏",CruiseRecovery.gameAction(false))
        assertEquals("检查中",CruiseRecovery.gameAction(null))
    }
    @Test fun skillChoiceUsesHumanTiersAndOneToTwoReceiptRejectsTwoToThree() {
        val options=CruiseShopOptions(skillExchange=SkillExchange.OneToTwo)
        fun row(index:Int,from:Int,to:Int,price:Int)=JSONObject()
            .put("index",index).put("from",from).put("to",to).put("price",price).put("allowed",true)
        val choices=listOf(row(1,2,3,75),row(0,1,2,45),row(2,1,3,120))
        val choice=CruiseShopServices.skillChoice(choices,options)!!
        assertEquals(0,choice.getInt("index"))
        assertEquals(1,choice.getInt("from"))
        assertEquals(2,choice.getInt("to"))
        assertEquals(SkillExchange.OneToTwo,CruiseShopOptions.parse(options.json()).skillExchange)
        assertEquals(SkillExchange.OneToTwo,CruiseShopOptions.fromAalc(JSONObject()
            .put("skill_replacement",true).put("skill_replacement_mode",2)).skillExchange)
        val tx=JSONObject().put("from",1).put("to",2).put("pool",JSONArray(listOf(3,2,1)))
        assertTrue(CruiseShopServices.skillReceipt(tx,JSONObject().put("skillPool",JSONArray(listOf(2,3,1)))))
        assertFalse(CruiseShopServices.skillReceipt(tx,JSONObject().put("skillPool",JSONArray(listOf(3,1,2)))))
    }
}
