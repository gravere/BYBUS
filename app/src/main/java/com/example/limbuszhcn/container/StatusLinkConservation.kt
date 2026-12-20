package com.example.limbuszhcn.container

/** Conserves explicit source IDs in an already identity-paired display leaf.
 * Treats translation wording and clickable IDs as different data: missing metadata
 * may be repaired, but only for a proven visible legacy keyword span. */
internal object StatusLinkConservation {
    private val token = Regex("""\[([A-Za-z][A-Za-z0-9_]*)]""")
    private val skill = Regex("""@skill:[0-9]{5,12}/level:[0-9]+(?:/coin:[0-9]+/text:[0-9]+)?""")
    private val passive = Regex("""@passive:[0-9]{1,18}""")
    private val openingStyles = setOf("""<style="highlight">""", """<style="upgradeHighlight">""")
    private val rich = Regex("""<sprite name="([A-Za-z][A-Za-z0-9_]{0,127})"><color=#[0-9A-Fa-f]{6}><u><link="([A-Za-z][A-Za-z0-9_]{0,127})">[^<>\[\]\r\n]{1,120}(?:</color></link></u>|</link></u></color>)""")
    private val bracket = Regex("""\[[^<>\[\]\r\n]{1,160}]""")
    private val noParse = Regex("""<noparse>[^<>]*</noparse>""")
    private val number = Regex("""[0-9]+""")
    private val nextSourceTurn = Regex("""\bnext turn\b|次のターン|다음 턴""", RegexOption.IGNORE_CASE)
    private val nextTargetTurn = Regex("""下(?:一|个)?回合""")
    private val chainHeader = setOf("<For Chain Battles>", "<連続戦闘専用>", "<연속 전투 전용>", "<连续遭遇战专属>")
    private val quotedEnglishName = Regex("""[A-Z][A-Za-z .'’\-]{1,60}""")
    private fun quotedName(value: String): Boolean = quotedEnglishName.matches(value) ||
        KeywordNameScripts.quotedAsianName(value)
    private val implicitFrequency = Regex(
        """(?:每场战斗最多1次|每回合最多1次|1戦闘につき1回|戦闘につき1回|1ターンにつき1回|전투당 1회|턴당 1회)"""
    )
    // Japanese and Korean write "one turn" where Chinese/English use
    // "per turn". This is the denominator of a rate, not an effect amount.
    private val perTurnUnit = Regex("""1ターンにつき|1턴(?:당|마다)""")
    private val angleTag = Regex("<[^>]*>")

    private data class Leaf(val ids: Map<String, Int>, val visible: List<IntRange>)

    /** Fail closed on unrecognized markup or mismatched sprite/link IDs. */
    private fun parse(value: String): Leaf? {
        val ids = mutableMapOf<String, Int>()
        val visible = mutableListOf<IntRange>()
        var start = 0
        var i = 0
        var style = false
        fun flush() { if (start < i) visible.add(start until i) }
        fun add(id: String) { ids[id] = (ids[id] ?: 0) + 1 }
        fun at(regex: Regex) = regex.matchAt(value, i)
        while (i < value.length) {
            when (value[i]) {
                '<' -> {
                    flush()
                    val link = at(rich)
                    if (link != null) {
                        if (link.groupValues[1] != link.groupValues[2]) return null
                        add(link.groupValues[1])
                        i = link.range.last + 1
                    } else {
                        val end = value.indexOf('>', i + 1)
                        if (end < 0 || end - i > 65) return null
                        val tag = value.substring(i, end + 1)
                        when (tag) {
                            in openingStyles -> { if (style) return null; style = true }
                            "</style>" -> { if (!style) return null; style = false }
                            in chainHeader -> if (i != 0 || style) return null
                            else -> {
                                // Some official E.G.O passives put an angle-
                                // quoted skill name in prose. This is opaque
                                // display text, not a TMP tag or link.
                                val prefix = value.substring(0, i).trimEnd()
                                val suffix = value.substring(end + 1).trimStart()
                                if (!(prefix.endsWith("E.G.O Skill") || prefix.endsWith("E.G.O技能") ||
                                        suffix.startsWith("E.G.Oスキル") || suffix.startsWith("E.G.O 스킬")) ||
                                    !quotedName(tag.substring(1, tag.length - 1))) return null
                            }
                        }
                        i = end + 1
                    }
                    start = i
                }
                '[' -> {
                    val b = at(bracket)
                    if (b == null) { i++; continue }
                    flush()
                    token.matchEntire(b.value)?.let { add(it.groupValues[1]) }
                    i = b.range.last + 1
                    start = i
                }
                else -> i++
            }
        }
        if (style) return null
        flush()
        return Leaf(ids, visible)
    }

