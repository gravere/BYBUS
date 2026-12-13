package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseBenchEntryTest {
    private val team=CruiseSinners.set(JSONObject().put("team_number",1),(0..9).toList())
    private val s=JSONObject().put("status","running").put("teamSnapshot",team)
        .put("plan",CruisePlanSettings(mirror=true,battle=false).plan().json())
    private val people=(1..12).map {i->JSONObject().put("type","MainUI.FormationPersonalityUI").put("hasData",true)
        .put("identity",10001+i*100).put("selected",i<=10).put("blocked",false).put("order",i).put("select",i)}
    private val panel=JSONObject().put("type","MainUI.FormationUIPanel").put("maximum",12).put("activeMaximum",7)
        .put("battle",true).put("mirrorFormation",true).put("showDeck",false).put("instance",77).put("stage",1001)
        .put("start",51).put("cost",0).put("canStart",true).put("cachedSelectedCount",12)
        .put("selectedCount",10).put("dataSelectedCount",10)
    private val deck=JSONObject().put("type","MainUI.FormationUIDeckToggle").put("index",0).put("selected",true)
    private val start=CruiseControl(51,"button",emptyList(),200.0,200.0)
    private fun frame(at:Long)=CruiseFrame(3,at,at,1200,800,listOf(start),"formation",
        JSONObject().put("models",JSONArray(people+panel+deck)))
    @Test fun reserveCountMustMatchDistinctPortraitsAndTypedSelection() {
        assertTrue(CruiseFormation.ready(s,frame(0),panel))
        panel.remove("selectedCount")
        panel.put("frontSelectedCount",7)
        assertTrue(CruiseFormation.ready(s,frame(0),panel))
        panel.put("dataSelectedCount",9)
        assertFalse(CruiseFormation.ready(s,frame(0),panel))
        panel.put("dataSelectedCount",10).put("dailyKind","exp")
        assertFalse(CruiseFormation.ready(s,frame(0),panel))
        panel.remove("dailyKind")
        people[9].put("order",9)
        assertFalse(CruiseFormation.ready(s,frame(0),panel))
    }
    @Test fun verifyRepeatedDeliveredStartWithSameTeamAndFreeNodeOnly() {
        assertNotNull(CruiseMirrorEntry.begin(s,frame(500),panel,start,500))
        val tx=s.getJSONObject("expectedBattleEntry")
        fun tick(at:Long)=CruiseMirrorEntry.retry(s,frame(at),tx,at)
        assertNull(tick(11500))
        tx.put("delivered",true)
        panel.put("cost",1)
        assertNull(tick(12000));assertNull(tick(14000))
        panel.put("cost",0)
        assertNull(tick(16000))
        assertEquals(51,tick(17000)?.control?.id)
        assertNull(tick(28000))
        tx.put("delivered",true)
        assertNull(tick(29000));assertNotNull(tick(30000))
        tx.put("delivered",true)
        assertNull(tick(50000));assertNull(tick(52000))
        assertEquals(2,tx.getInt("retries"))
    }
}
