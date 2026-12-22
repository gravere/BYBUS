package com.example.limbuszhcn.mods

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import org.junit.Assert.*
import org.junit.Test

class VoiceCodecTest {
    @Test fun silenceAndBlockAlignment() {
        for (n in listOf(1, 255, 256, 257, 2048)) {
            val raw = VoiceCodec.encode(ShortArray(n))
            assertEquals(140 * ((n + 255) / 256), raw.size)
            assertTrue(raw.all { it.toInt() == 0 })
        }
    }
    @Test fun resamplingKeepsDurationAndChannelBalance() {
        val file = File.createTempFile("voice-resample", ".wav")
        try {
            for (rate in listOf(32000, 44100, 48000)) for (channels in 1..2) {
                val frames = rate / 100
                val size = frames * channels * 2
                val data = ByteBuffer.allocate(44 + size).order(LITTLE_ENDIAN)
                    .put(PcmWaveHeader.encode(rate, channels, size.toLong()))
                repeat(frames) {
                    data.putShort(600)
                    if (channels == 2) data.putShort(-200)
                }
                file.writeBytes(data.array())
                assertArrayEquals(ShortArray(240) { if (channels == 1) 600 else 200 },
                    VoiceCodec.mono(file, frames, rate, channels))
            }
            assertFalse(VoiceCodec.supports(44100, 1, VoiceCodec.SETUP))
            assertFalse(VoiceCodec.supports(48000, 2, VoiceCodec.SETUP_MONO))
            assertTrue(VoiceCodec.supports(32000, 1, VoiceCodec.SETUP_MONO))
            VoiceCodec.ogg(byteArrayOf(1, 0, 12, 0, 0), 256, file, 32000, 1, VoiceCodec.SETUP_MONO)
            assertEquals("OggS", file.inputStream().use { String(it.readBytes(), 0, 4) })
        } finally { file.delete() }
    }

    @Test fun signedSamplesAndChannelMix() {
        val file=File.createTempFile("voice-test",".wav")
        try {
            val data=ByteBuffer.allocate(52).order(LITTLE_ENDIAN).put(PcmWaveHeader.encode(48000,2,8))
                .putShort(100).putShort(200).putShort(-400).putShort(-700)
            file.writeBytes(data.array())
            assertArrayEquals(shortArrayOf(-200),VoiceCodec.mono(file,2))
            assertTrue(runCatching { VoiceCodec.ogg(byteArrayOf(30,0,1),256,file) }.isFailure)
        } finally { file.delete() }
    }
}
