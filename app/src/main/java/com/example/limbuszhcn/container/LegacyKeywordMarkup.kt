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

    fun restoreLive(record:TranslationIndexRecord):String =
        LegacySkillKeywordProof.restore(record) ?: restore(record).translation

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
