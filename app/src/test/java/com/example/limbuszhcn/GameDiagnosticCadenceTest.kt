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

    @Test fun sustainedCpuPressureOnForegroundGameOnlyReducesTheCollectors() {
        assertTrue(GameDiagnosticCadence.heavyInterval(118322,30846))
        assertTrue(GameDiagnosticCadence.heavyInterval(65290,30848))
        assertFalse(GameDiagnosticCadence.heavyInterval(2500,200))
        assertFalse(GameDiagnosticCadence.heavyInterval(16061,30000))
        assertEquals(15,GameDiagnosticCadence.faultIntervalSeconds(216334,100,true))
        assertEquals(5,GameDiagnosticCadence.faultIntervalSeconds(35000,100,true))
        assertTrue(GameDiagnosticCadence.deferFullSample(216334,30848,true,false))
        assertFalse(GameDiagnosticCadence.deferFullSample(216334,30848,true,true))
        assertFalse(GameDiagnosticCadence.deferFullSample(216334,90001,true,false))
        assertFalse(GameDiagnosticCadence.deferFullSample(216334,30000,false,false))
    }
    @Test fun ordinaryLongRunningPlayersKeepFullFaultCollectionUnlessCached() {
        assertEquals(5, GameDiagnosticCadence.faultIntervalSeconds(89_999, 400))
        assertEquals(30, GameDiagnosticCadence.faultIntervalSeconds(5_000_000, 400))
        assertEquals(5, GameDiagnosticCadence.faultIntervalSeconds(5_000_000, 125))
        assertEquals(5, GameDiagnosticCadence.faultIntervalSeconds(5_000_000, 100))
    }
}
