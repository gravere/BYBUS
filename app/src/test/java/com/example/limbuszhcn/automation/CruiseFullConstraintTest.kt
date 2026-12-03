package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class CruiseFullConstraintTest {
    @Test fun sixtyPointsSurviveShareCodeAndTaskRoundtrip() {
        val profile=AutomationProfile("test","十五层满制约",AalcImportKind.Team,0,CruiseTestTeams.imported().data,emptyList())
        val plan=CruisePlanSettings(mirror=true,hard=true,endFloor=15,constraints=60)
        val exported=CruiseConfigExport.build(profile,plan,"winrate",false)
        assertEquals(3,JSONObject(exported.text).getInt("version"))
        val restored=AalcImport(JSONObject()).read(CruiseShareCode.encode(exported.text).toByteArray(),AalcImportKind.TeamCode)
        val actual=CruisePlanSettings.parse(restored.data.getJSONObject("_bybus_plan"))
        assertEquals(plan,actual)
        val step=actual.plan().steps.single()
        assertEquals(60,step.options.getInt("constraints"))
        assertEquals(15,step.options.getInt("endFloor"))
        assertEquals(1,JSONObject(CruiseConfigExport.build(profile,plan.copy(constraints=15),"winrate",false).text).getInt("version"))
    }

    @Test fun fullTargetSelectsEveryAvailableAdversityAcrossAllFiveStages() {
        val floors=listOf(listOf(1,1,2,2,2,1),listOf(1,1,2,2,3,2),listOf(1,1,2,3,3,3),
            listOf(1,1,2,3,3,3),listOf(1,1,3,3,5,1))
        var accumulated=0
        for(scores in floors) {
            val selected=CruiseMirror.selectConstraints(scores,6,60-accumulated)
            assertEquals(scores.indices.toSet(),selected)
            accumulated+=selected!!.sumOf{scores[it]}
        }
        assertEquals(60,accumulated)
        assertEquals(emptySet<Int>(),CruiseMirror.selectConstraints(listOf(1,2,3),3,0))
        val partial=CruiseMirror.selectConstraints(listOf(1,1,2,2,3,2),6,6)!!
        assertEquals(6,partial.sumOf{listOf(1,1,2,2,3,2)[it]})
    }

    @Test fun invalidTargetsAreRejectedInsteadOfSilentlyClamped() {
        for(score in listOf(-1,61,10000)) {
            assertThrows(IllegalArgumentException::class.java){CruisePlanSettings.parse(JSONObject().put("constraints",score))}
            assertThrows(IllegalArgumentException::class.java){CruisePlanSettings(mirror=true,constraints=score).plan()}
        }
    }

    @Test fun manualOpeningPreservesUserChoicesAndRequiresNewReader() {
        val strategy=MirrorStrategy(manualStartBuffs=true,startBuffs=listOf(100,101,106,107))
        val panel=JSONObject().put("type","MirrorDungeonStartBuffCardUIPanel").put("charged",true)
            .put("points",100).put("spent",930).put("starlightCost",830).put("chargeToggle",1)
            .put("purchaseConfirm",2)
        val original=panel.toString()
        val frame=CruiseFrame(7,3,3000,1200,800,listOf(CruiseControl(1,"UI/Charge",emptyList(),100.0,100.0),
            CruiseControl(2,"UI/Confirm",emptyList(),200.0,100.0)),"opening",JSONObject().put("models",JSONArray().put(panel)))
        val state=JSONObject().put("status","running")
        assertNull(CruiseStartBuffs.next(state,frame,strategy,3000))
        assertEquals("paused",state.getString("status"))
        assertEquals(original,panel.toString())
        assertFalse(state.has("startBuffConfirm"))
        val profile=AutomationProfile("test","手动恩惠",AalcImportKind.Team,0,CruiseTestTeams.imported().data,emptyList())
        val plan=CruisePlanSettings(mirror=true,strategy=strategy)
        val exported=CruiseConfigExport.build(profile,plan,"winrate",false)
        assertEquals(3,JSONObject(exported.text).getInt("version"))
        val imported=CruiseConfigExport.read(JSONObject(exported.text))
        assertEquals(strategy,CruisePlanSettings.parse(imported.data.getJSONObject("_bybus_plan")).strategy)
        val aalc=CruiseConfigExport.build(profile,plan,"winrate",true)
        assertTrue(aalc.warnings.any{it.contains("手动开局暂停")})
        assertTrue(aalc.text.contains("opening_bonus: false"))
    }
}
