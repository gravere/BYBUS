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
        assertEquals(1,pick(guide,1119,1124))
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