    fun restore(
        record: TranslationIndexRecord, base: String, names: Map<String, List<String>>,
        owners: Map<String, List<String>>, statusIds: Set<String>, longerSuffixes: (String) -> List<String>,
        sourceGlossaryIds: Set<String> = emptySet(), directSourceIdentity: Boolean = false,
        directSourceIds: Set<String> = emptySet()
    ): String {
        val scope = record.stableId ?: return base
        val inGift = KeywordModelScope.isGiftStatus(scope, record.field)
        val supported = inGift ||
            skill.matches(scope) && (record.field == "desc" || KeywordModelScope.isSkillCoinSummary(scope, record.field)) ||
            passive.matches(scope) && record.field in setOf("desc", "summary")
        if (!supported || record.translation == record.source || record.source.length > 4096 || base.length > 4096 ||
            '[' !in record.source && "<sprite" !in record.source) return base

        // Original markup can contain other non-link style commands. Normalize only
        // the game's verified sprite+link form, then inventory the canonical IDs
        // from the remaining *text*, not markup attributes or noparse sections.
        val sourceMarkup = noParse.replace(record.source, "~")
        val sourceLeaf = parse(sourceMarkup) ?: return base
        val normalized = SkillRichKeywordEvidence.normalize(sourceMarkup)
        val sourceText = normalized.replace(angleTag, " ")
        val sourceCounts = sourceLeaf.ids.filterKeys(names::containsKey)
        if (sourceCounts.isEmpty()) return base
        val parsed = parse(base) ?: return base
        if (parsed.ids.any { (id, _) -> id in names && id !in sourceCounts })
            return base
        // A fresh, typed source leaf with its own glossary identifies the link.
        // Linking a marked translated name does not change amounts or grammar.
        // Keep the older semantic checks for fallback/borrowed evidence, where
        // the current source alone did not establish that identity.
        val weakIdentityMatches = inGift || directSourceIdentity || run {
            val sourceHasRichLink = "<sprite" in sourceMarkup
            if (sourceHasRichLink && record.field == "summary") return@run false
            val sourceHead = token.matchAt(sourceText.trimStart(), 0)?.groupValues?.get(1)
            val targetText = SkillRichKeywordEvidence.normalize(base).replace(angleTag, " ")
            val targetHead = token.matchAt(targetText.trimStart(), 0)?.groupValues?.get(1)
            if (sourceHead?.takeIf { it !in names } != targetHead?.takeIf { it !in names } ||
                nextSourceTurn.containsMatchIn(sourceText) != nextTargetTurn.containsMatchIn(targetText)) return@run false
            fun numbers(s: String) = number.findAll(token.replace(s.replace(implicitFrequency, "").replace(perTurnUnit, ""), " "))
                .map { it.value }.toList()
            val perUnit = sourceHasRichLink && Regex("""for every \[[A-Za-z][A-Za-z0-9_]*]""").containsMatchIn(sourceText) &&
                "每带有1级" in targetText
            val originals = numbers(sourceText)
            val targets = numbers(targetText.let {
                var result = it
                if ("a random status" in sourceText) result = result.replace("某1种随机效果", "某种随机效果")
                if (perUnit) result = result.replace("每带有1级", "每带有")
                result
            })
            // Rich source markup requires order unless there is an explicit,
            // equivalent per-unit clause. A shared quantity may be repeated
            // beside each status in the target, but never introduce a value.
            val repeatedSharedAmount = !sourceHasRichLink && sourceCounts.size > 1 &&
                originals.distinct().singleOrNull() != null && originals.toSet() == targets.toSet()
            if (originals != targets && (!perUnit && sourceHasRichLink ||
                    originals.sorted() != targets.sorted() && !repeatedSharedAmount)) return@run false
            true
        }
        val edits = mutableListOf<Pair<IntRange, String>>()

        for ((id, needed) in sourceCounts) {
            val direct = directSourceIdentity || id in directSourceIds
            if (!direct && !weakIdentityMatches) continue
            val missing = needed - (parsed.ids[id] ?: 0)
            if (missing <= 0) continue
            val spans = mutableSetOf<IntRange>()
            for (alias in names[id].orEmpty()) {
                val options = owners[alias].orEmpty().distinct()
                // The glossary can list a generic help keyword and a concrete
                // status under one label. Only the paired original can prove
                // which domain applies; two real statuses are still ambiguous.
                val exact = options.singleOrNull() == id || id in sourceGlossaryIds &&
                    options.filter { it in sourceGlossaryIds }.singleOrNull() == id || id in statusIds &&
                    options.filter { it in statusIds }.singleOrNull() == id &&
                    options.filter(sourceCounts::containsKey).singleOrNull() == id
                if (!exact) continue
                for (region in parsed.visible) {
                    var pos = base.indexOf(alias, region.first)
                    while (pos >= 0 && pos + alias.length - 1 <= region.last) {
                        val end = pos + alias.length
                        // A legacy marked term ends in a separator. Do not
                        // derive a link from an arbitrary CJK substring.
                        val statisticName = (base.startsWith("层数", end) || base.startsWith("强度", end)) &&
                            (parsed.ids[id] ?: 0) > 0 && sourceCounts[id]!! > (parsed.ids[id] ?: 0)
                        val separator = statisticName || base.getOrNull(end)?.let { it in " \t\r\n\u00a0" } == true
                        if (separator && longerSuffixes(alias).none {
                                end - it.length >= region.first && base.regionMatches(end - it.length, it, 0, it.length)
                            }) {
                            spans += pos until end
                        }
                        pos = base.indexOf(alias, pos + 1)
                    }
                }
            }
            // A single translation can legitimately collapse two source mentions.
            // A proven mark remains useful, but do not invent the missing mention
            // or choose among an excess of equally plausible spans.
            val proven = if (direct && id in sourceGlossaryIds) spans else if (spans.size > missing && (parsed.ids[id] ?: 0) == 0 &&
                Regex(Regex.escape("[$id]") + """(?:スキル|[ \t]+[Ss]kills?\b|[ \t]*스킬)""")
                    .findAll(sourceText).count() == missing) {
                // Distinguish a keyword modifying "skill" from the same word
                // used as an ordinary verb elsewhere in this exact leaf.
                spans.filter { base.substring(it.last + 1).trimStart(' ', '\t', '\u00a0').startsWith("技能") }
                    .takeIf { it.size == missing }.orEmpty()
            } else spans.takeIf { it.size <= missing }.orEmpty()
            for (span in proven) edits += span to id
        }

        if (edits.isEmpty()) return base
        val ordered = edits.sortedBy { it.first.first }
        if (ordered.zipWithNext().any { (l, r) -> l.first.last >= r.first.first }) return base
        val out = StringBuilder(base)
        for ((span, id) in ordered.asReversed()) out.replace(span.first, span.last + 1, "[$id]")
        return out.toString().takeIf { it.toByteArray(Charsets.UTF_8).size <= KeywordModelScope.MAX_FRESH_BYTES } ?: base
    }
}
