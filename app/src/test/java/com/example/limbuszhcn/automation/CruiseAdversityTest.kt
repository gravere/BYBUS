package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class CruiseAdversityTest {
    @Test fun fiveFloorPlansNeverRequestAdversityEvenWhenRestoringOldDefaults() {
        for(hard in listOf(false,true))for(floor in 1..CruiseFloorThemes.maximum(hard)) {
            if(floor>=11)continue
            assertFalse(CruiseAdversity.available(hard,floor))
            val old=JSONObject().put("mirror",true).put("hard",hard).put("endFloor",floor)
                .put("constraints",15).put("weeklyBonus",1).put("daily",true).put("exp",7)
            val restored=CruisePlanSettings.parse(old)
            assertEquals(0,restored.constraints)
            assertEquals(7,restored.exp);assertEquals(1,restored.weeklyBonus)
            assertEquals(0,restored.plan().steps.single{it.job==AutomationJob.Mirror}.options.getInt("constraints"))
            assertFalse(CruiseAdversity.label(hard,floor,15).contains("制约"))
        }
        assertEquals(0,CruisePlanSettings().constraints)
    }

    @Test fun eachFloorAllowsOnlyItsReachableTotalAndImportsCannotExceedIt() {
        val profile=AutomationProfile("test","制约边界",AalcImportKind.Team,0,CruiseTestTeams.imported().data,emptyList())
        for((index,max) in listOf(9,20,33,46,60).withIndex()) {
            val floor=11+index
            assertTrue(CruiseAdversity.available(true,floor))
            assertEquals(max,CruiseAdversity.maximum(true,floor))
            val plan=CruisePlanSettings(mirror=true,endFloor=floor,constraints=max)
            val document=CruiseConfigExport.build(profile,plan,"winrate",false).text
            assertEquals(plan,CruisePlanSettings.parse(CruiseConfigExport.read(JSONObject(document)).data.getJSONObject("_bybus_plan")))
            assertThrows(IllegalArgumentException::class.java){plan.copy(constraints=max+1).plan()}
            val invalid=JSONObject(document)
            invalid.getJSONObject("plan").put("constraints",max+1)
            assertThrows(IllegalArgumentException::class.java){CruiseConfigExport.read(invalid)}
        }
    }

    @Test fun reducingTargetFloorUpdatesConstraintsWithoutChangingOtherChoices() {
        val full=CruisePlanSettings(mirror=true,endFloor=15,constraints=60,weeklyBonus=2,
            strategy=MirrorStrategy(observedGifts=listOf(1,2),observationBudget=160))
        val shorter=full.withMirrorFloors(endFloor=12)
        assertEquals(20,shorter.constraints);assertEquals(full.strategy,shorter.strategy)
        assertEquals(2,shorter.weeklyBonus)
        assertEquals(60,full.constraints)
        assertEquals(0,shorter.withMirrorFloors(endFloor=5).constraints)
        val normal=full.withMirrorFloors(hard=false)
        assertEquals(5,normal.endFloor);assertEquals(0,normal.constraints);assertEquals(1,normal.weeklyBonus)
        assertEquals(0,normal.withMirrorFloors(hard=true,endFloor=15).constraints)
    }

    @Test fun oldFiveFloorTaskCanFinishWithoutWaitingForNonexistentScore() {
        val options=JSONObject().put("hard",true).put("endFloor",5).put("constraints",15).put("saveRewards",true)
        val step=AutomationStep(AutomationJob.Mirror,1,options)
        val state=JSONObject().put("status","running").put("planStep",0)
            .put("plan",AutomationPlan(listOf(step),AutomationBudget()).json())
        val panel=JSONObject().put("type",CruiseMirrorSummary.TYPE).put("page",0).put("lastPage",0).put("nextAvailable",false)
        val frame=CruiseFrame(7,3,3000,1200,800,emptyList(),"summary",JSONObject().put("models",JSONArray().put(panel)))
        assertNull(CruiseMirrorSummary.next(state,frame,step,3000))
        assertEquals("探索完成，奖励已保留",state.getString("label"))
        assertNotEquals("paused",state.optString("status"))
        assertEquals(60,CruiseAdversity.target(options.put("endFloor",15).put("constraints",60)))
    }
}
