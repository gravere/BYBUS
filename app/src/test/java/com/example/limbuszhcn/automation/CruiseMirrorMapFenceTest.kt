package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseMirrorMapFenceTest {
    private val pid=28825
    private val stateId="resume"
    private val key="sameMirrorMapScope"
    private fun task():JSONObject {
        val picks=JSONObject()
        val strategy=JSONObject().put("themeRefreshLimit",0).put("convertRemainingPoints",false).put("picks",picks)
        val options=JSONObject().put("saveRewards",true).put("repeatUntilNoReward",false)
            .put("existingMirror","Continue").put("useRemainingStock",false).put("strategy",strategy)
            .put("supply",JSONObject().put("boxes",false).put("lunacy",false))
        val plan=JSONObject().put("repeat",false).put("maxLunacyRefills",0).put("steps",JSONArray()
            .put(JSONObject().put("job","Mirror").put("count",1).put("options",options)))
        val scope=JSONObject().put("task",stateId).put("pid",pid).put("dungeon",8).put("floor",0)
            .put("modulesUsed",0).put("observationSpent",70).put("packSpent",0).put("moduleBank",99)
            .put("manualAt",1000L).put("capturedElapsed",4000L)
        return JSONObject().put("id",stateId).put("status","running").put("plan",plan).put("modulesUsed",0)
            .put("observationSpent",70).put(key,scope)
    }
    private fun options(s:JSONObject)=s.getJSONObject("plan").getJSONArray("steps")
        .getJSONObject(0).getJSONObject("options")
    private fun frame(account:Any?=null,run:Any?=null,fresh:Boolean=true,manual:Any?=1000L,
                      modules:Int?=99):CruiseFrame {
        val raw=JSONObject().put("pid",pid).put("generation",20L).put("capturedElapsed",5000L)
            .put("capturedMs",5000L)
        if(manual!=null)raw.put("lastUserInput",JSONObject().put("at",manual))
        if(account!=null)raw.put("inventory",JSONObject().put("ready",true)
            .put("session",if(fresh)"${pid}-session" else "123-old")
            .put("sampledAt",4000L).put("starlight",account))
        val rows=JSONArray()
        if(run!=null)rows.put(JSONObject().put("type","Cruise.MirrorSave").put("running",true)
            .put("dungeon",8).put("floor",0).put("totalStarlight",run))
        if(modules!=null)rows.put(JSONObject().put("type","Cruise.UserResources").put("modules",modules))
        raw.put("models",rows)
        return CruiseFrame(pid,20L,5000L,3096,2064,emptyList(),"fixture",raw)
    }
    @Test fun supplyStateAloneActivatesTheSupplyPlannerButDoesNotCrossTheScopeFence() {
        val s=task().put("supplyState",JSONObject().put("mode","mirror"))
        assertTrue(CruiseSupply.pending(s));assertTrue(CruiseMirrorMapRecovery.pauseIfUnsafe(s,frame()))
        assertTrue(s.has("supplyState"));assertFalse(s.has("pending"))
        assertEquals(0,s.getInt("modulesUsed"));assertEquals(70,s.getInt("observationSpent"))
    }
    @Test fun paidPackOrRestartPermissionsAndMalformedBudgetsCannotEnterThisScope() {
        for(k in listOf("packBudget","restartLimit")) {
            for(v in listOf(20,-1,"20","0",0.0)) {
                val s=task();options(s).getJSONObject("strategy").getJSONObject("picks").put(k,v)
                assertTrue("$k=$v",CruiseMirrorMapRecovery.pauseIfUnsafe(s,frame()))
            }
        }
        for(explicit in listOf(false,true)) {
            val s=task()
            if(explicit)options(s).getJSONObject("strategy").getJSONObject("picks").put("packBudget",0).put("restartLimit",0)
            assertFalse(CruiseMirrorMapRecovery.pauseIfUnsafe(s,frame()))
        }
        val paid=task();options(paid).getJSONObject("strategy").put("spendStartStarlight",true)
        assertTrue(CruiseMirrorMapRecovery.pauseIfUnsafe(paid,frame()))
        assertTrue(CruiseMirrorMapRecovery.pauseIfUnsafe(task().put("packSpent",20),frame()))
    }
    @Test fun aLateTouchClosesTheScopeEvenBeforeTheGenericServiceTouchLoopRuns() {
        assertFalse(CruiseMirrorMapRecovery.pauseIfUnsafe(task(),frame(manual=null)))
        assertFalse(CruiseMirrorMapRecovery.pauseIfUnsafe(task(),frame(manual=1000L)))
        assertTrue(CruiseMirrorMapRecovery.pauseIfUnsafe(task(),frame(manual=1001L)))
        assertTrue(CruiseMirrorMapRecovery.pauseIfUnsafe(task(),frame(manual="1001")))
        assertTrue(CruiseMirrorMapRecovery.pauseIfUnsafe(task(),frame(manual=5001L)))
    }
    @Test fun missingOrStaleStarsAreNotADebitAndDoNotBlockOrdinaryBattleFrames() {
        val s=task()
        assertFalse(CruiseMirrorMapRecovery.pauseIfUnsafe(s,frame(account=2637,run=2614)))
        val scope=s.getJSONObject(key)
        assertEquals(2637,scope.getInt("accountStarlight"));assertEquals(2614,scope.getInt("runStarlight"))
        assertFalse(CruiseMirrorMapRecovery.pauseIfUnsafe(s,frame(modules=null,manual=null)))
        assertFalse(CruiseMirrorMapRecovery.pauseIfUnsafe(s,frame(account=42,fresh=false,run=2614)))
        assertFalse(CruiseMirrorMapRecovery.pauseIfUnsafe(s,frame(account="42",run="0")))
        assertFalse(CruiseMirrorMapRecovery.pauseIfUnsafe(s,frame(account=2638,run=2614)))
    }
    @Test fun aTypedDebitInEitherIndependentLedgerOrModuleBankClosesTheScope() {
        fun primed():JSONObject=task().also {
            assertFalse(CruiseMirrorMapRecovery.pauseIfUnsafe(it,frame(account=2637,run=2614)))
        }
        for(f in listOf(frame(account=2636,run=2614),frame(account=2637,run=2613),frame(modules=98))) {
            val s=primed()
            assertTrue(CruiseMirrorMapRecovery.pauseIfUnsafe(s,f));assertEquals("paused",s.getString("status"))
            assertFalse(s.has("mirrorRewardTx"));assertFalse(s.has("pending"))
        }
    }
}
