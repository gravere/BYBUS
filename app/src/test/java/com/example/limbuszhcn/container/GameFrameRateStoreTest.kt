package com.example.limbuszhcn.container

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GameFrameRateStoreTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun refreshRatesRoundTripAcrossReaders() {
        val root = temporary.root.toPath()
        val store = GameFrameRateStore(root)
        assertEquals(0, store.read())
        for (rate in listOf(30, 60, 90, 120, 0)) {
            store.write(rate)
            assertEquals(rate, GameFrameRateStore(root).read())
        }
    }

    @Test fun invalidWritesKeepTheLastValidChoiceAndCorruptFilesFollowGame() {
        val root = temporary.root.toPath()
        val store = GameFrameRateStore(root)
        store.write(90)
        assertTrue(runCatching { store.write(144) }.isFailure)
        assertEquals(90, store.read())
        for (data in listOf("", "-1", "144", "90xyz", "9".repeat(9))) {
            Files.write(root.resolve("game-display/frame-limit"), data.toByteArray())
            assertEquals(data, 0, store.read())
        }
    }

    @Test fun frameRateAndResolutionCanBeChangedIndependently() {
        val root = temporary.root.toPath()
        val resolution = GameResolutionStore(root)
        val frameRate = GameFrameRateStore(root)
        resolution.write(GameResolution(75, 50))
        frameRate.write(120)
        assertEquals(GameResolution(75, 50), resolution.read())
        resolution.write(GameResolution(100, 0))
        assertEquals(120, frameRate.read())
    }
    @Test fun oldPreferenceIsKeptUntilAnExplicitSelection() {
        val root = temporary.root.toPath()
        val store = GameFrameRateStore(root)
        assertEquals(90, store.read(90))
        assertEquals(0, store.read(999))
        store.write(0)
        assertEquals(0, GameFrameRateStore(root).read(90))
    }

    @Test fun ratesRoundTripAndBadValuesNeverReplaceTheSelection() {
        val root = temporary.root.toPath()
        val store = GameFrameRateStore(root)
        GameFrameRateStore.choices.forEach {
            store.write(it)
            assertEquals(it, GameFrameRateStore(root).read())
        }
        assertTrue(runCatching { store.write(144) }.isFailure)
        assertEquals(120, store.read())
        Files.write(root.resolve("game-display/frame-limit"), "90junk".toByteArray())
        assertEquals(0, store.read(60))
    }
}
