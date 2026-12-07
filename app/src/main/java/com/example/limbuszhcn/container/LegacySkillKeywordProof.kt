package com.example.limbuszhcn.container

/**
 * Presentation-only provenance for old coin text with no explicit keyword ID.
 * Exact leaves in the EN/JP/KR and Zero 2026120302 corpora.
 * Mechanical join: PGGB/limbus-company-data@b0f287a930a9db24c036d438347dd5e353d24563,
 * StaticData/skill/personality-skill-01..12; one applicable on-hit buff
 * script with target Target, nonzero potency, zero count and no delayed activation.
 * The mechanics snapshot is historical, not a current game dump. Current release
 * eligibility always requires the exact skill leaf, structure and complete strings.
 * Ambiguous effects, formats and wording are not inferred by alias.
 */
internal object LegacySkillKeywordProof {
    private enum class Effect(val id:String,val en:String,val jp:String,val kr:String,val zh:String) {
        L("Laceration","Bleed","出血","출혈","流血"),
        R("Burst","Rupture","破裂","파열","破裂"),
        B("Combustion","Burn","火傷","화상","烧伤")
    }
    private data class Proof(val effect:Effect,val amount:Int,val kind:Char) {
        val trigger get() = when (kind) {
            '1' -> "[OnSucceedAttackHead]"
            '2' -> "[OnSucceedAttackTail]"
            '3' -> "[CriticalOnSucceedAttack]"
            else -> "[OnSucceedAttack]"
        }
        val raw get() = "$trigger 使目标增加${amount}级${effect.zh} 强度"
        val restored get() = "$trigger 使目标增加${amount}级[${effect.id}] 强度"
        fun accepts(source:String) = source == "$trigger Inflict $amount ${effect.en}" ||
            source == "$trigger ${effect.jp} ${amount}を付与" ||
            source == "$trigger ${effect.kr} $amount 부여"
    }

    // These titles are unique across the official EN/JP/KR BattleKeywords
    // glossary. Ambiguous names (Bleed/Burn) still require the exact mechanic
    // witness above. This rule never runs on gifts, passives, narrative, or UI.
    private data class Status(val id: String, val en: String, val jp: String, val kr: String, val zh: String) {
        val target = Regex("(?<!斩击|突刺|打击|暴怒|色欲|怠惰|暴食|忧郁|傲慢|嫉妒|破裂|过度)" +
            Regex.escape(zh) + "(?=[ \\t\\r\\n\\u00a0])")
        val originals = listOf(
            // Require named status grammar, not a verb ("Charge") or
            // overlapping derived statuses ("Charge Barrier", "Slash Protection").
            Regex("(?:\\b(?:Gain|Inflict|Apply) [+-]?[0-9]{1,3} " + Regex.escape(en) +
                "(?![A-Za-z0-9_]| (?:Barrier|Boost|Burst|Sync|Deluge|Fragility|Protection|[-]))|(?<![A-Za-z0-9_])" +
                Regex.escape(en) + "(?= (?:Count|Potency)\\b)|\\bAt [0-9]{1,3}\\+ " +
                Regex.escape(en) + "(?=,)|(?<=[0-9] \\* )" + Regex.escape(en) + "(?= on self\\)))"),
            Regex("(?<!斬撃|貫通|打撃|憤怒|色欲|怠惰|暴食|憂鬱|傲慢|嫉妬|破裂|過)" +
                Regex.escape(jp) + "(?= (?:[+-]?[0-9]|回数|威力|が[0-9]|× [0-9]+\\)))"),
            Regex("(?<!참격 |관통 |타격 |분노 |색욕 |나태 |탐식 |우울 |오만 |질투 |파열 |자가 |과)" +
                Regex.escape(kr) + "(?= (?:[+-]?[0-9]|횟수|위력|이 [0-9]|X [0-9]+\\)))")
        )
    }
    private val statuses = listOf(
        Status("Charge", "Charge", "充電", "충전", "充能"),
        Status("Protection", "Protection", "保護", "보호", "守护"),
        Status("Vibration", "Tremor", "振動", "진동", "震颤"),
        Status("Sinking", "Sinking", "沈潜", "침잠", "沉沦"),
        Status("Burst", "Rupture", "破裂", "파열", "破裂"),
        Status("Breath", "Poise", "呼吸", "호흡", "呼吸法"),
        Status("Agility", "Haste", "クイック", "신속", "迅捷"),
        Status("Paralysis", "Paralyze", "麻痺", "마비", "麻痹"),
        Status("DefenseUp", "Defense Level Up", "防御レベル増加", "방어 레벨 증가", "防御等级提升"),
        Status("Operation", "Surgery", "施術", "시술", "手术")
    )
    private val typedLeaf = Regex("@skill:[0-9]{5,12}/level:[0-9]+(?:/coin:[0-9]+/text:[0-9]+)?")
    private val markup = Regex("\\[[A-Za-z][A-Za-z0-9_]*]")
    private val numberHighlight = Regex("<style=\"highlight\">([0-9+.%−-]{0,24})</style>")
    private val leadingTag = Regex("^\\s*\\[[A-Za-z][A-Za-z0-9_]*]")
    private val rawNumbers = Regex("[0-9]+")
    private val originalNextTurn = Regex("\\bnext turn\\b|次のターン|다음 턴", RegexOption.IGNORE_CASE)
    private val releasedNextTurn = Regex("下(?:一|个)?回合")
    private fun proofText(text: String): String? =
        numberHighlight.replace(text) { it.groupValues[1] }.takeUnless { '<' in it || '>' in it }

