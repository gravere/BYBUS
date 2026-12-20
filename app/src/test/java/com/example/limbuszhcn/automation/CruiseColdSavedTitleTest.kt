package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Synthetic task IDs; control/model shapes are from actual typed title and retained F1 captures. */
class CruiseColdSavedTitleTest {
    private val oldPid=11652
    private val newPid=20151
    private val id="saved-task-15"
    private val profile="original-profile"
    private val run="0:-1:1004:false:false"
    private val path="[Script]LoginSceneManager/[Canvas]/[Trigger]TouchArea"
    private val control=CruiseControl(490312,path,emptyList(),1519.1,1504.66,"login_start")

    private fun state():JSONObject {
        val options=JSONObject().put("saveRewards",true).put("repeatUntilNoReward",false)
            .put("existingMirror","Continue").put("useRemainingStock",false)
            .put("strategy",JSONObject().put("themeRefreshLimit",0).put("convertRemainingPoints",false))
            .put("supply",JSONObject().put("boxes",false).put("lunacy",false))
        val plan=AutomationPlan(listOf(AutomationStep(AutomationJob.Mirror,1,options)),AutomationBudget(5,0)).json()
            .put("repeat",false).put("maxLunacyRefills",0).put("profileId",profile)
        val scope=JSONObject().put("task",id).put("pid",oldPid).put("run",run).put("dungeon",8).put("floor",0)
            .put("display",1).put("epoch",1380L).put("capturedElapsed",1511L).put("manualAt",0L)
            .put("modulesUsed",0).put("moduleBank",99).put("observationSpent",70).put("packSpent",0)
            .put("accountStarlight",2637)
        val checkpoint=JSONObject().put("pid",oldPid).put("battleActive",false).put("battle",0)
            .put("mirrorRun",run).put("mirrorDungeon",8).put("lastInputAt",0)
        return JSONObject().put("id",id).put("profileId",profile).put("status","paused").put("planStep",0)
            .put("completedInStep",0).put("plan",plan).put("turns",4).put("modulesUsed",0)
            .put("observationSpent",70).put("checkpoint",checkpoint).put(CruiseMirrorMapRecovery.SCOPE,scope)
    }

    private fun frame(at:Long=1900L,g:Long=70L,pid:Int=newPid,epoch:Int=2,owner:Int=490298,
                      title:CruiseControl=control,manual:Any?=null,privateDisplay:Boolean=false,draws:Long=g):CruiseFrame {
        fun row(c:CruiseControl)=JSONObject().put("id",c.id).put("role",c.role)
            .put("path",JSONArray(c.path.split('/'))).put("enabled",true).put("located",true)
            .put("centered",true).put("x",c.x).put("y",c.y)
        val cache=title.copy(id=91,path="[Script]LoginSceneManager/[Canvas]/Button_AllCacheClear",role="")
        val account=title.copy(id=92,path="[Script]LoginSceneManager/[Canvas]/Button_SwitchAccount",role="")
        val controls=listOf(cache,account,title)
        val raw=JSONObject().put("status","observing").put("navigationSchema",1).put("pid",pid)
            .put("generation",g).put("width",3096).put("height",2064).put("displayEpoch",epoch)
            .put("capturedElapsed",at).put("receivedElapsed",at+20L).put("focused",!privateDisplay)
            .put("privateDisplay",privateDisplay).put("displayFrames",draws).put("displayLastFrameElapsed",at)
            .put("touchActive",false).put("displayTransition",false)
            .put("controls",JSONArray(controls.map(::row))).put("models",JSONArray()
                .put(JSONObject().put("type","Cruise.Localization")).put(JSONObject()
                    .put("type","LoginSceneManager").put("instance",owner).put("inputReady",true)))
        if(manual!=null)raw.put("lastUserInput",JSONObject().put("at",manual).put("path",""))
        return CruiseFrame(pid,g,at+20L,3096,2064,controls,"typed-title",raw)
    }

