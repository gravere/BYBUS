package com.example.limbuszhcn.container

/** Recognizes the game's explicit status link form; this never parses arbitrary TMP markup. */
internal object SkillRichKeywordEvidence {
    private val linkedStatus = Regex(
        """<sprite name="([A-Za-z][A-Za-z0-9_]{0,127})"><color=#[0-9A-Fa-f]{6}><u><link="([A-Za-z][A-Za-z0-9_]{0,127})">[^<>\[\]\r\n]{1,120}(?:</color>(?:</color>)?</link></u>|</link></u></color>)"""
    )

    fun normalize(source: String): String = linkedStatus.replace(source) { match ->
        // The sprite and clickable detail must establish the same canonical ID.
        if (match.groupValues[1] == match.groupValues[2]) "[${match.groupValues[1]}]" else match.value
    }
}
