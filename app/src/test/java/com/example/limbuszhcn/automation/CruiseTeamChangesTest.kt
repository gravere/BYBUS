package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class CruiseTeamChangesTest {
    private fun <T> store(block:(AutomationStore)->T):T {
        val dir=Files.createTempDirectory("team-changes").toFile()
        try{return block(AutomationStore(dir))}finally{dir.deleteRecursively()}
    }
    private fun create(store:AutomationStore):AutomationProfile {
        val p=store.import(CruiseTestTeams.imported())
        return store.bind(p.id,CruiseTestTeams.row(6))
    }
    private fun sync(store:AutomationStore,variant:Int)=store.syncGameTeams(JSONArray().put(CruiseTestTeams.row(6,CruiseTestTeams.code(variant))))
    @Test fun originalAcceptedRosterSurvivesSeveralEditsAndAStoreReload()=store {store->
        val p=create(store);store.updateRemark(p.id,"五层配置")
        sync(store,2);sync(store,3);sync(store,3)
        val current=store.profiles().single();val change=current.configuration.getJSONObject(CruiseTeamChanges.SAVED)
        assertEquals(CruiseTestTeams.code(),change.getJSONObject("savedTeam").getString("team_code"))
        assertEquals(CruiseTestTeams.code(3),change.getString("current"))
        assertEquals("五层配置",current.remark);assertEquals(p.id,current.id)
        val restored=store.chooseGameChange(p.id,CruiseTestTeams.code(3),true)
        assertEquals(CruiseTestTeams.code(),CruiseTeams.resolve(restored).getString("team_code"))
        assertTrue(CruiseTeamBinding.pending(restored));assertEquals(6,restored.configuration.getInt("_gameFormationId"))
        sync(store,3)
        assertEquals(CruiseTestTeams.code(),CruiseTeams.resolve(store.profiles().single()).getString("team_code"))
        store.bind(p.id,CruiseTestTeams.row(6));sync(store,1)
        assertFalse(CruiseTeamBinding.pending(store.profiles().single()))
        assertFalse(store.profiles().single().configuration.has(CruiseTeamChanges.SAVED))
    }
    @Test fun acceptingOrReturningToTheOriginalClearsOnlyThatRevision()=store {store->
        val p=create(store);sync(store,2)
        store.chooseGameChange(p.id,CruiseTestTeams.code(2),false)
        sync(store,2);assertFalse(store.profiles().single().configuration.has(CruiseTeamChanges.SAVED))
        sync(store,3);val next=store.profiles().single().configuration.getJSONObject(CruiseTeamChanges.SAVED)
        assertEquals(CruiseTestTeams.code(2),next.getJSONObject("savedTeam").getString("team_code"))
        sync(store,2);assertFalse(store.profiles().single().configuration.has(CruiseTeamChanges.SAVED))
    }
    @Test fun newerEditCannotBeOverwrittenByAnOldDialogOrRestoreRequest()=store {store->
        val p=create(store);sync(store,2);sync(store,3)
        assertThrows(IllegalArgumentException::class.java){store.chooseGameChange(p.id,CruiseTestTeams.code(2),true)}
        store.chooseGameChange(p.id,CruiseTestTeams.code(3),true);sync(store,2)
        val config=store.profiles().single().configuration
        assertFalse(config.has(CruiseTeamChanges.RESTORE));assertTrue(config.has(CruiseTeamChanges.SAVED))
        assertEquals(CruiseTestTeams.code(),config.getJSONObject(CruiseTeamChanges.SAVED).getJSONObject("savedTeam").getString("team_code"))
    }
    @Test fun firstSyncAndNameOnlyUpdatesDoNotProduceRosterWarnings()=store {store->
        sync(store,1);assertFalse(store.profiles().single().configuration.has(CruiseTeamChanges.SAVED))
        store.syncGameTeams(JSONArray().put(CruiseTestTeams.row(6,CruiseTestTeams.code(),"新名称")))
        assertFalse(store.profiles().single().configuration.has(CruiseTeamChanges.SAVED))
    }
    @Test fun applyingTheSavedPresetDoesNotLookLikeAnOutsideGameEdit()=store {store->
        val p=create(store)
        val edited=CruiseTeams.resolve(p).put("team_code",CruiseTestTeams.code(2))
        store.update(p.id,p.name,edited,CruisePlanSettings())
        sync(store,2)
        val updated=store.profiles().single()
        assertEquals(CruiseTestTeams.code(2),CruiseTeams.resolve(updated).getString("team_code"))
        assertFalse(updated.configuration.has(CruiseTeamChanges.SAVED))
        sync(store,3)
        assertEquals(CruiseTestTeams.code(2),store.profiles().single().configuration
            .getJSONObject(CruiseTeamChanges.SAVED).getJSONObject("savedTeam").getString("team_code"))
    }
    @Test fun explicitlyAcceptingTheGameUsesItsRosterRatherThanAnImportedWishList()=store {store->
        val p=create(store)
        store.update(p.id,p.name,CruiseTeams.resolve(p).put("team_code",CruiseTestTeams.code(2)),CruisePlanSettings())
        sync(store,3)
        val accepted=store.chooseGameChange(p.id,CruiseTestTeams.code(3),false)
        assertTrue(CruiseTeamBinding.sameCode(CruiseTestTeams.code(3),CruiseTeams.resolve(accepted).getString("team_code")))
        assertFalse(accepted.configuration.has(CruiseTeamChanges.SAVED))
    }
    private fun task()=JSONObject().put("id","task").put("status","recovering").put("checkTeamChange",true)
        .put("completedInStep",2).put("modulesUsed",10).put("plan",JSONObject().put("sentinel",true))
        .put("teamSnapshot",JSONObject().put("_gameFormationId",6).put("_gameCode",CruiseTestTeams.code())
            .put("team_code",CruiseTestTeams.code()).put("_requestedCode",CruiseTestTeams.code()).put("profileName","已保存编队"))
    private fun frame(variant:Int)=CruiseFrame(12,4,5000,1200,800,emptyList(),"formation",
        JSONObject().put("formations",JSONArray().put(CruiseTestTeams.row(6,CruiseTestTeams.code(variant)))))
    @Test fun resumeDetectsEditsAndBothChoicesPreserveProgressAndBudgets() {
        for(restore in listOf(false,true)) {
            val s=task();assertTrue(CruiseTeamChanges.checkTask(s,frame(2)))
            assertEquals("paused",s.getString("status"));assertTrue(s.has(CruiseTeamChanges.TASK))
            CruiseTeamChanges.chooseTask(s,CruiseTestTeams.code(2),restore)
            assertEquals(if(restore)CruiseTestTeams.code()else CruiseTestTeams.code(2),s.getJSONObject("teamSnapshot").getString("team_code"))
            assertEquals(2,s.getInt("completedInStep"));assertEquals(10,s.getInt("modulesUsed"))
            assertTrue(s.getJSONObject("plan").getBoolean("sentinel"));assertEquals("paused",s.getString("status"))
            s.put("checkTeamChange",true);assertFalse(CruiseTeamChanges.checkTask(s,frame(2)))
            s.put("checkTeamChange",true);assertTrue(CruiseTeamChanges.checkTask(s,frame(3)))
        }
    }
    @Test fun ownActionsAndAnUnsettledInputDoNotTriggerFalseConflicts() {
        val own=task();own.remove("checkTeamChange");assertFalse(CruiseTeamChanges.checkTask(own,frame(2)))
        val pending=task().put("pending",JSONObject());assertFalse(CruiseTeamChanges.checkTask(pending,frame(2)))
        assertTrue(pending.has("checkTeamChange"))
        val unchanged=task();assertFalse(CruiseTeamChanges.checkTask(unchanged,frame(1)));assertFalse(unchanged.has("checkTeamChange"))
    }
    @Test fun anIncompleteReadBlocksTaskInputUntilTheBoundSlotIsKnown() {
        val s=task();val empty=frame(1).copy(raw=JSONObject())
        assertTrue(CruiseTeamChanges.checkTask(s,empty));assertFalse(s.has(CruiseTeamChanges.TASK))
        assertTrue(s.optBoolean("checkTeamChange"));assertEquals("recovering",s.getString("status"))
        assertFalse(CruiseTeamChanges.checkTask(s,frame(1)));assertFalse(s.has("checkTeamChange"))
        assertFalse(s.has("teamChangeWaitAt"))
    }
    @Test fun explicitSinnerOrderFollowsAcceptedGameCodeAndCanBeRestoredExactly() {
        val original=CruiseSinners.set(JSONObject().put("team_code",CruiseTestTeams.code()),listOf(1,0))
        val changed=JSONObject(original.toString())
        CruiseTeamChanges.putCode(changed,CruiseTestTeams.code(2))
        val expected=CruiseTeamChanges.known(CruiseTestTeams.code(2))!!.active.sortedBy{it.order}.map{it.sinner-1}
        assertEquals(expected,CruiseSinners.order(changed))
        CruiseTeamChanges.restoreTeam(changed,original)
        assertEquals(listOf(1,0),CruiseSinners.order(changed))
    }
}
