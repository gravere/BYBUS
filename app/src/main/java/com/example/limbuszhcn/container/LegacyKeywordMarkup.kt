package com.example.limbuszhcn.container

/** Older packages mark a keyword by its translated name and a trailing space.
 * Recover only IDs present in the SAME original description, using the package's own glossary.
 * No global Chinese substitutions, guessed buff IDs, or changes to translated wording. */
internal class LegacyKeywordMarkup(records:List<TranslationIndexRecord>) {
    private data class Rule(val matcher:Regex,val names:Map<String,String>)
    private val rules=object:LinkedHashMap<List<String>,Rule?>(32,.75f,true) {
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<List<String>,Rule?>)=size>256
    }
    private val token=Regex("\\[([A-Za-z][A-Za-z0-9_]*)]")
    private val names=records.asSequence().filter{it.field=="name" &&
        (it.stableId?.startsWith("@battle-keyword:")==true||it.stableId?.startsWith("@buf:")==true)}
        .groupBy{it.stableId!!.substringAfter(':')}
        .mapValues{(_,rows)->rows.map{it.translation.trim()}.distinct().filter{it.length in 2..80&&it.none{c->c in "<>[]"}}}
    private val globalAliases by lazy {
        names.flatMap { (id, aliases) -> aliases.map { it to id } }.groupBy({ it.first }, { it.second })
    }
    // A necessary condition for any edit in StatusLinkConservation. Exclude
    // completed rows before tokenizing the original or comparing locales.
    private val endings by lazy { globalAliases.keys.groupBy { it.last() } }
    private fun mayNeedSpan(text:String):Boolean {
        val aliases=endings
        for(end in 2 until text.length) {
            if(text[end] !in " \t\r\n\u00a0" && !text.startsWith("层数",end) && !text.startsWith("强度",end))continue
            for(alias in aliases[text[end-1]] ?: continue)
                if(end>=alias.length && text.regionMatches(end-alias.length,alias,0,alias.length))return true
        }
        return false
    }
    private val sourceLinks = SourceKeywordLinks(records, ::mayNeedSpan)
    private val statusIds = records.asSequence().filter { it.field == "name" }
        .mapNotNull { row -> row.stableId?.takeIf { it.startsWith("@buf:") }?.substringAfter(':') }
        .toSet()
    private val aliasOverlaps=object:LinkedHashMap<String,List<String>>(32,.75f,true) {
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,List<String>>)=size>256
    }
    private val highlightTag = Regex("""<style="highlight">|</style>""")
    private val leadingTag = Regex("""^\s*\[([A-Za-z][A-Za-z0-9_]*)]""")
    private val number = Regex("[0-9]+")
    private val nextOriginalTurn = Regex("""\bnext turn\b|次のターン|다음 턴""", RegexOption.IGNORE_CASE)
    private val nextReleasedTurn = Regex("下(?:一|个)?回合")
    private val typedSkill = Regex("@skill:[0-9]{5,12}/level:[0-9]+(?:/coin:[0-9]+/text:[0-9]+)?")
    private val typedPassive = Regex("@passive:[12][0-9]{6}")

    fun restoreLive(record:TranslationIndexRecord):String {
        val base = conservedPair(record) ?: LegacySkillKeywordProof.restore(record) ?: restore(record).translation
        val canonical = restoreCanonicalExplicit(record, base)
        return StatusLinkConservation.restore(record, canonical, names, globalAliases, statusIds, ::longerSuffixes)
    }

    /** Index fallback needs an exact witness, not just a difference caused by
     * the historical unscoped keyword substitution. */
    fun conservedPair(record: TranslationIndexRecord): String? {
        if(!mayNeedSpan(record.translation))return null
        val evidence = sourceLinks.evidence(record)
        val source = evidence?.source
        val bound = if (source == null) record else record.copy(source = source)
        // The source glossary/typed sibling has resolved ambiguous localized
        // names. A pair of distinct IDs with the same label remains ambiguous.
        val ids = token.findAll(bound.source).map { it.groupValues[1] }.toSet()
        return StatusLinkConservation.restore(bound, record.translation, names, globalAliases, statusIds, ::longerSuffixes,
            if (source == null) emptySet() else ids, evidence?.direct == true, evidence?.directIds.orEmpty())
            .takeUnless { it == record.translation }
    }

    @Synchronized private fun longerSuffixes(alias: String): List<String> = aliasOverlaps.getOrPut(alias) {
        globalAliases.keys.filter { it.length > alias.length && it.endsWith(alias) }
    }

    /** Source-bound and line-local. Existing styles/links are never rewritten. */
    private fun restoreCanonicalExplicit(record: TranslationIndexRecord, base: String): String {
        if (record.field != "desc" || record.source == record.translation || record.stableId?.let { typedSkill.matches(it) || typedPassive.matches(it) } != true ||
            record.source.toByteArray(Charsets.UTF_8).size > 1024 || base.toByteArray(Charsets.UTF_8).size > 1024) return base
        val original=SkillRichKeywordEvidence.normalize(record.source)
        if ('[' !in original) return base
        // Accept exact official highlight pairs (including empty pairs) only.
        // Parsing is restricted to a single line and nonnested; editing still
        // operates on the original bytes, not on the normalized copy.
        fun stripped(line: String): String? {
            var open=false
            var pos=0
            val plain=StringBuilder(line.length)
            for (tag in highlightTag.findAll(line)) {
                val chunk=line.substring(pos,tag.range.first)
                if ('<' in chunk || '>' in chunk) return null
                val opening=tag.value!="</style>"
                if (opening==open) return null
                open=opening
                plain.append(chunk)
                pos=tag.range.last+1
            }
            val rest=line.substring(pos)
            if (open || '<' in rest || '>' in rest) return null
            return plain.append(rest).toString()
        }
        val source=original.split('\n')
        val target=base.split('\n')
        if (source.size!=target.size) return base
        return target.mapIndexed { index, line ->
            val src=stripped(source[index]) ?: return@mapIndexed line
            val dst=stripped(line) ?: return@mapIndexed line
            if (leadingTag.find(src)?.groupValues?.get(1) != leadingTag.find(dst)?.groupValues?.get(1) ||
                nextOriginalTurn.containsMatchIn(src) != nextReleasedTurn.containsMatchIn(dst) ||
                number.findAll(token.replace(src,"")).map { it.value }.toList() !=
                number.findAll(token.replace(dst,"")).map { it.value }.toList()) return@mapIndexed line
            val explicit=token.findAll(src).map { it.groupValues[1] }.filter { it in names }
                .groupingBy { it }.eachCount()
            if (explicit.isEmpty()) return@mapIndexed line
            val existing=token.findAll(dst).map { it.groupValues[1] }.groupingBy { it }.eachCount()
            var output=line
            for ((id,count) in explicit) {
                val remaining=count-existing.getOrDefault(id,0)
                if (remaining<=0) continue
                val aliases=names[id].orEmpty().filter { globalAliases[it]?.distinct() == listOf(id) }
                val edits=aliases.flatMap { alias ->
                    val overlaps=longerSuffixes(alias)
                    Regex(Regex.escape(alias)+"(?=[ \\t\\r\\n\\u00a0])").findAll(output).filter { match ->
                        // A shorter status cannot consume the suffix of a
                        // longer released status, even when its ID is absent.
                        overlaps.none { other ->
                            match.range.last+1>=other.length &&
                                output.regionMatches(match.range.last+1-other.length,other,0,other.length)
                        }
                    }.toList()
                }.distinctBy { it.range }
                if (edits.size!=remaining) continue
                for (edit in edits.sortedByDescending { it.range.first })
                    output=output.replaceRange(edit.range,"[$id]")
            }
            output
        }.joinToString("\n").takeIf { it.toByteArray(Charsets.UTF_8).size<=1024 } ?: base
    }

    fun restore(record:TranslationIndexRecord):TranslationIndexRecord {
        if(!TranslationTextPolicy.isStructuredDescriptionField(record.field)||'<' in record.translation)return record
        val allowed=token.findAll(record.source).map{it.groupValues[1]}.filter{it in names}.distinct().sorted().toList()
        if(allowed.isEmpty())return record
        val rule=if(rules.containsKey(allowed))rules[allowed] else buildRule(allowed).also{rules[allowed]=it}
        if(rule==null)return record
        val text=rule.matcher.replace(record.translation){match->rule.names[match.value]?.let{"[$it]"}?:match.value}
        return if(text==record.translation)record else record.copy(translation=text)
    }
    private fun buildRule(allowed:List<String>):Rule? {
        val aliases=allowed.flatMap{id->names[id].orEmpty().map{it to id}}.groupBy({it.first},{it.second})
            .mapNotNull{(name,ids)->ids.distinct().singleOrNull()?.let{name to it}}
            .sortedByDescending{it.first.length}
        if(aliases.isEmpty())return null
        val map=aliases.toMap()
        // Preserve existing game tokens. Legacy keyword boundaries are whitespace,
        // not arbitrary Chinese substrings (e.g. 充能 must not match 充能强度).
        val matcher=Regex("\\[[^]\\r\\n]*]|(?:"+aliases.joinToString("|"){Regex.escape(it.first)}+")(?=[ \\t\\r\\n\\u00a0])")
        return Rule(matcher,map)
    }
}
