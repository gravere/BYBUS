package com.example.limbuszhcn.container

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files

class TranslationIndexRecoveryTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun indexReadsMissingLocaleFromInternalGuestOnlyWithoutMovingIt() {
        val dir = folder.root.toPath()
        val external = Files.createDirectories(dir.resolve("external/Localize"))
        val internal = Files.createDirectories(dir.resolve("internal/Localize"))
        val original = Files.createDirectories(internal.resolve("jp/sub")).resolve("JP_A.json")
        Files.write(original, "internal".toByteArray())
        val storage = ContainerWorkspaceStorage(external, indexFallbackRoot = internal)
        val path = "${storage.rootPath()}/jp/sub/JP_A.json"
        val secondPath = "${storage.rootPath()}/jp/sub/JP_B.json"
        Files.write(internal.resolve("jp/sub/JP_B.json"), "other".toByteArray())
        val expected = listOf(path, secondPath)
        val capturedReader = storage.indexSourceReader(expected)
        assertArrayEquals("internal".toByteArray(), capturedReader(path, 100))
        assertNull(capturedReader(path, 3))
        assertNull(storage.readAtMost(path, 100))

        val translation = Files.write(dir.resolve("translation.json"), "translation".toByteArray())
        val cache = TranslationBuildCache(dir.resolve("receipt"))
        val inputs = listOf(TranslationBuildCache.Input(translation, path))
        assertNotEquals(cache.fingerprint("game", inputs, storage),
            cache.fingerprint("game", inputs, storage, readOriginal = capturedReader))

        Files.createDirectories(external.resolve("jp/sub"))
        Files.createFile(external.resolve("jp/sub/JP_A.json"))
        Files.write(external.resolve("jp/sub/JP_Unrelated.json"), "unrelated".toByteArray())
        assertArrayEquals("internal".toByteArray(), storage.indexSourceReader(expected)(path, 100))
        Files.write(external.resolve("jp/sub/JP_A.json"), "external".toByteArray())
        val primaryReader = storage.indexSourceReader(expected)
        assertArrayEquals("external".toByteArray(), primaryReader(path, 100))
        // Never backfill individual holes from the other tree once a primary source is readable.
        assertNull(primaryReader(secondPath, 100))
        assertArrayEquals("internal".toByteArray(), capturedReader(path, 100))
        assertNotEquals(cache.fingerprint("game", inputs, storage, readOriginal = capturedReader),
            cache.fingerprint("game", inputs, storage, readOriginal = primaryReader))
        assertTrue(Files.isRegularFile(original))
    }

    @Test fun incompleteBuildsNeverGrowPairCachePastBudget() {
        val dir = folder.root.toPath()
        val maxBytes = 1024L
        val row = TranslationIndexRecord("jp/JP_A.json", "1", "desc", "a".repeat(400), "b".repeat(400), null, false)
        fun save(cache: TranslationPairCache, name: String) =
            assertEquals(listOf(row), cache.records("jp/JP_$name.json", "original", "translation") { listOf(row) })
        val first = TranslationPairCache(dir, maxDiskBytes = maxBytes)
        save(first, "A")
        val second = TranslationPairCache(dir, maxDiskBytes = maxBytes)
        save(second, "B")
        save(second, "C")
        assertEquals(1L, Files.list(dir).use { it.count() })
        assertTrue(Files.list(dir).use { it.mapToLong(Files::size).sum() } <= maxBytes)
        assertEquals(listOf(row), second.records("jp/JP_A.json", "original", "translation") { error("expected cache hit") })
    }
}
