package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RosterGuardTest {
    @get:Rule val folder=TemporaryFolder()
    private val star=CruiseLoadouts.base().let { it.copy(members=it.members.map { m->m.copy(order=m.sinner) }) }
    private val code=FormationCode.write(star)
    private val row=JSONObject().put("code",code).put("id",6).put("name","原队")
        .put("empty",false).put("current",true).put("nameParts",JSONArray())
    private val plan=CruisePlanSettings(mirror=true)
    private fun replace(old:AutomationProfile):JSONObject {
        val book=GearCatalogue(mapOf(10102 to "第二"),mapOf(20104 to "三阶"),mapOf(20104 to 2),null,null)
        val source=CruiseTeams.resolve(old)
        return CruiseLoadouts.equip(source,CruiseLoadouts.member(source,1).copy(identity=10102,
            egos=listOf(20101,0,20104,0,0)),book)
    }
    private fun verify(store:AutomationStore) {
        val p=store.profiles().single()
        val saved=CruiseLoadouts.member(CruiseTeams.resolve(p),1)
        assertEquals(10102,saved.identity)
        assertEquals(20104,saved.egos[2])
        assertTrue(CruiseTeamBinding.pending(p))
    }
    @Test fun directLateReceiptCannotClearThePendingSaveOrTargetAnotherSlot() {
        val store=AutomationStore(folder.root)
        store.syncGameTeams(JSONArray().put(row))
        val original=store.profiles().single()
        val edited=store.update(original.id,original.name,replace(original),plan,rosterBase=code)
        assertThrows(IllegalArgumentException::class.java){ store.bind(original.id,row) }
        verify(store)
        val actual=JSONObject(row.toString()).put("code",CruiseTeams.gameCode(edited))
        assertThrows(IllegalArgumentException::class.java){store.bind(original.id,actual.put("id",5))}
        verify(store)
        val receipt=store.bind(original.id,actual.put("id",6))
        assertFalse(CruiseTeamBinding.pending(receipt))
        assertEquals(10102,CruiseLoadouts.member(CruiseTeams.resolve(receipt),1).identity)
    }

    @Test fun nativeCodeMatchesManualPlacementWithoutIncludingTheTripOrInventoryFallback() {
        val store=AutomationStore(folder.root)
        val profile=store.createTeam(replace(CruiseLoadouts.fresh()),plan)
        val raw=CruiseTeams.gameCode(profile)
        val pasted=JSONObject(row.toString()).put("id",17).put("code",raw)
        assertEquals(listOf(pasted),CruiseTeamDuplicates.matches(profile,listOf(row,pasted)))
        val member=(FormationCode.read(raw) as FormationRead.Known).formation.members.first()
        assertEquals(10102,member.identity)
        assertEquals(20104,member.egos[2])
        val run=profile.copy(configuration=JSONObject(profile.configuration.toString())
            .put("_requestedCode",raw).put("team_code",code))
        assertEquals(raw,CruiseTeams.gameCode(run))
        assertFalse(profile.configuration.has("_gameFormationId"))
        assertTrue(CruiseTeamBinding.pending(profile))
    }

    @Test fun aFrozenTaskCannotAcknowledgeItsOldRosterOverTheNewSave() {
        val store=AutomationStore(folder.root)
        store.syncGameTeams(JSONArray().put(row))
        val original=store.profiles().single()
        val old=CruiseTeams.resolve(original)
        store.update(original.id,original.name,replace(original),plan,rosterBase=code)
        verify(store)
        val frame=CruiseFrame(11,80,5000,1280,720,emptyList(),"home",
            JSONObject().put("formations",JSONArray().put(row)))
        val state=JSONObject().put("id","before").put("status","running").put("prepareTeams",true)
            .put("profileId",original.id).put("teamSnapshot",old)
        assertNull(CruiseTeamTransfer.next(state,frame,5000,store.profiles(),store::reserve,store::bind,original.id))
        verify(store)
        assertNotEquals("编队已同步到游戏",state.optString("label"))
    }
}
