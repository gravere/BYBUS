package com.lody.virtual.client.automation;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

public class LimbusSmartInputTest {
    private JSONObject slot(int id, String role, int x) throws Exception {
        return new JSONObject().put("id",id).put("role",role).put("x",x).put("y",40)
            .put("centered",true).put("located",true).put("enabled",true).put("hittable",true);
    }

    @Test public void acceptsOnlyThePlannedFreshPairAndChecksBothHitResults() throws Exception {
        JSONObject source=slot(-12,"battle_smart_skill",34), dest=slot(402,"battle_defense_target",350);
        JSONObject card=new JSONObject().put("skill",1011503).put("id",-12);
        JSONObject row=new JSONObject().put("action",1).put("identity",10115).put("playable",true)
            .put("picked",11).put("hand",new JSONArray().put(card));
        JSONObject aim=new JSONObject().put("action",52).put("control",402);
        JSONObject battle=new JSONObject().put("tactics",true).put("active",true).put("focused",true)
            .put("supported",true).put("turnKnown",true).put("controllerId",34).put("round",2)
            .put("defenseComplete",true).put("defenseSlots",new JSONArray().put(row))
            .put("defenseTargets",new JSONArray().put(aim));
        JSONObject f=new JSONObject().put("width",800).put("height",600).put("battle",battle)
            .put("controls",new JSONArray().put(source).put(dest)).put("hitTestTarget",-12).put("hitTestEnd",402);
        JSONObject input=new JSONObject().put("stage","card").put("action",1).put("identity",10115)
            .put("skill",1011503).put("control",-12).put("slotEnd",402).put("target",52).put("picked",11);
        JSONObject task=new JSONObject().put("smartInput",new JSONObject(input.toString()))
            .put("battleOptions",new JSONObject().put("smart",new JSONObject().put("enabled",true)));
        JSONObject request=new JSONObject().put("smartInput",input).put("purpose","battle_smart")
            .put("control",-12).put("slotEnd",402).put("battleController",34).put("battleRound",2);
        assertTrue(LimbusSmartInput.matches(task,f,request,source));
        assertSame(dest,LimbusSmartInput.linkEndpoint(f,request));
        assertNull(LimbusEgoInput.linkEndpoint(f,request));
        dest.put("hittable",false);
        assertNull(LimbusSmartInput.linkEndpoint(f,request));
        dest.put("hittable",true);
        assertNull(LimbusSmartInput.linkEndpoint(f.put("hitTestEnd",301),request));
        f.put("hitTestEnd",402);
        for (String key : new String[]{"truncated","displayTransition","touchActive"}) {
            assertNull(LimbusSmartInput.linkEndpoint(f.put(key,true),request));
            f.remove(key);
        }
        assertFalse(LimbusSmartInput.matches(task,f,request.put("slotEnd",403),source));
        request.put("slotEnd",402);
        input.put("slotEnd",404);
        assertFalse(LimbusSmartInput.matches(task,f,request,source));
        input.put("slotEnd",402);
        card.put("skill",1011501);
        assertFalse(LimbusSmartInput.matches(task,f,request,source));
        card.put("skill",1011503);
        battle.put("focused",false);
        assertFalse(LimbusSmartInput.matches(task,f,request,source));
        battle.put("focused",true);
        battle.getJSONArray("defenseTargets").put(new JSONObject(aim.toString()));
        assertNull(LimbusSmartInput.linkEndpoint(f,request));
    }
}
