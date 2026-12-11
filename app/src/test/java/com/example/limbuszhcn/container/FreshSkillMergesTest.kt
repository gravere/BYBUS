package com.example.limbuszhcn.container

import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FreshSkillMergesTest {
    private val scope = "@skill:1060201/level:2"
    private val source = "[WhenUse] Gain 2 [FreshTestKeyword]"
    private val raw = "[WhenUse] 获得2层测试词条 "
    private val rich = "[WhenUse] 获得2层[FreshTestKeyword] "
    private val path = "Localize/jp/JP_Skills.json"
    private val glossary = LegacyKeywordMarkup(listOf(
        TranslationIndexRecord("Localize/jp/JP_BattleKeywords.json", "test", "name",
            "Test keyword", "测试词条", "@battle-keyword:FreshTestKeyword")
    ))

    private fun resource(text: String) =
        """{"dataList":[{"id":1060201,"levelList":[{"level":2,"desc":${JSONObject.quote(text)}}]}]}"""

    @Test fun onlyAnActuallyPairedResourceCanProveTheExactCurrentScopedOutput() {
        val proof = FreshSkillMerges()
        assertFalse(proof.contains(scope, rich, raw))
        assertTrue(TranslationJsonPairer.merge(path, resource(source), resource(raw), glossary, proof::remember)!!
            .contains("[FreshTestKeyword]"))
        assertTrue(proof.contains(scope, rich, raw))
        assertFalse(proof.contains(scope, raw, raw))
        assertFalse(proof.contains(scope, rich + "!", raw))
        assertFalse(proof.contains(scope, rich, raw.trimEnd()))
        assertFalse(proof.contains("@skill:1060201/level:3", rich, raw))
        assertFalse(FreshSkillMerges().contains(scope, rich, raw))
    }

    @Test fun conflictingFreshProofDoesNotSelectAnAlternative() {
        val proof = FreshSkillMerges(1)
        val row = TranslationIndexRecord(path, "test", "desc", source, raw, scope)
        proof.remember(row, rich)
        proof.remember(row, rich + "!")
        assertFalse(proof.contains(scope, rich, raw))
        assertFalse(proof.contains(scope, rich + "!", raw))
        val different = row.copy(stableId = "@skill:1060201/level:3")
        proof.remember(different, rich)
        assertTrue(proof.contains(different.stableId!!, rich, raw))
        assertFalse(proof.contains(scope, rich, raw))
    }

    @Test fun aFullLocaleDoesNotEvictItsFirstSkillAndMemoryIsStillBounded() {
        val proof = FreshSkillMerges()
        val row = TranslationIndexRecord(path, "test", "desc", source, raw, scope)
        for (i in 0 until 4500) proof.remember(row.copy(stableId = "@skill:${1000000+i}/level:1"), rich)
        assertTrue(proof.contains("@skill:1000000/level:1", rich, raw))
        val tiny = FreshSkillMerges(8192, 600)
        tiny.remember(row, rich)
        assertTrue(tiny.contains(scope, rich, raw))
        tiny.remember(row.copy(stableId = "@skill:1060201/level:3"), rich)
        assertFalse(tiny.contains(scope, rich, raw))
        assertTrue(tiny.contains("@skill:1060201/level:3", rich, raw))
    }
}
