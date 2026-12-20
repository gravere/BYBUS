package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Narrow projection of retained F1 g299 and g308. No game/account data or dispatch. */
class CruiseRecoveredRunRewardsTest {
    private val pid=11652
    private val key=CruiseMirrorMapRecovery.SCOPE
    private val root="[Canvas]MirrorDungeonPanels/MirrorDungeonBattleRewardCardPopup/PanelGroup/PopupBase/"
    private val payout="[Canvas]MirrorDungeonPanels/MirrorDungeonRewardPopup_Season7_MD7(Clone)/MainPanel/[Button]Confirm"
    private val type="MainUI.MirrorDungeonRewardPopup_Season4"
    private val a=2344054952L
    private val b=2344061717L
    private fun state():JSONObject {
        val opt=JSONObject().put("saveRewards",true).put("repeatUntilNoReward",false).put("existingMirror","Continue")
            .put("hard",false)
            .put("useRemainingStock",false).put("strategy",JSONObject().put("themeRefreshLimit",0).put("convertRemainingPoints",false))
            .put("supply",JSONObject().put("boxes",false).put("lunacy",false))
        val plan=AutomationPlan(listOf(AutomationStep(AutomationJob.Mirror,1,opt)),AutomationBudget()).json()
        val scope=JSONObject().put("task","isolated").put("pid",pid).put("display",1L).put("manualAt",0L)
            .put("capturedElapsed",2343901066L).put("dungeon",8).put("floor",0).put("run","0:-1:1004:false:false")
            .put("modulesUsed",0).put("observationSpent",70).put("packSpent",0).put("moduleBank",99)
        return JSONObject().put("id","isolated").put("status","running").put("plan",plan)
            .put("modulesUsed",0).put("observationSpent",70).put(key,scope)
    }
    private fun control(id:Int,path:String,enabled:Boolean=true)=JSONObject().put("id",id)
        .put("path",JSONArray(path.split('/'))).put("enabled",enabled)
        .put("located",true).put("centered",true).put("x",110.0).put("y",110.0)
    private fun run(type:String,mode:String)=JSONObject().put("type",type).put("running",true).put("ended",false)
        .put("cleared",false).put("hard",mode=="different-hard").put("infinity",mode=="different-infinity")
        .put("dungeon",8).put("floor",if(mode=="different-floor"||mode.startsWith("f2-"))1 else 0)
        .put("clearedFloor",if(mode in setOf("same-floor-clear","different-floor")||mode.startsWith("f2-"))0 else -1)
        .put("theme",if(mode=="different-theme"||mode.startsWith("f2-"))1012 else 1004)
    private fun frame(gen:Long,at:Long,loot:Boolean=true,mode:String=""):CruiseFrame {
        val models=JSONArray().put(run("Cruise.MirrorSave",if(mode=="two-different-saves")"different-theme" else mode))
            .put(run("Dungeon.Mirror.MirrorDungeonUIManager",mode).put("instance",if(mode.startsWith("f2-"))2524010 else 2422438))
            .put(JSONObject().put("type","Cruise.UserResources").put("modules",99))
        val controls=JSONArray()
        if(loot) {
            val f2=mode.startsWith("f2-")
            val chosen=mode in setOf("chosen","f2-ready")
            val one=if(f2)2841011 else 2422826
            val two=if(f2)2841021 else 2477568
            val confirm=if(f2)2841031 else 2459850
            models.put(JSONObject().put("type","MirrorDungeonBattleRewardPopup").put("instance",if(f2)2820001 else 2458904)
                .put("selectedCount",if(chosen)1 else 0).put("maximum",1).put("confirm",confirm)
                .put("rewardTypes",JSONArray(listOf("EGOSTOCK","COST"))))
            models.put(JSONObject().put("type","MirrorDungeonBattleRewardCardUI").put("instance",if(f2)2820002 else 2429574)
                .put("selected",false).put("index",1).put("select",two))
            models.put(JSONObject().put("type","MirrorDungeonBattleRewardCardUI").put("instance",if(f2)2820003 else 2472048)
                .put("selected",chosen).put("index",0).put("select",one))
            controls.put(control(one,root+"[Rect]Cards (1)/[Script]MirrorDungeonBattleRewardCardUI (4)"))
                .put(control(two,root+"[Rect]Cards (1)/[Script]MirrorDungeonBattleRewardCardUI (3)"))
                .put(control(confirm,if(mode=="foreign-loot")"Foreign/PopupBase/Button_Confirm" else root+"Button_Confirm"))
        }
        if(mode in setOf("typed","owned","wrong-type","f2-unknown","f2-owned"))models.put(JSONObject()
            .put("type",if(mode=="wrong-type")"Other."+type else type).put("instance",555).put("confirm",551))
        if(mode in setOf("owned","raw-path","f2-owned"))controls.put(control(551,payout,mode!="raw-path"))
        if(mode in setOf("callback","callback-string","plain-popup","f2-plain-popup"))models.put(JSONObject()
            .put("type","MainUI.TextOkUIPopup").put("instance",123).apply{
                if(mode.startsWith("callback"))put("confirmationOwner",if(mode=="callback")555 else "555")
            })
        if(mode=="residual-row")models.put(JSONObject().put("type","MirrorDungeonBattleRewardCardUI").put("instance",2429574))
        val raw=JSONObject().put("status","observing").put("pid",pid).put("generation",gen)
            .put("width",3096).put("height",2064).put("capturedElapsed",at).put("receivedElapsed",at)
            .put("focused",mode!="unfocused").put("displayEpoch",if(mode=="epoch")2L else 1L)
            .put("controls",controls).put("models",models)
        if(mode=="manual")raw.put("lastUserInput",JSONObject().put("at",at-1L))
        return CruiseFrame.read(raw,at)!!
    }
    private fun blocks(s:JSONObject,f:CruiseFrame)=CruiseMirrorMapRecovery.blockRewardSurface(s,f,f.elapsed)
    private fun withAmbiguousPayout():JSONObject=state().also{
        assertTrue(blocks(it,frame(295,a-900L,false,"typed")))
        assertEquals("running",it.optString("status"))
    }
    private fun unchanged(s:JSONObject) {
        assertEquals(0,s.getInt("modulesUsed"));assertEquals(70,s.getInt("observationSpent"))
        assertEquals(0,s.optInt("planStep"))
        assertFalse(s.has("pending"));assertFalse(s.has("mirrorRewardTx"))
    }

