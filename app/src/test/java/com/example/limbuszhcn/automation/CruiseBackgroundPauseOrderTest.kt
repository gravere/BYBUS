package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Normalized archived diagnostic summaries; no raw game controls or exit cause. */
class CruiseBackgroundPauseOrderTest {
    private val chronology=JSONObject(requireNotNull(javaClass.getResourceAsStream("/feedback/background-pause-order.json"))
        .bufferedReader().use{it.readText()}).getJSONObject("timeline")
    private val key="lastBackgroundPauseDisplay"
    private fun row(name:String)=chronology.getJSONObject(name)
    private fun at(name:String)=row(name).getLong("at")
    private fun raw(name:String)=JSONObject(row(name).getJSONObject("capture").toString())
    private fun sample(task:JSONObject,name:String,modify:(JSONObject)->Unit={}) {
        task.put("status",row(name).getString("status"))
        CruiseDiagnostics.noteTransition(task,raw(name).apply(modify),at(name))
    }
    private fun pause(case:Int)=JSONObject().apply { sample(this,"running$case");sample(this,"paused$case") }
    private fun snapshot(task:JSONObject,at:Long=50_000L)=CruiseDiagnostics.snapshot(task,null,null,null,at)

    @Test fun chronologySeparatesThePauseFromParkingAndLaterSameProcessProgress() {
        for(i in 1..2) {
            val live=raw("running$i");val paused=raw("paused$i");val parked=raw("parked$i")
            assertEquals("running",row("running$i").getString("status"))
            assertEquals("paused",row("paused$i").getString("status"))
            assertEquals(6,row("paused$i").getInt("turns"));assertEquals(2,row("paused$i").getInt("round"))
            assertTrue(paused.getLong("displayFrames")>live.getLong("displayFrames"))
            assertTrue(CruiseFrame.current(paused,at("paused$i")))
            assertTrue(CruiseFrameLoss.rendering(paused,at("paused$i")))
            assertFalse(CruiseFrame.current(parked,at("parked$i")))
            assertEquals("parked",parked.getString("displayState"))
            assertEquals(if(i==1)1526L else 1992L,at("parked$i")-at("paused$i"))
        }
        assertEquals(raw("paused1").getInt("pid"),raw("returnAdvanced").getInt("pid"))
        assertEquals(raw("paused1").getInt("pid"),raw("laterSamePid").getInt("pid"))
        assertEquals(3,row("returnAdvanced").getInt("round"));assertEquals(12,row("laterSamePid").getInt("turns"))
    }

    @Test fun keepsDistinctPauseAndParkObservationsEvenWhenTheParkEnvelopeReusesTheFrame() {
        val s=pause(1);val original=snapshot(s).getJSONObject(key)
        assertEquals(at("paused1"),original.getJSONObject("pause").getLong("at"));assertFalse(original.has("parked"))
        sample(s,"parked1")
        val evidence=snapshot(s).getJSONObject(key)
        val p=evidence.getJSONObject("pause");val k=evidence.getJSONObject("parked")
        assertEquals(at("paused1"),p.getLong("at"));assertEquals(at("parked1"),k.getLong("at"))
        assertEquals(p.getLong("generation"),k.getLong("generation"))
        assertEquals(p.getLong("capturedElapsed"),k.getLong("capturedElapsed"))
        assertTrue(k.getLong("receivedElapsed")>p.getLong("at"))
        assertNotEquals(p.getLong("displayEpoch"),k.getLong("displayEpoch"))
        assertEquals("paused",s.getString("status"));assertFalse(s.has("pending"))
    }

    @Test fun pauseWitnessOutlivesTheTwelveEntryDisplayRing() {
        val s=pause(1);sample(s,"parked1")
        // Later rejoin and status/drawing noise model the two exports whose
        // generic histories had already lost both paused rows.
        for(i in 0..35) {
            s.put("status",if(i%2==0)"recovering" else "running")
            val a=at("laterSamePid")+1000L+500L*i
            CruiseDiagnostics.noteTransition(s,raw("laterSamePid").put("displayEpoch",200+i),a)
        }
        val h=s.getJSONArray("displayHistory")
        assertEquals(12,h.length());assertTrue((0 until h.length()).none{h.getJSONObject(it).getString("status")=="paused"})
        val retained=snapshot(s,at("laterSamePid")+40_000L).getJSONObject(key)
        assertEquals(at("paused1"),retained.getJSONObject("pause").getLong("at"))
        assertEquals(at("parked1"),retained.getJSONObject("parked").getLong("at"))
    }

