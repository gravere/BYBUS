package com.example.limbuszhcn.container

/** Counted/linked clauses corroborated by EN/JP/KR b506 and the released glossary. */
internal object AdditionalSkillEffectProof {
    private val current = Regex("""^\[OnSucceedAttack] 对目标施加([1-9][0-9]?)层电流释放 (?:并使其获得([1-9][0-9]?)层充能 )? *$""")
    private val load = Regex("""^\[OnSucceedAttack] 自身每带有1级\[Charge]强度，下回合使自身获得1层\[Agility]与1层载荷 \(每个技能最多(<style="highlight">)?([1-9][0-9]?)(</style>)?层\)$""")
    private const val MARK = "[RetaliationBook]"
    private const val CN_MARK_APPLICATION = "- 回合结束时，对本回合对友方单位造成最高技能伤害的1名敌方单位施加报复对象 "
    private const val CN_MARK_REFERENCE = "- 攻击时，若主要目标带有报复对象 ，则使自身最终威力+1"
    private val selfEnvy = Regex("""^\[DefeatDuel] 下回合使自身获得([1-9][0-9]?)层嫉妒伤害强化 +$""")
    private val markHit = Regex("""^\[OnSucceedAttack] 若目标带有报复对象 ，则下回合对其施加([1-9][0-9]?)层(加算硬币弱化|嫉妒易损) +$""")
    private val teamDefense = Regex("""^\[WhenUse] 使全体友方单位获得([1-9][0-9]?)层忍耐 与([1-9][0-9]?)层防御等级提升 +$""")
    private val defenseAt = Regex("""^若自身的防御等级提升 层数不低于([1-9][0-9]?)层，则使本技能(的硬币威力\+([1-9][0-9]?)|的伤害\+([1-9][0-9]?)%|造成的伤害\+([1-9][0-9]?)%)$""")
    private val defensePer = Regex("""^自身每带有([1-9][0-9]?)层防御等级提升 ，使本技能的硬币威力\+([1-9][0-9]?)\(最多\+([1-9][0-9]?)\)$""")
    private const val TEAM_ENVY = "[StartBattle] 使仪表盘上位于自身两侧的友方单位获得1层嫉妒威力提升"
    private const val TEAM_ENVY_BONUS = "若受影响的行动槽中的技能为嫉妒属性，则使对应单位获得1层嫉妒伤害强化"

    fun prove(scope: String, source: String?, target: String): String? {
        if (source == target || (source?.length ?: 0) > 1024 || target.length > 1024) return null
        val src = source?.lines()
        val dst = target.lines()
        if (src != null && src.size != dst.size) return null
        if (scope.startsWith("@passive:")) return passive(src, dst, target)
        current.matchEntire(target)?.let {
            val (n, charge) = it.destructured
            val candidates = if (charge.isEmpty()) setOf(
                    "[OnSucceedAttack] Inflict $n [EmittedCurrent]",
                    "[OnSucceedAttack] 放出電流 ${n}を付与",
                    "[OnSucceedAttack] 방출 전류 $n 부여")
                else setOf(
                    "[OnSucceedAttack] Inflict $n [EmittedCurrent] and +$charge [Charge] Count",
                    "[OnSucceedAttack] 放出電流 ${n}を付与。対象の充電 回数を${charge}増加",
                    "[OnSucceedAttack] 방출 전류 $n 부여. 대상의 충전 횟수 $charge 증가")
            return target.replace("电流释放", "[EmittedCurrent]").replace("层充能 ", "层[Charge] ")
                .takeIf { source == null || source.trimEnd() in candidates }
        }
        load.matchEntire(target)?.let {
            val (open, n, close) = it.destructured
            if (open.isEmpty() != close.isEmpty()) return null
            val plain = Regex("""<style="highlight">([1-9][0-9]?)</style>""").replace(source.orEmpty()) { m -> m.groupValues[1] }.trimEnd()
            if (source == null || plain in setOf(
                    "[OnSucceedAttack] Gain 1 [Agility] and 1 [ChargeLoad] next turn for every [Charge] (max $n of each per Skill)",
                    "[OnSucceedAttack] [Charge]だけ次のターンに[Agility]1, [ChargeLoad]1を得る(スキル1回につき最大$n)",
                    "[OnSucceedAttack] [Charge]만큼 다음 턴에 [Agility] 1, [ChargeLoad] 1 얻음 (한 스킬당 최대 $n)"))
                return target.replace("载荷", "[ChargeLoad]")
            return null
        }
        selfEnvy.matchEntire(target)?.let {
            val (n) = it.destructured
            return target.replace("嫉妒伤害强化", "[VioletDamageUp]").takeIf { source == null || source.trimEnd() in setOf(
                "[DefeatDuel] Gain $n Envy DMG Up next turn",
                "[DefeatDuel] 次のターンに嫉妬ダメージ量増加 ${n}を得る",
                "[DefeatDuel] 다음 턴에 질투 피해량 증가 $n 얻음") }
        }
        markHit.matchEntire(target)?.let {
            val (n, name) = it.destructured
            val plus = name == "加算硬币弱化"
            val (id, en, jp, kr) = if (plus)
                listOf("PlusCoinValueDown", "Plus Coin Drop", "加算コイン弱化", "더하기 코인 약화")
            else listOf("VioletTakeDamageUp", "Envy Fragility", "嫉妬脆弱", "질투 취약")
            return target.replace("报复对象", MARK).replace(name,"[$id]").takeIf { source == null || source.trimEnd() in setOf(
                "[OnSucceedAttack] If target has Vengeance Mark, inflict $n $en next turn",
                "[OnSucceedAttack] 対象が仕返し対象 なら、次のターンに$jp ${n}を付与",
                "[OnSucceedAttack] 대상이 앙갚음 대상 이면, 다음 턴에 $kr $n 부여") }
        }
        return defendTeam(src, dst, target) ?: envyTeam(src, dst, target)
    }

