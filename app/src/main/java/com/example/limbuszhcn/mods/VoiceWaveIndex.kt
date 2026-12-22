package com.example.limbuszhcn.mods

import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.util.UUID

/** A desktop FEV can split one mobile sample table into multiple FSB streams.
 * WAV records bind a persistent sample GUID to (stream, slot), even without an FSB name table.
 * Read only the bounded project header. Never search arbitrary audio for a marker. */
internal class VoiceWaveIndex private constructor(
    val bank: UUID, val primary: List<UUID>, val waves: Set<UUID>, val sizesAt: Int
) {
    companion object {
        private fun tag(s: String) = ByteBuffer.wrap(s.toByteArray(Charsets.US_ASCII)).order(LITTLE_ENDIAN).int
        private val list = tag("LIST")
        private val project = tag("PROJ")
        private val bankId = tag("BNKI")
        private val samples = tag("WAVS")
        private val sample = tag("WAV ")
        private val map = tag("SNDH")

        fun read(header: ByteBuffer, snd: Int, fsb: Int, count: Int): VoiceWaveIndex {
            val bytes = header.duplicate().order(LITTLE_ENDIAN)
            require(snd in 12..bytes.limit() && count in 1..32768)
            var remaining = 65536
            fun chunks(start: Int, end: Int, visit: (Int, Int, Int) -> Unit) {
                var p = start
                while (p < end) {
                    require(--remaining >= 0 && p <= end - 8)
                    val size = bytes.getInt(p + 4)
                    require(size in 0..end - p - 8)
                    visit(bytes.getInt(p), p + 8, size)
                    p += size + 8 + (size and 1)
                }
                require(p == end)
            }
            fun guid(p: Int) = UUID(bytes.getLong(p), bytes.getLong(p + 8)).also {
                require(it.mostSignificantBits != 0L || it.leastSignificantBits != 0L)
            }
            var bank: UUID? = null
            var sizes = -1
            var streams = 0
            val primary = arrayOfNulls<UUID>(count)
            val waves = hashSetOf<UUID>()
            val occupied = hashSetOf<Long>()
            var maxStream = 0
            chunks(12, snd) { kind, at, length ->
                if (kind == list && length >= 4 && bytes.getInt(at) == project) {
                    chunks(at + 4, at + length) { section, pos, n ->
                        when (section) {
                            bankId -> {
                                require(n >= 16 && bank == null)
                                bank = guid(pos)
                            }
                            list -> if (n >= 4 && bytes.getInt(pos) == samples) {
                                chunks(pos + 4, pos + n) { record, offset, size ->
                                    if (record == sample) {
                                        require(size == 30 && bytes.getShort(offset + 16).toInt() == 12)
                                        val id = guid(offset)
                                        val stream = bytes.getInt(offset + 18)
                                        val slot = bytes.getInt(offset + 22)
                                        require(stream in 0..15 && slot in 0..32767)
                                        require(waves.add(id) && occupied.add((stream.toLong() shl 32) or slot.toLong()))
                                        maxStream = maxOf(maxStream, stream)
                                        if (stream == 0) {
                                            require(slot < count)
                                            primary[slot] = id
                                        }
                                    }
                                }
                            }
                            map -> {
                                require(sizes < 0 && n in 12..132 && n % 8 == 4)
                                streams = (n - 4) / 8
                                require(bytes.getInt(pos + 4) == fsb)
                                sizes = pos + 8
                            }
                        }
                    }
                }
            }
            require(sizes >= 0 && maxStream < streams)
            return VoiceWaveIndex(requireNotNull(bank), primary.map { requireNotNull(it) }, waves, sizes)
        }
    }
}
