package com.example.limbuszhcn.container

import org.junit.Assert.*
import org.junit.Test

class LegacyKeywordMarkupTest {
    @Test fun liveResourceMergeRestoresMarkupWithTheSameSourceIdentity() {
        val restore=LegacyKeywordMarkup(listOf(keyword("Charge","充能")))
        val merged=TranslationJsonPairer.merge("Localize/en/EN_Skills_personality-01.json",
            """{"dataList":[{"id":1010601,"levelList":[{"level":4,"desc":"Gain 2 [Charge] Count"}]}]}""",
            """{"dataList":[{"id":1010601,"levelList":[{"level":4,"desc":"获得2层充能 "}]}]}""",restore)
        assertTrue(merged!!.contains("获得2层[Charge] "))
    }
    private fun keyword(id:String,name:String)=TranslationIndexRecord("en/EN_BattleKeywords.json",id,"name",id,name,"@battle-keyword:$id")
    private fun desc(source:String,translation:String)=TranslationIndexRecord("en/EN_Skills_personality-01.json","1010601/levelList/4","desc",source,translation,"@skill:1010601:4")
    @Test fun originalIdsRestoreOldIdentityKeywordsBeforeGameFormatter() {
        val source="[WhenUse] Gain +2 [Charge] Count\nAt 10+ [Charge] Count, Coin Power +2"
        val record=desc(source,"[WhenUse] 使自身获得2层充能 \n若自身的充能 层数不低于10层，则使本技能的硬币威力+2")
        val index=TranslationIndexCompiler().apply{add(record);add(keyword("Charge","充能"))}.compile("v","hash")
        assertEquals("[WhenUse] 使自身获得2层[Charge] \n若自身的[Charge] 层数不低于10层，则使本技能的硬币威力+2",index.uniqueEntries[source])
    }
    @Test fun sameChineseNameUsesOnlyIdsFromThisDescription() {
        val restore=LegacyKeywordMarkup(listOf(keyword("Bleeding","流血"),keyword("Laceration","流血")))
        assertEquals("使目标增加2级[Laceration] 强度",restore.restore(desc("Inflict 2 [Laceration]","使目标增加2级流血 强度")).translation)
        val ambiguous=desc("[Bleeding] [Laceration]","流血 流血 ")
        assertEquals(ambiguous,restore.restore(ambiguous))
    }
    @Test fun preservedMarkupNamesOtherWordsAndUnrelatedIds() {
        val restore=LegacyKeywordMarkup(listOf(keyword("Charge","充能"),keyword("Burst","破裂")))
        val sample=desc("[Charge]", "[Charge] 充能强度 破裂 充能 ")
        assertEquals("[Charge] 充能强度 破裂 [Charge] ",restore.restore(sample).translation)
        assertEquals(restore.restore(sample),restore.restore(restore.restore(sample)))
        assertEquals(sample.copy(field="name"),restore.restore(sample.copy(field="name")))
        val linked=desc("[Charge]","<link=Charge>充能 </link>")
        assertEquals(linked,restore.restore(linked))
    }
}
