package com.example.limbuszhcn.container

import org.junit.Assert.*
import org.junit.Test

class SkillEffectClauseProofTest {
    private fun record(id:String, original:String, raw:String)=TranslationIndexRecord("Skills.json","", "desc",original,raw,id)
    @Test fun heathcliffAndMeursaultShareCountedGrammarAcrossOriginalLanguages() {
        val heath="@skill:1070102/level:4"
        val dual="[WhenUse] 下回合使自身获得1层强壮 与1层伤害强化 "
        val expected="[WhenUse] 下回合使自身获得1层[Enhancement] 与1层[AttackDmgUp] "
        for(source in listOf("[WhenUse] Gain 1 Attack Power Up and Damage Up next turn",
            "[WhenUse] 次のターンに攻撃威力増加、ダメージ量増加 1を得る",
            "[WhenUse] 다음 턴에 공격 위력 증가, 피해량 증가 1 얻음")) {
            val row=record(heath,source,dual)
            assertEquals(expected,LegacySkillKeywordProof.restore(row))
            assertEquals(expected,LegacySkillKeywordProof.liveWitness(row))
            assertEquals(expected,LegacySkillKeywordProof.proveLiveOriginal(heath,source,dual))
            assertNull(LegacySkillKeywordProof.proveLiveOriginal(heath,source.replace("1","2"),dual))
            assertNull(LegacySkillKeywordProof.proveLiveOriginal(heath,source.replace("[WhenUse]","[EnemyKill]"),dual))
        }
        val single="[WhenUse] 下回合使自身获得3层忍耐 "
        val end="[WhenUse] 下回合使自身获得3层[Endurance] "
        for(src in listOf("Gain 3 Defense Power Up next turn","次のターンに守備威力増加 3を得る","다음 턴에 수비 위력 증가 3 얻음"))
            assertEquals(end,LegacySkillKeywordProof.restore(record("@skill:1050102/level:2","[WhenUse] $src",single)))
        assertNull(LegacySkillKeywordProof.restore(record(heath,"[WhenUse] Gain 1 Attack Power Up and Damage Up next turn",dual.replace("与1","与2"))))
    }
    @Test fun calendarUsesExactCorrosionLeafAndKeepsExistingFormatting() {
        val bound="@skill:2100221/level:4/coin:0/text:0"
        val raw="[EnemyKillFail] 下回合使自身增加10级流血 强度"
        val rich="[EnemyKillFail] 下回合使自身增加10级[Laceration] 强度"
        for(src in listOf("[EnemyKillFail] Gain 10 [Laceration] next turn","[EnemyKillFail] 次のターンに出血 10を得る","[EnemyKillFail] 다음 턴에 출혈 10 얻음")) {
            assertEquals(rich,LegacySkillKeywordProof.proveLiveOriginal(bound,src,raw))
            assertNull(LegacySkillKeywordProof.proveLiveOriginal(bound,src.replace("10","11"),raw))
        }
        assertNull(LegacySkillKeywordProof.proveLiveOriginal("@skill:2100521/level:4/coin:0/text:0","[EnemyKillFail] 다음 턴에 출혈 10 얻음",raw))
        val awake="@skill:2100211/level:4/coin:0/text:0"
        assertEquals("[EnemyKill] 下回合使自身获得1层[Enhancement] ",
            LegacySkillKeywordProof.proveLiveOriginal(awake,"[EnemyKill] 次のターンに攻撃威力増加1を得る","[EnemyKill] 下回合使自身获得1层强壮 "))
    }
    @Test fun lowercasePassiveGainRetainsTheCanonicalDefenseLevelEffect() {
        val raw="战斗开始时，若自身被不低于2个技能指定为目标，则使自身获得2层防御等级提升 。"
        val src="If targeted by 2 or more attacks at the start of the combat phase, gain 2 Defense Level Up."
        assertEquals(raw.replace("防御等级提升","[DefenseUp]"),
            LegacySkillKeywordProof.proveLiveOriginal("@passive:1120601",src,raw))
        assertNull(LegacySkillKeywordProof.proveLiveOriginal("@passive:1120601",src.replace("Defense Level Up","Defense Power Up"),raw))
    }
}