    private fun begin(s:JSONObject=state(),f:CruiseFrame=frame(),automatic:Boolean=false):JSONObject {
        assertTrue(CruiseResume.begin(s,f,null,2000L,automatic))
        return s
    }
    private fun tick(s:JSONObject,f:CruiseFrame)=CruiseResume.next(s,f,f.elapsed)
    // Run this regression against unpatched binaries too, where send used only manualCutoff.
    private fun cut(s:JSONObject,f:CruiseFrame,c:CruiseControl=control,p:String="plan_login"):Long? {
        val gate=CruiseMirrorMapRecovery::class.java.methods.singleOrNull{it.name=="dispatchCutoff"}
        return if(gate==null)CruiseMirrorMapRecovery.manualCutoff(s,f)
        else gate.invoke(CruiseMirrorMapRecovery,s,f,c,p,f.elapsed+1) as? Long
    }
    private fun scope(s:JSONObject)=s.getJSONObject(CruiseMirrorMapRecovery.SCOPE)
    private fun ready(s:JSONObject):CruiseFrame {
        assertNull(tick(s,frame(2120,72)))
        val f=frame(2480,72) // same UI generation, independently captured evidence.
        val a=tick(s,f)
        assertEquals("plan_login",a?.purpose)
        assertEquals(control,a?.control)
        return f
    }

    @Test fun replacementPidWithoutManualInputCanDispatchOneExactProvedTitleButNoGameplay() {
        val s=begin()
        val old=scope(s).toString()
        val f=ready(s)
        assertNull(CruiseMirrorMapRecovery.manualCutoff(s,f))
        for(p in listOf("start","select","plan_battle_entry","plan_observation_confirm","plan_mirror_reward_claim",
            "plan_existing_discard","recover"))assertNull(p,cut(s,f,p=p))
        assertNull(cut(s,f,c=control.copy(path=control.path.replace("TouchArea","Other"))))
        assertEquals(1900L,cut(s,f))
        assertNull(cut(s,f))
        assertNull(tick(s,frame(2820,79)))
        assertEquals(old,scope(s).toString())
        assertFalse(s.has("battleRejoin"))
        assertEquals(4,s.getInt("turns"))
        assertEquals(70,s.getInt("observationSpent"))
    }

    @Test fun repeatedSnapshotAloneIsNotASecondCapture() {
        val s=begin()
        val one=frame(2120,71)
        assertNull(tick(s,one));assertNull(tick(s,one))
        assertNull(tick(s,frame(2120,73)))
        assertNull(cut(s,one))
        val later=frame(2440,74)
        assertEquals("plan_login",tick(s,later)?.purpose)
        assertEquals(1900L,cut(s,later))
    }

    @Test fun newerPrivateDisplayCaptureRequiresAnotherRenderedFrame() {
        val s=begin(f=frame(privateDisplay=true))
        assertNull(tick(s,frame(2120,72,privateDisplay=true,draws=81)))
        assertNull(tick(s,frame(2480,73,privateDisplay=true,draws=81)))
        val second=frame(2780,74,privateDisplay=true,draws=82)
        assertEquals("plan_login",tick(s,second)?.purpose)
        assertEquals(1900L,cut(s,second))
    }

    @Test fun anyFreshBlankTargetManualMarkerRetiresAuthorization() {
        val duringArm=begin(f=frame(manual=1890L))
        assertNull(tick(duringArm,frame(2120,72)))
        assertNull(tick(duringArm,frame(2480,73)))
        assertNull(cut(duringArm,frame(2480,73)))
        val s=begin()
        assertNull(tick(s,frame(2120,72)))
        assertNull(tick(s,frame(2480,73,manual=2200L)))
        assertNull(tick(s,frame(2780,74)))
        assertNull(tick(s,frame(3100,75)))
        assertNull(cut(s,frame(3100,75)))
        val last=begin()
        val settled=ready(last)
        val changed=frame(settled.elapsed-20,settled.generation,manual=2400L)
        assertNull(cut(last,changed))
        assertNull(cut(last,settled))
        assertEquals(0L,scope(last).getLong("manualAt"))
    }

    @Test fun automaticRecoveryAndUnverifiedProfilesCannotArm() {
        for(s in listOf(begin(automatic=true),begin(state().put("profileId","different")),
            begin(state().put("observationSpent",71)),begin(state().put("modulesUsed",1)),
            begin(state().put("pending",JSONObject().put("purpose","plan_login").put("pid",oldPid).put("id","old"))),
            begin(state().put("shopTransaction",JSONObject())))) {
            assertNull(tick(s,frame(2120,72)))
            assertNull(tick(s,frame(2480,73)))
            assertNull(cut(s,frame(2480,73)))
        }
    }

