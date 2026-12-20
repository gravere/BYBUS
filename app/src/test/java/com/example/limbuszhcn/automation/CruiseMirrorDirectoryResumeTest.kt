package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusMirrorDirectoryEvidence
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseMirrorDirectoryResumeTest {
    private val root="[Canvas]RatioMainUI/[Rect]PanelRoot/[UIPanel]MirrorDungeonEntranceScrollUIPanel(Clone)/"
    private val side=CruiseControl(-35138,root+"button_enter",listOf("进入"),2681.14,1361.21,"")
    private val tile=CruiseControl(-32950,root+"Prefab_MirrorDungeonEntranceItemView/[Rect]Selectable/[Button]Stage Frame",
        emptyList(),1555.22,996.912,"")
    private val confirm=CruiseControl(-32955,root+"[Rect]CheckPopup/PanelGroup/PopupBase/Container/[Script]ReEntryPanel/[Button]ConfirmReEnter",
        emptyList(),40.0,60.0,"")
    private val panel=-32892
    private fun save(tp:String, running:Boolean)=JSONObject().put("type",tp).put("running",running)
        .put("ended",false).put("cleared",false).put("hard",false).put("infinity",false)
        .put("floor",0).put("clearedFloor",-1).put("theme",if(running)1004 else 0)
    private fun witnessed(c:CruiseControl)=JSONObject().put("id",c.id)
        .put("path",JSONArray(c.path.split('/'))).put("enabled",true).put("located",true).put("centered",true)
    private fun evidence(confirming:Boolean=false)=save("",true).apply{remove("type")}
        .put("schema",1).put("panel",panel).put("item",-32930).put("dungeon",8)
        .put("review",if(confirming)0 else side.id).put("confirm",if(confirming)confirm.id else 0)
    private fun frame(g:Long,t:Long,proof:JSONObject?=evidence(),showConfirm:Boolean=false,
        extra:JSONObject?=null,controls:List<CruiseControl> = if(showConfirm)listOf(confirm)else listOf(tile,side),
        running:Boolean=proof!=null&&!showConfirm):CruiseFrame {
        val entrance=save("MainUI.MirrorDungeonEntranceScrollUIPanel",running)
            .put("instance",panel).put("enter",tile.id)
        if(showConfirm)entrance.put("resumeConfirm",confirm.id)
        if(proof!=null)entrance.put("existingDirectory",proof)
        val models=JSONArray().put(save("Cruise.MirrorSave",running)).put(entrance)
        if(extra!=null)models.put(extra)
        val raw=JSONObject().put("focused",true).put("capturedElapsed",t).put("displayEpoch",1)
            .put("navigationSchema",1).put("models",models).put("controls",JSONArray(controls.map(::witnessed)))
            .put("pid",28825).put("generation",g)
        return CruiseFrame(28825,g,t,3096,2064,controls,"md8",raw)
    }
    private fun task():JSONObject {
        val anchor=JSONObject().put("scene","prior-battle").put("pid",18577).put("battle",1782540)
            .put("battleActive",true).put("battleRound",2).put("mirrorRun","0:-1:1004:false:false")
            .put("lastInputAt",1000L).put("step",0).put("completed",0)
        return JSONObject().put("id","resume").put("status","recovering").put("planStep",0).put("completedInStep",0)
            .put("plan",AutomationPlan(listOf(AutomationStep(AutomationJob.Mirror,1)),AutomationBudget(5,0)).json())
            .put("battleRejoin",anchor).put("resumeStartedAt",2000L).put("resumeTouchAt",1900L)
            .put("turns",8).put("modulesUsed",0).put("recoverySteps",0)
    }
    private fun tick(task:JSONObject,frame:CruiseFrame)=CruiseResume.next(task,frame,frame.elapsed)
    @Test fun realReadbackSubsetWithNoProofMustNotOpenEitherEnterControl() {
        val s=task()
        repeat(4){i->assertNull(tick(s,frame(105L+i,2600L+600L*i,null)))}
        assertEquals("recovering",s.getString("status"));assertEquals(0,s.getInt("recoverySteps"))
        assertEquals(8,s.getInt("turns"));assertEquals(0,s.getInt("modulesUsed"))
    }
    @Test fun directoryEvidenceDoesNotClickGenericEnterAgainstAnEmptyLedger() {
        val s=task()
        val f=frame(105,2600,running=false)
        assertFalse(LimbusMirrorDirectoryEvidence.matches(s,f.raw,side.id,side.path))
        assertNull(tick(s,f))
        assertNull(tick(s,frame(119,3200,running=false)))
        assertEquals(0,s.getInt("recoverySteps"))
    }
    @Test fun matchingLedgersAndBoundSideReviewOpenOnlyOnce() {
        val s=task()
        assertNull(tick(s,frame(105,2600)))
        val a=tick(s,frame(119,3200))
        assertEquals(side,a?.control);assertEquals(LimbusMirrorDirectoryEvidence.PURPOSE,a?.purpose)
        assertNull(tick(s,frame(127,3800)))
        assertEquals(1,s.getInt("recoverySteps"));assertEquals("recovering",s.getString("status"))
        assertEquals(8,s.getInt("turns"));assertEquals(0,s.getInt("modulesUsed"))
    }
    @Test fun reviewAndConfirmedReentryAreTwoDifferentModelAndPathFences() {
        val s=task();assertNull(tick(s,frame(105,2600)))
        assertEquals(side,tick(s,frame(119,3200))?.control)
        val ask=JSONObject().put("type","MirrorDungeonAskPopup").put("resume",confirm.id)
        assertNull(tick(s,frame(120,3800,evidence(true),true,ask)))
        assertEquals(confirm,tick(s,frame(124,4400,evidence(true),true,ask))?.control)
        assertNull(tick(s,frame(128,5000,evidence(true),true,ask)))
        assertEquals(2,s.getInt("recoverySteps"));assertEquals(0,s.getInt("modulesUsed"))
    }
    @Test fun wrongOwnerStateDungeonOrCurrentRunFailsClosedOnBothHostAndGuest() {
        val bad=listOf(evidence().put("panel",123),evidence().put("dungeon",9),evidence().put("theme",1011),
            evidence().put("floor",1),evidence().put("ended",true),evidence().put("cleared",true),
            evidence().put("review",tile.id),evidence().put("hard",true),evidence().put("infinity",true),
            evidence().put("theme","1004"),evidence().put("clearedFloor",-1.1))
        for(p in bad){
            val s=task();s.getJSONObject("battleRejoin").put("mirrorDungeon",8)
            assertNull(tick(s,frame(105,2600,p)))
            val f=frame(119,3200,p)
            assertNull(tick(s,f))
            assertFalse(LimbusMirrorDirectoryEvidence.matches(s,f.raw,side.id,side.path))
        }
        val s=task()
        val f=frame(130,3800)
        f.raw.getJSONArray("models").put(0,save("Cruise.MirrorSave",true).put("theme",1009))
        assertFalse(LimbusMirrorDirectoryEvidence.matches(s,f.raw,side.id,side.path))
    }
    @Test fun protectedPopupDifferentHitTargetOrNewManualInputCannotBeIgnored() {
        val s=task()
        val f=frame(119,3200)
        assertTrue(LimbusMirrorDirectoryEvidence.matches(s,f.raw,side.id,side.path))
        assertFalse(LimbusMirrorDirectoryEvidence.matches(s,f.raw,tile.id,tile.path))
        val evt=JSONObject().put("type","ChoiceEvent.ChoiceEventController").put("active",true)
        assertFalse(LimbusMirrorDirectoryEvidence.matches(s,frame(119,3200,extra=evt).raw,side.id,side.path))
        val reward=JSONObject().put("type","MainUI.MirrorDungeonRewardPopup_Season4")
        assertFalse(LimbusMirrorDirectoryEvidence.matches(s,frame(119,3200,extra=reward).raw,side.id,side.path))
        f.raw.put("lastUserInput",JSONObject().put("at",2650L))
        assertFalse(LimbusMirrorDirectoryEvidence.matches(s,f.raw,side.id,side.path))
        assertNull(tick(s,f));assertEquals("paused",s.getString("status"))
    }
    @Test fun reviewConsumedTokenCannotAuthorizeAnotherClickOrNewBattle() {
        val s=task()
        assertNull(tick(s,frame(105,2600)))
        assertNotNull(tick(s,frame(119,3200)))
        val liveMap=CruiseControl(-20001,"Map/MirrorDungeonNodeUI_ScrollRect (0)/Node",emptyList(),400.0,300.0,"")
        fun map(g:Long,t:Long)=frame(g,t,null,controls=listOf(liveMap)).also{
            it.raw.put("models",JSONArray().put(save("Dungeon.Mirror.MirrorDungeonUIManager",true)))
        }
        assertNull(tick(s,map(129,3800)))
        assertNull(tick(s,map(139,4400)))
        assertEquals("paused",s.getString("status"));assertEquals(8,s.getInt("turns"));assertEquals(0,s.getInt("modulesUsed"))
    }

    private val directoryBack=CruiseControl(-35360,root+"[Button]Back",emptyList(),152.0,103.0,"")
    private val banner=CruiseControl(-283976,"[Canvas]RatioMainUI/[Rect]Stage/[Button]EnterMirrorDungeon/[Rect]Items/[Button]DungeonBanner",emptyList(),203.0,144.0,"")
    private fun browseTask()=task().put("inputEpochStartedAt",2000L)
    private fun ui(g:Long,t:Long,inDirectory:Boolean, ledger:JSONObject?=null):CruiseFrame {
        val cs=if(inDirectory)listOf(directoryBack,tile,side,banner)else listOf(banner)
        val f=frame(g,t,proof=null,controls=cs)
        fun empty(type:String)=JSONObject().put("type",type).put("running",false).put("cleared",false)
            .put("ended",false).put("theme",0).put("floors",0)
        val models=JSONArray().put(ledger?:empty("Cruise.MirrorSave")).put(JSONObject()
            .put("type","MainUI.LowerMenuButtonSlot").put("navigationPhase","Stage").put("navigationSelected",true))
        if(inDirectory) models.put(empty("MainUI.MirrorDungeonEntranceScrollUIPanel").put("instance",panel).put("enter",tile.id))
        f.raw.put("models",models)
        val visible=f.raw.getJSONArray("controls")
        for(i in 0 until visible.length())visible.getJSONObject(i).apply {
            if(getInt("id")==directoryBack.id)put("navigationReachable",true)
            if(getInt("id")==banner.id)put("navigationStageRoute","MirrorDirectory").put("navigationReachable",!inDirectory)
        }
        return f
    }
    private fun sentBack(s:JSONObject):JSONObject {
        assertNull(tick(s,ui(105,2600,true)))
        assertEquals(directoryBack,tick(s,ui(119,3200,true))?.control)
        val receipt=JSONObject().put("purpose",LimbusMirrorDirectoryEvidence.REFRESH).put("pid",28825)
            .put("epoch",2000L).put("generation",119L).put("at",3350L).put("attempted",true).put("delivered",true)
        s.put("lastInput",receipt);return receipt
    }
    @Test fun blankCatalogCanRefreshOnceWithoutEnteringAnyDungeonOrChangingEconomy() {
        val s=browseTask();sentBack(s)
        assertTrue(LimbusMirrorDirectoryEvidence.refresh(s,ui(120,3250,true).raw,directoryBack.id,directoryBack.path,true))
        assertFalse(LimbusMirrorDirectoryEvidence.refresh(s,ui(120,3250,true).raw,side.id,side.path,true))
        val ledger=save("Cruise.MirrorSave",true)
        assertNull(tick(s,ui(130,3800,false,ledger)))
        val a=tick(s,ui(145,4400,false,ledger))
        assertEquals(banner,a?.control);assertEquals(LimbusMirrorDirectoryEvidence.REFRESH,a?.purpose)
        assertTrue(LimbusMirrorDirectoryEvidence.refresh(s,ui(146,4420,false,ledger).raw,banner.id,banner.path,true))
        repeat(4){i->assertNull(tick(s,ui(150L+i,5000L+600L*i,true)))}
        assertEquals(2,s.getInt("recoverySteps"));assertEquals(0,s.getInt("modulesUsed"));assertEquals(8,s.getInt("turns"))
        assertEquals(0,s.getInt("completedInStep"));assertFalse(s.has("mirrorRewardTx"))
        assertEquals("recovering",s.getString("status"))
    }
    @Test fun ordinaryDirectoryCannotBeOpenedByLastFailedOrWrongReceiptOrRunOrOldStep() {
        fun check(mutate:(JSONObject,JSONObject)->Unit) {
            val s=browseTask();val r=sentBack(s);mutate(s,r)
            val f=ui(130,3800,false,save("Cruise.MirrorSave",true))
            assertFalse(LimbusMirrorDirectoryEvidence.refresh(s,f.raw,banner.id,banner.path,false))
            assertNull(tick(s,f));assertNull(tick(s,ui(145,4400,false,save("Cruise.MirrorSave",true))))
        }
        check{_,r->r.put("delivered",false)};check{_,r->r.put("attempted",false)}
        check{_,r->r.put("generation",107)};check{_,r->r.put("epoch",1800)}
        check{s,_->s.remove("lastInput")};check{s,_->s.put("mirrorRewardTx",JSONObject())}
        check{s,_->s.put("completedInStep",1)};check{s,_->s.put("planStep",1)}
        val s=browseTask();sentBack(s)
        val wrong=save("Cruise.MirrorSave",true).put("theme",1011)
        assertNull(tick(s,ui(130,3800,false,wrong)));assertNull(tick(s,ui(145,4400,false,wrong)))
        val changed=ui(150,5000,false,wrong);assertFalse(LimbusMirrorDirectoryEvidence.refresh(s,changed.raw,banner.id,banner.path,false))
    }
    @Test fun blockedButtonOrMissingLedgerOrConcurrentTouchOrPayoutCannotRefresh() {
        val s=browseTask()
        fun allowed(f:CruiseFrame)=LimbusMirrorDirectoryEvidence.refresh(s,f.raw,directoryBack.id,directoryBack.path,false)
        val baseline=ui(105,2600,true);assertTrue(allowed(baseline))
        assertFalse(LimbusMirrorDirectoryEvidence.refresh(s,baseline.raw,banner.id,banner.path,false))
        assertFalse(LimbusMirrorDirectoryEvidence.refresh(s,baseline.raw,side.id,side.path,false))
        assertFalse(allowed(ui(105,2600,true).also{it.raw.getJSONArray("models").getJSONObject(0).remove("theme")}))
        assertFalse(allowed(ui(105,2600,true).also{it.raw.getJSONArray("controls").getJSONObject(0).put("navigationReachable",false)}))
        assertFalse(allowed(ui(105,2600,true).also{it.raw.put("lastUserInput",JSONObject().put("at",2500L))}))
        assertFalse(allowed(ui(105,2600,true).also{it.raw.getJSONArray("models").put(JSONObject().put("type","MainUI.MirrorDungeonRewardPopup_Season4"))}))
        for(k in listOf("mirrorRewardTx","planTransaction","observationTx","shopTransaction","mirrorEarlyExit")) {
            s.put(k,JSONObject());assertFalse(k,allowed(baseline));s.remove(k)
        }
        s.getJSONObject("battleRejoin").put("step",2);assertFalse(allowed(baseline))
    }
    @Test fun refreshedDirectoryNeverFallsBackToAnUnattestedNewGameControlOrPayout() {
        val s=browseTask();sentBack(s)
        assertNull(tick(s,ui(130,3800,false)))
        assertEquals(banner,tick(s,ui(145,4400,false))?.control)
        fun unproved(g:Long,t:Long)=frame(g,t,proof=null,running=true).also {
            // A true presentation panel with its generic Enter and a stale/empty global.
            it.raw.getJSONArray("models").getJSONObject(1).put("enter",side.id)
            it.raw.getJSONArray("models").getJSONObject(0).put("running",false)
        }
        assertNull(tick(s,unproved(150,5000)));assertNull(tick(s,unproved(160,5600)))
        val returnToList=s.getJSONObject("lastInput").put("generation",145L).put("at",4500L)
        val positive=frame(170,6200)
        returnToList.put("delivered",false)
        assertFalse(LimbusMirrorDirectoryEvidence.matches(s,positive.raw,side.id,side.path))
        assertNull(tick(s,positive));assertNull(tick(s,frame(171,6800)))
        returnToList.put("delivered",true)
        val absent=frame(175,7100);absent.raw.getJSONArray("models").remove(0)
        assertFalse(LimbusMirrorDirectoryEvidence.matches(s,absent.raw,side.id,side.path))
        assertNull(tick(s,frame(180,7400)))
        assertEquals(side,tick(s,frame(190,8000))?.control)
        val ask=JSONObject().put("type","MirrorDungeonAskPopup").put("resume",confirm.id)
        fun dialog(g:Long,t:Long)=frame(g,t,evidence(true),true,ask)
        assertNull(tick(s,dialog(201,8600)));assertNull(tick(s,dialog(211,9200)))
        returnToList.put("purpose",LimbusMirrorDirectoryEvidence.PURPOSE).put("generation",190L).put("at",8200L)
        assertNull(tick(s,dialog(220,9800)))
        assertEquals(confirm,tick(s,dialog(230,10400))?.control)
        assertEquals(0,s.getInt("completedInStep"));assertEquals(8,s.getInt("turns"))
        assertEquals(0,s.getInt("modulesUsed"));assertFalse(s.has("mirrorRewardTx"));assertFalse(s.has("planTransaction"))
    }

    private val driveTab=CruiseControl(-3216,"[Canvas]RatioMainUI/[Rect]PanelRoot/Prefab_LowerControlUIPanel(Clone)/[Rect]Pivot/[Rect]Buttons/Prefab_LowerControlUIPanelButtonView_Legacy(Clone)/[Layout]LobbyButtons/[Script]LowerMenuButtonSlot (2)",listOf("驾驶席"),2374.89,1883.4,"")
    private val glassTab=driveTab.copy(id=-2996,path=driveTab.path.removeSuffix(" (2)"),labels=listOf("玻璃窗"))
    private fun glass(g:Long,t:Long):CruiseFrame {
        val f=ui(g,t,false).copy(controls=listOf(glassTab,driveTab))
        val stages=f.raw.getJSONArray("models")
        stages.getJSONObject(1).put("instance",driveTab.id).put("navigationSelected",false)
        stages.put(JSONObject().put("type","MainUI.LowerMenuButtonSlot").put("instance",glassTab.id)
            .put("navigationPhase","Lobby").put("navigationSelected",true))
        f.raw.put("controls",JSONArray(listOf(glassTab,driveTab).map{witnessed(it).put("navigationReachable",true)}))
        return f
    }
    @Test fun provenHomeTabCanReadTheDirectoryButNeverStartOrClaimInAnEmptyLedger() {
        val s=browseTask()
        assertNull(tick(s,glass(48,2600)));val drive=tick(s,glass(50,3200))
        assertEquals(driveTab,drive?.control);assertEquals(LimbusMirrorDirectoryEvidence.REFRESH,drive?.purpose)
        assertTrue(LimbusMirrorDirectoryEvidence.refresh(s,glass(51,3250).raw,driveTab.id,driveTab.path,true))
        assertNull(tick(s,glass(52,3800))) // No second tap; transitions need an acknowledged receipt.
        assertNull(tick(s,ui(55,4400,false)));assertNull(tick(s,ui(59,5000,false)))
        val r=JSONObject().put("purpose",LimbusMirrorDirectoryEvidence.REFRESH).put("pid",28825)
            .put("epoch",2000L).put("generation",50L).put("at",5100L).put("attempted",true).put("delivered",false)
        s.put("lastInput",r)
        assertNull(tick(s,ui(69,5750,false)));assertNull(tick(s,ui(71,6400,false)))
        r.put("delivered",true)
        assertNull(tick(s,ui(79,7000,false)));assertEquals(banner,tick(s,ui(89,7600,false))?.control)
        assertTrue(LimbusMirrorDirectoryEvidence.refresh(s,ui(94,7750,false).raw,banner.id,banner.path,true))
        assertNull(tick(s,ui(95,8200,true)));assertNull(tick(s,ui(99,8800,true)))
        val reward=frame(107,9400,extra=JSONObject().put("type","MainUI.MirrorDungeonRewardPopup_Season4"))
        assertNull(tick(s,reward));assertFalse(s.has("mirrorRewardTx"))
        assertEquals(2,s.getInt("recoverySteps"));assertEquals(8,s.getInt("turns"))
        assertEquals(0,s.getInt("modulesUsed"));assertEquals(0,s.getInt("completedInStep"))
        assertNotNull(s.optJSONObject("battleRejoin"));assertEquals("recovering",s.getString("status"))
    }
    @Test fun homeRecoveryRejectsOtherTabsBlockedOrAmbiguousControlsAndChangedTaskOrRun() {
        fun allowed(f:CruiseFrame,s:JSONObject=browseTask(),c:CruiseControl=driveTab)=
            LimbusMirrorDirectoryEvidence.refresh(s,f.raw,c.id,c.path,false)
        assertTrue(allowed(glass(48,2600)))
        assertFalse(allowed(glass(48,2600),c=glassTab))
        assertFalse(allowed(glass(48,2600).also{it.raw.put("focused",false)}))
        assertFalse(allowed(glass(48,2600).also{it.raw.getJSONArray("controls").getJSONObject(1).put("navigationReachable",false)}))
        assertFalse(allowed(glass(48,2600).also{it.raw.getJSONArray("models").getJSONObject(2).put("navigationSelected",false)}))
        assertFalse(allowed(glass(48,2600).also{it.raw.getJSONArray("models").getJSONObject(1).put("navigationSelected",true)}))
        assertFalse(allowed(glass(48,2600).also{it.raw.getJSONArray("models").getJSONObject(1).put("instance",glassTab.id)}))
        assertFalse(allowed(glass(48,2600).also{it.raw.getJSONArray("models").put(it.raw.getJSONArray("models").getJSONObject(1))}))
        assertFalse(allowed(glass(48,2600).also{it.raw.getJSONArray("controls").put(it.raw.getJSONArray("controls").getJSONObject(1))}))
        assertFalse(allowed(glass(48,2600).also{it.raw.getJSONArray("models").put(0,save("Cruise.MirrorSave",true).put("theme",1110))}))
        assertFalse(allowed(glass(48,2600).also{it.raw.getJSONArray("models").put(JSONObject().put("type","MainUI.MirrorDungeonRewardPopup_Season4"))}))
        assertFalse(allowed(glass(48,2600).also{it.raw.getJSONArray("controls").put(witnessed(
            CruiseControl(-83,"[Canvas]RatioMainUI/[Rect]PopupRoot/[Panel]Popup/[Button]Ok",emptyList(),50.0,50.0,"")))}))
        assertFalse(allowed(glass(48,2600),browseTask().put("completedInStep",1)))
        assertFalse(allowed(glass(48,2600),browseTask().put("planTransaction",JSONObject())))
        val s=browseTask()
        assertNull(tick(s,glass(48,2600)))
        assertEquals(driveTab,tick(s,glass(50,3200))?.control)
        s.put("lastInput",JSONObject().put("purpose",LimbusMirrorDirectoryEvidence.REFRESH).put("pid",28825)
            .put("epoch",2000L).put("generation",50L).put("at",3300L).put("attempted",true).put("delivered",true))
        val changed=ui(55,4000,false).also{it.raw.put("pid",21119)}
        assertFalse(allowed(changed,s,banner))
        assertFalse(allowed(ui(55,4000,false),s.put("id","other task"),banner))
    }

    private fun stageSentinel()=JSONObject()
        .put("type","Cruise.MirrorSave").put("running",false).put("cleared",false).put("ended",false)
        .put("hard",false).put("hardOnly",false).put("hardAllFloors",true).put("infinity",false)
        .put("canExtend",false).put("canExtendExtreme",false).put("dungeon",-1)
        .put("theme",0).put("floors",0).put("floor",0).put("clearedFloor",-1).put("cost",0)

    private fun stageReceipt(s:JSONObject) {
        assertNull(tick(s,glass(48,2600)))
        assertEquals(driveTab,tick(s,glass(52,3200))?.control)
        s.put("lastInput",JSONObject().put("purpose",LimbusMirrorDirectoryEvidence.REFRESH).put("pid",28825)
            .put("epoch",2000L).put("generation",52L).put("at",3300L).put("attempted",true).put("delivered",true))
    }

    @Test fun verifiedStagePlaceholderCanOpenOnlyTheNativeDirectoryOnce() {
        val s=browseTask();stageReceipt(s)
        assertNull(tick(s,ui(70,3800,false,stageSentinel())))
        assertEquals(banner,tick(s,ui(81,4400,false,stageSentinel()))?.control)
        assertTrue(LimbusMirrorDirectoryEvidence.refresh(s,ui(85,4480,false,stageSentinel()).raw,banner.id,banner.path,true))
        assertNull(tick(s,ui(91,5000,false,stageSentinel())))
        // After landing, a visually available Enter or the old local ledger alone
        // still cannot start/resume something while the global wrapper is empty.
        fun incompleteDirectory(g:Long,t:Long)=frame(g,t).also{
            it.raw.getJSONArray("models").put(0,stageSentinel())
        }
        assertNull(tick(s,incompleteDirectory(102,5600)))
        assertNull(tick(s,incompleteDirectory(112,6200)))
        assertFalse(s.has("mirrorRewardTx"));assertFalse(s.has("expectedBattleEntry"))
        assertEquals(0,s.getInt("modulesUsed"));assertEquals(0,s.getInt("completedInStep"));assertEquals(8,s.getInt("turns"))
    }

    @Test fun stagePlaceholderCannotBeUsedWithWrongReceiptDataOrAfterDirectoryBack() {
        val s=browseTask();stageReceipt(s)
        fun eligible(l:JSONObject)=LimbusMirrorDirectoryEvidence.refresh(s,ui(70,3800,false,l).raw,banner.id,banner.path,false)
        val variants=listOf(
            stageSentinel().put("floor",1),stageSentinel().put("clearedFloor",0),stageSentinel().put("cost",5),
            stageSentinel().put("floors",5),stageSentinel().put("dungeon",8),stageSentinel().put("theme",1004),
            stageSentinel().put("hard",true),stageSentinel().put("infinity",true),stageSentinel().put("ended",true),
            stageSentinel().put("running",true),stageSentinel().put("cleared",true),
            stageSentinel().put("floor","0"),stageSentinel().put("canExtend",true),stageSentinel().put("canExtendExtreme",true),
            stageSentinel().also{it.remove("clearedFloor")})
        for(v in variants)assertFalse(v.toString(),eligible(v))
        s.getJSONObject("lastInput").put("delivered",false);assertFalse(eligible(stageSentinel()))
        val back=browseTask();sentBack(back)
        assertFalse(LimbusMirrorDirectoryEvidence.refresh(back,ui(70,3800,false,stageSentinel()).raw,banner.id,banner.path,false))
        val f=ui(70,3800,true,stageSentinel())
        assertFalse(LimbusMirrorDirectoryEvidence.refresh(browseTask(),f.raw,directoryBack.id,directoryBack.path,false))
    }

    private fun inProcess(f:CruiseFrame,pid:Int):CruiseFrame =
        f.copy(pid=pid).also{it.raw.put("pid",pid)}

    @Test fun aRestartCanReacquireOnlyOnePureStageTabWithoutReusingItsReceipt() {
        val s=browseTask();stageReceipt(s)
        s.put("inputEpochStartedAt",3500L).put("resumeStartedAt",3500L)
        assertNull(tick(s,inProcess(glass(4,3800),21119)))
        assertEquals(driveTab,tick(s,inProcess(glass(8,4400),21119))?.control)
        val j=s.getJSONObject("battleRejoin").getJSONObject("directoryRefresh")
        assertEquals(21119,j.getInt("pid"));assertEquals(3500L,j.getLong("epoch"));assertEquals(8L,j.getLong("generation"))
        assertFalse(j.has("opened"))
        assertTrue(LimbusMirrorDirectoryEvidence.refresh(s,inProcess(glass(10,4480),21119).raw,driveTab.id,driveTab.path,true))
        assertNull(tick(s,inProcess(ui(11,5000,false,stageSentinel()),21119)))
        assertNull(tick(s,inProcess(ui(16,5600,false,stageSentinel()),21119)))
        s.getJSONObject("lastInput").put("pid",21119).put("epoch",3500L).put("generation",8L).put("at",5700L)
        assertNull(tick(s,inProcess(ui(18,6200,false,stageSentinel()),21119)))
        assertEquals(banner,tick(s,inProcess(ui(22,6800,false,stageSentinel()),21119))?.control)
        assertEquals(8,s.getInt("turns"));assertEquals(0,s.getInt("modulesUsed"));assertFalse(s.has("mirrorRewardTx"))
    }

    @Test fun oldVisitedDirectoryOrAnyOtherOwnershipPreventsTabRebinding() {
        fun refused(f:(JSONObject,JSONObject)->Unit) {
            val s=browseTask();stageReceipt(s)
            val a=s.getJSONObject("battleRejoin")
            s.put("inputEpochStartedAt",3500L)
            f(s,a)
            assertFalse(LimbusMirrorDirectoryEvidence.refresh(s,inProcess(glass(4,3800),21119).raw,driveTab.id,driveTab.path,false))
        }
        refused{_,a->a.getJSONObject("directoryRefresh").put("opened",banner.id)}
        refused{_,a->a.getJSONObject("directoryRefresh").put("openGeneration",55L)}
        refused{_,a->a.getJSONObject("directoryRefresh").put("back",directoryBack.id)}
        refused{_,a->a.getJSONObject("directoryRefresh").put("epoch",3500L)}
        refused{_,a->a.getJSONObject("visited").put("28825:"+side.path,59L)}
        refused{_,a->a.getJSONObject("visited").remove("refresh:28825:"+driveTab.path)}
        refused{s,_->s.put("id","wrong task")};refused{s,_->s.put("unconfirmedInput",JSONObject())}
        refused{s,_->s.put("mirrorRewardTx",JSONObject())};refused{s,_->s.put("completedInStep",1)}
        val s=browseTask();stageReceipt(s);s.put("inputEpochStartedAt",3500L)
        assertFalse(LimbusMirrorDirectoryEvidence.refresh(s,glass(59,3800).raw,driveTab.id,driveTab.path,false))
    }

    private fun completedReadOnlyBrowse():JSONObject {
        val s=browseTask();stageReceipt(s)
        assertNull(tick(s,ui(70,3800,false,stageSentinel())))
        assertEquals(banner,tick(s,ui(81,4400,false,stageSentinel()))?.control)
        s.put("lastInput",JSONObject().put("purpose",LimbusMirrorDirectoryEvidence.REFRESH).put("pid",28825)
            .put("epoch",2000L).put("generation",81L).put("at",4600L).put("attempted",true).put("delivered",true))
        return s.put("resumeStartedAt",5000L).put("inputEpochStartedAt",5000L)
    }

    @Test fun aReinstalledGuestCanReadACompletedDirectoryAgainWithoutReusingEitherOldReceipt() {
        val s=completedReadOnlyBrowse()
        assertNull(tick(s,inProcess(glass(4,5600),21119)))
        assertEquals(driveTab,tick(s,inProcess(glass(8,6200),21119))?.control)
        val j=s.getJSONObject("battleRejoin").getJSONObject("directoryRefresh")
        assertEquals(21119,j.getInt("pid"));assertEquals(5000L,j.getLong("epoch"));assertFalse(j.has("opened"))
        assertTrue(LimbusMirrorDirectoryEvidence.refresh(s,inProcess(glass(9,6350),21119).raw,driveTab.id,driveTab.path,true))
        assertNull(tick(s,inProcess(ui(11,6800,false,stageSentinel()),21119)))
        assertNull(tick(s,inProcess(ui(16,7400,false,stageSentinel()),21119)))
        s.getJSONObject("lastInput").put("pid",21119).put("epoch",5000L).put("generation",8L).put("at",7500L)
        assertNull(tick(s,inProcess(ui(18,8000,false,stageSentinel()),21119)))
        assertEquals(banner,tick(s,inProcess(ui(22,8600,false,stageSentinel()),21119))?.control)
        assertEquals(0,s.getInt("modulesUsed"));assertEquals(8,s.getInt("turns"));assertFalse(s.has("mirrorRewardTx"))
    }

    @Test fun completedDirectoryCanRebindOnlyWhenItsFinalReceiptAndTwoOriginalVisitsAreProven() {
        val saved=completedReadOnlyBrowse()
        val f=inProcess(glass(4,5600),21119)
        fun permits(s:JSONObject)=LimbusMirrorDirectoryEvidence.refresh(s,f.raw,driveTab.id,driveTab.path,false)
        assertTrue(permits(saved))
        fun absentReceipt(mutate:(JSONObject,JSONObject,JSONObject)->Unit) {
            val s=JSONObject(saved.toString());val anchor=s.getJSONObject("battleRejoin");val last=s.getJSONObject("lastInput")
            mutate(s,anchor,last)
            assertFalse(s.toString(),permits(s))
        }
        absentReceipt{_,_,r->r.put("delivered",false)}
        absentReceipt{_,_,r->r.remove("attempted")}
        absentReceipt{_,_,r->r.put("purpose",LimbusMirrorDirectoryEvidence.PURPOSE)}
        absentReceipt{_,_,r->r.put("pid",21119)}
        absentReceipt{_,_,r->r.put("generation",52L)}
        absentReceipt{_,_,r->r.put("at",5000L)}
        absentReceipt{_,a,_->a.getJSONObject("directoryRefresh").put("openGeneration","81")}
        absentReceipt{_,a,_->a.getJSONObject("visited").remove("refresh:28825:"+banner.path)}
        absentReceipt{_,a,_->a.getJSONObject("visited").put("28825:"+confirm.path,90L)}
        absentReceipt{s,_,_->s.put("expectedBattleEntry",JSONObject())}
        absentReceipt{s,_,_->s.put("mirrorRewardTx",JSONObject())}
    }
}
