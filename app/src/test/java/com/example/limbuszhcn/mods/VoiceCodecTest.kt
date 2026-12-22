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
