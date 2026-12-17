package com.example.limbuszhcn.update

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicLong

class SplitDeltaTest {
    private val old = "abcdefghij".toByteArray()
    private val fresh = "12fgh345abc67".toByteArray()
    private fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).toLowerHex()
    private fun description(spans: String = "[[5,2,3],[0,8,3]]") = JSONObject(
        """{"versionCode":56,"size":10,"sha256":"${hash(old)}","copy":$spans}""")
    private fun delta() = SplitDelta.parse(description(), 57, fresh.size.toLong())
    private fun range(r: LongRange) = ByteArrayInputStream(fresh, r.first.toInt(), (r.last-r.first+1).toInt())

    @Test fun resumesShortRangesAndCopiesMovedBytesWithoutChangingBase() {
        val dir = Files.createTempDirectory("delta-ok")
        val a = Files.write(dir.resolve("old.apk"), old)
        val b = dir.resolve("new.apk")
        try {
            val requests = ConcurrentLinkedQueue<LongRange>()
            val received = AtomicLong()
            val patch = delta()
            assertTrue(patch.matches(a))
            patch.assemble(a, b, hash(fresh), { false }, { received.set(it) }) {
                requests.add(it)
                range(if (it.first == 5L) 5L..5L else it)
            }
            assertEquals(setOf(0L..1L, 5L..7L, 6L..7L, 11L..12L), requests.toSet())
            assertEquals(7L, received.get())
            assertArrayEquals(old, Files.readAllBytes(a))
            assertArrayEquals(fresh, Files.readAllBytes(b))
            assertFalse(patch.matches(Files.write(b, "abcdegfhij".toByteArray())))
        } finally { Files.deleteIfExists(b); Files.deleteIfExists(a); Files.delete(dir) }
    }

    @Test fun outOfBoundsOrOverlappingDestinationsAreNeverApplied() {
        val failures = listOf("[]", "[[1,0,10]]", "[[0,13,1]]", "[[-1,0,1]]", "[[0,0,0]]",
            "[[0,0,3],[0,2,4]]", "[[0,0,3],[0,1,1]]", "[[0,0,9223372036854775807]]",
            "[[9223372036854775807,0,1]]", "[[0,9223372036854775807,1]]")
        for (bad in failures) assertTrue(runCatching { SplitDelta.parse(description(bad), 57, 13) }.isFailure)
        assertTrue(runCatching { SplitDelta.parse(description(), 56, 13) }.isFailure)
        assertTrue(runCatching { SplitDelta.parse(description(), 55, 13) }.isFailure)
    }

    @Test fun invalidPatchDoesNotDisableVerifiedFullDownload() {
        val root = JSONObject(File("src/main/assets/" + SplitGameSource.ASSET).readText())
        val part = root.getJSONArray("parts").getJSONObject(1)
        part.put("reuse", description("[[99,0,1]]"))
        assertNull(SplitGameSource.parse(root.toString()).parts[1].delta)
    }

    @Test fun mismatchAndCancellationNeverReplaceSource() {
        val dir = Files.createTempDirectory("delta-fail")
        val a = Files.write(dir.resolve("old.apk"), old)
        val b = dir.resolve("new.apk")
        try {
            assertThrows(CancellationException::class.java) {
                delta().assemble(a, b, hash(fresh), { true }, {}) { error("must not fetch") }
            }
            assertFalse(Files.exists(b))
            assertThrows(IllegalStateException::class.java) {
                delta().assemble(a, b, hash(old), { false }, {}, ::range)
            }
            assertArrayEquals(old, Files.readAllBytes(a))
        } finally { Files.deleteIfExists(b); Files.deleteIfExists(a); Files.delete(dir) }
    }
}
