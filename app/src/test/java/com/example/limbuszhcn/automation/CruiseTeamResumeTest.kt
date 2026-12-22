package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class CruiseTeamResumeTest {
    private fun frame(vararg models:JSONObject,controls:List<CruiseControl> = emptyList(),at:Long=5000)=
        CruiseFrame(12,4,at,1200,800,controls,"formation",JSONObject().put("focused",true).put("models",JSONArray(models)))
    private fun panel(id:Int)=JSONObject().put("type","MainUI.FormationUIPanel").put("instance",6)
        .put("formationId",id).put("battle",false).put("deckCode",90)
    private fun slot(id:Int,index:Int=id,selected:Boolean=false)=JSONObject().put("type","MainUI.FormationUIDeckToggle")
        .put("formationId",id).put("index",index).put("selected",selected).put("select",100+id)
    private fun state(target:Int=6)=JSONObject().put("status","running").put("id","run").put("profileId","p")
        .put("teamSnapshot",JSONObject().put("_gameFormationId",target).put("profileId","p").put("team_code",CruiseTestTeams.code()))
    private fun <T> store(block:(AutomationStore)->T):T {
        val dir=Files.createTempDirectory("team-resume").toFile()
        try{return block(AutomationStore(dir))}finally{dir.deleteRecursively()}
    }
    @Test fun editingAndBackgroundSyncDoNotLoseOrDuplicateReservedTeam()=store {store->
        val profile=store.import(CruiseTestTeams.imported())
        store.reserve(profile.id,6,CruiseTestTeams.code(2))
        val current=store.profiles().single()
        // A task editor intentionally knows nothing about the import reservation.
        val team=CruiseTeams.resolve(current).apply{remove("_gameTargetId");remove("_gameTargetBeforeCode");remove("_importTemplateCode")}
        val edited=store.update(profile.id,profile.name,team,CruisePlanSettings(mirror=true))
        assertEquals(6,edited.configuration.getInt("_gameTargetId"))
        assertTrue(edited.configuration.has("_importTemplateCode"))
        val rows=JSONArray().put(CruiseTestTeams.row(6))
        store.syncGameTeams(rows)
        assertEquals(1,store.profiles().size);assertTrue(CruiseTeamBinding.pending(store.profiles().single()))
        store.bind(profile.id,rows.getJSONObject(0));store.syncGameTeams(rows)
        assertEquals(profile.id,store.profiles().single().id)
        assertFalse(CruiseTeamBinding.pending(store.profiles().single()))
    }
    @Test fun bindingPreservesExecutableFallbackAndFrozenTaskOptions()=store {store->
        val imported=CruiseTestTeams.imported().copy(data=CruiseTestTeams.imported().data.put("team_code",CruiseTestTeams.code(2)))
        val p=store.import(imported);val bound=store.bind(p.id,CruiseTestTeams.row(6))
        val task=state().put("profileId",p.id).put("executionSession","12-1")
        task.getJSONObject("teamSnapshot").put("_requestedCode",CruiseTestTeams.code(2)).put("customFrozen",123)
        CruiseTeamSession.bound(task,bound)
        assertEquals(CruiseTestTeams.code(),task.getJSONObject("teamSnapshot").getString("team_code"))
        assertEquals(CruiseTestTeams.code(2),task.getJSONObject("teamSnapshot").getString("_requestedCode"))
        assertEquals(123,task.getJSONObject("teamSnapshot").getInt("customFrozen"))
        assertEquals(6,task.getJSONObject("teamSnapshot").getInt("_gameFormationId"))
        assertEquals("12-1",task.getString("executionSession"))
    }
    @Test fun alreadyCreatedTeamBindsAfterRestartEvenAwayFromFormationPage()=store {store->
        val p=store.import(CruiseTestTeams.imported());store.reserve(p.id,6,CruiseTestTeams.code(2))
        val task=JSONObject().put("status","paused").put("profileId",p.id).put("teamSnapshot",CruiseTeams.resolve(p))
        val f=frame().copy(raw=JSONObject().put("formations",JSONArray().put(CruiseTestTeams.row(6))))
        assertTrue(CruiseResume.begin(task,f,null,5000))
        assertNull(CruiseTeamTransfer.next(task,f,6000,store.profiles(),{_,_,_->fail("must not reserve again")},store::bind))
        assertFalse(CruiseTeamBinding.pending(store.profiles().single()))
        assertEquals(6,task.getJSONObject("teamSnapshot").getInt("_gameFormationId"))
        assertFalse(task.getJSONObject("teamSnapshot").optBoolean("_gameCreatePending"))
        assertFalse(task.has("teamTransfer"))
        assertNull(CruiseTeamTransfer.next(JSONObject(task.toString()),f,7000,store.profiles(),{_,_,_->fail("must not reserve again")},{_,_->error("must not bind twice")}))
    }
    @Test fun completedOtherImportDoesNotReplaceSelectedTeam()=store {store->
        val other=store.import(CruiseTestTeams.imported());val s=state()
        val before=s.getJSONObject("teamSnapshot").toString()
        CruiseTeamSession.bound(s,store.bind(other.id,CruiseTestTeams.row(3)))
        assertEquals(before,s.getJSONObject("teamSnapshot").toString())
    }
    @Test fun interruptedCreationUsesSameSlotAndCodeAfterInventoryChanges()=store {store->
        val p=store.import(CruiseTestTeams.imported().copy(data=CruiseTestTeams.imported().data.put("team_code",CruiseTestTeams.code(2))))
        store.reserve(p.id,6,CruiseTestTeams.code(3))
        val task=JSONObject().put("status","paused").put("profileId",p.id)
            .put("teamSnapshot",JSONObject().put("team_code",CruiseTestTeams.code()).put("_requestedCode",CruiseTestTeams.code(2)))
            .put("teamTransfer",JSONObject().put("profile",p.id).put("slot",6).put("at",1000)
                .put("beforeCode",CruiseTestTeams.code(3)).put("teamSnapshot",JSONObject()
                    .put("team_code",CruiseTestTeams.code()).put("_gameFormationId",6)))
        // Simulate persistence and a newer inventory while the task is paused.
        val restored=JSONObject(task.toString());val f=frame()
        f.raw.put("formations",JSONArray().put(CruiseTestTeams.row(6)))
            .put("inventory",JSONObject().put("ready",true).put("complete",true).put("session","12-2")
                .put("identities",JSONArray((1..12).flatMap{listOf(10000+it*100+1,10000+it*100+2)}))
                .put("egos",JSONArray((1..12).map{20000+it*100+1})))
        assertTrue(CruiseResume.begin(restored,f,null,5000))
        assertNull(CruiseTeamTransfer.next(restored,f,6000,store.profiles(),{_,_,_->fail("must keep slot 6")},store::bind))
        assertFalse(CruiseTeamBinding.pending(store.profiles().single()))
        assertEquals(6,store.profiles().single().configuration.getInt("_gameFormationId"))
        assertEquals(CruiseTestTeams.code(),restored.getJSONObject("teamSnapshot").getString("team_code"))
    }
    private fun rejectedSelection():Triple<JSONObject,CruiseFrame,JSONObject> {
        val s=state();val panel=panel(1);val toggle=slot(6)
        val f=frame(panel,toggle,controls=listOf(CruiseControl(106,"Formation/TeamToggle6",emptyList(),150.0,350.0)))
        val action=CruiseTeamApply.next(s,f,panel,5000)!!
        s.put("pending",JSONObject().put("id","tap").put("pid",12).put("generation",4).put("purpose",action.purpose)
            .put("path",action.control.path).put("createdAt",5000))
        return Triple(s,f,JSONObject().put("id","tap").put("delivered",false).put("attempted",false).put("reason","occluded"))
    }
    @Test fun rejectedSelectionReplansInsteadOfWaitingTwelveSecondsForUnsentTap() {
        val(s,f,r)=rejectedSelection()
        assertTrue(CruiseReceipts.retryNavigation(s,f,r,5500));assertTrue(CruiseReceipts.settle(s,r))
        assertFalse(s.has("teamApplyWait"));assertFalse(s.has("pending"))
        val a=CruiseTeamApply.next(s,f.copy(elapsed=6200),panel(1),6200)!!
        assertEquals("plan_team_select",a.purpose);assertEquals(106,a.control.id)
    }
    @Test fun attemptedSelectionIsNeverBlindlyReplayed() {
        val(s,f,r)=rejectedSelection();r.put("attempted",true)
        assertFalse(CruiseReceipts.retryNavigation(s,f,r,5500));CruiseReceipts.settle(s,r)
        assertTrue(s.has("teamApplyWait"))
        assertNull(CruiseTeamApply.next(s,f.copy(elapsed=6200),panel(1),6200))
    }
    @Test fun resumeRetainsImportProofButDropsTransientSelectionWait() {
        val s=state().put("status","paused").put("appliedTeamCode",CruiseTestTeams.code())
            .put("teamApplyWait",JSONObject().put("phase","confirm").put("at",1000))
            .put("pending",JSONObject().put("id","confirm").put("purpose","plan_team_confirm").put("pid",12).put("expires",2000))
        assertTrue(CruiseResume.begin(s,frame(),null,5000));assertTrue(s.has("appliedTeamCode"))
        assertEquals("confirm",s.getJSONObject("teamApplyWait").getString("phase"));assertFalse(s.has("pending"))
        s.put("status","paused").getJSONObject("teamApplyWait").put("phase","select")
        assertTrue(CruiseResume.begin(s,frame(),null,6000));assertFalse(s.has("teamApplyWait"))
        assertTrue(s.has("appliedTeamCode"))
    }
    private fun view()=JSONObject().put("type","MainUI.FormationUIDeckPanel").put("scrollLeft",100)
        .put("scrollRight",220).put("scrollTop",200).put("scrollBottom",600)
    private fun scrolling(above:Boolean=false):CruiseFrame {
        val target=slot(6,if(above)0 else 15).put("centerY",if(above)100 else 700)
        val controls=listOf(CruiseControl(106,"List/Target",emptyList(),150.0,if(above)100.0 else 700.0),
            CruiseControl(119,"List/First",emptyList(),150.0,260.0),CruiseControl(102,"List/Last",emptyList(),150.0,550.0),
            CruiseControl(90,"List/Viewport",emptyList(),150.0,400.0,"formation_team_scroll"))
        return frame(view(),target,slot(19,3),slot(2,8),controls=controls)
    }
    @Test fun clippedTargetUsesActualListOrderAndViewportBoundedScroll() {
        for(above in listOf(false,true)) {
            val f=scrolling(above);val s=state()
            assertNull(CruiseTeamSelection.control(f,6))
            val action=CruiseTeamSelection.reveal(s,f,6,5000)!!
            assertEquals("plan_scroll_formation",action.purpose)
            assertEquals(above,action.dragY>0)
            val end=action.control.y+action.dragY*f.height
            assertTrue(end>200&&end<600)
        }
    }
    @Test fun onlyTheScrollRectOfTheVisibleDeckIsUsedAtReducedScale() {
        val base=scrolling()
        val panel=CruisePlanRunner.data(base,"MainUI.FormationUIDeckPanel").single()
        panel.put("scroll",90)
        val narrow=base.copy(controls=base.controls.dropLast(1)+listOf(
            base.controls.last().copy(x=101.5),base.controls.last().copy(id=92)))
        assertEquals(90,CruiseTeamSelection.reveal(state(),narrow,6,5000)?.control?.id)
        panel.put("scroll",97)
        assertNull(CruiseTeamSelection.reveal(state(),narrow,6,5000))
    }
    @Test fun missingGeometryDoesNotMistakeAnIdentityIndexForReorderedPosition() {
        val s=state();val f=scrolling()
        CruisePlanRunner.data(f,"MainUI.FormationUIDeckToggle").single{CruiseTeamSelection.id(it)==6}.remove("centerY")
        assertNull(CruiseTeamSelection.reveal(s,f,6,5000))
        assertFalse(s.has("teamReveal"))
    }
    @Test fun visibleTargetUsesRealIdEvenWhenReordered() {
        val f=scrolling().copy(controls=scrolling().controls.map{if(it.id==106)it.copy(y=320.0)else it})
        assertEquals(106,CruiseTeamSelection.control(f,6)?.id)
    }
    @Test fun nonMovingListStopsWithoutRepeatedCreationOrInfiniteScrolling() {
        val f=scrolling();val s=state()
        repeat(3){assertNotNull(CruiseTeamSelection.reveal(s,f.copy(elapsed=5000L+it*1000),6,5000L+it*1000))}
        assertNull(CruiseTeamSelection.reveal(s,f.copy(elapsed=8000),6,8000))
        assertEquals("paused",s.getString("status"));assertFalse(s.has("teamTransfer"))
    }
    @Test fun longReorderedListCanKeepMakingProgressBeyondSixteenGestures() {
        val f=scrolling();val s=state()
        val models=f.raw.getJSONArray("models")
        for(id in 0..39) if(id !in listOf(6,19,2)) models.put(slot(id).put("centerY",900+id*90))
        // A real moving viewport must not hit the old 16-gesture limit on a short screen.
        for(i in 0..20) {
            val moved=f.copy(elapsed=5000L+i*1000,
                controls=f.controls.map{if(it.id==119)it.copy(y=260.0+i)else it})
            assertNotNull(CruiseTeamSelection.reveal(s,moved,6,5000L+i*1000))
        }
        assertEquals("running",s.getString("status"))
        s.getJSONObject("teamReveal").put("attempts",40)
        assertNull(CruiseTeamSelection.reveal(s,f.copy(elapsed=30000),6,30000))
        assertEquals("paused",s.getString("status"))
    }
    @Test fun existingMatchingSlotIsNotReimportedWhileViewsAreLoading() {
        val s=state();val m=panel(6)
        val f=frame(m,controls=listOf(CruiseControl(90,"Formation/Import",emptyList(),300.0,100.0)))
        f.raw.put("formations",JSONArray().put(CruiseTestTeams.row(6)))
        assertNull(CruiseTeamApply.next(s,f,m,5000));assertFalse(s.has("verifiedGameSlot"))
        assertTrue(s.getString("label").contains("已应用"))
    }
    @Test fun selectedToggleCannotAuthorizeImportBeforePanelChangesTeam() {
        val s=state();val m=panel(1)
        val f=frame(m,slot(6,selected=true),controls=listOf(CruiseControl(90,"Formation/Import",emptyList(),300.0,100.0)))
        assertNull(CruiseTeamApply.next(s,f,m,5000));assertFalse(s.has("verifiedGameSlot"))
    }
}
