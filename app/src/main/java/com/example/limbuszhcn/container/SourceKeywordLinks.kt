package com.example.limbuszhcn.container

/** Resolve links from the game's glossary and the exact typed source leaf, not
 * from a Chinese phrase shared by unrelated skills. Some original locales use
 * plain glossary names where another locale retains the canonical [id]. */
internal class SourceKeywordLinks(
    records: List<TranslationIndexRecord>,
    relevant: (String) -> Boolean = { true }
) {
    private val token = Regex("\\[([A-Za-z][A-Za-z0-9_]*)]")
    private val opaque = Regex("<noparse>.*?</noparse>|<[^>]*>|\\[[^]\\r\\n]*]", RegexOption.DOT_MATCHES_ALL)
    private val noParse = Regex("<noparse>.*?</noparse>", RegexOption.DOT_MATCHES_ALL)
    private class NameTrie(names: Set<String>) {
        private class Node { val children = HashMap<Char, Node>(); var word: String? = null }
        private val root = Node()
        init { for (name in names) { var node = root; for (c in name) node = node.children.getOrPut(c) { Node() }; node.word = name } }
        fun matches(text: String): List<Pair<IntRange, String>> {
            val result = mutableListOf<Pair<IntRange, String>>()
            var start = 0
            while (start < text.length) {
                var node = root; var end = start; var word: String? = null
                while (end < text.length) { node = node.children[text[end]] ?: break; end++; node.word?.let { word = it } }
                if (word == null) start++ else {
                    result += (start until start + word!!.length) to word!!
                    start += word!!.length
                }
            }
            return result
        }
    }
    private data class Lexicon(val names: Map<String, List<String>>, val matcher: NameTrie)
    private val lexicons: Map<String, Lexicon>
    private val authorities: Map<String, Set<String>>
    private val corroborated: Map<String, Set<String>>
    private val uniqueTranslatedNames: Map<String, List<String>>
    private val statusIds: Set<String>
    private val knownIds: Set<String>
    private val pairedRows: Set<TranslationIndexRecord>
    data class Evidence(val source: String, val direct: Boolean, val directIds: Set<String>)

    init {
        val glossary = records.filter { it.field == "name" &&
            (it.stableId?.startsWith("@buf:") == true || it.stableId?.startsWith("@battle-keyword:") == true) }
        val known = glossary.mapTo(hashSetOf()) { it.stableId!!.substringAfter(':') }
        knownIds = known
        val translatedOwners = glossary.groupBy({ it.translation.trim() }, { it.stableId!!.substringAfter(':') })
        uniqueTranslatedNames = translatedOwners.filter { (name, owners) -> name.codePointCount(0, name.length) >= 2 && owners.distinct().size == 1 }
            .entries.groupBy({ it.value.first() }, { it.key })
        val scoped = records.filter { KeywordModelScope.isPairedStatusField(it.stableId, it.field) }
        pairedRows = scoped.toSet()
        statusIds = glossary.filter { it.stableId!!.startsWith("@buf:") }
            .mapTo(hashSetOf()) { it.stableId!!.substringAfter(':') }
        lexicons = glossary.groupBy { locale(it.path) }
            .mapNotNull { (language, rows) ->
                // A released-only catalogue is not original evidence. Within a
                // genuinely paired glossary, identical JP/CN names still carry
                // IDs (e.g. 破裂); dropping them loses those links in Japanese.
                if (language == null || rows.none { it.source != it.translation }) return@mapNotNull null
                val names = rows.filter { it.source.length in 1..100 && it.source.none { c -> c in "<>[]\r\n" } }
                    .groupBy({ it.source.trim() }, { it.stableId!!.substringAfter(':') })
                    .mapValues { it.value.distinct() }.filterKeys { it.isNotEmpty() }
                if (names.isEmpty()) null else language to Lexicon(names, NameTrie(names.keys))
            }.toMap()
        val scopedRows = scoped.groupBy(::key)
        authorities = scopedRows.mapNotNull { (scope, rows) ->
                // One source leaf per locale; conflicting records or translated
                // generations must never lend each other a status identity.
                if (scope == null || !relevant(rows.first().translation) || rows.any { it.translation != rows.first().translation } ||
                    rows.groupBy { locale(it.path) }.any { (language, same) ->
                        language == null || same.map { it.source }.distinct().size != 1
                    }) return@mapNotNull null
                scope to rows.flatMap { row ->
                    token.findAll(SkillRichKeywordEvidence.normalize(row.source.replace(noParse, "")))
                        .map { it.groupValues[1] }.filter { it in known }.toList()
                }.toSet()
            }.toMap()
        corroborated = scopedRows.filterKeys { it in authorities }.mapNotNull { (scope, rows) ->
            if (scope == null) return@mapNotNull null
            val byId = mutableMapOf<String, MutableSet<String>>()
            for (row in rows) {
                val language = locale(row.path) ?: continue
                val normalized = SkillRichKeywordEvidence.normalize(row.source.replace(noParse, ""))
                val ids = token.findAll(normalized).map { it.groupValues[1] }.filter { it in known }.toMutableSet()
                val lexicon = lexicons[language]
                if (lexicon != null) {
                    val blocked = opaque.findAll(normalized).map { it.range }.toList()
                    for ((range, name) in lexicon.matcher.matches(normalized)) {
                        if (name.codePointCount(0, name.length) < 2 || blocked.any { it.first <= range.last && it.last >= range.first } ||
                            !wholeName(normalized, range, name)) continue
                        val options = lexicon.names.getValue(name)
                        val id = options.singleOrNull() ?: options.filter { it in statusIds }.singleOrNull() ?: continue
                        ids += id
                    }
                }
                for (id in ids) byId.getOrPut(id) { mutableSetOf() } += language
            }
            scope to byId.filterValues { it.size >= 2 }.keys
        }.toMap()
    }

    fun canonicalSource(row: TranslationIndexRecord): String? = evidence(row)?.source

    fun evidence(row: TranslationIndexRecord): Evidence? {
        if (!KeywordModelScope.isPairedStatusField(row.stableId, row.field) ||
            row.source == row.translation || row.source.length > 4096 || row !in pairedRows) return null
        val lexicon = lexicons[locale(row.path)] ?: return null
        val scope = key(row) ?: return null
        val authority = authorities[scope] ?: return null
        val source = SkillRichKeywordEvidence.normalize(row.source)
        val currentIds = token.findAll(source.replace(noParse, "")).map { it.groupValues[1] }.toSet()
        val directIds = currentIds.toMutableSet()
        val blocked = opaque.findAll(source).map { it.range }.toList()
        var direct = true
        val edits = lexicon.matcher.matches(source).mapNotNull { (range, alias) ->
            if (blocked.any { it.first <= range.last && it.last >= range.first }) return@mapNotNull null
            // English terms must be whole words. CJK names can be followed by
            // a quantity or grammatical particle in the original resource.
            if (!wholeName(source, range, alias)) return@mapNotNull null
            val options = lexicon.names.getValue(alias)
            val explicit = options.filter { it in authority }
            if (explicit.size > 1) return@mapNotNull null
            val id = options.singleOrNull() ?: explicit.singleOrNull()
                ?: options.filter { it in statusIds }.singleOrNull() ?: return@mapNotNull null
            // One-character Asian names also occur as ordinary grammar. Require
            // both an exact sibling ID and a following quantity; never match the
            // character inside another word (e.g. Korean 못 in 못하다).
            val single = alias.codePointCount(0, alias.length) == 1
            if (single && (!KeywordNameScripts.singleHanOrHangul(alias) || id !in authority ||
                    !quantityAfterName.containsMatchIn(source.substring(range.last + 1)))) return@mapNotNull null
            // Ambiguous names corroborated by another locale still require the
            // conservative amount/trigger checks. Unique current-source names
            // and authored IDs prove link identity without interpreting prose.
            val borrowed = options.size > 1 && options.filter { it in statusIds }.size != 1 &&
                options.filter { it in currentIds }.singleOrNull() != id || single && id !in currentIds
            if (borrowed) direct = false else directIds += id
            range to id
        }
        val out = StringBuilder(source)
        for ((range, id) in edits.asReversed()) out.replace(range.first, range.last + 1, "[$id]")
        val resolved = token.findAll(out).map { it.groupValues[1] }.filter { it in knownIds }.toSet()
        val consensus = corroborated[scope].orEmpty()
        // A locale can retain an obsolete spelling absent from its own glossary.
        // Two independently resolved original locales of this exact field may
        // supply metadata, provided the current locale has no dissenting ID.
        // It remains borrowed evidence: amount and trigger checks still apply.
        if (currentIds.all { it in knownIds } && resolved.all { it in consensus }) {
            for (id in consensus - resolved) {
                val marked = uniqueTranslatedNames[id].orEmpty().any { name ->
                    var at = row.translation.indexOf(name)
                    while (at >= 0) {
                        if (row.translation.getOrNull(at+name.length)?.let { it in " \t\r\n\u00a0" } == true)
                            return@any true
                        at = row.translation.indexOf(name,at+1)
                    }
                    false
                }
                if (marked) { out.append(" [").append(id).append(']'); direct = false }
            }
        }
        if (!token.containsMatchIn(out)) return null
        return Evidence(out.toString(), direct, directIds)
    }

    companion object {
        fun isGlossaryTable(name: String): Boolean = glossaryTable.matches(name)
        private val glossaryTable = Regex("(?:Bufs|BattleKeywords)(?:[-_][A-Za-z0-9_-]+)?\\.json")
        private val quantityAfterName = Regex("^(?:[은는이가을를의]|が|を|は|の)?\\s*(?:[0-9]+|\\{[0-9]+\\})")
        private fun Char.isAsciiLetter() = this in 'a'..'z' || this in 'A'..'Z' || this == '_'
        private fun wholeName(source: String, range: IntRange, name: String): Boolean {
            val before = source.getOrNull(range.first - 1)
            // A glossary noun embedded in a longer Asian compound is not an
            // independent status: e.g. a generic damage term after 色欲属性.
            // Japanese particles remain valid boundaries. Explicit [IDs] are
            // inventoried separately and are unaffected by this name guard.
            val beforeScript = if (range.first == 0) null else Character.UnicodeScript.of(source.codePointBefore(range.first))
            // 分 is also the Japanese amount suffix (e.g. 表面分破裂).
            if (before != null && before != '分' && !name.first().isAsciiLetter() &&
                (beforeScript == Character.UnicodeScript.HAN || beforeScript == Character.UnicodeScript.HANGUL)) return false
            return !(name.first().isAsciiLetter() && before?.isAsciiLetter() == true ||
                name.last().isAsciiLetter() && source.getOrNull(range.last + 1)?.isAsciiLetter() == true)
        }
        private val localePath = Regex("(?:^|/)Localize/(en|jp|kr)/(.+)")
        fun locale(path: String): String? = localePath.find(path)?.groupValues?.get(1)
        private fun key(row: TranslationIndexRecord): String? {
            val match = localePath.find(row.path) ?: return null
            val relative = match.groupValues[2]
            val filename = relative.substringAfterLast('/')
            val prefix = match.groupValues[1].uppercase(java.util.Locale.ROOT) + "_"
            if (!filename.startsWith(prefix)) return null
            val table = relative.substringBeforeLast('/', "") + "/" + filename.removePrefix(prefix)
            return "$table\u001f${row.stableId}\u001f${row.field}"
        }
    }
}
