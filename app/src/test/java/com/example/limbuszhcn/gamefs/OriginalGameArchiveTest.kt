package com.example.limbuszhcn.gamefs

import com.example.limbuszhcn.container.ContainerWorkspaceStorage
import com.example.limbuszhcn.container.orderGameFiles
import com.example.limbuszhcn.update.GameApk
import com.example.limbuszhcn.update.GameApkSet
import java.io.*
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.*
import org.junit.Assert.*
import org.junit.Test

class OriginalGameArchiveTest {
    private val root = Files.createTempDirectory("bybus13-archive")
    private val source = root.resolve("source")
    private val dest = root.resolve("dest")
    private fun transfer(dir: Path) = GameResourceTransfer(
        ContainerWorkspaceStorage(dir.resolve("assets/Resources_moved/Localize"),
            mapOf("assets" to dir.resolve("assets"))), dir.resolve("pending"), 509)
    private fun file(name: String, bytes: String): Path {
        val path = root.resolve(name)
        Files.createDirectories(path.parent)
        return Files.write(path, bytes.toByteArray())
    }
    private fun archive(full: Boolean = true): ByteArray {
        file("source/assets/Resources/English/text.json", "original")
        file("source/assets/Unity/data", "unity")
        file("source/assets/shared_prefs/secret", "auth")
        file("source/files/account", "auth")
        file("source/mods/custom", "private")
        val files = listOf(file("install/game.apk", "base"), file("install/abi.apk", "abi"))
        val out = ByteArrayOutputStream()
        if (full) transfer(source).exportGame(out, files) else transfer(source).exportResources(out)
        return out.toByteArray()
    }
    private fun entries(bytes: ByteArray): Map<String, ByteArray> {
        val result = linkedMapOf<String,ByteArray>()
        ZipInputStream(bytes.inputStream()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                result[e.name] = z.readBytes()
            }
        }
        return result
    }
    private fun rewrite(input: Map<String,ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z -> input.forEach { (name,data) ->
            z.putNextEntry(ZipEntry(name)); z.write(data); z.closeEntry()
        } }
        return out.toByteArray()
    }

    @Test fun preservesOriginalBytesAndOnlyIncludesAllowlistedData() {
        val bytes = archive()
        val all = entries(bytes)
        assertEquals(listOf("game.properties", "apks/base.apk", "apks/part-1.apk", "migration.properties",
            "data/assets/Resources/English/text.json", "data/assets/Unity/data", "checksums.bin"), all.keys.toList())
        assertArrayEquals("base".toByteArray(), all["apks/base.apk"])
        file("dest/assets/Unity/data", "existing")
        var order = ""
        val report = transfer(dest).importGame(bytes.inputStream(), {
            assertEquals(509L, it.version)
            assertEquals(listOf("base", "abi"), it.apks.map { path -> String(Files.readAllBytes(path)) })
            assertFalse(Files.exists(dest.resolve("assets/Resources/English/text.json")))
            order += "verify"
        }, { order += "-activate" })
        assertEquals("verify-activate", order)
        assertEquals(1, report.keptExisting)
        assertEquals("existing", String(Files.readAllBytes(dest.resolve("assets/Unity/data"))))
        assertEquals("original", String(Files.readAllBytes(dest.resolve("assets/Resources/English/text.json"))))
    }

    @Test fun reportsCombinedSizeAcrossApkAndResourcePhases() {
        val stages = mutableListOf<ResourceTransferProgress>()
        val target = GameResourceTransfer(ContainerWorkspaceStorage(dest.resolve("assets/Resources_moved/Localize"),
            mapOf("assets" to dest.resolve("assets"))), dest.resolve("pending"), 509, progress = stages::add)
        val report = target.importGame(archive().inputStream(), {}, {})
        assertEquals(20L, report.bytes) // base + abi + original + unity
        val readings = stages.filter { it.total == report.bytes }
        assertTrue(readings.size >= 3)
        assertEquals(readings.map { it.bytes }.sorted(), readings.map { it.bytes })
        assertTrue(readings.last().bytes > 7L)
    }

    @Test fun detectsIncorrectResourceBytesAndAcceptsOlderCompleteArchive() {
        val all = entries(archive())
        val old = String(all.getValue("game.properties")).lineSequence()
            .filterNot { it.startsWith("resourceBytes=") }.joinToString("\n", postfix = "\n")
        fun adjusted(header: String) = rewrite(all + ("game.properties" to header.toByteArray())).inputStream()
        assertFails { transfer(dest).importGame(adjusted(old + "resourceBytes=1\n"), {}, {}) }
        assertEquals(2, transfer(dest).importGame(adjusted(old), {}, {}).files)
    }

    @Test fun streamsMultipleBufferSizesWithoutChangingBytes() {
        val expected = ByteArray(350_137).also { java.util.Random(123).nextBytes(it) }
        Files.write(file("source/assets/Resources/data", ""), expected)
        val backup = archive()
        val smallReads = object : FilterInputStream(backup.inputStream()) {
            override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, minOf(len, 43))
        }
        transfer(dest).importGame(smallReads, {}, {})
        assertArrayEquals(expected, Files.readAllBytes(dest.resolve("assets/Resources/data")))
    }

    @Test fun plainResourcesRemainSeparate() {
        val plain = archive(false)
        assertFalse(entries(plain).keys.any { it.endsWith(".apk") })
        assertTrue(runCatching { transfer(dest).importGame(plain.inputStream(), {}, {}) }.isFailure)
        assertTrue(runCatching { transfer(dest).importResources(archive().inputStream()) }.isFailure)
        assertEquals(2, transfer(dest).importResources(plain.inputStream()).files)
    }

    @Test fun failedPackageValidationOrRegistrationDoesNotMergeResources() {
        val bytes = archive()
        var committed = false
        assertFails { transfer(dest).importGame(bytes.inputStream(), { error("bad signature") }, { committed = true }) }
        assertFalse(committed)
        file("dest/assets/Unity/data", "keep")
        assertFails { transfer(dest).importGame(bytes.inputStream(), {}, { error("install failed") }) }
        assertEquals("keep", String(Files.readAllBytes(dest.resolve("assets/Unity/data"))))
    }

    @Test fun missingSplitTraversalBadVersionAndCorruptionRejectedBeforeActivation() {
        val all = entries(archive())
        val fake = all.toMutableMap()
        fake["migration.properties"] = String(fake.getValue("migration.properties")).replace("versionCode=509", "versionCode=510").toByteArray()
        val inputs = listOf(all - "apks/part-1.apk", all.mapKeys { (k,_) -> if(k=="apks/base.apk") "apks/../base.apk" else k },
            fake, all + ("data/assets/Unity/data" to "bad!!".toByteArray()), all - "checksums.bin")
        var committed = false
        for (attempt in inputs) assertFails {
            transfer(dest).importGame(rewrite(attempt).inputStream(), {}, { committed = true })
        }
        assertFalse(committed)
    }

    private fun assertFails(body: () -> Unit) {
        assertTrue(runCatching { body() }.isFailure)
        assertFalse(Files.exists(dest.resolve("assets/Resources/English/text.json")))
    }

    @Test fun usesManifestRatherThanAlphabeticalFilenames() {
        fun part(name: String, split: String) = GameApk(root.resolve(name), "com.ProjectMoon.LimbusCompany",
            509, "1.121.0", split, null, emptySet(), setOf(GameApkSet.CERTIFICATE), 26,
            split.startsWith("config"), split == "UnityDataAssetPack")
        val expected = listOf(part("game.apk", ""), part("Unity.apk", "UnityDataAssetPack"), part("abi.apk", "config.arm64_v8a"))
        for (i in 0..2) for (j in 0..2) if(i != j) {
            val parts = listOf(expected[i], expected[j], expected[3-i-j])
            assertEquals(expected, orderGameFiles(parts))
        }
    }
}