    @Test fun transientExactSettlementDoesNotStopTheOriginalEncounterLoot() {
        val s=state()
        assertFalse(blocks(s,frame(291,2344047892L,false)))
        // The exact intermediate capture is not retained. Model-only is the hypothesis.
        assertTrue(blocks(s,frame(295,a-900L,false,"typed")))
        assertEquals("running",s.optString("status"))
        val first=frame(299,a)
        assertTrue(blocks(s,first));assertTrue(blocks(s,first))
        assertEquals("running",s.optString("status"))
        val second=frame(308,b)
        assertFalse(blocks(s,second))
        // The call behind the early dispatch guard is idempotent on the same frame.
        assertFalse(CruiseMirrorMapRecovery.pauseIfUnsafe(s,second))
        unchanged(s)
        val action=CruiseMirrorScenes.reward(s,second,b)
        assertEquals(2422826,action?.control?.id)
        assertEquals("plan_navigate",action?.purpose)
        unchanged(s)
    }

    @Test fun exactPayoutWithOwnedControlStopsEvenWhenLootOverlaps() {
        val s=state()
        assertTrue(blocks(s,frame(299,a,true,"owned")))
        assertEquals("paused",s.optString("status"))
        assertEquals("已到奖励页，保留原探索奖励，未领取",s.optString("label"))
        unchanged(s)
    }

