package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseParkedMirrorRecoveryTest {
    companion object {
        private const val OLD=110
        private const val NEW=330
        private const val PROFILE="test-profile"
        private const val RUN="0:-1:1004:false:false"
        private const val ARM=10000L
        private const val SLOT=14
        private const val MAP="Dungeon.Mirror.MirrorDungeonUIManager"
        private const val SAVE="Cruise.MirrorSave"
        private const val NODE="Dungeon.Mirror.Map.UI.MirrorDungeonNodeUI"
        private const val DIR="MainUI.MirrorDungeonEntranceScrollUIPanel"
        private val shapes=JSONObject(requireNotNull(CruiseParkedMirrorRecoveryTest::class.java
            .getResourceAsStream("/parked-mirror-route-real-shapes.json")).bufferedReader().use { it.readText() })
        private val known=FormationCode.write(Formation("test",(1..12).map { i ->
            FormationMember(i,10000+i*100+1,if(i<6)i else 0,listOf(0,0,0,0,0))
        }))
        private val changed=FormationCode.write(Formation("test",(1..12).map { i ->
            FormationMember(i,10000+i*100+2,if(i<6)i else 0,listOf(0,0,0,0,0))
        }))
    }
    private val wall=System.currentTimeMillis()
    private fun task(status: String="paused"): JSONObject {
        val opts=JSONObject().put("saveRewards",true).put("repeatUntilNoReward",false)
            .put("existingMirror","Continue").put("useRemainingStock",false)
            .put("strategy",JSONObject().put("themeRefreshLimit",0).put("convertRemainingPoints",false))
            .put("supply",JSONObject().put("boxes",false).put("lunacy",false))
        val plan=AutomationPlan(listOf(AutomationStep(AutomationJob.Mirror,1,opts)),AutomationBudget(5,0)).json()
            .put("profileId",PROFILE).put("repeat",false).put("maxLunacyRefills",0)
        val cp=JSONObject().put("pid",OLD).put("battle",0).put("battleActive",false)
            .put("mirrorRun",RUN).put("mirrorDungeon",8).put("lastInputAt",12).put("capturedAt",1900L)
        val scope=JSONObject().put("task","t").put("pid",OLD).put("run",RUN)
            .put("dungeon",8).put("floor",0).put("manualAt",12L).put("display",1)
            .put("epoch",1000L).put("capturedElapsed",1800L).put("modulesUsed",0)
            .put("moduleBank",105).put("observationSpent",70).put("packSpent",0)
            .put("accountStarlight",2637).put("runStarlight",2614)
        val team=JSONObject().put("_gameFormationId",SLOT).put("team_code",known).put("profileId",PROFILE)
        return JSONObject().put("id","t").put("status",status).put("turns",4).put("profileId",PROFILE)
            .put("checkpoint",cp).put(CruiseMirrorMapRecovery.SCOPE,scope).put("teamSnapshot",team)
            .put("plan",plan).put("planStep",0).put("completedInStep",0).put("modulesUsed",0)
            .put("observationSpent",70).put("refillsUsed",0)
    }
    private fun frame(scene:String,g:Long,at:Long,pid:Int=NEW,teamAt:Long=wall,
                      change: (JSONObject)->Unit={}): CruiseFrame {
        val shape=shapes.optJSONObject(scene)?.let { JSONObject(it.toString()) } ?: JSONObject()
        val controls=shape.optJSONArray("controls")?:JSONArray()
        val rows=shape.optJSONArray("models")?:JSONArray()
        rows.put(JSONObject().put("type","Cruise.UserResources").put("modules",105))
        val formation=JSONObject().put("id",SLOT).put("current",true).put("code",known)
        val battle=JSONObject().put("active",scene=="battle").put("controllerId",if(scene=="battle") 3001 else 0)
            .put("round",1).put("turnKnown",scene=="battle")
        val frame=JSONObject().put("status","observing").put("navigationSchema",1).put("focused",true)
            .put("privateDisplay",false).put("touchActive",false).put("displayTransition",false)
            .put("capturedElapsed",at).put("receivedElapsed",at).put("displayEpoch",if(pid==NEW)3 else 1)
            .put("pid",pid).put("generation",g).put("width",3096).put("height",2064)
            .put("models",rows).put("controls",controls).put("battle",battle).put("lastUserInput",
                JSONObject().put("at",if(pid==NEW)9200 else 12))
            .put("inventory",JSONObject().put("ready",true).put("starlight",2637).put("session","qa-$pid"))
            .put("formations",JSONArray().put(formation)).put("formationsAt",teamAt)
        change(frame)
        return requireNotNull(CruiseFrame.read(frame,at))
    }
    private fun row(raw:JSONObject,type:String):JSONObject =
        raw.getJSONArray("models").let { rows ->
            (0 until rows.length()).map(rows::getJSONObject).first { it.optString("type")==type }
        }
    private fun poll(s:JSONObject,f:CruiseFrame)=CruiseResume.next(s,f,f.elapsed)
    private fun arm(s:JSONObject,scene:String="stage",pid:Int=NEW) {
        assertTrue(CruiseResume.begin(s,frame(scene,10,ARM-100,pid),null,ARM))
        assertTrue(s.has(CruiseParkedMirrorRecovery.ATTEMPT))
    }
    private fun delivered(s:JSONObject,f:CruiseFrame,a:CruiseBattle.Action,now:Long=f.elapsed+20):JSONObject {
        val id="r-${f.generation}"
        assertEquals((f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0)+1,
            CruiseParkedMirrorRecovery.dispatchCutoff(s,f,a.control,a.purpose,now,id))
        val request=JSONObject().put("id",id).put("task","t").put("pid",f.pid).put("purpose",a.purpose)
            .put("path",a.control.path).put("control",a.control.id).put("generation",f.generation)
            .put("displayEpoch",f.raw.optLong("displayEpoch")).put("createdAt",now)
        assertNull(CruiseParkedMirrorRecovery.dispatchCutoff(s,f,a.control,a.purpose,now,id))
        return request
    }
    private fun ack(s:JSONObject,request:JSONObject,delivered:Boolean=true):Boolean {
        val at=request.getLong("createdAt")+30
        return CruiseParkedMirrorRecovery.receipt(s,request,JSONObject().put("id",request.getString("id"))
            .put("attempted",delivered).put("delivered",delivered).put("at",at),at+30)
    }
    private fun unchanged(s:JSONObject,checkpoint:String,scope:String) {
        assertEquals(checkpoint,s.getJSONObject("checkpoint").toString())
        assertEquals(scope,s.getJSONObject(CruiseMirrorMapRecovery.SCOPE).toString())
        assertEquals(4,s.getInt("turns"))
        assertEquals(0,s.getInt("modulesUsed"))
        assertEquals(70,s.getInt("observationSpent"))
        assertEquals(0,s.getInt("completedInStep"))
        assertFalse(s.has("expectedBattleEntry"))
    }

    @Test fun newProcessLegacyStageFindsTheOneOfficialDirectoryWithoutGrantingEntry() {
        val s=task()
        s.getJSONObject(CruiseMirrorMapRecovery.SCOPE).put("moduleBank",99)
        val cp=s.getJSONObject("checkpoint").toString()
        val scope=s.getJSONObject(CruiseMirrorMapRecovery.SCOPE).toString()
        arm(s)
        val stage=frame("stage",11,10450)
        assertNull(poll(s,stage))
        assertNull(poll(s,stage))
        val second=frame("stage",12,10900)
        val a=requireNotNull(poll(s,second))
        assertEquals(CruiseEntranceTargets.stageEntry(second,true),a.control)
        assertEquals("recover",a.purpose)
        assertNull(CruiseParkedMirrorRecovery.dispatchCutoff(s,second,a.control,"start",10910,"other"))
        assertNull(CruiseParkedMirrorRecovery.dispatchCutoff(s,second,a.control.copy(path="Fake"),a.purpose,10910,"other"))
        val q=delivered(s,second,a)
        assertNull(poll(s,frame("directory",13,11500))) // new page is not a delivery receipt
        assertTrue(ack(s,q))
        assertNull(poll(s,frame("directory",13,11600)))
        assertNull(poll(s,frame("directory",14,12100)))
        assertEquals("paused",s.getString("status"))
        assertTrue(s.getString("label").startsWith("已找到现有探索"))
        unchanged(s,cp,scope)
    }

    @Test fun ordinaryLobbyCanNavigateViaTheOfficialStageTabFirst() {
        fun lobby(g:Long,at:Long)=frame("stage",g,at) { raw ->
            val old=raw.getJSONArray("controls")
            raw.put("controls",JSONArray((0 until old.length()).map(old::getJSONObject)
                .filter { it.optString("navigationStageRoute").isEmpty() }))
            val models=raw.getJSONArray("models")
            for (i in 0 until models.length()) models.getJSONObject(i).also {
                if (it.optString("navigationPhase")=="Lobby") it.put("navigationSelected",true)
                if (it.optString("navigationPhase")=="Stage") it.put("navigationSelected",false)
            }
        }
        val s=task();arm(s)
        assertNull(poll(s,lobby(11,10450)))
        val second=lobby(12,10900)
        val action=requireNotNull(poll(s,second))
        assertEquals(CruiseEntranceTargets.bottomTab(second,"Stage"),action.control)
        assertTrue(ack(s,delivered(s,second,action)))
        assertNull(poll(s,lobby(13,11500))) // Never reissue an already chosen hop.
        val active=frame("stage",14,12000)
        assertNull(poll(s,active))
        assertEquals(CruiseEntranceTargets.stageEntry(active,true),poll(s,frame("stage",15,12500))?.control)
    }

    @Test fun sameProcessExplicitReturnToOfficialStageCanBrowse() {
        val s=task()
        arm(s,pid=OLD)
        assertNull(poll(s,frame("stage",11,10450,OLD)))
        assertNotNull(poll(s,frame("stage",12,10900,OLD)))
    }

    @Test fun absentOrUnchangedFrameAndNewManualTouchDoNotAuthorizeHop() {
        val s=task();arm(s);assertNull(poll(s,frame("stage",11,10450)))
        CruiseParkedMirrorRecovery.continuity(s,null,10700)
        assertNull(poll(s,frame("stage",12,10900)))
        assertNull(poll(s,frame("stage",13,11400) {
            it.put("lastUserInput",JSONObject().put("at",11000))
        }))
        assertEquals("paused",s.getString("status"))
        assertFalse(s.has(CruiseParkedMirrorRecovery.ATTEMPT))
    }

    @Test fun protectedUnknownAndDifferentSavedRunsCannotBeBrowsedOrAdopted() {
        for (type in listOf("MainUI.TextOkUIPopup","MirrorDungeonExitPopup","MirrorDungeonBattleRewardPopup",
            "MainUI.PurchaseEnkephalinModulePanel","MainUI.BattleResultUIPanel")) {
            val s=task();arm(s)
            for (g in 11L..12L) assertNull(poll(s,frame("stage",g,10000L+g*70) {
                it.getJSONArray("models").put(JSONObject().put("type",type))
            }))
            assertEquals(0,s.getJSONObject(CruiseParkedMirrorRecovery.ATTEMPT).getJSONObject("visited").length())
        }
        val s=task();arm(s)
        assertNull(poll(s,frame("stage",11,10450) { row(it,SAVE).put("theme",501) }))
        assertEquals("paused",s.getString("status"))
        assertEquals("探索进度不一致",s.getString("label"))
    }

    @Test fun matchingPreviouslySeenMapCannotReplaceOldCheckpointOrAuthorizeAnUnownedBattle() {
        for (scene in listOf("map","battle")) {
            val s=task()
            // Even a persisted map claim from a prior experiment is not authority.
            s.put("parkedMirrorMap", JSONObject().put("map","matched-looking-old-map").put("at",9000))
            arm(s,scene)
            val cp=s.getJSONObject("checkpoint").toString()
            val scope=s.getJSONObject(CruiseMirrorMapRecovery.SCOPE).toString()
            assertNull(poll(s,frame(scene,11,10450)))
            assertNull(poll(s,frame(scene,12,14100)))
            assertEquals("paused",s.getString("status"));unchanged(s,cp,scope)
        }
    }

    @Test fun protectedInterposedFrameCannotBridgeTwoIdenticalStageSamples() {
        val s=task();arm(s)
        assertNull(poll(s,frame("stage",11,10450)))
        val modal=frame("stage",12,10700) { it.getJSONArray("models")
            .put(JSONObject().put("type","MainUI.TextOkUIPopup")) }
        // The service saw this non-plannable snapshot without calling next().
        CruiseParkedMirrorRecovery.continuity(s,modal,10700)
        assertNull(poll(s,frame("stage",13,11100)))
        assertNotNull(poll(s,frame("stage",14,11500)))
    }

    @Test fun protectedDirectoryConfirmationAndNewPlanAreNeverClicked() {
        val s=task();arm(s,"directory")
        assertNull(poll(s,frame("directory",11,10450) { raw ->
            raw.getJSONArray("models").put(JSONObject().put("type","MirrorDungeonAskPopup"))
        }))
        assertEquals("paused",s.getString("status"))
        val changedPlan=task();arm(changedPlan)
        changedPlan.getJSONObject("plan").put("repeat",true)
        assertNull(poll(changedPlan,frame("stage",11,10450)))
        assertEquals("paused",changedPlan.getString("status"))
    }

    @Test fun rejectedHopCannotBeRetriedOrKeepNavigatingAndWrongReceiptDoesNotSettle() {
        val s=task();arm(s);assertNull(poll(s,frame("stage",11,10450)))
        val f=frame("stage",12,10900);val a=requireNotNull(poll(s,f))
        val request=delivered(s,f,a)
        assertFalse(CruiseParkedMirrorRecovery.receipt(s,request,JSONObject().put("id","wrong"),11100))
        assertNull(poll(s,frame("directory",13,11500)))
        assertTrue(ack(s,request,false))
        assertEquals("paused",s.getString("status"))
        assertFalse(s.has(CruiseParkedMirrorRecovery.ATTEMPT))
        assertNull(poll(s,frame("stage",14,12000)))
    }

    @Test fun frameTimeoutAndChangedHostSessionRetireTheAttemptWithoutInput() {
        val elapsed=task();arm(elapsed);assertNull(poll(elapsed,frame("stage",11,10450)))
        CruiseParkedMirrorRecovery.continuity(elapsed,null,51_000L)
        assertEquals("paused",elapsed.getString("status"))
        assertFalse(elapsed.has(CruiseParkedMirrorRecovery.ATTEMPT))
        val changed=task().put("hostSession","original");arm(changed)
        changed.put("hostSession","other")
        CruiseParkedMirrorRecovery.continuity(changed,frame("stage",11,10450),10450)
        assertEquals("paused",changed.getString("status"))
        assertFalse(changed.has(CruiseParkedMirrorRecovery.ATTEMPT))
    }

    @Test fun cannotQueueAGuestGestureThatWouldOutliveRouteWindow() {
        val s=task();arm(s)
        assertNull(poll(s,frame("stage",11,47900)))
        assertNull(poll(s,frame("stage",12,49000)))
        assertEquals("paused",s.getString("status"))
        assertFalse(s.has("pending"))
    }

    @Test fun failedRouteKeepsOriginalTeamFrozenForForeignGuest() {
        val s=task();arm(s)
        assertTrue(CruiseParkedMirrorRecovery.holdsFrozenTeam(s,frame("stage",11,10450)))
        assertNull(poll(s,frame("map",12,11000)))
        assertEquals("paused",s.getString("status"))
        assertTrue(CruiseParkedMirrorRecovery.holdsFrozenTeam(s,frame("stage",13,11500)))
        assertFalse(CruiseParkedMirrorRecovery.holdsFrozenTeam(s,frame("stage",13,11500,OLD)))
    }

    @Test fun inRunLootAndOldPendingOperationAreNeverReclassifiedAsNavigation() {
        val s=task();arm(s)
        assertNull(poll(s,frame("loot",11,10450)))
        assertNull(poll(s,frame("loot",12,11000)))
        assertEquals(0,s.getJSONObject(CruiseParkedMirrorRecovery.ATTEMPT).getJSONObject("visited").length())
        val blocked=task().put("shopTransaction",JSONObject())
        assertTrue(CruiseResume.begin(blocked,frame("stage",10,ARM-100),null,ARM))
        assertFalse(blocked.has(CruiseParkedMirrorRecovery.ATTEMPT))
    }

    @Test fun pauseAndAutomaticTakeoverCannotStartOrRenewParkedRoute() {
        val s=task();arm(s)
        s.put("status","paused")
        assertNull(CruiseParkedMirrorRecovery.next(s,frame("stage",11,10450),10450))
        val interrupted=task();arm(interrupted)
        assertFalse(CruiseResume.begin(interrupted,frame("stage",11,10450),null,10460,automatic=true))
        assertEquals("paused",interrupted.getString("status"))
        assertFalse(interrupted.has(CruiseParkedMirrorRecovery.ATTEMPT))
    }
}
