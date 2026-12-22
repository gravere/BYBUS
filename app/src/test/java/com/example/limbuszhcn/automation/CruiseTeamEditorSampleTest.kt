package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusTeamEditorSample
import org.junit.Assert.*
import org.junit.Test

class CruiseTeamEditorSampleTest {
    @Test fun stoppedForegroundHeartbeatIsNotRequiredAndOldWindowCannotSupplyAResult() {
        val sample=LimbusTeamEditorSample()
        assertEquals(0L,sample.request(1,9,0,1000))
        val first=sample.request(1,9,23,1200)
        assertTrue(first>0)
        assertEquals(0L,sample.request(1,9,23,1250))
        sample.report(first,1290,true)
        assertTrue(sample.open(1330))
        val second=sample.request(1,9,23,1400)
        val moved=sample.request(1,10,23,1500)
        sample.report(second,1550,true)
        assertFalse(sample.open(1550))
        sample.report(moved,1580,true)
        assertTrue(sample.open(1600))
        assertFalse(sample.open(2300))
        val closing=sample.request(1,10,23,2350)
        sample.request(1,10,0,2400)
        sample.report(closing,2450,true)
        assertFalse(sample.open(2450))
    }
}
