package com.example.limbuszhcn.automation

import java.nio.file.Files
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RosterRefreshTest {
    private fun store(block:(AutomationStore)->Unit) {
        val root=Files.createTempDirectory("bybus-roster").toFile()
        try{block(AutomationStore(root))}finally{root.deleteRecursively()}
    }
    @Test fun syncWaitsForARealEncodeAfterRequest() {
        val state=JSONObject().put("startedAt",5000)
        val frame=JSONObject().put("formations",JSONArray().put(CruiseTestTeams.row()))
        assertNull(CruiseTeamSync.freshRows(state,frame))
        assertNull(CruiseTeamSync.freshRows(state,frame.put("formationsAt",4999)))
        assertEquals(1,CruiseTeamSync.freshRows(state,frame.put("formationsAt",5000))!!.length())
    }
    @Test fun partialUnrecognizedRefreshDoesNotOverwriteGoodSlots()=store { s ->
        s.syncGameTeams(JSONArray().put(CruiseTestTeams.row()).put(CruiseTestTeams.row(1)))
        val partial=JSONArray().put(CruiseTestTeams.row(0,CruiseTestTeams.code(2))).put(CruiseTestTeams.row(1,"unknown"))
        var kept=listOf<Int>()
        assertEquals(1,s.syncGameTeams(partial){kept=it})
        assertEquals(listOf(2),kept)
        val saved=s.profiles().associate{it.configuration.getInt("_gameFormationId") to it.configuration.getString("_gameCode")}
        assertEquals(CruiseTestTeams.code(2),saved[0])
        assertEquals(CruiseTestTeams.code(),saved[1])
        assertThrows(IllegalArgumentException::class.java){
            s.syncGameTeams(JSONArray().put(CruiseTestTeams.row(0,"unknown")))
        }
    }
    @Test fun directReadFillsOnlyMissingIdsWithoutChangingEgoOrOrder()=store { s ->
        val code=CruiseTestTeams.code(17)
        val full=(FormationCode.read(code) as FormationRead.Known).formation
        val incomplete=FormationCode.write(full.copy(members=full.members.map{
            if(it.sinner in listOf(1,10))it.copy(identity=0) else it
        }))
        val ids=JSONArray(full.members.map{it.identity})
        val row=CruiseTestTeams.row(1,incomplete).put("equippedIds",ids)
        s.syncGameTeams(JSONArray().put(row))
        assertEquals("filled",row.getString("rosterCheck"))
        assertEquals(full.members,profileRoster(s.profiles().single()).run{primary+reserves})
        val conflicting=CruiseTestTeams.row(1,CruiseTestTeams.code(2)).put("equippedIds",ids)
        val rows=JSONArray().put(conflicting)
        assertThrows(IllegalArgumentException::class.java){s.syncGameTeams(rows)}
        assertNull(CruiseTeamChanges.row(rows,1))
        assertEquals("conflict",conflicting.getString("rosterCheck"))
        assertEquals(code,s.profiles().single().configuration.getString("_gameCode"))
        val invalid=CruiseTestTeams.row(1,incomplete).put("equippedIds",ids.put(1,10117))
        assertThrows(IllegalArgumentException::class.java){s.syncGameTeams(JSONArray().put(invalid))}
    }
    @Test fun recordedInventoryAcrossEverySinner()=store { s ->
        val file=System.getenv("BYBUS_ROSTER_IDS")?.let{java.io.File(it)}
        org.junit.Assume.assumeTrue(file?.isFile==true)
        val ids=requireNotNull(file).readLines().map{it.toInt()}.distinct()
        val defaults=(FormationCode.read(CruiseTestTeams.code()) as FormationRead.Known).formation
        for(id in ids) {
            val target=CruiseSinners.index(id)!!
            val members=defaults.members.mapIndexed{i,m->if(i==target)m.copy(identity=id)else m}
            val row=CruiseTestTeams.row(0,FormationCode.write(defaults.copy(members=members)))
                .put("equippedIds",JSONArray(members.map{it.identity}))
            s.syncGameTeams(JSONArray().put(row))
            assertEquals("confirmed",row.getString("rosterCheck"))
            assertEquals(members,profileRoster(s.profiles().single()).run{primary+reserves})
        }
    }
    @Test fun allSlotsAndFutureIdentityNumbersTravelIndependentlyOfDeployment()=store { s ->
        for(version in 1..99) {
            val members=(1..12).map{FormationMember(it,10000+it*100+version,if(it<=6)it else 0,listOf(20000+it*100+1,0,0,0,0))}
            val code=FormationCode.write(Formation("bitset-553",members))
            s.syncGameTeams(JSONArray().put(CruiseTestTeams.row(2,code)))
            val profile=s.profiles().single()
            assertEquals(code,profile.configuration.getString("_gameCode"))
            val roster=profileRoster(profile)
            assertEquals(members.take(6),roster.primary)
            assertEquals(members.drop(6),roster.reserves)
            assertEquals(members.take(6),profileMembers(profile))
            val inventory=JSONObject().put("ready",true).put("complete",true)
                .put("identities",JSONArray(members.map{it.identity})).put("egos",JSONArray(members.map{it.egos.first()}))
            val team=CruiseTeams.resolve(profile)
            assertTrue(CruiseInventory.missing(team,inventory).isEmpty())
            assertEquals(code,CruiseInventory.execution(team,inventory,JSONArray().put(
                JSONObject().put("defaultCode",CruiseTestTeams.code()))).getString("team_code"))
        }
    }
    @Test fun noirAndReserveRemainVisibleWhenOnlyOneSinnerIsSelected()=store { s ->
        val ids=listOf(10117,10201,10315,10416,10501,10617,10701,10801,10901,11001,11101,11201)
        val members=ids.mapIndexed{i,id->FormationMember(i+1,id,if(i==3)1 else 0,List(5){0})}
        val code=FormationCode.write(Formation("bitset-553",members))
        s.syncGameTeams(JSONArray().put(CruiseTestTeams.row(0,code)))
        val roster=profileRoster(s.profiles().single())
        assertEquals(listOf(10416),roster.activeIds)
        assertEquals(ids-10416,roster.reserveIds)
    }
}
