package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Cruise186Test {
    @Test fun unrelatedCounterAndAmbiguousStagesAreNeverGuessed() {
        val c=JSONObject().put("type","MainUI.ContMineCounterUI").put("instance",4)
        val stage=JSONObject().put("type","MainUI.ExpDungeonItem").put("stage",16).put("numberText","10")
            .put("name","关卡").put("unlocked",true)
        val other=JSONObject(stage.toString()).put("stage",17)
        val f=CruiseFrame(7,3,3000,1200,800,emptyList(),"daily",
            JSONObject().put("models",JSONArray().put(c).put(stage).put(other)))
        assertNull(CruiseDaily.counter(f,stage))
        assertNull(CruiseDaily.selected(f,true,10))
        assertNull(CruiseDailyCatalog.capture(null,f,1000))
    }
    @Test fun batchRespectsRequestedCountRemainingAndTheGameLimit() {
        val c=JSONObject().put("minCount",1).put("maxCount",10)
        val stage=JSONObject()
        assertEquals(3,CruiseDaily.batch(17,true,c,stage,3))
        assertEquals(2,CruiseDaily.batch(2,true,c,stage,3))
        assertEquals(10,CruiseDaily.batch(17,true,c,stage,20))
        assertEquals(10,CruiseDaily.batch(17,true,c,stage)) // Legacy setting stays valid.
        assertEquals(1,CruiseDaily.batch(17,false,c,stage,3))
        c.put("maxCount",2)
        assertEquals(2,CruiseDaily.batch(17,true,c,stage,3))
        assertNull(CruiseDaily.batch(17,true,null,stage,3))
    }
    @Test fun batchConfigurationRoundTripsIntoTheExecutablePlan() {
        val settings=CruisePlanSettings(daily=true,exp=17,thread=7,expContinuous=true,
            threadContinuous=true,expBatch=3,threadBatch=2)
        val restored=CruisePlanSettings.parse(settings.json())
        assertEquals(3,restored.expBatch);assertEquals(2,restored.threadBatch)
        assertEquals(listOf(3,2),restored.plan().steps.map{it.options.optInt("batchCount")})
    }
    @Test fun anUnsettledCounterCannotReceiveAnotherIncrement() {
        val c=JSONObject().put("type","MainUI.ContMineCounterUI").put("instance",4).put("count",2)
            .put("openState",false).put("increase",2).put("toggle",3).put("minCount",1).put("maxCount",10)
        val stage=JSONObject().put("counter",4).put("count",1)
        val f=CruiseFrame(7,3,3000,1200,800,listOf(CruiseControl(2,"Counter/Increase",emptyList(),100.0,100.0),
            CruiseControl(3,"Counter/Arrow",emptyList(),110.0,100.0,"daily_counter_toggle")),
            "daily",JSONObject().put("models",JSONArray().put(c)))
        val s=JSONObject().put("status","running")
        assertNull(CruiseDaily.setCount(s,f,stage,3,1000))
        assertFalse(s.has("planNavigation"))
        stage.put("count",2);c.put("openState",true)
        assertNotNull(CruiseDaily.setCount(s,f,stage,3,2000))
        // A popup may apply the selected value to its stage only when closed.
        c.put("count",3)
        assertNotNull(CruiseDaily.setCount(JSONObject(),f,stage,3,2500))
        stage.put("count",3);c.put("openState",false)
        assertNull(CruiseDaily.setCount(JSONObject(),f,stage,3,3000))
    }
}
