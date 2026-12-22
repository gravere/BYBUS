package com.example.limbuszhcn.mods

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import kotlin.math.abs

/** Narrow codec bridge for supported stereo FSB5 Vorbis voices.
 * Setup comes from the standard libvorbis 48 kHz stereo q8 encoder. */
internal object VoiceCodec {
    const val SETUP = 0x69ef6302
    private val setup by lazy {
        val bytes = checkNotNull(javaClass.getResourceAsStream("/voice/69ef6302.vorbis")).use { it.readBytes() }
        check(java.util.zip.CRC32().apply { update(bytes) }.value.toInt() == SETUP)
        bytes
    }
    private val crcTable = IntArray(256) { value ->
        var x = value shl 24
        repeat(8) { x = (x shl 1) xor if (x < 0) 0x04c11db7 else 0 }
        x
    }
    private fun checksum(bytes: ByteArray): Int {
        var crc = 0
        for (b in bytes) crc = (crc shl 8) xor crcTable[(crc ushr 24) xor (b.toInt() and 255)]
        return crc
    }

    fun ogg(payload: ByteArray, frames: Int, file: File) {
        val source = ByteBuffer.wrap(payload).order(LITTLE_ENDIAN)
        file.outputStream().buffered().use { output ->
            var seq = 0
            val page = ArrayList<ByteArray>()
            var segments = 0
            fun flush(flags: Int, granule: Int) {
                val buf = ByteBuffer.allocate(27 + segments + page.sumOf { it.size }).order(LITTLE_ENDIAN)
                buf.put("OggS".toByteArray()).put(0).put(flags.toByte()).putLong(granule.toLong())
                    .putInt(1).putInt(seq++).putInt(0).put(segments.toByte())
                for (packet in page) {
                    repeat(packet.size / 255) { buf.put(255.toByte()) }
                    buf.put((packet.size % 255).toByte())
                }
                for (packet in page) buf.put(packet)
                buf.putInt(22, checksum(buf.array()))
                output.write(buf.array())
                page.clear()
                segments = 0
            }
            fun add(bytes: ByteArray) {
                page.add(bytes)
                segments += 1 + bytes.size / 255
                require(segments <= 255)
            }
            add(ByteBuffer.allocate(30).order(LITTLE_ENDIAN).put("\u0001vorbis".toByteArray())
                .putInt(0).put(2).putInt(48000).putInt(0).putInt(0).putInt(0).put(184.toByte()).put(1).array())
            flush(2, 0)
            add(ByteBuffer.allocate(16).order(LITTLE_ENDIAN).put("\u0003vorbis".toByteArray())
                .putInt(0).putInt(0).put(1).array())
            add(setup)
            flush(0, 0)
            var granule = 0
            var previous = 0
            while (source.remaining() >= 2) {
                val n = source.short.toInt() and 65535
                if (n == 0) break
                require(n in 1..16384 && n <= source.remaining())
                val packet = ByteArray(n)
                source.get(packet)
                require(packet[0].toInt() and 1 == 0)
                if (page.size >= 16 || segments + n / 255 >= 255) flush(0, granule)
                val block = if (packet[0].toInt() and 2 == 0) 256 else 2048
                if (previous != 0) granule += (previous + block) / 4
                require(granule <= frames + 2048)
                previous = block
                add(packet)
            }
            require(page.isNotEmpty() && abs(granule - frames) <= 2048)
            flush(4, minOf(granule, frames))
        }
    }

    fun mono(file: File, frames: Int): ShortArray {
        require(file.length() in 48..44L + (frames + 4096) * 4L)
        val buf = ByteBuffer.wrap(file.readBytes()).order(LITTLE_ENDIAN)
        require(buf.getShort(20).toInt() == 1 && buf.getShort(22).toInt() == 2 &&
            buf.getInt(24) == 48000 && buf.getShort(34).toInt() == 16 && buf.getInt(40) == buf.limit() - 44)
        val decoded = (buf.limit() - 44) / 4
        require(abs(decoded - frames) <= 2048)
        buf.position(44)
        return ShortArray((frames + 1) / 2) { i ->
            if (2 * i + 1 >= decoded) 0 else
                ((buf.short.toInt() + buf.short + buf.short + buf.short) / 4).toShort()
        }
    }

    // Android FMOD FADPCM. Each block resets from two explicit history samples.
    private val a = intArrayOf(0, 60, 122, 115, 98)
    private val b = intArrayOf(0, 0, 60, 52, 55)
    fun encode(pcm: ShortArray): ByteArray {
        val blocks = (pcm.size + 255) / 256
        val output = ByteBuffer.allocate(blocks * 140).order(LITTLE_ENDIAN)
        var h1 = 0
        var h2 = 0
        val residual = IntArray(5)
        for (block in 0 until blocks) {
            val start = output.position()
            output.putLong(0).putShort(h1.toShort()).putShort(h2.toShort())
            var predictors = 0
            var shifts = 0
            for (g in 0..7) {
                val base = block * 256 + g * 32
                var prev = h1
                var older = h2
                residual.fill(0)
                for (j in 0..31) {
                    val x = if (base + j < pcm.size) pcm[base + j].toInt() else 0
                    for (p in a.indices) {
                        val delta = x - ((a[p] * prev - b[p] * older) shr 6)
                        residual[p] = maxOf(residual[p], abs(delta))
                    }
                    older = prev
                    prev = x
                }
                var pick = 0
                for (p in 1..4) if (residual[p] < residual[pick]) pick = p
                var shift = 0
                while (shift < 12 && (7 shl shift) < residual[pick]) shift++
                predictors = predictors or (pick shl (g * 4))
                shifts = shifts or (shift shl (g * 4))
                var packed = 0
                for (j in 0..31) {
                    val x = if (base + j < pcm.size) pcm[base + j].toInt() else 0
                    val pred = (a[pick] * h1 - b[pick] * h2) shr 6
                    val code = ((x - pred + ((1 shl shift) shr 1)) shr shift).coerceIn(-8, 7)
                    h2 = h1
                    h1 = (pred + (code shl shift)).coerceIn(-32768, 32767)
                    packed = packed or ((code and 15) shl ((j % 8) * 4))
                    if (j % 8 == 7) {
                        output.putInt(packed)
                        packed = 0
                    }
                }
            }
            output.putInt(start, predictors)
            output.putInt(start + 4, shifts)
        }
        return output.array()
    }
}
