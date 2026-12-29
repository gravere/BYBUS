package com.example.limbuszhcn

import org.junit.Assert.*
import org.junit.Test

class RailEnvelopeTest {
    @Test fun inkAndTabsNeverCompeteForTheSameSpace() {
        assertEquals(1f,RailMotion.tabs(0f))
        assertEquals(0f,RailMotion.ink(0f))
        assertEquals(0f,RailMotion.tabs(1f))
        assertEquals(1f,RailMotion.ink(1f))
        var opacity=0f
        for(step in 0..1000) {
            val t=step/1000f
            val ink=RailMotion.ink(t)
            val text=RailMotion.tabs(t)
            val paper=RailMotion.paper(t)
            assertTrue(ink in opacity..1f && text in 0f..1f && paper in 0f..1f)
            assertTrue(minOf(text,ink)<.015f)
            assertTrue(maxOf(text,paper,ink)>.45f)
            opacity=ink
        }
        assertTrue(RailMotion.IDLE_MILLIS in 3000L..5000L)
    }
}
