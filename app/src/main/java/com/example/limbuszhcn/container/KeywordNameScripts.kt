package com.example.limbuszhcn.container

/** Android uses ICU for Pattern, not the host JVM regex engine. Java's IsHan /
 * IsHangul property aliases can fail while initializing an entire linker class.
 * Read the Unicode script directly (available before our API 26 minimum), without
 * a regex alias or BMP-only range. Iterate code points so extension-B Han counts
 * as one character, just like a Unicode regex character-class quantifier. */
internal object KeywordNameScripts {
    fun singleHanOrHangul(value: String): Boolean = value.isNotEmpty() &&
        value.codePointCount(0, value.length) == 1 && hanOrHangul(value.codePointAt(0))

    private fun hanOrHangul(codePoint: Int): Boolean = when (Character.UnicodeScript.of(codePoint)) {
        Character.UnicodeScript.HAN, Character.UnicodeScript.HANGUL -> true
        else -> false
    }

    /** Exact old Asian quoted-name alphabet and {2,60} length; not all CJK
     * blocks, all letters, script extensions, or arbitrary angle-bracket text. */
    fun quotedAsianName(value: String): Boolean {
        var offset = 0
        var count = 0
        while (offset < value.length) {
            val codePoint = value.codePointAt(offset)
            if (++count > 60) return false
            if (codePoint != ' '.code && codePoint != '·'.code && when (Character.UnicodeScript.of(codePoint)) {
                    Character.UnicodeScript.HAN, Character.UnicodeScript.HANGUL,
                    Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> false
                    else -> true
                }) return false
            offset += Character.charCount(codePoint)
        }
        return count >= 2
    }
}
