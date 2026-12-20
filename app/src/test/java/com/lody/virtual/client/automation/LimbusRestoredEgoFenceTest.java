package com.lody.virtual.client.automation;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

public class LimbusRestoredEgoFenceTest {
    private JSONObject request(String purpose) throws JSONException {
        return new JSONObject().put("purpose",purpose).put("pid",12).put("battleController",77)
                .put("battleRound",1).put("createdAt",300L);
    }

    private JSONObject task() throws JSONException {
        // A later settled rebase may retire the restored caster, but the
        // earlier manual fence still owns this round.
        return new JSONObject().put("smartHand",new JSONObject()
                .put(LimbusSmartInput.RESTORED_ORDINARY_FENCE,true)
                .put("slotRebased",true).put("slotScope","12/77/1").put("slotManualAfter",100L));
    }

    @Test public void manualInputBetweenAcceptedFrameAndNewRequestCannotBeOverwritten() throws JSONException {
        JSONObject state=task(), start=request("start"), frame=new JSONObject();
        assertTrue(LimbusSmartInput.attachRestoredCutoff(state,frame,start));
        assertTrue(LimbusSmartInput.restoredCutoffMatches(state,start));
        assertEquals(100L,LimbusSmartInput.manualCutoff(start));
        JSONObject manual=new JSONObject().put("lastUserInput",new JSONObject().put("at",250L));
        assertFalse(LimbusSmartInput.attachRestoredCutoff(state,manual,request("start")));
        assertFalse(LimbusSmartInput.attachRestoredCutoff(state,manual,request("battle_smart")));
    }

    @Test public void missingTamperedOrForeignCutoffCannotDispatch() throws JSONException {
        JSONObject state=task(), start=request("start"), frame=new JSONObject();
        assertFalse(LimbusSmartInput.restoredCutoffMatches(state,start));
        assertTrue(LimbusSmartInput.attachRestoredCutoff(state,frame,start));
        assertFalse(LimbusSmartInput.restoredCutoffMatches(new JSONObject(),start));
        start.put("battleRound",2);
        assertFalse(LimbusSmartInput.restoredCutoffMatches(state,start));
        start.put("battleRound",1).put("restoredOrdinaryManualAfter",200L);
        assertFalse(LimbusSmartInput.restoredCutoffMatches(state,start));
    }

    @Test public void unchangedOrdinaryFlowAndAnimationHoldDoNotGainACutoff() throws JSONException {
        JSONObject start=request("start"), frame=new JSONObject(), normal=new JSONObject();
        assertTrue(LimbusSmartInput.attachRestoredCutoff(normal,frame,start));
        assertTrue(LimbusSmartInput.restoredCutoffMatches(normal,start));
        assertEquals(300L,LimbusSmartInput.manualCutoff(start));
        JSONObject speed=request("battle_ego_speed");
        assertTrue(LimbusSmartInput.attachRestoredCutoff(task(),frame,speed));
        assertTrue(LimbusSmartInput.restoredCutoffMatches(task(),speed));
        assertEquals(300L,LimbusSmartInput.manualCutoff(speed));
    }
}
