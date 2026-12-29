package com.example.limbuszhcn.automation

import java.nio.file.Files
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseDecisionTrailTest {
    private fun hand():JSONObject {
        val step=JSONObject().put("guard",true).put("action",44).put("original",1900)
            .put("aimedGuardTarget",1900).put("source","DO_NOT_EXPORT")
        return JSONObject().put("schema",1).put("status","running").put("id","privateKey")
            .put("smartHand",JSONObject().put("moves",JSONArray().put(step)).put("at",0).put("stage","card"))
    }
    private fun frame():JSONObject {
        val slots=JSONArray((0..6).map{ i->JSONObject().put("action",44+i).put("unit",98700+i)
            .put("identity",10315).put("picked",if(i==0)0 else 11).put("targetAction",if(i==0)0 else 1900+i%4)
            .put("playable",true).put("equipped",i==0).put("hand",JSONArray().put(
                JSONObject().put("id",11).put("tier",1).put("text","DO_NOT_EXPORT")))
        })
        val enemies=JSONArray((0..3).map{i->JSONObject().put("action",1900+i).put("control",400+i)})
        return JSONObject().put("generation",945).put("controls",JSONArray().put(JSONObject()
            .put("role","battle_defense_target").put("enabled",true).put("located",true).put("id",400)))
            .put("battle",JSONObject().put("round",3).put("tactics",true).put("selectedAll",false)
                .put("defenseComplete",true).put("guardDrawing",true).put("defenseSlots",slots).put("defenseTargets",enemies))
    }

    @Test fun interruptedSharedTargetIsReadableAfterASecondTaskAndCannotLeakRawData() {
        val dir=Files.createTempDirectory("decision-trace").toFile()
        try{
            val store=AutomationStore(dir)
            val s=hand();val f=frame()
            CruiseDiagnostics.noteTransition(s,f,500)
            store.write("cruise.json",s)
            repeat(150){i->CruiseDecisionTrail.note(s,f.put("generation",i+946),600L+i*40)}
            assertEquals(1,s.getJSONArray(CruiseDecisionTrail.KEY).length())
            s.put("status","paused")
            CruiseDiagnostics.noteTransition(s,f,7600)
            store.write("cruise.json",s)
            store.write("cruise.json",JSONObject().put("schema",1).put("id","second").put("status","running"))
            val record=store.read(CruiseDecisionTrail.FILE)!!
            val history=record.getJSONArray(CruiseDecisionTrail.KEY)
            val saved=history.getJSONObject(history.length()-1)
            saved.put("label","DO_NOT_EXPORT").put("command","DO_NOT_EXPORT").put("unit","DO_NOT_EXPORT")
            saved.getJSONArray("slots").getJSONObject(0).put("name","DO_NOT_EXPORT").put("tier","DO_NOT_EXPORT")
            store.write(CruiseDecisionTrail.FILE,record)
            val result=JSONObject(CruiseDiagnostics.collect(dir,8100)).getJSONArray("lastPausedDecisions")
            assertEquals(2,result.length())
            val event=result.getJSONObject(1)
            assertTrue(event.getBoolean("paused"))
            assertEquals("card",event.getString("phase"))
            assertEquals(7,event.getJSONArray("slots").length())
            assertEquals(4,event.getJSONArray("enemySlots").length())
            assertEquals(1,event.getJSONArray("visibleTargets").length())
            assertEquals(0,event.getInt("linked"))
            assertEquals(event.getInt("from"),event.getJSONArray("slots").getJSONObject(4).getInt("target"))
            assertEquals(1,event.getInt("owner"))
            for(text in listOf("DO_NOT_EXPORT","privateKey","10315","98700","1900"))assertFalse(result.toString().contains(text))
        }finally{dir.deleteRecursively()}
    }

    @Test fun aGuardRetainsAnonymousHandTiersEvenAfterItReplacesTheAttack() {
        val snap=frame()
        val row=snap.getJSONObject("battle").getJSONArray("defenseSlots").getJSONObject(0)
        row.put("picked",72).put("selectedDefense",true)
        row.getJSONArray("hand").put(JSONObject().put("id",31).put("tier",1)).put(JSONObject().put("tier",3))
        val s=hand()
        CruiseDecisionTrail.note(s,snap,500)
        val stored=s.getJSONArray(CruiseDecisionTrail.KEY)
        val first=stored.getJSONObject(0).getJSONArray("slots").getJSONObject(0)
        assertEquals(0,first.getInt("tier"))
        assertEquals("[1,1,3]",first.getJSONArray("tiers").toString())
        first.getJSONArray("tiers").put("private").put(98765).put(1.25).put(0).put(-1).put(2)
        val safe=CruiseDecisionTrail.export(stored).getJSONObject(0).getJSONArray("slots").getJSONObject(0)
        assertEquals("[1,1,3]",safe.getJSONArray("tiers").toString())
    }

    @Test fun slotNumbersAndRejectedGroupsAreBoundedWithoutIncludingCodes() {
        val task=JSONObject().put("status","running")
        val list=(0..39).map{i->CruiseTestTeams.row(i,CruiseTestTeams.code(),"DO_NOT_EXPORT")
            .put("empty",i>=10).put("current",i==0)}
        list[2].put("nameParts",JSONObject.NULL)
        val frame=JSONObject().put("formations",JSONArray(list))
        for(i in 0..14)CruiseDecisionTrail.roster(task,frame,list,setOf(10),11+i,listOf(list[1]),1000L+i)
        val events=CruiseDecisionTrail.export(task.getJSONArray(CruiseDecisionTrail.KEY))
        assertEquals(8,events.length())
        val last=events.getJSONObject(7)
        assertEquals(29,last.getJSONArray("available").length())
        assertEquals(11,last.getJSONArray("reserved").getInt(0))
        assertEquals(3,last.getJSONArray("unknownNames").getInt(0))
        assertEquals(2,last.getJSONArray("matches").getInt(0))
        assertFalse(events.toString().contains("DO_NOT_EXPORT"))
        assertFalse(events.toString().contains(CruiseTestTeams.code()))
        assertEquals(0,CruiseDecisionTrail.export(JSONArray().put(JSONObject().put("phase","DO_NOT_EXPORT"))).length())
    }
}
