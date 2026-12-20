package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseExistingMirrorDirectoryTest {
    private fun task(mode:ExistingMirrorAction=ExistingMirrorAction.Discard,mixed:Boolean=false):JSONObject {
        val mirror=AutomationStep(AutomationJob.Mirror,1,JSONObject().put("existingMirror",mode.name))
        val steps=if(mixed)listOf(AutomationStep(AutomationJob.MakeModules,3),mirror) else listOf(mirror)
        return JSONObject().put("status","running").put("planStep",0).put("completedInStep",0)
            .put("modulesUsed",2).put("weeklyBonusesUsed",1).put("plan",AutomationPlan(steps,AutomationBudget(12,0)).json())
    }
    private fun model(type:String)=JSONObject().put("type",type)
    private fun save(running:Any)=model("Cruise.MirrorSave").put("running",running)
    private fun entrance(running:Any?=null,id:Int=19)=model("MainUI.MirrorDungeonEntranceScrollUIPanel")
        .put("instance",id).apply{running?.let{put("running",it)}}
    private fun stage()=model("MainUI.LowerMenuButtonSlot")
        .put("instance",41).put("navigationPhase","Stage").put("navigationSelected",false)
    private fun witness(id:Int,reachable:Any=true)=JSONObject().put("id",id).put("navigationReachable",reachable)
    private val drive=CruiseControl(41,"UI/RenamedStageSlot",emptyList(),50.0,50.0)
    private val directory=CruiseControl(42,"UI/BoundMirrorDirectory",emptyList(),80.0,50.0)
    private val inner=CruiseControl(43,"UI/MirrorDungeonEntranceScrollUIPanel/button_enter",emptyList(),90.0,50.0)
    private fun frame(
        vararg models:JSONObject,
        controls:List<CruiseControl> = listOf(drive),
        hit:List<JSONObject> = listOf(witness(41)),
        typed:Boolean=true,scene:String="lobby",at:Long=2000,raw:JSONObject=JSONObject()
    )=CruiseFrame(7,at/100,at,1200,800,controls,scene,
        raw.put("navigationSchema",if(typed)1 else 0).put("models",JSONArray(models.toList())).put("controls",JSONArray(hit)))
    private fun unchanged(s:JSONObject) {
        assertEquals(0,s.optInt("planStep"));assertEquals(0,s.optInt("completedInStep"))
        assertEquals(0,s.optInt("mirrorRoundsDone"));assertEquals(2,s.optInt("modulesUsed"))
        assertEquals(1,s.optInt("weeklyBonusesUsed"))
    }

    @Test fun missingLobbySaveFindsOuterDirectoryAndChecksOnlyItsRealReadback() {
        for(mode in listOf(ExistingMirrorAction.Claim,ExistingMirrorAction.Discard)) {
            val s=task(mode)
            assertTrue(CruiseExistingMirror.pending(s))
            val lobby=frame(stage())
            val first=CruiseExistingMirror.next(s,lobby,2000)
            assertEquals(drive,first?.control);assertEquals("plan_navigate",first?.purpose)
            assertFalse(s.has("existingMirrorTx"));assertFalse(s.optBoolean("existingMirrorChecked"))
            s.put("pending",JSONObject().put("id","route1").put("purpose","plan_navigate"))
            assertTrue(CruiseReceipts.settle(s,JSONObject().put("id","route1").put("attempted",true).put("delivered",true)))
            assertFalse(s.optBoolean("existingMirrorChecked"))
            assertNull(CruiseExistingMirror.next(s,lobby,2001)) // Same page is not a navigation result.
            val chapter=frame(controls=listOf(directory),hit=listOf(witness(42).put("navigationStageRoute","MirrorDirectory")),
                scene="chapter",at=4000)
            val second=CruiseExistingMirror.next(s,chapter,4000)
            assertEquals(directory,second?.control);assertEquals("plan_navigate",second?.purpose)
            assertFalse(s.has("existingMirrorTx"));assertTrue(CruiseExistingMirror.pending(s))
            assertNull(CruiseExistingMirror.next(s,frame(entrance(false),controls=listOf(inner),scene="entrance",at=6000),6000))
            assertFalse(CruiseExistingMirror.pending(s));assertFalse(s.has("planNavigation"))
            unchanged(s)
        }
    }

    @Test fun partialOrEmptyCachedSaveAllowsLookupButDoesNotResolveOldRun() {
        for(entry in listOf(save(false),save(true),save(JSONObject.NULL),save("true"),model("Cruise.MirrorSave"))) {
            val s=task(mixed=true)
            val result=CruiseExistingMirror.next(s,frame(stage(),entry),2000)
            assertEquals(entry.toString(),drive,result?.control)
            assertFalse(s.has("existingMirrorTx"));assertTrue(CruiseExistingMirror.pending(s))
            unchanged(s)
        }
    }

    @Test fun uncertainOrUnavailableTypedControlNeverFallsBackToLegacyGuess() {
        val legacy=drive.copy(path="UI/[Script]LowerMenuButtonSlot (2)")
        for(f in listOf(
            frame(stage(),save(false),typed=false,controls=listOf(legacy)),
            frame(stage(),save(false),controls=listOf(legacy),hit=listOf(witness(41,false))),
            frame(stage(),save(false),controls=listOf(legacy),hit=listOf(witness(41,"true"))),
            frame(stage(),save(false),controls=listOf(legacy),hit=listOf(witness(41),witness(41))),
            frame(stage(),save(false),controls=listOf(legacy),at=2000).copy(elapsed=0)
        )) {
            val s=task()
            val now=if(f.elapsed==0L)3000L else 2000L
            assertNull(CruiseExistingMirror.next(s,f,now))
            assertFalse(s.has("existingMirrorTx"));assertFalse(s.has("planNavigation"))
            assertTrue(CruiseExistingMirror.pending(s));unchanged(s)
        }
    }

    @Test fun liveEntranceNotYetReadMustNotClickIntoNewOrOldRun() {
        for(panel in listOf(entrance(),entrance(JSONObject.NULL),entrance("false"),
            entrance(true).put("resumeConfirm",43))) {
            val s=task()
            assertNull(CruiseExistingMirror.next(s,frame(stage(),panel.put("enter",43),controls=listOf(drive,inner)),2000))
            assertFalse(s.has("planNavigation"));assertFalse(s.has("existingMirrorTx"))
            assertTrue(CruiseExistingMirror.pending(s));unchanged(s)
        }
    }

    @Test fun ambiguousEntranceOrRewardIsNotAbsenceAndIsNotReopened() {
        val reward=model("MainUI.MirrorDungeonRewardPopup_Season4").put("instance",54)
        for(f in listOf(frame(stage(),entrance(false),entrance(true,20)),
            frame(stage(),entrance(false),reward,JSONObject(reward.toString()).put("instance",55)))) {
            val s=task()
            assertNull(CruiseExistingMirror.next(s,f,2000))
            assertFalse(s.has("existingMirrorTx"));assertFalse(s.has("planNavigation"))
            assertTrue(CruiseExistingMirror.pending(s));unchanged(s)
        }
    }

    @Test fun visibleBattleDialogResultOrEventCannotRouteToOldMirrorDirectory() {
        val surfaces=listOf(
            frame(stage(),raw=JSONObject().put("battle",JSONObject().put("active",true))),
            frame(stage(),raw=JSONObject().put("battle",JSONObject().put("outroPlaying",true))),
            frame(stage(),raw=JSONObject().put("battle",JSONObject().put("egoAnimation",95))),
            frame(stage(),raw=JSONObject().put("displayTransition",true)),
            frame(stage(),raw=JSONObject().put("touchActive",true)),
            frame(stage(),raw=JSONObject().put("truncated",true)),
            frame(stage(),model("MainUI.TextOkUIPopup").put("confirm",72)),
            frame(stage(),model("MainUI.FormationUIPanel").put("battle",true)),
            frame(stage(),model("MainUI.BattleResultUIPanel").put("victory",true)),
            frame(stage(),model("ChoiceEvent.ChoiceEventController").put("active",true)))
        for(f in surfaces) {
            val s=task()
            assertNull(CruiseExistingMirror.next(s,f,2000))
            assertFalse(s.has("planNavigation"));assertFalse(s.has("existingMirrorTx"));unchanged(s)
        }
    }

    @Test fun previousInFlightJournalKeepsItsOwnerAndNeverBecomesNewLookup() {
        for(key in listOf("pending","expectedBattleEntry","planTransaction","mirrorRewardTx","supplyTransaction",
            "dailySkipTx","shopTransaction","observationTx","startBuffConfirm","themeRefreshTx",CruisePackObservation.KEY)) {
            val journal=JSONObject().put("id","in_flight")
            val s=task().put(key,journal)
            assertNull(CruiseExistingMirror.next(s,frame(stage()),2000))
            assertSame(key,journal,s.optJSONObject(key))
            assertFalse(s.has("planNavigation"));assertFalse(s.has("existingMirrorTx"));unchanged(s)
        }
        val sent=JSONObject().put("pid",7).put("mode","Discard").put("hard",true).put("phase","discardSent").put("sentAt",1800)
        val s=task().put("existingMirrorTx",sent)
        assertNull(CruiseExistingMirror.next(s,frame(stage()),2000))
        assertSame(sent,s.optJSONObject("existingMirrorTx"));assertFalse(s.has("planNavigation"))
        assertTrue(CruiseExistingMirror.pending(s));unchanged(s)
    }

    private fun ending(hard:Any=true,pid:Int=7)=JSONObject().put("pid",pid).put("mode","Discard")
        .put("phase","ending").put("hard",hard).put("at",1500)

    @Test fun endingUsesFreshTypedOuterEntryWithoutRepeatingEndOrWritingReceipt() {
        val s=task()
        val tx=ending(pid=6) // A restarted game may inspect the entrance, not replay the old end.
        s.put("existingMirrorTx",tx)
        val lobby=frame(stage())
        val first=CruiseExistingMirror.next(s,lobby,2000)
        assertEquals(drive,first?.control);assertEquals("plan_navigate",first?.purpose)
        assertSame(tx,s.optJSONObject("existingMirrorTx"));assertEquals("ending",tx.optString("phase"))
        assertFalse(tx.has("dispatch"));assertFalse(s.optBoolean("existingMirrorChecked"))
        assertNull(CruiseExistingMirror.next(s,lobby,2001))
        val outer=frame(controls=listOf(directory),hit=listOf(witness(42).put("navigationStageRoute","MirrorDirectory")),
            scene="chapter",at=4000)
        val second=CruiseExistingMirror.next(s,outer,4000)
        assertEquals(directory,second?.control);assertEquals("plan_navigate",second?.purpose)
        assertFalse(tx.has("dispatch"));assertSame(tx,s.optJSONObject("existingMirrorTx"))
        assertNull(CruiseExistingMirror.next(s,frame(entrance(false),scene="entrance",at=6000),6000))
        assertTrue(s.optBoolean("existingMirrorChecked"));assertFalse(s.has("existingMirrorTx"))
        unchanged(s)
    }

    @Test fun endingCannotTreatUnknownOrContradictoryEntranceAsConfirmed() {
        val resumed=entrance(false).put("resumeConfirm",43)
        val endingModel=save(true).put("ended",true).put("hard",true)
        val covered=entrance(true).put("enter",43).put("resumeConfirm",44)
        val reward1=model("MainUI.MirrorDungeonRewardPopup_Season4").put("instance",50)
        val reward2=JSONObject(reward1.toString()).put("instance",51)
        for(f in listOf(
            frame(stage(),entrance(JSONObject.NULL)),frame(stage(),entrance("false")),
            frame(stage(),entrance(false),entrance(true,20)),frame(stage(),resumed),
            frame(stage(),entrance(false),reward1,reward2),
            frame(stage(),endingModel,covered,controls=listOf(drive,inner))
        )) {
            val tx=ending()
            val s=task().put("existingMirrorTx",tx)
            assertNull(CruiseExistingMirror.next(s,f,2000))
            assertSame(tx,s.optJSONObject("existingMirrorTx"))
            assertFalse(s.optBoolean("existingMirrorChecked"));assertFalse(s.has("planNavigation"))
            unchanged(s)
        }
    }

    @Test fun anEndingTransactionWithInFlightInputCannotStartFreshNavigation() {
        val tx=ending()
        val pending=JSONObject().put("id","end_in_flight")
        val s=task().put("existingMirrorTx",tx).put("pending",pending)
        assertNull(CruiseExistingMirror.next(s,frame(stage()),2000))
        assertSame(tx,s.optJSONObject("existingMirrorTx"));assertSame(pending,s.optJSONObject("pending"))
        assertFalse(s.has("planNavigation"));unchanged(s)
    }

    @Test fun visibleRewardDifficultyMustBeBooleanBeforeAdvancingOldPolicy() {
        for(hard in listOf(JSONObject.NULL,"true","false")) {
            val reward=model("MainUI.MirrorDungeonRewardPopup_Season4")
                .put("instance",88).put("hard",hard).put("cancel",43)
            val resources=model("Cruise.UserResources").put("modules",22)
            val s=task()
            assertNull(CruiseExistingMirror.next(s,frame(reward,resources,controls=listOf(inner)),2000))
            assertFalse(s.has("existingMirrorTx"));assertFalse(s.has("planNavigation"))
            assertFalse(s.optBoolean("existingMirrorChecked"));unchanged(s)
            val old=ending(hard).put("mode","Claim")
            val claim=task(ExistingMirrorAction.Claim).put("existingMirrorTx",old)
            assertNull(CruiseExistingMirror.next(claim,frame(reward,resources,controls=listOf(inner)),2000))
            assertSame(old,claim.optJSONObject("existingMirrorTx"));assertFalse(claim.has("mirrorRewardTx"))
            assertFalse(claim.has("planNavigation"));unchanged(claim)
        }
    }

    @Test fun discardPhaseNeedsExplicitNoRunRatherThanNullOrStringSave() {
        val resources=model("Cruise.UserResources").put("modules",22)
        for(phase in listOf("discardReview","discardSent")) {
            val tx=ending().put("phase",phase).put("sentAt",1600).put("modulesBefore",22)
            val s=task().put("existingMirrorTx",tx)
            for(unknown in listOf(JSONObject.NULL,"false")) {
                assertNull(CruiseExistingMirror.next(s,frame(save(unknown),resources),2000))
                assertSame(tx,s.optJSONObject("existingMirrorTx"));assertFalse(s.optBoolean("existingMirrorChecked"))
            }
            assertNull(CruiseExistingMirror.next(s,frame(save(false),resources,at=4000),4000))
            assertTrue(s.optBoolean("existingMirrorChecked"));assertFalse(s.has("existingMirrorTx"))
            unchanged(s)
        }
    }
}
