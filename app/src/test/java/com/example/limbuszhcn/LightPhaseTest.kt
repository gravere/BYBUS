package com.example.limbuszhcn

import org.junit.Assert.*
import org.junit.Test

class LightPhaseTest {
    @Test fun sameSpeedAcrossRefreshRatesAndNoDuplicateHandoffFrame() {
        for(rate in listOf(60L,90L,120L,144L)) {
            val time=LightPhase()
            val first=1_234_567_890_123_456L
            var frames=0
            for(n in 0 until rate*12) {
                val t=first+n*1_000_000_000L/rate
                if(time.sample(t,1f))frames++
                assertFalse(time.sample(t,1f))
            }
            assertEquals(12*60,frames)
            assertTrue(time.sample(first+12_000_000_000L,1f))
            assertEquals(12_000f,time.value,.005f)
        }
    }
    @Test fun progressIsNotThrottledAndAnOldFrameCannotMoveTimeBack() {
        val time=LightPhase()
        for(i in 0..240)assertTrue(time.sample(i*1_000_000_000L/120,1f,busy=true))
        assertEquals(2000f,time.value,.001f)
        assertFalse(time.sample(990,1f))
        assertEquals(2000f,time.value,.001f)
        assertTrue(time.sample(2_600_000_000L,2f))
        assertEquals(2300f,time.value,.001f)
        assertFalse(time.sample(3_000_000_000L,0f))
        assertEquals(0f,time.value,0f)
    }
    @Test fun bothCyclesRestartTogetherAndLongFramesAdvanceByRealTime() {
        val time=LightPhase()
        assertTrue(time.sample(50L,.5f))
        assertTrue(time.sample(174_000_000_050L,.5f))
        assertEquals(0f,time.value,.001f)
        assertTrue(time.sample(174_075_000_050L,.5f))
        assertEquals(150f,time.value,.001f)
        time.clear()
        assertTrue(time.sample(18,1f))
        assertEquals(0f,time.value,0f)
    }
}
