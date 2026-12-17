package com.example.limbuszhcn.update

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.URL
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class IndependentChannelTest {
    private fun bundle(abi: String = "config.arm64_v8a", unity: Boolean = true, pkg: String = PlayListing.PACKAGE,
        code: Int = 511, missing: Boolean = false, padding: Int = 0): ByteArray {
        val bytes = ByteArrayOutputStream()
        val parts = JSONArray()
        ZipOutputStream(bytes).use { zip ->
            for (id in listOfNotNull("base", abi, "UnityDataAssetPack".takeIf { unity })) {
                val name = "$id.apk"
                parts.put(JSONObject().put("id",id).put("file",name))
                if(missing && id==abi)continue
                zip.putNextEntry(ZipEntry(name))
                zip.write(ByteArray(222))
                zip.closeEntry()
            }
            val header = JSONObject().put("package_name",pkg).put("version_code",code.toString())
                .put("version_name","1.121.1").put("split_apks",parts).put("pad","0".repeat(padding))
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(header.toString().toByteArray())
            zip.closeEntry()
        }
        return bytes.toByteArray()
    }

    private fun parse(bytes: ByteArray) = IndependentChannel.parseTail(bytes,bytes.size.toLong())

    @Test fun readsArchitectureAndDeclaredUnityPack() {
        val valid = bundle()
        assertEquals(GameOffer(511,"1.121.1",valid.size.toLong(),true),parse(valid))
        val v7 = parse(bundle("config.armeabi_v7a"))
        assertFalse(v7.arm64)
        assertFalse(parse(bundle("config.armeabi_v7a", unity = false)).arm64)
        assertFalse(parse(bundle(unity=false)).arm64)
    }

    @Test fun readsStoredManifestWithTrailingDescriptorAndChecksCentralCrc() {
        // Mirrors the ZIP layout used by both the 509 and 511 public archives.
        val raw = bundle()
        val out = ByteArrayOutputStream()
        java.util.zip.ZipInputStream(raw.inputStream()).use { input ->
            ZipOutputStream(out).use { zip ->
                while (true) {
                    val name = input.nextEntry?.name ?: break
                    val contents = input.readBytes()
                    val entry = ZipEntry(name).apply {
                        method = ZipEntry.STORED
                        size = contents.size.toLong()
                        crc = java.util.zip.CRC32().apply { update(contents) }.value
                    }
                    zip.putNextEntry(entry)
                    zip.write(contents)
                    zip.closeEntry()
                }
            }
        }
        val stored = out.toByteArray()
        val data = java.nio.ByteBuffer.wrap(stored).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        val central = (stored.size - 46 downTo 0).first { data.getInt(it) == 0x02014b50 }
        val local = data.getInt(central + 42)
        data.putShort(local + 6, 8)
        data.putShort(central + 8, 8)
        val directory = data.getInt(stored.size - 6)
        val descriptor = java.nio.ByteBuffer.allocate(16).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .putInt(0x08074b50).put(stored, local + 14, 12).array()
        stored.fill(0, local + 14, local + 26)
        data.putInt(stored.size - 6, directory + descriptor.size)
        val bytes = stored.copyOfRange(0, directory) + descriptor + stored.copyOfRange(directory, stored.size)
        assertTrue(parse(bytes).arm64)
        bytes[central + descriptor.size + 16] = (bytes[central + descriptor.size + 16].toInt() xor 1).toByte()
        assertTrue(runCatching { parse(bytes) }.isFailure)
    }

    @Test fun rejectsForgedIncompleteOrOversizedManifests() {
        for(input in listOf(bundle(pkg="other"),bundle(code=0),bundle(missing=true),
            bundle(padding=68000),bundle().dropLast(1).toByteArray(),ByteArray(65536))) {
            assertTrue(runCatching { parse(input) }.isFailure)
        }
    }

    @Test fun rangeProofRequiresExactEndAndFileLimit() {
        assertEquals(100L..199L,IndependentChannel.checkedRange("bytes 100-199/200"))
        for (range in listOf(null,"bytes 100-198/200","bytes 300-199/200","bytes 0-4294967296/4294967297","bytes 0-2/*")) {
            assertTrue(runCatching { IndependentChannel.checkedRange(range) }.isFailure)
        }
    }

    @Test fun readsFrontManifestOnlyIfItMatchesTheDirectory() {
        val archive = ByteArrayOutputStream()
        val entries = listOf("base", "config.arm64_v8a", "UnityDataAssetPack")
        val parts = JSONArray()
        entries.forEach { parts.put(JSONObject().put("id", it).put("file", "$it.apk")) }
        val json = JSONObject().put("package_name", PlayListing.PACKAGE).put("split_apks", parts)
            .put("version_code", 511).put("version_name", "1.121.1").toString().toByteArray()
        ZipOutputStream(archive).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(json)
            zip.closeEntry()
            val noise = ByteArray(155000).apply { java.util.Random(1L).nextBytes(this) }
            for (id in entries) {
                zip.putNextEntry(ZipEntry("$id.apk"))
                zip.write(noise)
                zip.closeEntry()
            }
        }
        val bytes = archive.toByteArray()
        val head = bytes.copyOf(65536)
        val tail = bytes.copyOfRange(bytes.size - 131072, bytes.size)
        val total = bytes.size.toLong()
        assertTrue(IndependentChannel.parseTail(tail, total, head).arm64)
        assertTrue(runCatching { IndependentChannel.parseTail(tail, total) }.isFailure)
        head[48] = (head[48].toInt() xor 1).toByte()
        assertTrue(runCatching { IndependentChannel.parseTail(tail, total, head) }.isFailure)
    }

    @Test fun onlyUsesTheFixedGameListingAndNeverAcceptsOtherHosts() {
        val root = "https://androidpot.net/apps/${PlayListing.PACKAGE}/download/"
        assertEquals(511L, IndependentChannel.potCode("\"installUrl\":\"${root}511\""))
        for (url in listOf("https://androidpot.net/apps/other/download/511", "${root}511/file", "${root}0")) {
            assertTrue(runCatching { IndependentChannel.potCode("$url\"") }.isFailure)
        }
        assertTrue(IndependentChannel.allowed(URL("https://dl.androidpot.net/x")))
        assertFalse(IndependentChannel.allowed(URL("https://dl.androidpot.net.other.net/x")))
    }

    @Test fun choosesNewestArm64OnlyAndSurvivesAnOfflineSource() {
        val old = GameOffer(509, "1.121.0", 100, true)
        val newer = old.copy(code = 511, name = "1.121.1", mirror = GameMirror.QooApp)
        val bad = old.copy(code = 512, arm64 = false)
        val pot = GameChannelCheck(old, old)
        val qoo = GameChannelCheck(newer, newer)
        val report = IndependentChannel.choose(509, pot, qoo)
        assertEquals(newer, report.compatible)
        assertEquals(newer, report.latest)
        assertEquals(newer, report.updateFor(509, null))
        assertEquals(old, report.updateFor(508, old))
        assertNull(report.updateFor(509, old))
        assertNull(report.updateFor(511, newer))
        assertNull(report.updateFor(509, newer.copy(size = 22)))
        assertNull(IndependentChannel.choose(512, pot, qoo).compatible)
        assertEquals(listOf(GameMirror.AndroidPot), IndependentChannel.choose(509, null, qoo).unavailable)
        assertEquals(listOf(GameMirror.QooApp), IndependentChannel.choose(509, pot, null).unavailable)
        val incompatible = GameChannelCheck(bad, null)
        val only = IndependentChannel.choose(508, incompatible, qoo)
        assertEquals(listOf(newer), only.offers)
        assertNull(only.updateFor(508, bad))
        assertTrue(runCatching { IndependentChannel.choose(509, null, incompatible) }.isFailure)
    }

    @Test fun refreshedVersionRequiresTheExactGameAndNeverUsesTheReturnedUrl() {
        val path = "/apps/${PlayListing.PACKAGE}/download/511"
        assertEquals(511L, IndependentChannel.refreshedCode(path))
        assertEquals(511L, IndependentChannel.refreshedCode("https://androidpot.net$path"))
        for (bad in listOf(null, "", "https://example.org$path", "//data.winudf.com$path",
            "http://androidpot.net$path", "/apps/other/download/511", "$path/file", "$path?to=elsewhere",
            "$path#fragment", "${path}00000000", "https://user@androidpot.net$path")) {
            assertNull(IndependentChannel.refreshedCode(bad))
        }
    }

    @Test fun redirectsStayOnApprovedHttpsServersAndNoLegacySourceIsAllowed() {
        assertTrue(IndependentChannel.allowed(URL(SplitGameSource.CATALOG)))
        for (bad in listOf("https://data.winudf.com/a","https://apkpure.com/", "https://tapi.pureapk.com/",
            "https://d.apkpure.com/", "https://download.pureapk.com/", "https://data.apkpure.com/",
            "https://androidpot.net.example.com/", "https://a@androidpot.net/", "http://androidpot.net/",
            "https://dl.androidpot.net:444/", "https://localhost/", SplitGameSource.CATALOG + ".bak")) {
            assertFalse(IndependentChannel.allowed(URL(bad)))
        }
    }

    @Test fun originalStoreButtonCannotReintroduceRemovedDownloadChannel() {
        assertFalse(GameStores.describe("com.apkpure.aegon", "APKPure").canOpen)
        assertTrue(GameStores.describe("com.qooapp.qoohelper", "QooApp").canOpen)
    }
}
