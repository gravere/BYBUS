package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusObservationPayload
import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseObservationPayloadTest {
    private val raw="""{"schema":1,"status":"observing","pid":1,"generation":3,"controls":[{"id":7,"enabled":true}],"models":[]}"""
    @Test fun sameNativeFrameReusesParsedDataWithoutRefreshingItsAge() {
        val cache=LimbusObservationPayload();val first=cache.read(raw,1000);val next=cache.read(raw,1450)
        assertTrue(first.changed);assertFalse(next.changed)
        assertNotSame(first.value,next.value)
        assertSame(first.value.getJSONArray("controls"),next.value.getJSONArray("controls"))
        assertEquals(1000,next.value.getLong("receivedElapsed"))
    }
    @Test fun queuedInputKeepsItsOwnFocusAndEpochWhileNextPollUpdates() {
        val cache=LimbusObservationPayload();val queued=cache.read(raw,1000).value
            .put("focused",true).put("displayEpoch",4)
        val next=cache.read(raw,1450).value.put("focused",false).put("displayEpoch",5)
        assertTrue(queued.getBoolean("focused"));assertEquals(4,queued.getInt("displayEpoch"))
        assertFalse(next.getBoolean("focused"));assertEquals(5,next.getInt("displayEpoch"))
    }
    @Test fun changedPayloadWithSameGenerationIsStillFreshAndReparsed() {
        val cache=LimbusObservationPayload();val old=cache.read(raw,1000)
        val updated=JSONObject(raw).put("truncated",true).toString();val next=cache.read(updated,1800)
        assertTrue(next.changed);assertEquals(1800,next.value.getLong("receivedElapsed"))
        assertNotSame(old.value.getJSONArray("controls"),next.value.getJSONArray("controls"))
        assertTrue(next.value.getBoolean("truncated"))
    }
    @Test fun resetDropsTheCaptureAndInvalidJsonCannotPoisonThePreviousCapture() {
        val cache=LimbusObservationPayload();cache.read(raw,1000)
        assertThrows(JSONException::class.java){cache.read("{",1200)}
        assertFalse(cache.read(raw,1400).changed)
        cache.clear();val next=cache.read(raw,1800)
        assertTrue(next.changed);assertEquals(1800,next.value.getLong("receivedElapsed"))
    }
}