    @Test fun weakTerminalEvidenceAndPartialOrWrongLootOwnerCannotDispatch() {
        for(mode in listOf("typed","raw-path","callback","callback-string","foreign-loot","epoch","unfocused")) {
            val s=if(mode in setOf("typed","raw-path","callback","callback-string"))state() else withAmbiguousPayout()
            assertTrue(mode,blocks(s,frame(299,a,true,mode)))
            assertTrue(mode,blocks(s,frame(300,a+200L,true,mode)))
            assertEquals(mode,"running",s.optString("status"))
            assertTrue(mode,blocks(s,frame(312,a+8_100L,true,mode)))
            assertEquals(mode,"paused",s.optString("status"))
            unchanged(s)
        }
        assertFalse(blocks(state(),frame(299,a,false,"wrong-type")))
        assertFalse(blocks(state(),frame(299,a,false,"plain-popup")))
    }

    @Test fun anInterveningTerminalFrameInvalidatesTheCleanLootCapture() {
        val s=withAmbiguousPayout()
        assertTrue(blocks(s,frame(299,a)))
        assertTrue(blocks(s,frame(300,a+250L,true,"typed")))
        assertTrue(blocks(s,frame(302,a+500L)))
        // New generation alone carrying the same capture is not proof.
        assertTrue(blocks(s,frame(303,a+500L)))
        // The inverse half-frame cannot be combined with that replay either.
        assertTrue(blocks(s,frame(303,a+750L)))
        assertTrue(blocks(s,frame(304,a+750L)))
        assertFalse(blocks(s,frame(305,a+950L)))
        assertEquals("running",s.optString("status"))
        unchanged(s)
    }

    @Test fun afterProvenLootTornDisappearanceDoesNotHoldAnEmptyMapForever() {
        val s=withAmbiguousPayout()
        assertTrue(blocks(s,frame(299,a)))
        assertFalse(blocks(s,frame(308,b)))
        assertTrue(blocks(s,frame(309,b+100L,false,"residual-row")))
        assertFalse(blocks(s,frame(310,b+250L,false)))
        unchanged(s)
    }

    @Test fun interveningManualInputStillStopsImmediately() {
        val s=withAmbiguousPayout()
        assertTrue(blocks(s,frame(299,a)))
        assertTrue(blocks(s,frame(308,b,true,"manual")))
        assertEquals("paused",s.optString("status"))
        assertEquals("检测到新的手动操作，已保留原探索",s.optString("label"))
        unchanged(s)
    }

    @Test fun recoveryCannotSendPopupInputThroughAnUnknownExactTerminalRow() {
        val s=state().put("status","recovering")
        assertFalse(blocks(s,frame(299,a,true)))
        assertTrue(blocks(s,frame(302,a+200L,true,"typed")))
        assertEquals("recovering",s.optString("status"))
        unchanged(s)
    }

    @Test fun aChangedSelectionOrExpiredFirstCaptureCannotQualifyAnOldProof() {
        val changed=withAmbiguousPayout()
        assertTrue(blocks(changed,frame(299,a)))
        assertTrue(blocks(changed,frame(300,a+200L,true,"chosen")))
        assertFalse(blocks(changed,frame(301,a+400L,true,"chosen")))
        val expired=withAmbiguousPayout()
        assertTrue(blocks(expired,frame(299,a)))
        assertTrue(blocks(expired,frame(309,a+8_200L)))
        assertEquals("paused",expired.optString("status"))
        unchanged(changed);unchanged(expired)
    }

    @Test fun bothGenerationsAndCapturesMustAdvanceIndependently() {
        val s=withAmbiguousPayout()
        assertTrue(blocks(s,frame(299,a)))
        // Observe one new component but not the other. They are watermarks,
        // never qualifying captures or bits of evidence that can be combined.
        assertTrue(blocks(s,frame(299,a+100L)))
        assertTrue(blocks(s,frame(300,a+100L)))
        assertTrue(blocks(s,frame(300,a+200L)))
        assertFalse(blocks(s,frame(301,a+300L)))
        unchanged(s)
    }

