package com.example.limbuszhcn.automation

import java.nio.file.Files
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CruiseLibraryBackupTest {
    @get:Rule val temp=TemporaryFolder()
    private fun empty()=AutomationStore(temp.newFolder())

    @Test fun legacyDeletedPresetMarkerDoesNotLeakIntoNewBackup() {
        val draft=CruisePresetSelection.Draft(null,"winrate",CruisePlanSettings(daily=true),"gone")
        val saved=CruiseLibraryBackup.capture(empty(),draft,null)
        assertEquals(draft.copy(presetId=null),saved.draft)
    }
    private val plan=CruisePlanSettings(mirror=true,battle=false)
    private fun example(s:AutomationStore):CruiseLibraryBackup.Snapshot {
        s.syncGameTeams(JSONArray().put(CruiseTestTeams.row(2)).put(CruiseTestTeams.row(7,CruiseTestTeams.code(2))))
        val first=s.profiles().first()
        val draft=CruisePresetSelection.Draft(first.id,"damage",plan)
        s.saveTask(first.id,draft)
        val preset=CruisePresets(s).save("测试",first.id,"damage",plan,1)
        val raw=s.read("profiles.json")!!
        raw.getJSONArray("profiles").getJSONObject(0).getJSONObject("configuration")
            .put(CruiseBench.KEY,JSONArray(listOf(10701,10702))).put(CruiseTeamLabels.KEY,"我的队伍")
            .put("_gameTargetId",9).put("_pendingGameNameParts",JSONArray())
        s.write("profiles.json",raw)
        return CruiseLibraryBackup.capture(s,draft.copy(presetId=preset.id),SmartPolicy(enabled=true))
    }
    @Test fun freshStoreRestoresFullLibraryAndOnlyBindsMatchingSlots() {
        val original=empty()
        val backup=example(original)
        val data=CruiseLibraryBackup.encode(backup)
        val fresh=empty()
        val incoming=CruiseLibraryBackup.decode(fresh,CruiseLibraryBackup.read(data.inputStream()))
        fresh.replaceLibrary(incoming.library,incoming.presets){}
        assertEquals(backup.draft,incoming.draft)
        assertEquals(backup.helm,incoming.helm)
        assertEquals(2,incoming.teams)
        assertEquals(1,incoming.tasks)
        val team=fresh.profiles().first()
        assertEquals("我的队伍",team.remark)
        assertEquals(listOf(10701,10702),CruiseBench.ids(CruiseTeams.resolve(team)))
        assertEquals(CruiseTeams.attachedTask(original.profiles().first(),"winrate"),CruiseTeams.attachedTask(team,"winrate"))
        assertEquals(team.id,CruisePresets(fresh).list().single().profile)
        assertFalse(team.configuration.has("_gameFormationId"))
        assertFalse(team.configuration.has("_gameTargetId"))
        assertFalse(team.configuration.has("_pendingGameNameParts"))
        assertFalse(CruiseTeamTransfer.autoSyncAllowed(null,fresh.profiles()))
        assertEquals(team.id,CruiseTeamTransfer.pending(fresh.profiles(),team.id).single().id)
        assertFalse(CruiseLibraryBackup.matches(team,2,CruiseTestTeams.code(2)))
        assertFalse(CruiseLibraryBackup.matches(team,3,CruiseTestTeams.code()))
        assertTrue(CruiseLibraryBackup.matches(team,2,CruiseTestTeams.code()))
        fresh.syncGameTeams(JSONArray().put(CruiseTestTeams.row(2)))
        assertEquals(2,fresh.profiles().size)
        assertEquals(2,fresh.profiles().first().configuration.getInt("_gameFormationId"))
        assertFalse(CruiseTeamBinding.pending(fresh.profiles().first()))
        assertEquals(team.id,fresh.profiles().first().id)
        assertTrue(original.profiles().first().configuration.has("_gameTargetId"))
    }

    @Test fun damagedOrUnrelatedInputLeavesOriginalUntouched() {
        val store=empty()
        val snap=example(store)
        val raw=CruiseLibraryBackup.encode(snap)
        val before=store.read("profiles.json").toString()
        for(input in listOf(byteArrayOf(),"{\"schema\":1}".toByteArray(),raw.copyOf(raw.size-4),
            raw.copyOf().apply{this[lastIndex]=0})) {
            assertThrows(IllegalArgumentException::class.java){CruiseLibraryBackup.decode(store,input)}
        }
        val list=snap.library.getJSONArray("profiles")
        list.put(list.get(0))
        assertThrows(IllegalArgumentException::class.java){CruiseLibraryBackup.decode(store,CruiseLibraryBackup.encode(snap))}
        assertEquals(before,store.read("profiles.json").toString())
    }

    @Test fun aFailedSettingsCommitRollsBothCollectionsBack() {
        val store=empty()
        val original=example(store)
        val before=store.read("profiles.json").toString()
        val presets=store.read("presets.json").toString()
        assertThrows(IllegalStateException::class.java) {
            store.replaceLibrary(original.library,JSONObject().put("schema",1).put("items",JSONArray())){error("test")}
        }
        assertEquals(before,store.read("profiles.json").toString())
        assertEquals(presets,store.read("presets.json").toString())
    }

    @Test fun oneTimeExitRequiresOwnFinishedPlanAndSettledRewards() {
        fun done()=JSONObject().put("id","aa").put("hostSession","host").put("plan",plan.plan("x").json())
            .put("status","done").put("completionPid",4).put("planStep",1).put(CruiseCompletion.EXIT,true)
        for(status in listOf("waiting","running","recovering","ended","paused"))
            assertFalse(CruiseCompletion.claimExit(done().put("status",status),"host"))
        for(key in listOf("pending","planStoppedAt","stopReason","earningsStart","syncOnly","smartOnly","catalogOnly","inventoryOnly","teamSyncOnly"))
            assertFalse(key,CruiseCompletion.claimExit(done().put(key,true),"host"))
        assertFalse(CruiseCompletion.claimExit(done().put("planStep",0),"host"))
        assertFalse(CruiseCompletion.claimExit(done().put("completionPid",0),"host"))
        assertFalse(CruiseCompletion.claimExit(done(),"other"))
        assertFalse(CruiseCompletion.claimExit(done().put(CruiseCompletion.EXIT,false),"host"))
        val run=done().put("earningsStart",JSONObject()).put("earningsSettled",true)
        assertTrue(CruiseCompletion.claimExit(run,"host"))
        assertFalse(CruiseCompletion.claimExit(run,"host"))
        assertFalse(CruiseCompletion.stillExiting(run,"aa",5))
        assertFalse(CruiseCompletion.stillExiting(run,"new",4))
        assertTrue(CruiseCompletion.stillExiting(run,"aa",4))
    }

    @Test fun optionalLocalDeviceExportRestoresInEmptyDirectory() {
        val packageFile=System.getProperty("bybus.teamBackup")?:return
        val data=Files.newInputStream(java.nio.file.Path.of(packageFile)).use(CruiseLibraryBackup::read)
        val target=empty()
        val saved=CruiseLibraryBackup.decode(target,data)
        assertTrue(saved.teams>0)
        target.replaceLibrary(saved.library,saved.presets){}
        assertEquals(saved.teams,target.profiles().count(CruiseTeamBinding::real))
        assertEquals(saved.tasks,CruisePresets(target).list().size)
        assertTrue(CruiseTeamTransfer.pending(target.profiles()).isEmpty())
        val second=CruiseLibraryBackup.capture(target,saved.draft,saved.helm)
        assertEquals(saved.library.toString(),second.library.toString())
        assertEquals(saved.presets.toString(),second.presets.toString())
        assertEquals(saved.draft,CruiseLibraryBackup.decode(target,CruiseLibraryBackup.encode(second)).draft)
        println("Fresh library: teams="+saved.teams+" presets="+saved.tasks)
    }
}
