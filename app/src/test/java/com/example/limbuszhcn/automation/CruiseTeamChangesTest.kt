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

    private fun foreground(variant:Int,at:Long=8000):CruiseFrame=frame(variant).copy(elapsed=at,
        controls=listOf(CruiseControl(90,"home/formation",emptyList(),150.0,170.0))).also{
        it.raw.put("focused",true).put("capturedElapsed",at).put("models",JSONArray().put(
            JSONObject().put("type","MainUI.LowerMenuButtonSlot").put("formation",90)))
    }
    private fun restoring(p:AutomationProfile):JSONObject {
        val s=task().put("profileId",p.id).put("planTransaction",JSONObject().put("kind","module").put("at",100))
        assertTrue(CruiseTeamChanges.checkTask(s,frame(2)))
        CruiseTeamRestoration.request(s,CruiseTestTeams.code(2),"session",40000,6000)
        assertEquals("waiting",s.optString("status"))
        assertFalse(CruiseTeamRestoration.ready(s,foreground(2,5000)))
        assertFalse(CruiseTeamRestoration.ready(s,foreground(2).also{it.raw.put("focused",false)}))
        return s.put("status","running")
    }
    @Test fun restoreFromAnEmbeddedReminderUsesOnlyARecentlyDrawnLiveGame()=store {lib->
        val p=create(lib);sync(lib,2)
        val s=restoring(p)
        fun live(variant:Int=2,now:Long=8000L)=foreground(variant,now).also{
            it.raw.put("pid",it.pid).put("privateDisplay",true).put("focused",false)
                .put("displayState","embedded").put("displayEpoch",4294967298L)
                .put("displayLastFrameElapsed",now-15).put("displayFrames",777)
        }
        assertTrue(CruiseTeamRestoration.ready(s,live()))
        for((field,value)in listOf("privateDisplay" to false,"touchActive" to true,"displayState" to "background",
            "displayTransition" to true,"displayFrames" to 0,"displayEpoch" to 0,"truncated" to true,
            "pid" to -1,"displayLastFrameElapsed" to 5250,"displayLastFrameElapsed" to 8001)) {
            assertFalse(field,CruiseTeamRestoration.ready(s,live().also{it.raw.put(field,value)}))
        }
        val open=CruiseTeamRestoration.next(s,live(),8000,lib)
        assertEquals(90,open?.control?.id)
        assertNull(CruiseTeamRestoration.next(s,live(1,10500),10500,lib))
        assertEquals("paused",s.getString("status"))
        assertEquals(CruiseTeamRestoration.COMPLETED,s.getString("label"))
    }

    @Test fun restoreCurrentTeamOpensFormationThenReturnsToPauseWithBudgetsAndJournalIntact()=store {lib->
        val p=create(lib);sync(lib,2)
        val s=restoring(p)
        val open=CruiseTeamRestoration.next(s,foreground(2),8000,lib)
        assertEquals(90,open?.control?.id);assertEquals("plan_navigate",open?.purpose)
        assertTrue(s.has(CruiseTeamRestoration.KEY))
        assertNull(CruiseTeamRestoration.next(s,foreground(1,10500),10500,lib))
        assertEquals("paused",s.getString("status"));assertEquals(CruiseTeamRestoration.COMPLETED,s.optString("label"))
        assertFalse(s.has(CruiseTeamRestoration.KEY));assertFalse(s.has("prepareTeams"))
        assertEquals(2,s.optInt("completedInStep"));assertEquals(10,s.optInt("modulesUsed"))
        assertEquals(100,s.getJSONObject("planTransaction").optInt("at"))
        assertFalse(lib.profiles().single().configuration.has(CruiseTeamChanges.SAVED))
    }
    @Test fun restorePastesTheFrozenTeamInTheChosenSlotAndNeedsAnActualReadback()=store {lib->
        val s=restoring(create(lib))
        fun screen(at:Long,code:String?=null,editing:Boolean=false):CruiseFrame {
            val f=foreground(2,at)
            val models=f.raw.getJSONArray("models").put(JSONObject().put("type","MainUI.FormationUIPanel")
                .put("formationId",6).put("instance",5).put("battle",false).put("deckCode",11))
            if(code!=null)models.put(JSONObject().put("type","LimbusCompany.Formation.DeckCode.FormationDeckCodeUIPopup")
                .put("pasting",editing).put("paste",12).put("input",13).put("confirm",14).put("code",code))
            // Unity's EditText dialog owns focus while the code is being pasted.
            f.raw.put("teamCodeEditor",editing).put("focused",!editing)
            return f.copy(controls=(11..14).map{CruiseControl(it,"UI/$it",emptyList(),150.0,175.0,
                if(it==13)"formation_code_input" else "")})
        }
        fun step(f:CruiseFrame)=CruiseTeamRestoration.next(s,f,f.elapsed,lib)
        assertEquals(11,step(screen(8200))?.control?.id)
        assertEquals("plan_team_paste",step(screen(9600,""))?.purpose)
        val editor=screen(10900,"",true)
        assertFalse(CruiseTeamRestoration.ready(s,editor.copy(pid=editor.pid+1)))
        assertFalse(CruiseTeamRestoration.ready(s,editor.copy(controls=editor.controls.map{it.copy(role="")})))
        for(key in listOf("privateDisplay","displayTransition","truncated","touchActive"))
            assertFalse(CruiseTeamRestoration.ready(s,screen(10900,"",true).also{it.raw.put(key,true)}))
        assertFalse(CruiseTeamRestoration.ready(s,screen(10900,"",true).also{
            it.raw.getJSONArray("models").getJSONObject(1).put("formationId",4)
        }))
        val original=s.getJSONObject("transferTeamSnapshot")
        s.put("transferTeamSnapshot",JSONObject().put("team_code",CruiseTestTeams.code(3)))
        assertFalse(CruiseTeamRestoration.ready(s,editor))
        s.put("transferTeamSnapshot",original)
        assertEquals("plan_team_input",step(editor)?.purpose)
        assertNull(step(screen(11000,"",true)))
        assertNull(step(screen(11500,CruiseTestTeams.code(),true)))
        assertEquals(CruiseTestTeams.code(),s.getJSONObject("transferTeamSnapshot").getString("team_code"))
        assertEquals("plan_team_confirm",step(screen(12200,CruiseTestTeams.code()))?.purpose)
        assertNull(step(screen(12700,CruiseTestTeams.code())))
        assertTrue(s.has(CruiseTeamRestoration.KEY))
        assertNull(step(foreground(1,14000)))
        assertEquals(CruiseTeamRestoration.COMPLETED,s.optString("label"))
        assertFalse(s.has("teamApplyWait"));assertFalse(s.has("teamTransfer"))
    }
    @Test fun slotOnlyPresetUsesItsOwnLastKnownFormationWhenRestored() {
        val saved=JSONObject().put("use_team_code",false).put("team_code","").put("_gameCode",CruiseTestTeams.code())
        val target=JSONObject().put("_gameCode",CruiseTestTeams.code(2))
        CruiseTeamChanges.restoreTeam(target,saved)
        assertEquals(CruiseTestTeams.code(),target.getString("team_code"))
        assertEquals(CruiseTestTeams.code(2),target.getString("_gameCode"))
        assertTrue(target.getBoolean("use_team_code"))
        assertTrue(runCatching{CruiseTeamChanges.restoreTeam(target,JSONObject())}.isFailure)
    }
    @Test fun restorationOnlyCancelsAModuleSheetAndNeverConfirmsIt()=store {lib->
        val s=restoring(create(lib))
        val f=foreground(2)
        f.raw.getJSONArray("models").put(JSONObject().put("type","MainUI.PurchaseEnkephalinModulePanel").put("confirm",90))
        assertNull(CruiseTeamRestoration.next(s,f,8000,lib))
        val close=CruiseControl(51,"PurchaseEnkephalinUIPopup/[Button]Cancel",emptyList(),100.0,100.0)
        val action=CruiseTeamRestoration.next(s,f.copy(controls=f.controls+close,elapsed=9500),9500,lib)
        assertEquals(51,action?.control?.id);assertEquals("plan_navigate",action?.purpose)
    }
    @Test fun interveningEditRequiresNewConsentAndCannotChangeAnotherSlot()=store {lib->
        val s=restoring(create(lib))
        assertNull(CruiseTeamRestoration.next(s,foreground(3),8000,lib))
        assertEquals("paused",s.optString("status"))
        assertEquals(CruiseTestTeams.code(3),s.getJSONObject(CruiseTeamChanges.TASK).getString("current"))
        assertEquals(CruiseTestTeams.code(),lib.profiles().single().configuration.getString("_gameCode"))
        assertFalse(s.has("teamTransfer"))
    }
    @Test fun secondEditDuringStandaloneRestoreRequiresFreshChoiceWithoutLosingOriginal()=store {lib->
        val p=create(lib);sync(lib,2)
        val selected=lib.chooseGameChange(p.id,CruiseTestTeams.code(2),true)
        val s=JSONObject().put("id","restore").put("status","running").put("teamSyncOnly",true).put("prepareTeams",true)
        CruiseTeamRestoration.standalone(s,selected,6000)
        assertEquals(90,CruiseTeamRestoration.next(s,foreground(2),8000,lib)?.control?.id)
        assertNull(CruiseTeamRestoration.next(s,foreground(3,10100),10100,lib))
        assertFalse(CruiseRecovery.unfinished(s))
        assertFalse(s.has("teamTransfer"));assertFalse(s.has(CruiseTeamRestoration.KEY))
        val c=lib.profiles().single().configuration
        assertFalse(c.has(CruiseTeamChanges.RESTORE))
        assertEquals(CruiseTestTeams.code(3),c.getJSONObject(CruiseTeamChanges.SAVED).getString("current"))
        val fresh=lib.chooseGameChange(p.id,CruiseTestTeams.code(3),true)
        assertEquals(CruiseTestTeams.code(),CruiseTeams.resolve(fresh).getString("team_code"))
    }
    @Test fun restoreLaunchIsOnlyConsumedByAnAcceptedStart() {
        val request=CruiseLaunch.Entry("game_entry_claim","request")
        var previous:String?=null
        var starts=0
        fun deliver(accepted:Boolean)=request.dispatch(previous,{ starts++; accepted }){previous=it}
        deliver(false)
        assertNull(previous)
        deliver(true)
        deliver(true)
        assertEquals("request",previous)
        assertEquals(2,starts)
    }
    @Test fun standaloneRestoreLeavesOtherPendingImportsUntouched()=store {lib->
        val p=create(lib);sync(lib,2)
        val selected=lib.chooseGameChange(p.id,CruiseTestTeams.code(2),true)
        val other=lib.import(CruiseTestTeams.imported(),forceNew=true)
        assertNotEquals(selected.id,other.id);assertEquals(2,CruiseTeamTransfer.pending(lib.profiles()).size)
        val s=JSONObject().put("status","running").put("teamSyncOnly",true).put("prepareTeams",true)
        CruiseTeamRestoration.standalone(s,selected,6000)
        assertNull(CruiseTeamRestoration.next(s,foreground(1),8000,lib))
        assertEquals("done",s.optString("status"))
        assertEquals(listOf(other.id),CruiseTeamTransfer.pending(lib.profiles()).map{it.id})
    }

    private val priority=listOf(9,1,2,3,11,5,7,10,0,4,6,8)
    private fun ranked(indices:List<Int>):String {
        val base=CruiseTeamChanges.known(CruiseTestTeams.code())!!
        return FormationCode.write(base.copy(members=base.members.map{it.copy(order=indices.indexOf(it.sinner-1)+1)}))
    }

    @Test fun dailyDeploymentOnlyChangesTheObservedSlotAndDoesNotEatReserves()=store { lib->
        val all=ranked(priority)
        val slot=6
        fun read(code:String) {
            lib.syncGameTeams(JSONArray().put(CruiseTestTeams.row(slot,code)))
        }
        read(all)
        for(explicit in listOf(false,true)) {
            if(explicit) {
                val p=lib.profiles().single()
                lib.update(p.id,p.name,CruiseSinners.set(CruiseTeams.resolve(p),priority),CruisePlanSettings())
            }
            val frozen=CruiseTeams.resolve(lib.profiles().single())
            for(cap in listOf(7,7,6,7,12)) {
                val current=ranked(priority.take(cap))
                read(current)
                val saved=lib.profiles().single()
                assertEquals(current,saved.configuration.getString("_gameCode"))
                assertEquals(all,CruiseTeams.resolve(saved).getString("team_code"))
                assertEquals(priority,profileMembers(saved).map{it.sinner-1})
                assertFalse(saved.configuration.has(CruiseTeamChanges.SAVED))
                val resume=task().put("teamSnapshot",frozen)
                val f=frame(1).copy(raw=JSONObject().put("formations",JSONArray().put(CruiseTestTeams.row(slot,current))))
                assertFalse(CruiseTeamChanges.checkTask(resume,f))
                assertFalse(resume.has(CruiseTeamChanges.TASK))
            }
        }
        val manual=ranked(priority.take(7).reversed())
        read(manual)
        val pending=lib.profiles().single().configuration.getJSONObject(CruiseTeamChanges.SAVED)
        assertEquals(all,pending.getJSONObject("savedTeam").getString("team_code"))
        assertEquals(manual,pending.getString("current"))
    }

    @Test fun aShortTeamWithChangedIdentityOrEgoIsNotJustACap() {
        val local=CruiseSinners.set(JSONObject().put("team_code",ranked(priority)),priority)
        val smaller=CruiseTeamChanges.known(ranked(priority.take(7)))!!
        val reserve=smaller.members.last()
        for(changed in listOf(reserve.copy(identity=11202),reserve.copy(egos=listOf(21201,21202,0,0,0)))) {
            val code=FormationCode.write(smaller.copy(members=smaller.members.dropLast(1)+changed))
            assertFalse(CruiseTeamChanges.deploymentOnly(local,code))
        }
    }
}
