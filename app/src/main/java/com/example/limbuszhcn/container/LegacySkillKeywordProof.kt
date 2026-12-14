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
    // witness above. This rule never runs on gifts, narrative, or UI.
    private data class Status(val id: String, val en: String, val jp: String, val kr: String, val zh: String,
                              val extraOriginals: List<Regex> = emptyList(), val strict: Boolean = false, val explicitOnly: Boolean = false) {
        // Every accepted match contains the literal label. Avoid running a
        // lookbehind at each UTF-16 position for every absent glossary entry.
        fun matchesLabel(text: String) = zh in text && target.containsMatchIn(text)
        val target = Regex("(?<!斩击|突刺|打击|暴怒|色欲|怠惰|暴食|忧郁|傲慢|嫉妒|破裂|过度)" +
            Regex.escape(zh) + "(?=[ \\t\\r\\n\\u00a0])")
        val originals = if (explicitOnly) emptyList() else listOf(
            // Require named status grammar, not a verb ("Charge") or
            // overlapping derived statuses ("Charge Barrier", "Slash Protection").
            Regex("(?:\\b(?:Gains?|Inflicts?|Appl(?:y|ies)) [+-]?[0-9]{1,3} " + Regex.escape(en) +
                "(?![A-Za-z0-9_]| (?:Barrier|Boost|Burst|Sync|Deluge|Fragility|Protection|[-]))|(?<![A-Za-z0-9_])" +
                Regex.escape(en) + "(?= (?:Count|Potency)\\b)|\\bAt [0-9]{1,3}\\+ " +
                Regex.escape(en) + "(?=,)|(?<=[0-9] \\* )" + Regex.escape(en) + "(?= on self\\)))",
                if (strict) setOf(RegexOption.IGNORE_CASE) else emptySet()),
            Regex("(?<!斬撃|貫通|打撃|憤怒|色欲|怠惰|暴食|憂鬱|傲慢|嫉妬|破裂|過)" +
                Regex.escape(jp) + "(?= (?:[+-]?[0-9]|回数|威力|が[0-9]|× [0-9]+\\)))"),
            Regex("(?<!참격 |관통 |타격 |분노 |색욕 |나태 |탐식 |우울 |오만 |질투 |파열 |자가 |과)" +
                Regex.escape(kr) + "(?= (?:[+-]?[0-9]|횟수|위력|이 [0-9]|X [0-9]+\\)))")
        ) + extraOriginals
        private val amount = "[+＋]?(?<amount>[0-9]{1,3})(?![0-9])"
        private val originalAmounts = listOf(
            Regex("\\b(?:apply|applies|inflict|inflicts|gain|gains) $amount " + Regex.escape(en) +
                "(?![A-Za-z0-9_])", RegexOption.IGNORE_CASE),
            Regex(Regex.escape(jp) + "[ \\t]*$amount"),
            Regex(Regex.escape(kr) + "[ \\t]*$amount")
        )
        private val targetAmounts = listOf(
            Regex("(?<amount>[0-9]{1,3})[层级]" + target.pattern),
            Regex(target.pattern + "[ \\t]*[+]?(?<amount>[0-9]{1,3})(?![0-9])")
        )
        fun samePassiveAmount(original: String, translated: String): Boolean {
            val targetAmounts = targetAmounts.flatMap { it.findAll(translated)
                .map { match -> match.groups["amount"]!!.value }.toList() }
            return targetAmounts.size == target.findAll(translated).count() &&
                originalAmounts.any { it.findAll(original).map { match -> match.groups["amount"]!!.value }
                    .toList().sorted() == targetAmounts.sorted() }
        }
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
        Status("DefenseUp", "Defense Level Up", "防御レベル増加", "방어 레벨 증가", "防御等级提升",
            listOf(Regex("""\bgain [1-9][0-9]? Defense Level Up(?=\s*(?:[.,;]|$))"""))),
        Status("Operation", "Surgery", "施術", "시술", "手术"),
        // These canonical IDs are corroborated by Bufs and BattleKeywords in all
        // source languages. The Chinese names are also unique in the release.
        Status("AttackDown", "Offense Level Down", "攻撃レベル減少", "공격 레벨 감소", "攻击等级降低", strict = true),
        Status("Reduction", "Attack Power Down", "攻撃威力減少", "공격 위력 감소", "虚弱", strict = true),
        Status("DefenseDown", "Defense Level Down", "防御レベル減少", "방어 레벨 감소", "防御等级降低", strict = true),
        Status("AttackUp", "Offense Level Up", "攻撃レベル増加", "공격 레벨 증가", "攻击等级提升", strict = true),
        Status("Binding", "Bind", "束縛", "속박", "束缚", strict = true),
        Status("MentalSystemResultIncrease_Typo", "SP Heal Efficiency", "精神力回復効率", "정신력 회복 효율", "理智值恢复效率",
            listOf(Regex("\\bapply [+-]?[0-9]{1,3} SP Heal Efficiency\\b", RegexOption.IGNORE_CASE),
                Regex("精神力回復効率[ \\t]*[+＋][0-9]{1,3}"),
                Regex("정신력 회복 효율[ \\t]*[+＋][0-9]{1,3}")), strict = true)
    )
    // Do not let new witnesses displace previously proved output for a
    // mixed legacy line. Both production paths must derive the same witness.
    private val additionalStatuses = listOf(
        // Bleed and Burn may refer to distinct glossary IDs. Their plain
        // names alone never prove an effect outside the exact mechanic table.
        Status("Laceration", "Bleed", "出血", "출혈", "流血", strict = true, explicitOnly = true),
        Status("Combustion", "Burn", "火傷", "화상", "烧伤", strict = true, explicitOnly = true),
        Status("Vulnerable", "Fragile", "脆弱", "취약", "易损", strict = true),
        Status("SlashTakeDamageUp", "Slash Fragility", "斬撃脆弱", "참격 취약", "斩击易损", strict = true),
        Status("PenetrateTakeDamageUp", "Pierce Fragility", "貫通脆弱", "관통 취약", "突刺易损", strict = true),
        Status("HitTakeDamageUp", "Blunt Fragility", "打撃脆弱", "타격 취약", "打击易损", strict = true),
        // The glossary distinguishes the Sinner debuff (NailPersonality) from
        // the separate N Corp's Nails (Nail), and Burst from the Tremor stack.
        Status("NailPersonality", "Nails", "釘", "못", "尖钉", strict = true),
        Status("VibrationExplosion", "Tremor Burst", "振動爆発", "진동 폭발", "震颤引爆",
            listOf(Regex("""\b[Tt]rigger(?:s|ed)? Tremor Burst(?=\s*(?:[.;,)]|$))"""),
                Regex("""振動爆発(?=\s*(?:[。、]|$))"""),
                Regex("""진동 폭발(?=\s*(?:[.,]|$))""")), strict = true)
    )
    // Keep the deterministic witness for existing eligible leaves unchanged.
    private val newStatuses = listOf(
        Status("Disarming", "Defense Power Down", "守備威力減少", "수비 위력 감소", "破绽", strict = true),
        Status("DimensionRift", "Dimensional Rift", "次元の亀裂", "차원 균열", "次元裂痕", strict = true, explicitOnly = true),
        Status("CrimsonDamageUp", "Wrath DMG Up", "憤怒ダメージ量増加", "분노 피해량 증가", "暴怒伤害强化",
            listOf(Regex("\\b(?:Give|and) [0-9]{1,3} Wrath DMG Up(?= to )")), strict = true),
        Status("CrimsonTakeDamageUp", "Wrath Fragility", "憤怒脆弱", "분노 취약", "暴怒易损",
            listOf(Regex("\\bGive [0-9]{1,3} Wrath Fragility(?=,)")), strict = true)
    )
    private val typedLeaf = Regex("@skill:[0-9]{5,12}/level:[0-9]+(?:/coin:[0-9]+/text:[0-9]+)?")
    private val passiveLeaf = Regex("@passive:[12][0-9]{6}")
    private fun typedDescription(id: String) = typedLeaf.matches(id) || passiveLeaf.matches(id)
    private val markup = Regex("\\[[A-Za-z][A-Za-z0-9_]*]")
    private val numberHighlight = Regex("<style=\"highlight\">([0-9+.%−-]{0,24})</style>")
    private val leadingTag = Regex("^\\s*\\[[A-Za-z][A-Za-z0-9_]*]")
    private val rawNumbers = Regex("[0-9]+")
    private val originalNextTurn = Regex("\\bnext turn\\b|次のターン|다음 턴", RegexOption.IGNORE_CASE)
    private val releasedNextTurn = Regex("下(?:一|个)?回合")
    private fun proofText(text: String): String? =
        numberHighlight.replace(text) { it.groupValues[1] }.takeUnless { '<' in it || '>' in it }

    private fun allowUniqueStatuses(record: TranslationIndexRecord) =
        record.field == "desc" && record.stableId?.let(::typedDescription) == true &&
            record.translation.toByteArray(Charsets.UTF_8).size <= 256 &&
            proofText(record.translation) != null

    // Long descriptions may consolidate consecutive source clauses into one translated
    // line. This narrowly profiled mixed case uses the ordered status stream from the
    // exact scoped leaf (not an unstable line offset or a global alias substitution).
    private const val MAX_STRUCTURAL_BYTES = 1024
    private data class StructuralTerm(val id: String, val target: String, val source: String)
    private val structuralTerms = listOf(
        StructuralTerm("VibrationExplosion", "震颤引爆", "(?:\\[VibrationExplosion]|Tremor Burst|振動爆発|진동 폭발)"),
        StructuralTerm("Vibration", "震颤", "(?:\\[Vibration]|Tremor\\b(?! Burst)|振動(?!爆発)|진동(?! 폭발))"),
        StructuralTerm("Charge", "充能", "(?:\\[Charge]|Charge(?= Count)|充電(?= 回数)|충전(?= 횟수))")
    )
    private val structuralSource = Regex(structuralTerms.joinToString("|") { term -> "(?<${term.id}>${term.source})" })
    private val structuralTarget = Regex(structuralTerms.joinToString("|") { term ->
        "(?<${term.id}>(?:\\[${term.id}]|${term.target}(?=[ \\t\\r\\n\\u00a0])))"
    })
    private val repeatedSourceTrigger = Regex("(?m)^(?:After \\[VibrationExplosion], |振動爆発時、|진동 폭발 시 )")
    private val targetConsolidated = Regex("第[0-9]+次重复使用时[^\\n]{0,130}震颤引爆 [^\\n]{0,80}震颤 层数减少[0-9]+层")
    private val supportedTrigger = Regex("^\\[OnSucceedAttack(?:Head|Tail)?]")
    private fun structuralWitness(record: TranslationIndexRecord, verify: Boolean): String? {
        if (record.field != "desc" || record.stableId?.let(typedLeaf::matches) != true ||
            record.stableId.contains("/coin:").not() || (!record.singleCoinDescription && !verify) ||
            record.translation.toByteArray(Charsets.UTF_8).size !in 257..MAX_STRUCTURAL_BYTES) return null
        val target = record.translation
        if (targetConsolidated.findAll(target).count() != 1 || supportedTrigger.find(target) == null ||
            target.any { it in "<>" }) return null
        fun tokenId(match: MatchResult): String = structuralTerms.single { match.groups[it.id] != null }.id
        val targetKinds = structuralTarget.findAll(target).map(::tokenId).toList()
        if (targetKinds.count { it == "Charge" } != 1 || targetKinds.count { it == "VibrationExplosion" } != 1 ||
            targetKinds.count { it == "Vibration" } !in 3..6) return null
        if (verify) {
            val source = record.source
            if (source == target || source.toByteArray(Charsets.UTF_8).size > MAX_STRUCTURAL_BYTES || source.any { it in "<>" } ||
                supportedTrigger.find(source)?.value != supportedTrigger.find(target)?.value ||
                repeatedSourceTrigger.findAll(source).count() != 1) return null
            val consolidated = repeatedSourceTrigger.replace(source, "").replace(Regex("\\btwice\\b"), "2")
            if (structuralSource.findAll(consolidated).map(::tokenId).toList() != targetKinds ||
                rawNumbers.findAll(consolidated).map { it.value }.toList() != rawNumbers.findAll(target).map { it.value }.toList())
                return null
        }
        return structuralTarget.replace(target) { "[${tokenId(it)}]" }
            .takeIf { it.toByteArray(Charsets.UTF_8).size <= MAX_STRUCTURAL_BYTES }
    }

    private fun countedClause(record: TranslationIndexRecord, verify: Boolean): String? {
        val scope=record.stableId?.takeIf(::typedDescription)?:return null
        if(record.field!="desc")return null
        val original = record.source.takeIf { verify }
        if (record.translation.toByteArray(Charsets.UTF_8).size > MAX_STRUCTURAL_BYTES ||
            original != null && original.toByteArray(Charsets.UTF_8).size > MAX_STRUCTURAL_BYTES) return null
        return (if (typedLeaf.matches(scope)) SkillEffectClauseProof.prove(scope,original,record.translation) else null)
            ?: AdditionalSkillEffectProof.prove(scope,original,record.translation)
                ?.takeIf { it.toByteArray(Charsets.UTF_8).size <= MAX_STRUCTURAL_BYTES }
    }

    fun hasScope(record:TranslationIndexRecord) = PassiveSummaryKeywordProof.prove(record,false) != null ||
        CanonicalCachedKeywordProof.prove(record,false) != null || record.field=="desc" &&
        (countedClause(record,false) != null || structuralWitness(record,false) != null || record.stableId?.let(entries::containsKey) == true ||
            (allowUniqueStatuses(record) && (statuses.any { it.matchesLabel(record.translation) } ||
                additionalStatuses.any { it.matchesLabel(record.translation) } ||
                newStatuses.any { it.matchesLabel(record.translation) })))

    private fun matching(record:TranslationIndexRecord):Proof? {
        if(record.field!="desc" || !record.singleCoinDescription) return null
        val proof = entries[record.stableId ?: return null] ?: return null
        return proof.takeIf { record.translation == it.raw }
    }

    fun restore(record:TranslationIndexRecord):String? =
        PassiveSummaryKeywordProof.prove(record,true) ?: CanonicalCachedKeywordProof.prove(record,true) ?: matching(record)?.takeIf { it.accepts(record.source) }?.restored ?: structuralWitness(record,true).takeIf { record.singleCoinDescription } ?: mergeCounted(record,true)

    // Live typed models supply the actual original, while their validated release
    // snapshot supplies the raw target and independent expected witness. This
    // unpaired fallback deliberately excludes the mechanical single-coin table:
    // the caller does not know enough of the original coin's list structure.
    fun proveLiveOriginal(stableId: String, original: String, released: String, field: String = "desc"): String? {
        val current=TranslationIndexRecord("", "", field, original, released, stableId)
        CanonicalCachedKeywordProof.prove(current,true)?.let { return it }
        if (field != "desc") return PassiveSummaryKeywordProof.prove(current,true)
        structuralWitness(current,true)?.let { return it }
        val counted=countedClause(current,true)
        if (original == released || !typedDescription(stableId) ||
            original.length > 256 || released.length > 256) return counted
        if (!correspondingLines(original, released, passiveLeaf.matches(stableId))) return counted
        return mergeCounted(current,true)
    }

    private fun correspondingLines(original: String, released: String, allowReordering: Boolean): Boolean {
        fun numbers(line: String) = rawNumbers.findAll(
            markup.replace(line,"").replace("(1ターン", "(ターン").replace("（1ターン", "（ターン")
        ).map { it.value }.toList()
            .let { if (allowReordering) it.sorted() else it }
        val sourceLines = (proofText(original) ?: return false).lines()
        val targetLines = (proofText(released) ?: return false).lines()
        if (sourceLines.size != targetLines.size) return false
        for ((sourceLine,targetLine) in sourceLines.zip(targetLines)) {
            if (leadingTag.find(sourceLine)?.value?.trim() != leadingTag.find(targetLine)?.value?.trim() ||
                originalNextTurn.containsMatchIn(sourceLine) != releasedNextTurn.containsMatchIn(targetLine) ||
                numbers(sourceLine) != numbers(targetLine)) return false
        }
        return true
    }

    // This is a private model-file witness to recognize, not create, an already
    // enriched live leaf. Live original resource pairing is the source authority.
    fun liveWitness(record:TranslationIndexRecord):String? = PassiveSummaryKeywordProof.prove(record,false) ?: CanonicalCachedKeywordProof.prove(record,false) ?: matching(record)?.restored ?: structuralWitness(record,false) ?: mergeCounted(record,false)

    // Preserve every earlier proof. A complete counted clause may supersede a
    // partial same-line proof only if all of its existing tokens are retained.
    private fun mergeCounted(record: TranslationIndexRecord, verify: Boolean): String? {
        val old=uniqueStatusMarkup(record,verify)
        val extra=countedClause(record,verify)?:return old
        if(old==null)return extra
        val original=record.translation.split("\n")
        val before=old.split("\n")
        val after=extra.split("\n")
        if(original.size!=before.size||original.size!=after.size)return old
        return original.indices.joinToString("\n") { i ->
            if (before[i] == original[i]) return@joinToString after[i]
            if (after[i] == original[i]) return@joinToString before[i]
            val oldTokens = markup.findAll(before[i]).groupingBy { it.value }.eachCount()
            val newTokens = markup.findAll(after[i]).groupingBy { it.value }.eachCount()
            if (oldTokens.all { (token, count) -> newTokens.getOrDefault(token, 0) >= count })
                after[i] else before[i]
        }
    }

    private fun uniqueStatusMarkup(record: TranslationIndexRecord, verifyOriginal: Boolean): String? {
        if (!allowUniqueStatuses(record) ||
            record.stableId in entries && !record.singleCoinDescription) return null
        val target = record.translation
        // A witness describes the single full alternative, not an arbitrary
        // partial enrichment. If any candidate is unproved, leave the leaf alone.
        val candidates = statuses.filter { it.matchesLabel(target) }
            .ifEmpty { additionalStatuses.filter { it.matchesLabel(target) } }
            .ifEmpty { newStatuses.filter { it.matchesLabel(target) } }
        if (candidates.isEmpty()) return null
        if (verifyOriginal) {
            val passive = record.stableId?.let(passiveLeaf::matches) == true
            if ((passive || candidates.any { it.strict }) && !correspondingLines(record.source, target, passive)) return null
            if (record.source.toByteArray(Charsets.UTF_8).size > 256) return null
            val sources = (proofText(record.source) ?: return null).lines()
            val targets = (proofText(target) ?: return null).lines()
            if (sources.size != targets.size) return null
            for ((sourceLine, targetLine) in sources.zip(targets)) {
                val original = markup.replace(sourceLine, " ")
                if (candidates.any { status ->
                    val rawCount = status.target.findAll(targetLine).count()
                    if (rawCount == 0) return@any false
                    if (conflictingSource(status.id, sourceLine)) return@any true
                    val tag = "[${status.id}]"
                    val explicit = markup.findAll(sourceLine).count { it.value == tag }
                    val count = rawCount + markup.findAll(targetLine).count { it.value == tag }
                    (explicit != count && status.originals.none { explicit + it.findAll(original).count() == count }) ||
                        (passive && explicit != count && !status.samePassiveAmount(original, targetLine))
                }) return null
            }
        }
        return candidates.fold(target) { text, status -> status.target.replace(text, "[${status.id}]") }
            .takeIf { it.toByteArray(Charsets.UTF_8).size <= 256 && (!verifyOriginal || it != record.source) }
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

    // The active locale is unknown when the incoming text is already
    // Chinese. An explicit conflicting mechanic in another source forbids
    // replay, even if another locale had enough evidence to produce a proof.
    fun contradictsCachedWitness(record: TranslationIndexRecord, witnessed: String): Boolean =
        (record.field == "summary" && !KeywordModelScope.isSkillCoinSummary(record.stableId, record.field) &&
            PassiveSummaryKeywordProof.prove(record,true) != witnessed) ||
            (CanonicalCachedKeywordProof.prove(record,false) == witnessed &&
                CanonicalCachedKeywordProof.prove(record,true) != witnessed) ||
            additionalStatuses.any { "[${it.id}]" in witnessed && conflictingSource(it.id, record.source) } ||
            (countedClause(record,false)?.let { proposed ->
                markup.findAll(proposed).map{it.value}.toSet().minus(markup.findAll(record.translation).map{it.value}.toSet())
                    .any{it in witnessed} && countedClause(record,true)!=proposed
            }==true)

    private fun conflictingSource(id: String, original: String): Boolean = when (id) {
        "Laceration" -> "[Bleeding]" in original
        "Combustion" -> "[Burn]" in original
        "NailPersonality" -> listOf("[Nail]", "N Corp’s Nails", "N Corp's Nails", "N社の釘", "N사의 못").any { it in original }
        "Vulnerable" -> "Fragile Mind" in original
        else -> false
    }

    const val LIVE_WITNESS_PREFIX = "@legacy-skill-proof:"
    const val INDEX_PROOF_PREFIX = "@legacy-skill-paired:"
    const val CACHED_PROOF_PREFIX = "@legacy-skill-cached:"
}
