package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseThemeRefreshTest {
    private val strategy=MirrorStrategy(themeWeights=mapOf(100 to -10),themeRefreshLimit=2)
    private val theme=JSONObject().put("type","MirrorDungeonSelectThemeItemUI").put("theme",100).put("normal",true).put("select",1).put("cardHeight",300)
    private fun frame(left:String="7/7",floor:Int=2,generation:Long=4,cards:Boolean=true):CruiseFrame {
        val models=JSONArray().put(JSONObject().put("type","MirrorDungeonSelectThemeUIPanel").put("refresh",2).put("refreshCount",left))
            .put(JSONObject().put("type","Dungeon.Mirror.MirrorDungeonUIManager").put("floor",floor))
        if(cards)models.put(theme)
        return CruiseFrame(17,generation,3000,1200,800,
            listOf(CruiseControl(1,"Theme/Card",listOf("卡包"),300.0,300.0,"mirror_theme"),CruiseControl(2,"Theme/Refresh",emptyList(),1000.0,100.0)),
            "theme",JSONObject().put("models",models))
    }
    private fun next(s:JSONObject,f:CruiseFrame,now:Long=3000,p:MirrorStrategy=strategy)=CruiseThemes.next(s,f,
        CruisePlanRunner.data(f,"MirrorDungeonSelectThemeItemUI"),p,false,now)
    @Test fun floorPermissionAppliesAfterClearedFloorBeforeStartingAnyPaidPicker() {
        val picks=MirrorPicks(packBudget=60,packPerFloor=20,skipPackFloors=setOf(1,2,15))
        assertEquals(picks,MirrorPicks.parse(JSONObject(picks.json().toString())))
        for(floor in listOf(null,0,1,2,15,16))assertEquals(0,picks.packLimitFor(10,floor))
        assertEquals(30,picks.packLimitFor(10,3));assertEquals(60,picks.packLimitFor(59,4))
        for(bad in listOf("[0]","[16]","[1,1]","[false]","[1.2]","[\"1\"]"))
            assertThrows(Exception::class.java){MirrorPicks.parse(JSONObject().put("skipPackFloors",JSONArray(bad)))}
        fun run(cleared:Int):JSONObject {
            val s=JSONObject()
            val f=frame("0/3",floor=1)
            val models=f.raw.getJSONArray("models")
            models.getJSONObject(0).put("instance",13).put("detect",3).put("detecting",false)
            models.getJSONObject(1).put("clearedFloor",cleared)
            models.put(JSONObject().put("type","Cruise.MirrorSave").put("running",true).put("totalStarlight",900))
            val p=strategy.copy(picks=picks.copy(common=listOf(1109)))
            next(s,f.copy(controls=f.controls+CruiseControl(3,"Theme/Detect",emptyList(),50.0,60.0)),p=p)
            return s
        }
        assertFalse(run(0).has(CruisePackObservation.KEY))
        assertEquals(3,run(1).getJSONObject(CruisePackObservation.KEY).getInt("floor"))
    }

    @Test fun guideCanOptInToOneExactLineTwoObservationAfterLastFreePage() {
        val current=MirrorGuide.Rabbit.strategy(160)
        val old=current.copy(floorThemes=mapOf("hard:5" to listOf(1109)),
            picks=MirrorPicks(packBudget=20,line2Only=true))
        val plan=MirrorStrategy.parse(old.json())
        assertEquals(160,plan.observationBudget);assertTrue(plan.picks.line2Only)
        assertEquals(20,plan.picks.packBudget)
        for(gifts in listOf(0,160)) {
            val preset=MirrorGuide.Rabbit.task(gifts).strategy.picks
            assertEquals(100,preset.packBudget)
            assertEquals(20,preset.packPerFloor)
            assertEquals(0,MirrorGuide.Rabbit.task(gifts,false).strategy.picks.packBudget)
        }
        assertEquals(0,MirrorGuide.Thrill.task(0,true).strategy.picks.packBudget)
        fun begin(card:Int=1112,floor:Int=4,count:String="0/3",spent:Int=0):JSONObject?{
            val s=JSONObject().put("packSpent",spent)
            val f=frame(count,floor)
            val models=f.raw.getJSONArray("models")
            models.getJSONObject(0).put("instance",13).put("detect",3).put("detecting",false)
            models.getJSONObject(2).put("hard",true).put("theme",card)
            models.put(JSONObject().put("type","Cruise.MirrorSave").put("running",true).put("totalStarlight",900))
            CruiseThemes.next(s,f.copy(controls=f.controls+CruiseControl(3,"Theme/Detect",emptyList(),50.0,60.0)),
                listOf(theme),plan,true,3000)
            return s.optJSONObject(CruisePackObservation.KEY)
        }
        assertEquals("[1109]",begin()?.optJSONArray("order")?.toString())
        assertNull(begin(1109));assertNull(begin(floor=3));assertNull(begin(spent=20))
        assertNull(begin(count="1/3"));assertNull(begin(count="?"))
        assertNull(CruisePackObservation.quote(JSONObject().put("before",900).put("after",879),900,20))
    }

    @Test fun rabbitComparesEncounterPoolsOnlyAfterPreferencesAndDoesNotBuyExtraRefreshes() {
        fun pick(plan:MirrorStrategy,first:Int=1103,second:Int=1124):Int? {
            theme.put("theme",first)
            val raw=frame(left="0/7",floor=3)
            raw.raw.getJSONArray("models").put(JSONObject(theme.toString()).put("theme",second).put("select",3))
            val other=CruiseControl(3,"Theme/Other",listOf("卡包"),600.0,300.0,"mirror_theme")
            return next(JSONObject(),raw.copy(controls=raw.controls+other),p=plan)?.control?.id
        }
        val guide=MirrorGuide.Rabbit.strategy()
        // 1124 has two 6+7 abnormality nodes plus a 6+16 boss in b509.
        assertEquals(1,pick(guide))
        assertEquals(3,pick(guide,1124,1103))
        assertEquals(1,pick(guide,1104,1124))
        assertEquals(3,pick(guide,1124,1313))
        assertEquals(1,pick(guide.copy(floorThemes=mapOf("normal:4" to listOf(1124))),1124,1313))
        assertEquals(1,pick(guide.copy(themeWeights=mapOf(1124 to 9)),1124,1104))
        assertTrue(RabbitThemes.risk(1113)>RabbitThemes.risk(1109))
        assertEquals(3,pick(guide,1119,1124))
        assertEquals(3,pick(guide,1119,1017))
        assertEquals(1,pick(guide.copy(floorThemes=mapOf("normal:4" to listOf(1119))),1119,1017))
        assertEquals(1,pick(guide.copy(floorThemes=mapOf("normal:4" to listOf(1103,1124)))))
        assertEquals(1,pick(guide.copy(themeWeights=mapOf(1103 to 2))))
        assertEquals(1,pick(MirrorStrategy()))
        assertEquals(1,pick(MirrorGuide.Thrill.strategy()))
        assertEquals(1,pick(guide,90001,90002))
        assertEquals(0,RabbitThemes.risk(90001))
    }

    @Test fun bonusRefreshCountersAreAcceptedWithoutAssumingThreeOrOneDigit() {
        assertEquals(7 to 7,CruiseThemes.refreshCount("<color=#fff>7</color> / 7"))
        assertEquals(10 to 12,CruiseThemes.refreshCount("10/12"))
        assertNull(CruiseThemes.refreshCount("7/3"));assertNull(CruiseThemes.refreshCount("3"))
        val s=JSONObject();assertEquals(2,next(s,frame())?.control?.id)
        assertEquals(7,s.getJSONObject("themeRefreshTx").getInt("before"))
    }
    @Test fun mixedRunTogglesAtRequestedPackEvenWhenMapStillShowsClearedFloor() {
        fun pick(s:JSONObject,index:Int,cleared:Int,hard:Boolean,now:Long,toggle:Boolean=true):CruiseBattle.Action? {
            theme.put("normal",!hard).put("hard",hard)
            val f=frame(left="0/7",floor=index,generation=now)
            CruisePlanRunner.data(f,"Dungeon.Mirror.MirrorDungeonUIManager").single().put("clearedFloor",cleared)
            if(toggle)CruisePlanRunner.data(f,"MirrorDungeonSelectThemeUIPanel").single().put("difficultyToggle",2)
            return CruiseThemes.next(s,f,CruisePlanRunner.data(f,"MirrorDungeonSelectThemeItemUI"),strategy,false,now,hardFromFloor=3)
        }
        assertEquals("plan_theme",pick(JSONObject(),1,0,false,3000)?.purpose)
        for(index in 1..2) {
            val state=JSONObject()
            assertEquals(2,pick(state,index,1,false,3000)?.control?.id)
            assertNull(pick(state,index,1,false,3200))
            assertEquals(1,state.getInt("difficultyAttempts"))
            assertEquals("plan_theme",pick(state,index,1,true,4200)?.purpose)
        }
        assertNull(pick(JSONObject(),2,1,false,3000,toggle=false))
        assertEquals("plan_theme",pick(JSONObject(),3,2,true,3000)?.purpose)
        assertNull(pick(JSONObject(),5,4,true,3000))
    }
    @Test fun extendedHardCardsUseTheConfiguredRefreshAndSelection() {
        for(floor in listOf(5,10)) {
            theme.put("normal",false).put("hard",true).put("hardOnly",false).put("infinity",true)
            val s=JSONObject()
            val f=frame(left="1/1",floor=floor)
            val offered=CruisePlanRunner.data(f,"MirrorDungeonSelectThemeItemUI")
            assertEquals(2,CruiseThemes.next(s,f,offered,strategy,true,3000)?.control?.id)
            val after=frame(left="0/1",floor=floor,generation=5)
            val selected=CruiseThemes.next(s,after,CruisePlanRunner.data(after,"MirrorDungeonSelectThemeItemUI"),strategy,true,5000)
            assertEquals(1,selected?.control?.id)
            assertEquals("plan_theme",selected?.purpose)
            assertEquals(1,s.optInt("themeRefreshUsed"))
            assertFalse(s.has("themeRefreshTx"))
        }
    }
    @Test fun waitsThroughEmptyAnimationAndCountsOnlyOneConfirmedDebit() {
        val s=JSONObject();next(s,frame())
        assertNull(next(s,frame(cards=false,generation=5),4000))
        assertTrue(s.has("themeRefreshTx"));assertEquals(0,s.optInt("themeRefreshUsed"))
        assertEquals(2,next(s,frame("6/7",generation=6),5000)?.control?.id)
        assertEquals(1,s.getInt("themeRefreshUsed"))
        assertNull(next(s,frame("6/7",generation=7),6000))
        assertEquals(1,next(s,frame("5/7",generation=8),7000)?.control?.id)
        assertEquals(2,s.getInt("themeRefreshUsed"));assertFalse(s.has("themeRefreshTx"))
    }
    @Test fun temporaryMissingCardsDoNotRestorePerFloorAllowance() {
        val s=JSONObject();val one=strategy.copy(themeRefreshLimit=1)
        next(s,frame(),p=one)
        assertEquals(1,next(s,frame("6/7",generation=5),4000,one)?.control?.id)
        assertNull(next(s,frame("6/7",cards=false,generation=6),5000,one))
        s.remove("planNavigation")
        // The card was already selected after the debit. An empty animation frame
        // must neither refresh again nor replay its still-unconfirmed drag.
        assertNull(next(s,frame("6/7",generation=7),6000,one))
        assertEquals(1,s.getInt("themeRefreshUsed"))
        s.remove("planNavigation")
        assertEquals(2,next(s,frame(floor=3,generation=8),7000,one)?.control?.id)
        assertEquals(0,s.getInt("themeRefreshUsed"))
    }
    private fun interrupted(reason:String="touch_cancelled",attempted:Boolean=true,control:Int=2):JSONObject {
        val s=JSONObject()
        assertEquals(2,next(s,frame())?.control?.id)
        val pending=JSONObject().put("purpose","plan_navigate").put("id","refresh").put("createdAt",3000)
            .put("pid",17).put("generation",4).put("control",control)
        s.put("pending",pending)
        assertTrue(CruiseReceipts.settle(s,JSONObject().put("id","refresh").put("delivered",false)
            .put("attempted",attempted).put("reason",reason).put("at",3100)))
        return s
    }
    private fun bg(at:Long,count:String="7/7")=frame(count,generation=5).copy(elapsed=at).apply {
        raw.put("privateDisplay",true).put("capturedElapsed",at)
    }
    @Test fun cancelledRefreshReconcilesInBackgroundWithoutBuyingAgainOrInventingADebit() {
        val s=interrupted()
        assertNull(next(s,bg(3600),3600))
        assertNull(next(s,bg(3600),6500)) // repeated reads of a stale capture
        assertEquals("plan_theme",next(s,bg(6900),6900)?.purpose)
        assertEquals(0,s.optInt("themeRefreshUsed"));assertTrue(s.getBoolean("themeRefreshClosed"))
        assertFalse(s.has("themeRefreshTx"))
        assertEquals(2,next(s,frame(floor=3,generation=7),7900)?.control?.id)
        assertFalse(s.optBoolean("themeRefreshClosed"))
    }
    @Test fun lateActualDebitWinsAndCancelledDragUsesExistingOneRetryLimit() {
        val s=interrupted()
        assertNull(next(s,bg(3600),3600))
        val single=strategy.copy(themeRefreshLimit=1)
        assertEquals("plan_theme",next(s,bg(5200,"6/7"),5200,single)?.purpose)
        assertEquals(1,s.optInt("themeRefreshUsed"));assertFalse(s.optBoolean("themeRefreshClosed"))
        val pending=JSONObject().put("id","drag").put("purpose","plan_theme").put("pid",17)
            .put("generation",5).put("control",1).put("dragY",.3)
        fun cancel(at:Long)=CruiseThemes.receipt(s,pending,JSONObject().put("id","drag").put("at",at)
            .put("attempted",true).put("delivered",false).put("reason","touch_cancelled"))
        assertTrue(cancel(5300))
        assertNull(next(s,bg(7200,"6/7").copy(generation=6).apply{theme.put("pinOn",true)},7200,single))
        theme.remove("pinOn")
        assertEquals("plan_theme",next(s,bg(7400,"6/7").copy(generation=6),7400,single)?.purpose)
        pending.put("generation",6)
        assertTrue(cancel(7500))
        assertNull(next(s,bg(9800,"6/7").copy(generation=7),9800,single))
        assertEquals("paused",s.optString("status"))
    }
    @Test fun automaticHandoffCanReceiveCancelledDragBeforeNormalPendingBranch() {
        val s=JSONObject().put("status","recovering")
        val single=strategy.copy(themeRefreshLimit=0)
        assertEquals("plan_theme",next(s,frame(),3000,single)?.purpose)
        s.put("pending",JSONObject().put("id","drag").put("purpose","plan_theme").put("pid",17)
            .put("generation",4).put("control",1).put("dragY",.3))
        val stop=JSONObject().put("id","drag").put("attempted",true).put("delivered",false)
            .put("reason","touch_cancelled").put("at",3150)
        assertTrue(CruiseResume.begin(s,bg(5000),stop,5000,automatic=true))
        assertEquals(3150L,s.getJSONObject("themeSelection").getLong("receiptAt"))
        assertFalse(s.has("pending"))
        assertEquals("plan_theme",next(s,bg(6000),6000,single)?.purpose)
    }

    @Test fun onlyMatchingRefreshCanReconcileAndUnstableScreensNeverQualify() {
        for(s in listOf(interrupted(control=9),interrupted(reason="user_input"))) {
            assertNull(next(s,bg(3500),3500));assertNull(next(s,bg(6100),6100))
            assertTrue(s.has("themeRefreshTx"));assertFalse(s.optBoolean("themeRefreshClosed"))
        }
        val s=interrupted()
        for(key in listOf("touchActive","displayTransition","truncated")) {
            assertNull(next(s,bg(3500),3500))
            assertNull(next(s,bg(6100).apply{raw.put(key,true)},6100))
            assertFalse(s.getJSONObject("themeRefreshTx").has("unchangedAt"))
        }
        assertNull(next(s,bg(6900),6900))
        assertNull(next(s,bg(8200,"5/7"),8200))
        assertTrue(s.has("themeRefreshTx"))
        val rejected=interrupted("display_changed",attempted=false)
        assertFalse(rejected.has("themeRefreshTx"));assertTrue(rejected.has("mirrorRejected"))
        assertEquals(2,next(rejected,bg(4100),4100)?.control?.id)
    }
    @Test fun uncertainDebitAndDifferentFloorNeverRepeatRefresh() {
        val s=JSONObject();next(s,frame())
        assertNull(next(s,frame("5/7",generation=5),125001))
        assertEquals("paused",s.optString("status"));assertTrue(s.has("themeRefreshTx"))
        val changed=JSONObject();next(changed,frame())
        assertNull(next(changed,frame("6/7",floor=3,generation=5),4000))
        assertEquals("paused",changed.optString("status"));assertEquals(0,changed.optInt("themeRefreshUsed"))
    }
    @Test fun restoredPickerSkipsOnlyTheUnreceiptedFloorAndNavigatesFromTheLobby() {
        val s=JSONObject().put("completedInStep",1)
        assertEquals(2,next(s,frame())?.control?.id)
        CruiseThemes.resumeVisit(s,17)
        assertTrue(s.has("themeRefreshTx"))
        CruiseThemes.resumeVisit(s,18)
        assertFalse(s.has("themeRefreshTx"));assertFalse(s.has("planNavigation"))
        assertEquals("18:1:3",s.getString("themeRefreshVisit"))
        CruiseThemes.resumeVisit(s,19)
        assertEquals(1,next(s,frame(generation=1).copy(pid=19),5000)?.control?.id)
        assertEquals(0,s.optInt("themeRefreshUsed"))
        s.remove("planNavigation")
        assertEquals(2,next(s,frame(floor=3,generation=2).copy(pid=19),7000)?.control?.id)
        assertFalse(s.has("themeRefreshClosed"))
    }
    @Test fun completedRefreshUsageSurvivesRestartButAnUnrelatedReceiptDoesNotGetRebound() {
        val s=JSONObject().put("themeRefreshVisit","17:0:3").put("themeRefreshUsed",1)
        CruiseThemes.resumeVisit(s,18)
        assertEquals(2,next(s,frame().copy(pid=18))?.control?.id)
        assertEquals(1,s.getInt("themeRefreshUsed"))
        s.put("completedInStep",1)
        CruiseThemes.resumeVisit(s,19)
        assertEquals("18:0:3",s.getString("themeRefreshVisit"))
        assertTrue(s.has("themeRefreshTx"))
    }
    @Test fun missingCounterDoesNotSilentlyDiscardRequestedRefresh() {
        val s=JSONObject()
        assertNull(next(s,frame(left="? / ?")));assertFalse(s.has("themeRefreshTx"))
        assertNull(next(JSONObject(),frame(floor=-1)))
        assertEquals(1,next(JSONObject(),frame(left="0 / 7"))?.control?.id)
        assertEquals(1,next(JSONObject(),frame(left="? / ?"),p=strategy.copy(themeRefreshLimit=0))?.control?.id)
    }
    @Test fun hiddenLabelUsesBoundModelButNeverGuessesUnlimitedOrConflictingCounts() {
        val panel=JSONObject().put("refreshDataText","<color=white>3</color> / 3").put("refreshAvailable",true)
        assertEquals(3,CruiseThemes.remaining(panel))
        panel.put("refreshCount","2/3")
        assertNull(CruiseThemes.remaining(panel))
        panel.remove("refreshCount");panel.put("refreshAvailable",false)
        assertNull(CruiseThemes.remaining(panel))
        panel.put("refreshDataText","")
        assertEquals(0,CruiseThemes.remaining(panel))
        panel.put("refreshAvailable",true).put("refreshCurrent",-1).put("refreshTotal",-1)
        assertNull(CruiseThemes.remaining(panel))
    }
    @Test fun countLessPickerRequiresNewCardsAndUnchangedBalances() {
        val panel=JSONObject().put("refreshAvailable",true).put("refreshDataText","").put("refreshCurrent",1).put("refreshTotal",1)
        assertEquals(1,CruiseThemes.remaining(panel))
        val balance=JSONObject().put("cost",2787).put("modules",40).put("lunacy",274)
        val tx=JSONObject().put("before",1).put("balances",balance).put("offered",JSONArray(listOf(1030,1406,1408,1410)))
        assertTrue(CruiseThemes.modelRefreshReceived(tx,panel,listOf(1030,1305,1408,1410),balance))
        assertFalse(CruiseThemes.modelRefreshReceived(tx,panel,listOf(1030,1406,1408,1410),balance))
        assertFalse(CruiseThemes.modelRefreshReceived(tx,panel,emptyList(),balance))
        assertFalse(CruiseThemes.modelRefreshReceived(tx,panel,listOf(1030,1305,1408,1410),JSONObject(balance.toString()).put("cost",2737)))
        assertFalse(CruiseThemes.modelRefreshReceived(tx,panel,listOf(1030,1305,1408,1410),null))
    }
}
