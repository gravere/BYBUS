package com.example.limbuszhcn.mods

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.nio.file.Files
import java.nio.file.Path

/** Keep the mobile bank, its event IDs and its slot order. A desktop donor may
 * use multiple streams and omit FSB sample names. In that case require an exact
 * project/wave identity match, never pair samples by their array positions. */
internal object NamedVoiceBank {
    private const val LIMIT = 256L * 1024 * 1024
    private const val VORBIS = 15
    private const val FADPCM = 16
    private const val FADPCM_MONO_24 = 13L
    private data class Row(val key: String, val header: Int, val flags: Long, val offset: Int,
                           val samples: Int, val setup: Int?, val rate: Int, val extraEnd: Int) {
        val channels get() = 1 + ((flags.toInt() ushr 5) and 3)
        // An in-place desktop replacement can be shorter than its reserved slot.
        val monoBlockBytes get() = ((samples + 255) / 256) * 140
    }
    private class Stream(val header: ByteBuffer, val snd: Int, val fsb: Int, val rows: List<Row>,
                         val end: Int, val codec: Int, val index: VoiceWaveIndex) {
        fun stop(i: Int) = rows.getOrNull(i + 1)?.offset ?: end
    }

    private fun parse(file: RandomAccessFile, mobile: Boolean): Stream {
        require(file.length() in 128..LIMIT)
        val limit = file.length().toInt()
        fun int() = Integer.reverseBytes(file.readInt())
        file.seek(12)
        var chunks = 0
        while (file.readInt() != 0x534e4420) { // SND
            val size = int()
            require(++chunks <= 2048 && size >= 0 && file.filePointer + size < limit)
            file.seek(file.filePointer + size + (size and 1))
        }
        val snd = file.filePointer.toInt() - 4
        val length = int()
        require(length in 60..limit - snd - 8)
        val end = snd + 8 + length
        if (mobile) require(end == limit)
        val fsb = (snd + 8..snd + 38).first { pos ->
            file.seek(pos.toLong())
            file.readInt() == 0x46534235
        }
        require(int() == 1)
        val count = int()
        val headerBytes = int()
        val nameBytes = int()
        val dataBytes = int()
        val codec = int()
        require((codec == FADPCM || !mobile && codec == VORBIS) && count in 1..32768 &&
            headerBytes in count * 8..8_388_608 && dataBytes in 1..end)
        require(nameBytes in count * 4..8_388_608 || !mobile && nameBytes == 0)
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
            val key = if (nameBytes == 0) "" else {
                val keyOffset = buf.getInt(names + i * 4)
                require(keyOffset in count * 4 until nameBytes)
                val first = names + keyOffset
                var last = first
                while (last < start && last - first <= 1024 && head[last].toInt() != 0) last++
                require(last < start && last - first in 1..1024 && head[last].toInt() == 0)
                String(head, first, last - first, Charsets.UTF_8).also {
                    require('\uFFFD' !in it && unique.add(it))
                }
            }
            val samples = (bits ushr 34).toInt()
            var rate = when (bits.toInt() and 30) {
                12 -> 24000
                14 -> 32000
                16 -> 44100
                18 -> 48000
                else -> 0
            }
            var extra = bits.toInt()
            var tags = 0
            var setup: Int? = null
            while (extra and 1 != 0) {
                extra = buf.int
                val size = (extra ushr 1) and 0xffffff
                require(++tags <= 32 && buf.position() + size <= names)
                when (extra ushr 25) {
                    2 -> {
                        require(size == 4 && rate == 0)
                        rate = buf.getInt(buf.position())
                    }
                    3 -> {
                        require(codec == FADPCM && size == 8)
                        val first = buf.getInt(buf.position())
                        require(first in 0 until samples && buf.getInt(buf.position() + 4) in first until samples)
                    }
                    11 -> {
                        require(size >= 4 && codec == VORBIS && setup == null)
                        setup = buf.getInt(buf.position())
                    }
                    13 -> require(size == 4)
                    else -> setup = -1 // loops or channel/rate overrides cannot be transplanted
                }
                buf.position(buf.position() + size)
            }
            Row(key, pos, bits and 127, previous, samples, setup, rate, buf.position())
        }
        require(buf.position() == names)
        val index = VoiceWaveIndex.read(buf, snd, fsb, count)
        if (mobile) require(buf.getInt(index.sizesAt) == end - fsb)
        return Stream(buf, snd, fsb, rows, end, codec, index)
    }

    private val unitToken = Regex("[0-9]{4,5}")

    private fun matching(stock: Stream, source: Stream, units: Set<String>): Map<String, Int> {
        require(stock.index.bank == source.index.bank && stock.index.waves == source.index.waves)
        val byGuid = source.index.primary.withIndex().associate { it.value to it.index }
        val pairs = stock.rows.indices.mapNotNull { i ->
            val src = byGuid[stock.index.primary[i]] ?: return@mapNotNull null
            i to src
        }
        // Some audio-only archives have no dialogue JSON. Locate affected voice
        // groups by timing changes beyond one padded ADPCM block on both sides.
        // Expand only within the proven group to include same-length takes.
        fun group(key: String) = key.split('_').singleOrNull { unitToken.matches(it) }
        val scoped = units.ifEmpty {
            pairs.mapNotNullTo(mutableSetOf()) { (i, j) ->
                val base = stock.rows[i]
                val next = source.rows[j]
                if (base.rate != 24000 || next.rate !in 24000..48000 ||
                    base.channels != 1 || next.channels != 1 && next.channels != 2 ||
                    next.key.isNotEmpty() && base.key != next.key) return@mapNotNullTo null
                val difference = kotlin.math.abs(base.samples.toLong() * next.rate - next.samples.toLong() * base.rate)
                group(base.key)?.takeIf { difference > 256L * (base.rate + next.rate) }
            }
        }
        require(scoped.isNotEmpty())
        val indices = linkedMapOf<String, Int>()
        var duration = 0L
        for ((i, j) in pairs) {
            val row = stock.rows[i]
            if (group(row.key) !in scoped) continue
            val voice = source.rows[j]
            require(voice.key.isEmpty() || voice.key == row.key)
            val length = source.stop(j) - voice.offset
            require(row.flags == FADPCM_MONO_24 && row.setup == null && voice.rate in 24000..48000 &&
                voice.samples in 1..voice.rate * 90 && length in 1..12_582_912)
            if (source.codec == VORBIS) {
                require(VoiceCodec.supports(voice.rate, voice.channels, voice.setup))
            } else {
                // Transplant complete ADPCM blocks and their authored rate / loop metadata.
                require(voice.channels == 1 && voice.setup == null)
                require(length >= voice.monoBlockBytes)
            }
            duration += voice.samples * 1000L / voice.rate
            require(duration <= 1_800_000L && indices.size < 512)
            indices[row.key] = j
        }
        if (units.isNotEmpty()) {
            val requested = stock.rows.filter { group(it.key) in units }
            require(requested.size == indices.size && requested.map { group(it.key) }.toSet() == units)
        }
        require(indices.isNotEmpty())
        return indices
    }

    fun supports(stock: Path, source: Path, units: Set<String>): Boolean = try {
        val base = RandomAccessFile(stock.toFile(), "r").use { parse(it, true) }
        val donor = RandomAccessFile(source.toFile(), "r").use { parse(it, false) }
        matching(base, donor, units)
        true
    } catch (_: Exception) { false }

    fun write(stock: Path, source: Path, destination: Path, units: Set<String>,
              decode: (File, File) -> Unit = { input, output -> MusicWavConverter.convert(input, output) }) {
        RandomAccessFile(stock.toFile(), "r").use { raw ->
            RandomAccessFile(source.toFile(), "r").use { input ->
                val base = parse(raw, true)
                val donor = parse(input, false)
                val matches = matching(base, donor, units)
                val offsets = IntArray(base.rows.size)
                val direct = donor.codec == FADPCM
                val head = if (!direct) {
                    for ((i, row) in base.rows.withIndex()) offsets[i] = row.header
                    base.header
                } else {
                    val tableStart = base.fsb + 60
                    val nameStart = tableStart + base.header.getInt(base.fsb + 12)
                    val tableBytes = base.rows.sumOf { row ->
                        val entry = matches[row.key]?.let { donor.rows[it] } ?: row
                        entry.extraEnd - entry.header
                    }
                    val nameBytes = base.header.capacity() - nameStart
                    val size = (tableStart + tableBytes + nameBytes + 31) and 31.inv()
                    require(size <= 16_777_216)
                    val compiled = ByteBuffer.allocate(size).order(LITTLE_ENDIAN)
                    compiled.put(base.header.array(), 0, tableStart)
                    for ((i, row) in base.rows.withIndex()) {
                        offsets[i] = compiled.position()
                        val index = matches[row.key]
                        val entry = index?.let { donor.rows[it] } ?: row
                        val src = if (index != null) donor else base
                        compiled.put(src.header.array(), entry.header, entry.extraEnd - entry.header)
                    }
                    compiled.put(base.header.array(), nameStart, nameBytes)
                    compiled.putInt(base.fsb + 12, tableBytes)
                    compiled.putInt(base.fsb + 16, size - tableStart - tableBytes)
                    compiled
                }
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
                            val transplant = direct && index != null
                            val frames = if (index == null || transplant) {
                                val stream = if (index == null) base else donor
                                val file = if (index == null) raw else input
                                val entry = stream.rows[index ?: i]
                                file.seek(entry.offset.toLong())
                                var remaining = if (transplant) entry.monoBlockBytes else stream.stop(i) - entry.offset
                                while (remaining > 0) {
                                    val n = minOf(remaining, scratch.size)
                                    file.readFully(scratch, 0, n)
                                    out.write(scratch, 0, n)
                                    remaining -= n
                                }
                                if (transplant) while ((out.filePointer - head.capacity()) % 32 != 0L) out.write(0)
                                entry.samples
                            } else {
                                val src = donor.rows[index]
                                input.seek(src.offset.toLong())
                                val packets = ByteArray(donor.stop(index) - src.offset)
                                input.readFully(packets)
                                VoiceCodec.ogg(packets, src.samples, ogg, src.rate, src.channels, requireNotNull(src.setup))
                                decode(ogg, wav)
                                val pcm = VoiceCodec.mono(wav, src.samples, src.rate, src.channels)
                                wav.delete()
                                out.write(VoiceCodec.encode(pcm))
                                while ((out.filePointer - head.capacity()) % 32 != 0L) out.write(0)
                                pcm.size
                            }
                            val flags = if (transplant) donor.rows[requireNotNull(index)].flags else row.flags
                            head.putLong(offsets[i], flags or ((relative / 32) shl 7) or (frames.toLong() shl 34))
                        }
                        require(out.length() <= LIMIT)
                        val end = out.length().toInt()
                        head.putInt(4, end - 8)
                        head.putInt(base.snd + 4, end - base.snd - 8)
                        head.putInt(base.fsb + 20, end - head.capacity())
                        head.putInt(base.index.sizesAt, end - base.fsb)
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
