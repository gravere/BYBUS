package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseMirrorLinkTest {
    private val root="[Script]BattleUIRoot/[Canvas]BattleFrontUI/AskAfterDefeatBattlePopup(Clone)/"
    private val result="[Canvas]MirrorDungeonPanels/BattleResultPanel_renewal/Confirm"
    private fun frame(at:Long,controller:Int=-32,round:Int=3,dialog:String="",theme:Int=1109):CruiseFrame {
        val rows=JSONArray()
        if(theme>0)rows.put(JSONObject().put("type","Cruise.MirrorSave").put("dungeon",8).put("floor",4)
            .put("clearedFloor",if(dialog=="win")4 else 3).put("running",true).put("ended",false)
            .put("hard",true).put("infinity",false).put("theme",theme).put("cleared",dialog=="win"))
        val bar=JSONObject().put("active",controller!=0).put("controllerId",controller)
            .put("stageType","MIRROR_DUNGEON").put("turnKnown",controller!=0)
            .put("round",round).put("liveControllers",if(controller==0)0 else 1)
        val controls=when(dialog) {
            "Retry","None" -> {
                rows.put(JSONObject().put("type","AskAfterDefeatBattlePopup").put("selection",dialog)
                    .put("instance",51).put("retry",52).put("confirm",53))
                listOf(CruiseControl(52,root+"Retry",emptyList(),1.0,1.0),CruiseControl(53,root+"Confirm",emptyList(),2.0,2.0))
            }
            "win" -> {
                rows.put(JSONObject().put("type","MainUI.BattleResultUIPanel").put("stage",123)
                    .put("victory",true).put("defeat",false).put("confirm",61))
                listOf(CruiseControl(61,result,emptyList(),1.0,1.0))
            }
            else -> if(controller==0)emptyList() else listOf(CruiseControl(12,"Win",emptyList(),2.0,3.0,"battle_winrate"))
        }
        val raw=JSONObject().put("models",rows).put("navigationSchema",1).put("capturedElapsed",at)
            .put("battle",bar).put("lastUserInput",JSONObject().put("at",500))
        return CruiseFrame(7,at,at,1080,720,controls,dialog,raw)
    }
    private fun runState()=JSONObject().put("status","running").put("seenBattle",true).put("mirrorFloor",4)
        .put("plan",AutomationPlan(listOf(AutomationStep(AutomationJob.Mirror,1)),AutomationBudget(0,0)).json())
        .put("checkpoint",frame(1000).checkpoint())

    private fun outro():JSONObject {
        val s=runState()
        CruisePlanRunner.observeCheckpoint(s,frame(1100,0,theme=0))
        CruisePlanRunner.observeCheckpoint(s,frame(1200,0))
        s.put("outroSent",true).put("lastInput",JSONObject().put("pid",7).put("purpose","battle_outro")
            .put("delivered",true).put("at",1250).put("generation",1200))
        return s
    }

    @Test fun missingSnapshotOrTurnDoesNotBreakOwnershipOrBorrowAnotherFight() {
        val s=runState()
        val anim=frame(1100)
        anim.raw.getJSONObject("battle").put("turnKnown",false).remove("round")
        CruisePlanRunner.observeCheckpoint(s,anim)
        CruisePlanRunner.observeCheckpoint(s,frame(1300,0,theme=0))
        assertFalse(s.getJSONObject("checkpoint").getBoolean("battleActive"))
        assertFalse(s.getJSONObject("checkpoint").has("mirrorRun"))
        assertTrue(CruisePlanRunner.ownsNavigationBattle(s,frame(1400)))
        assertFalse(CruisePlanRunner.ownsNavigationBattle(s,frame(1400,-33)))
        assertFalse(CruisePlanRunner.ownsNavigationBattle(s,frame(1400,theme=1120)))
        assertFalse(CruisePlanRunner.ownsNavigationBattle(s,frame(20000)))
        CruisePlanRunner.observeCheckpoint(s,frame(1500,0,theme=1120))
        assertFalse(CruisePlanRunner.ownsNavigationBattle(s,frame(1600)))
    }

    @Test fun announcerOnlyLeadsToItsOwnOutcome() {
        val s=outro()
        assertFalse(CruisePlanRunner.ownsNavigationBattle(s,frame(1350)))
        assertTrue(CruisePlanRunner.ownsNavigationBattle(s,frame(35000,dialog="None")))
        assertFalse(CruisePlanRunner.ownsNavigationBattle(s,frame(35000,-33,dialog="None")))
        val win=frame(38000,dialog="win")
        assertFalse(CruisePlanRunner.ownsNavigationBattle(s,win))
        assertNull(CruisePlanRunner.next(s,frame(38000,dialog="win",theme=1012),38000))
        assertNull(CruisePlanRunner.next(s,win.copy(controls=win.controls.map{it.copy(path="Payout/Claim")}),38000))
        assertEquals(61,CruisePlanRunner.next(s,win,38000)?.control?.id)
        assertFalse(s.has("planWait"))
        assertNull(CruisePlanRunner.next(s,win.copy(elapsed=39000),39000))
        assertFalse(s.has("mirrorRewardTx"))
    }

    private fun retry(delivered:Boolean=true):JSONObject {
        val s=outro()
        val loss=frame(2000,dialog="None")
        CruisePlanRunner.observeCheckpoint(s,loss)
        assertNull(CruisePlanRunner.next(s,loss,2000))
        val selected=frame(3300,dialog="Retry")
        CruisePlanRunner.observeCheckpoint(s,selected)
        val a=requireNotNull(CruisePlanRunner.next(s,selected,3300))
        assertEquals("plan_retry_confirm",a.purpose)
        val pending=JSONObject().put("id","tx").put("control",a.control.id).put("purpose",a.purpose)
            .put("pid",7).put("generation",3300).put("createdAt",3300)
        s.put("pending",pending)
        val r=JSONObject().put("id","tx").put("delivered",delivered).put("attempted",delivered).put("at",3400)
        CruiseReceipts.settle(s,r)
        assertFalse(s.has("pending"))
        return s
    }

    @Test fun confirmedRetryMayRebindJustOnceButNeverGrantsASecondRetry() {
        for(controller in listOf(-32,122)) {
            val s=retry()
            CruisePlanRunner.observeCheckpoint(s,frame(4000,0))
            val hand=frame(6500,controller,1)
            assertTrue(CruisePlanRunner.ownsNavigationBattle(s,hand))
            s.put("smartHand",JSONObject()).put("battlePhase","await_transition")
            CruisePlanRunner.observeCheckpoint(s,hand)
            assertTrue(CruisePlanRunner.navigationBattleReady(s,hand))
            assertFalse(s.has("battleRetry"));assertFalse(s.has("outroSent"));assertFalse(s.has("smartHand"))
            assertEquals(1,s.optInt("battleRetries"))
            assertFalse(CruisePlanRunner.navigationBattleReady(s,frame(7000,1222,1)))
            assertNull(CruisePlanRunner.next(s,frame(8300,controller,2,"None"),8300))
            assertEquals("paused",s.optString("status"))
            assertTrue(s.optString("label").contains("重试仍未通关"))
        }
    }

    @Test fun noRetryTransferForChangedSaveOrUntypedOrManuallyChangedHand() {
        val s=retry()
        val fresh=frame(7000,129,1)
        assertFalse(CruiseMirrorLink.ownsRetry(retry(false),fresh))
        for(bad in listOf(frame(7000,129,2),fresh.copy(pid=9),frame(7000,129,1,theme=1022),
            frame(3300,129,1),frame(125000,129,1),frame(7000,129,1).also{
                it.raw.getJSONObject("battle").put("stageType","STORY_DUNGEON")},
            frame(7000,129,1).also{it.raw.getJSONObject("battle").put("liveControllers",2)},
            frame(7000,129,1).also{it.raw.getJSONObject("lastUserInput").put("at",600)}))
            assertFalse(CruisePlanRunner.ownsNavigationBattle(s,bad))
        assertTrue(CruiseMirrorLink.ownsRetry(s,fresh))
        for(key in listOf("pending","planTransaction","unconfirmedInput","mirrorRewardTx","failedMirror"))
            assertFalse(CruiseMirrorLink.ownsRetry(JSONObject(s.toString()).put(key,JSONObject()),fresh))
        s.put("completedInStep",1)
        assertFalse(CruiseMirrorLink.ownsRetry(s,fresh))
    }

    @Test fun recoveryChecksConfirmedRetryBeforeOldController() {
        val s=retry().put("status","recovering").put("resumeStartedAt",3500L)
            .put("battleRejoin",JSONObject().put("pid",7).put("battle",-32))
        assertNull(CruiseResume.next(s,frame(4300,111,1),4300))
        assertEquals("running",s.getString("status"))
        assertFalse(s.has("battleRejoin"))
        assertEquals(111,s.getJSONObject("checkpoint").getInt("battle"))
        val diagnostic=CruiseDiagnostics.snapshot(outro(),frame(1700).raw,null,null,1800)
        assertEquals(-32,diagnostic.getJSONObject("battleLink").getJSONObject("prior").getInt("battle"))
        assertFalse(diagnostic.getJSONObject("battleLink").toString().contains("1109"))
    }
}