    // The two lines corroborate one another: a canonical explicit link
    // establishes the later reference to the same effect in this exact leaf.
    private fun passive(source: List<String>?, target: List<String>, raw: String): String? {
        if (target.size != 3 || target[0] != CN_MARK_APPLICATION || target[1] != CN_MARK_REFERENCE) return null
        if (source != null) {
            val first = SkillRichKeywordEvidence.normalize(source[0])
            if (first !in setOf(
                    "- Apply $MARK to the unit that dealt the most Skill damage to an ally.",
                    "- ターン終了時、該当ターンに味方へスキルで最も多くダメージを与えた敵1名へ${MARK}を付与。",
                    "- 턴 종료 시 해당 턴에 아군에게 스킬로 가장 많이 피해를 준 적 1명에게 ${MARK}을 부여.")) return null
            if (source[1] !in setOf(
                    "- If the main target has Vengeance Mark, Final Power +1",
                    "- 攻撃時、メインターゲットが仕返し対象 なら最終威力が1増加",
                    "- 攻撃時、攻撃対象が仕返し対象 なら最終威力が1増加",
                    "- 공격 시 메인 공격 대상이 앙갚음 대상 인 경우 최종 위력 1 증가")) return null
        }
        return raw.replace(CN_MARK_APPLICATION, CN_MARK_APPLICATION.replace("报复对象", MARK))
            .replace(CN_MARK_REFERENCE, CN_MARK_REFERENCE.replace("报复对象", MARK))
    }

    private fun defendTeam(source: List<String>?, target: List<String>, raw: String): String? {
        if (target.size != 3) return null
        val (a,b) = teamDefense.matchEntire(target[0])?.destructured ?: return null
        if (source != null && source[0] !in setOf(
                "[WhenUse] Apply $a Defense Power Up and $b Defense Level Up to all allies",
                "[WhenUse] 全味方へ守備威力増加 $a, 防御レベル増加 ${b}を付与。",
                "[WhenUse] 모든 아군에게 수비 위력 증가 $a, 방어 레벨 증가 $b 부여.")) return null
        for (i in 1..2) {
            val line = target[i]
            val at = defenseAt.matchEntire(line)
            val per = defensePer.matchEntire(line)
            if (at == null && per == null) return null
            if (source == null) continue
            val options = if (at != null) {
                val (count, _, coin, damage, dealt) = at.destructured
                val dmg = damage.ifEmpty { dealt }
                if (coin.isNotEmpty()) setOf(
                    "At $count+ Defense Level Up, Coin Power +$coin",
                    "自分の防御レベル増加 が${count}以上なら、コイン威力 +$coin",
                    "자신의 방어 레벨 증가 가 $count 이상이면, 코인 위력 +$coin")
                else setOf(
                    "At $count+ Defense Level Up, deal +$dmg% damage",
                    "自分の防御レベル増加 が${count}以上なら、ダメージ量 +$dmg%",
                    "자신의 방어 레벨 증가 가 $count 이상이면, 피해량 +$dmg%")
            } else {
                val (count, bonus, cap) = per!!.destructured
                setOf("Coin Power +$bonus per $count Defense Level Up (Max $cap)",
                    "自分の防御レベル増加 ${count}につき、コイン威力 +$bonus(最大$cap)",
                    "자신의 방어 레벨 증가 $count 당 코인 위력 +$bonus (최대 $cap)")
            }
            if (source[i].trimEnd() !in options) return null
        }
        return raw.replace("忍耐","[Endurance]").replace("防御等级提升","[DefenseUp]")
    }

    private fun envyTeam(source: List<String>?, target: List<String>, raw: String): String? {
        if (target.size !in 1..2 || target[0].trimEnd() != TEAM_ENVY ||
            (target.size == 2 && target[1].trimEnd() != TEAM_ENVY_BONUS)) return null
        if (source != null) {
            if (source[0].trimEnd().removeSuffix(".") !in setOf(
                    "[StartBattle] Apply 1 Envy Power Up to 2 allies adjacent to this unit on the Dashboard",
                    "[StartBattle] 操作パネルにて、自分の両横の味方へ嫉妬威力増加 1を付与",
                    "[StartBattle] 조작 패널에서 자신의 양 옆의 아군에게 질투 위력 증가 1 부여")) return null
            if (source.size == 2 && source[1].trimEnd() !in setOf(
                    "Apply 1 Envy DMG Up as well when selecting Envy affinity Skills from the affected Skill Slots",
                    "該当スロットにて選択されるスキルが嫉妬属性なら、追加で嫉妬ダメージ量増加 1を付与",
                    "해당 슬롯에서 선택한 스킬이 질투 속성이면 추가로 질투 피해량 증가 1 부여")) return null
        }
        return raw.replace("嫉妒威力提升","[VioletResultUp]").replace("嫉妒伤害强化","[VioletDamageUp]")
    }
}
