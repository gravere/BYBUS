package com.example.limbuszhcn.container

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class MicrogContainerConfigTest {
    @Test
    fun bundledManifestPinsRequiredPackagesAndMatchingAssets() {
        val assetRoot = listOf(
            File("src/main/assets/microg"),
            File("app/src/main/assets/microg")
        ).first(File::isDirectory)
        val manifest = assetRoot.resolve("manifest.properties").inputStream()
            .use(::parseBundledMicrogManifest)

        assertEquals(
            setOf("com.google.android.gms", "com.android.vending"),
            manifest.entries.map(BundledMicrogEntry::packageName).toSet()
        )
        manifest.entries.forEach { entry ->
            entry.assetParts.forEach { partName ->
                assertTrue("Missing $partName", assetRoot.resolve(partName).isFile)
            }
            assertEquals(entry.sha256, entry.assetParts.sha256(assetRoot))
        }
    }

    @Test
    fun rejectsTraversalAndMalformedDigests() {
        val properties = """
            bundleVersion=1
            entries=../gms.apk
            ../gms.apk.packageName=com.google.android.gms
            ../gms.apk.versionCode=1
            ../gms.apk.sha256=bad
            ../gms.apk.certificateSha256=bad
        """.trimIndent()

        val result = runCatching {
            parseBundledMicrogManifest(ByteArrayInputStream(properties.toByteArray()))
        }

        assertTrue(result.isFailure)
    }

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun assetReadFailureInSecondPartRestartsFromPinnedAssetsInHostApk() {
        val first = byteArrayOf(1, 2, 3)
        val second = byteArrayOf(4, 5, 6)
        val host = hostApk("first.part00" to first, "second.part01" to second)
        val output = temp.newFile("component.apk")
        val digest = copyBundledMicrogEntry(
            listOf("first.part00", "second.part01"), output,
            assetOpen = { part ->
                if (part == "first.part00") first.inputStream()
                else object : InputStream() {
                    private var emitted = false
                    override fun read(): Int {
                        if (emitted) throw IOException("simulated AssetManager read failure")
                        emitted = true
                        return 77
                    }
                }
            },
            apkZip = { host }
        )
        val expected = first + second
        assertArrayEquals(expected, output.readBytes())
        val sha = MessageDigest.getInstance("SHA-256").digest(expected)
        assertEquals(sha.joinToString("") { "%02x".format(it.toInt() and 0xff) }, digest)
    }

    @Test
    fun successfulPrimaryReadDoesNotOpenFallback() {
        val output = temp.newFile("primary.apk")
        var fallback = false
        copyBundledMicrogEntry(listOf("one.apk"), output,
            assetOpen = { byteArrayOf(1).inputStream() }, apkZip = {
                fallback = true
                error("unexpected fallback")
            })
        assertFalse(fallback)
        assertArrayEquals(byteArrayOf(1), output.readBytes())
    }

    @Test
    fun fallbackRejectsMissingPartRatherThanAcceptingAPartialApk() {
        val host = hostApk("one.apk" to byteArrayOf(1))
        val output = temp.newFile("incomplete.apk")
        val outcome = runCatching {
            copyBundledMicrogEntry(listOf("one.apk", "missing.apk"), output,
                assetOpen = { throw IOException("simulated AssetManager open failure") }, apkZip = { host })
        }
        val error = outcome.exceptionOrNull()
        assertTrue(error is IOException)
        assertTrue(error?.message.orEmpty().contains("missing.apk"))
        assertEquals(1, error?.suppressed?.size)
    }

    private fun hostApk(vararg parts: Pair<String, ByteArray>): File = temp.newFile("host.apk").also { file ->
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((name, data) in parts) {
                zip.putNextEntry(ZipEntry("assets/microg/$name"))
                zip.write(data)
                zip.closeEntry()
            }
        }
    }

    private fun List<String>.sha256(assetRoot: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        forEach { partName ->
            assetRoot.resolve(partName).inputStream().use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
        }
        return digest.digest().joinToString("") { byte ->
            "%02x".format(byte.toInt() and 0xff)
        }
    }
}
