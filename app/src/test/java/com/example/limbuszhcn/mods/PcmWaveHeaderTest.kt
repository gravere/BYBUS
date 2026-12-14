package com.example.limbuszhcn.mods

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PcmWaveHeaderTest {
    @Test fun writesLittleEndianStereoAndSizes() {
        val raw = PcmWaveHeader.encode(48000, 2, 384000)
        val b = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(44, raw.size)
        assertEquals("RIFF", String(raw, 0, 4, Charsets.US_ASCII))
        assertEquals(384036, b.getInt(4))
        assertEquals("WAVEfmt ", String(raw, 8, 8, Charsets.US_ASCII))
        assertEquals(16, b.getInt(16))
        assertEquals(1, b.getShort(20).toInt())
        assertEquals(2, b.getShort(22).toInt())
        assertEquals(48000, b.getInt(24))
        assertEquals(192000, b.getInt(28))
        assertEquals(4, b.getShort(32).toInt())
        assertEquals(16, b.getShort(34).toInt())
        assertEquals("data", String(raw, 36, 4, Charsets.US_ASCII))
        assertEquals(384000, b.getInt(40))
    }

    @Test fun preservesMonoRateAndRejectsBadFrames() {
        val header = ByteBuffer.wrap(PcmWaveHeader.encode(24000, 1, 48000)).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(1, header.getShort(22).toInt())
        assertEquals(24000, header.getInt(24))
        assertEquals(48000, header.getInt(28))
        assertThrows(IllegalArgumentException::class.java) { PcmWaveHeader.encode(44100, 2, 3) }
        assertThrows(IllegalArgumentException::class.java) { PcmWaveHeader.encode(44100, 1, 0) }
        assertThrows(IllegalArgumentException::class.java) { PcmWaveHeader.encode(44100, 1, 0x1_0000_0000L) }
    }

    @Test fun compressedInputCannotWritePastMusicFileBudget() {
        val payload = ModStore.MAX_FILE - PcmWaveHeader.SIZE
        assertEquals(payload, MusicPcmBudget.append(payload - 4, 4, 96000, 2))
        val limit = assertThrows(MusicSizeLimit::class.java) {
            MusicPcmBudget.append(payload, 4, 96000, 2)
        }
        assertTrue(limit.message.orEmpty().contains("256 MiB"))
    }

    @Test fun durationCapStillAppliesToSmallMonoPcmAndPartialFramesAreRejected() {
        val max = 8000L * 2 * 15 * 60
        assertEquals(max, MusicPcmBudget.append(max - 2, 2, 8000, 1))
        val limit = assertThrows(MusicSizeLimit::class.java) {
            MusicPcmBudget.append(max, 2, 8000, 1)
        }
        assertTrue(limit.message.orEmpty().contains("15 分钟"))
        assertThrows(IllegalArgumentException::class.java) { MusicPcmBudget.append(0, 2, 48000, 2) }
    }
}
