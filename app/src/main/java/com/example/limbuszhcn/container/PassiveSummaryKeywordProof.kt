package com.example.limbuszhcn.container

/** Passive summaries are separate from their full descriptions and use exact b506/Zero leaves. */
internal object PassiveSummaryKeywordProof {
    private data class Profile(val raw: String, val original: Set<String>, val breath: Boolean = false)
    private const val BASE = "回合结束时，根据自身带有的呼吸法 层数，相应使自身获得迅捷 。基础技能命中时，下回合对目标施加[ConcentratedAttackMeursault]"
    private const val EN_BASE = "Turn End: Gain [Agility] based on [Breath] Count on self. On Hit using a Base Skill, inflict [ConcentratedAttackMeursault] next turn"
    private const val JP_BASE = "ターン終了時、自分の[Breath]威力に比例して次のターンに[Agility]を得る。基本攻撃的中時、次のターンに[ConcentratedAttackMeursault]を付与"
    private const val KR_BASE = "턴 종료시 자신의 호흡 횟수에 비례해 다음 턴에 신속 얻음. 기본 공격 적중시 다음 턴에 [ConcentratedAttackMeursault] 부여"
    private val profiles = mapOf(
        "@passive:1011011" to Profile("自身获得弹药 时，下回合获得迅捷 。击杀目标时，使自身[ReloadLament]", setOf(
            "When this unit gains Ammo, gain [Agility] next turn. On Kill, Reload",
            "弾丸を得たなら、次のターンにクイックを得る。対象討伐時、再装填",
            "탄환을 얻으면, 다음 턴에 신속을 얻음. 대상 처치시, 재장전")),
        "@passive:1051101" to Profile(BASE, setOf(EN_BASE, JP_BASE, KR_BASE), true),
        "@passive:1051111" to Profile(BASE + "。击杀目标时恢复理智值。", setOf(
            "$EN_BASE. Heals SP On Kill", "$JP_BASE。対象を倒すと精神力を回復する",
            "$KR_BASE. 대상을 처치하면 정신력을 회복함"), true),
        "@passive:1051121" to Profile("速度值最高的1名友方单位拼点胜利时，下回合使其获得1层迅捷 ", setOf(
            "The fastest ally, on Clash Win, gains 1 [Agility] next turn",
            "速度が最も高い味方がマッチ勝利時、次のターンにクイックを得る",
            "속도가 가장 빠른 아군이 합 승리시 다음 턴에 신속 얻음"))
    )

    fun prove(row: TranslationIndexRecord, verify: Boolean): String? {
        if (row.field != "summary") return null
        val profile = profiles[row.stableId] ?: return null
        if (profile.raw != row.translation || verify && row.source !in profile.original) return null
        val rich = profile.raw.replace("迅捷 ", "[Agility] ")
        return if (profile.breath) rich.replace("呼吸法 ", "[Breath] ") else rich
    }
}
