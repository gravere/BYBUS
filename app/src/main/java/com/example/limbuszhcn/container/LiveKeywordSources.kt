package com.example.limbuszhcn.container

/** Bounded, read-only source evidence for one resource being merged. No network,
 * rewriting of originals, or scan of the complete game tree at startup. */
internal class LiveKeywordSources(
    private val readOriginal: (String) -> String?,
    private val readReleased: (String) -> String?,
    glossaryKeys: List<String> = listOf("jp/JP_BattleKeywords.json", "jp/JP_Bufs.json"),
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    private val glossaryKeys = glossaryKeys.filter { SourceKeywordLinks.isGlossaryTable(sourceTableName(it)) }.distinct().sorted()
    private val glossaryRows = mutableMapOf<String, List<TranslationIndexRecord>>()
    private val missingSources = mutableSetOf<String>()
    private var glossaryLoaded = false
    private var lastGlossaryRead = Long.MIN_VALUE
    private var glossary: List<TranslationIndexRecord> = emptyList()
    var status: String = "not_status_table"
        private set

    fun keywords(releasedKey: String, locale: String, original: String, released: String): LegacyKeywordMarkup? {
        status = "not_status_table"
        if (locale !in SOURCE_TEXT_LOCALES) return null
        val table = releasedKey.substringAfterLast('/').removePrefix("JP_")
        if (table != "Skills.json" && !table.startsWith("Skills_") && !table.startsWith("EGOgift") &&
            !KeywordModelScope.isPassiveTable(table)) return null
        val path = localized(releasedKey, locale)
        status = "source_body_unavailable_or_changed"
        // Never lend cached metadata to an unrelated/updated streaming body.
        if (readOriginal(path) != original) return null
        val current = TranslationJsonPairer.pair("Localize/$path", original, released).records
        status = "no_typed_status_fields"
        if (current.none { KeywordModelScope.isPairedStatusField(it.stableId, it.field) }) return null
        status = "glossary_unavailable"
        // A release is immutable for this loader. Read its explicit glossary
        // partitions once, retain parsed names only, and retry only originals
        // absent during the initial download. Never rescan the game directory.
        val now = nowMillis()
        if (!glossaryLoaded || missingSources.isNotEmpty() && now - lastGlossaryRead >= 10_000L) {
            require(glossaryKeys.size <= 512)
            for (key in glossaryKeys) {
                val wanted = SOURCE_TEXT_LOCALES.map { localized(key, it) }
                    .filter { !glossaryLoaded || it in missingSources }
                if (wanted.isEmpty()) continue
                val translated = readReleased(key) ?: continue
                for (path in wanted) {
                    val source = readOriginal(path)
                    if (source == null) { missingSources += path; continue }
                    glossaryRows[path] = TranslationJsonPairer.pair("Localize/$path", source, translated)
                        .records.filter { it.field == "name" }
                    missingSources -= path
                }
            }
            glossary = glossaryRows.values.flatten()
            require(glossary.size <= 100_000)
            glossaryLoaded = true
            lastGlossaryRead = now
        }
        if (glossary.isEmpty()) return null
        val rows = current.toMutableList()
        for (language in SOURCE_TEXT_LOCALES.filter { it != locale }) {
            val sibling = localized(releasedKey, language)
            val source = readOriginal(sibling) ?: continue
            rows += TranslationJsonPairer.pair("Localize/$sibling", source, released).records
        }
        return LegacyKeywordMarkup(glossary + rows).also { status = "verified_current_sources" }
    }

    companion object {
        fun localized(key: String, locale: String): String =
            locale + "/" + key.removePrefix("jp/").substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" } +
                locale.uppercase(java.util.Locale.ROOT) + "_" + key.substringAfterLast('/').removePrefix("JP_")
    }
}
