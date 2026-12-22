package com.example.limbuszhcn.mods

import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NamedVoiceBankTest {
    @get:Rule val folder = TemporaryFolder()

    // The donor swaps the first two slots, strips names and keeps excess space after
    // a short take. The second take in the same group retains its old duration.
    private fun bank(donor: Boolean, bankId: Int = 8, duplicate: Boolean = false,
                     truncatedBlock: Boolean = false): ByteArray {
        val out = ByteBuffer.allocate(16384).order(LITTLE_ENDIAN)
        fun id(name: String) { out.put(name.toByteArray()) }
        fun chunk(name: String, body: () -> Unit) {
            id(name)
            val at = out.position()
            out.putInt(0)
            body()
            val len = out.position() - at - 4
            out.putInt(at, len)
            if (len % 2 != 0) out.put(0)
        }
        val order = if (donor) listOf(2, 1, 3) else listOf(1, 2, 3)
        val samples = order.map { if (donor && it == 1) 256 else if (donor) 3584 else 3072 }
        val spans = samples.map { if (it == 256) (if (truncatedBlock) 128 else 352) else ((it / 256 * 140 + 31) / 32) * 32 }
        var map = -1
        chunk("RIFF") {
            id("FEV ")
            chunk("FMT ") { out.putLong(77) }
            chunk("LIST") {
                id("PROJ")
                chunk("BNKI") { out.putLong(bankId.toLong()).putLong(0) }
                chunk("LIST") {
                    id("WAVS")
                    order.forEachIndexed { slot, guid ->
                        chunk("WAV ") {
                            out.putLong(if (duplicate) 1L else guid.toLong()).putLong(0)
                            out.putShort(12).putInt(0).putInt(slot).putInt(0)
                        }
                    }
                }
                chunk("SNDH") { out.putInt(0x80003); map = out.position(); out.putLong(0) }
            }
            chunk("SND ") {
                val start = out.position()
                out.putInt(map, start)
                id("FSB5")
                out.putInt(1).putInt(3).putInt(48)
                out.putInt(0).putInt(spans.sum()).putInt(16)
                out.position(start + 60)
                var offset = 0
                for (i in order.indices) {
                    out.putLong((samples[i].toLong() shl 34) or ((offset / 32L) shl 7) or if (donor) 1L else 13L)
                    if (donor) out.putInt((2 shl 25) or 8).putInt(28000)
                    else out.putInt((13 shl 25) or 8).putInt(0x3f800000)
                    offset += spans[i]
                }
                val names = out.position()
                if (!donor) {
                    out.position(names + 12)
                    listOf("voice_11009_a", "voice_11009_b", "voice_10115_a").forEachIndexed { i, name ->
                        out.putInt(names + 4 * i, out.position() - names)
                        id(name)
                        out.put(0)
                    }
                    out.position((out.position() + 31) and 31.inv())
                    out.putInt(start + 16, out.position() - names)
                }
                order.forEachIndexed { slot, guid ->
                    out.put(ByteArray(spans[slot]) { (guid + if (donor) 10 else 0).toByte() })
                }
                out.putInt(map + 4, out.position() - start)
            }
        }
        return out.array().copyOf(out.position())
    }

    @Test fun anonymousBankPreservesGuidOrderAndUnrelatedAudio() {
        val original = folder.newFile().apply { writeBytes(bank(false)) }.toPath()
        val donor = folder.newFile().apply { writeBytes(bank(true)) }.toPath()
        val output = folder.newFile()
        NamedVoiceBank.write(original, donor, output.toPath(), emptySet()) { _, _ -> fail("Unexpected transcode") }
        val raw = output.readBytes()
        val buf = ByteBuffer.wrap(raw).order(LITTLE_ENDIAN)
        val map = String(raw, Charsets.ISO_8859_1).indexOf("SNDH") + 12
        val fsb = buf.getInt(map)
        assertEquals(raw.size - fsb, buf.getInt(map + 4))
        val data = fsb + 60 + buf.getInt(fsb + 12) + buf.getInt(fsb + 16)
        assertEquals(28000, buf.getInt(fsb + 72))
        assertEquals(11, raw[data].toInt())
        assertEquals(0, raw[data + 140].toInt())
        assertEquals(12, raw[data + 160].toInt())
        assertEquals(3, raw.last().toInt())
    }

    @Test fun refuseUnprovenMappingOrIncompleteBlock() {
        val original = folder.newFile().apply { writeBytes(bank(false)) }.toPath()
        val donor = folder.newFile()
        for (invalid in listOf(bank(true, bankId = 9), bank(true, duplicate = true), bank(true, truncatedBlock = true))) {
            donor.writeBytes(invalid)
            assertFalse(NamedVoiceBank.supports(original, donor.toPath(), emptySet()))
        }
        donor.writeBytes(bank(true))
        assertFalse(NamedVoiceBank.supports(original, donor.toPath(), setOf("19999")))
    }
}
