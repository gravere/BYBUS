package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Cruise305Test {
    private fun frame(vararg models:JSONObject,controls:List<CruiseControl> = emptyList(),pid:Int=12,at:Long=5000)=
        CruiseFrame(pid,4,at,1200,800,controls,"formation",JSONObject().put("models",JSONArray(models)))
    private fun ending()=JSONObject().put("status","running").put("plan",AutomationPlan(listOf(
        AutomationStep(AutomationJob.Mirror,1,JSONObject().put("existingMirror","Discard"))),AutomationBudget(0,0)).json())
        .put("existingMirrorTx",JSONObject().put("pid",12).put("mode","Discard").put("hard",true).put("phase","ending"))

    @Test fun newRunEntranceInvalidatesOnlyAnUnsentStaleLobbyLookup() {
        val lobby=JSONObject().put("type","Cruise.MirrorSave").put("running",true).put("hard",false)
        val panel=JSONObject().put("type","MainUI.MirrorDungeonEntranceScrollUIPanel").put("running",false)
            .put("entryConfirm",22).put("entryCancel",23).put("enter",21)
        val c=listOf(21,22,23).map { CruiseControl(it,"Entrance/$it",emptyList(),100.0,100.0) }
        for(phase in listOf("new","navigate","discardSent")) {
            val s=ending()
            if(phase=="new")s.remove("existingMirrorTx") else s.getJSONObject("existingMirrorTx").put("phase",phase)
                .put("modulesBefore",12).put("sentAt",4900)
            assertNull(CruiseExistingMirror.next(s,frame(lobby,panel,controls=c),5000))
            assertEquals(phase!="discardSent",s.optBoolean("existingMirrorChecked"))
            assertFalse(s.has("planNavigation"))
        }
        val s=ending()
        s.getJSONObject("existingMirrorTx").put("phase","navigate")
        panel.put("running",true)
        assertNull(CruiseExistingMirror.next(s,frame(lobby,panel,controls=c),5000))
        assertFalse(s.optBoolean("existingMirrorChecked"))
    }

    @Test fun endingReturnsFromLobbyButOnlyTheRealEntranceCompletesPreflight() {
        for(pid in listOf(12,15)) {
            val s=ending()
            val empty=JSONObject().put("type","Cruise.MirrorSave").put("running",false)
            val drive=CruiseControl(21,"[Canvas]MainLobbyUIPanel/[Script]LowerMenuButtonSlot (2)",emptyList(),100.0,100.0)
            assertEquals(drive,CruiseExistingMirror.next(s,frame(empty,controls=listOf(drive),pid=pid),5000)?.control)
            assertFalse(s.optBoolean("existingMirrorChecked"));assertEquals("running",s.getString("status"))
            val entrance=JSONObject().put("type","MainUI.MirrorDungeonEntranceScrollUIPanel").put("running",false)
            assertNull(CruiseExistingMirror.next(s,frame(empty,entrance,pid=pid,at=6000),6000))
            assertTrue(s.getBoolean("existingMirrorChecked"));assertFalse(s.has("existingMirrorTx"))
            assertFalse(s.has("mirrorRewardTx"))
        }
    }
    @Test fun stillRunningEntranceCannotBeMistakenForFinishedOrAbandonedAgain() {
        val s=ending()
        val entrance=JSONObject().put("type","MainUI.MirrorDungeonEntranceScrollUIPanel").put("running",true)
            .put("hard",true).put("ended",false).put("enter",21)
        val c=CruiseControl(21,"Entrance/Enter",emptyList(),100.0,100.0)
        assertNull(CruiseExistingMirror.next(s,frame(entrance,controls=listOf(c)),5000))
        assertFalse(s.optBoolean("existingMirrorChecked"));assertFalse(s.has("planNavigation"))
    }
    @Test fun everyUnavailableSinnerConvergesWithoutDroppingTheSavedBench() {
        val order=listOf(12,2,11,5,7,9,6,8,4,1,10,3)
        for(blocked in 1..12) for(cap in listOf(7,11,12)) for(substitutes in listOf(false,true)) {
            val team=CruiseSinners.set(JSONObject().put("team_number",1),order.map{it-1})
            val original=team.toString()
            val s=JSONObject().put("status","running").put("teamSnapshot",team)
                .put("plan",CruisePlanSettings(mirror=true,battle=false,strategy=MirrorStrategy(useAvailableSubstitutes=substitutes)).plan().json())
            val people=(1..12).map {i->JSONObject().put("type","MainUI.FormationPersonalityUI").put("hasData",true)
                .put("identity",10001+i*100).put("selected",i!=blocked).put("blocked",i==blocked)
                .put("order",order.indexOf(i)+1).put("select",i)}
            val panel=JSONObject().put("type","MainUI.FormationUIPanel").put("maximum",cap).put("activeMaximum",7)
                .put("battle",true).put("mirrorFormation",true).put("showDeck",false)
            val slot=JSONObject().put("type","MainUI.FormationUIDeckToggle").put("index",0).put("selected",true)
            val controls=(1..12).map{CruiseControl(it,"UI/$it",emptyList(),100.0,100.0)}
            val wanted=order.filter{it!=blocked}.take(cap)
            var ready=false
            for(tick in 1..30) {
                val selected=people.filter{it.getBoolean("selected")}
                panel.put("selectedCount",selected.size).put("dataSelectedCount",selected.size).put("canStart",selected.isNotEmpty())
                val f=frame(*(people+panel+slot).toTypedArray(),controls=controls,at=tick*2000L)
                if(CruiseFormation.ready(s,f,panel)){ready=true;break}
                val action=CruiseFormation.select(s,f,panel,tick*2000L)
                assertEquals("running",s.getString("status"))
                assertNotNull("blocked=$blocked cap=$cap tick=$tick",action)
                val member=people[action!!.control.id-1]
                assertFalse(member.getBoolean("blocked"))
                val wasSelected=member.getBoolean("selected")
                member.put("selected",!wasSelected)
                if(!wasSelected)member.put("order",(selected.maxOfOrNull{it.getInt("order")}?:0)+1)
            }
            assertTrue(ready)
            assertEquals(wanted,people.filter{it.getBoolean("selected")}.sortedBy{it.getInt("order")}.map{(it.getInt("identity")-10001)/100})
            assertEquals(original,team.toString())
            panel.put("canStart",false)
            assertFalse(CruiseFormation.ready(s,frame(*(people+panel+slot).toTypedArray()),panel))
        }
    }
}
