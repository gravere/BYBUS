package com.example.limbuszhcn.mods

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.nio.file.Files
import java.nio.file.Path

/** Keep the installed bank's event IDs, index order and all unrelated sounds.
 * A foreign bank can contribute only a complete, named voice set for a unit
 * declared by a companion voice table in the same package. */
internal object NamedVoiceBank {
    private const val LIMIT = 256L * 1024 * 1024
    private const val VORBIS_STEREO_48 = 51L
    private const val FADPCM_MONO_24 = 13L
    private data class Row(val key: String, val header: Int, val flags: Long, val offset: Int,
                           val samples: Int, val setup: Int?)
    private class Stream(val header: ByteBuffer, val snd: Int, val fsb: Int, val rows: List<Row>,
                         val end: Int) {
        fun stop(i: Int) = rows.getOrNull(i + 1)?.offset ?: end
    }

    private fun parse(file: RandomAccessFile, codec: Int): Stream {
        require(file.length() in 128..LIMIT)
        val end = file.length().toInt()
        fun int() = Integer.reverseBytes(file.readInt())
        file.seek(12)
        var chunks = 0
        while (file.readInt() != 0x534e4420) { // SND
            val size = int()
            require(++chunks <= 2048 && size >= 0 && file.filePointer + size < end)
            file.seek(file.filePointer + size + (size and 1))
        }
        val snd = file.filePointer.toInt() - 4
        require(int() == end - snd - 8)
        val fsb = (snd + 8..snd + 38).first { pos ->
            file.seek(pos.toLong())
            file.readInt() == 0x46534235
        }
        require(int() == 1)
        val count = int()
        val headerBytes = int()
        val nameBytes = int()
        val dataBytes = int()
        require(int() == codec && count in 1..32768 && headerBytes in count * 8..8_388_608 &&
            nameBytes in count * 4..8_388_608 && dataBytes in 1..end)
        val names = fsb + 60 + headerBytes
        val start = names + nameBytes
        require(start in 1..16_777_216 && start == end - dataBytes)
        val head = ByteArray(start)
        file.seek(0)
        file.readFully(head)
        val buf = ByteBuffer.wrap(head).order(LITTLE_ENDIAN)
        buf.position(fsb + 60)
        val unique = hashSetOf<String>()
        var previous = start - 1
        val rows = List(count) { i ->
            val pos = buf.position()
            val bits = buf.long
            val offset = start + ((bits ushr 7) and 0x7ffffff) * 32
            require(offset > previous && offset < end && (i != 0 || offset == start.toLong()))
            previous = offset.toInt()
            val keyOffset = buf.getInt(names + i * 4)
            require(keyOffset in count * 4 until nameBytes)
            val first = names + keyOffset
            var last = first
            while (last < start && last - first <= 1024 && head[last].toInt() != 0) last++
            require(last < start && last - first in 1..1024)
            val key = String(head, first, last - first, Charsets.UTF_8)
            require('\uFFFD' !in key && unique.add(key))
            var extra = bits.toInt()
            var tags = 0
            var setup: Int? = null
            while (extra and 1 != 0) {
                extra = buf.int
                val size = (extra ushr 1) and 0xffffff
                require(++tags <= 32 && buf.position() + size <= names)
                when (extra ushr 25) {
                    11 -> {
                        require(size >= 4 && codec == 15 && setup == null)
                        setup = buf.getInt(buf.position())
                    }
                    13 -> require(size == 4)
                    else -> setup = -1 // loops or channel/rate overrides cannot be transplanted
                }
                buf.position(buf.position() + size)
            }
            Row(key, pos, bits and 127, previous, (bits ushr 34).toInt(), setup)
        }
        require(buf.position() == names)
        return Stream(buf, snd, fsb, rows, end)
    }

    private fun matching(stock: Stream, source: Stream, units: Set<String>): Map<String, Int> {
        require(units.isNotEmpty())
        fun included(row: Row) = row.key.split('_').any { it in units }
        val keys = stock.rows.filter(::included)
        val indices = source.rows.indices.filter { included(source.rows[it]) }.associateBy { source.rows[it].key }
        require(keys.size in 1..512 && keys.size == indices.size)
        var duration = 0L
        for (row in keys) {
            val idx = indices.getValue(row.key)
            val voice = source.rows[idx]
            require(row.flags == FADPCM_MONO_24 && row.setup == null &&
                voice.flags == VORBIS_STEREO_48 && voice.setup == VoiceCodec.SETUP &&
                voice.samples in 1..48_000 * 90 && source.stop(idx) - voice.offset <= 12_582_912)
            duration += voice.samples
        }
        require(duration <= 48_000L * 1800)
        return indices
    }

    fun supports(stock: Path, source: Path, units: Set<String>): Boolean = try {
        val base = RandomAccessFile(stock.toFile(), "r").use { parse(it, 16) }
        val donor = RandomAccessFile(source.toFile(), "r").use { parse(it, 15) }
        matching(base, donor, units)
        true
    } catch (_: Exception) { false }

    fun write(stock: Path, source: Path, destination: Path, units: Set<String>,
              decode: (File, File) -> Unit = { input, output -> MusicWavConverter.convert(input, output) }) {
        RandomAccessFile(stock.toFile(), "r").use { raw ->
            RandomAccessFile(source.toFile(), "r").use { input ->
                val base = parse(raw, 16)
                val donor = parse(input, 15)
                val matches = matching(base, donor, units)
                val head = base.header
                val scratch = ByteArray(64 * 1024)
                val ogg = File.createTempFile("voice-", ".ogg", destination.parent.toFile())
                val wav = File(ogg.path + ".wav")
                try {
                    RandomAccessFile(destination.toFile(), "rw").use { out ->
                        out.setLength(0)
                        out.write(head.array())
                        for ((i, row) in base.rows.withIndex()) {
                            check(!Thread.currentThread().isInterrupted)
                            val relative = out.filePointer - head.capacity()
                            require(relative % 32 == 0L && relative < LIMIT)
                            val index = matches[row.key]
                            val frames = if (index == null) {
                                raw.seek(row.offset.toLong())
                                var remaining = base.stop(i) - row.offset
                                while (remaining > 0) {
                                    val n = minOf(remaining, scratch.size)
                                    raw.readFully(scratch, 0, n)
                                    out.write(scratch, 0, n)
                                    remaining -= n
                                }
                                row.samples
                            } else {
                                val src = donor.rows[index]
                                input.seek(src.offset.toLong())
                                val packets = ByteArray(donor.stop(index) - src.offset)
                                input.readFully(packets)
                                VoiceCodec.ogg(packets, src.samples, ogg)
                                decode(ogg, wav)
                                val pcm = VoiceCodec.mono(wav, src.samples)
                                wav.delete()
                                out.write(VoiceCodec.encode(pcm))
                                while ((out.filePointer - head.capacity()) % 32 != 0L) out.write(0)
                                pcm.size
                            }
                            head.putLong(row.header, row.flags or ((relative / 32) shl 7) or (frames.toLong() shl 34))
                        }
                        require(out.length() <= LIMIT)
                        val end = out.length().toInt()
                        head.putInt(4, end - 8)
                        head.putInt(base.snd + 4, end - base.snd - 8)
                        head.putInt(base.fsb + 20, end - head.capacity())
                        out.seek(0)
                        out.write(head.array())
                    }
                } finally {
                    ogg.delete()
                    wav.delete()
                }
            }
        }
        require(AudioBankQualifier.qualify(stock, destination) == AudioBankQualifier.Status.STRUCTURAL_MATCH_ONLY)
    }
}
