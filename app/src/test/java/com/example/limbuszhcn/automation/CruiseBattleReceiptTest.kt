package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseBattleReceiptTest {
    private fun state()=JSONObject().put("status","running").put("turns",4).put("pending",JSONObject()
        .put("id","start-1").put("purpose","start").put("pid",12).put("displayEpoch",1)
        .put("generation",20).put("createdAt",1000).put("battleController",44).put("battleRound",3))
    private fun receipt()=JSONObject().put("id","start-1").put("delivered",false).put("attempted",true)
        .put("reason","touch_cancelled").put("at",2200)
    private fun frame(generation:Long=21,round:Int=3,bar:Boolean=true,ended:Boolean=false)=CruiseFrame(
        12,generation,3000,1600,720,
        if(ended)listOf(CruiseControl(2,"Map Canvas/MirrorDungeonFloorUI_ScrollRect/MirrorDungeonNodeUI",emptyList(),10.0,10.0))
        else if(bar)listOf(CruiseControl(1,"Battle/Start",emptyList(),10.0,10.0,role="battle_start")) else emptyList(),
        "battle",JSONObject().put("privateDisplay",true).put("displayEpoch",1)
            .put("battle",JSONObject().put("active",!ended).put("controllerId",44).put("turnKnown",true).put("round",round)))
    private fun begin(s:JSONObject=state()):JSONObject {
        assertTrue(CruiseBattleReceipt.begin(s,frame(),receipt(),3000))
        CruiseReceipts.settle(s,receipt())
        assertFalse(s.has("pending"));assertEquals(4,s.getInt("turns"))
        return s
    }
    @Test fun cancelledUpCanBeReconciledByActualBattleCompletionWithoutReplayingStart() {
        val s=begin();CruiseBattleReceipt.next(s,frame(22,ended=true),3200)
        assertFalse(s.has(CruiseBattleReceipt.KEY));assertEquals(5,s.getInt("turns"))
        assertEquals("battle_ended",s.getJSONObject("battleStartEvidence").getString("result"))
        CruiseBattleReceipt.next(s,frame(23,ended=true),3300);assertEquals(5,s.getInt("turns"))
        assertFalse(receipt().getBoolean("delivered"))
    }
    @Test fun hiddenBarMustRemainAbsentAcrossFreshFramesBeforeAcceptingAnimation() {
        val s=begin();CruiseBattleReceipt.next(s,frame(22,bar=false),3200)
        CruiseBattleReceipt.next(s,frame(22,bar=false),3800);assertEquals(4,s.getInt("turns"))
        CruiseBattleReceipt.next(s,frame(23,bar=false),3900);assertEquals(5,s.getInt("turns"))
    }
    @Test fun unchangedOrUnknownBattlePausesWithoutCountingOrRetrying() {
        val s=begin();CruiseBattleReceipt.next(s,frame(23),11001)
        assertEquals("paused",s.getString("status"));assertEquals(4,s.getInt("turns"))
        assertTrue(s.has(CruiseBattleReceipt.KEY));assertFalse(s.has("pending"))
    }
    @Test fun nextRoundInTheSameControllerIsProgressButAReusedDifferentControllerIsNot() {
        val s=begin();CruiseBattleReceipt.next(s,frame(22,round=4),3200);assertEquals(5,s.getInt("turns"))
        val other=begin();val changed=frame(22,round=4);changed.raw.getJSONObject("battle").put("controllerId",45)
        CruiseBattleReceipt.next(other,changed,3200);assertEquals(4,other.getInt("turns"))
    }
    @Test fun manualTouchDisplayChangeTruncationOrOldFrameCannotProveTheResult() {
        for(kind in listOf("touch","display","truncated","old")) {
            val s=begin();val f=frame(if(kind=="old")20 else 22,ended=true)
            when(kind) {
                "touch"->f.raw.put("lastUserInput",JSONObject().put("at",1500))
                "display"->f.raw.put("displayEpoch",2)
                "truncated"->f.raw.put("truncated",true)
            }
            CruiseBattleReceipt.next(s,f,3200);assertEquals(kind,4,s.getInt("turns"))
        }
    }
    @Test fun purchasesAndUntouchedOrUnrelatedReceiptsNeverEnterBattleReconciliation() {
        for(purpose in listOf("plan_shop_buy","plan_refill","plan_mirror_receive","select")) {
            val s=state();s.getJSONObject("pending").put("purpose",purpose)
            assertFalse(CruiseBattleReceipt.begin(s,frame(),receipt(),3000))
        }
        assertFalse(CruiseBattleReceipt.begin(state(),frame(),receipt().put("attempted",false),3000))
        assertFalse(CruiseBattleReceipt.begin(state(),frame(),receipt().put("id","another"),3000))
    }
}
