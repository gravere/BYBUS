package com.example.limbuszhcn.container

import org.junit.Test
import org.junit.Assert.*

class RoseateCorrosionKeywordTest {
    @Test fun allCorrosionCoinLeavesKeepTheirExactEffectAcrossLocales() {
        data class Sample(val scope:String,val source:String,val raw:String,val expected:String)
        val samples=listOf(
            Sample("@skill:2080221/level:1/coin:1/text:0","[OnSucceedAttack] Inflict 4 Offense Level Down","[OnSucceedAttack] 对目标施加4层攻击等级降低 ","[OnSucceedAttack] 对目标施加4层[AttackDown] "),
            Sample("@skill:2080221/level:1/coin:1/text:1","[OnSucceedAttack] Inflict 2 [Paralysis]","[OnSucceedAttack] 对目标施加2层麻痹 ","[OnSucceedAttack] 对目标施加2层[Paralysis] "),
            Sample("@skill:2080221/level:1/coin:1/text:2","[OnSucceedAttackHead] Inflict 4 [Binding] next turn","[OnSucceedAttackHead] 下回合对目标施加4层束缚 ","[OnSucceedAttackHead] 下回合对目标施加4层[Binding] "),
            Sample("@skill:2080221/level:3/coin:1/text:0","[OnSucceedAttack] Inflict 7 Offense Level Down","[OnSucceedAttack] 对目标施加7层攻击等级降低 ","[OnSucceedAttack] 对目标施加7层[AttackDown] "),
            Sample("@skill:2080221/level:3/coin:1/text:1","[OnSucceedAttack] Inflict 3 [Paralysis]","[OnSucceedAttack] 对目标施加3层麻痹 ","[OnSucceedAttack] 对目标施加3层[Paralysis] "),
            Sample("@skill:2080221/level:3/coin:1/text:2","[OnSucceedAttack] Inflict 4 [Binding] next turn","[OnSucceedAttack] 下回合对目标施加4层束缚 ","[OnSucceedAttack] 下回合对目标施加4层[Binding] "),
            Sample("@skill:2080221/level:4/coin:1/text:0","[OnSucceedAttack] Inflict 10 Offense Level Down","[OnSucceedAttack] 对目标施加10层攻击等级降低 ","[OnSucceedAttack] 对目标施加10层[AttackDown] "),
            Sample("@skill:2080221/level:4/coin:1/text:1","[OnSucceedAttack] Inflict 5 [Paralysis]","[OnSucceedAttack] 对目标施加5层麻痹 ","[OnSucceedAttack] 对目标施加5层[Paralysis] "),
            Sample("@skill:2080221/level:4/coin:1/text:2","[OnSucceedAttack] Inflict 5 [Binding] next turn","[OnSucceedAttack] 下回合对目标施加5层束缚 ","[OnSucceedAttack] 下回合对目标施加5层[Binding] "),
            Sample("@skill:2080221/level:1/coin:1/text:0","[OnSucceedAttack] 攻撃レベル減少 4を付与","[OnSucceedAttack] 对目标施加4层攻击等级降低 ","[OnSucceedAttack] 对目标施加4层[AttackDown] "),
            Sample("@skill:2080221/level:1/coin:1/text:1","[OnSucceedAttack] 麻痺 2を付与","[OnSucceedAttack] 对目标施加2层麻痹 ","[OnSucceedAttack] 对目标施加2层[Paralysis] "),
            Sample("@skill:2080221/level:1/coin:1/text:2","[OnSucceedAttackHead] 次のターンに束縛 4を付与","[OnSucceedAttackHead] 下回合对目标施加4层束缚 ","[OnSucceedAttackHead] 下回合对目标施加4层[Binding] "),
            Sample("@skill:2080221/level:3/coin:1/text:0","[OnSucceedAttack] 攻撃レベル減少 7を付与","[OnSucceedAttack] 对目标施加7层攻击等级降低 ","[OnSucceedAttack] 对目标施加7层[AttackDown] "),
            Sample("@skill:2080221/level:3/coin:1/text:1","[OnSucceedAttack] 麻痺 3を付与","[OnSucceedAttack] 对目标施加3层麻痹 ","[OnSucceedAttack] 对目标施加3层[Paralysis] "),
            Sample("@skill:2080221/level:3/coin:1/text:2","[OnSucceedAttack] 次のターンに束縛 4を付与","[OnSucceedAttack] 下回合对目标施加4层束缚 ","[OnSucceedAttack] 下回合对目标施加4层[Binding] "),
            Sample("@skill:2080221/level:4/coin:1/text:0","[OnSucceedAttack] 攻撃レベル減少 10を付与","[OnSucceedAttack] 对目标施加10层攻击等级降低 ","[OnSucceedAttack] 对目标施加10层[AttackDown] "),
            Sample("@skill:2080221/level:4/coin:1/text:1","[OnSucceedAttack] 麻痺 5を付与","[OnSucceedAttack] 对目标施加5层麻痹 ","[OnSucceedAttack] 对目标施加5层[Paralysis] "),
            Sample("@skill:2080221/level:4/coin:1/text:2","[OnSucceedAttack] 次のターンに束縛 5を付与","[OnSucceedAttack] 下回合对目标施加5层束缚 ","[OnSucceedAttack] 下回合对目标施加5层[Binding] "),
            Sample("@skill:2080221/level:1/coin:1/text:0","[OnSucceedAttack] 공격 레벨 감소 4 부여","[OnSucceedAttack] 对目标施加4层攻击等级降低 ","[OnSucceedAttack] 对目标施加4层[AttackDown] "),
            Sample("@skill:2080221/level:1/coin:1/text:1","[OnSucceedAttack] 마비 2 부여","[OnSucceedAttack] 对目标施加2层麻痹 ","[OnSucceedAttack] 对目标施加2层[Paralysis] "),
            Sample("@skill:2080221/level:1/coin:1/text:2","[OnSucceedAttackHead] 다음 턴에 속박 4 부여","[OnSucceedAttackHead] 下回合对目标施加4层束缚 ","[OnSucceedAttackHead] 下回合对目标施加4层[Binding] "),
            Sample("@skill:2080221/level:3/coin:1/text:0","[OnSucceedAttack] 공격 레벨 감소 7 부여","[OnSucceedAttack] 对目标施加7层攻击等级降低 ","[OnSucceedAttack] 对目标施加7层[AttackDown] "),
            Sample("@skill:2080221/level:3/coin:1/text:1","[OnSucceedAttack] 마비 3 부여","[OnSucceedAttack] 对目标施加3层麻痹 ","[OnSucceedAttack] 对目标施加3层[Paralysis] "),
            Sample("@skill:2080221/level:3/coin:1/text:2","[OnSucceedAttack] 다음 턴에 속박 4 부여","[OnSucceedAttack] 下回合对目标施加4层束缚 ","[OnSucceedAttack] 下回合对目标施加4层[Binding] "),
            Sample("@skill:2080221/level:4/coin:1/text:0","[OnSucceedAttack] 공격 레벨 감소 10 부여","[OnSucceedAttack] 对目标施加10层攻击等级降低 ","[OnSucceedAttack] 对目标施加10层[AttackDown] "),
            Sample("@skill:2080221/level:4/coin:1/text:1","[OnSucceedAttack] 마비 5 부여","[OnSucceedAttack] 对目标施加5层麻痹 ","[OnSucceedAttack] 对目标施加5层[Paralysis] "),
            Sample("@skill:2080221/level:4/coin:1/text:2","[OnSucceedAttack] 다음 턴에 속박 5 부여","[OnSucceedAttack] 下回合对目标施加5层束缚 ","[OnSucceedAttack] 下回合对目标施加5层[Binding] "),
        )
        for(s in samples) {
            assertEquals(s.scope+" "+s.source,s.expected,LegacySkillKeywordProof.proveLiveOriginal(s.scope,s.source,s.raw))
        }
    }
}
