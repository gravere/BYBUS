package com.example.limbuszhcn.automation

import java.util.Base64

/** Compact offline spelling. A digit uses 14 bits and one permanently assigned BMP
 * unified-ideograph code point (U+4E00..8DFF). No surrogate, whitespace, combining or control
 * characters. NFC/NFD/NFKC/NFKD preserve every digit. Traditional/simplified conversion does
 * not. Do not convert the text between simplified and traditional characters. */
internal object CruiseShortArmor {
    private const val FIRST = 0x4e00
    private const val MASK = 0x3fff
    private const val HEAD = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdef"
    private val families = listOf(
        "BYBUS-S1:" to listOf("BYBUS3:", "BYBUS4:", "BYBUS5:"),
        "BYBUS-ES1:" to listOf("BYBUS-E1:", "BYBUS-E2:", "BYBUS-E3:"),
        "BYBUS-PS1:" to listOf("BYBUS-P1:", "BYBUS-P2:", "BYBUS-P3:"))
    fun compact(ascii: String): String {
        val family = families.firstOrNull { (_, versions) -> versions.any(ascii::startsWith) } ?: return ascii
        val version = family.second.indexOfFirst(ascii::startsWith)
        val bytes = Base64.getDecoder().decode(ascii.substring(family.second[version].length))
        val pad = (14 - bytes.size * 8 % 14) % 14
        val chars = (bytes.size * 8 + 13) / 14
        val length = family.first.length + 1 + chars
        // This option is for character-limited chats, not a byte-saving codec.
        // Count the entire token. Small one-rule/theme exports often benefit too.
        // The full import additionally limits UTF-8 FILE size, not just clipboard characters.
        if (bytes.isEmpty() || length >= ascii.length || family.first.length + 1 + 3L * chars > AalcImport.MAX_BYTES) return ascii
        return buildString(length) {
            append(family.first); append(HEAD[14 * version + pad])
            var acc = 0; var bits = 0
            for (b in bytes) {
                acc = (acc shl 8) or (b.toInt() and 255); bits += 8
                if (bits >= 14) { bits -= 14; append((FIRST + ((acc ushr bits) and MASK)).toChar()) }
            }
            if (bits > 0) append((FIRST + ((acc shl (14 - bits)) and MASK)).toChar())
        }
    }
    fun restoreIfCompact(pasted: String): String {
        val family = families.firstOrNull { pasted.startsWith(it.first) } ?: return pasted
        val body = pasted.substring(family.first.length).filterNot {
            it.isWhitespace() || it == '\u200B' || it == '\uFEFF'
        }
        require(body.length >= 2)
        val mark = HEAD.indexOf(body[0]); require(mark >= 0)
        val pad = mark % 14
        val prefix = family.second[mark / 14]
        val total = (body.length - 1) * 14 - pad
        require(total > 0 && total % 8 == 0)
        val size = total / 8
        require(prefix.length + (size * 4 + 2) / 3 <= AalcImport.MAX_BYTES)
        val bytes = ByteArray(size)
        var acc = 0; var bits = 0; var at = 0
        for (i in 1 until body.length) {
            val digit = body[i].code - FIRST; require(digit in 0..MASK)
            acc = (acc shl 14) or digit; bits += 14
            while (bits >= 8 && at < size) { bits -= 8; bytes[at++] = (acc ushr bits).toByte() }
        }
        require(at == size && bits == pad && (acc and ((1 shl bits)-1)) == 0)
        return prefix + Base64.getEncoder().withoutPadding().encodeToString(bytes)
    }
}