    @Test fun sameDungeonIsNotEnoughAndOnlyVerifiedSameFloorProgressCanRelease() {
        for(mode in listOf("different-theme","different-hard","different-infinity","different-floor","two-different-saves")) {
            val s=withAmbiguousPayout()
            assertTrue(mode,blocks(s,frame(299,a,true,mode)))
            assertTrue(mode,blocks(s,frame(308,b,true,mode)))
            assertEquals(mode,"running",s.optString("status"))
            unchanged(s)
        }
        val same=withAmbiguousPayout()
        assertTrue(blocks(same,frame(299,a,true,"same-floor-clear")))
        assertFalse(blocks(same,frame(308,b,true,"same-floor-clear")))
        unchanged(same)
        // Before any payout suspicion, ordinary loot on later floors uses the old router.
        assertFalse(blocks(state(),frame(299,a,true,"different-floor")))
    }

    @Test fun payoutFlickerCannotRestartTheOriginalEightSecondDeadline() {
        val s=withAmbiguousPayout()
        assertTrue(blocks(s,frame(299,a)))
        assertFalse(blocks(s,frame(300,a+200L)))
        assertTrue(blocks(s,frame(301,a+500L,true,"typed")))
        assertTrue(blocks(s,frame(302,a+4_000L,true,"foreign-loot")))
        assertTrue(blocks(s,frame(303,a+7_000L,true,"typed")))
        assertEquals("running",s.optString("status"))
        assertTrue(blocks(s,frame(304,a+7_100L,true,"foreign-loot")))
        assertEquals("paused",s.optString("status"))
        unchanged(s)
    }

    @Test fun ordinarySecondFloorReadyLootAfterTheFirstFloorFenceDoesNotCreateAnotherFence() {
        val s=withAmbiguousPayout()
        assertTrue(blocks(s,frame(299,a)))
        assertFalse(blocks(s,frame(308,b)))
        assertFalse(blocks(s,frame(309,b+250L,false)))
        val f2=frame(501,b+30_000L,true,"f2-ready")
        assertFalse(blocks(s,f2))
        assertFalse(CruiseMirrorMapRecovery.pauseIfUnsafe(s,f2))
        assertFalse(s.getJSONObject(key).has("rewardSurfaceGuard"))
        // Verify the existing planner only; this does not send an actual touch.
        val step=AutomationPlan.parse(s.getJSONObject("plan")).steps.single()
        val action=CruiseMirror.next(s,f2,step,f2.elapsed)
        assertEquals(2841031,action?.control?.id)
        assertEquals("plan_navigate",action?.purpose)
        unchanged(s)
        val plain=frame(502,b+32_000L,true,"f2-plain-popup")
        assertTrue(CruisePopups.present(plain))
        assertFalse(blocks(s,plain)) // Stays with the ordinary popup owner.
        assertFalse(s.getJSONObject(key).has("rewardSurfaceGuard"))
    }

    @Test fun secondFloorUnverifiedTerminalNeverFallsThroughToLootOrPayout() {
        val s=state()
        assertTrue(blocks(s,frame(501,a,true,"f2-unknown")))
        assertTrue(blocks(s,frame(502,a+400L,true,"f2-ready")))
        assertTrue(blocks(s,frame(503,a+800L,true,"f2-ready")))
        assertTrue(CruiseMirrorMapRecovery.pauseIfUnsafe(s,frame(504,a+1_200L,true,"f2-ready")))
        assertEquals("running",s.optString("status"))
        assertTrue(blocks(s,frame(506,a+8_000L,true,"f2-ready")))
        assertEquals("paused",s.optString("status"))
        unchanged(s)

        val owned=state()
        assertTrue(blocks(owned,frame(501,a,true,"f2-owned")))
        assertEquals("已到奖励页，保留原探索奖励，未领取",owned.optString("label"))
        assertEquals("paused",owned.optString("status"))
        unchanged(owned)
    }

    @Test fun disablingTheRecoveredScopeDoesNotGrantARewardAction() {
        val s=state().also{it.remove(key)}
        assertFalse(blocks(s,frame(299,a,true,"owned")))
        unchanged(s)
    }
}
