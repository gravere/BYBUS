package com.example.limbuszhcn

import org.junit.Assert.*
import org.junit.Test

class GameDiagnosticCadenceTest {
    @Test fun backgroundTrimBurstDoesNotRunThreeFullMemoryScansWithinFourSeconds() {
        val policy = GameDiagnosticCadence
        assertFalse(policy.lightMemory("periodic", 3_526_175, 120_000, 125))
        assertTrue(policy.lightMemory("trim_5", 3_529_395, 3_220, 125))
        assertTrue(policy.lightMemory("trim_5", 3_532_389, 6_214, 125))
        assertFalse(policy.lightMemory("trim_5", 3_562_390, 36_215, 125))
        assertFalse(policy.lightMemory("trim_5", 40_000, 1_000, 400))
        assertFalse(policy.lightMemory("trim_5", 3_532_389, 6_214, 100))
    }

    @Test fun onlyCachedLongRunningPlayersThrottleFaultReads() {
        assertEquals(5, GameDiagnosticCadence.faultIntervalSeconds(89_999, 400))
        assertEquals(30, GameDiagnosticCadence.faultIntervalSeconds(5_000_000, 400))
        assertEquals(5, GameDiagnosticCadence.faultIntervalSeconds(5_000_000, 125))
        assertEquals(5, GameDiagnosticCadence.faultIntervalSeconds(5_000_000, 100))
    }
}
