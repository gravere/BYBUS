package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseReconnectProvenanceTest {
    private val resume=control(51,"[Script]BattleUIRoot/[Canvas]BattleFrontUI/[Script]BattlePopupController/[Canvas]OptionPopUp/Prefab_OptionPopUp(Clone)/[Rect]Active/[Rect]ButtonField/[Button]Resumption")
    private val start=control(52,"Battle/Start","battle_start")
    private fun control(id:Int,path:String,role:String="")=CruiseControl(id,path,emptyList(),50.0,80.0,role)
    private fun mirror(type:String)=JSONObject().put("type",type).put("running",true).put("cleared",false)
        .put("ended",false).put("hard",true).put("infinity",false).put("floor",2).put("clearedFloor",1).put("theme",1004)
    private fun battle(round:Int=2,controller:Int=44)=JSONObject().put("active",true).put("supported",true)
        .put("turnKnown",true).put("round",round).put("controllerId",controller)
    private fun frame(gen:Long,at:Long,vararg controls:CruiseControl,pid:Int=10,epoch:Int=1,
                      b:JSONObject?=null,models:List<JSONObject> = emptyList(),typed:Boolean=true):CruiseFrame {
        val raw=JSONObject().put("focused",true).put("capturedElapsed",at).put("displayEpoch",epoch)
            .put("models",JSONArray(models)).put("battle",b)
            .put("controls",JSONArray(controls.map{ JSONObject().put("id",it.id).put("navigationReachable",true)
                .put("path",JSONArray(it.path.split('/'))).put("enabled",true).put("located",true).put("centered",true) }))
        if(typed)raw.put("navigationSchema",1)
        return CruiseFrame(pid,gen,at,1600,900,controls.toList(),"$pid:${controls.joinToString{it.path}}",raw)
    }
    private fun task(job:AutomationJob=AutomationJob.Mirror):JSONObject {
        val old=frame(3,1000,start,b=battle(),models=listOf(mirror("Cruise.MirrorSave")))
        return JSONObject().put("id","reconnect").put("status","running").put("checkpoint",old.checkpoint())
            .put("plan",AutomationPlan(listOf(AutomationStep(job,2)),AutomationBudget(10,0)).json())
            .put("seenBattle",true).put("battlePhase","selecting").put("phaseSince",1000)
            .put("turns",3).put("modulesUsed",5).put("completedInStep",1).put("smartHand",JSONObject().put("scope","10/44/2"))
    }
    private fun tick(s:JSONObject,f:CruiseFrame)=CruiseResume.next(s,f,f.elapsed)
    private fun pending(id:String="old")=JSONObject().put("id",id).put("purpose","start").put("pid",10)
        .put("battleController",44).put("battleRound",2).put("createdAt",1100).put("expires",3500)
        .put("generation",3).put("displayEpoch",1).put("control",52).put("path",start.path)

    private fun releasedFrame(time:Long,at:Long=1700L,hold:Boolean=false,pid:Int=10) =
        frame(7,time,start,b=battle(),pid=pid).also {
            it.raw.put("pid",pid).put("lastUserInput",JSONObject().put("at",at)).put("touchActive",hold)
        }

    @Test fun ordinaryTouchReplansFromTwoFreshCapturesInsteadOfRejoiningTheOldBattle() {
        for (helm in listOf(false,true)) {
            val s=task().put("smartOnly",helm).put("smartInput",JSONObject()).put("defenseWaiting",3)
            val old=s.getJSONObject("checkpoint").toString()
            assertTrue(CruiseTouch.waiting(s,releasedFrame(1600,hold=true),1600))
            assertTrue(CruiseTouch.released(s,releasedFrame(1700).raw,0,1700))
            assertTrue(CruiseTouch.waiting(s,releasedFrame(1700),1700))
            assertTrue(CruiseTouch.waiting(s,releasedFrame(1710),1710))
            assertTrue(CruiseTouch.waiting(s,releasedFrame(1710),1790))
            assertTrue(CruiseTouch.waiting(s,releasedFrame(1810,hold=true),1810))
            assertTrue(CruiseTouch.released(s,releasedFrame(1830,1820).raw,1700,1830))
            assertTrue(CruiseTouch.waiting(s,releasedFrame(1840,1820),1840))
            assertFalse(CruiseTouch.waiting(s,releasedFrame(1920,1820),1920))
            assertEquals("running",s.getString("status"))
            assertEquals(old,s.getJSONObject("checkpoint").toString())
            assertFalse(s.has("smartHand"));assertFalse(s.has("smartInput"));assertFalse(s.has("defenseWaiting"))
            assertFalse(s.has("takeoverRequested"));assertFalse(s.has("battleRejoin"))
            assertFalse(CruiseTouch.released(s,releasedFrame(1950,1820).raw,0,1950))
        }
    }

    @Test fun aWaitingTaskCannotBeginWhileAUserGestureIsStillChangingThePage() {
        val s=task().put("status","waiting")
        assertTrue(CruiseTouch.waiting(s,releasedFrame(1650,hold=true),1650))
        assertTrue(CruiseTouch.released(s,releasedFrame(1800).raw,0,1800))
        assertTrue(CruiseTouch.waiting(s,releasedFrame(1800),1800))
        assertFalse(CruiseTouch.waiting(s,releasedFrame(2000),2000))
        assertEquals("waiting",s.optString("status"))
        assertFalse(s.has("pending"));assertFalse(s.has("takeoverRequested"))
    }

    @Test fun interruptedStartRequiresTwoLiveUnreadyBarsInTheSameHand() {
        val s=task().put(CruiseBattleReceipt.KEY,pending().put("createdAt",1200L))
        fun bar(t:Long,ready:Boolean)=releasedFrame(t).let { f ->
            f.raw.getJSONObject("battle").put("selectedAll",ready).put("endEnabled",ready)
            f.copy(controls=listOf(control(77,"WinRate","battle_winrate")))
        }
        assertTrue(CruiseTouch.released(s,bar(1800,true).raw,0,1800))
        assertTrue(CruiseTouch.waiting(s,bar(1800,true),1800))
        assertTrue(CruiseTouch.waiting(s,bar(1900,false),1900))
        assertTrue(s.has(CruiseBattleReceipt.KEY))
        assertFalse(CruiseTouch.waiting(s,bar(2000,false),2000))
        assertFalse(s.has(CruiseBattleReceipt.KEY));assertFalse(s.has("pending"))
        assertEquals("ready",s.getString("battlePhase"));assertEquals(3,s.getInt("turns"))
    }

    @Test fun staleSurfaceCanWaitPastTheWatchdogAfterTouchWithoutManufacturingAnAction() {
        val s=task()
        assertTrue(CruiseTouch.released(s,releasedFrame(1800).raw,0,1800))
        assertTrue(CruiseTouch.waiting(s,null,160000L))
        assertEquals(CruiseFrameLoss.Result.RECOVER,CruiseFrameLoss.observe(s,false,160000L,1700L,4000L,true))
        assertEquals("recovering",s.getString("status"))
        assertTrue(CruiseTouch.waiting(s,releasedFrame(160100L),160100L))
        assertFalse(CruiseTouch.waiting(s,releasedFrame(160300L),160300L))
        assertFalse(s.has("pending"))
        assertEquals("recovering",s.getString("status"))
    }

    @Test fun touchCannotResumeAnExplicitPauseOrAStoppedTaskOrSettleAnOutstandingPurchase() {
        for (status in listOf("paused","done","ended")) {
            val s=task()
            assertTrue(CruiseTouch.released(s,releasedFrame(1800).raw,0,1800))
            s.put("status",status)
            assertFalse(CruiseTouch.released(s,releasedFrame(1900,1850).raw,1700,1900))
            CruiseTouch.waiting(s,releasedFrame(2100),2100)
            assertFalse(s.has(CruiseTouch.KEY));assertEquals(status,s.optString("status"))
        }
        val s=task().put("pending",JSONObject().put("id","x").put("purpose","plan_shop_buy"))
            .put("shopTransaction",JSONObject().put("phase","sent").put("at",1222L))
        assertTrue(CruiseTouch.released(s,releasedFrame(1800).raw,0,1800))
        for(t in listOf(1800L,1900L,2900L))assertTrue(CruiseTouch.waiting(s,releasedFrame(t),t))
        assertTrue(s.has("pending"));assertEquals(1222L,s.getJSONObject("shopTransaction").getLong("at"))
        assertFalse(s.has("takeoverRequested"))
    }

    @Test fun noNewStartOrInputOwnershipFromFrozenDisplayAndChangedGuest() {
        val s=task().put("battlePhase","await_transition").put(CruiseBattleWait.KEY,JSONObject().put("start",true))
        fun bg(t:Long,n:Int)=releasedFrame(t).also {
            it.raw.put("focused",false).put("privateDisplay",true)
                .put("displayFrames",n).put("displayLastFrameElapsed",t-1)
        }
        assertTrue(CruiseTouch.released(s,bg(1800L,4).raw,0,1800L))
        assertTrue(CruiseTouch.waiting(s,bg(1800L,4),1800L))
        assertTrue(CruiseTouch.waiting(s,bg(1900L,4),1900L))
        assertFalse(CruiseTouch.waiting(s,bg(2000L,5),2000L))
        assertEquals("await_transition",s.optString("battlePhase"))
        assertTrue(s.getJSONObject(CruiseBattleWait.KEY).getBoolean("start"))
        assertTrue(CruiseTouch.released(s,releasedFrame(2500,2450).raw,1700,2500))
        assertTrue(CruiseTouch.waiting(s,releasedFrame(2600,2450,pid=20),2600))
        assertTrue(s.optBoolean("takeoverRequested"));assertEquals(10,s.getJSONObject("checkpoint").getInt("pid"))
    }

    @Test fun onlyAConfirmedReleaseInThisProcessCanRejoinAfterNetworkLoss() {
        val s=task()
        CruiseResume.networkInterrupted(s)
        assertTrue(CruiseTouch.released(s,releasedFrame(1800).raw,0,1800))
        assertTrue(CruiseTouch.waiting(s,releasedFrame(1800),1800))
        assertFalse(CruiseTouch.waiting(s,releasedFrame(1900),1900))
        assertTrue(CruiseResume.networkRecovered(s,releasedFrame(2000),2000))
        assertEquals(1700L,s.getLong("resumeTouchAt"))
        for ((g,t) in listOf(8L to 2400L,9L to 3000L)) {
            val f=frame(g,t,start,b=battle()).also {it.raw.put("lastUserInput",JSONObject().put("at",1700))}
            assertNull(tick(s,f))
        }
        assertEquals("running",s.optString("status"))
        assertEquals(3,s.getInt("turns"))
    }

    @Test fun networkRejoinRestoresOnlyTheOriginalBattleAndKeepsSameTurnHand() {
        val s=task();val hand=s.getJSONObject("smartHand")
        CruiseResume.networkInterrupted(s)
        assertTrue(CruiseResume.networkRecovered(s,frame(4,2000,resume,epoch=2,b=battle()),2000))
        assertNull(tick(s,frame(5,2400,resume,epoch=2,b=battle())))
        assertEquals(resume,tick(s,frame(6,3000,resume,epoch=2,b=battle()))?.control)
        assertNull(tick(s,frame(7,4000,resume,epoch=2,b=battle())))
        assertNull(tick(s,frame(8,4500,start,epoch=2,b=battle())))
        assertNull(tick(s,frame(9,5100,start,epoch=2,b=battle())))
        assertEquals("running",s.getString("status"));assertEquals("selecting",s.getString("battlePhase"))
        assertEquals(1000L,s.getLong("phaseSince"));assertEquals(3,s.getInt("turns"));assertSame(hand,s.getJSONObject("smartHand"))
        assertFalse(CruiseResume.battleRecoveryPending(s));assertEquals(5,s.getInt("modulesUsed"))
    }

    @Test fun aNewProcessOrForeignControllerCannotOwnTheOriginalBattleMenu() {
        for((pid,controller) in listOf(10 to 45,20 to 44)) {
            val s=task();val f=frame(4,2000,resume,pid=pid,b=battle(controller=controller))
            assertTrue(CruiseResume.begin(s,f,null,2000,true))
            assertNull(tick(s,frame(5,2800,resume,pid=pid,b=battle(controller=controller))))
            assertEquals("paused",s.getString("status"));assertEquals(44,s.getJSONObject("checkpoint").getInt("battle"))
        }
    }

    @Test fun bossLootCanFollowTheSameFloorClearWithoutAnEntryOrClaim() {
        fun begin():JSONObject {
            val s=task()
            s.getJSONObject("checkpoint").put("mirrorDungeon",8)
            assertTrue(CruiseResume.begin(s,frame(4,2000,resume,b=battle()),null,2000,true))
            return s
        }
        fun loot(gen:Long,at:Long,kind:String,cleared:Int=2,theme:Int=1004,pid:Int=10,
                 select:Int=55,gift:Int=1001):CruiseFrame {
            val save=mirror("Cruise.MirrorSave").put("dungeon",8).put("clearedFloor",cleared).put("theme",theme)
            val card=kind=="card"
            val panel=if(card)JSONObject().put("type","MirrorDungeonBattleRewardPopup")
                .put("maximum",1).put("selectedCount",0).put("rewardTypes",JSONArray().put("COST"))
            else JSONObject().put("type","MainUI.SelectEgoGiftWithEnemyBuffPanel").put("countText","0/1")
            val row=JSONObject().put("index",0).put("selected",false).put("select",select)
            if(card)row.put("type","MirrorDungeonBattleRewardCardUI")
            else row.put("type","MainUI.SelectEgoGiftWithEnemyBuffScrollViewItem")
                .put("enemyBuff",992016).put("enemyLevels",2).put("gift",gift)
            return frame(gen,at,control(55,"Rewards/Card"),pid=pid,
                b=JSONObject().put("active",false).put("controllerId",0),models=listOf(save,panel,row))
        }
        for(kind in listOf("card","gift"))for(cleared in 1..2) {
            val s=begin()
            assertNull(tick(s,loot(5,2400,kind,cleared)))
            assertNull(tick(s,loot(5,2900,kind,cleared)))
            assertEquals("recovering",s.getString("status"))
            assertNull(tick(s,loot(6,3100,kind,cleared)))
            assertEquals("running",s.getString("status"))
            assertFalse(CruiseResume.battleRecoveryPending(s))
            assertFalse(s.has("pending"));assertFalse(s.has("mirrorRewardTx"))
            assertEquals(5,s.getInt("modulesUsed"));assertEquals(1,s.getInt("completedInStep"))
        }
        for(kind in listOf("card","gift"))for(issue in listOf("otherTheme","otherProcess","missingButton","regressed")) {
            val s=begin()
            for(gen in 5L..6L) {
                assertNull(tick(s,loot(gen,gen*500,kind,cleared=if(issue=="regressed")0 else 2,
                    theme=if(issue=="otherTheme")1005 else 1004,pid=if(issue=="otherProcess")11 else 10,
                    select=if(issue=="missingButton")60 else 55)))
            }
            assertNotEquals(issue,"running",s.getString("status"));assertFalse(s.has("pending"))
        }
        val s=begin()
        assertNull(tick(s,loot(5,2400,"gift")))
        assertNull(tick(s,loot(6,3000,"gift",gift=1002)))
        assertEquals("recovering",s.getString("status"))
        assertNull(tick(s,loot(7,3500,"gift",gift=1002)))
        assertEquals("running",s.getString("status"))
    }

    @Test fun duplicateAndFrozenFramesCannotAuthorizeBattleMenuRecovery() {
        val s=task();assertTrue(CruiseResume.begin(s,frame(4,2000,resume,b=battle()),null,2000,true))
        fun screen(gen:Long,at:Long,draws:Long,drawAt:Long)=frame(gen,at,resume,b=battle()).also {
            it.raw.put("privateDisplay",true).put("displayFrames",draws).put("displayLastFrameElapsed",drawAt)
        }
        assertNull(tick(s,screen(5,2400,20,2300)))
        assertNull(tick(s,screen(5,2900,21,2800)))
        assertNull(tick(s,screen(6,3100,20,2900)))
        assertEquals(resume,tick(s,screen(7,3400,22,3300))?.control)
    }

    @Test fun occludedOrReboundResumeCannotAuthorizeTheOldButton() {
        for(kind in listOf("covered","duplicate","newPath")) {
            val s=task();assertTrue(CruiseResume.begin(s,frame(4,2000,resume,b=battle()),null,2000,true))
            fun bad(gen:Long,at:Long)=frame(gen,at,resume,b=battle()).also {
                val controls=it.raw.getJSONArray("controls")
                val c=controls.getJSONObject(0)
                when(kind) {
                    "covered"->c.put("navigationReachable",false)
                    "duplicate"->controls.put(JSONObject(c.toString()))
                    else->c.put("path",JSONArray(listOf("Battle","Leave")))
                }
            }
            assertNull(kind,tick(s,bad(5,2400)));assertNull(kind,tick(s,bad(6,3000)))
            assertEquals(kind,0,s.optInt("recoverySteps"));assertEquals(kind,"recovering",s.optString("status"))
        }
    }

    @Test fun expiredUnknownStartWaitsForActualProgressWithoutReplayingOrCredit() {
        val s=task().put("pending",pending())
        val same=frame(4,9000,start,b=battle())
        assertTrue(CruiseResume.begin(s,same,null,9000,true))
        assertFalse(s.has("pending"));assertEquals("old",s.getJSONObject("unconfirmedInput").getString("id"))
        assertNull(tick(s,frame(5,9500,start,b=battle())))
        assertNull(tick(s,frame(6,10100,start,b=battle())))
        assertEquals("recovering",s.getString("status"));assertEquals(3,s.getInt("turns"))
        assertNull(tick(s,frame(7,10600,start,b=battle(round=3))))
        assertNull(tick(s,frame(8,11300,start,b=battle(round=3))))
        assertEquals("running",s.getString("status"));assertEquals(3,s.getInt("turns"));assertFalse(s.has("battlePhase"))
        assertEquals(5,s.getInt("modulesUsed"));assertEquals(1,s.getInt("completedInStep"))
    }

    @Test fun lateOldProcessReceiptCannotCreditAStartOrCreateANewDaily() {
        val s=task(AutomationJob.Experience).put("pending",pending()).put("selectedStage",44)
        val receipt=JSONObject().put("id","old").put("attempted",true).put("delivered",true).put("at",1200)
        val tab=control(80,"UI/[Script]LowerMenuButtonSlot (2)")
        val oldFrame=frame(4,2000,tab,pid=10)
        val newFrame=frame(4,2000,tab,pid=20)
        assertFalse(CruiseResume.oldBattleInput(s,oldFrame))
        assertTrue(CruiseResume.oldBattleInput(s,newFrame))
        val notBattle=task().put("pending",pending().put("purpose","plan_reward"))
        assertFalse(CruiseResume.oldBattleInput(notBattle,newFrame))
        assertTrue(CruiseResume.begin(s,newFrame,receipt,2000,true))
        assertFalse(s.has("pending"));assertEquals(3,s.getInt("turns"))
        for(n in 5L..9L)assertNull(tick(s,frame(n,2400+n*500,tab,pid=20)))
        assertEquals("recovering",s.getString("status"));assertEquals(5,s.getInt("modulesUsed"))
        assertEquals(44,s.getInt("selectedStage"));assertEquals(10,s.getJSONObject("checkpoint").getInt("pid"))
    }

    @Test fun freshProgressCreditsDefenseAndEgoOnlyForAPriorMatchingDeliveredStart() {
        for(kind in listOf("delivered","selecting","foreign","manual")) {
            val s=task().put("soloDefenseUsed",2).put("defenseLimited",true).put("defenseStarted","10/44/2")
                .put("egoLedger",JSONObject().put("round",2).put("uses",JSONObject().put("0",3))
                    .put("done",JSONObject().put("0","selected")))
                .put("egoIntent",JSONObject().put("phase","selected"))
            if(kind!="selecting")s.put(CruiseBattleWait.KEY,JSONObject().put("start",true).put("pid",10)
                .put("controller",if(kind=="foreign")45 else 44).put("round",2).put("after",1600))
            fun next(g:Long,t:Long)=frame(g,t,start,b=battle(round=3)).also {
                if(kind=="manual")it.raw.put("lastUserInput",JSONObject().put("at",1700))
            }
            assertTrue(CruiseResume.begin(s,next(4,2000),null,2000,automatic=kind!="manual"))
            assertNull(kind,tick(s,next(5,2400)));assertNull(kind,tick(s,next(6,3000)))
            assertEquals(kind,"running",s.getString("status"));assertFalse(kind,s.has("egoIntent"))
            assertEquals(kind,if(kind=="delivered")3 else 2,s.getInt("soloDefenseUsed"))
            assertEquals(kind,if(kind=="delivered")4 else 3,s.getJSONObject("egoLedger").getJSONObject("uses").getInt("0"))
            assertEquals(kind,3,s.getInt("turns"))
        }
    }

    @Test fun existingStartJournalReturnsOnlyOnItsOriginalEpochAndWithNoStaleSamples() {
        for(epoch in listOf(1,2)) {
            val p=pending().put("checkedAt",1500).put("receiptAt",1400).put("reason","game_frames_stalled")
                .put("readyFrame",JSONObject().put("at",1800)).put("transitionAt",1700)
            val s=task().put(CruiseBattleReceipt.KEY,p)
            CruiseResume.networkInterrupted(s)
            assertTrue(CruiseResume.networkRecovered(s,frame(4,2000,start,epoch=epoch,b=battle()),2000))
            assertFalse(s.has(CruiseBattleReceipt.KEY))
            assertNull(tick(s,frame(5,2400,start,epoch=epoch,b=battle())))
            assertNull(tick(s,frame(6,3000,start,epoch=epoch,b=battle())))
            if(epoch==1) {
                val check=s.getJSONObject(CruiseBattleReceipt.KEY)
                assertEquals("running",s.getString("status"));assertEquals("old",check.getString("id"))
                assertEquals(1500L,check.getLong("checkedAt"));assertEquals(1100L,check.getLong("createdAt"))
                assertFalse(check.has("readyFrame"));assertFalse(check.has("transitionAt"))
            } else {
                assertFalse(s.has(CruiseBattleReceipt.KEY));assertEquals("recovering",s.getString("status"))
            }
            assertEquals(3,s.getInt("turns"))
        }
    }

    @Test fun aTypedSavedExplorationCanBeReopenedButNotReplacedOrAutoStarted() {
        val s=task()
        val directory=control(75,"Stage/[Button]EnterMirrorDungeon")
        fun directoryFrame(g:Long,t:Long)=frame(g,t,directory,pid=20,models=listOf(mirror("Cruise.MirrorSave"))).also {
            it.raw.getJSONArray("controls").getJSONObject(0).put("navigationStageRoute","MirrorDirectory")
        }
        assertTrue(CruiseResume.begin(s,directoryFrame(4,2000),null,2000,true))
        assertNull(tick(s,directoryFrame(5,2400)))
        assertEquals(directory,tick(s,directoryFrame(6,3000))?.control)
        val path="[Canvas]RatioMainUI/[Rect]PanelRoot/[UIPanel]MirrorDungeonEntranceScrollUIPanel(Clone)/[Rect]CheckPopup/PanelGroup/PopupBase/Container/[Script]ReEntryPanel/[Button]ConfirmReEnter"
        val confirmed=control(78,path)
        val entrance=mirror("MainUI.MirrorDungeonEntranceScrollUIPanel").put("resumeConfirm",78)
        val noSave=JSONObject(entrance.toString()).put("running",false).put("entryConfirm",78)
        assertNull(tick(s,frame(7,3500,confirmed,pid=20,models=listOf(noSave))))
        assertNull(tick(s,frame(8,4100,confirmed,pid=20,models=listOf(noSave))))
        assertNull(tick(s,frame(9,4700,confirmed,pid=20,models=listOf(entrance))))
        assertEquals(confirmed,tick(s,frame(10,5300,confirmed,pid=20,models=listOf(entrance)))?.control)
        val node=control(79,"Map Canvas/Surface/MirrorDungeonNodeUI/Node")
        val map=mirror("Dungeon.Mirror.MirrorDungeonUIManager")
        assertNull(tick(s,frame(11,5900,node,pid=20,models=listOf(map))))
        assertNull(tick(s,frame(12,6500,node,pid=20,models=listOf(map))))
        assertEquals("paused",s.getString("status"));assertEquals(3,s.getInt("turns"))
        assertEquals(5,s.getInt("modulesUsed"));assertEquals(1,s.getInt("completedInStep"))
    }

    @Test fun automaticRecoveryResamplesAPostDisconnectTouchWithoutReplayingTheOldAction() {
        val s=task()
        CruiseResume.networkInterrupted(s)
        fun manual(g:Long,t:Long)=frame(g,t,resume,b=battle()).also {
            it.raw.put("lastUserInput",JSONObject().put("at",1700))
        }
        assertTrue(CruiseResume.networkRecovered(s,manual(4,2000),2000))
        assertEquals(0L,s.getLong("resumeTouchAt"))
        assertNull(tick(s,manual(5,2400)))
        assertEquals("recovering",s.getString("status"));assertEquals(0,s.optInt("recoverySteps"))
        assertTrue(s.has(CruiseTouch.KEY))
        assertNull(tick(s,manual(6,3000)))
        assertEquals(1700L,s.optLong("resumeTouchAt"))
        assertFalse(s.has("pending"))
        assertNull(tick(s,manual(7,3400)))
        assertEquals(resume,tick(s,manual(8,4000))?.control)
    }

    @Test fun failedOrUnobservedInputDuringAShortNetworkPopupIsNotReplayed() {
        val s=task().put("pending",pending())
        CruiseResume.networkInterrupted(s)
        val failed=JSONObject().put("id","old").put("attempted",true).put("delivered",false).put("at",1400)
        CruiseResume.networkReceipt(s,s.getJSONObject("pending"),failed)
        CruiseReceipts.settle(s,failed)
        // The popup appeared and disappeared while pending; there is no popupNetwork model journal yet.
        assertFalse(s.has("popupNetwork"))
        assertTrue(CruiseResume.networkRecovered(s,frame(4,2000,start,b=battle()),2000))
        assertNull(tick(s,frame(5,2400,start,b=battle())));assertNull(tick(s,frame(6,3000,start,b=battle())))
        assertEquals("recovering",s.getString("status"));assertEquals(3,s.getInt("turns"));assertFalse(s.has("pending"))
    }

    private fun reopenedTask() = task().apply {
        put("status","paused")
        getJSONObject("checkpoint").put("battleRound",1).put("mirrorDungeon",8)
        put("lastInput",JSONObject().put("pid",10).put("purpose","battle_smart")
            .put("attempted",false).put("delivered",false))
        put("smartHand",JSONObject().put("scope","10/44/1").put("focused",false)
            .put("links",JSONArray(listOf(link(1),link(2)))))
        put("smartGuardEvidence",JSONObject())
        put("battleResponse",JSONObject().put("pid",10).put("controller",44).put("round",1).put("start",false))
    }
    private fun link(n:Int)=JSONObject().put("action",n).put("unit",n).put("identity",10100+n)
    private fun unselected(n:Int)=link(n).put("selectedDefense",false).put("equipped",false)
        .put("targetAction",0).put("portrait",n*15).put("picked",0).put("hand",JSONArray().put(JSONObject()))
    private fun reopenedFrame(gen:Long,at:Long, mutate:JSONObject.()->Unit={}) = frame(gen,at,start,pid=20,
        b=battle(1,77).put("liveControllers",1).put("selectedAll",false).put("endEnabled",true)
            .put("slotCount",2).put("tactics",true).put("focused",false).put("defenseComplete",true)
            .put("defenseSlots",JSONArray(listOf(unselected(2),unselected(1)))).apply(mutate),
        models=listOf(mirror("Cruise.MirrorSave").put("dungeon",8)))

    @Test fun manualMirrorReentryRebuildsOnlyAnUntouchedMatchingFirstHand() {
        val s=reopenedTask()
        assertTrue(CruiseResume.begin(s,reopenedFrame(5,2000),null,2000))
        assertNull(tick(s,reopenedFrame(6,2400)))
        assertNull(tick(s,reopenedFrame(6,2850)))
        assertEquals("recovering",s.getString("status"))
        assertNull(tick(s,reopenedFrame(7,3000)))
        assertEquals("running",s.getString("status"))
        assertEquals(77,s.getJSONObject("checkpoint").getInt("battle"))
        assertEquals(20,s.getJSONObject("checkpoint").getInt("pid"))
        for(key in listOf("smartHand","battleResponse","smartGuardEvidence","battleRejoin","selected","pending"))
            assertFalse(key,s.has(key))
        assertEquals(3,s.getInt("turns"))
        assertEquals(5,s.getInt("modulesUsed"))
        assertEquals(1,s.getInt("completedInStep"))
    }

    @Test fun aDifferentOrAlreadyEditedHandNeverInheritsTheOldGesture() {
        for (case in listOf("different","equipped","edited","duplicate","focused","partial","frozen","epoch","theme",
            "auto","submitted","ambiguous","later","otherController","hidden","journal","missing")) {
            val s=reopenedTask()
            when(case) {
                "submitted" -> s.getJSONObject("lastInput").put("attempted",true)
                "ambiguous" -> s.getJSONObject("lastInput").remove("delivered")
                "theme" -> s.getJSONObject("checkpoint").put("mirrorRun","2:1:1300:true:false")
                "journal" -> s.put("shopTransaction",JSONObject())
            }
            assertTrue(case,CruiseResume.begin(s,reopenedFrame(5,2000),null,2000,case=="auto"))
            for ((gen,at) in listOf(6L to 2400L,7L to 3100L,8L to 11200L)) {
                if(s.optString("status")=="paused")break
                val fresh=reopenedFrame(if(case=="frozen")6L else gen,at) {
                    val rows=getJSONArray("defenseSlots")
                    when(case) {
                        "different" -> rows.getJSONObject(0).put("identity",10915)
                        "equipped" -> rows.getJSONObject(1).put("equipped",true)
                        "edited" -> rows.getJSONObject(0).put("picked",12001)
                        "duplicate" -> rows.put(1,unselected(2))
                        "focused" -> put("focused",true)
                        "partial" -> put("defenseComplete",false)
                        "missing" -> rows.getJSONObject(1).remove("picked")
                        "later" -> put("round",2)
                        "otherController" -> put("controllerId",129)
                    }
                }
                if(case=="epoch")fresh.raw.put("displayEpoch",2)
                if(case=="hidden")fresh.raw.put("privateDisplay",true)
                assertNull(case,tick(s,fresh))
            }
            assertNotEquals(case,"running",s.getString("status"))
            assertEquals(case,44,s.getJSONObject("checkpoint").getInt("battle"))
            assertEquals(case,3,s.getInt("turns"))
            assertFalse(case,s.has("pending"))
        }
    }
}
