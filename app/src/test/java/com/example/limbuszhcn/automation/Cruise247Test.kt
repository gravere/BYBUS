package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Cruise247Test {
    private val cfg=CruisePlanSettings(mirror=true,hard=true,saveRewards=false,weeklyBonus=0,maxModules=5)
    private val step=cfg.plan().steps.single()
    private fun state()=JSONObject().put("status","running").put("plan",cfg.plan().json())
        .put("mirrorFloor",4).put("mirrorClearedFloor",4)
        .put("lastInput",JSONObject().put("pid",7).put("purpose","plan_mirror_review").put("delivered",true))
        .put("mirrorRewardTx",JSONObject().put("pid",7).put("phase","review").put("at",1000)
            .put("before",57).put("cost",5).put("bonus",0).put("starlightCost",0).put("starBefore",2460))
    private fun run()=JSONObject().put("type","Cruise.MirrorSave").put("running",true).put("hard",true)
        .put("cleared",true).put("ended",true).put("floor",4).put("clearedFloor",4)
    private fun frame(r:JSONObject=run(),modules:Int=57)=CruiseFrame(8,2000,2000,1200,800,emptyList(),"entrance",
        JSONObject().put("models",JSONArray().put(r).put(JSONObject().put("type","MainUI.MirrorDungeonEntranceScrollUIPanel"))
            .put(JSONObject().put("type","Cruise.UserResources").put("modules",modules))))

    @Test fun lobbyDefaultIsNotMistakenForTheFetchedDungeonSave() {
        val s=state();CruiseMirrorRewards.restartUnsubmittedReview(s,8)
        val f=frame(run().put("running",false)).apply {
            raw.getJSONArray("models").remove(1)
        }
        assertTrue(CruiseMirrorRewards.validRestart(s,f,step,3000))
        assertTrue(s.has("mirrorRewardReviewRestart"));assertFalse(s.has("mirrorRewardTx"))
        assertEquals(0,s.optInt("planStep"));assertEquals(0,s.optInt("modulesUsed"))
    }
    @Test fun entranceWaitsForTheSavedFloorButStillHasABoundedDeadline() {
        val s=state();CruiseMirrorRewards.restartUnsubmittedReview(s,8)
        val missing=run().put("running",false).apply{remove("floor");remove("clearedFloor")}
        assertFalse(CruiseMirrorRewards.validRestart(s,frame(missing),step,3000))
        assertEquals("running",s.getString("status"))
        assertFalse(CruiseMirrorRewards.validRestart(s,frame(missing),step,120000))
        assertEquals("running",s.getString("status"))
        assertTrue(CruiseMirrorRewards.validRestart(s,frame(),step,121000))
        val stalled=JSONObject(s.toString())
        assertFalse(CruiseMirrorRewards.validRestart(stalled,frame(missing),step,123001))
        assertEquals("paused",stalled.getString("status"))
    }

    @Test fun restartingTheUnsubmittedReviewPreservesEvidenceAndRequiresSameCompletedRun() {
        val s=state();CruiseMirrorRewards.restartUnsubmittedReview(s,8)
        assertFalse(s.has("mirrorRewardTx"));assertEquals(7,s.getJSONObject("mirrorRewardReviewRestart").getInt("pid"))
        assertTrue(CruiseMirrorRewards.validRestart(s,frame(),step,2000))
        assertEquals(0,s.optInt("modulesUsed"));assertEquals(0,s.optInt("mirrorRoundsDone"))
        for(r in listOf(run().put("running",false),run().put("hard",false),run().put("clearedFloor",3))) {
            val copy=JSONObject(s.toString())
            assertFalse(CruiseMirrorRewards.validRestart(copy,frame(r),step,3000))
            assertEquals("paused",copy.getString("status"))
        }
        assertFalse(CruiseMirrorRewards.validRestart(s,frame(modules=52),step,3000))
    }
    @Test fun submittedUncertainAndUnfinishedClaimsNeverBecomeAReview() {
        val variants=listOf(state().apply{getJSONObject("mirrorRewardTx").put("phase","sent")},
            state().put("pending",JSONObject()),state().apply{getJSONObject("lastInput").put("purpose","plan_mirror_receive")},
            state().apply{getJSONObject("lastInput").put("delivered",false)},state().put("mirrorClearedFloor",3))
        for(s in variants) {
            val original=s.getJSONObject("mirrorRewardTx").toString()
            CruiseMirrorRewards.restartUnsubmittedReview(s,8)
            assertEquals(original,s.getJSONObject("mirrorRewardTx").toString());assertFalse(s.has("mirrorRewardReviewRestart"))
        }
    }
    @Test fun popupOwnershipCannotBeReplacedByMatchingWordsOrLayout() {
        val p=JSONObject().put("instance",20).put("receiveExpectedText","领取奖励？")
        val q=JSONObject().put("type","MainUI.TextOkUIPopup").put("description","领取奖励？").put("receive",3)
        val c=CruiseControl(3,"[Canvas]MirrorDungeonPanels/TextOkPopup Variant/Confirm",emptyList(),300.0,400.0)
        fun f(vararg m:JSONObject)=frame().copy(controls=listOf(c),raw=JSONObject().put("models",JSONArray(m.toList())))
        assertNull(CruiseMirrorRewards.receiveControl(f(q),p))
        q.put("confirmationOwner",21);assertNull(CruiseMirrorRewards.receiveControl(f(q),p))
        q.put("confirmationOwner",20);assertEquals(3,CruiseMirrorRewards.receiveControl(f(q),p)?.id)
        assertNull(CruiseMirrorRewards.receiveControl(f(q,q),p))
        q.put("description","领取其他奖励？");assertNull(CruiseMirrorRewards.receiveControl(f(q),p))
    }
}
