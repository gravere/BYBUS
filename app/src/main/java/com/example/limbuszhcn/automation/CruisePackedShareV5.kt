package com.example.limbuszhcn.automation

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import org.tukaani.xz.FinishableWrapperOutputStream
import org.tukaani.xz.LZMA2InputStream
import org.tukaani.xz.LZMA2Options

/** BYBUS5/E3/P3: 24-bit unsigned expanded length, one raw LZMA2 stream, 32-bit checksum.
 * Raw data is the same ordered JSON token stream or the frozen structured C4/1 variant.
 * Fixed 64KiB history and frozen preset; neither a packet nor an app upgrade picks a dictionary.
 * CRC is for transmission errors, not authentication. Cover framing, stream and plain tokens. */
internal object CruisePackedShareV5 {
    private const val HISTORY = 65536
    private const val OVERHEAD = 7
    fun pack(value: ByteArray): ByteArray {
        require(value.size in 1..AalcImport.MAX_BYTES)
        val out = ByteArrayOutputStream()
        out.write(value.size ushr 16); out.write(value.size ushr 8); out.write(value.size)
        val options = LZMA2Options(4).apply {
            dictSize = HISTORY
            presetDict = CruiseShareDictionaryV4.bytes
        }
        options.getOutputStream(FinishableWrapperOutputStream(out)).use { it.write(value) }
        val framed = out.toByteArray()
        val crc = CRC32().apply { update(framed); update(value) }.value
        for (shift in intArrayOf(24, 16, 8, 0)) out.write((crc ushr shift).toInt())
        return out.toByteArray()
    }

    fun unpack(frame: ByteArray): ByteArray {
        require(frame.size in OVERHEAD + 1..AalcImport.MAX_BYTES)
        fun u(index: Int) = frame[index].toInt() and 255
        val length = (u(0) shl 16) or (u(1) shl 8) or u(2)
        require(length in 1..AalcImport.MAX_BYTES)
        val body = ByteArrayInputStream(frame, 3, frame.size - OVERHEAD)
        val output = ByteArray(length)
        LZMA2InputStream(body, HISTORY, CruiseShareDictionaryV4.bytes).use { input ->
            var at = 0
            while (at < output.size) {
                val count = input.read(output, at, output.size - at)
                require(count > 0)
                at += count
            }
            require(input.read() == -1 && body.available() == 0)
        }
        val end = frame.size - 4
        var expected = 0L
        for (i in end until frame.size) expected = (expected shl 8) or u(i).toLong()
        require(CRC32().apply { update(frame, 0, end); update(output) }.value == expected)
        return output
    }
}