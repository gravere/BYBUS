package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class CruiseBenchTest {
    private fun team()=CruiseTestTeams.imported().data.put("_gameFormationId",0)
        .put("_gameCode",CruiseTestTeams.code()).put(CruiseBench.KEY,JSONArray(listOf(10701,10702,10703)))
    private fun inventory()=JSONObject().put("ready",true).put("complete",true)
        .put("identities",JSONArray(listOf(10701,10702))).put("session","23-game").put("sampledAt",1100)
        .put("personalityPoints",JSONArray(listOf(10701,10702,10703).mapIndexed{i,id->
            JSONObject().put("id",id).put("starlight",i+1).put("startBonus",i+1).put("rest",i+1)
        }))
    private fun frame(inv:JSONObject,code:String=CruiseTestTeams.code())=CruiseFrame(23,7,1100,1800,960,
        emptyList(),"roster",JSONObject().put("inventory",inv).put("capturedMs",1100)
            .put("formations",JSONArray().put(CruiseTestTeams.row(code=code))))
    @Test fun useOnlyOwnedSupportsAndFreezeUntilNextRun() {
        val s=JSONObject().put("teamSnapshot",team())
        val inv=inventory()
        assertTrue(CruiseBench.prepare(s,frame(inv),1100))
        val rotated=s.getJSONObject("teamSnapshot").getString("team_code")
        val before=CruiseTeamChanges.known(CruiseTestTeams.code())!!
        val after=CruiseTeamChanges.known(rotated)!!
        assertEquals(before.members.map{if(it.sinner==7)it.copy(identity=10702)else it},after.members)
        assertTrue(CruiseTeamChanges.deploymentOnly(team(),rotated))
        inv.getJSONArray("personalityPoints").getJSONObject(0).put("starlight",5)
        val reloaded=JSONObject(s.toString())
        assertTrue(CruiseBench.prepare(reloaded,frame(inv,rotated),1200))
        assertEquals(rotated,reloaded.getJSONObject("teamSnapshot").getString("team_code"))
        CruisePlanRunner.clearRound(reloaded)
        assertFalse(reloaded.has(CruiseBench.ROUND))
        assertEquals(CruiseTestTeams.code(),reloaded.getJSONObject("teamSnapshot").getString("team_code"))
        assertTrue(CruiseBench.prepare(reloaded,frame(inv,rotated),1500))
        assertEquals(CruiseTestTeams.code(),reloaded.getJSONObject("teamSnapshot").getString("team_code"))
    }
    @Test fun tiesCycleInChosenOrderButDoNotApplyUnownedOrIncompleteData() {
        val inv=inventory()
        inv.getJSONArray("personalityPoints").getJSONObject(0).put("starlight",2).put("rest",2)
        val pool=CruiseBench.ids(team())
        assertEquals(10702,CruiseBench.choose(pool,10701,inv))
        assertEquals(10701,CruiseBench.choose(pool,10702,inv))
        assertNull(CruiseBench.choose(listOf(10703),10702,inv))
        inv.remove("personalityPoints")
        assertNull(CruiseBench.choose(pool,10702,inv))
        assertEquals(10702,CruiseBench.choose(listOf(10702),10701,inv))
        val s=JSONObject().put("teamSnapshot",team())
        assertFalse(CruiseBench.prepare(s,frame(inventory().put("session","24-other")),1100))
        assertFalse(CruiseBench.prepare(s,frame(inventory().put("identities",JSONArray())),1200))
        assertEquals("paused",s.getString("status"))
        assertFalse(s.has(CruiseBench.ROUND))
    }
    @Test fun privateDisplayRefocusesOnlyTheSameEmptyCodeBoxOnceAndWaitsForUnity() {
        val state=JSONObject().put("teamSnapshot",team())
        val f=frame(inventory())
        assertTrue(CruiseBench.prepare(state,f,1100))
        val panel=JSONObject().put("type","MainUI.FormationUIPanel").put("formationId",0).put("deckCode",9)
        val popup=JSONObject().put("type","LimbusCompany.Formation.DeckCode.FormationDeckCodeUIPopup")
            .put("instance",91).put("pasting",true).put("input",13).put("code","").put("confirm",14)
        val models=JSONArray().put(panel)
        f.raw.put("privateDisplay",true).put("focused",false).put("models",models)
        fun step(at:Long)=CruiseTeamApply.next(state,f.copy(elapsed=at,controls=listOf(9,13,14).map {
            CruiseControl(it,"Formation/$it",emptyList(),120.0,250.0,if(it==13)"formation_code_input" else "")
        }),panel,at)
        assertEquals(9,step(1500)?.control?.id)
        models.put(popup)
        assertNull(step(2200))
        popup.put("code","occupied")
        assertNull(step(3900))
        popup.put("code","")
        assertEquals("plan_team_focus",step(4000)?.purpose)
        assertNull(step(5000))
        f.raw.put("teamCodeEditor",true)
        assertEquals("plan_team_input",step(5100)?.purpose)
        assertNull(step(6000))
        f.raw.put("teamCodeEditor",false)
        assertNull(step(6200))
        popup.put("code",state.getJSONObject("teamSnapshot").getString("team_code"))
        assertEquals("plan_team_confirm",step(6600)?.purpose)
    }
    @Test fun sameSupportAndShorterDeploymentDoNotOpenImportOnPartialPortraits() {
        val original=CruiseTeamChanges.known(CruiseTestTeams.code())!!
        val reduced=FormationCode.write(original.copy(members=original.members.map {
            if(it.order>1)it.copy(order=0) else it
        }))
        val state=JSONObject().put("teamSnapshot",team().put(CruiseBench.KEY,JSONArray(listOf(10701))))
        val f=frame(inventory(),reduced)
        val panel=JSONObject().put("type","MainUI.FormationUIPanel").put("formationId",0).put("deckCode",9)
        f.raw.put("models",JSONArray().put(panel))
        assertTrue(CruiseBench.prepare(state,f,1100))
        assertEquals(reduced,state.getJSONObject("teamSnapshot").getString("team_code"))
        assertNull(CruiseTeamApply.next(state,f.copy(controls=listOf(CruiseControl(9,"Deck",emptyList(),150.0,200.0))),panel,1200))
        assertFalse(state.has("verifiedGameSlot"))
    }
    @Test fun actualManualChangesStayProtected() {
        val base=CruiseTeamChanges.known(CruiseTestTeams.code())!!
        fun changed(sinner:Int,next:Int)=FormationCode.write(base.copy(members=base.members.map {
            if(it.sinner==sinner)it.copy(identity=next) else it}))
        assertFalse(CruiseTeamChanges.deploymentOnly(team(),changed(7,10704)))
        assertFalse(CruiseTeamChanges.deploymentOnly(team(),changed(1,10102)))
        val state=JSONObject().put("teamSnapshot",team())
        assertFalse(CruiseBench.prepare(state,frame(inventory(),changed(1,10102)),1100))
        assertFalse(state.has(CruiseBench.ROUND))
        val differentEgo=base.copy(members=base.members.map{if(it.sinner==7)it.copy(egos=listOf(20702,0,0,0,0)) else it})
        assertFalse(CruiseBench.variant(team(),base,differentEgo))
    }
    @Test fun rejectDuplicatesActiveSinnersAndInvalidIds() {
        for(pool in listOf(listOf(10101),listOf(10701,10701),listOf(11301),listOf(10700)))
            assertThrows(IllegalArgumentException::class.java){CruiseBench.withPool(team(),pool)}
        assertThrows(IllegalArgumentException::class.java){CruiseBench.validate(CruiseSinners.set(team(),listOf(6,0)))}
        assertFalse(CruiseBench.withPool(team(),emptyList()).has(CruiseBench.KEY))
    }
    @Test fun portableCodeRequiresReviewAndCarriesNoLocalBinding() {
        val profile=AutomationProfile("1","测试",AalcImportKind.Team,0,team(),emptyList())
        val plan=CruisePlanSettings(mirror=true)
        val json=CruiseConfigExport.build(profile,plan,"winrate",false).text
        val root=JSONObject(String(CruiseShareCode.decode(CruiseShareCode.encode(json))!!,Charsets.UTF_8))
        assertEquals(19,root.getInt("version"))
        val read=CruiseConfigExport.read(root)
        assertEquals(CruiseBench.ids(team()),CruiseBench.ids(read.data))
        assertFalse(read.data.has("_gameFormationId"))
        assertThrows(IllegalArgumentException::class.java){CruiseConfigExport.read(root.put("version",18))}
        val without=profile.copy(configuration=CruiseBench.withPool(team(),emptyList()))
        assertTrue(JSONObject(CruiseConfigExport.build(without,plan,"winrate",false).text).getInt("version")<=18)
        assertFalse(CruiseConfigExport.build(profile,plan,"winrate",true).text.contains(CruiseBench.KEY))
    }

    private val term=FormationNamePart(0,101)
    private fun nameWindow(choices:List<FormationNamePart>)=JSONObject().put("type","MainUI.FormationNameSettingsPopup")
        .put("nameParts",JSONArray()).put("maximum",2).put("close",39).put("clear",41)
        .put("choices",JSONArray(choices.mapIndexed{i,t->t.json().put("select",30+i)}))
    private fun importName(block:(AutomationStore,JSONObject)->Unit) {
        val dir=Files.createTempDirectory("bybus-import").toFile()
        try {
            val store=AutomationStore(dir)
            val data=CruiseTestTeams.imported()
            data.data.put("_bybus_name_parts",JSONArray().put(term.json()))
            val profile=store.import(data)
            store.reserve(profile.id,1,CruiseTestTeams.code(2))
            block(store,JSONObject().put("status","running"))
        } finally {dir.deleteRecursively()}
    }
    private fun tick(store:AutomationStore,state:JSONObject,now:Long,popup:JSONObject?=null,slot:Int=1):CruiseBattle.Action? {
        val models=JSONArray().put(JSONObject().put("type","MainUI.FormationUIPanel").put("battle",false).put("formationId",slot))
            .put(JSONObject().put("type","MainUI.FormationUIDeckPanel").put("rename",21))
        if(popup!=null)models.put(popup)
        val f=CruiseFrame(1,now,now,1200,800,listOf(21,30,39,41).map{CruiseControl(it,"button"+it,emptyList(),0.5,0.5)},
            "formation",JSONObject().put("models",models).put("formations",JSONArray().put(CruiseTestTeams.row(1))))
        return CruiseTeamTransfer.next(state,f,now,store.profiles(),store::reserve,store::bind)
    }
    @Test fun absentGlobalCatalogueUsesSelectedDeckChoices()=importName {store,state->
        assertEquals(21,tick(store,state,2000)?.control?.id)
        assertEquals(30,tick(store,state,3000,nameWindow(listOf(term)))?.control?.id)
        assertTrue(CruiseTeamBinding.pending(store.profiles().single()))
    }
    @Test fun rejectWrongSlotAndAmbiguousTerms()=importName {store,state->
        assertNull(FormationNameCatalog.liveChoices(nameWindow(listOf(term,term)),listOf(term)))
        assertNull(tick(store,state,2000,nameWindow(listOf(term)),2))
        assertEquals("paused",state.getString("status"))
        assertTrue(CruiseTeamBinding.pending(store.profiles().single()))
    }
    @Test fun unmatchedImportedNameNeverClearsExistingNameOrRetriesForever()=importName {store,state->
        val popup=nameWindow(emptyList())
        tick(store,state,2000)
        assertNull(tick(store,state,3000,popup))
        assertEquals(39,tick(store,state,8000,popup)?.control?.id)
        assertNull(tick(store,state,9000))
        val saved=store.profiles().single()
        assertFalse(CruiseTeamBinding.pending(saved))
        assertEquals("测试队伍",saved.remark)
        assertEquals("流血 · 烧伤",saved.name)
    }
}
