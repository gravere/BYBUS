package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

internal object CruiseTestTeams {
    fun code(variant:Int=1)=FormationCode.write(Formation("bitset-553",(1..12).map {
        FormationMember(it,10000+it*100+variant,if(it<=6)it else 0,listOf(20000+it*100+1,0,0,0,0))
    }))
    fun imported()=AalcImportResult(AalcImportKind.Team,JSONObject().put("remark_name","测试队伍")
        .put("team_code",code()).put("use_team_code",true),emptyList(),1)
    fun row(id:Int=0,code:String=code(),name:String="流血 · 烧伤")=JSONObject().put("id",id).put("code",code)
        .put("name",name).put("nameParts",JSONArray()).put("empty",false).put("current",false)
}

class Cruise184Test {
    private fun <T> store(block:(AutomationStore)->T):T {
        val dir=Files.createTempDirectory("cruise184").toFile()
        try{return block(AutomationStore(dir))}finally{dir.deleteRecursively()}
    }
    private fun catalog()=FormationNameCatalog(2," · ",listOf(FormationNameGroup(0,"罪人",listOf(
        FormationNameChoice(FormationNamePart(0,101),"李箱"),FormationNameChoice(FormationNamePart(0,102),"浮士德")))))
    private fun frame(rows:JSONArray,models:JSONArray=JSONArray(),controls:List<CruiseControl> = emptyList())=
        CruiseFrame(1,10,1000,1200,800,controls,"formation",JSONObject().put("formations",rows).put("models",models))
    @Test fun emptyLibraryAndQuickConfigurationCannotInventTeams()=store {s->
        assertTrue(s.profiles().isEmpty())
        assertThrows(IllegalArgumentException::class.java){s.import(CruiseTeams.slot(1))}
        assertTrue(s.profiles().isEmpty())
    }
    @Test fun importedFilesCannotClaimExistingSlots()=store{s->
        val raw=CruiseTestTeams.imported().data.put("_gameFormationId",0).put("_gameTargetId",1)
        val p=s.import(AalcImportResult(AalcImportKind.Configuration,JSONObject().put("teams",JSONObject().put("1",raw))
            .put("teams_active_queue",JSONArray().put("1")).put("_gameFormationId",0),emptyList(),1))
        val team=CruiseTeams.resolve(p)
        assertFalse(team.has("_gameFormationId"));assertTrue(CruiseTeamBinding.pending(p))
        assertFalse(p.configuration.getJSONObject("teams").getJSONObject("1").has("_gameTargetId"))
    }
    @Test fun clearLeavesOtherRuntimeDataAndNeedsFreshGameRead()=store{s->
        s.import(CruiseTestTeams.imported())
        s.write("formations.json",JSONObject().put("schema",1).put("formations",JSONArray().put(CruiseTestTeams.row())))
        s.write("snapshot.json",JSONObject().put("schema",1).put("formations",JSONArray().put(CruiseTestTeams.row())).put("status","observing"))
        s.write("plan.json",JSONObject().put("schema",1).put("keep",42))
        s.clearTeams();s.forgetTeams()
        assertTrue(s.profiles().isEmpty());assertNull(s.savedGameTeams())
        assertEquals(42,s.read("plan.json")!!.getInt("keep"));assertEquals("observing",s.read("snapshot.json")!!.getString("status"))
    }
    @Test fun gameSyncKeepsActualNamesAndDoesNotImportDefaultSlots():Unit=store{s->
        val rows=JSONArray().put(CruiseTestTeams.row()).put(CruiseTestTeams.row(1).put("empty",true))
        assertEquals(1,s.syncGameTeams(rows));val old=s.profiles().single()
        assertEquals("流血 · 烧伤",old.name)
        rows.getJSONObject(0).put("name","浮士德")
        s.syncGameTeams(rows)
        assertEquals(old.id,s.profiles().single().id);assertEquals("浮士德",s.profiles().single().name)
        assertThrows(IllegalArgumentException::class.java){s.update(old.id,"随便输入",old.configuration,CruisePlanSettings())}
    }
    @Test fun namesUseActualTermsAndWaitForGameAcknowledgement():Unit=store{s->
        val row=CruiseTestTeams.row();s.syncGameTeams(JSONArray().put(row));val p=s.profiles().single()
        val desired=FormationNameCatalog.json(listOf(FormationNamePart(0,101)))
        val saved=s.update(p.id,p.name,CruiseTeams.resolve(p).put("_pendingGameNameParts",desired),CruisePlanSettings(),catalog())
        assertEquals(p.name,saved.name);assertTrue(CruiseTeamBinding.pending(saved))
        assertTrue(s.bind(p.id,row).configuration.has("_pendingGameNameParts"))
        val confirmed=s.bind(p.id,JSONObject(row.toString()).put("nameParts",desired).put("name","李箱"))
        assertEquals("李箱",confirmed.name);assertFalse(CruiseTeamBinding.pending(confirmed))
        assertThrows(IllegalArgumentException::class.java){catalog().validate(listOf(FormationNamePart(0,999)))}
        assertThrows(IllegalArgumentException::class.java){catalog().validate(listOf(FormationNamePart(0,101),FormationNamePart(0,101)))}
    }
    @Test fun freeSlotsExcludeCurrentConfiguredAndReserved() {
        val rows=JSONArray().put(CruiseTestTeams.row(0).put("empty",true).put("current",true))
            .put(CruiseTestTeams.row(1)).put(CruiseTestTeams.row(2).put("empty",true)).put(CruiseTestTeams.row(3).put("empty",true))
        assertEquals(3,CruiseTeamBinding.freeSlot(rows,setOf(2))!!.getInt("id"))
        assertNull(CruiseTeamBinding.freeSlot(rows,setOf(2,3)))
    }
    @Test fun actualCurrentGameTeamIsKeptEvenWhenItUsesStarterIdentities()=store{s->
        assertEquals(1,s.syncGameTeams(JSONArray().put(CruiseTestTeams.row().put("empty",true).put("current",true))))
        assertEquals(0,s.profiles().single().configuration.getInt("_gameFormationId"))
    }
    @Test fun importNeverOverwritesAnOccupiedSlotAndReservationSurvivesRestart()=store{s->
        val p=s.import(CruiseTestTeams.imported());val state=JSONObject().put("status","running")
        val existing=CruiseTestTeams.row(0,CruiseTestTeams.code(3)).put("current",true)
        val empty=CruiseTestTeams.row(1,CruiseTestTeams.code(2),"").put("empty",true)
        val rows=JSONArray().put(existing).put(empty)
        CruiseTeamTransfer.next(state,frame(rows),2000,s.profiles(),s::reserve,s::bind)
        assertEquals(1,s.profiles().single().configuration.getInt("_gameTargetId"))
        val restarted=JSONObject().put("status","running")
        empty.put("nameParts",FormationNameCatalog.json(listOf(FormationNamePart(0,101))))
        assertNull(CruiseTeamTransfer.next(restarted,frame(rows),3000,s.profiles(),s::reserve,s::bind))
        assertEquals("paused",restarted.getString("status"));assertTrue(restarted.getString("label").contains("未覆盖"))
        assertTrue(CruiseTeamBinding.pending(s.profiles().single()))
    }
    @Test fun fullLibraryPausesWithoutAnyWrite()=store{s->
        s.import(CruiseTestTeams.imported());val state=JSONObject().put("status","running")
        var wrote=false
        assertNull(CruiseTeamTransfer.next(state,frame(JSONArray().put(CruiseTestTeams.row())),2000,s.profiles(),{_,_,_->wrote=true},{_,_->error("must not bind")}))
        assertFalse(wrote);assertEquals("paused",state.getString("status"))
    }
    @Test fun bindingAnImportedCodeIsIdempotent()=store{s->
        val p=s.import(CruiseTestTeams.imported());s.reserve(p.id,1,CruiseTestTeams.code(2))
        val row=CruiseTestTeams.row(1)
        val models=JSONArray().put(JSONObject().put("type","MainUI.FormationUIPanel").put("battle",false))
            .put(JSONObject().put("type","MainUI.FormationUIDeckToggle").put("formationId",1).put("selected",true))
        val state=JSONObject().put("status","running")
        assertNull(CruiseTeamTransfer.next(state,frame(JSONArray().put(row),models),2000,s.profiles(),s::reserve,s::bind))
        assertFalse(CruiseTeamBinding.pending(s.profiles().single()));assertEquals(1,s.profiles().size)
        assertNull(CruiseTeamTransfer.next(state,frame(JSONArray().put(row),models),3000,s.profiles(),s::reserve,s::bind))
    }
}
