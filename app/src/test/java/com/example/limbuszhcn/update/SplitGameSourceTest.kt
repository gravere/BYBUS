package com.example.limbuszhcn.update

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CancellationException

class SplitGameSourceTest {
    private val catalog = File("src/main/assets/" + SplitGameSource.ASSET).readText()
    private fun changed(change: (JSONObject) -> Unit) = JSONObject(catalog).apply(change).toString()

    @Test fun bundledCatalogIsOneCompleteSetAndMayBeReordered() {
        val offer = SplitGameSource.parse(catalog)
        assertTrue(offer.arm64)
        assertEquals(GameMirror.QooApp, offer.mirror)
        assertEquals(listOf("base", "UnityDataAssetPack", "config.arm64_v8a"), offer.parts.map { it.split })
        assertEquals(offer.parts.sumOf { it.bytes }, offer.size)
        val reorder = changed {
            val parts = it.getJSONArray("parts")
            val original = parts.get(0)
            parts.put(0, parts.get(2))
            parts.put(2, original)
        }
        assertEquals(offer, SplitGameSource.parse(reorder))
        assertFalse(offer.toString().contains("https:"))
    }

    @Test fun verifiedAlternativeUsesOnlyOneProviderAndOneReleaseDirectory() {
        val sets=SplitGameSource.catalogs(catalog)
        val primary=sets.single { it.mirror==GameMirror.QooApp }
        val other=sets.single { it.mirror==GameMirror.AndroidPot }
        assertEquals(primary,SplitGameSource.parse(catalog))
        assertTrue(other.parts.all { it.address.startsWith("https://dl.androidpot.net/apk/") })
        assertTrue(other.parts.all { it.delta?.let { delta -> delta.from<other.code }!=false })
        val offer=GameChannelCheck(other,other)
        assertEquals(other,offer.updateFor(other.code-1,null))
        assertNull(offer.updateFor(other.code,null))
        val original=primary.parts[0].address
        val alternate=other.parts[0].address
        for(url in listOf(original,alternate+"?variant=1",alternate.replace("https://","http://"),
            alternate.replace(".net/",".net.other/"),alternate.replace("/files/","/other/"),
            alternate.replace(Regex("/[0-9a-f]{8}/files/"),"/deadbeef/files/"),
            alternate.replace("-${other.code}.apk","-1.apk"))) {
            val damaged=changed { it.getJSONObject("androidPot").getJSONArray("parts").getJSONObject(0).put("url",url) }
            assertEquals(listOf(primary),SplitGameSource.catalogs(damaged))
        }
        assertEquals(listOf(other),SplitGameSource.catalogs(changed { it.remove("parts") }))
        assertEquals(emptyList<GameOffer>(),SplitGameSource.catalogs("x".repeat(SplitGameSource.LIMIT+1)))
    }

    @Test fun rejectsWrongSignatureMetadataMissingFilesAndMixedBuilds() {
        fun badPart(field: String, value: Any) = changed { it.getJSONArray("parts").getJSONObject(1).put(field, value) }
        val url = JSONObject(catalog).getJSONArray("parts").getJSONObject(1).getString("url")
        for (input in listOf(changed { it.put("package", "other") }, changed { it.put("versionCode", 0) },
            changed { it.getJSONArray("parts").remove(1) }, changed { it.put("schema", 2) },
            badPart("split", "base"), badPart("split", "config.armeabi_v7a"),
            badPart("size", -1), badPart("size", 1L shl 35), badPart("sha256", "z".repeat(64)),
            badPart("url", url.replace("https:", "http:")), badPart("url", url.replace("/20754/", "/20753/")),
            badPart("url", url.replace("qoo-apk.com", "qoo-apk.com.invalid")), badPart("url", "$url?next=anything"),
            badPart("url", url.replace("https://", "https://user@")),
            changed { it.put("versionCode", it.getLong("versionCode") + 1) })) {
            assertTrue(runCatching { SplitGameSource.parse(input) }.isFailure)
        }
    }

    @Test fun brokenNextReleaseDoesNotBorrowAnOlderLibraryOrRequireAClientUpgrade() {
        val bundled = SplitGameSource.parse(catalog)
        val next = catalog.replace("-${bundled.code}-", "-${bundled.code + 1}-").let {
            JSONObject(it).put("versionCode", bundled.code + 1).put("versionName", "2.1.0").toString()
        }
        val live = SplitGameSource.best(bundled.code, listOf(catalog, next)) { true }
        assertEquals(bundled.code + 1, live.compatible!!.code)
        val fallback = SplitGameSource.best(bundled.code, listOf("invalid", next, catalog)) {
            it.split != "config.arm64_v8a" || it in bundled.parts
        }
        assertEquals(bundled, fallback.latest)
        assertNull(fallback.updateFor(bundled.code, null))
        assertTrue(runCatching {
            SplitGameSource.best(1, listOf(catalog)) { it.split != "UnityDataAssetPack" }
        }.isFailure)
    }

    @Test fun cancellationsAndInvalidPartsCannotWriteAnyPackage() {
        val tmp = Files.createTempDirectory("bybus-split-test")
        try {
            val offer = SplitGameSource.parse(catalog)
            val small = offer.parts.map { it.copy(bytes = 10,
                address = it.address.replace("-${it.bytes}-", "-10-")) }
            val fixture = offer.copy(size = 30, parts = small)
            assertThrows(CancellationException::class.java) {
                IndependentChannel.downloadParts(fixture, tmp, { true }) { _, _ -> }
            }
            assertThrows(IllegalArgumentException::class.java) {
                IndependentChannel.downloadParts(fixture.copy(arm64 = false), tmp, { false }) { _, _ -> }
            }
            assertTrue(tmp.toFile().listFiles().orEmpty().isEmpty())
        } finally { Files.delete(tmp) }
    }
}
