package com.example.limbuszhcn.container

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ReportedPassiveKeywordTest {
    private data class Case(val id: Int, val raw: String, val rich: String, val sources: List<String>, val table: String = "Passives")

    @Test fun reportedPassiveLeavesKeepTheirTypedKeywordsAcrossResourceRoutes() {
        val cases = listOf(
            Case(2080211, "拼点胜利时，对目标施加1层粉红丝带 。", "拼点胜利时，对目标施加1层[PinkRibbon_Ishmael] 。", listOf(
                "On Clash Win, inflict 1 [PinkRibbon_Ishmael]",
                "マッチ勝利時、桃色のリボン1を付与",
                "합 승리 시 분홍 리본 1 부여"), "Passive_Ego"),
            Case(1080701, "攻击命中带有[Vibration]的单位时，对其施加1层沉沦 。", "攻击命中带有[Vibration]的单位时，对其施加1层[Sinking] 。", listOf(
                "On Hit against a target that has [Vibration], inflict +1 Sinking Count",
                "[Vibration]がある対象に攻撃的中時、[Sinking]回数が1増加",
                "[Vibration]이 있는 대상에게 공격 적중 시 침잠 횟수 1 증가")),
            Case(1080721, "体力上限最低的1名友方单位攻击正面命中时，令其通过硬币效果对目标施加震颤 层数时额外施加1层沉沦 。", "体力上限最低的1名友方单位攻击正面命中时，令其通过硬币效果对目标施加[Vibration] 层数时额外施加1层[Sinking] 。", listOf(
                "When an ally that has the lowest Max HP hits with Heads Coins, they inflict +1 Sinking Count when inflicting Tremor Count on their target with Coin effects.",
                "体力最大値が最も低い味方が攻撃的中時に表面が出た場合、コイン効果で振動 回数を敵に付与するときに沈潜 回数1を付与",
                "최대 체력이 가장 낮은 아군이 공격 적중 시 앞면이 나온 경우, 코인 효과로 진동 횟수를 적에게 부여할 때 침잠 횟수 1 부여")),
            Case(1010501, "使敌方单位震颤引爆 时，每前移4点混乱阈值，对其施加1层[DefenseDown](每名敌方单位，每回合最多5层)", "使敌方单位[VibrationExplosion] 时，每前移4点混乱阈值，对其施加1层[DefenseDown](每名敌方单位，每回合最多5层)", listOf(
                "Upon triggering [VibrationExplosion] on an enemy, inflict 1 [DefenseDown] for every 4 Stagger Threshold raised (max 5 [DefenseDown] per enemy per turn)",
                "敵へ振動爆発 時に与える混乱区間前進4につき、[DefenseDown]1を付与 (ターンごとに、敵1名につき最大5)",
                "적에게 진동 폭발 시 입히는 흐트러짐 손상 4 당 [DefenseDown] 1 부여 (턴마다 적 1명당 최대 5)")),
            Case(1010521, "体力上限最低的1名友方单位使敌方单位震颤引爆 时，每前移4点混乱阈值，下回合对其施加1层[DefenseDown](每名敌方单位，每个回合最多3层)", "体力上限最低的1名友方单位使敌方单位[VibrationExplosion] 时，每前移4点混乱阈值，下回合对其施加1层[DefenseDown](每名敌方单位，每个回合最多3层)", listOf(
                "1 ally that has the lowest max HP: For every 4 Stagger Threshold raised by triggering [VibrationExplosion] on an enemy, inflict 1 [DefenseDown] next turn (max 3 [DefenseDown] per enemy per turn)",
                "体力最大値が最も低い味方1名が敵へ振動爆発 時に与える混乱区間前進4につき、次のターンに[DefenseDown]1を付与(1ターン につき、敵1名あたり最大3)",
                "최대 체력이 가장 낮은 아군 1명이 적에게 진동 폭발 시 입히는 흐트러짐 손상 4 당 다음 턴에 [DefenseDown] 1 부여 (턴마다 적 1명당 최대 3)")),
            Case(1110501, "使敌方单位震颤引爆 时，对其造成混乱阈值前移量30%的怠惰伤害(最多20。向下取整)", "使敌方单位[VibrationExplosion] 时，对其造成混乱阈值前移量30%的怠惰伤害(最多20。向下取整)", listOf(
                "Upon triggering Tremor Burst on an enemy, inflict 30% of Raised Stagger Threshold as Sloth damage (Max 20; rounded down)",
                "敵に振動爆発 時、混乱区間前進量の30%だけ怠惰属性ダメージを与える(最大20, 小数点切り捨て)",
                "적에게 진동 폭발 시 흐트러짐 손상의 30%만큼 나태 속성 피해를 입힘 (최대 20. 소수점 버림)")),
            Case(1100721, "令体力上限最高的1名友方单位通过攻击技能的技能或硬币效果使目标增加的震颤 强度额外+1级。", "令体力上限最高的1名友方单位通过攻击技能的技能或硬币效果使目标增加的[Vibration] 强度额外+1级。", listOf(
                "1 ally that has the most Max HP inflicts +1 Tremor with the effects of their Attack Skills/Coins",
                "体力最大値が最も高い味方1名が、攻撃スキルのスキル・コイン効果で敵に付与する振動 +1",
                "최대 체력이 가장 높은 아군 1명이 공격 스킬의 스킬, 코인 효과로 적에게 부여하는 진동 +1")),
            Case(1010101, "使仪表盘上位于自身之后的2名友方单位获得1层伤害强化 。", "使仪表盘上位于自身之后的2名友方单位获得1层[AttackDmgUp] 。", listOf(
                "Apply 1 [AttackDmgUp] to 2 allies placed after this unit on the Dashboard",
                "操作パネルにて、自分より後ろの味方2名にダメージ量増加 1を付与",
                "조작 패널에서 자신의 뒤에 있는 아군 2명에게 피해량 증가 1 부여")),
            Case(1010721, "[Breath]强度最高的1名友方单位暴击命中时，令其技能使目标增加的流血 强度额外+2级(每回合最多6次)", "[Breath]强度最高的1名友方单位暴击命中时，令其技能使目标增加的[Laceration] 强度额外+2级(每回合最多6次)", listOf(
                "On Crit, 1 ally that has the highest [Breath] inflicts +2 more [Laceration] Potency using its Skills (6 times per turn)",
                "[Breath]を最も多く保有する味方1名がクリティカル的中時、スキルで付与する出血 威力+2(1ターンにつき最大6回)",
                "[Breath]을 가장 많이 보유한 아군 1명이 크리티컬 적중 시 스킬로 부여하는 출혈 위력 +2 (턴 당 최대 6회)")),
            Case(1110521, "令震颤 层数最高的1名友方单位通过技能效果对自身施加的震颤 层数额外+1层", "令[Vibration] 层数最高的1名友方单位通过技能效果对自身施加的[Vibration] 层数额外+1层", listOf(
                "1 ally that has the most Tremor Count gains +1 more Tremor Count from Skill effects",
                "振動 回数が最も高い味方1名がスキル効果で得る振動 回数 +1",
                "진동 횟수가 가장 높은 아군 1명이 스킬 효과로 얻는 진동 횟수 +1")),
            Case(1010701, "技能暴击命中时使目标增加的流血 强度额外+2级(每回合最多6次)", "技能暴击命中时使目标增加的[Laceration] 强度额外+2级(每回合最多6次)", listOf(
                "On Crit, this unit inflicts +2 more [Laceration] Potency using its Skills (6 times per turn)",
                "クリティカル的中時、スキルで付与する出血 威力+2(1ターンにつき最大6回)",
                "크리티컬 적중 시 스킬로 부여하는 출혈 위력 +2 (턴 당 최대 6회)"), "Passives"),
            Case(1100701, "攻击正面命中时，若自身的震颤 层数不低于10层，则通过硬币效果使敌方单位增加的震颤 强度与对敌方单位施加的震颤 层数额外+1", "攻击正面命中时，若自身的[Vibration] 层数不低于10层，则通过硬币效果使敌方单位增加的[Vibration] 强度与对敌方单位施加的[Vibration] 层数额外+1", listOf(
                "On hit with Heads Coins at 10+ Tremor Count on self, Inflict +1 Tremor and Tremor Count with Coin effects.",
                "自分の振動 回数が10以上のとき、攻撃的中時に表面が出た場合、コイン効果で敵に付与する振動 と振動 回数 +1",
                "자신의 진동 횟수가 10 이상일 때 공격 적중 시 앞면이 나온 경우, 코인 효과로 적에게 부여하는 진동 과 진동 횟수 +1")),
            Case(1101001, "战斗开始时，使自身获得层数相当于自身震颤 层数的[DefenseUp](最多5层)", "战斗开始时，使自身获得层数相当于自身[Vibration] 层数的[DefenseUp](最多5层)", listOf(
                "At Combat Start, gain [DefenseUp] equal to [Vibration] Count on self (max 5)",
                "戦闘開始時、自分の[Vibration]回数だけ[DefenseUp]を得る(最大5)",
                "전투 시작 시, 자신의 진동 횟수만큼 [DefenseUp] 얻음 (최대 5)"), "Passives"),
            Case(2100111, "攻击命中时，若当前硬币的朝向与前一个硬币不同，则失去5点理智值，并在本回合获得1层伤害强化 。(每回合最多3次)", "攻击命中时，若当前硬币的朝向与前一个硬币不同，则失去5点理智值，并在本回合获得1层[AttackDmgUp] 。(每回合最多3次)", listOf(
                "If a Coin hits with a different side from the previous Coin of the same Skill, lose 5 SP and gain 1 [AttackDmgUp] this turn (3 times per turn)",
                "一つのスキルにて攻撃的中時、前に判定したコインと別の面のコインが出ると精神力を-5, このターンにダメージ量増加 1を得る(1ターンにつき最大3回)",
                "한 스킬에서 공격 적중 시 이전에 판정한 코인과 다른 면의 코인 나오면 정신력 -5, 이번 턴에 피해량 증가 1을 얻음 (턴 당 최대 3회)"), "Passive_Ego")
        )
        for (sample in cases) {
            val scope = "@passive:${sample.id}"
            val key = "$scope\u001fdesc"
            fun packet(desc: String) = JSONObject().put("dataList", JSONArray().put(
                JSONObject().put("id", sample.id).put("desc", desc).put("summary", desc)
            )).toString()
            val compiler = TranslationIndexCompiler()
            for ((locale, source) in listOf("en", "jp", "kr").zip(sample.sources)) {
                val path = "Localize/$locale/${locale.uppercase(java.util.Locale.ROOT)}_${sample.table}.json"
                val rows = TranslationJsonPairer.pair(path, packet(source), packet(sample.raw)).records
                val row = rows.single { it.field == "desc" }
                assertEquals(sample.rich, LegacySkillKeywordProof.restore(row))
                if(sample.id==2080211) {
                    assertNull(CanonicalCachedKeywordProof.prove(row.copy(source="On Clash Win, inflict 1 [PinkRibbon]"),true))
                    assertFalse(sample.rich.contains("[PinkRibbon]"))
                }
                assertEquals(sample.rich, LegacySkillKeywordProof.proveLiveOriginal(scope, source, sample.raw))
                assertEquals(sample.rich, LegacySkillKeywordProof.liveWitness(row.copy(source = sample.raw)))
                val merged = requireNotNull(TranslationJsonPairer.merge(path, packet(source),
                    packet(sample.raw), LegacyKeywordMarkup(emptyList())))
                val mergedLeaf = JSONObject(merged).getJSONArray("dataList").getJSONObject(0)
                assertEquals("$scope $locale", sample.rich, mergedLeaf.getString("desc"))
                assertEquals(sample.raw, mergedLeaf.getString("summary"))
                assertNull(CanonicalCachedKeywordProof.prove(row.copy(source = "$source\u0000"), true))
                assertNull(CanonicalCachedKeywordProof.prove(row.copy(translation = sample.raw + "。"), false))
                assertNull(CanonicalCachedKeywordProof.prove(row.copy(field = "summary"), false))
                assertNull(CanonicalCachedKeywordProof.prove(row.copy(stableId = "@passive:1999999"), false))
                assertNull(CanonicalCachedKeywordProof.prove(row.copy(stableId = "@skill:${sample.id}"), true))
                assertTrue(LegacySkillKeywordProof.contradictsCachedWitness(row.copy(source = "$source!"), sample.rich))
                rows.forEach(compiler::add)
            }
            val index = compiler.compile("test", "a".repeat(64)).contextualEntries
            assertEquals(sample.rich, index[LegacySkillKeywordProof.CACHED_PROOF_PREFIX + "$key\u001f${sample.raw}"])
            val snapshot = ReleasedModelFields().apply { add("Localize/en/EN_${sample.table}.json", packet(sample.raw)) }.fields()
            assertEquals(sample.raw, snapshot[key])
            assertEquals(sample.rich, snapshot[LegacySkillKeywordProof.LIVE_WITNESS_PREFIX + key])
            assertNull(snapshot[LegacySkillKeywordProof.LIVE_WITNESS_PREFIX + "$scope\u001fsummary"])
        }
    }
}
