package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class InterruptedLinkTest {
    private val card=JSONObject().put("action",441).put("control",51).put("identity",10316).put("stage","card")
        .put("slotEnd",83).put("target",84).put("skill",1031603)
    private val request=JSONObject().put("id","a").put("pid",3).put("purpose","battle_smart")
        .put("smartInput",card).put("battleController",81).put("battleRound",2).put("control",51)
        .put("generation",10L).put("slotEnd",83).put("createdAt",4200L).put("displayEpoch",8L)
    private val receipt=JSONObject().put("id","a").put("attempted",true).put("delivered",false)
        .put("at",4400L).put("reason","skill_slot_changed")
    private val move=JSONObject().put("action",441).put("ordered",true)
    private val hand=JSONObject().put("scope","3/81/2").put("stage","card").put("moves",JSONArray().put(move))
    private val s=JSONObject().put("status","running").put("smartHand",hand).put("smartInput",card)
    private val live=JSONObject().put("action",441).put("identity",10316).put("unit",55).put("picked",0)
        .put("targetAction",0).put("playable",true)
    private val b=JSONObject().put("controllerId",81).put("round",2).put("turnKnown",true)
        .put("active",true).put("focused",true).put("slotCount",1).put("defenseComplete",true)
        .put("defenseSlots",JSONArray().put(live))
    private fun read(n:Long,epoch:Long=8):Boolean{
        val f=CruiseFrame(3,n,3600+n*100,1200,800,emptyList(),"fight",
            JSONObject().put("displayEpoch",epoch).put("battle",b))
        return InterruptedLink.waiting(s,hand,f,b,f.elapsed)
    }
    @Test fun samePairNeedsTwoNewSamplesBeforeReplanningOnlyThatCard(){
        assertTrue(SmartBattle.rejected(s,request,receipt))
        assertTrue(read(11));assertTrue(read(11));assertTrue(hand.has("stage"))
        assertTrue(read(12));assertFalse(read(13))
        assertEquals("running",s.getString("status"))
        assertFalse(hand.has("stage"));assertFalse(s.has("smartInput"))
        assertTrue(move.getBoolean("interruptionChecked"))
    }
    @Test fun completingDuringCancelNeverReopensOrTogglesTheCard(){
        assertTrue(SmartBattle.rejected(s,request,receipt))
        assertTrue(read(11))
        live.put("picked",51).put("targetAction",84);b.put("selectedAll",true)
        assertTrue(read(12));assertTrue(read(13));assertFalse(read(14))
        assertEquals("card",hand.getString("stage"));assertFalse(move.has("interruptionChecked"))
    }
    @Test fun lateReceiptOrDisplaySwitchRequiresOriginalOwnership(){
        assertFalse(SmartBattle.rejected(s,request,JSONObject(receipt.toString()).put("id","stale")))
        assertFalse(SmartBattle.rejected(s,request,JSONObject(receipt.toString()).put("delivered",true)))
        assertFalse(SmartBattle.rejected(s,JSONObject(request.toString()).put("slotEnd",52),receipt))
        assertTrue(SmartBattle.rejected(s,request,receipt))
        assertTrue(read(12,9))
        assertEquals("recovering",s.getString("status"));assertTrue(hand.has("stage"))
    }
}
