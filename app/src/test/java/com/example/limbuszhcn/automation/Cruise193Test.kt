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
