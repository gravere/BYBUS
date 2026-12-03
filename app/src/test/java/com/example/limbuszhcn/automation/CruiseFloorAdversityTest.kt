package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class CruiseFloorAdversityTest {
    @Test fun fullPlanAndRemarksRoundtripWithPerFloorChoicesAndVersionProtection() {
        val floors=(11..15).associateWith{f->CruiseAdversity.choices(f).map{it.id}}
        val plan=CruisePlanSettings(mirror=true,hard=true,endFloor=15).withFloorConstraints(floors)
        assertEquals(60,plan.constraintTarget())
        val profile=AutomationProfile("test","编队",AalcImportKind.Team,0,CruiseTestTeams.imported().data,emptyList())
        CruiseTeamLabels.set(profile.configuration,"十五层 · 自选")
        val document=CruiseConfigExport.build(profile,plan,"winrate",false).text
        assertEquals(4,JSONObject(document).getInt("version"))
        val restored=AalcImport(JSONObject()).read(CruiseShareCode.encode(document).toByteArray(),AalcImportKind.TeamCode)
        assertEquals(plan,CruisePlanSettings.parse(restored.data.getJSONObject("_bybus_plan")))
        assertEquals(profile.remark,restored.data.getString(CruiseTeamLabels.KEY))
        val shorter=plan.withMirrorFloors(endFloor=12)
        assertEquals(20,shorter.constraintTarget());assertEquals(floors,shorter.floorConstraints)
        assertEquals(0,shorter.withMirrorFloors(hard=false).constraintTarget())
        assertEquals(60,shorter.withMirrorFloors(endFloor=15).constraintTarget())
        assertEquals(0,plan.withFloorConstraints(emptyMap()).constraintTarget())
        assertEquals(60,plan.withFloorConstraints(null).constraintTarget())
    }
    @Test fun actualChoiceOrderAndGameLanguageDoNotChangeSelectedAdversities() {
        for(floor in 11..15) {
            val choices=CruiseAdversity.choices(floor).reversed()
            val chosen=listOf(choices[1].id,choices[4].id)
            val floors=mapOf(floor to chosen)
            val rows=choices.map{JSONObject().put("score",it.score).put("name",it.aliases.last())}
            val match=CruiseAdversity.match(rows,floors)!!
            assertEquals(floor,match.floor);assertEquals(setOf(1,4),match.selected)
            rows.forEachIndexed{i,row->row.put("name","<b>${choices[i].name}</b>")}
            assertEquals(match,CruiseAdversity.match(rows,floors))
            assertTrue(CruiseAdversity.match(rows,emptyMap())!!.selected.isEmpty())
            rows[0].put("score",99)
            assertNull(CruiseAdversity.match(rows,floors))
        }
    }
    @Test fun invalidFloorIdsAndMissingLiveChoicesAreRejected() {
        val id=CruiseAdversity.choices(11).first().id
        for(floors in listOf(mapOf(10 to listOf(id)),mapOf(12 to listOf(id)),mapOf(11 to listOf(id,id)),mapOf(11 to listOf("future"))))
            assertThrows(IllegalArgumentException::class.java){CruisePlanSettings().withFloorConstraints(floors)}
        assertThrows(Exception::class.java){CruisePlanSettings.parse(JSONObject().put("floorConstraints",JSONArray()))}
        val rows=CruiseAdversity.choices(11).map{JSONObject().put("score",it.score).put("name",it.name)}
        assertNull(CruiseAdversity.match(rows.dropLast(1),emptyMap()))
        rows[0].put("name","未知制约")
        assertNull(CruiseAdversity.match(rows,emptyMap()))
    }
    @Test fun runnerUsesExactChoicesAndPausesOnPriorScoreOrGameMismatch() {
        val choices=CruiseAdversity.choices(11).reversed()
        val plan=CruisePlanSettings(mirror=true,endFloor=11).withFloorConstraints(mapOf(11 to listOf(choices[2].id)))
        val step=plan.plan().steps.single()
        val panel=JSONObject().put("type","MirrorDungeonSelectConstraintUIPanel").put("accumulated",0)
            .put("selectedScore",0).put("selectableCount",6).put("confirm",10)
        val models=JSONArray().put(panel)
        choices.forEachIndexed{i,c->models.put(JSONObject().put("type","MirrorDungeonSelectConstraintUISlot").put("score",c.score)
            .put("name",c.name).put("selected",false).put("select",i+1))}
        val controls=(1..10).map{CruiseControl(it,"UI/SelectConstraint/$it",emptyList(),it*30.0,100.0)}
        val frame=CruiseFrame(7,3,3000,1200,800,controls,"constraints",JSONObject().put("models",models))
        fun state()=JSONObject().put("status","running").put("planStep",0).put("plan",plan.plan().json())
        val s=state();val action=CruiseMirror.next(s,frame,step,3000)
        assertNotNull(action);assertEquals(3,action!!.control.id);assertEquals("选择本层制约",s.optString("label"))
        panel.put("accumulated",1)
        val bad=state();assertNull(CruiseMirror.next(bad,frame,step,3000));assertEquals("paused",bad.optString("status"))
        panel.put("accumulated",0);models.getJSONObject(1).put("name","游戏新增制约")
        val unknown=state();assertNull(CruiseMirror.next(unknown,frame,step,3000));assertEquals("paused",unknown.optString("status"))
    }
}