    @Test fun secondProvedPauseReplacesTheOneBoundedWitness() {
        val s=pause(1);sample(s,"parked1");sample(s,"running2");sample(s,"paused2");sample(s,"parked2")
        val e=snapshot(s).getJSONObject(key)
        assertEquals(at("paused2"),e.getJSONObject("pause").getLong("at"))
        assertEquals(at("parked2"),e.getJSONObject("parked").getLong("at"))
        assertNotEquals(e.getJSONObject("pause").getLong("generation"),e.getJSONObject("parked").getLong("generation"))
        assertEquals(setOf("pause","parked"),e.keySet())
    }

    @Test fun unobservedOrStaleDisplayTransitionCannotInventAlivePauseEvidence() {
        val noPrior=JSONObject();sample(noPrior,"paused1");assertFalse(snapshot(noPrior).has(key))
        val rejected=listOf<(JSONObject)->Unit>(
            {it.put("pid",8)},
            {it.put("displayTransition",true)},
            {it.put("privateDisplay",false)},
            {it.put("displayLastFrameElapsed",at("paused1")-7000)},
            {it.put("displayFrames",raw("running1").getLong("displayFrames"))},
            {it.put("receivedElapsed",at("paused1")-2600)},
            {it.put("displayEpoch",raw("running1").getLong("displayEpoch")+1)}
        )
        for(change in rejected) {
            val s=JSONObject();sample(s,"running1");sample(s,"paused1",change)
            assertFalse(snapshot(s).has(key))
        }
    }

    @Test fun unrelatedOldOrLateParkDoesNotJoinThePauseEpisode() {
        val rejected=listOf<(JSONObject)->Unit>(
            {it.put("pid",8)},
            {it.put("receivedElapsed",at("paused1"))},
            {it.put("receivedElapsed",at("parked1")+1L)},
            {it.put("displayTransition",true)},
            {it.put("displayEpoch",raw("paused1").getLong("displayEpoch"))},
            {it.put("generation",raw("paused1").getLong("generation")-1)},
            {it.put("privateDisplay",true)}
        )
        for(change in rejected) {
            val s=pause(1);sample(s,"parked1",change)
            assertFalse(snapshot(s).getJSONObject(key).has("parked"))
        }
        val delayed=pause(1)
        val late=at("paused1")+5100L
        CruiseDiagnostics.noteTransition(delayed,raw("parked1").put("receivedElapsed",late),late)
        assertFalse(snapshot(delayed).getJSONObject(key).has("parked"))
        val resumed=pause(1).put("status","running")
        val immediate=at("paused1")+500L
        CruiseDiagnostics.noteTransition(resumed,raw("paused1"),immediate)
        sample(resumed,"parked1")
        assertFalse(snapshot(resumed).getJSONObject(key).has("parked"))
    }

    @Test fun exportIsReadOnlyAndHasNoPrivateTextOrObservationAuthority() {
        val s=pause(1);sample(s,"parked1")
        val raw=s.getJSONObject(key)
        raw.put("PRIVATE","PRIVATE-PID").put("awaitingPark",true)
        raw.getJSONObject("pause").put("path","PRIVATE-PATH").put("receipt",JSONObject().put("command","PRIVATE-COMMAND"))
        raw.getJSONObject("parked").put("beforeBalance","PRIVATE-BALANCE").put("displayFrames","PRIVATE-FRAMES")
        val initial=s.toString();val public=snapshot(s).getJSONObject(key)
        assertFalse(public.toString().contains("PRIVATE"));assertFalse(public.has("awaitingPark"))
        assertFalse(public.getJSONObject("parked").has("displayFrames"))
        assertEquals(initial,s.toString());assertEquals("paused",s.getString("status"));assertFalse(s.has("pending"))
    }
}
