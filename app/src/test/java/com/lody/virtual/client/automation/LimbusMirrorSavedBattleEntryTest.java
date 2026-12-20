package com.lody.virtual.client.automation;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

public final class LimbusMirrorSavedBattleEntryTest {
    private static final String PATH = "[Canvas]Formation/[Button]StartBattle";

    private JSONObject task() throws Exception {
        return new JSONObject().put("id","original").put("status","running")
                .put(LimbusMirrorSavedBattleEntry.SCOPE,new JSONObject().put("task","original")
                        .put("pid",30).put("dungeon",8).put("floor",0).put("run","0:-1:1004:false:false"));
    }

    private JSONObject formation() throws Exception {
        return new JSONObject().put("type","MainUI.FormationUIPanel").put("instance",-123)
                .put("battle",true).put("mirrorFormation",true).put("showDeck",false).put("stage",11902)
                .put("start",-91).put("cost",0).put("formationId",15).put("canStart",true);
    }

    private JSONObject save(String type) throws Exception {
        return new JSONObject().put("type",type).put("dungeon",8).put("floor",0).put("clearedFloor",-1)
                .put("theme",1004).put("running",true).put("ended",false).put("cleared",false)
                .put("hard",false).put("infinity",false);
    }

    private JSONObject frame(JSONObject panel) throws Exception {
        return new JSONObject().put("pid",30).put("displayEpoch",1).put("navigationSchema",1)
                .put("generation",10).put("focused",true)
                .put("models",new JSONArray().put(panel).put(save("Cruise.MirrorSave")))
                .put("controls",new JSONArray().put(new JSONObject().put("id",-91)
                        .put("enabled",true).put("located",true).put("centered",true)
                        .put("path",new JSONArray(PATH.split("/")))));
    }

    private JSONObject request(JSONObject s,JSONObject f) throws Exception {
        return new JSONObject().put("purpose","plan_battle_entry").put("control",-91).put("path",PATH)
                .put(LimbusMirrorSavedBattleEntry.PROOF,LimbusMirrorSavedBattleEntry.proof(s,f,-91,PATH));
    }

    @Test public void sameStrictFreeOwnerAndExactStartWitnessSurviveFreshCapture() throws Exception {
        JSONObject s=task(), f=frame(formation()), r=request(s,f);
        assertTrue(r.has(LimbusMirrorSavedBattleEntry.PROOF));
        assertTrue(LimbusMirrorSavedBattleEntry.required(s,r));
        assertTrue(LimbusMirrorSavedBattleEntry.matches(s,f.put("generation",11),r));
        assertFalse(LimbusMirrorSavedBattleEntry.matches(s,frame(formation().put("instance",-124)),r));
        assertFalse(LimbusMirrorSavedBattleEntry.matches(s,frame(formation().put("stage",11903)),r));
        assertFalse(LimbusMirrorSavedBattleEntry.matches(s,frame(formation().put("formationId",16)),r));
        assertFalse(LimbusMirrorSavedBattleEntry.matches(s,frame(formation()).put("displayEpoch",2),r));
        assertFalse(LimbusMirrorSavedBattleEntry.matches(s,frame(formation()).put("pid",31),r));
    }

    @Test public void unknownMalformedOrNonzeroQuoteNeverBecomesFree() throws Exception {
        JSONObject s=task(), initial=frame(formation()), r=request(s,initial);
        for(Object cost:new Object[]{null,JSONObject.NULL,"0",false,0.0,0.5,1,5,-1}) {
            JSONObject changed=frame(formation().put("cost",cost));
            assertNull(LimbusMirrorSavedBattleEntry.proof(s,changed,-91,PATH));
            assertFalse(LimbusMirrorSavedBattleEntry.matches(s,changed,r));
        }
    }

    @Test public void duplicateOrForeignOwnersAndDeckPreviewAreRejected() throws Exception {
        JSONObject s=task(), f=frame(formation()), r=request(s,f);
        for(JSONObject bad:new JSONObject[]{formation().put("dailyKind","exp"),
                formation().put("mirrorFormation",false),formation().put("showDeck",true),
                formation().put("canStart",false),formation().put("start",-92)}) {
            assertFalse(LimbusMirrorSavedBattleEntry.matches(s,frame(bad),r));
        }
        for(JSONObject extra:new JSONObject[]{formation(),save("Cruise.MirrorSave"),
                save("Dungeon.Mirror.MirrorDungeonUIManager").put("dungeon",9),
                new JSONObject().put("type","MainUI.MirrorDungeonRewardPopup_Season4")}) {
            JSONObject conflict=frame(formation());
            conflict.getJSONArray("models").put(extra);
            assertFalse(LimbusMirrorSavedBattleEntry.matches(s,conflict,r));
        }
        JSONObject saved=frame(formation());
        saved.getJSONArray("models").getJSONObject(1).put("dungeon",9);
        assertFalse(LimbusMirrorSavedBattleEntry.matches(s,saved,r));
        saved.getJSONArray("models").remove(1);
        assertFalse(LimbusMirrorSavedBattleEntry.matches(s,saved,r));
        JSONObject duplicate=frame(formation());
        duplicate.getJSONArray("controls").put(duplicate.getJSONArray("controls").getJSONObject(0));
        assertFalse(LimbusMirrorSavedBattleEntry.matches(s,duplicate,r));
    }

    @Test public void crossingFloorsMayChangeThemeButNotTheInitialRunTuple() throws Exception {
        JSONObject s=task(), f=frame(formation());
        JSONObject save=f.getJSONArray("models").getJSONObject(1);
        save.put("theme",1005);
        assertNull(LimbusMirrorSavedBattleEntry.proof(s,f,-91,PATH));
        save.put("floor",1).put("clearedFloor",0).put("hard",true);
        assertNotNull(LimbusMirrorSavedBattleEntry.proof(s,f,-91,PATH));
    }

    @Test public void legacyEntryIsUnaffectedAndScopedRequestCannotLoseItsProof() throws Exception {
        JSONObject task=task(), frame=frame(formation()), request=request(task,frame);
        assertFalse(LimbusMirrorSavedBattleEntry.required(task,new JSONObject().put("purpose","plan_navigate")));
        request.remove(LimbusMirrorSavedBattleEntry.PROOF);
        assertTrue(LimbusMirrorSavedBattleEntry.required(task,request));
        assertFalse(LimbusMirrorSavedBattleEntry.matches(task,frame,request));
        task.remove(LimbusMirrorSavedBattleEntry.SCOPE);
        assertFalse(LimbusMirrorSavedBattleEntry.required(task,request));
    }
}
