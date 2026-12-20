package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class HelmBattlePauseProvenanceTest {
    private class Case {
        val row=JSONObject().put("action",1).put("identity",10415).put("unit",1)
            .put("playable",true).put("equipped",true).put("selectedDefense",false)
            .put("picked",0).put("defense",201).put("portrait",101).put("targetAction",0)
            .put("hand",JSONArray().put(JSONObject().put("id",11).put("skill",1041501)))
        val battle=JSONObject().put("active",true).put("supported",true).put("turnKnown",true)
            .put("controllerId",1768398).put("round",2).put("focused",false).put("tactics",true)
            .put("defenseComplete",true).put("slotCount",1).put("selectedAll",false)
            .put("endEnabled",true).put("guardDrawing",false).put("defenseSlots",JSONArray().put(row))
        val proof=JSONObject().put("scope","12/1768398/2").put("action",1).put("identity",10415)
            .put("control",201).put("skill",0).put("sent",1000L).put("deliveredAt",1200L)
            .put("corrections",1).put("blocked",true)
        val move=JSONObject().put("action",1).put("identity",10415).put("guard",true)
            .put("requireGuard",true).put("linkedDefense",201)
        val hand=JSONObject().put("scope","12/1768398/2").put("focused",false)
            .put("moves",JSONArray().put(move)).put("links",JSONArray().put(JSONObject(move.toString())
                .put("control",201).put("skill",0)))
            .put("at",1).put("orders",0).put("prepared",true).put("skip",true)
            .put("generation",1).put("since",1200L).put("ordinaryLink",proof)
        val state=JSONObject().put("status","running").put("battlePhase","selecting")
            .put("phaseSince",1200L).put("policy","winrate").put("smartHand",hand)
            .put("battleOptions",CruiseBattleOptions(smart=SmartPolicy(enabled=true)).json())
        fun frame(now:Long,gen:Long=20,pid:Int=12)=CruiseFrame(pid,gen,now,1600,720,
            listOf(CruiseControl(500,"Battle/start",emptyList(),1400.0,450.0,"battle_start"),
                CruiseControl(501,"Battle/winrate",emptyList(),1400.0,250.0,"battle_winrate"),
                CruiseControl(201,"Battle/guard",emptyList(),180.0,380.0,"battle_defense_skill")),
            "battle",JSONObject().put("battle",battle).put("displayEpoch",1).put("capturedElapsed",now))
        fun tick(now:Long,gen:Long=20,pid:Int=12)=HelmBattle.turn(state,frame(now,gen,pid),now,battle,"selecting")
        fun pause() {
            assertNull(tick(10000).action)
            assertEquals("paused",state.getString("status"))
        }
        fun resume() {
            assertTrue(CruiseResume.begin(state,frame(12000,21),null,12000))
            state.put("status","running")
        }
    }

    @Test fun guardTimeoutRetainsIntentAndExhaustedDeliveryBudget() {
        val c=Case();c.pause()
        assertSame(c.hand,c.state.getJSONObject("smartHand"))
        assertSame(c.proof,c.hand.getJSONObject("ordinaryLink"))
        assertEquals(1200L,c.proof.getLong("deliveredAt"))
        assertEquals(1,c.proof.getInt("corrections"))
        assertTrue(c.proof.getBoolean("blocked"))
        assertEquals(201,c.hand.getJSONArray("moves").getJSONObject(0).getInt("linkedDefense"))
        assertFalse(c.state.has("pending"))
    }

    @Test fun continueDoesNotGrantAnotherTouchOrResetAnExhaustedCorrection() {
        val c=Case();c.pause();c.resume()
        assertNull(c.tick(13000,22).action)
        assertSame(c.hand,c.state.getJSONObject("smartHand"))
        assertEquals(1,c.proof.getInt("corrections"))
        assertEquals(1000L,c.proof.getLong("sent"))
        assertTrue(c.proof.getBoolean("blocked"))
        assertFalse(SmartBattle.canSubmit(c.state,c.battle))
        assertFalse(c.state.has("pending"))
    }

    @Test fun onlyFreshSameRoundGameProofCanCompleteTheRetainedGuard() {
        val c=Case();c.pause();c.resume()
        assertNull(c.tick(13000,22).action)
        c.row.put("selectedDefense",true).put("picked",201)
        c.battle.put("selectedAll",true)
        val action=c.tick(14000,23).action
        assertEquals("start",action?.purpose)
        assertEquals(500,action?.control?.id)
        assertEquals(1,c.proof.getInt("corrections"))
    }

    @Test fun anotherRoundOrProcessCannotReplayRetainedGuardInput() {
        for(changedPid in listOf(false,true)) {
            val c=Case();c.pause();c.resume()
            if(!changedPid)c.battle.put("round",3)
            assertNull(c.tick(13000,22,if(changedPid)13 else 12).action)
            assertFalse(c.state.has("pending"))
            assertEquals(1,c.proof.getInt("corrections"))
        }
    }
}