    private fun allowUniqueStatuses(record: TranslationIndexRecord) =
        record.field == "desc" && record.stableId?.let(typedLeaf::matches) == true &&
            record.translation.toByteArray(Charsets.UTF_8).size <= 256 &&
            proofText(record.translation) != null

    fun hasScope(record:TranslationIndexRecord) = record.field=="desc" &&
        (record.stableId?.let(entries::containsKey) == true ||
            (allowUniqueStatuses(record) && statuses.any { it.target.containsMatchIn(record.translation) }))

    private fun matching(record:TranslationIndexRecord):Proof? {
        if(record.field!="desc" || !record.singleCoinDescription) return null
        val proof = entries[record.stableId ?: return null] ?: return null
        return proof.takeIf { record.translation == it.raw }
    }

    fun restore(record:TranslationIndexRecord):String? =
        matching(record)?.takeIf { it.accepts(record.source) }?.restored ?: uniqueStatusMarkup(record, true)

    // Live typed models supply the actual original, while their validated release
    // snapshot supplies the raw target and independent expected witness. This
    // unpaired fallback deliberately excludes the mechanical single-coin table:
    // the caller does not know enough of the original coin's list structure.
    fun proveLiveOriginal(stableId: String, original: String, released: String): String? {
        if (original == released || !typedLeaf.matches(stableId) ||
            original.length > 256 || released.length > 256) return null
        val sourceLines = (proofText(original) ?: return null).lines()
        val targetLines = (proofText(released) ?: return null).lines()
        if (sourceLines.size != targetLines.size) return null
        for ((sourceLine,targetLine) in sourceLines.zip(targetLines)) {
            if (leadingTag.find(sourceLine)?.value?.trim() != leadingTag.find(targetLine)?.value?.trim() ||
                originalNextTurn.containsMatchIn(sourceLine) != releasedNextTurn.containsMatchIn(targetLine) ||
                rawNumbers.findAll(markup.replace(sourceLine,"")).map { it.value }.toList() !=
                rawNumbers.findAll(markup.replace(targetLine,"")).map { it.value }.toList()) return null
        }
        return uniqueStatusMarkup(
            TranslationIndexRecord("", "", "desc", original, released, stableId), true)
    }

    // This is a private model-file witness to recognize, not create, an already
    // enriched live leaf. Live original resource pairing is the source authority.
    fun liveWitness(record:TranslationIndexRecord):String? = matching(record)?.restored ?: uniqueStatusMarkup(record, false)

