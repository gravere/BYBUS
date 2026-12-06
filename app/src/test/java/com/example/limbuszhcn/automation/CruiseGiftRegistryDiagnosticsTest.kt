package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseGiftRegistryDiagnosticsTest {
    private val row=JSONArray().put(9070).put(4).put("Breath").put(false)
    private fun model(status:String,rows:JSONArray=JSONArray().put(row),count:Int=1,scanned:Int=1)=
        JSONObject().put("type","Cruise.RawMirrorGiftRegistry").put("status",status)
            .put("count",count).put("scanned",scanned).put("dungeon",8).put("rows",rows)

    private fun frame(model:JSONObject)=JSONObject().put("models",JSONArray().put(model))

    @Test fun ordinaryLogsNeverGetGiftRowsWhileExplicitExportDoes() {
        val f=frame(model("raw").put("other","never export"))
        val summary=CruiseGiftRegistryDiagnostics.capture(f)!!
        assertEquals("raw",summary.optString("status"))
        assertEquals("raw_static_definitions",summary.optString("scope"))
        assertFalse(summary.has("rows"))
        val explicit=CruiseGiftRegistryDiagnostics.capture(f,includeRows=true)!!
        assertEquals(9070,explicit.getJSONArray("rows").getJSONArray(0).getInt(0))
        assertFalse(explicit.has("other"))
    }

    @Test fun malformedAndPartialRowsNeverMasqueradeAsComplete() {
        val partial=CruiseGiftRegistryDiagnostics.capture(frame(model("reading",scanned=0)),true)!!
        assertEquals("reading",partial.optString("status"))
        assertFalse(partial.has("rows"))
        val repeated=JSONArray().put(row).put(row)
        val invalid=CruiseGiftRegistryDiagnostics.capture(frame(model("raw",repeated,2,2)),true)!!
        assertEquals("invalid",invalid.optString("status"))
        assertFalse(invalid.has("rows"))
        val private=JSONArray().put(JSONArray().put(9070).put(4).put("not an enum").put(false))
        assertFalse(CruiseGiftRegistryDiagnostics.capture(frame(model("raw",private)),true)!!.has("rows"))
    }

    @Test fun persistedRowsRequireSameGuestAndFreshCapture() {
        val saved=JSONObject().put("schema",1).put("pid",7).put("capturedElapsed",1000L)
            .put("registry",model("raw"))
        val observer=JSONObject().put("pid",7)
        val stopped=frame(model("raw")).put("pid",7).put("status","game_not_foreground").put("capturedElapsed",1000L)
        val evidence=CruiseGiftRegistryDiagnostics.export(stopped,saved,observer,1200)!!
        assertEquals("same_guest_cache",evidence.optString("source"))
        assertTrue(evidence.has("rows"))
        assertFalse(CruiseGiftRegistryDiagnostics.export(stopped,saved,JSONObject().put("pid",8),1200)!!.has("rows"))
        assertFalse(CruiseGiftRegistryDiagnostics.export(stopped,saved,observer,901001)!!.has("rows"))
        assertFalse(CruiseGiftRegistryDiagnostics.export(stopped,saved,observer,999)!!.has("rows"))
        val newerOtherDungeon=frame(model("stabilizing",count=0,scanned=0).put("dungeon",9)).put("pid",7)
            .put("status","game_not_foreground").put("capturedElapsed",1300L)
        assertFalse(CruiseGiftRegistryDiagnostics.export(newerOtherDungeon,saved,observer,1400)!!.has("rows"))
        val bad=JSONObject(saved.toString()).put("registry",model("raw",JSONArray().put(row).put(row),2,2))
        assertFalse(CruiseGiftRegistryDiagnostics.export(stopped,bad,observer,1200)!!.has("rows"))
    }
}
