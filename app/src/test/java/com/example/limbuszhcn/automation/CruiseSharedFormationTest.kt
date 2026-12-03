package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class CruiseSharedFormationTest {
    @Test fun everyPresetFollowingOneSlotReceivesEditsWithoutLosingItsTask() {
        val dir=Files.createTempDirectory("cruise-shared-formation").toFile()
        try {
            val store=AutomationStore(dir)
            val a=store.import(CruiseTestTeams.imported(),100)
            val b=store.import(CruiseTestTeams.imported(),200,true)
            val other=store.import(CruiseTestTeams.imported(),300,true)
            val pending=store.import(CruiseTestTeams.imported(),400,true)
            for((p,floor) in listOf(a to 5,b to 15)) {
                val team=JSONObject(p.configuration.toString()).put("_bybus_plan",CruisePlanSettings(mirror=true,endFloor=floor).json())
                    .put("_bybusRemark","${floor}层")
                store.update(p.id,p.name,team,CruisePlanSettings(mirror=true,endFloor=floor))
                store.bind(p.id,CruiseTestTeams.row(6))
            }
            store.bind(other.id,CruiseTestTeams.row(7))
            val untouched=store.profiles().filter{it.id==other.id||it.id==pending.id}.associate{it.id to it.configuration.toString()}
            val frozen=JSONObject().put("schema",1).put("status","paused").put("teamSnapshot",CruiseTestTeams.imported().data)
            store.write("task.json",frozen)
            val changed=CruiseTestTeams.code(2)
            assertEquals(1,store.syncGameTeams(JSONArray().put(CruiseTestTeams.row(6,changed,"新版编队")),500))
            for(p in store.profiles().filter{it.id==a.id||it.id==b.id}) {
                assertEquals(changed,p.configuration.getString("team_code"))
                assertEquals("新版编队",p.name)
                assertEquals(if(p.id==a.id)"5层" else "15层",p.remark)
                assertEquals(if(p.id==a.id)5 else 15,p.configuration.getJSONObject("_bybus_plan").getInt("endFloor"))
                assertEquals(if(p.id==a.id)100L else 200L,p.addedAt)
            }
            assertEquals(untouched,store.profiles().filter{it.id in untouched}.associate{it.id to it.configuration.toString()})
            assertTrue(frozen.similar(store.read("task.json")))
            store.syncGameTeams(JSONArray().put(CruiseTestTeams.row(6,changed,"新版编队")),501)
            assertEquals(4,AutomationStore(dir).profiles().size)
        } finally {dir.deleteRecursively()}
    }

    @Test fun sharedSlotMergesEachImportsOwnUnavailableMemberIndependently() {
        val dir=Files.createTempDirectory("cruise-shared-fallback").toFile()
        try {
            val store=AutomationStore(dir)
            val base=(FormationCode.read(CruiseTestTeams.code()) as FormationRead.Known).formation
            val profiles=(2..3).map {variant->
                val wanted=base.copy(members=base.members.map{if(it.sinner==1)it.copy(identity=10100+variant)else it})
                val p=store.import(CruiseTestTeams.imported().copy(data=CruiseTestTeams.imported().data.put("team_code",FormationCode.write(wanted))),variant.toLong(),true)
                store.bind(p.id,CruiseTestTeams.row(6));p
            }
            val actual=base.copy(members=base.members.map{if(it.sinner==2)it.copy(identity=10202,egos=listOf(20202,0,0,0,0))else it})
            store.syncGameTeams(JSONArray().put(CruiseTestTeams.row(6,FormationCode.write(actual))))
            for((index,p) in profiles.withIndex()) {
                val saved=store.profiles().single{it.id==p.id}
                val members=(FormationCode.read(saved.configuration.getString("team_code")) as FormationRead.Known).formation.members
                assertEquals(10102+index,members[0].identity)
                assertEquals(10202,members[1].identity)
                assertEquals(20202,members[1].egos[0])
            }
        } finally {dir.deleteRecursively()}
    }
}