    @Test fun uncertainOwnerPathModelFocusOrEpochNeverApprovesTitle() {
        val variants=listOf<() -> CruiseFrame>(
            { frame(2480,73,owner=0) },{ frame(2480,73,owner=38) },{ frame(2480,73,epoch=3) },
            { frame(2480,73,pid=1111) },{ frame(2480,73,title=control.copy(id=123)) },
            { frame(2480,73,title=control.copy(path="Other/TouchArea")) },
            { frame(2480,73).also{it.raw.put("displayTransition",true)} },
            { frame(2480,73).also{it.raw.remove("displayTransition")} },
            { frame(2480,73).also{it.raw.put("displayTransition","false")} },
            { frame(2480,73).also{it.raw.remove("touchActive")} },
            { frame(2480,73).also{it.raw.put("touchActive","false")} },
            { frame(2480,73).also{it.raw.put("touchActive",true)} },
            { frame(2480,73).also{it.raw.put("focused",false)} },
            { frame(2480,73).also{it.raw.getJSONArray("models").put(JSONObject().put("type","MainUI.MirrorDungeonRewardPopup_Season4"))} },
            { frame(2480,73).also{it.raw.getJSONArray("controls").getJSONObject(2).put("centered",false)} },
            { frame(2480,73).also{val a=it.raw.getJSONArray("controls");a.put(JSONObject(a.getJSONObject(2).toString()))} })
        for(make in variants) {
            val s=begin()
            assertNull(tick(s,frame(2120,72)))
            val f=make()
            assertNull(tick(s,f))
            assertNull(cut(s,f))
        }
    }

    @Test fun losingLiveEvidenceBetweenSamplesRestartsThePair() {
        val s=begin()
        assertNull(tick(s,frame(2120,72)))
        assertNull(tick(s,frame(2300,73).also{it.raw.put("truncated",true)}))
        assertNull(tick(s,frame(2480,74)))
        assertEquals("plan_login",tick(s,frame(2780,75))?.purpose)
    }

    @Test fun interposedNonTitleSurfaceRestartsPairEvenWithinTitleWindow() {
        val s=begin()
        assertNull(tick(s,frame(2120,72)))
        val modal=frame(2300,73).copy(scene="modal",controls=emptyList())
        modal.raw.put("controls",JSONArray()).put("models",JSONArray().put(
            JSONObject().put("type","MainUI.MirrorDungeonRewardPopup_Season4")))
        assertNull(tick(s,modal))
        val returned=frame(2480,74)
        assertNull(tick(s,returned))
        assertNull(cut(s,returned))
        val second=frame(2770,75)
        assertEquals("plan_login",tick(s,second)?.purpose)
        assertEquals(1900L,cut(s,second))
    }

    @Test fun blankManualOnAnInterposedNonTitleSurfaceRetiresTitleAttempt() {
        val s=begin()
        assertNull(tick(s,frame(2120,72)))
        val unloading=frame(2300,73,manual=2250L).copy(scene="unloading",controls=emptyList())
        unloading.raw.put("controls",JSONArray()).put("models",JSONArray())
        assertNull(tick(s,unloading))
        assertNull(tick(s,frame(2480,74)))
        assertNull(tick(s,frame(2770,75)))
        assertNull(cut(s,frame(2770,75)))
    }

    @Test fun expiredExplicitTitleAttemptCannotStartWithLaterHealthySamples() {
        val s=begin()
        assertNull(tick(s,frame(11200,90)))
        assertNull(tick(s,frame(11500,91)))
        assertNull(cut(s,frame(11500,91)))
    }

    @Test fun titleAdmissionIsNotSafeMapRebindAndPreservesReceiptsAndBudget() {
        val s=begin()
        val f=ready(s)
        assertEquals(1900L,cut(s,f))
        val lobby=frame(2810,74).copy(scene="lobby",controls=emptyList())
        lobby.raw.put("models",JSONArray().put(JSONObject().put("type","Cruise.UserResources").put("modules",99)))
        assertNull(cut(s,lobby,p="plan_battle_entry"))
        s.put("status","running")
        assertTrue(CruiseMirrorMapRecovery.pauseIfUnsafe(s,lobby))
        assertEquals("paused",s.optString("status"))
        assertEquals(oldPid,scope(s).getInt("pid"))
        assertEquals(4,s.getInt("turns"))
        assertEquals(0,s.getInt("modulesUsed"))
        assertEquals(70,s.getInt("observationSpent"))
    }
}