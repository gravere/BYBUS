package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class CruiseTeamTaskTest {
    @Test fun ordinaryTeamCanSaveLoadAndReplaceAnotherTeamsTaskWithoutTransferringRosterOrEgo() {
        val dir=Files.createTempDirectory("teamTasks").toFile()
        try {
            val store=AutomationStore(dir)
            val first=store.import(CruiseTestTeams.imported())
            val second=store.import(CruiseTestTeams.imported(),forceNew=true)
            assertNull(CruiseTeams.attachedTask(second,"winrate"))
            val plan=CruisePlanSettings(mirror=true,mirrorRuns=4,saveRewards=false,
                battleOptions=CruiseBattleOptions(egoRules=listOf(CruiseEgoRule(10101,20107))))
            val draft=CruisePresetSelection.Draft(first.id,"damage",plan)
            store.saveTask(second.id,draft)
            val saved=store.profiles().single{it.id==second.id}
            val task=requireNotNull(CruiseTeams.attachedTask(saved,"winrate"))
            assertEquals(4,task.plan.mirrorRuns)
            assertEquals("damage",task.policy)
            assertEquals(second.id,task.profile)
            assertTrue(task.plan.battleOptions.egoRules.isEmpty())
            assertEquals(CruiseTeams.displayCode(second.configuration),CruiseTeams.displayCode(saved.configuration))
            assertEquals(1,CruisePresetSelection.withTeam(draft.copy(plan=plan.copy(mirrorRuns=1)),saved).plan.mirrorRuns)
            assertFalse(CruiseTeams.hasTask(store.profiles().single{it.id==first.id}))
            store.saveTask(first.id,draft)
            assertEquals(draft,CruiseTeams.attachedTask(store.profiles().single{it.id==first.id},"winrate"))
            store.saveTask(second.id,draft.copy(plan=plan.copy(mirrorRuns=2)))
            assertEquals(2,CruiseTeams.attachedTask(store.profiles().single{it.id==second.id},"winrate")!!.plan.mirrorRuns)
        } finally {dir.deleteRecursively()}
    }

    @Test fun selectedTeamSuppliesRulesWhileCrossTeamTaskCopyKeepsTheTargetStrategy() {
        val dir = Files.createTempDirectory("teamHelm").toFile()
        try {
            val store = AutomationStore(dir)
            val from = store.import(CruiseTestTeams.imported())
            val to = store.import(CruiseTestTeams.imported(), forceNew = true)
            fun draft(id: String, n: Int) = CruisePresetSelection.Draft(id, "winrate",
                CruisePlanSettings(mirror = true, mirrorRuns = n, saveRewards = false,
                    battleOptions = CruiseBattleOptions(smart = SmartPolicy(true, listOf(SmartRule(slot = n))))))
            val a = draft(from.id, 2)
            val b = draft(to.id, 3)
            val saved = store.saveTask(to.id, b)
            assertEquals(b.plan.battleOptions.smart, CruisePresetSelection.withTeam(a, saved).plan.battleOptions.smart)
            val copied = store.saveTask(to.id, a)
            val result = CruiseTeams.attachedTask(copied, "winrate")!!
            assertEquals(2, result.plan.mirrorRuns)
            assertEquals(b.plan.battleOptions.smart, result.plan.battleOptions.smart)
        } finally { dir.deleteRecursively() }
    }

    @Test fun reusingAFormationOffersTheIncomingTaskWithoutReplacingEitherSavedOrActiveTask() {
        val dir=Files.createTempDirectory("shareOffer").toFile()
        try {
            val store=AutomationStore(dir)
            val original=CruiseTestTeams.imported()
            val team=store.import(original)
            val active=CruisePresetSelection.Draft(team.id,"winrate",CruisePlanSettings(mirror=true))
            store.saveTask(team.id,active)
            val plan=active.plan.copy(saveRewards=false,mirrorRuns=3)
            val code=CruiseShareCode.encode(CruiseConfigExport.build(team,plan,"damage",false).text)
            val decoded=AalcImport(JSONObject()).read(code.toByteArray())
            val reused=store.import(decoded)
            assertEquals(team.id,reused.id)
            val offer=requireNotNull(CruiseTeams.importOffer(reused,decoded))
            assertEquals(3,offer.plan.mirrorRuns)
            assertEquals("damage",offer.policy)
            assertEquals(active,CruiseTeams.attachedTask(store.profiles().single(),"damage"))
            assertNull(CruiseTeams.importOffer(reused,original))
            assertEquals(1,active.plan.mirrorRuns)
            val fresh=store.import(decoded,forceNew=true)
            assertEquals(offer.copy(profile=fresh.id),CruiseTeams.attachedTask(fresh,"winrate"))
        } finally {dir.deleteRecursively()}
    }

    @Test fun portraitIndexHasTheSameUnknownAndDuplicateSemanticsAsDirectLookup() {
        val row=JSONObject().put("id",10101).put("level",65).put("sync",4)
        val rows=JSONArray().put(row)
        val data=JSONObject().put("ready",true).put("complete",true).put("identities",JSONArray().put(10101)).put("identityTraining",rows)
        assertEquals(CruiseInventory.training(data,10101),CruiseInventory.portraits(data).training[10101])
        rows.put(row)
        assertTrue(CruiseInventory.portraits(data).training.isEmpty())
        assertNull(CruiseInventory.portraits(data.put("complete",false)).owned)
    }
}
