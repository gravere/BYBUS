package com.example.limbuszhcn.automation

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.GZIPOutputStream
import org.junit.Assert.*
import org.junit.Test

class CruiseLegacyShareTest {
    private fun member(s: String): ByteArray = ByteArrayOutputStream().also { bytes ->
        GZIPOutputStream(bytes).use { it.write(s.toByteArray()) }
    }.toByteArray()
    private fun marked(body: ByteArray): ByteArray {
        val hdr = body.copyOfRange(0, 10).apply { this[3] = 0x1f } +
            byteArrayOf(2, 0, 41, 0, 'n'.code.toByte(), 0, 'c'.code.toByte(), 0)
        val crc = CRC32().apply { update(hdr) }.value
        return hdr + byteArrayOf(crc.toByte(), (crc ushr 8).toByte()) + body.copyOfRange(10, body.size)
    }
    private fun token(input: ByteArray) = "BYBUS1:" + Base64.getEncoder().encodeToString(input)
    private fun decode(input: ByteArray) = String(CruiseShareCode.decode(token(input))!!, Charsets.UTF_8)

    @Test fun oldProducerAndCompleteOptionalFieldsAreStillSupported() {
        val doc = """{"name":"A/B","中":"队伍"}"""
        assertEquals(doc, decode(member(doc)))
        assertEquals(doc, decode(marked(member(doc))))
    }
    @Test fun completeConcatenatedMembersAreOneDocument() {
        val bytes = member("") + member("""{"team":""") + marked(member("12")) + member("}")
        assertEquals("""{"team":12}""", decode(bytes))
    }
    @Test fun extraOrTruncatedSuffixDoesNotImport() {
        val first = member("{}")
        val extra = marked(member(""))
        for (suffix in listOf(byteArrayOf(0), byteArrayOf(0,0,0,19),
                first.copyOfRange(first.size-8, first.size), byteArrayOf(0x1f, 0x8b.toByte()),
                extra.copyOf(extra.size-1))) {
            assertThrows(IllegalArgumentException::class.java) { decode(first + suffix) }
        }
    }
    @Test fun corruptHeaderOrTrailerIsNotAccepted() {
        val a = marked(member("{}"))
        for (i in listOf(0, 2, 3, 18, a.size-8, a.size-4)) {
            val bad = a.clone(); bad[i] = (bad[i].toInt() xor if (i==3) 32 else 1).toByte()
            assertThrows(IllegalArgumentException::class.java) { decode(bad) }
        }
        assertThrows(IllegalArgumentException::class.java) { decode(a.copyOf(11)) }
    }
    @Test fun usesOneCumulativeSizeLimitForAllMembers() {
        val a = member("ab") + member("c")
        assertEquals("abc", String(CruiseLegacyShare.inflate(a, 3)))
        assertThrows(IllegalArgumentException::class.java) { CruiseLegacyShare.inflate(a, 2) }
    }
}
