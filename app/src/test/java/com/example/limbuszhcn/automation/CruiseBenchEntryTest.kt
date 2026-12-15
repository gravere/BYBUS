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

    private fun sent():JSONObject {
        assertNotNull(CruiseMirrorEntry.begin(s,frame(500),panel,start,500))
        return s.getJSONObject("expectedBattleEntry").put("delivered",true)
    }

    @Test fun newPanelMustStabilizeAndReuseOnlyItsCurrentButton() {
        val tx=sent()
        fun fresh(at:Long)=frame(at).copy(controls=listOf(start.copy(id=61)))
        panel.put("instance",85).put("start",61)
        assertNull(CruiseMirrorEntry.retry(s,fresh(11000),tx,11000))
        panel.put("instance",86)
        assertNull(CruiseMirrorEntry.retry(s,fresh(12000),tx,12000))
        assertEquals(61,CruiseMirrorEntry.retry(s,fresh(13000),tx,13000)?.control?.id)
        assertEquals(1,tx.getInt("retries"))
    }

    @Test fun blockedPartyReturnsToSelectionWithoutAddingAnUnrequestedReserve() {
        val tx=sent()
        people.forEachIndexed { i,p ->
            p.put("blocked",i !in setOf(3,4,11)).put("selected",i==3).put("order",if(i==3)1 else 0)
        }
        panel.put("dataSelectedCount",1).put("selectedCount",1)
        fun current(at:Long)=frame(at).copy(controls=listOf(start,start.copy(id=5),start.copy(id=12)))
        assertNull(CruiseMirrorEntry.retry(s,current(11000),tx,11000))
        assertTrue(s.has("expectedBattleEntry"))
        assertNull(CruiseMirrorEntry.retry(s,current(12000),tx,12000))
        assertFalse(s.has("expectedBattleEntry"))
        assertEquals(5,CruiseFormation.select(s,current(13000),panel,13000)?.control?.id)
        people[4].put("order",2).put("selected",true)
        panel.put("dataSelectedCount",2).put("selectedCount",2)
        assertTrue(CruiseFormation.ready(s,current(14000),panel))
        assertNotNull(CruiseMirrorEntry.begin(s,current(14000),panel,start,14000))
        assertEquals(1,s.getJSONObject("expectedBattleEntry").getInt("retries"))
    }

    @Test fun explicitContinueAfterTimeoutDoesNotReplayEntryOrExpireImmediately() {
        val tx=sent().put("retries",2)
        s.put("status","paused")
        assertTrue(CruiseResume.begin(s,frame(150000),null,150000))
        assertEquals(150000L,tx.getLong("at"))
        s.put("status","running")
        assertNull(CruiseMirrorEntry.retry(s,frame(151500),tx,151500))
        assertEquals(51,CruiseMirrorEntry.retry(s,frame(152500),tx,152500)?.control?.id)
    }

    @Test fun alteredStageOrCostAndTransitionsNeverReleaseTheEntryGuard() {
        val tx=sent()
        fun reject(f:CruiseFrame) {
            CruiseMirrorEntry.resume(s,f,11500)
            assertEquals(500L,tx.getLong("at"))
            assertNull(CruiseMirrorEntry.retry(s,f,tx,12000))
            assertNull(CruiseMirrorEntry.retry(s,f.copy(generation=14000),tx,14000))
            assertTrue(s.has("expectedBattleEntry"))
        }
        panel.put("stage",1010);reject(frame(11100))
        panel.put("stage",1001).put("cost",1);reject(frame(11100))
        panel.remove("cost");reject(frame(11100))
        panel.put("cost",0).put("dailyKind","thread");reject(frame(11100))
        panel.remove("dailyKind")
        reject(frame(11100).also{it.raw.put("displayTransition",true)})
        reject(frame(11100).copy(pid=9))
        s.put("pending",JSONObject());reject(frame(11100))
    }

    @Test fun aForegroundFormationOwnsInputEvenIfTheUnderlyingNodeStillExists() {
        val info=CruiseControl(22,"[Script]UIFrontCanvas/[UIPanel]StageInfoUI/X/[Button]EnterButton",emptyList(),100.0,100.0)
        val controls=listOf(info,start.copy(path="UI/Formation/[Button]StartBattle"))
        val step=CruisePlanSettings(mirror=true).plan().steps.single()
        val initial=frame(2600).copy(controls=controls,raw=JSONObject())
        assertNull(CruiseMirror.next(s,initial,step,2600))
        assertEquals("running",s.getString("status"))
        assertFalse(s.has("planNavigation"))
        assertEquals(51,CruiseMirror.next(s,frame(3700).copy(controls=controls),step,3700)?.control?.id)
    }

    @Test fun matchTheFormationAndTwoRealSampleTimesNotTheUnrelatedSceneHash() {
        val tx=sent()
        fun read(gen:Long,at:Long,scene:String)=
            CruiseMirrorEntry.retry(s,frame(at).copy(generation=gen,scene=scene),tx,gen)
        assertNull(read(11100,11000,"tip"))
        assertNull(read(12100,11000,"changed"))
        assertNull(read(12200,11400,"more"))
        assertEquals(51,read(13000,12500,"clear")?.control?.id)
        assertEquals(1,tx.getInt("retries"))
    }

    @Test fun missedActiveFramesRequireTheExactFreeStageAndVisibleVictoryResult() {
        val tx=sent()
        val outcome=JSONObject().put("type","MainUI.BattleResultUIPanel").put("stage",1001)
            .put("victory",true).put("defeat",false).put("confirm",51)
        val result=frame(3500).copy(raw=JSONObject().put("models",JSONArray().put(outcome)),
            controls=listOf(start.copy(path="[Canvas]MirrorDungeonPanels/BattleResultPanel_renewal/ok")))
        assertFalse(CruiseMirrorEntry.resultReached(s,frame(3000),tx))
        assertFalse(CruiseMirrorEntry.resultReached(s,result.copy(pid=44),tx))
        assertFalse(CruiseMirrorEntry.resultReached(s,result.copy(controls=listOf(start)),tx))
        outcome.put("stage",1002)
        assertFalse(CruiseMirrorEntry.resultReached(s,result,tx))
        outcome.put("stage",1001).put("defeat",true)
        assertFalse(CruiseMirrorEntry.resultReached(s,result,tx))
        assertTrue(s.has("expectedBattleEntry"))
        outcome.put("defeat",false)
        assertTrue(CruiseMirrorEntry.resultReached(s,result,tx))
        assertFalse(s.has("expectedBattleEntry"))
        assertFalse(s.has("modulesUsed"))
        assertFalse(s.has("completedInStep"))
    }
}
