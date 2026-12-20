package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseMirrorSavedBattleEntryTest {
    private val id="same-mirror"
    private val c=CruiseControl(-91,"[Canvas]Formation/[Button]StartBattle",emptyList(),100.0,150.0)
    private fun task(scoped:Boolean=true)=JSONObject().put("id",id).put("status","running").apply {
        if(scoped)put(CruiseMirrorMapRecovery.SCOPE,JSONObject().put("task",id).put("pid",30)
            .put("dungeon",8).put("floor",0).put("run","0:-1:1004:false:false"))
    }
    private fun form()=JSONObject().put("type","MainUI.FormationUIPanel").put("instance",-123)
        .put("start",c.id).put("battle",true).put("mirrorFormation",true).put("showDeck",false)
        .put("cost",0).put("stage",11902).put("canStart",true)
    private fun frame(m:JSONObject,extra:JSONObject?=null):CruiseFrame {
        val models=JSONArray().put(m).put(JSONObject().put("type","Cruise.MirrorSave")
            .put("dungeon",8).put("floor",0).put("clearedFloor",-1).put("theme",1004)
            .put("running",true).put("hard",false).put("infinity",false).put("cleared",false).put("ended",false))
        extra?.let(models::put)
        val controls=JSONArray().put(JSONObject().put("id",c.id).put("path",JSONArray(c.path.split('/')))
            .put("enabled",true).put("located",true).put("centered",true))
        val f=JSONObject().put("pid",30).put("generation",22).put("displayEpoch",1)
            .put("focused",true).put("navigationSchema",1).put("models",models).put("controls",controls)
        return CruiseFrame(30,22,500,1200,800,listOf(c),"formation",f)
    }
    @Test fun scopedInitialStartCreatesJournalOnlyForExactFreeMirrorOwner() {
        val good=form(); val ready=task()
        assertEquals("plan_battle_entry",CruiseMirrorEntry.begin(ready,frame(good),good,c,500)?.purpose)
        assertEquals(11902,ready.getJSONObject("expectedBattleEntry").getInt("freeStage"))
        for(bad in listOf(form().apply{remove("cost")},form().put("cost","0"),form().put("cost",1))) {
            val s=task()
            assertNull(CruiseMirrorEntry.begin(s,frame(bad),bad,c,500))
            assertFalse(s.has("expectedBattleEntry"))
            assertEquals("paused",s.optString("status"))
        }
        val s=task()
        assertNull(CruiseMirrorEntry.begin(s,frame(good,form()),good,c,500))
        assertFalse(s.has("expectedBattleEntry"))
    }
    @Test fun ordinaryUnscopedPathsKeepTheirExistingSemantics() {
        val unknown=form().apply{remove("cost")}
        val s=task(false)
        assertNotNull(CruiseMirrorEntry.begin(s,frame(unknown),unknown,c,500))
        assertTrue(s.has("expectedBattleEntry"))
        assertFalse(s.getJSONObject("expectedBattleEntry").has("freeStage"))
    }
}
