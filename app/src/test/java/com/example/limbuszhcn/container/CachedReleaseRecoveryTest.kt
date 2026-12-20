package com.example.limbuszhcn.container

import com.example.limbuszhcn.update.ExtractionRequest
import com.example.limbuszhcn.update.TranslationArchiveExtractor
import com.example.limbuszhcn.update.sha256
import org.json.JSONObject
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties
import kotlin.io.path.readText
import kotlin.io.path.writeText

class CachedReleaseRecoveryTest {
    @get:Rule val temporary = TemporaryFolder()
    private val cache get() = temporary.root.toPath().resolve("cache")
    private val localize get() = temporary.root.toPath().resolve("Localize")
    private fun installer() = ContainerPatchInstaller(cache, ContainerWorkspaceStorage(localize))

    private fun cached(version: String, extraTables: Map<String, String> = emptyMap()): Path {
        val archive = cache.resolve("downloads/LimbusLocalize_$version.7z")
        Files.createDirectories(archive.parent)
        val tables = mapOf("MainUIText.json" to """{"dataList":[{"id":1,"content":"罪人资料"}]}""") + extraTables
        SevenZOutputFile(archive.toFile()).use { output ->
            for ((table, text) in tables) {
                val content = text.toByteArray(Charsets.UTF_8)
                output.putArchiveEntry(SevenZArchiveEntry().apply {
                    name = "LimbusCompany_Data/Lang/LLC_zh-CN/$table"
                    size = content.size.toLong()
                })
                output.write(content)
                output.closeArchiveEntry()
            }
        }
        TranslationArchiveExtractor().extract(ExtractionRequest(archive, cache.resolve("patch-cache"), version))
        return archive
    }

    private fun resources() {
        val jp = localize.resolve("jp/JP_MainUIText.json")
        Files.createDirectories(jp.parent)
        jp.writeText("""{"dataList":[{"id":1,"content":"囚人の資料"}]}""")
    }

    @Test fun explicitRepairRebuildsDerivedFilesAndPreservesGameData() {
        cached("100")
        resources()
        val profile = temporary.root.toPath().resolve("PlayerPrefs")
        profile.writeText("opaque-account-and-settings-fixture")
        val original = Files.readAllBytes(localize.resolve("jp/JP_MainUIText.json"))
        installer().verifyCachedForLaunch()
        assertTrue(installer().verifyCachedForLaunch().reusedIndex)
        val fonts = cache.resolve("translation-index/live-fonts.bin")
        fonts.writeText("broken")
        val repaired = installer().verifyCachedForLaunch(forceRebuild = true)
        assertFalse(repaired.reusedIndex)
        assertTrue(repaired.liveResourcesReady)
        assertNotNull(LiveTranslationStore(cache).open())
        assertArrayEquals(original, Files.readAllBytes(localize.resolve("jp/JP_MainUIText.json")))
        assertEquals("opaque-account-and-settings-fixture", profile.readText())
    }

    @Test fun offlineLaunchReplacesOnlyAnOlderProofCatalogueFromTheSameVerifiedArchive() {
        val band = "@ui:event-very-high\u001fcontent"
        val choiceLabels = """{"dataList":[{"id":"event_expected_success_rate_format","content":"预计成功率：{0}"}]}"""
        val archive = cached("100", mapOf(
            "ChoiceEventUI.json" to choiceLabels,
            "SuccessRate.json" to """{"dataList":[{"id":"event-very-high","content":"极高"}]}""",
        ))
        val hash = archive.sha256()
        resources()
        val originals = mapOf(
            localize.resolve("jp/JP_ChoiceEventUI.json") to
                """{"dataList":[{"id":"event_expected_success_rate_format","content":"成功確率：{0}"}]}""",
            localize.resolve("jp/JP_SuccessRate.json") to
                """{"dataList":[{"id":"event-very-high","content":"極めて高い"}]}""",
        )
        originals.forEach { (path, text) -> path.writeText(text) }
        val originalPath = localize.resolve("jp/JP_MainUIText.json")
        val original = Files.readAllBytes(originalPath)
        val firstLaunch = installer().verifyCachedForLaunch()
        assertTrue(firstLaunch.pendingReason, firstLaunch.indexActivated)
        val store = LiveTranslationStore(cache)
        val descriptor = cache.resolve("translation-index/live-resources.json")
        val fonts = cache.resolve("translation-index/live-fonts.bin")

        // r30 and r31 have the same wire shape; only the source-scoped band
        // did not exist in the user's r30 proof. Preserve all other data.
        val (labels, fields) = readProofCatalogue(fonts)
        val header = byteArrayOf(76, 90, 70, 67, 50, 0)
        val retainedFields = fields - band
        DataOutputStream(Files.newOutputStream(fonts)).use { output ->
            fun write(text: String) {
                val bytes = text.toByteArray(Charsets.UTF_8)
                output.writeInt(bytes.size)
                output.write(bytes)
            }
            output.write(header)
            output.writeInt(labels.size)
            labels.forEach(::write)
            output.writeInt(retainedFields.size)
            retainedFields.forEach { (key, value) -> write(key); write(value) }
        }
        val legacyHash = fonts.sha256()
        descriptor.writeText(JSONObject(descriptor.readText()).put("schema", 30).put("fontHash", legacyHash).toString())
        val retained = requireNotNull(store.read())
        assertEquals(30, retained.catalogueRevision)
        assertNotNull("old resource translator remains available", store.open())
        assertNull(readProofCatalogue(fonts).second[band])

        // Normal offline launch (not forced repair), with no replacement pack.
        assertTrue(installer().verifyCachedForLaunch().indexActivated)
        val startupProof = requireNotNull(store.read())
        assertEquals("event odds recovered through the app's offline launch path", "极高", readProofCatalogue(fonts).second[band])
        assertTrue(startupProof.catalogueRevision > 30)
        assertEquals(retained.archive, startupProof.archive)
        assertEquals(retained.version, startupProof.version)
        assertEquals(retained.entries, startupProof.entries)
        assertNotEquals(legacyHash, startupProof.fontHash)
        assertEquals(hash, archive.sha256())
        assertArrayEquals(original, Files.readAllBytes(originalPath))
        originals.forEach { (path, text) -> assertEquals(text, path.readText()) }

        assertTrue(installer().verifyCachedForLaunch().reusedIndex)
        assertEquals(startupProof, store.read())
    }

