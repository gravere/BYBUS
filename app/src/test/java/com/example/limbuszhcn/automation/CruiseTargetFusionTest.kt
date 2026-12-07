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
    @Test fun currentRegistryIncludesLocalizedReplicaThemesAndAllTiersWithoutTranslationCache() {
        val observed=catalog("gift-catalog")
        val crafting=catalog("gift-crafting-catalog")
        val rows=CruiseGiftCatalog.mergeGifts(observed,crafting,null,emptyMap(),emptyMap(),true,true)
        val byTier=rows.groupingBy{it.tierFilterKey}.eachCount()
        assertEquals(mapOf(1 to 59,2 to 144,3 to 147,4 to 121,5 to 2,-1 to 2),byTier)
        val soot=rows.single{it.id==9088}
        assertEquals("镇魂",soot.name)
        assertEquals("Soothe the Dead",soot.english)
        assertEquals(rows.single{it.id==9825}.english,"Cultivation: Cut, File, Carve, Polish")
        assertNotEquals(rows.single{it.id==9825}.english,rows.single{it.id==9825}.name)
        assertEquals(listOf(9088),CruiseGiftCatalog.visibleGifts(rows,"Combustion"," 镇魂 ",4).map{it.id})
        assertEquals(listOf(9088),CruiseGiftCatalog.visibleGifts(rows,"Combustion","soothe the dead",4).map{it.id})
        assertTrue(CruiseGiftCatalog.visibleGifts(rows,"Combustion","镇魂",3).isEmpty())
        assertTrue(CruiseGiftCatalog.visibleGifts(rows,"Laceration","镇魂",4).isEmpty())
        assertEquals(setOf(9799,9800),CruiseGiftCatalog.visibleGifts(rows,"","",-1).map{it.id}.toSet())
        assertEquals(setOf(9083,9995),CruiseGiftCatalog.visibleGifts(rows,"","",5).map{it.id}.toSet())
        assertTrue(rows.single{it.id==9995}.materialOnly)
    }
    @Test fun observationTierFilterOmitsHighTierWithoutChangingCatalogFilters() {
        assertEquals(listOf(null,1,2,3),giftTierFilterOptions(maximumTier=3))
        assertEquals(listOf(null,1,2,3,0),giftTierFilterOptions(maximumTier=3,includeUnknown=true))
        assertEquals(listOf(null,1,2,3,4,5,-1),giftTierFilterOptions(includeSpecial=true))
    }
    @Test fun highTierSearchSurvivesDifferentLocalizedLabelsAndObservationScope() {
        val observed=catalog("gift-catalog")
        val crafting=catalog("gift-crafting-catalog")
        val translated=mapOf(9045 to "烬")
        val registry=CruiseGiftCatalog.mergeGifts(observed,crafting,null,emptyMap(),translated,true,true)
        val shop=CruiseGiftCatalog.mergeGifts(observed,crafting,null,emptyMap(),translated,true,false)
        val goals=CruiseGiftCatalog.targetFusionGifts(shop)
        val observation=CruiseGiftCatalog.mergeGifts(observed,crafting,null,emptyMap(),translated,false,false)
        for(rows in listOf(registry,shop,goals)) {
            for(query in listOf("炎鳞","9045","Glimpse of Flames","烬"))
                assertEquals(listOf(9045),CruiseGiftCatalog.visibleGifts(rows,"Combustion",query,4).map{it.id})
            assertEquals(listOf(9083),CruiseGiftCatalog.visibleGifts(rows,"","9083",5).map{it.id})
        }
        for(gift in crafting.filter{it.tier in 4..5}) {
            assertTrue("registry missing #${gift.id}",CruiseGiftCatalog.visibleGifts(registry,"",gift.id.toString(),gift.tier)
                .any{it.id==gift.id})
            assertEquals(!gift.materialOnly,goals.any{it.id==gift.id})
        }
        assertTrue(CruiseGiftCatalog.visibleGifts(observation,"","9045",4).isEmpty())
        assertTrue(observation.none{it.tier in 4..5||it.displayOnly})
    }
    @Test fun wikiAliasesFindTheSameGiftWithoutReplacingCanonicalNames() {
        val rows=CruiseGiftCatalog.mergeGifts(catalog("gift-catalog"),catalog("gift-crafting-catalog"),null,
            emptyMap(),mapOf(9191 to "选定译名"),true,true)
        val expected=mapOf(
            "声望卡" to 9191,"贵宾卡" to 9191,"杰作：进化的跃动" to 9263,
            "杰作：剥制的野性" to 9264,"古旧的乐谱" to 9836,"古旧乐谱残章" to 9836
        )
        for((name,id) in expected)assertEquals(listOf(id),CruiseGiftCatalog.visibleGifts(rows,"",name,null).map{it.id})
        assertEquals("选定译名",rows.single{it.id==9191}.name)
        assertEquals("杰作：正在进化的跃动",rows.single{it.id==9263}.name)
        assertEquals("古旧乐谱残章",rows.single{it.id==9836}.name)
        assertTrue(CruiseGiftCatalog.visibleGifts(rows,"","声望卡",4).isEmpty())
    }
    @Test fun confirmedObservationCanExtendRegistryEvenWhenNotEligibleForFusion() {
        val live=JSONObject().put("gifts",JSONArray().put(JSONObject()
            .put("gift",9935).put("keyword","None").put("tier",0)))
        val rows=CruiseGiftCatalog.mergeGifts(catalog("gift-catalog"),catalog("gift-crafting-catalog"),live,
            mapOf(9935 to "测试饰品",9936 to "无实物的文本"),mapOf(9936 to "无实物的文本"),true,true,true)
        assertTrue(rows.any{it.id==9935&&it.name=="测试饰品"})
        assertTrue(rows.none{it.id==9936})
        assertEquals(listOf(9935),CruiseGiftCatalog.visibleGifts(rows,"","",0).map{it.id})
        assertTrue(CruiseGiftCatalog.targetFusionGifts(rows).none{it.id==9935})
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
