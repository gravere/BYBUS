package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusSmartInput
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** A previously confirmed focused guard may lose its target without losing the card. */
class FocusedGuardTargetProvenanceTest {
    private class Case {
        val guard=JSONObject().put("action",1).put("identity",10415).put("unit",10)
            .put("playable",true).put("equipped",true).put("selectedDefense",true)
            .put("picked",201).put("defense",201).put("portrait",101).put("targetAction",0)
            .put("hand",JSONArray().put(JSONObject().put("id",11).put("skill",1041501)))
        val attack=JSONObject().put("action",2).put("identity",10212).put("unit",20)
            .put("playable",true).put("equipped",false).put("selectedDefense",false)
            .put("picked",21).put("defense",0).put("portrait",102).put("targetAction",53)
            .put("hand",JSONArray().put(JSONObject().put("id",21).put("skill",1021201)))
        val battle=JSONObject().put("active",true).put("supported",true).put("turnKnown",true)
            .put("controllerId",54).put("round",2).put("focused",true).put("tactics",true)
            .put("defenseComplete",true).put("slotCount",2).put("selectedAll",false)
            .put("endEnabled",true).put("guardDrawing",false).put("barRead",7)
            .put("defenseSlots",JSONArray().put(guard).put(attack))
            .put("defenseTargets",JSONArray().put(JSONObject().put("action",52).put("control",402))
                .put(JSONObject().put("action",53).put("control",403)))
        val move=JSONObject().put("action",1).put("identity",10415).put("guard",true)
            .put("requireGuard",true).put("linkedDefense",201).put("linkedTarget",52).put("aimedGuardTarget",52)
        val hand=JSONObject().put("scope","12/54/2").put("focused",true).put("prepared",true)
            .put("moves",JSONArray().put(move)).put("links",JSONArray().put(JSONObject().put("action",2)
                .put("identity",10212).put("control",21).put("skill",1021201).put("original",53)))
            .put("orders",0).put("at",1).put("verified",1).put("generation",10).put("since",1000)
        val state=JSONObject().put("status","running").put("battlePhase","selecting").put("phaseSince",1000)
            .put("smartHand",hand).put("battleOptions",CruiseBattleOptions(smart=SmartPolicy(enabled=true,
                rules=standardRules.filter{it.family==SmartFamily.Spider})).json())
        fun frame(now:Long,gen:Long):CruiseFrame {
            val controls=listOf(
                CruiseControl(101,"Battle/1/Portrait",emptyList(),220.0,420.0,"battle_defense_portrait"),
                CruiseControl(201,"Battle/1/Guard",emptyList(),220.0,370.0,"battle_defense_skill"),
                CruiseControl(21,"Battle/2/Attack",emptyList(),320.0,330.0,"battle_smart_skill"),
                CruiseControl(402,"Battle/Enemy/A",emptyList(),950.0,220.0,"battle_defense_target"),
                CruiseControl(403,"Battle/Enemy/B",emptyList(),1050.0,220.0,"battle_defense_target"),
                CruiseControl(500,"Battle/Start",emptyList(),1400.0,440.0,"battle_start"),
                CruiseControl(501,"Battle/Winrate",emptyList(),1400.0,580.0,"battle_winrate"))
            val raw=JSONObject().put("battle",battle).put("focused",true).put("displayEpoch",1)
                .put("pid",12).put("generation",gen).put("capturedElapsed",now)
                .put("width",1600).put("height",720)
                .put("controls",JSONArray(controls.map { c -> JSONObject().put("id",c.id).put("role",c.role)
                    .put("x",c.x).put("y",c.y).put("enabled",true).put("located",true).put("centered",true) }))
            return CruiseFrame(12,gen,now,1600,720,controls,"battle",raw)
        }
        fun tick(now:Long,generation:Long)=HelmBattle.turn(state,frame(now,generation),now,battle,"selecting")
    }

    @Test fun finishedGuardWithLostTargetAndUnownedPickerDoesNotToggleOrStart() {
        for (surface in listOf("idle","drawing","misleadingReady")) {
            val c=Case()
            when(surface) {
                "drawing" -> c.battle.put("guardDrawing",true)
                "misleadingReady" -> { c.battle.put("selectedAll",true);c.battle.remove("guardDrawing") }
            }
            // A global drawing flag and an exact remembered target do not identify the open picker.
            val guessedDrag=JSONObject().put("stage","card").put("repairLink",true).put("action",1)
                .put("identity",10415).put("picked",201).put("skill",0).put("control",201)
                .put("target",52).put("slotEnd",402)
            assertFalse(surface,LimbusSmartInput.canLink(c.frame(1300,11).raw,guessedDrag))
            assertNull(surface,c.tick(1300,11).action)
            assertNull(surface,c.tick(1700,12).action)
            assertFalse(surface,SmartBattle.canSubmit(c.state,c.battle))
            assertNull(surface,c.tick(6000,13).action)
            assertEquals(surface,"paused",c.state.getString("status"))
            assertEquals(surface,1,c.hand.getInt("at"));assertEquals(surface,1,c.hand.getInt("verified"))
            assertEquals(surface,201,c.guard.getInt("picked"));assertTrue(surface,c.guard.getBoolean("selectedDefense"))
            assertEquals(surface,52,c.move.getInt("linkedTarget"));assertEquals(surface,53,c.attack.getInt("targetAction"))
            assertFalse(surface,c.state.has("smartInput"));assertFalse(surface,c.state.has("pending"))
        }
    }

    @Test fun lateReadbackAllowsStartOnlyAfterOriginalFocusedGuardTargetReturns() {
        val c=Case()
        assertNull(c.tick(1300,11).action)
        c.battle.put("selectedAll",true)
        c.guard.put("targetAction",53) // Even a real, clickable different target is not our link.
        assertNull(c.tick(1700,12).action);assertFalse(SmartBattle.canSubmit(c.state,c.battle))
        c.guard.put("targetAction",52)
        val action=c.tick(2100,13).action
        assertEquals("start",action?.purpose);assertEquals(500,action?.control?.id)
        assertEquals(1,c.hand.getInt("verified"));assertFalse(c.state.has("smartInput"))
    }
}
