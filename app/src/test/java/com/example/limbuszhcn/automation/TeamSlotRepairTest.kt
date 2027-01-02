package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class TeamSlotRepairTest {
    private fun checkStore(block:(AutomationStore)->Unit) {
        val dir=Files.createTempDirectory("team-slot-test").toFile()
        try { block(AutomationStore(dir)) } finally { dir.deleteRecursively() }
    }
    private val stock=CruiseTestTeams.code()
    private val wanted=CruiseTestTeams.code(3)
    private val terms get()=FormationNameCatalog.json(listOf(FormationNamePart(0,101)))
    private fun draft(store:AutomationStore)=store.importDiscovered(CruiseTestTeams.imported().apply{
        data.put("team_code",wanted).put("_bybus_name_parts",terms)
    }).first
    private fun start()=JSONObject().put("status","running").put("startedAt",1000)
    private fun empty()=CruiseTestTeams.row(10,stock,"编队 #11").put("defaultCode",stock)
        .put("empty",true).put("namesReady",true)
    private fun popup()=JSONObject().put("type","MainUI.FormationNameSettingsPopup")
        .put("instance",24).put("maximum",10).put("confirm",41).put("close",39)
        .put("nameParts",JSONObject.NULL).put("choices",JSONArray().put(
            terms.getJSONObject(0).put("select",30).put("selected",true)))
    private fun frame(row:JSONObject,at:Long,popup:JSONObject?=null):CruiseFrame {
        val models=JSONArray().put(JSONObject().put("type","MainUI.FormationUIPanel")
            .put("battle",false).put("formationId",10))
            .put(JSONObject().put("type","MainUI.FormationUIDeckPanel").put("rename",21))
        if(popup!=null)models.put(popup)
        return CruiseFrame(9,at,at,1200,720,listOf(21,30,39,41).map{
            CruiseControl(it,"button"+it,emptyList(),0.5,0.5)
        },"formation",JSONObject().put("models",models).put("formationsAt",at).put("formations",JSONArray().put(row)))
    }
    private fun tick(store:AutomationStore,s:JSONObject,id:String,row:JSONObject,at:Long,popup:JSONObject?=null)=
        CruiseTeamTransfer.next(s,frame(row,at,popup),at,store.transferProfiles(JSONArray().put(row)),store::reserve,store::bind,id,store::releaseAndReserve)

    @Test fun unreadablePopupKeepsImportedTitleAndDoesNotWaitForRemark()=checkStore { store->
        val p=draft(store)
        store.reserve(p.id,10,stock)
        val s=start()
        val row=CruiseTestTeams.row(10,wanted,"编队 #11")
        assertEquals(21,tick(store,s,p.id,row,1100)?.control?.id)
        val pop=popup()
        assertNull(tick(store,s,p.id,row,2100,pop))
        assertEquals(39,tick(store,s,p.id,row,6400,pop)?.control?.id)
        assertNull(tick(store,s,p.id,row,6900,pop))
        assertNull(tick(store,s,p.id,row,7100))
        val saved=store.profiles().single()
        assertEquals(p.name,saved.remark)
        assertFalse(CruiseTeamBinding.pending(saved))
        assertEquals(10,saved.configuration.getInt("_gameFormationId"))
        assertFalse(s.has("teamTransfer"))
    }

    @Test fun consentToReuseNeverRenamesExistingTeam()=checkStore { store->
        val p=draft(store)
        val row=CruiseTestTeams.row(10,wanted,"游戏原队").put("nameParts",
            FormationNameCatalog.json(listOf(FormationNamePart(0,102))))
        val s=start()
        tick(store,s,p.id,row,1200)
        CruiseTeamDuplicates.choose(s,p.id,10)
        assertNull(tick(store,s,p.id,row,4700))
        val saved=store.profiles().single()
        assertFalse(CruiseTeamBinding.pending(saved))
        assertEquals("游戏原队",saved.name)
        assertEquals(p.name,saved.remark)
    }

    @Test fun soleReservedDefaultOffersReleaseWithoutDeletingEitherTeam()=checkStore { store->
        val old=store.import(CruiseTestTeams.imported())
        store.bind(old.id,CruiseTestTeams.row(10,stock))
        store.updateRemark(old.id,"原本机队伍")
        val p=draft(store)
        val s=start()
        tick(store,s,p.id,empty(),1200)
        assertEquals("release",s.optJSONObject("teamDuplicate")?.optString("conflict"))
        assertEquals(2,store.profiles().size)
        assertTrue(store.profiles().first().configuration.has("_gameFormationId"))
    }

    @Test fun fullGameCanReuseTeamWithExplicitAndImplicitBaseEgos()=checkStore { store->
        val p=draft(store)
        val target=CruiseTeamChanges.known(wanted)!!
        val row=CruiseTestTeams.row(10,FormationCode.write(target.copy(members=target.members.map{
            it.copy(egos=List(5){0})
        }))).put("equippedIds",JSONArray(target.members.map{it.identity})).put("rosterCheck","confirmed")
        val s=start()
        tick(store,s,p.id,row,1200)
        assertEquals(1,s.optJSONObject("teamDuplicate")?.optJSONArray("matches")?.length())
        assertFalse(store.profiles().single().configuration.has("_gameTargetId"))
    }

    @Test fun approvedReleaseRequiresANewReadAndKeepsOriginalTask()=checkStore {store->
        val old=store.import(CruiseTestTeams.imported())
        store.bind(old.id,CruiseTestTeams.row(10,stock))
        store.updateRemark(old.id,"原本机队伍")
        val p=draft(store)
        val s=start()
        tick(store,s,p.id,empty(),1300)
        CruiseTeamDuplicates.choose(s,p.id,null)
        tick(store,s,p.id,empty(),1300)
        assertTrue(store.profiles().first().configuration.has("_gameFormationId"))
        tick(store,s,p.id,empty(),4200)
        val saved=store.profiles()
        assertEquals(2,saved.size)
        assertEquals(old.id,saved.first().id)
        assertEquals(stock,CruiseTeams.gameCode(saved.first()))
        assertEquals("原本机队伍",saved.first().remark)
        assertFalse(saved.first().configuration.has("_gameFormationId"))
        assertEquals(10,saved.last().configuration.getInt("_gameTargetId"))
        assertNull(CruiseTeamTransfer.launchRename(null,saved))
    }
    @Test fun unrelatedLaunchAndOldWarningNeverBlockNormalPlay()=checkStore { store->
        val p=draft(store)
        assertNull(CruiseTeamTransfer.launchRename(null,store.profiles()))
        val state=start().put("id","team").put("status","paused").put("teamSyncOnly",true).put("prepareTeams",true)
            .put("label","空编队栏已被本机队伍占用，请先同步编队或解除原绑定")
            .put("teamTransfer",JSONObject().put("profile",p.id))
        val scoped=JSONObject(state.toString()).put("profileId",p.id)
        CruiseRecovery.restoreSession(scoped,"next")
        assertEquals("paused",scoped.optString("status"))
        CruiseRecovery.restoreSession(state,"next")
        assertFalse(CruiseRecovery.unfinished(state))
        assertTrue(CruiseTeamBinding.pending(store.profiles().single()))
    }
    @Test fun ownerOrGameEditInvalidatesRelease() {
        for(local in listOf(true,false))checkStore {store->
            val old=store.import(CruiseTestTeams.imported())
            store.reserve(old.id,10,stock)
            val p=draft(store)
            val s=start()
            tick(store,s,p.id,empty(),1200)
            CruiseTeamDuplicates.choose(s,p.id,null)
            if(local)store.updateRemark(old.id,"changed")
            tick(store,s,p.id,if(local)empty() else CruiseTestTeams.row(10,CruiseTestTeams.code(2)),4700)
            assertEquals(10,store.profiles().first().configuration.getInt("_gameTargetId"))
            assertFalse(store.profiles().last().configuration.has("_gameTargetId"))
        }
    }
    @Test fun onlyConfirmTheOneToggleWeJustSelected()=checkStore {store->
        val p=draft(store)
        store.reserve(p.id,10,stock)
        val s=start()
        val row=CruiseTestTeams.row(10,wanted,"编队 #11")
        tick(store,s,p.id,row,1100)
        val first=popup().put("nameParts",JSONArray())
        first.getJSONArray("choices").getJSONObject(0).put("selected",false)
        assertEquals(30,tick(store,s,p.id,row,2100,first)?.control?.id)
        val two=popup()
        two.getJSONArray("choices").put(JSONObject().put("k",1).put("v",2).put("select",12).put("selected",true))
        assertFalse(FormationNameCatalog.singleSelection(two,FormationNameCatalog.parts(terms),30))
        assertEquals(41,tick(store,s,p.id,row,3300,popup())?.control?.id)
        assertNull(tick(store,s,p.id,row.put("nameParts",terms),4700))
        assertFalse(CruiseTeamBinding.pending(store.profiles().single()))
    }
}