    private fun uniqueStatusMarkup(record: TranslationIndexRecord, verifyOriginal: Boolean): String? {
        if (!allowUniqueStatuses(record)) return null
        val target = record.translation
        // A witness describes the single full alternative, not an arbitrary
        // partial enrichment. If any candidate is unproved, leave the leaf alone.
        val candidates = statuses.filter { it.target.containsMatchIn(target) }
        if (candidates.isEmpty()) return null
        if (verifyOriginal) {
            if (record.source.toByteArray(Charsets.UTF_8).size > 256) return null
            val sources = (proofText(record.source) ?: return null).lines()
            val targets = (proofText(target) ?: return null).lines()
            if (sources.size != targets.size) return null
            for ((sourceLine, targetLine) in sources.zip(targets)) {
                val original = markup.replace(sourceLine, " ")
                if (candidates.any { status ->
                    val rawCount = status.target.findAll(targetLine).count()
                    if (rawCount == 0) return@any false
                    val tag = "[${status.id}]"
                    val explicit = markup.findAll(sourceLine).count { it.value == tag }
                    val count = rawCount + markup.findAll(targetLine).count { it.value == tag }
                    status.originals.none { explicit + it.findAll(original).count() == count }
                }) return null
            }
        }
        return candidates.fold(target) { text, status -> status.target.replace(text, "[${status.id}]") }
            .takeIf { it.toByteArray(Charsets.UTF_8).size <= 256 }
    }

    private val entries = """
1030201 1 0 1 R 1
1030203 3 4 5 R 1
1040201 1 0 2 R 1
1040201 2 0 2 R 0
1040302 1 0 2 L 0
1040302 2 0 2 L 0
1040303 3 0 2 L 1
1040402 1 1 1 L 1
1040402 2 1 2 L 1
1050201 1 0 1 B 1
1050201 1 1 1 B 1
1050201 2 0 1 B 0
1050201 2 1 1 B 0
1050202 1 0 2 B 0
1050202 1 1 1 B 1
1050202 2 1 1 B 0
1050203 3 0 3 B 1
1050302 1 0 1 R 1
1050302 1 1 1 R 1
1050302 1 2 2 R 0
1050302 2 0 1 R 1
1050302 2 1 1 R 1
1060102 1 1 2 R 1
1060102 2 1 2 R 0
1060201 1 0 2 L 1
1060201 2 0 2 L 0
1060202 1 0 2 L 1
1060202 1 1 1 L 0
1060202 2 0 2 L 1
1060202 2 1 1 L 0
1060203 3 0 2 L 1
1060203 3 1 2 L 1
1060301 1 0 2 L 1
1060301 2 0 4 L 1
1060401 1 1 1 B 0
1060401 2 1 1 B 0
1070401 1 1 1 L 1
1070401 2 1 1 L 0
1090101 1 0 2 L 1
1090101 2 0 2 L 0
1090102 1 0 2 L 1
1090102 1 1 2 L 1
1090102 2 0 2 L 0
1090102 2 1 2 L 0
1090401 1 0 1 L 1
1090401 1 1 1 L 1
1090401 2 0 1 L 0
1090401 2 1 1 L 0
1090403 3 2 1 L 1
1090403 3 3 2 L 1
1100101 1 0 2 R 1
1100101 2 0 2 R 0
1100502 1 3 2 L 0
1110101 1 1 2 R 1
1110101 2 1 2 R 0
1120101 1 0 2 R 1
1120101 2 0 4 R 1
1120201 1 0 1 B 1
1120201 1 1 1 B 1
1120201 2 0 1 B 0
1120201 2 1 1 B 0
1120202 1 2 3 B 0
1120202 2 0 1 B 1
1120202 2 1 1 B 1
1120203 3 0 1 B 1
1120203 3 1 1 B 1
1120203 3 2 1 B 1
1120203 3 3 3 B 0
1120302 1 0 5 R 0
1120401 1 1 1 L 1
1120401 2 1 1 L 0
1120403 3 0 1 L 0
1070401 1 0 1 L 2
1090203 3 0 10 L 3
1100501 1 1 2 B 2
1100502 1 1 1 B 2
1100502 1 2 1 B 2
    """.trimIndent().lineSequence().associate { row ->
        val (id,level,coin,amount,effect) = row.split(' ')
        "@skill:$id/level:$level/coin:$coin/text:0" to Proof(Effect.valueOf(effect),amount.toInt(),row.last())
    }

    const val LIVE_WITNESS_PREFIX = "@legacy-skill-proof:"
    const val INDEX_PROOF_PREFIX = "@legacy-skill-paired:"
}
