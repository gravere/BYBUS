package com.lody.virtual.client.automation;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class LimbusShopOcclusionEvidenceTest {
    @Test public void boundsMetadataAndRejectsObjectNamesUrlsAndPayloads() throws Exception {
        JSONArray raw = new JSONArray().put("UnityEngine.UI.Image").put("UnityEngine.UI.Image")
                .put("MainUI.SkillPopup").put("https://example.test/token").put("player@example.test")
                .put("[Button]Private Name").put(new JSONObject().put("token","private"));
        JSONArray clean = LimbusShopOcclusionEvidence.componentTypes(raw);
        assertEquals(2, clean.length());
        assertEquals("other", clean.getString(1));
        for(int i=0;i<50;i++) raw.put("Game.Component"+i);
        assertEquals(2,LimbusShopOcclusionEvidence.componentTypes(raw).length());
        JSONArray ids=LimbusShopOcclusionEvidence.instanceIds(new JSONArray()
                .put(42).put(-17).put(0).put("player").put(99999999999L).put(3.1));
        assertEquals("[42,-17]",ids.toString());
    }
    @Test public void capturesOnlyFixedCategoriesFromExactRejectedTarget() throws Exception {
        JSONObject frame=new JSONObject().put("generation",23).put("displayEpoch",19);
        JSONObject target=new JSONObject().put("hitSamples",2).put("hittable",false)
                .put("path",new JSONArray().put("[Canvas]MirrorDungeonShop").put("[Button]Close"))
                .put("hitPath",new JSONArray().put("[Canvas]RatioMainUI").put("[Rect]PopupRoot")
                     .put("TextOkUIPopup(Clone)").put("privateName"))
                .put("centreHitPath",new JSONArray().put("[Canvas]MirrorDungeonShop").put("RaycastBlocker"))
                .put("labels",new JSONArray().put("privatePlayerName")).put("x",88);
        JSONObject evidence=LimbusShopOcclusionEvidence.capture(frame,target);
        assertEquals("shop",evidence.getString("targetCategory"));
        assertEquals("close",evidence.getString("targetPart"));
        assertEquals("notice",evidence.getString("hitCategory"));
        assertEquals("other",evidence.getString("hitPart"));
        assertEquals("blocker",evidence.getString("centrePart"));
        assertEquals(23,evidence.getLong("generation"));
        assertEquals(2,evidence.getInt("hitSamples"));
        assertTrue(evidence.getBoolean("hittableKnown"));
        assertFalse(evidence.getBoolean("hittable"));
        assertFalse(evidence.toString().contains("private"));
        assertFalse(evidence.has("x"));
    }
}
