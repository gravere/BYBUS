package com.example.limbuszhcn.automation

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.GZIPInputStream
import java.util.zip.Inflater

/** Versioned BYBUS document; game team codes remain unchanged and never contain task settings. */
internal object CruiseShareCode {
    private const val LEGACY_PREFIX = "BYBUS1:"
    private const val JSON_PREFIX = "BYBUS2:"
    private const val OLD_PREFIX = "BYBUS3:"
    private const val PREFIX = "BYBUS4:"
    private const val OLD_EVENTS_PREFIX = "BYBUS-E1:"
    private const val EVENTS_PREFIX = "BYBUS-E2:"
    private const val OLD_RULES_PREFIX = "BYBUS-P1:"
    private const val RULES_PREFIX = "BYBUS-P2:"

    private const val PACKED_PREFIX = "BYBUS5:"
    private const val PACKED_EVENTS_PREFIX = "BYBUS-E3:"
    private const val PACKED_RULES_PREFIX = "BYBUS-P3:"

    fun encode(document: String) = encodeBinary(document, OLD_PREFIX, PREFIX, PACKED_PREFIX)
    fun encodeRules(document: String) = encodeBinary(document, OLD_RULES_PREFIX, RULES_PREFIX, PACKED_RULES_PREFIX)
    fun encodeEvents(document: String) = encodeBinary(document, OLD_EVENTS_PREFIX, EVENTS_PREFIX, PACKED_EVENTS_PREFIX)
    fun decodeEvents(text: String) = decodePart(text, OLD_EVENTS_PREFIX, EVENTS_PREFIX, PACKED_EVENTS_PREFIX)
    fun decodeRules(text: String) = decodePart(text, OLD_RULES_PREFIX, RULES_PREFIX, PACKED_RULES_PREFIX)

    private fun decodePart(text: String, oldPrefix: String, prefix: String, packedPrefix: String): String {
        val pasted = pastedCode(text)
        val accepted = listOf(packedPrefix, prefix, oldPrefix).firstOrNull { pasted.startsWith(it) }
        require(accepted != null) { "\u8bf7\u6838\u5bf9\u5206\u4eab\u7801\u7c7b\u578b" }
        if (accepted == packedPrefix) return unpackV5(payload(pasted, accepted)).toString(Charsets.UTF_8)
        return decodeBinary(payload(pasted, accepted),
            if (accepted == prefix) CruiseShareDictionaryV4.bytes else CruiseBinaryDictionary.v3, accepted == prefix)
            .toString(Charsets.UTF_8)
    }

    private fun encodeBinary(document: String, oldPrefix: String, prefix: String, packedPrefix: String): String {
        require(document.toByteArray(Charsets.UTF_8).size in 1..AalcImport.MAX_BYTES)
        val bytes = CruiseBinaryShare.encode(document)
        require(bytes.size in 1..AalcImport.MAX_BYTES)
        // The same complete binary document is compressed both ways. No fields/defaults
        // are omitted, no schema is upgraded, and ties retain the older compatible code.
        val old = pack(bytes, oldPrefix, CruiseBinaryDictionary.v3)
        val compact = pack(bytes, prefix, CruiseShareDictionaryV4.bytes)
        var selected = if (compact.length < old.length) compact else old
        // Structured rows retain exact scalar tokens, key order and original row order.
        // An optional representation exceeding the intermediate limit must not prevent
        // an otherwise valid ordinary export. Never use it unless its whole token wins.
        val structured = try { CruiseStructuredShare.encode(bytes) } catch (_: IllegalArgumentException) { null }
        if (structured != null) {
            val candidate = pack(structured, prefix, CruiseShareDictionaryV4.bytes)
            if (candidate.length < selected.length) selected = candidate
        }
        // Same ASCII transport and schema as before. Prefer older interoperable codes on
        // ties. Avoid trying the extra codec for tiny payloads or a header-only transform.
        if (selected.length >= 160) {
            fun offer(input: ByteArray) {
                val c = packedPrefix + Base64.getEncoder().withoutPadding().encodeToString(CruisePackedShareV5.pack(input))
                if (c.length < selected.length) selected = c
            }
            offer(bytes)
            if (structured != null && !(structured.size == bytes.size + 3 &&
                    bytes.indices.all { bytes[it] == structured[it + 3] })) offer(structured)
        }
        return selected.also {
            require(it.length <= AalcImport.MAX_BYTES) { "\u5206\u4eab\u7801\u8fc7\u5927\uff0c\u8bf7\u6539\u7528\u914d\u7f6e\u6587\u4ef6" }
        }
    }

