package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Cruise193Test {
    @Test fun unattemptedBattleTapReplansOnlyWithinSameRoundAndBoundedRetries() {
        val pending=JSONObject().put("id","input").put("purpose","start").put("pid",4)
            .put("generation",10).put("createdAt",1000).put("battleController",123).put("battleRound",1)
        val state=JSONObject().put("pending",pending).put("turns",0).put("battlePhase","selecting")
        val battle=JSONObject().put("active",true).put("turnKnown",true).put("controllerId",123).put("round",1)
        val raw=JSONObject().put("privateDisplay",true).put("battle",battle)
        val frame=CruiseFrame(4,11,2000,1200,800,emptyList(),"battle",raw)
        val receipt=JSONObject().put("id","input").put("delivered",false).put("attempted",false).put("reason","target_missing")
        assertTrue(CruiseReceipts.retryBattle(state,frame,receipt,2000))
        assertEquals(0,state.getInt("turns"))
        assertEquals("selecting",state.getString("battlePhase"))
        assertFalse(CruiseReceipts.retryBattle(state,frame,JSONObject(receipt.toString()).put("attempted",true),2000))
        battle.put("round",2);assertFalse(CruiseReceipts.retryBattle(state,frame,receipt,2000));battle.put("round",1)
        raw.put("lastUserInput",JSONObject().put("at",1500));assertFalse(CruiseReceipts.retryBattle(state,frame,receipt,2000));raw.remove("lastUserInput")
        pending.put("purpose","plan_daily_entry");assertFalse(CruiseReceipts.retryBattle(state,frame,receipt,2000));pending.put("purpose","start")
        assertTrue(CruiseReceipts.retryBattle(state,frame,receipt,2100))
        assertTrue(CruiseReceipts.retryBattle(state,frame,receipt,2200))
        assertFalse(CruiseReceipts.retryBattle(state,frame,receipt,2300))
        CruiseReceipts.settle(state,receipt)
        assertFalse(state.has("pending"));assertEquals(0,state.getInt("turns"))
    }
    @Test fun changedGuardBeforeStartReplansOnlyBeforeDownWithTheSameRoundAndNoPlayerInput() {
        fun state()=JSONObject().put("pending",JSONObject().put("id","guard-start").put("purpose","start")
            .put("pid",4).put("generation",10).put("createdAt",1000)
            .put("battleController",123).put("battleRound",1)).put("turns",0)
        val battle=JSONObject().put("active",true).put("turnKnown",true).put("controllerId",123).put("round",1)
        val raw=JSONObject().put("privateDisplay",true).put("battle",battle)
        val frame=CruiseFrame(4,11,2000,1200,800,emptyList(),"battle",raw)
        val receipt=JSONObject().put("id","guard-start").put("delivered",false)
            .put("attempted",false).put("reason","battle_guard_changed")
        val s=state()
        assertTrue(CruiseReceipts.retryBattle(s,frame,receipt,2000))
        assertEquals(0,s.getInt("turns"))
        assertEquals(3400,s.getLong("nextActionAt"))
        assertFalse(CruiseReceipts.retryBattle(state(),frame,JSONObject(receipt.toString()).put("attempted",true),2000))
        assertFalse(CruiseReceipts.retryBattle(state(),frame,JSONObject(receipt.toString()).put("delivered",true),2000))
        assertFalse(CruiseReceipts.retryBattle(state(),frame.copy(pid=5),receipt,2000))
        assertFalse(CruiseReceipts.retryBattle(state(),frame.copy(generation=9),receipt,2000))
        raw.put("lastUserInput",JSONObject().put("at",1500))
        assertFalse(CruiseReceipts.retryBattle(state(),frame,receipt,2000));raw.remove("lastUserInput")
        battle.put("round",2)
        assertFalse(CruiseReceipts.retryBattle(state(),frame,receipt,2000));battle.put("round",1)
        repeat(2){assertTrue(CruiseReceipts.retryBattle(s,frame,receipt,2100+it*100L))}
        assertFalse(CruiseReceipts.retryBattle(s,frame,receipt,2400))
    }

    @Test fun changedFixedDefenseBeforeDownReplansWithoutSpendingAndClearsOnlyPendingInput() {
        val pending=JSONObject().put("id","fixed").put("purpose","battle_defense").put("pid",4)
            .put("generation",10).put("createdAt",1000).put("battleController",123).put("battleRound",1)
        val s=JSONObject().put("pending",pending).put("defenseWaiting","round:card")
            .put("defenseInput",JSONObject().put("action",1)).put("defenseRound","round").put("soloDefenseUsed",0)
        val battle=JSONObject().put("active",true).put("turnKnown",true).put("controllerId",123).put("round",1)
        val raw=JSONObject().put("privateDisplay",true).put("battle",battle)
        val f=CruiseFrame(4,11,2000,1200,800,emptyList(),"battle",raw)
        val receipt=JSONObject().put("id","fixed").put("delivered",false).put("attempted",false)
            .put("reason","battle_defense_changed")
        assertTrue(CruiseReceipts.retryBattle(s,f,receipt,2000))
        assertFalse(CruiseReceipts.retryBattle(s,f,JSONObject(receipt.toString()).put("attempted",true),2100))
        raw.put("lastUserInput",JSONObject().put("at",1500))
        assertFalse(CruiseReceipts.retryBattle(s,f,receipt,2200));raw.remove("lastUserInput")
        assertTrue(CruiseReceipts.retryBattle(s,f,receipt,2300))
        assertTrue(CruiseReceipts.retryBattle(s,f,receipt,2400))
        assertFalse(CruiseReceipts.retryBattle(s,f,receipt,2500))
        CruiseReceipts.settle(s,receipt)
        assertFalse(s.has("defenseWaiting"));assertFalse(s.has("defenseInput"));assertFalse(s.has("pending"))
        assertEquals("round",s.getString("defenseRound"));assertEquals(0,s.getInt("soloDefenseUsed"))
    }

    @Test fun briefHeartbeatDelayDoesNotHideOverlayButBackgroundDoes() {
        val frame=JSONObject().put("schema",1).put("foreground",true).put("focused",false).put("observedElapsed",1000)
        assertTrue(CruiseProgress.showOverlay(frame,4000))
        assertFalse(CruiseProgress.showOverlay(JSONObject(frame.toString()).put("foreground",false),1100))
        assertFalse(CruiseProgress.showOverlay(frame,11001))
        assertFalse(CruiseProgress.showOverlay(frame,900))
        assertFalse(CruiseProgress.showOverlay(null,1000))
    }
    @Test fun dailyResumeReturnsThroughItsOwnFormationBackDespiteUnderlyingCloseButtons() {
        val back=CruiseControl(7,"[Canvas]RatioMainUI/[Rect]PanelRoot/[UIPanel]PersonalityFormationUIPanel(Clone)/[Button]Back",emptyList(),50.0,50.0)
        val underlying=listOf("First","Second").mapIndexed {i,name->
            CruiseControl(20+i,"Root/Daily/List/$name/Panel/Nested/[Button]Close",emptyList(),90.0,100.0)
        }
        val raw=JSONObject().put("models",JSONArray().put(JSONObject().put("type","MainUI.FormationUIPanel").put("battle",true)))
        val state=JSONObject().put("status","paused").put("plan",CruisePlanSettings(daily=true).plan().json())
        fun frame(at:Long)=CruiseFrame(4,10,at,1200,800,underlying+back,"formation",raw)
        assertTrue(CruiseResume.begin(state,frame(1000),null,1000))
        assertNull(CruiseResume.next(state,frame(1000),1000))
        val action=CruiseResume.next(state,frame(2500),2500)
        assertEquals(back,action!!.control)
        assertEquals("recover",action.purpose)
        assertEquals("recovering",state.getString("status"))
        assertFalse(state.has("planTransaction"))
    }
}