    private fun readProofCatalogue(path: Path): Pair<List<String>, Map<String, String>> =
        DataInputStream(Files.newInputStream(path)).use { input ->
            val header = ByteArray(6).also(input::readFully)
            assertArrayEquals(byteArrayOf(76, 90, 70, 67, 50, 0), header)
            fun text(): String {
                val bytes = ByteArray(input.readInt())
                input.readFully(bytes)
                return bytes.toString(Charsets.UTF_8)
            }
            val labels = List(input.readInt()) { text() }
            val fields = (0 until input.readInt()).associate { text() to text() }
            assertEquals(-1, input.read())
            labels to fields
        }

    @Test fun firstIndexCanBeBuiltFromCacheAfterResourcePreparationWithoutAnyNetwork() {
        cached("100")
        val pending = installer().verifyCachedForLaunch()
        assertFalse(pending.indexActivated)
        assertNotNull(pending.pendingReason)
        assertTrue(installer().activeInstallSummary()!!.liveResourcesReady)
        resources()
        val ready = installer().verifyCachedForLaunch()
        assertTrue(ready.indexActivated)
        assertEquals("100", installer().activeInstallSummary()!!.version)
        assertEquals(1, ready.sourceRecordCount)
    }

    @Test fun damagedNewestArchiveFallsBackToAnOlderFullyVerifiedRelease() {
        cached("100")
        val broken = cached("200")
        broken.writeText("truncated archive")
        resources()
        assertEquals("100", installer().verifyCachedForLaunch().version)
        assertTrue(installer().activeInstallSummary()!!.indexActivated)
    }

    @Test fun invalidArchivesCannotBypassVerificationOrRemoveTheExistingIndex() {
        val archive = cached("100")
        resources()
        installer().verifyCachedForLaunch()
        archive.writeText("broken")
        assertThrows(IllegalStateException::class.java) { installer().verifyCachedForLaunch() }
        assertEquals("100", installer().activeInstallSummary()!!.version)
    }

    @Test fun damagedIndexMetadataIsRebuiltFromVerifiedCacheInsteadOfRepeatedlyFailing() {
        cached("100")
        resources()
        assertTrue(installer().verifyCachedForLaunch().indexActivated)
        val root = cache.resolve("translation-index")
        val index = Path.of(root.resolve("active-index.path").readText().trim())
        val metadata = index.parent.resolve("manifest.properties")
        val valid = Files.readAllBytes(metadata)
        val originalIndex = Files.readAllBytes(index)
        val corruptions = listOf<(Properties) -> Unit>(
            { it.remove("availableSourceFileCount") },
            { it.setProperty("sourceRecordCount", "invalid") },
            { it.setProperty("candidateSourceFileCount", "-1") },
            { it.setProperty("availableSourceFileCount", "2") }
        )
        for (corrupt in corruptions) {
            val damaged = Properties().apply { valid.inputStream().use(::load) }
            corrupt(damaged)
            Files.newOutputStream(metadata).use { damaged.store(it, "Damaged metadata fixture") }
            assertNull(TranslationIndexStore(root).activeManifest())
            val repaired = installer().verifyCachedForLaunch()
            assertTrue(repaired.indexActivated)
            assertFalse(repaired.reusedIndex)
            assertEquals(1, repaired.availableSourceFiles)
            assertArrayEquals(originalIndex, Files.readAllBytes(index))
            assertTrue(installer().verifyCachedForLaunch().reusedIndex)
        }
    }

    @Test fun offlineRebuildRetainsItsReasonWhenThePreviousIndexIsPreserved() {
        cached("100")
        resources()
        installer().verifyCachedForLaunch()
        val index = Path.of(cache.resolve("translation-index/active-index.path").readText().trim())
        val previous = Files.readAllBytes(index)
        localize.resolve("jp/JP_MainUIText.json").writeText(
            """{"dataList":[{"id":2,"content":"更新後の説明"}]}""")
        val result = installer().verifyCachedForLaunch()
        assertFalse(result.indexActivated)
        assertTrue(result.previousIndexPreserved)
        assertNotNull(result.pendingReason)
        assertEquals(0, result.availableSourceFiles)
        assertTrue(installer().activeInstallSummary()!!.indexActivated)
        assertArrayEquals(previous, Files.readAllBytes(index))
    }
}
