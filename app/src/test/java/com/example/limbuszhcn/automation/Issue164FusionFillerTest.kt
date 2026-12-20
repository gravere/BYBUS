package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class Issue164FusionFillerTest {
    private val target=CruiseFusionGoal(9174,4,"Sinking",2)
    private val strategy=MirrorStrategy(fusionGoals=listOf(target))
    private fun gift(id:Int,tier:Int)=JSONObject().put("gift",id).put("instance",id).put("tier",tier)
        .put("upgrade",0).put("owned",true).put("allowed",true).put("empty",false)
        .put("noCombine",false).put("constraint",false).put("hardship",false)
    private val materials=listOf(gift(9101,4),gift(9102,3),gift(9103,1))
    private fun panel(high:Int=29,maximum:Int=3)=JSONObject().put("maximum",maximum)
        .put("poolIds",JSONArray(listOf(target.gift)))
        .put("fusionScores",JSONArray().apply{for((tier,points) in listOf(1 to 3,3 to 10,4 to 15))
            put(JSONObject().put("tier",tier).put("points",points))})
        .put("fusionTiers",JSONArray().put(JSONObject().put("tier",4).put("min",25).put("max",high)))
    private fun selected(panel:JSONObject, config:MirrorStrategy=strategy, items:List<JSONObject> = materials)=
        CruiseTargetFusion.materials(panel,items,config,target)!!.items.map{it.getInt("gift")}.sorted()

    @Test fun includesTierOneWhenFourPlusThreeStillYieldsRequestedTier() {
        assertEquals(listOf(9101,9102,9103),selected(panel()))
    }

    @Test fun doesNotCrossTierBandOrPanelCapacityOrConsumeProtectedFiller() {
        val pair=listOf(9101,9102)
        assertEquals(pair,selected(panel(high=27)))
        assertEquals(pair,selected(panel(maximum=2)))
        assertEquals(pair,selected(panel(),strategy.copy(protectedGifts=setOf(9103))))
    }

    @Test fun picksAnotherFillerInsteadOfCreatingAnUnrelatedFixedRecipe() {
        val fixed=JSONObject().put("result",9200).put("ingredients",JSONArray(listOf(9101,9102,9103)))
        val observed=panel().put("recipes",JSONArray().put(fixed))
        assertEquals(listOf(9101,9102),selected(observed))
        assertEquals(listOf(9101,9102,9104),selected(observed,items=materials+gift(9104,1)))
    }
}
