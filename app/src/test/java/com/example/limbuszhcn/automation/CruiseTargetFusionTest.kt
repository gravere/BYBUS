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
