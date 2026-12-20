package com.lody.virtual.client.automation;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

public class BattleSlotFenceTest {
    private JSONObject attack(int id, int identity, int unit) throws Exception {
        return new JSONObject().put("action",id).put("identity",identity).put("unit",unit)
            .put("targetAction",0).put("playable",true).put("picked",id*10)
            .put("selectedDefense",false).put("hand",new JSONArray().put(new JSONObject()
                .put("id",id*10).put("skill",identity*100+1)));
    }

    private JSONObject battle(JSONObject ... slots) throws Exception {
        JSONArray rows=new JSONArray();for(JSONObject row:slots) rows.put(row);
        return new JSONObject().put("active",true).put("turnKnown",true).put("focused",false)
            .put("tactics",true).put("defenseComplete",true).put("slotCount",slots.length)
            .put("defenseSlots",rows).put("controllerId",77).put("round",2)
            .put("waveIndex",0).put("selectedAll",true).put("endEnabled",true);
    }

    private JSONObject request(JSONObject b) throws Exception {
        return new JSONObject().put("battleController",77).put("battleRound",2).put("battleWave",0)
            .put("slotTopology",LimbusBattleSlots.layout(b)).put("slotSelections",LimbusBattleSlots.selections(b));
    }

    @Test public void nextRoundAndWaveCannotUseTheOldTouch() throws Exception {
        JSONObject one=attack(1,10415,101),two=attack(2,10101,102);
        JSONObject before=battle(one,two), sent=request(before);
        assertTrue(LimbusBattleSlots.matches(new JSONObject().put("battle",before),sent));
        before.put("round",3);
        assertFalse(LimbusBattleSlots.matches(new JSONObject().put("battle",before),sent));
        before.put("round",2).put("waveIndex",1);
        assertFalse(LimbusBattleSlots.matches(new JSONObject().put("battle",before),sent));
    }

    @Test public void rejectStaleAddressesForGrowShrinkSameCountAndReorder() throws Exception {
        JSONObject one=attack(1,10415,101),two=attack(2,10415,101),three=attack(3,10101,103);
        JSONObject sent=request(battle(one,two));
        for(JSONObject different:new JSONObject[]{battle(one,two,three),battle(two),battle(two,one),
                battle(one,attack(2,10415,212)),battle(one,attack(2,10101,101))})
            assertFalse(LimbusBattleSlots.matches(new JSONObject().put("battle",different),sent));
    }

    @Test public void unexplainedHoleIsNotADecreaseAndFormalStaggerCanBeOmittedFromSelection() throws Exception {
        JSONObject one=attack(1,10415,101),two=attack(2,10101,102);
        assertNull(LimbusBattleSlots.layout(battle(one).put("slotCount",2)));
        assertNull(LimbusBattleSlots.layout(battle(one,one)));
        two.put("playable",false).put("picked",0);
        assertNull(LimbusBattleSlots.layout(battle(one,two)));
        two.put("unableToAct",true);
        assertNotNull(LimbusBattleSlots.selections(battle(one,two)));
        two.put("playable",true);
        assertNull(LimbusBattleSlots.layout(battle(one,two)));
    }

    @Test public void egoPopupCannotFollowRecycledActionIdToAReplacementUnit() throws Exception {
        JSONObject intent=new JSONObject().put("strictSlotOwner",true).put("action",4)
            .put("slotOwnerIdentity",10415).put("slotOwnerUnit",111);
        JSONObject model=new JSONObject().put("action",4).put("identity",10415).put("unit",111);
        JSONObject chain=new JSONObject().put("action",4).put("unit",111);
        JSONObject ego=new JSONObject().put("slots",new JSONArray().put(model)).put("chain",new JSONArray().put(chain));
        assertTrue(LimbusEgoInput.sameSlotOwner(intent,ego));
        chain.put("unit",222);
        assertFalse(LimbusEgoInput.sameSlotOwner(intent,ego));
        model.put("unit",222);
        assertFalse(LimbusEgoInput.sameSlotOwner(intent,ego));
        model.remove("unit");chain.put("unit",111);
        assertTrue(LimbusEgoInput.sameSlotOwner(intent,ego));
        ego.remove("chain");
        assertFalse(LimbusEgoInput.sameSlotOwner(intent,ego));
    }

    @Test public void litStartDoesNotProveAnUnlinkedSlotAndSelectedCastIsModeBound() throws Exception {
        JSONObject one=attack(1,10415,101),two=attack(2,10101,102).put("picked",0);
        JSONObject b=battle(one,two);
        assertNull(LimbusBattleSlots.selections(b));
        int skill=2010721;
        two.put("picked",990);
        JSONObject cast=new JSONObject().put("action",2).put("identity",10101).put("selected",20107)
            .put("selectedSkill",skill).put("mode","StableOverclock");
        JSONObject chain=new JSONObject().put("action",2).put("unit",102).put("selectedSkill",skill).put("selectedControl",990);
        b.put("ego",new JSONObject().put("open",false).put("encounterKnown",true)
            .put("slots",new JSONArray().put(cast)).put("chain",new JSONArray().put(chain)));
        assertNotNull(LimbusBattleSlots.selections(b));
        JSONObject locked=request(b);
        assertTrue(LimbusBattleSlots.matches(new JSONObject().put("battle",b),locked));
        cast.put("mode","UnstableOverclock"); // same visible button is not the same cast
        assertFalse(LimbusBattleSlots.matches(new JSONObject().put("battle",b),locked));
        cast.put("mode","StableOverclock");chain.put("unit",103);
        assertNull(LimbusBattleSlots.selections(b));
    }
}
