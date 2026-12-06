package com.example.limbuszhcn.container

/**
 * Presentation-only provenance for old coin text with no explicit keyword ID.
 * 72 exact leaves / 31 skills in the 1.120.1 EN/JP/KR and Zero 2026120302 corpora.
 * Mechanical join: PGGB/limbus-company-data@b0f287a930a9db24c036d438347dd5e353d24563,
 * StaticData/skill/personality-skill-01..12; one GiveBuffOnSucceedAttack(Head)
 * script with target Target, nonzero potency, zero count and no delayed activation.
 * The mechanics snapshot is historical, not a current game dump. Current release
 * eligibility always requires the exact skill leaf, structure and complete strings.
 * New effects, formats, wording, or other versions are not inferred by alias.
 */
internal object LegacySkillKeywordProof {
    private enum class Effect(val id:String,val en:String,val jp:String,val kr:String,val zh:String) {
        L("Laceration","Bleed","出血","출혈","流血"),
        R("Burst","Rupture","破裂","파열","破裂"),
        B("Combustion","Burn","火傷","화상","烧伤")
    }
    private data class Proof(val effect:Effect,val amount:Int,val onHeads:Boolean) {
        val trigger get() = if(onHeads) "[OnSucceedAttackHead]" else "[OnSucceedAttack]"
        val raw get() = "$trigger 使目标增加${amount}级${effect.zh} 强度"
        val restored get() = "$trigger 使目标增加${amount}级[${effect.id}] 强度"
        fun accepts(source:String) = source == "$trigger Inflict $amount ${effect.en}" ||
            source == "$trigger ${effect.jp} ${amount}を付与" ||
            source == "$trigger ${effect.kr} $amount 부여"
    }

    fun hasScope(record:TranslationIndexRecord) = record.field=="desc" && record.stableId?.let(entries::containsKey) == true

    private fun matching(record:TranslationIndexRecord):Proof? {
        if(record.field!="desc" || !record.singleCoinDescription) return null
        val proof = entries[record.stableId ?: return null] ?: return null
        return proof.takeIf { record.translation == it.raw }
    }

    fun restore(record:TranslationIndexRecord):String? =
        matching(record)?.takeIf { it.accepts(record.source) }?.restored

    // This is a private model-file witness to recognize, not create, an already
    // enriched live leaf. Live original resource pairing is the source authority.
    fun liveWitness(record:TranslationIndexRecord):String? = matching(record)?.restored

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
    """.trimIndent().lineSequence().associate { row ->
        val (id,level,coin,amount,effect) = row.split(' ')
        "@skill:$id/level:$level/coin:$coin/text:0" to Proof(Effect.valueOf(effect),amount.toInt(),row.last()=='1')
    }

    const val LIVE_WITNESS_PREFIX = "@legacy-skill-proof:"
    const val INDEX_PROOF_PREFIX = "@legacy-skill-paired:"
}
