package com.example.limbuszhcn.mods

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.charset.CodingErrorAction
import java.text.Normalizer
import java.util.Locale
import java.util.zip.CRC32

/** Structural allowlist only; compressed data is not interpreted here. */
internal object Rar5Index {
    private val signature = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1a, 7, 1, 0)
    private const val HEADER_LIMIT = 64 * 1024
    private const val QO_LIMIT = 1024L * 1024
    private const val MAX_DICTIONARY_EXPONENT = 9 // 128 KiB << 9 = 64 MiB
    private val windowsDevice = Regex("(?i)(CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³])")

    data class Limits(val inputBytes: Long, val fileBytes: Long, val expandedBytes: Long, val records: Int)
    data class Member(val name: String, val directory: Boolean, val size: Long, val crc32: Long?)
    data class Index(val members: List<Member>, val expandedBytes: Long)

    internal fun isRar5(magic: ByteArray) = magic.contentEquals(signature)

    fun scan(channel: FileChannel, limits: Limits): Index {
        val length = channel.size()
        checkFormat(length in 8L..limits.inputBytes && isRar5(channel.readExactly(0, 8)))
        var cursor = 8L
        var records = 0
        var files = 0
        var expectedQuickOpen = 0L
        var seenQuickOpen = false
        var expanded = 0L
        val members = mutableListOf<Member>()
        val tree = MemberTree(limits.records)
        while (cursor < length) {
            checkFormat(++records <= limits.records)
            val start = cursor
            val prefix = Bytes(channel.readExactly(cursor, minOf(7L, length - cursor).toInt()))
            val expectedCrc = prefix.u32()
            val headerSize = prefix.vint(3)
            checkFormat(headerSize in 1..HEADER_LIMIT.toLong())
            val sizeBytes = prefix.pos - 4
            val bodyStart = cursor + prefix.pos
            checkFormat(headerSize <= length - bodyStart)
            val raw = channel.readExactly(bodyStart, headerSize.toInt())
            val crc = CRC32().apply { update(prefix.data, 4, sizeBytes); update(raw) }.value
            checkFormat(crc == expectedCrc)
            val header = Bytes(raw)
            val type = header.vint()
            val flags = header.vint()
            checkFormat(flags and 7 == flags) // no split, children, or preserve flags
            val extraSize = if (flags and 1 != 0L) header.vint() else 0
            val packed = if (flags and 2 != 0L) header.vint() else 0
            checkFormat(extraSize <= header.remaining.toLong())
            if (flags and 1 != 0L) checkFormat(extraSize > 0L)
            val extraStart = raw.size - extraSize.toInt()
            val extras = Bytes(raw, extraStart)
            header.end = extraStart
            val dataStart = bodyStart + raw.size
            checkFormat(packed <= length - dataStart)
            cursor = dataStart + packed
            checkFormat((records == 1) == (type == 1L))
            when (type) {
                1L -> {
                    checkFormat(flags and 2 == 0L && header.vint() and 0x10.inv().toLong() == 0L)
                    header.done()
                    if (extras.remaining > 0) {
                        val record = extras.subrecord()
                        checkFormat(record.vint() == 1L) // locator only; never read cached header bytes
                        val locationFlags = record.vint()
                        checkFormat(locationFlags in 0L..1L)
                        if (locationFlags == 1L) {
                            val offset = record.vint()
                            checkFormat(offset <= length - start)
                            if (offset > 0) expectedQuickOpen = start + offset
                        }
                        record.done()
                        extras.done()
                    }
                }
                2L, 3L -> {
                    checkFormat(!seenQuickOpen)
                    val fileFlags = header.vint()
                    checkFormat(fileFlags and 7 == fileFlags) // must know the unpacked size
                    val directory = fileFlags and 1 != 0L
                    val size = header.vint()
                    val attributes = header.vint()
                    if (fileFlags and 2 != 0L) header.u32() // do not restore archive metadata
                    val dataCrc = if (fileFlags and 4 != 0L) header.u32() else null
                    val compression = header.vint()
                    val os = header.vint()
                    checkFormat(os in 0L..1L)
                    val nameSize = header.vint()
                    checkFormat(nameSize in 1..1024)
                    val name = decodeUtf8(header.take(nameSize.toInt()))
                    header.done()

                    val method = (compression shr 7) and 7
                    val exponent = (compression shr 10) and 31
                    checkFormat(compression ushr 15 == 0L && compression and 63 == 0L &&
                        compression and 64 == 0L && method <= 5 && exponent <= MAX_DICTIONARY_EXPONENT)
                    if (type == 3L) {
                        // An ordinary stored quick-open index is inert; libarchive skips this service block.
                        checkFormat(flags == 6L && name == "QO" && !directory && fileFlags == 0L &&
                            attributes == 0L && compression == 0L && packed == size &&
                            size in 1..QO_LIMIT && files > 0 && (expectedQuickOpen == 0L || start == expectedQuickOpen))
                        seenQuickOpen = true
                        continue
                    }
                    checkFormat(flags and 4 == 0L)
                    validateAttributes(os, attributes, directory)
                    val hasHash = validateFileExtras(extras)
                    validatePath(name)
                    tree.add(name, directory)
                    if (directory) {
                        checkFormat(size == 0L && packed == 0L && method == 0L)
                    } else {
                        checkFormat(size <= limits.fileBytes && size <= limits.expandedBytes - expanded)
                        checkFormat(if (method == 0L) size == packed else size > 0L && packed > 0L)
                        checkFormat(size == 0L || dataCrc != null || hasHash)
                        expanded += size
                        files++
                    }
                    members += Member(name, directory, size, dataCrc)
                }
                5L -> {
                    checkFormat(flags and 3 == 0L && header.vint() == 0L && cursor == length && files > 0 &&
                        (expectedQuickOpen == 0L || seenQuickOpen))
                    header.done()
                    return Index(members, expanded)
                }
                else -> checkFormat(false) // includes archive encryption; never enter the native decoder
            }
        }
        throw IllegalArgumentException("RAR5 缺少完整结束标记。请重新下载完整原档，或使用作者提供的 ZIP 或 7z 版。直接改后缀无效。")
    }

    private fun validateAttributes(os: Long, attributes: Long, directory: Boolean) {
        if (os == 0L) {
            // DOS/Windows file flags. Never accept device, reparse or alternate objects.
            val ordinary = 0x3bb7L
            checkFormat(attributes and ordinary == attributes && (attributes and 16 != 0L) == directory)
        } else {
            checkFormat(attributes <= 0xffffL)
            checkFormat(attributes and 0xf000L == if (directory) 0x4000L else 0x8000L)
        }
    }

    private fun validateFileExtras(extras: Bytes): Boolean {
        var hash = false
        var time = false
        while (extras.remaining > 0) {
            val record = extras.subrecord()
            when (record.vint()) {
                2L -> {
                    checkFormat(!hash && record.vint() == 0L)
                    record.skip(32)
                    hash = true
                }
                3L -> {
                    checkFormat(!time)
                    val flags = record.vint()
                    checkFormat(flags in 0L..31L && (flags and 16 == 0L || flags and 1 != 0L))
                    val count = java.lang.Long.bitCount(flags and 14)
                    val unix = flags and 1 != 0L
                    record.skip(count * if (unix) 4 else 8)
                    if (unix && flags and 16 != 0L) repeat(count) {
                        checkFormat(record.u32() < 1_000_000_000)
                    }
                    time = true
                }
                else -> checkFormat(false) // encryption, redirection, ACL/owner, version, stream, unknown
            }
            record.done()
        }
        return hash
    }

    private fun validatePath(name: String) {
        checkFormat(name.isNotEmpty() && name.none {
            it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() ||
                it in "\uFFFE\uFFFF\\:*?\"<>|"
        })
        val parts = name.split('/')
        checkFormat(parts.size <= 64 && parts.all {
            it.isNotBlank() && !it.endsWith('.') && !it.endsWith(' ') &&
                it.toByteArray(Charsets.UTF_8).size <= 255 &&
                !windowsDevice.matches(it.substringBefore('.').trimEnd(' '))
        })
    }

    internal fun decodeUtf8(bytes: ByteArray): String = try {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: java.nio.charset.CharacterCodingException) {
        throw IllegalArgumentException("RAR5 路径不是有效的 UTF-8")
    }

    private class MemberTree(private val limit: Int) {
        private class Node(val spelling: String) {
            var directory: Boolean? = null
            val children = hashMapOf<String, Node>()
        }
        private val root = Node("")
        private var nodes = 0

        fun add(path: String, directory: Boolean) {
            var node = root
            for (part in path.split('/')) {
                checkFormat(node.directory != false)
                val key = Normalizer.normalize(part, Normalizer.Form.NFC).lowercase(Locale.ROOT)
                node = node.children.getOrPut(key) {
                    checkFormat(++nodes <= (limit * 2L))
                    Node(part)
                }
                checkFormat(node.spelling == part)
            }
            checkFormat(node.directory == null && (directory || node.children.isEmpty()))
            node.directory = directory
        }
    }

    private class Bytes(val data: ByteArray, var pos: Int = 0, var end: Int = data.size) {
        val remaining get() = end - pos
        fun done() = checkFormat(remaining == 0)
        fun skip(count: Int) { checkFormat(count in 0..remaining); pos += count }
        fun take(count: Int): ByteArray { val start = pos; skip(count); return data.copyOfRange(start, pos) }
        fun u32(): Long {
            val start = pos
            skip(4)
            return ByteBuffer.wrap(data, start, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xffffffffL
        }
        fun vint(maxBytes: Int = 9): Long {
            var value = 0L
            repeat(maxBytes) { index ->
                checkFormat(remaining > 0)
                val next = data[pos++].toInt() and 255
                value = value or ((next and 127).toLong() shl (index * 7))
                if (next < 128) return value
            }
            throw IllegalArgumentException("RAR5 数值超过安全范围")
        }
        fun subrecord(): Bytes {
            val size = vint()
            checkFormat(size in 1..remaining.toLong())
            return Bytes(data, pos, pos + size.toInt()).also { pos += size.toInt() }
        }
    }

    private fun FileChannel.readExactly(offset: Long, n: Int): ByteArray {
        val buffer = ByteBuffer.allocate(n)
        while (buffer.hasRemaining()) checkFormat(read(buffer, offset + buffer.position()) > 0)
        return buffer.array()
    }

    private fun checkFormat(ok: Boolean) = require(ok) { "RAR5 损坏、超出导入上限或含不支持的附加记录" }
}
