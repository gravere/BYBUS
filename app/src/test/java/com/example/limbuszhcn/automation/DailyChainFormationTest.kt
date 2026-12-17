package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DailyChainFormationTest {
    private val order=listOf(6,3,0,9,8,4,5,7,1,11,2,10)
    private val team=CruiseSinners.set(JSONObject().put("team_number",1),order)
    private val state=JSONObject().put("status","running").put("teamSnapshot",team)
    private val panel=JSONObject().put("type","MainUI.FormationUIPanel").put("maximum",12)
        .put("activeMaximum",7).put("dailyBatonPass",true).put("battle",true).put("showDeck",true)
        .put("dailyKind","exp").put("canStart",true)
    private val deck=JSONObject().put("type","MainUI.FormationUIDeckToggle").put("index",0).put("selected",true)
    private val people=(0..11).map{i->JSONObject().put("type","MainUI.FormationPersonalityUI")
        .put("identity",10101+100*i).put("hasData",true).put("select",i+1).put("blocked",false)
        .put("order",order.indexOf(i)+1)}
    private val controls=(1..12).map{CruiseControl(it,"UI/$it",emptyList(),100.0,100.0)}
    private fun frame(count:Int,label:String="frontSelectedCount"):CruiseFrame {
        people.forEach{it.put("selected",it.getInt("order")<=count)}
        panel.remove("frontSelectedCount")
        panel.remove("selectedCount")
        panel.put("dataSelectedCount",count).put(label,minOf(count,7))
        return CruiseFrame(12,count.toLong(),1000L+count*1000,1200,800,controls,"formation",
            JSONObject().put("models",JSONArray(people+panel+deck)))
    }

    @Test fun bothDailyTypesFillTheRequestedBenchInOrderEvenIfTheLabelStopsAtSeven() {
        for(kind in listOf("exp","thread"))for(frontOnly in listOf(true,false)) {
            panel.put("dailyKind",kind).put("maximum",if(frontOnly)12 else 7)
            val label=if(frontOnly)"frontSelectedCount" else "selectedCount"
            state.remove("planNavigation")
            for(n in 0..11) {
                val f=frame(n,label)
                assertFalse(CruiseFormation.ready(state,f,panel))
                assertEquals(order[n]+1,CruiseFormation.select(state,f,panel,f.elapsed)?.control?.id)
            }
            assertTrue(CruiseFormation.ready(state,frame(12,label),panel))
            assertEquals(order,CruiseSinners.order(team))
        }
    }

    @Test fun aRealTotalOrSmallerSavedRosterWins() {
        panel.put("maximum",9)
        assertTrue(CruiseFormation.ready(state,frame(9),panel))
        val f=frame(10)
        assertEquals(order[9]+1,CruiseFormation.select(state,f,panel,f.elapsed)?.control?.id)
        panel.put("maximum",12)
        state.put("teamSnapshot",CruiseSinners.set(team,order.take(8)))
        assertTrue(CruiseFormation.ready(state,frame(8),panel))
        assertTrue(CruiseFormation.ready(state,frame(8,"selectedCount").also{panel.put("selectedCount",8)},panel))
    }

    @Test fun explicitNonChainStageAndUnconfirmedSevenNeverGuessAnExtraSlot() {
        panel.put("dailyBatonPass",false)
        assertTrue(CruiseFormation.ready(state,frame(7,"selectedCount"),panel))
        panel.remove("dailyBatonPass")
        panel.put("maximum",7)
        assertTrue(CruiseFormation.ready(state,frame(7,"selectedCount"),panel))
        for(limit in listOf(5,6)) {
            panel.put("activeMaximum",limit).put("maximum",limit)
            assertTrue(CruiseFormation.ready(state,frame(limit,"selectedCount"),panel))
        }
        assertEquals(12,CruiseSinners.order(team)!!.size)
    }

    @Test fun rejectStaleSplitLabelsWrongOrderOrAPartialFrame() {
        val f=frame(12)
        panel.put("frontSelectedCount",6)
        assertFalse(CruiseFormation.ready(state,f,panel))
        panel.put("frontSelectedCount",7).put("dataSelectedCount",11)
        assertFalse(CruiseFormation.ready(state,f,panel))
        panel.put("dataSelectedCount",12)
        assertNull(CruiseFormation.verifiedCount(panel,people.drop(1)))
        people.first().put("order",1)
        assertFalse(CruiseFormation.ready(state,f,panel))
    }
}
