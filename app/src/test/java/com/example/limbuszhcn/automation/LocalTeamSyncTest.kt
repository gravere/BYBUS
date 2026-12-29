package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class LocalTeamSyncTest {
    private fun checkStore(test:(AutomationStore)->Unit) {
        val folder=Files.createTempDirectory("create-team").toFile()
        try { test(AutomationStore(folder)) } finally { folder.deleteRecursively() }
    }
    private val names get()=FormationNameCatalog.json(listOf(FormationNamePart(0,101)))
    private fun create(store:AutomationStore,rename:Boolean=false)=store.createTeam(
        CruiseTestTeams.imported().data.put("team_code",CruiseTestTeams.code(3)).apply{
            put("_gameTargetId",1)
            put(CruiseTeamLabels.KEY,"  第  三队  ")
            if(rename)put("_pendingGameNameParts",names)
        },CruisePlanSettings(mirror=true))
    private fun fresh()=JSONObject().put("status","running")
    private fun free(id:Int)=CruiseTestTeams.row(id,CruiseTestTeams.code(),"").put("empty",true)
    private fun tick(state:JSONObject,store:AutomationStore,vararg rows:JSONObject) {
        val f=CruiseFrame(1,10,1000,1200,800,emptyList(),"formation",
            JSONObject().put("formations",JSONArray(rows)).put("models",JSONArray()))
        CruiseTeamTransfer.next(state,f,2000,store.profiles(),store::reserve,store::bind)
    }
    @Test fun newTeamWithExistingRosterNeedsConfirmationBeforeAnyReservation()=checkStore { store->
        val team=create(store)
        assertEquals("第 三队",team.name)
        val game=CruiseTestTeams.row(5,CruiseTestTeams.code(3))
        val state=fresh()
        tick(state,store,game,free(9))
        assertEquals("paused",state.getString("status"))
        assertFalse(store.profiles().single().configuration.has("_gameTargetId"))
        CruiseTeamDuplicates.choose(state,team.id,5)
        tick(state,store,game,free(9))
        val bound=store.profiles().single()
        assertFalse(CruiseTeamBinding.pending(bound))
        assertFalse(bound.configuration.has("_gameCreatedHere"))
        assertEquals(5,bound.configuration.getInt("_gameFormationId"))
    }
    @Test fun sameNameIsNotPermissionToOverwriteAndStaleEmptyFlagCannotWin()=checkStore { store->
        val profile=create(store,true)
        val occupied=free(1).put("nameParts",names)
        val state=fresh()
        tick(state,store,occupied,free(9))
        assertEquals("name",state.getJSONObject("teamDuplicate").getString("conflict"))
        assertThrows(IllegalArgumentException::class.java){CruiseTeamDuplicates.choose(state,profile.id,1)}
        CruiseTeamDuplicates.choose(state,profile.id,null)
        tick(state,store,occupied,free(9))
        assertEquals(9,store.profiles().single().configuration.getInt("_gameTargetId"))
    }
    @Test fun newlyTakenSlotCanOnlyBeSkipped()=checkStore { store->
        val profile=create(store)
        store.reserve(profile.id,3,CruiseTestTeams.code())
        val taken=CruiseTestTeams.row(3,CruiseTestTeams.code(2))
        val state=fresh()
        tick(state,store,taken,free(7))
        assertEquals("taken",state.getJSONObject("teamDuplicate").getString("conflict"))
        CruiseTeamDuplicates.choose(state,profile.id,null)
        tick(state,store,taken,free(7))
        assertEquals(7,store.profiles().single().configuration.getInt("_gameTargetId"))
    }
    @Test fun localDraftKeepsItsProtectionWhenEditedBeforeFirstLogin()=checkStore { store->
        val profile=create(store)
        val team=CruiseTeams.resolve(profile).apply { remove("_gameCreatedHere") }
        store.update(profile.id,profile.name,team,CruisePlanSettings(mirror=true))
        val state=fresh()
        tick(state,store,CruiseTestTeams.row(1,CruiseTestTeams.code(2),"第 三队"),free(3))
        assertEquals("name",state.getJSONObject("teamDuplicate").getString("conflict"))
        assertFalse(store.profiles().single().configuration.has("_gameTargetId"))
    }
    @Test fun fullRequiresNewRoomAndChangedInventoryDoesNotInventIt()=checkStore { store->
        val profile=create(store)
        val state=fresh()
        val used=free(0).put("defaultCode",CruiseTestTeams.code(2))
        tick(state,store,used)
        assertEquals("full",state.getJSONObject("teamDuplicate").getString("conflict"))
        CruiseTeamDuplicates.choose(state,profile.id,null)
        tick(state,store,free(1),free(1))
        assertFalse(store.profiles().single().configuration.has("_gameTargetId"))
        tick(state,store,used,free(2))
        assertEquals(2,store.profiles().single().configuration.getInt("_gameTargetId"))
    }
    @Test fun changedNameOnMatchingRosterIsNotRenamedSilently()=checkStore { store->
        val team=create(store,true)
        store.reserve(team.id,3,CruiseTestTeams.code())
        val state=fresh()
        tick(state,store,CruiseTestTeams.row(3,CruiseTestTeams.code(3)).put("nameParts",
            FormationNameCatalog.json(listOf(FormationNamePart(0,102)))))
        assertEquals("taken",state.getJSONObject("teamDuplicate").getString("conflict"))
    }
    @Test fun comparingCustomActionsNeverConstructsAnInvalidAffinityRule() {
        val a=SmartRuleGuide.opener(10315)
        val b=a.copy(move=SmartMove.Affinity,color=4)
        assertTrue(SmartRuleGuide.sameConditions(a,b))
        assertFalse(SmartRuleGuide.sameConditions(b,a.copy(to=3)))
        assertFalse(SmartRuleGuide.sameConditions(b,a.copy(identity=10916)))
    }
}