    private fun pack(bytes: ByteArray, prefix: String, dictionary: ByteArray): String {
        val out = ByteArrayOutputStream()
        val compressor = Deflater(Deflater.BEST_COMPRESSION)
        try {
            compressor.setDictionary(dictionary)
            compressor.setInput(bytes)
            compressor.finish()
            val buffer = ByteArray(8192)
            while (!compressor.finished()) {
                val n = compressor.deflate(buffer)
                check(n > 0)
                out.write(buffer, 0, n)
            }
        } finally { compressor.end() }
        return prefix + Base64.getEncoder().withoutPadding().encodeToString(out.toByteArray())
    }

    fun decode(text: String): ByteArray? {
        val pasted = pastedCode(text)
        val prefix = listOf(PACKED_PREFIX, PREFIX, OLD_PREFIX, JSON_PREFIX, LEGACY_PREFIX).firstOrNull { pasted.startsWith(it) }
        if (prefix == null) {
            require(!pasted.startsWith("BYBUS")) { "BYBUS \u5206\u4eab\u7801\u7248\u672c\u4e0d\u652f\u6301" }
            return null
        }
        return try {
            val compressed = payload(pasted, prefix)
            if (prefix == PACKED_PREFIX) return unpackV5(compressed)
            if (prefix == PREFIX) return decodeBinary(compressed, CruiseShareDictionaryV4.bytes, true)
            if (prefix == OLD_PREFIX) return decodeBinary(compressed, CruiseBinaryDictionary.v3, false)
            if (prefix == JSON_PREFIX) return inflate(compressed, CruiseShareDictionary.v2)
            CruiseLegacyShare.inflate(compressed, AalcImport.MAX_BYTES)
        } catch (e: Exception) {
            throw IllegalArgumentException("\u5206\u4eab\u7801\u4e0d\u5b8c\u6574\u6216\u5df2\u635f\u574f\uff0c\u8bf7\u91cd\u65b0\u590d\u5236\u6216\u5bfc\u5165\u539f\u914d\u7f6e\u6587\u4ef6", e)
        }
    }

    /** Only known wrapping is ignored, identically for full, event and rule codes. */
    private fun pastedCode(text: String): String {
        require(text.length <= AalcImport.MAX_BYTES)
        var pasted = text.trim().removePrefix("\uFEFF").trim()
        if (pasted.startsWith("```")) {
            val lines = pasted.lines()
            if (lines.size >= 3 && lines.first().trim() in setOf("```", "```text", "```plaintext") && lines.last().trim() == "```")
                pasted = lines.drop(1).dropLast(1).joinToString("\n").trim().removePrefix("\uFEFF").trim()
        }
        return CruiseShortArmor.restoreIfCompact(pasted)
    }

    private fun payload(pasted: String, prefix: String): ByteArray {
        // Messaging apps may wrap a code. Never guess a missing byte. The DEFLATE
        // checksum and strict binary parser must pass before import can change a profile.
        val data = pasted.removePrefix(prefix).filterNot { it.isWhitespace() || it == '\u200B' || it == '\uFEFF' }
        return Base64.getDecoder().decode(data)
    }

    /** The UI only emits compact codes. ASCII remains the internal wire and import format. */
    fun forClipboard(ascii: String): String = CruiseShortArmor.compact(ascii).also {
        require(it != ascii) { "无法生成离线码，请改用配置文件" }
    }

    private fun unpackV5(compressed: ByteArray): ByteArray {
        val expanded = try { CruisePackedShareV5.unpack(compressed) } catch (ex: java.io.IOException) {
            throw IllegalArgumentException("分享码数据无效", ex)
        }
        return CruiseBinaryShare.decode(if (CruiseStructuredShare.isEncoded(expanded)) CruiseStructuredShare.decode(expanded) else expanded)
    }

    private fun decodeBinary(compressed: ByteArray, dictionary: ByteArray, structured: Boolean): ByteArray {
        val expanded = inflate(compressed, dictionary)
        val binary = if (structured && CruiseStructuredShare.isEncoded(expanded))
            CruiseStructuredShare.decode(expanded) else expanded
        // Reuse the unchanged strict parser after every reversible layout transform.
        return CruiseBinaryShare.decode(binary)
    }

    private fun inflate(compressed: ByteArray, dictionary: ByteArray): ByteArray {
        val inflater = Inflater()
        try {
            inflater.setInput(compressed)
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var dictionarySet = false
            while (!inflater.finished()) {
                val n = inflater.inflate(buffer)
                require(out.size() + n <= AalcImport.MAX_BYTES)
                if (n > 0) out.write(buffer, 0, n)
                else if (inflater.needsDictionary()) {
                    require(!dictionarySet)
                    inflater.setDictionary(dictionary)
                    dictionarySet = true
                } else require(inflater.finished())
            }
            require(dictionarySet && inflater.remaining == 0 && out.size() > 0)
            return out.toByteArray()
        } finally { inflater.end() }
    }
}
