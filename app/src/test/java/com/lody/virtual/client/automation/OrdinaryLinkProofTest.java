package com.lody.virtual.client.automation;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class OrdinaryLinkProofTest {
    private static class Case {
        JSONObject guard, attack, tail, battle, frame, input, desired, task, request, hit;
        Case() throws Exception {
            guard=row(1).put("selectedDefense",true).put("equipped",true).put("picked",201);
            attack=row(2);
            tail=row(3).put("picked",0);
            battle=new JSONObject().put("active",true).put("supported",true).put("turnKnown",true)
                .put("tactics",true).put("defenseComplete",true).put("focused",false).put("selectedAll",false)
                .put("controllerId",54).put("round",1).put("slotCount",3)
                .put("defenseSlots",new JSONArray().put(guard).put(attack).put(tail));
            frame=new JSONObject().put("battle",battle).put("generation",18).put("capturedElapsed",2700)
                .put("displayEpoch",1).put("width",1600).put("height",720);
            JSONObject proof=new JSONObject().put("board",LimbusSmartInput.ordinaryChain(battle))
                .put("after",1000).put("deliveredAt",1100).put("capturedElapsed",2600).put("renderedAfter",2300)
                .put("generation",17).put("epoch",1).put("displayFrames",0).put("width",1600).put("height",720)
                .put("privateDisplay",false);
            input=new JSONObject().put("stage","card").put("action",3).put("identity",10301)
                .put("control",31).put("skill",1030101).put("picked",0).put("target",0).put("quick",false)
                .put("ordinaryCorrection",proof);
            desired=new JSONObject(input.toString());
            task=new JSONObject().put("smartInput",desired)
                .put("battleOptions",new JSONObject().put("smart",new JSONObject().put("enabled",true)));
            request=new JSONObject().put("purpose","battle_smart").put("control",31).put("battleController",54)
                .put("battleRound",1).put("smartInput",input).put("createdAt",2650);
            hit=new JSONObject().put("id",31).put("role","battle_smart_skill");
        }
        boolean matches() {return LimbusSmartInput.matches(task,frame,request,hit);}
    }
    private static JSONObject row(int id) throws Exception {
        return new JSONObject().put("action",id).put("identity",10001+id*100).put("unit",id)
            .put("playable",true).put("equipped",false).put("selectedDefense",false).put("defense",200+id)
            .put("picked",id*10+1).put("hand",new JSONArray().put(new JSONObject().put("id",id*10+1)
                .put("skill",1000101+id*10000)));
    }

    @Test public void correctionRechecksEverySelectedSlotAtDownNotOnlyTheTail() throws Exception {
        Case c=new Case();assertTrue(c.matches());
        c.attack.getJSONArray("hand").getJSONObject(0).put("skill",1020102); // same recycled picked id
        assertFalse(c.matches());
        c=new Case();c.guard.put("selectedDefense",false).put("picked",11);assertFalse(c.matches());
        c=new Case();c.guard.put("defense",301);assertFalse(c.matches());
        c=new Case();c.guard.put("evade",true);assertFalse(c.matches());
        c=new Case();c.tail.put("equipped",true);assertFalse(c.matches());
        c=new Case();c.battle.getJSONArray("defenseSlots").put(c.tail);assertFalse(c.matches());
    }

    @Test public void originalManualCutoffSurvivesTheLaterRequestTime() throws Exception {
        Case c=new Case();assertEquals(1000,LimbusSmartInput.manualCutoff(c.request));
        c.frame.put("lastUserInput",new JSONObject().put("at",2500));assertFalse(c.matches());
        c.frame.put("lastUserInput",new JSONObject().put("at",999));assertTrue(c.matches());
        c.request.put("purpose","start");assertEquals(2650,LimbusSmartInput.manualCutoff(c.request));
    }

    @Test public void correctionProofCannotBeReplacedAfterHostConfirmation() throws Exception {
        Case c=new Case();c.input.getJSONObject("ordinaryCorrection").put("after",2600);assertFalse(c.matches());
        c=new Case();c.input.remove("ordinaryCorrection");assertFalse(c.matches());
        c=new Case();c.frame.put("displayEpoch",2);assertFalse(c.matches());
        c=new Case();c.frame.put("capturedElapsed",2500);assertFalse(c.matches());
        c=new Case();c.frame.put("generation",16);assertFalse(c.matches());
        c=new Case();c.battle.put("selectedAll",true);assertFalse(c.matches());
        c=new Case();c.frame.put("touchActive",true);assertFalse(c.matches());
        c=new Case();c.input.put("ordinaryCorrection",JSONObject.NULL);c.desired.put("ordinaryCorrection",JSONObject.NULL);assertFalse(c.matches());
        c=new Case();c.input.put("ordinaryCorrection","invalid");c.desired.put("ordinaryCorrection","invalid");assertFalse(c.matches());
    }

    @Test public void privateDisplayMustHaveRenderedAfterTheFirstStableSample() throws Exception {
        Case c=new Case();
        for(JSONObject input:new JSONObject[]{c.input,c.desired})
            input.getJSONObject("ordinaryCorrection").put("privateDisplay",true).put("displayFrames",12);
        c.frame.put("privateDisplay",true).put("displayFrames",12).put("displayLastFrameElapsed",2500);
        assertTrue(c.matches());
        c.frame.put("displayFrames",11);assertFalse(c.matches());
        c.frame.put("displayFrames",12).put("displayLastFrameElapsed",2300);assertFalse(c.matches());
    }

    @Test public void relocatedAttackMustStillBeTheOnlyMatchingSkillOnTheSameBoardAtDown() throws Exception {
        Case c=new Case();
        for(JSONObject row:new JSONObject[]{c.guard,c.attack,c.tail})
            row.put("portrait",100+row.getInt("action")).put("targetAction",0);
        c.tail.getJSONArray("hand").getJSONObject(0).put("id",331);
        JSONObject relocated=c.input.getJSONObject("ordinaryCorrection");
        relocated.remove("deliveredAt");
        relocated.put("board",LimbusOrdinaryGuardEvidence.board(c.battle)).put("action",3)
            .put("identity",10301).put("unit",3).put("skill",1030101).put("control",331).put("rebound",true);
        c.input.remove("ordinaryCorrection");
        c.input.put("ordinaryRelocation",relocated).put("control",331).put("ordinaryLinkAfter",1000);
        c.desired=new JSONObject(c.input.toString());c.task.put("smartInput",c.desired);
        c.request.put("control",331);c.hit.put("id",331);
        assertTrue(c.matches());assertEquals(1000,LimbusSmartInput.manualCutoff(c.request));
        c.frame.put("lastUserInput",new JSONObject().put("at",2550));assertFalse(c.matches());
        c.frame.remove("lastUserInput");
        c.tail.getJSONArray("hand").put(new JSONObject().put("id",332).put("skill",1030101));
        assertFalse(c.matches());c.tail.getJSONArray("hand").remove(1);
        c.guard.put("selectedDefense",false).put("picked",11);
        assertFalse(c.matches());
    }
}
