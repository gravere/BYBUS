package com.example.limbuszhcn.container

import org.junit.Assert.*
import org.junit.Test

class AdditionalSkillEffectProofTest {
    @Test fun aeddCorrosionKeepsBothDistinctEffectsAndAmounts() {
        val text = "[OnSucceedAttack] 对目标施加15层电流释放 并使其获得7层充能 "
        val expected = "[OnSucceedAttack] 对目标施加15层[EmittedCurrent] 并使其获得7层[Charge] "
        val scope = "@skill:2120421/level:4/coin:0/text:0"
        for (original in listOf(
            "[OnSucceedAttack] Inflict 15 [EmittedCurrent] and +7 [Charge] Count",
            "[OnSucceedAttack] 放出電流 15を付与。対象の充電 回数を7増加",
            "[OnSucceedAttack] 방출 전류 15 부여. 대상의 충전 횟수 7 증가"
        )) {
            verify(scope, original, text, expected)
            assertFalse(LegacySkillKeywordProof.proveLiveOriginal(scope, original.replace("15", "16"), text)
                .orEmpty().contains("[EmittedCurrent]"))
        }
    }

    @Test fun chargeLoadKeepsVerifiedNumericStyleAndLeavesExistingTokensIntact() {
        val raw = """[OnSucceedAttack] 自身每带有1级[Charge]强度，下回合使自身获得1层[Agility]与1层载荷 (每个技能最多<style="highlight">3</style>层)"""
        val original = """[OnSucceedAttack] [Charge]だけ次のターンに[Agility]1, [ChargeLoad]1を得る(スキル1回につき最大<style="highlight">3</style>)"""
        val scope = "@skill:2110711/level:4/coin:0/text:1"
        verify(scope, original, raw, raw.replace("载荷", "[ChargeLoad]"))
        assertNull(LegacySkillKeywordProof.proveLiveOriginal(scope, original.replace("</style>", ""), raw))
        assertNull(LegacySkillKeywordProof.proveLiveOriginal(scope, original.replace("[ChargeLoad]", "[ChargeForceField]"), raw))
    }

    @Test fun retaliationRequiresTheMatchingExplicitLinkBeforeEnrichingAnImplicitReference() {
        val scope="@passive:1050711"
        val src = """- Apply <sprite name="RetaliationBook"><color=#e30000><u><link="RetaliationBook">Vengeance Mark</color></link></u> to the unit that dealt the most Skill damage to an ally.
- If the main target has Vengeance Mark, Final Power +1
- If there is another surviving ally from the Middle other than this unit, this unit and the surviving ally from the Middle with the least SP both heal 6 SP at every Turn End"""
        val raw = """- 回合结束时，对本回合对友方单位造成最高技能伤害的1名敌方单位施加报复对象${"  "}
- 攻击时，若主要目标带有报复对象 ，则使自身最终威力+1
- 若有除自身以外属于中指的人格存活，每回合结束时使自身与属于中指的人格中理智值最低的1名人格恢复6点理智值""".replace("对象  \n", "对象 \n")
        verify(scope, src, raw, raw.replace("报复对象", "[RetaliationBook]"))
        assertNull(LegacySkillKeywordProof.proveLiveOriginal(scope, src.replace("link=\"RetaliationBook\"", "link=\"Charge\""),raw))
        assertNull(LegacySkillKeywordProof.proveLiveOriginal(scope, src.replace("Power +1","Power +2"),raw))
    }

    @Test fun twoDefenseEffectsStayDistinctAcrossAllThresholds() {
        val scope="@skill:1120603/level:4"
        val src="""[WhenUse] Apply 2 Defense Power Up and 3 Defense Level Up to all allies
Coin Power +1 per 6 Defense Level Up (Max 3)
At 10+ Defense Level Up, deal +50% damage"""
        val raw=("""[WhenUse] 使全体友方单位获得2层忍耐 与3层防御等级提升|${" "}
自身每带有6层防御等级提升 ，使本技能的硬币威力+1(最多+3)
若自身的防御等级提升 层数不低于10层，则使本技能造成的伤害+50%""").replace("| ", " ")
        verify(scope, src, raw, raw.replace("忍耐", "[Endurance]").replace("防御等级提升", "[DefenseUp]"))
        assertFalse(LegacySkillKeywordProof.proveLiveOriginal(scope, src.replace("per 6", "per 3").replace("Max 3","Max 6"),raw)
            .orEmpty().contains("[Endurance]"))
    }

    @Test fun earlyUptieEnvyTargetRetainsTheSameScopedProof() {
        val raw = "[StartBattle] 使仪表盘上位于自身两侧的友方单位获得1层嫉妒威力提升 "
        verify("@skill:1050702/level:2",
            "[StartBattle] Apply 1 Envy Power Up to 2 allies adjacent to this unit on the Dashboard.",
            raw, raw.replace("嫉妒威力提升", "[VioletResultUp]"))
    }

    private fun verify(scope: String, source: String, raw: String, expected: String) {
        val row = TranslationIndexRecord("Skills.json", "", "desc", source, raw, scope)
        assertEquals(expected, LegacySkillKeywordProof.restore(row))
        assertEquals(expected, LegacySkillKeywordProof.liveWitness(row))
        assertEquals(expected, LegacySkillKeywordProof.proveLiveOriginal(scope, source, raw))
        val compiler=TranslationIndexCompiler()
        compiler.add(row)
        assertEquals(expected, compiler.compile("test", "a".repeat(64)).contextualEntries[
            LegacySkillKeywordProof.CACHED_PROOF_PREFIX + "$scope\u001fdesc\u001f$raw"])
    }
}
