package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseTargetFusionTest {
    private val goal=CruiseFusionGoal(9174,2,"Sinking",2)
    private val strategy=MirrorStrategy(fusionGoals=listOf(goal))
    private fun gift(id:Int)=JSONObject().put("gift",id).put("instance",id).put("tier",2).put("upgrade",0)
        .put("owned",true).put("allowed",true).put("empty",false).put("noCombine",false).put("constraint",false).put("hardship",false)
    private fun panel()=JSONObject().put("maximum",3).put("poolIds",JSONArray(listOf(9174,9008)))
        .put("fusionScores",JSONArray().put(JSONObject().put("tier",2).put("points",6)))
        .put("fusionTiers",JSONArray().put(JSONObject().put("tier",2).put("min",11).put("max",16)))
    private fun catalog(name:String)=CruiseGiftCatalog.parse(JSONObject(
        java.io.File("src/main/assets/automation/$name.json").readText()
    ))
    @Test fun displayCatalogAliasesMatchGameKeywordsAndChineseGiftSearchWithoutTranslationCache() {
        val rows=CruiseGiftCatalog.targetFusionGifts(catalog("gift-crafting-catalog"))
        val mirror=rows.single{it.id==9070}
        assertEquals("明镜止水",mirror.name)
        assertTrue(CruiseGiftCatalog.matchesFusionQuery(mirror,"明镜止水"))
        assertTrue(CruiseGiftCatalog.matchesFusionQuery(mirror,"Clear Mirror"))
        assertTrue(CruiseGiftCatalog.matchesFusionQuery(mirror,"9070"))
        assertEquals(4,mirror.tier)
        assertEquals("Breath",CruiseTargetFusion.keyword(CruiseFusionGoal(mirror.id,mirror.tier,mirror.keyword)))
        assertEquals("Penetrate",rows.single{it.id==9147}.keyword)
        assertEquals("Hit",rows.single{it.id==9152}.keyword)
        val moon=rows.single{it.id==9083}
        assertEquals("Random",CruiseTargetFusion.keyword(CruiseFusionGoal(moon.id,moon.tier,moon.keyword)))
        assertTrue(CruiseGiftCatalog.targetFusionGifts(listOf(mirror.copy(keyword="Unknown"))).isEmpty())
    }
    @Test fun registryKeepsSpecialAndIngredientOnlyGiftsOutOfTargetAndObservationLists() {
        val observed=catalog("gift-catalog")
        val crafting=catalog("gift-crafting-catalog")
        val extra=setOf(9799,9800)
        val vestiges=(9991..9995).toSet()
        val stale=JSONObject().put("gifts",JSONArray(listOf(9799,9800,9940).map {id->
            JSONObject().put("gift",id).put("keyword","None").put("tier",1)
        }))
        val cacheNames=mapOf(9799 to "不相关同编号译名", 9800 to "另一个同编号译名", 9910 to "只有译文的条目")
        val officialNames=mapOf(9910 to "未验证的名称", 29070 to "强化版显示记录")
        val registry=CruiseGiftCatalog.mergeGifts(observed,crafting,stale,cacheNames,officialNames,true,true)
        val byId=registry.associateBy{it.id}
        assertEquals(475,byId.size)
        assertTrue((extra+vestiges).all{it in byId})
        assertTrue(extra.all{byId[it]!!.displayOnly})
        assertEquals("某种哲学",byId[9799]!!.name)
        assertEquals("富",byId[9800]!!.name)
        assertTrue(CruiseGiftCatalog.matchesFusionQuery(byId[9799]!!,"某种哲学"))
        assertTrue(CruiseGiftCatalog.matchesFusionQuery(byId[9800]!!,"9800"))
        assertFalse(listOf(9910,9940,29070).any{it in byId})
        val targets=CruiseGiftCatalog.targetFusionGifts(registry).map{it.id}.toSet()
        assertTrue(9070 in targets)
        assertTrue(9088 in targets) // current fixed recipe output
        assertTrue((extra+vestiges).none{it in targets})
        for(includeUnobserved in listOf(false,true)){
            val actionRows=CruiseGiftCatalog.mergeGifts(observed,crafting,stale,cacheNames,officialNames,includeUnobserved,false)
            assertTrue(extra.none{id->actionRows.any{it.id==id}})
            assertTrue(CruiseGiftCatalog.targetFusionGifts(actionRows).any{it.id==9940}) // retain game-read catalog entries
        }
    }
    @Test fun liveTierTableAvoidsSpendingThreeTierTwoGiftsForATierTwoTarget() {
        val choice=CruiseTargetFusion.materials(panel(),listOf(gift(9011),gift(9012),gift(9013)),strategy,goal)!!
        assertEquals(2,choice.items.size);assertFalse(choice.fixed)
        assertNull(CruiseTargetFusion.materials(JSONObject().put("maximum",3),choice.items,strategy,goal))
        assertNull(CruiseTargetFusion.materials(panel().put("poolIds",JSONArray()),choice.items,strategy,goal))
    }
    @Test fun protectedUpgradedAndRecipeReservedGiftsCannotBecomeRandomFodder() {
        val gifts=listOf(gift(9011),gift(9012),gift(9013))
        assertNull(CruiseTargetFusion.materials(panel(),gifts,strategy.copy(protectedGifts=setOf(9011,9012)),goal))
        assertNull(CruiseTargetFusion.materials(panel(),gifts.map{it.put("upgrade",1)},strategy,goal))
        val p=panel().put("recipes",JSONArray().put(JSONObject().put("result",9991).put("ingredients",JSONArray(listOf(9011,9012)))))
        assertNull(CruiseTargetFusion.materials(p,listOf(gift(9011),gift(9012),gift(9013)),strategy.copy(fusionGoals=listOf(goal,CruiseFusionGoal(9991,4,"Sinking"))),goal))
    }
    @Test fun twoFailedReceiptsSurvivePauseAndShopChangesButResetNextDungeon() {
        val s=JSONObject().put("completedInStep",0);val items=listOf(gift(9011),gift(9012));val tx=JSONObject().put("fusionGoal",9174)
        assertNotNull(CruiseTargetFusion.choose(s,panel(),items,strategy))
        CruiseTargetFusion.credited(s,tx,null)
        val saved=JSONObject(s.toString()).put("shopVisit","another")
        assertNotNull(CruiseTargetFusion.choose(saved,panel(),items,strategy))
        CruiseTargetFusion.credited(saved,tx,null)
        assertNull(CruiseTargetFusion.choose(saved,panel(),items,strategy))
        saved.put("completedInStep",1)
        assertNotNull(CruiseTargetFusion.choose(saved,panel(),items,strategy))
    }
    @Test fun acquiredGoalStopsImmediatelyAndFixedRecipeDoesNotFallBackToRandom() {
        val s=JSONObject();assertNull(CruiseTargetFusion.nextGoal(s,listOf(gift(9174)),strategy))
        val p=panel().put("recipes",JSONArray().put(JSONObject().put("result",9174).put("ingredients",JSONArray(listOf(9059,9074)))))
        assertNull(CruiseTargetFusion.materials(p,listOf(gift(9011),gift(9012)),strategy,goal))
        assertTrue(CruiseTargetFusion.materials(p,listOf(gift(9059),gift(9074)),strategy,goal)!!.fixed)
    }
    @Test fun previewMustAgreeWithChosenTierKeywordAndLivePool() {
        val tx=JSONObject().put("fusionGoal",9174).put("targetTier",2).put("targetKeyword","Sinking")
        val p=panel().put("fixedResult",false).put("resultTier",2).put("resultKeyword","Sinking")
        assertTrue(CruiseTargetFusion.previewMatches(tx,p))
        assertFalse(CruiseTargetFusion.previewMatches(tx,p.put("resultTier",3)))
        assertFalse(CruiseTargetFusion.previewMatches(tx,p.put("resultTier",2).put("resultKeyword","Burst")))
    }
}
