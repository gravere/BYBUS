package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Cruise234Test {
    @Test fun purchasePriorityDoesNotProtectRecipeIngredientsAndSurvivesSerialization() {
        val priority=listOf(9003,9045,9001)
        val strategy=MirrorStrategy(system=MirrorSystem.Burn,buy=true,reserve=0,spendLimit=1200,
            fusion=FusionPolicy.Fixed,purchasePriority=priority)
        fun product(id:Int,tier:Int)=JSONObject().put("kind","gift").put("sold",false).put("clickable",true)
            .put("price",200).put("gift",id).put("keyword","Combustion").put("tier",tier)
        assertEquals(9003,CruiseShop.purchase(listOf(product(9045,3),product(9003,1)),strategy,300,0)?.getInt("gift"))
        val materials=listOf(9003,9053,9157).map{id->JSONObject().put("gift",id).put("owned",true)
            .put("allowed",true).put("noCombine",false).put("constraint",false).put("hardship",false)
            .put("upgrade",0).put("keyword","Combustion")}
        val recipes=JSONArray().put(JSONObject().put("result",9088).put("ingredients",JSONArray(listOf(9003,9053,9157))))
        assertEquals(3,CruiseShop.ingredients(materials,recipes,strategy,3).size)
        assertEquals(priority,MirrorStrategy.parse(strategy.json()).purchasePriority)
        assertTrue(MirrorStrategy.parse(JSONObject()).purchasePriority.isEmpty())
    }
    private fun buff(id:Int,levels:Int)=JSONObject().put("enemyBuff",id).put("enemyLevels",levels)
    @Test fun coinAndClashPowerAreNotPreferredMerelyForLowerLevels() {
        val order=CruiseEnemyBuffRisk.comparator
        assertTrue(order.compare(buff(992238,0),buff(992234,2))>0)
        assertTrue(order.compare(buff(992237,0),buff(992233,1))>0)
        assertTrue(order.compare(buff(992227,0),buff(992225,1))>0)
        assertTrue(order.compare(buff(992205,0),buff(992206,0))>0)
        assertTrue(order.compare(buff(999999,0),buff(992238,2))>0)
        assertTrue(order.compare(buff(999999,1),buff(999999,2))<0)
    }
    @Test fun TrainingKeepsRealLevelAndRejectsMissingUnownedOrDuplicateRecords() {
        val i=JSONObject().put("ready",true).put("complete",true).put("identities",JSONArray(listOf(10407,10614)))
        val rows=JSONArray().put(JSONObject().put("id",10407).put("level",1).put("sync",4))
            .put(JSONObject().put("id",10614).put("level",65).put("sync",4))
        i.put("identityTraining",rows)
        assertEquals(1,CruiseInventory.training(i,10407)?.level)
        assertEquals("IV",CruiseInventory.training(i,10614)?.stage)
        assertNull(CruiseInventory.training(i,10101))
        rows.put(JSONObject().put("id",10407).put("level",65).put("sync",4))
        assertNull(CruiseInventory.training(i,10407))
        assertNull(CruiseInventory.training(JSONObject(i.toString()).apply{remove("identityTraining")},10614))
    }
}
