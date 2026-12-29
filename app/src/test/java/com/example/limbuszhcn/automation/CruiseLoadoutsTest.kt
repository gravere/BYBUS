package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File

class CruiseLoadoutsTest {
    @get:Rule val folder=TemporaryFolder()
    private val book=GearCatalogue(mapOf(10102 to "second",10103 to "third"),mapOf(20104 to "choice"),
        mapOf(20104 to 2),setOf(10102),setOf(20104))
    private fun configured(team:JSONObject):JSONObject {
        val member=CruiseLoadouts.member(team,1)
        return CruiseLoadouts.equip(team,member.copy(identity=10102,egos=listOf(20101,0,20104,0,0)),book)
    }
    @Test fun eachSinnerPreservesAllOtherSlotsAndRanks() {
        val base=CruiseLoadouts.base()
        val code=FormationCode.write(base)
        for(i in 1..12) {
            val original=JSONObject().put("team_code",code).put("_requestedCode",code)
            val id=10002+100*i
            val ego=20004+100*i
            val catalogue=GearCatalogue(mapOf(id to "id"),mapOf(ego to "ego"),mapOf(ego to 2),setOf(id),setOf(ego))
            val before=CruiseLoadouts.member(original,i)
            val changed=before.copy(identity=id,egos=listOf(20001+i*100,0,ego,0,0))
            val next=CruiseLoadouts.equip(original,changed,catalogue)
            assertEquals(code,original.getString("_requestedCode"))
            assertFalse(next.has("_requestedCode"))
            val members=CruiseTeamChanges.known(CruiseTeams.displayCode(next))!!.members
            assertEquals(changed,members[i-1])
            assertEquals(base.members.filterNot{it.sinner==i},members.filterNot{it.sinner==i})
        }
    }
    @Test fun refusesWrongGradeOwnerAndUnownedChanges() {
        val team=CruiseLoadouts.fresh().configuration;val first=CruiseLoadouts.member(team,1)
        listOf(first.copy(identity=10103),first.copy(identity=10202),first.copy(egos=listOf(20101,20104,0,0,0)),
            first.copy(egos=listOf(0,0,0,0,0)),first.copy(egos=listOf(20101,0,20204,0,0))).forEach {
            assertThrows(IllegalArgumentException::class.java){CruiseLoadouts.equip(team,it,book)}
        }
    }
    @Test fun createPersistAndReopenWithoutWritingToGame() {
        val dir=folder.root
        val prepared=configured(CruiseLoadouts.fresh().configuration)
        val store=AutomationStore(dir)
        val team=store.createTeam(CruiseSinners.set(prepared,listOf(0,4)),CruisePlanSettings())
        val saved=AutomationStore(dir).profiles().single()
        assertEquals(team.id,saved.id)
        assertTrue(CruiseTeamBinding.pending(saved))
        assertFalse(saved.configuration.has("_gameFormationId"))
        assertEquals(listOf(0,4),CruiseSinners.order(CruiseTeams.resolve(saved)))
        assertEquals(20104,CruiseLoadouts.member(CruiseTeams.resolve(saved),1).egos[2])
    }
    @Test fun unchangedGameSnapshotMustNotEraseNewLoadout() {
        val store=AutomationStore(folder.root)
        val team=store.createTeam(CruiseLoadouts.fresh().configuration,CruisePlanSettings())
        val code=CruiseTeams.displayCode(CruiseTeams.resolve(team))
        fun row(value:String)=JSONObject().put("id",6).put("name","原队").put("code",value)
            .put("nameParts",JSONArray()).put("empty",false).put("current",true)
        val old=store.bind(team.id,row(code))
        val changed=configured(CruiseTeams.resolve(old))
        val revised=store.update(old.id,old.name,changed,CruisePlanSettings(),rosterBase=code)
        assertTrue(CruiseTeamBinding.pending(revised))
        store.syncGameTeams(JSONArray().put(row(code)))
        val saved=store.profiles().single()
        assertEquals(10102,CruiseLoadouts.member(CruiseTeams.resolve(saved),1).identity)
        assertEquals(code,saved.configuration.getString(CruiseTeamChanges.RESTORE))
        val accepted=store.bind(old.id,row(changed.getString("team_code")),code)
        assertFalse(accepted.configuration.has(CruiseTeamChanges.RESTORE))
        assertEquals(20104,CruiseLoadouts.member(CruiseTeams.resolve(accepted),1).egos[2])
    }
}
