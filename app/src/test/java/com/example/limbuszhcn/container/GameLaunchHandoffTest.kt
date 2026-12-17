package com.example.limbuszhcn.container

import org.junit.Assert.*
import org.junit.Test

class GameLaunchHandoffTest {
    private val game = "com.ProjectMoon.LimbusCompany"

    @Test fun requestAcceptanceAndUnrelatedCallbacksCannotCompleteStartup() {
        val handoff = GameLaunchHandoff(game)
        handoff.onAppOpened("com.google.android.gms", 0)
        handoff.onAppOpened(game, 1)
        assertFalse(handoff.isOpened(game, 0))
        assertThrows(ContainerRuntimeUnavailableException::class.java) { handoff.await(0) }
        handoff.onAppOpened(game, 0)
        handoff.await(0)
        assertTrue(handoff.isOpened(game, 0))
    }

    @Test fun timedOutLaunchCannotCompleteTheNextLaunch() {
        val previous = GameLaunchHandoff(game)
        assertThrows(ContainerRuntimeUnavailableException::class.java) { previous.await(0) }
        val current = GameLaunchHandoff(game)
        previous.onAppOpened(game, 0)
        assertFalse(current.isOpened(game, 0))
        assertThrows(ContainerRuntimeUnavailableException::class.java) { current.await(0) }
    }

    @Test fun firstResultIsFinalAndBoundToOneIntent() {
        val first = GameLaunchHandoff(game)
        first.onProviderClassMissing(game, 0)
        first.onAppOpened(game, 0)
        assertFalse(first.await(0))
        assertFalse(first.isOpened(game, 0))
        val next = GameLaunchHandoff(game)
        next.onProviderClassMissing("other", 0)
        next.onProviderClassMissing(game, 1)
        next.onAppOpened(game, 0)
        next.onProviderClassMissing(game, 0)
        assertTrue(next.await(0))
        assertTrue(next.isOpened(game, 0))
    }

    @Test fun missingProviderRestartsOnlyBeforeUnityAndOnlyOnce() {
        val events = mutableListOf<String>()
        launchWithProviderRecovery({ events.add("stop") }) { events.add("start"); events.size > 1 }
        assertEquals(listOf("start", "stop", "start"), events)
        events.clear()
        assertThrows(ContainerRuntimeUnavailableException::class.java) {
            launchWithProviderRecovery({ events.add("stop") }) { events.add("start"); false }
        }
        assertEquals(listOf("start", "stop", "start", "stop"), events)
    }

    @Test fun normalOpenAndTimeoutDoNotRestartTheGame() {
        var starts = 0
        launchWithProviderRecovery({ fail() }) { starts++; true }
        assertThrows(ContainerRuntimeUnavailableException::class.java) {
            launchWithProviderRecovery({ fail() }) { starts++; GameLaunchHandoff(game).await(0) }
        }
        assertEquals(2, starts)
    }
}
