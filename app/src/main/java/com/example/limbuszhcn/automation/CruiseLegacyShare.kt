package com.example.limbuszhcn.automation

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.Inflater

/** Reads complete RFC 1952 members. GZIPInputStream accepts trailing non-members as EOF
 * on some runtimes, which is wrong for an independently copied/pasted BYBUS1 token. */
internal object CruiseLegacyShare {
    fun inflate(input: ByteArray, limit: Int): ByteArray {
        require(input.isNotEmpty())
        val result = ByteArrayOutputStream()
        val scratch = ByteArray(8192)
        var pos = 0
        fun need(n: Int) { require(n >= 0 && pos <= input.size - n) }
        fun u8(): Int { need(1); return input[pos++].toInt() and 255 }
        fun u16(): Int = u8() or (u8() shl 8)
        fun u32(): Long = u16().toLong() or (u16().toLong() shl 16)
        fun zeroTerminated() { while (u8() != 0) { /* bounded by input */ } }

        while (pos < input.size) {
            val header = pos
            require(u8() == 0x1f && u8() == 0x8b && u8() == 8)
            val flags = u8()
            require(flags and 0xe0 == 0)
            need(6); pos += 6 // MTIME, XFL, OS
            if (flags and 4 != 0) { val n = u16(); need(n); pos += n }
            if (flags and 8 != 0) zeroTerminated()
            if (flags and 16 != 0) zeroTerminated()
            if (flags and 2 != 0) {
                val checksum = CRC32().apply { update(input, header, pos - header) }.value
                require(u16() == (checksum and 0xffffL).toInt())
            }

            val memberStart = result.size()
            val checksum = CRC32()
            val inf = Inflater(true)
            try {
                inf.setInput(input, pos, input.size - pos)
                while (!inf.finished()) {
                    val n = inf.inflate(scratch)
                    require(n > 0 || inf.finished())
                    require(n <= limit - result.size())
                    checksum.update(scratch, 0, n)
                    result.write(scratch, 0, n)
                }
                pos = input.size - inf.remaining
            } finally { inf.end() }
            require(u32() == checksum.value)
            require(u32() == (result.size() - memberStart).toLong())
        }
        return result.toByteArray()
    }
}
