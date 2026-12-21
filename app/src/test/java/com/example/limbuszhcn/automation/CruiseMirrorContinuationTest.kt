package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseMirrorContinuationTest {
    private fun state(mode:String="Continue",job:AutomationJob=AutomationJob.Mirror):JSONObject {
        val step=AutomationStep(job,1,JSONObject().put("existingMirror",mode).put("endFloor",5).put("hard",false))
        return JSONObject().put("status","waiting").put("startedElapsed",1000).put("checkTeamChange",true)
            .put("plan",AutomationPlan(listOf(step),AutomationBudget(0,0)).json())
            .put("teamSnapshot",CruiseTestTeams.imported().data.put("_gameFormationId",2).put("_gameCode",CruiseTestTeams.code()))
            .put(CruiseMirrorContinuation.VERIFY,true)
    }
    private fun frame(n:Long=1):CruiseFrame {
        val slots=JSONArray(listOf(1,2,2).mapIndexed{i,id->JSONObject().put("unit",id).put("action",i+1).put("identity",10001+id*100)})
        val battle=JSONObject().put("stageType","MIRROR_DUNGEON").put("controllerId",42).put("active",true)
            .put("liveControllers",1).put("controllerCount",1).put("round",2).put("turnKnown",true)
            .put("defenseComplete",true).put("slotCount",3).put("defenseSlots",slots)
        val save=JSONObject().put("type","Cruise.MirrorSave").put("floor",3).put("theme",1001)
            .put("clearedFloor",2).put("running",true).put("cleared",false).put("ended",false)
            .put("infinity",false).put("hard",false).put("dungeon",8)
        return CruiseFrame(23,n,1000+n*100,2100,1080,emptyList(),"battle",JSONObject()
            .put("models",JSONArray().put(save)).put("battle",battle).put("battleRosterDeferred",true).put("navigationSchema",1))
    }
    private fun sample(s:JSONObject,f:CruiseFrame)=CruiseMirrorContinuation.observe(s,f,f.elapsed)

    @Test fun explicitRestartChecksTwoGenerationsAndDefersOnlyTheRoster() {
        val s=state()
        sample(s,frame())
        sample(s,frame())
        assertFalse(CruisePlanRunner.navigationBattleReady(s,frame()))
        sample(s,frame(2))
        assertTrue(CruisePlanRunner.navigationBattleReady(s,frame(2)))
        assertTrue(CruisePlanRunner.readyForPlan(s,frame(2)))
        assertFalse(CruiseTeamChanges.checkTask(s,frame(2)))
        val next=frame(3)
        next.raw.getJSONObject("battle").put("controllerId",43)
        assertFalse(CruisePlanRunner.ownsNavigationBattle(s,next))
        next.raw.remove("battle")
        next.raw.put("battleRosterDeferred",false)
        sample(s,next)
        assertTrue(s.optBoolean("checkTeamChange"))
        next.raw.put("formations",JSONArray().put(CruiseTestTeams.row(2,CruiseTestTeams.code(2))))
        assertTrue(CruiseTeamChanges.checkTask(s,next))
        assertEquals("paused",s.getString("status"))
    }

    @Test fun timestampOnlyChangesCannotClaimAnOpeningHand() {
        val s=state()
        fun captured(n:Long,seq:Long)=frame(n).also{it.raw.put("capturedElapsed",it.elapsed)}.copy(generation=seq)
        sample(s,captured(1,1))
        sample(s,captured(2,1))
        assertFalse(s.has("checkpoint"))
        sample(s,captured(3,2))
        assertTrue(s.optBoolean("seenBattle"))
    }

    @Test fun onlyALiveMatchingControllerCanResumeAcrossAnEmptyCameraCut() {
        val s=state()
        sample(s,frame())
        sample(s,frame(2))
        fun gap(n:Long)=frame(n).also{it.raw.remove("battle")}
        CruisePlanRunner.observeCheckpoint(s,gap(3))
        CruisePlanRunner.observeCheckpoint(s,gap(4))
        assertFalse(s.getJSONObject("checkpoint").getBoolean("battleActive"))
        fun accepts(f:CruiseFrame)=CruisePlanRunner.ownsNavigationBattle(s,f)
        assertTrue(accepts(frame(5)))
        assertFalse(accepts(frame(5).also{it.raw.getJSONObject("battle").put("controllerId",43)}))
        assertFalse(accepts(frame(5).also{it.raw.getJSONObject("battle").put("liveControllers",2)}))
        assertFalse(accepts(frame(5).also{it.raw.put("lastUserInput",JSONObject().put("at",1420))}))
        assertFalse(accepts(frame(5).also{it.raw.getJSONArray("models").put(JSONObject().put("type","AskAfterDefeatBattlePopup"))}))
        assertFalse(accepts(frame(153)))
        assertFalse(accepts(frame(5).copy(pid=44)))
        CruisePlanRunner.observeCheckpoint(s,gap(5).also{it.raw.getJSONArray("models")
            .put(JSONObject().put("type","Dungeon.Mirror.MirrorDungeonUIManager"))})
        CruisePlanRunner.observeCheckpoint(s,gap(6))
        assertFalse(accepts(frame(7)))
    }

    @Test fun completedRunCannotSeedTheNextRoundsRejoin() {
        val s=state()
        sample(s,frame())
        sample(s,frame(2))
        assertTrue(s.has("checkpoint"))
        s.put("battleRejoin",JSONObject()).put("battleNetworkInterrupted",JSONObject())
        CruisePlanRunner.clearRound(s)
        assertFalse(s.has("battleRejoin"))
        assertFalse(s.has("battleNetworkInterrupted"))
        assertFalse(s.has("checkpoint"))
        assertFalse(CruisePlanRunner.navigationBattleReady(s,frame(3)))
    }

    @Test fun discardAndForeignPlansNeverClaimAnOpenHand() {
        for(s in listOf(state("Discard"),state("Claim"),state(job=AutomationJob.Experience),
            state().put("turns",2),state().put("pending",JSONObject()),state().put("status","paused"),
            state().put("prepareTeams",true),state().put("planStep",1),state().put("checkpoint",JSONObject()))) {
            sample(s,frame())
            sample(s,frame(2))
            assertFalse(s.optBoolean("seenBattle"))
        }
    }

    @Test fun neverTrustPartialStaleOrConflictingHands() {
        fun rejected(edit:(JSONObject)->Unit) {
            val s=state()
            for(n in 1L..2L)sample(s,frame(n).also{edit(it.raw)})
            assertFalse(s.has("checkpoint"))
        }
        rejected{it.getJSONObject("battle").put("stageType","STORY")}
        rejected{it.getJSONArray("models").getJSONObject(0).put("ended",true)}
        rejected{it.getJSONObject("battle").put("defenseComplete",false)}
        rejected{it.getJSONObject("battle").getJSONArray("defenseSlots").getJSONObject(0).put("identity",10102)}
        rejected{it.getJSONObject("battle").getJSONArray("defenseSlots").getJSONObject(0).put("identity",10701)}
        rejected{it.getJSONObject("battle").getJSONArray("defenseSlots").getJSONObject(0).put("action",3)}
        rejected{it.getJSONObject("battle").put("liveControllers",2)}
        val s=state()
        sample(s,frame())
        sample(s,frame(2).copy(pid=25))
        sample(s,frame(3).also{it.raw.put("displayEpoch",2)})
        sample(s,frame(4).also{it.raw.put("lastUserInput",JSONObject().put("at",1340))})
        CruiseMirrorContinuation.observe(s,frame(5),6000)
        assertFalse(s.has("checkpoint"))
    }
}
