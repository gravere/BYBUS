package com.example.limbuszhcn.container

import org.junit.Assert.assertEquals
import org.junit.Test

class CanonicalExplicitSkillProofTest {
    private fun name(id:String, alias:String)=TranslationIndexRecord("JP_Bufs.json",id,"name","original",alias,"@buf:$id")
    @Test fun sameLineCanonicalRichLinkComplementsTheExistingTokensAndRetainsNumericStyle() {
        val glossary=LegacyKeywordMarkup(listOf(name("ProofA","验证词"), name("ProofB","高级验证词")))
        val link="""<sprite name="ProofA"><color=#f8c200><u><link="ProofA">Proof Name</color></link></u>"""
        val src="[OnSucceedAttack] Inflict 5 $link and preserve [AlreadyLinked]"
        val raw="""[OnSucceedAttack] 施加<style="highlight">5</style>层验证词 并保留[AlreadyLinked]"""
        val row=TranslationIndexRecord("Skills.json","","desc",src,raw,"@skill:2040211/level:4/coin:0/text:3")
        assertEquals(raw.replace("验证词","[ProofA]"),glossary.restoreLive(row))
        for (bad in listOf(
            row.copy(source=src.replace("5", "6")),
            row.copy(source=src.replace("link=\"ProofA\"", "link=\"ProofB\"")),
            row.copy(source=src.replace("</u>", "")),
            row.copy(source=src.replace("[OnSucceedAttack]", "[EnemyKill]")),
            row.copy(source=src.replace("preserve", "preserve next turn")),
            row.copy(translation=raw.replace("验证词", "高级验证词")),
            row.copy(field="summary"),
            row.copy(stableId=null))) {
            assertEquals(bad.translation,glossary.restoreLive(bad))
        }
        val ambiguous=LegacyKeywordMarkup(listOf(name("ProofA","验证词"),name("ProofB","验证词")))
        assertEquals(raw,ambiguous.restoreLive(row))
    }
    @Test fun officialBalancedAndEmptyHighlightTagsAreKeptByteForByte() {
        val policy=LegacyKeywordMarkup(listOf(name("Charge","充能"),name("DimensionRift","次元裂痕"),
            name("RedApricotBlossom","红梅"),name("TakeHpHealReduce","体力恢复降低")))
        val src="""[OnSucceedAttack] <style="highlight">If [Charge] Count was spent, inflict 3 [DimensionRift]</style>"""
        val raw="""[OnSucceedAttack] <style="highlight">若消耗了充能 层数，则对目标施加3层次元裂痕 </style>"""
        val row=TranslationIndexRecord("Skills.json","","desc",src,raw,"@skill:2010411/level:3/coin:0/text:0")
        assertEquals(raw.replace("充能","[Charge]").replace("次元裂痕","[DimensionRift]"),policy.restoreLive(row))
        val red="""[CriticalOnSucceedAttack] Inflict 2 [RedApricotBlossom]<style="highlight"></style>"""
        val redRaw="""[CriticalOnSucceedAttack] 对目标施加2层红梅 <style="highlight"></style>"""
        assertEquals(redRaw.replace("红梅","[RedApricotBlossom]"),policy.restoreLive(
            row.copy(source=red,translation=redRaw,stableId="@skill:1020802/level:4/coin:1/text:1")))
        for (bad in listOf(
            row.copy(source=src.replace("</style>","")),
            row.copy(translation=raw.replace("highlight","foreign")),
            row.copy(translation=raw.replace("若","<技能>若")),
            row.copy(translation=raw.replace("若","<style=\"highlight\">若").replace("</style>","</style></style>")),
            row.copy(source=src.replace("3","4")),
            row.copy(source=src.replace("OnSucceedAttack","EnemyKill"))
        )) assertEquals(bad.translation,policy.restoreLive(bad))
    }

    @Test fun officialAlternateLinkCloseOrderIsRecognizedButDuplicateCloseIsNot() {
        val policy=LegacyKeywordMarkup(listOf(name("HitDamageUp","打击伤害强化")))
        val link="""<sprite name="HitDamageUp"><color=#f8c200><u><link="HitDamageUp">Blunt DMG Up</link></u></color>"""
        val src="Gain $link next turn based on the damage that this unit took this turn."
        val raw="根据本回合自身受到的伤害，下回合使自身获得相应层数的打击伤害强化 。"
        val row=TranslationIndexRecord("Passives.json","","desc",src,raw,"@passive:1090701")
        assertEquals(raw.replace("打击伤害强化","[HitDamageUp]"),policy.restoreLive(row))
        assertEquals(raw,policy.restoreLive(row.copy(source=src.replace("</color>","</color></color>"))))
        assertEquals(raw,policy.restoreLive(row.copy(source=src.replace("link=\"HitDamageUp\"","link=\"Charge\""))))
        val altered=src.replace("Gain", "If 2, gain").replace("this turn.","this turn. Cap 3")
        val numbers=raw.replace("根据","3层根据").replace("相应层数","2层")
        assertEquals(numbers,policy.restoreLive(row.copy(source=altered,translation=numbers)))
    }
}
