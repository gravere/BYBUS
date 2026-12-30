package com.example.limbuszhcn.automation

import java.nio.file.Files
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TeamTransferReadbackTest {
    private fun sandbox(run:(AutomationStore)->Unit) {
        val dir=Files.createTempDirectory("team-readback").toFile()
        try{run(AutomationStore(dir))}finally{dir.deleteRecursively()}
    }
    private val team=CruiseTestTeams.code()
    private val original=(FormationCode.read(team) as FormationRead.Known).formation
    private val blank=FormationCode.write(original.copy(members=original.members.map {
        it.copy(identity=0,egos=List(5){0})
    }))
    private val names get()=FormationNameCatalog.json(listOf(FormationNamePart(0,101)))
    private fun stock(index:Int)=CruiseTestTeams.row(index,team,"编队 #"+(index+1))
        .put("defaultCode",blank).put("namesReady",true)
    private fun frame(rows:JSONArray,sampled:Long=1000,gen:Long=1,selected:Int=-1):CruiseFrame {
        val models=JSONArray()
        if(selected>=0) models.put(JSONObject().put("type","MainUI.FormationUIPanel")
            .put("battle",false).put("formationId",selected))
        return CruiseFrame(9,gen,1000,1340,630,emptyList(),"formation",
            JSONObject().put("formations",rows).put("formationsAt",sampled).put("models",models))
    }
    private fun incoming(store:AutomationStore, portable:Boolean=false)=store.import(
        CruiseTestTeams.imported().apply {
            data.put("team_code",CruiseTestTeams.code(3))
            if(portable)data.put("_bybus_name_parts",names)
        })
    private fun start()=JSONObject().put("status","running").put("startedAt",1000)
    private fun tick(state:JSONObject,store:AutomationStore,f:CruiseFrame,now:Long=1000) =
        CruiseTeamTransfer.next(state,f,now,store.profiles(),store::reserve,store::bind)

    private fun ownedExcept(vararg missing:Int,session:String="9-1"):JSONObject {
        val ids=(1..12).flatMap{listOf(10001+100*it,10003+100*it)}.filter{it !in missing}
        return JSONObject().put("ready",true).put("complete",true).put("session",session)
            .put("identities",JSONArray(ids)).put("egos",JSONArray((1..12).map{20001+it*100}))
    }

    @Test fun missingOwnedMemberRequiresChoiceAndPreservesRequestedTemplate()=sandbox { store->
        val profile=incoming(store)
        val rows=JSONArray().put(stock(3))
        val task=start().put("profileId",profile.id).put("teamSnapshot",CruiseTeams.resolve(profile))
        val own=ownedExcept(10103)
        fun observed(now:Long)=frame(rows,now,now,3).apply{raw.put("inventory",own)}
        assertNull(tick(task,store,observed(1000)))
        val q=task.getJSONObject("teamDuplicate")
        assertEquals("substitute",q.getString("conflict"))
        assertTrue(q.getString("detail").contains("李箱"))
        assertEquals(1,q.getInt("identityCount"))
        assertFalse(task.has("transferTeamSnapshot"))
        assertEquals("paused",task.getString("status"))
        assertThrows(IllegalArgumentException::class.java){CruiseTeamDuplicates.choose(task,profile.id,3)}
        CruiseTeamDuplicates.choose(task,profile.id,null)
        task.put("status","running")
        val expected=task.getJSONObject("teamTransfer").getJSONObject("teamSnapshot")
        val fallback=CruiseTeamChanges.known(expected.getString("team_code"))!!
        assertEquals(10101,fallback.members.first().identity)
        assertEquals(1,fallback.members.first().order)
        assertEquals(10203,fallback.members[1].identity)
        val code=CruiseTestTeams.code(3)
        assertEquals(code,expected.getString("_requestedCode"))
        val implicit=fallback.copy(members=fallback.members.map{
            it.copy(identity=if(it.sinner==1)0 else it.identity,egos=List(5){0})
        })
        val row=CruiseTestTeams.row(3,FormationCode.write(implicit))
            .put("rosterCheck","confirmed").put("equippedIds",JSONArray(fallback.members.map{it.identity}))
        rows.put(0,row)
        assertNull(tick(task,store,observed(2000),2000))
        val bound=store.profiles().single()
        assertFalse(CruiseTeamBinding.pending(bound))
        assertEquals(3,bound.configuration.getInt("_gameFormationId"))
        assertEquals(code,CruiseTeams.resolve(bound).getString("team_code"))
        assertFalse(task.has("teamTransfer"))
        assertFalse(task.has("teamDuplicate"))
    }

    @Test fun consentCannotOverrideOccupiedSlotOrAnotherSessionsInventory() {
        for (change in listOf("slot","session","members","unknown","empty","no-egos"))sandbox { store->
            val profile=incoming(store)
            val rows=JSONArray().put(stock(3))
            val task=start()
            fun observed(now:Long,own:JSONObject)=frame(rows,now,now,3).apply{raw.put("inventory",own)}
            val stock=ownedExcept(10103)
            tick(task,store,observed(1000,stock),1000)
            val old=task.getJSONObject("teamDuplicate").getString("request")
            CruiseTeamDuplicates.choose(task,profile.id,null)
            task.put("status","running")
            val next=when(change){
                "slot"->{rows.put(0,CruiseTestTeams.row(3,CruiseTestTeams.code(2)));stock}
                "session"->ownedExcept(10103,session="9-2")
                "members"->ownedExcept(10203)
                "empty"->ownedExcept().put("identities",JSONArray())
                "no-egos"->ownedExcept().apply { remove("egos") }
                else->JSONObject().put("ready",false)
            }
            assertNull(tick(task,store,observed(2100,next),2100))
            if(change in listOf("unknown","empty","no-egos"))assertFalse(task.has("transferTeamSnapshot"))
            else {
                val q=task.getJSONObject("teamDuplicate")
                assertNotEquals(old,q.getString("request"))
                assertEquals(if(change=="slot")"taken" else "substitute",q.getString("conflict"))
            }
            assertTrue(CruiseTeamBinding.pending(store.profiles().single()))
            assertFalse(task.has("appliedTeamCode"))
        }
    }

    @Test fun equipmentOnlyIsLabelledAsSuchAndUnknownInventoryCannotProveAbsence() {
        val f=original.copy(members=original.members.map {
            if(it.sinner==2)it.copy(egos=listOf(20201,20203,0,0,0)) else it
        })
        val source=JSONObject().put("team_code",FormationCode.write(f))
        val rows=JSONArray().put(stock(3))
        val real=CruiseInventory.execution(source,ownedExcept(),rows)
        val changes=CruiseTeamSubstitution.changes(real)!!
        assertTrue(changes.sinners.isEmpty())
        assertEquals(1,changes.egos)
        assertFalse(changes.detail.contains("初始人格"))
        assertNull(CruiseTeamSubstitution.changes(CruiseInventory.execution(source,null,rows)))
        val empty=ownedExcept().put("identities",JSONArray())
        assertTrue(CruiseInventory.missing(source,empty).isEmpty())
        assertNull(CruiseTeamSubstitution.changes(CruiseInventory.execution(source,empty,rows)))
        assertThrows(IllegalArgumentException::class.java) {
            CruiseInventory.execution(source,ownedExcept(10101),rows)
        }
    }

    @Test fun delayedFormationAfterConfirmedImportRequiresTwoIndependentDisagreements() {
        for (fix in listOf(true,false))sandbox{store->
            val profile=incoming(store)
            store.reserve(profile.id,3,team)
            val rows=JSONArray().put(CruiseTestTeams.row(3,CruiseTestTeams.code(2)))
            val desired=CruiseTestTeams.code(3)
            val wall=1_798_626_650_000L
            val task=start().put("appliedTeamCode",desired)
                .put("teamApplyWait",JSONObject().put("phase","confirm").put("at",1200).put("rosterAt",wall+1200).put("generation",9))
                .put("lastInput",JSONObject().put("pid",9).put("at",1300).put("delivered",true)
                    .put("purpose","plan_team_confirm"))
            // A different observer generation does not make the cached formation new.
            for ((n,sample) in listOf(1200L,2470L,2470L).withIndex()){
                assertNull(tick(task,store,frame(rows,wall+sample,10L+n).apply { raw.put("capturedElapsed",4500L+n*100) },4800L+n*100))
                assertFalse(task.has("teamDuplicate"))
                assertEquals(desired,task.optString("appliedTeamCode"))
            }
            if(fix)rows.getJSONObject(0).put("code",desired)
            assertNull(tick(task,store,frame(rows,wall+6100,14).apply { raw.put("capturedElapsed",6100) },6150))
            if(fix){
                assertFalse(task.has("teamTransfer"))
                assertEquals(3,store.profiles().single().configuration.getInt("_gameFormationId"))
            }else{
                val q=task.getJSONObject("teamDuplicate")
                assertEquals("taken",q.getString("conflict"))
                assertTrue(q.getString("detail").contains("人格"))
                assertTrue(CruiseTeamBinding.pending(store.profiles().single()))
            }
        }
    }

    @Test fun fortySlotsThirtyDefaultMatchTheTemplateEvenWithExplicitStarters()=sandbox{store->
        val data=JSONArray((0..39).map { if(it<10)CruiseTestTeams.row(it,CruiseTestTeams.code(2))
            else stock(it) })
        val id=incoming(store).id
        val state=start()
        tick(state,store,frame(data))
        assertEquals("running",state.getString("status"))
        assertEquals(10,store.profiles().single{it.id==id}.configuration.getInt("_gameTargetId"))
        assertEquals(team,state.getJSONObject("teamTransfer").getString("beforeCode"))
    }

    @Test fun uncertainOrChangedSlotsCannotBeClaimedEvenIfEveryOtherSlotIsFull(){
        val order=FormationCode.write(original.copy(members=original.members.map{it.copy(order=0)}))
        val ego=FormationCode.write(original.copy(members=original.members.map{
            it.copy(egos=listOf(it.egos.first(),20002+100*it.sinner,0,0,0))
        }))
        listOf(stock(0).put("current",true),stock(1).put("nameParts",names),
            stock(2).put("nameParts",JSONObject.NULL),stock(3).put("code",order),
            stock(4).put("rosterCheck","conflict"),stock(5).put("code",ego),
            stock(6).put("name","我的初始队"),stock(7).put("code",CruiseTestTeams.code(2)),
            stock(8).put("empty",true).put("code","bad"),stock(9).apply{remove("defaultCode")}
        ).forEach{assertFalse("slot "+it.getInt("id"),CruiseTeamBinding.writableDefault(it))}
    }

    @Test fun missingNameAfterPasteCanUseLocalLabelOnlyAfterNewCompleteSample()=sandbox{store->
        val id=incoming(store,true).id
        val s=start()
        val data=JSONArray().put(stock(1))
        tick(s,store,frame(data))
        data.put(0,CruiseTestTeams.row(1,CruiseTestTeams.code(3),"").put("nameParts",JSONObject.NULL))
        tick(s,store,frame(data,3100,2,1),3200)
        tick(s,store,frame(data,3100,3,1),7000)
        assertTrue(CruiseTeamBinding.pending(store.profiles().single()))
        val short=frame(data,7200,4,1);short.raw.put("truncated",true)
        tick(s,store,short,7300)
        assertTrue(CruiseTeamBinding.pending(store.profiles().single()))
        assertNull(tick(s,store,frame(data,9800,5,1),9900))
        val p=store.profiles().single()
        assertEquals(id,p.id)
        assertEquals(1,p.configuration.getInt("_gameFormationId"))
        assertFalse(CruiseTeamBinding.pending(p))
        assertTrue(p.remark.isNotBlank())
        assertTrue(s.getBoolean("keptImportedName"))
        assertFalse(s.has("teamTransfer"))
    }

    @Test fun localAndImportedDraftBothRereadAnIncompleteBlankBeforeReportingFull() {
        for(local in listOf(true,false))sandbox { store ->
            val profile=if(local)store.createTeam(
                CruiseTestTeams.imported().data.put("team_code",CruiseTestTeams.code(3)),CruisePlanSettings(mirror=true))
                else incoming(store)
            val s=start()
            val rows=JSONArray((0..39).map{if(it==4)noFactory(4).put("nameParts",JSONObject.NULL)
                else CruiseTestTeams.row(it,CruiseTestTeams.code(2)).put("current",it==3)})
            tick(s,store,frame(rows,1000,1,3))
            assertEquals("running",s.getString("status"))
            assertFalse(s.has("teamDuplicate"))
            assertFalse(store.profiles().first().configuration.has("_gameTargetId"))
            rows.put(4,noFactory(4))
            tick(s,store,frame(rows,3000,2,3),3010)
            tick(s,store,frame(rows,5300,3,3),5320)
            assertEquals(4,store.profiles().single{it.id==profile.id}.configuration.getInt("_gameTargetId"))
        }
    }

    @Test fun staleDuplicateAndPartialCataloguesDoNotReserveSlots()=sandbox{store->
        incoming(store)
        val rows=JSONArray().put(stock(4))
        val state=start()
        tick(state,store,frame(rows,991))
        tick(state,store,frame(rows,2000,2).also{it.raw.put("truncated",true)},2001)
        tick(state,store,frame(JSONArray().put(stock(4)).put(stock(4)),2002,3),2004)
        assertFalse(store.profiles().single().configuration.has("_gameTargetId"))
    }

    @Test fun beforePasteMissingNameOrNewRenameNeverMeansOverwrite()=sandbox{store->
        val p=incoming(store,true)
        store.reserve(p.id,1,team)
        val state=start()
        val row=stock(1).put("nameParts",JSONObject.NULL)
        assertNull(tick(state,store,frame(JSONArray().put(row),3000,1,1),3000))
        assertNull(tick(state,store,frame(JSONArray().put(row),9000,2,1),9000))
        assertEquals("running",state.getString("status"))
        assertTrue(CruiseTeamBinding.pending(store.profiles().single()))
        row.put("nameParts",names)
        assertNull(tick(state,store,frame(JSONArray().put(row),9500,3,1),9500))
        assertEquals("paused",state.getString("status"))
    }

    @Test fun onlyUnreferencedAutoCopiesStopReservingDefaultSlots()=sandbox{store->
        val data=JSONArray((0..3).map {stock(it).put("current",true)})
        assertEquals(4,store.syncGameTeams(data))
        val doc=store.read("profiles.json")!!
        val profiles=doc.getJSONArray("profiles")
        profiles.getJSONObject(1).getJSONObject("configuration").put("_bybusRemark","保留")
        store.write("profiles.json",doc)
        store.write("plan.json",JSONObject().put("schema",1).put("team",profiles.getJSONObject(0).getString("id")))
        val incoming=incoming(store)
        for(i in 0..2)data.getJSONObject(i).put("current",false)
        val retained=store.transferProfiles(data)
        assertEquals(listOf(0,1,3),retained.mapNotNull{it.configuration.optInt("_gameFormationId",-1).takeIf{v->v>=0}})
        assertTrue(store.read("unused-defaults.json")!=null)
        tick(start(),store,frame(data))
        assertEquals(2,store.profiles().first{it.id==incoming.id}.configuration.getInt("_gameTargetId"))
    }

    private fun noFactory(slot:Int)=CruiseTestTeams.row(slot,
        FormationCode.write(original.copy(members=original.members.map{it.copy(order=0)})),
        "编队 #"+(slot+1)).put("namesReady",true).put("equippedIds",JSONArray(original.members.map{it.identity}))
        .put("rosterCheck","confirmed")

    // GitHub #178: the catalogue counted 36 unused rows and four remaining
    // rows. The screenshot shows slot 4 selected and the first 3 named.
    @Test fun threeNamedTeamsAndASelectedStockTeamDoNotHideTheNext36Slots()=sandbox { store ->
        val rows=JSONArray((0..39).map { i ->
            if(i<3)CruiseTestTeams.row(i,CruiseTestTeams.code(2)).put("nameParts",names)
                .put("namesReady",true).put("equippedIds",JSONArray((1..12).map{10002+100*it}))
            else noFactory(i).put("current",i==3)
        })
        assertEquals(36,SmartPlanner.rows(rows).count(CruiseTeamBinding::unused))
        store.syncGameTeams(rows)
        val bound=store.profiles().map { it.configuration.getInt("_gameFormationId") }
        assertTrue(bound.all{it in 0..3})
        assertTrue(bound.containsAll(listOf(0,1,2)))
        val profile=incoming(store)
        val s=start()
        fun observe(at:Long,g:Long)=CruiseTeamTransfer.next(s,frame(rows,at,g,3),at+20,
            store.transferProfiles(rows),store::reserve,store::bind,profile.id)
        observe(1000,1)
        assertFalse(store.profiles().single{it.id==profile.id}.configuration.has("_gameTargetId"))
        observe(3510,2)
        assertEquals(4,store.profiles().single{it.id==profile.id}.configuration.getInt("_gameTargetId"))
        assertEquals("running",s.getString("status"))
        val roster=s.getJSONArray(CruiseDecisionTrail.KEY).getJSONObject(0)
        assertEquals(36,roster.getJSONArray("available").length())
        assertEquals(5,roster.getInt("slot"))
    }

    @Test fun aVerifiedBlankRosterWithoutAFactoryRequiresTwoRealCatalogueReads()=sandbox{store->
        val sample=JSONArray((0..39).map{
            if(it<19)CruiseTestTeams.row(it,CruiseTestTeams.code(2)).put("current",it==4) else noFactory(it)})
        val profile=incoming(store)
        val state=start()
        tick(state,store,frame(sample,1100,1),1120)
        assertFalse(store.profiles().single().configuration.has("_gameTargetId"))
        repeat(3){tick(state,store,frame(sample,1100,it+2L),1200L+it*500)}
        assertFalse(store.profiles().single().configuration.has("_gameTargetId"))
        tick(state,store,frame(sample,4000,6),4020)
        assertEquals(19,store.profiles().single{it.id==profile.id}.configuration.getInt("_gameTargetId"))
        assertEquals("running",state.getString("status"))
        sample.getJSONObject(4).put("current",false)
        sample.getJSONObject(19).put("current",true)
        assertTrue(CruiseTeamBinding.stockWithoutTemplate(sample.getJSONObject(19),true))
        assertFalse(CruiseTeamBinding.writableDefault(sample.getJSONObject(19)))
    }

    @Test fun stockInferenceNeverApprovesCustomEquipmentLabelsOrdersOrPartialReads(){
        val row=noFactory(22)
        assertTrue(CruiseTeamBinding.writableDefault(row))
        for(k in listOf("namesReady","name","nameParts","equippedIds","current","rosterCheck")){
            val unknown=JSONObject(row.toString())
            unknown.remove(k)
            assertFalse(k,CruiseTeamBinding.writableDefault(unknown))
        }
        val changed=noFactory(23)
        changed.getJSONArray("equippedIds").put(8,10916)
        assertFalse(CruiseTeamBinding.writableDefault(changed))
        assertFalse(CruiseTeamBinding.writableDefault(noFactory(24).put("code",team)))
        assertFalse(CruiseTeamBinding.writableDefault(noFactory(24).put("name","备用队伍")))
        assertFalse(CruiseTeamBinding.writableDefault(noFactory(24).put("defaultCode",team)))
        assertFalse(CruiseTeamBinding.writableDefault(noFactory(24).put("nameParts",names)))
    }

    @Test fun changesBetweenSnapshotsRequireAnIndependentNewConfirmation()=sandbox{store->
        incoming(store)
        val rows=JSONArray((0..39).map{noFactory(it).put("current",it==0)})
        val s=start()
        tick(s,store,frame(rows,1000,1))
        rows.getJSONObject(1).put("name","新队")
        tick(s,store,frame(rows,4000,4),4100)
        assertFalse(store.profiles().single().configuration.has("_gameTargetId"))
        tick(s,store,frame(rows,6700,7),6701)
        assertEquals(2,store.profiles().single().configuration.getInt("_gameTargetId"))
    }

    @Test fun reservedImportAcceptsVerifiedStarterEncodingButRejectsDifferentEquipment()=sandbox{store->
        val profile=incoming(store)
        store.reserve(profile.id,13,team)
        val desired=CruiseTeamChanges.known(CruiseTestTeams.code(3))!!
        val game=desired.copy(members=desired.members.map{it.copy(egos=List(5){0})})
        val row=CruiseTestTeams.row(13,FormationCode.write(game)).put("rosterCheck","confirmed")
            .put("equippedIds",JSONArray(game.members.map {it.identity}))
        val wanted=CruiseTeams.resolve(profile).put("_gameFormationId",13)
        assertTrue(CruiseTeamBinding.importedReceipt(wanted,row))
        val other=game.copy(members=game.members.map{
            if(it.sinner==2)it.copy(egos=listOf(0,20202,0,0,0))else it})
        assertFalse(CruiseTeamBinding.importedReceipt(wanted,JSONObject(row.toString())
            .put("code",FormationCode.write(other))))
        assertFalse(CruiseTeamBinding.importedReceipt(wanted,JSONObject(row.toString()).put("equippedIds",JSONArray())))
        val s=start()
        assertNull(tick(s,store,frame(JSONArray().put(row))))
        assertEquals(13,store.profiles().single().configuration.getInt("_gameFormationId"))
        assertFalse(s.has("teamTransfer"))
    }

    @Test fun nonMatchingImportCanChooseAnotherVerifiedVacancyWithoutRepastingOverTheFirst()=sandbox{store->
        val profile=incoming(store)
        store.reserve(profile.id,3,team)
        val taken=CruiseTestTeams.row(3,CruiseTestTeams.code(2))
        val observed=JSONArray().put(taken).put(stock(7))
        val s=start().put("teamApplyWait",JSONObject().put("phase","confirm").put("at",1000))
            .put("appliedTeamCode",CruiseTestTeams.code(3)).put("verifiedGameSlot","9:3")
        assertNull(tick(s,store,frame(observed),1200))
        assertFalse(s.has("teamDuplicate"))
        assertNull(tick(s,store,frame(observed,5200,6),5300))
        assertEquals("taken",s.getJSONObject("teamDuplicate").getString("conflict"))
        assertEquals(3,store.profiles().single().configuration.getInt("_gameTargetId"))
        CruiseTeamDuplicates.choose(s,profile.id,null)
        assertFalse(s.has("appliedTeamCode")||s.has("verifiedGameSlot")||s.has("teamApplyWait"))
        tick(s,store,frame(observed,5400,7),5500)
        assertEquals(7,store.profiles().single().configuration.getInt("_gameTargetId"))
        assertEquals(CruiseTestTeams.code(2),taken.getString("code"))
    }
}
