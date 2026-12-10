package com.example.limbuszhcn.container

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test

class StatusLinkConservationTest {
    private fun entry(id: String, label: String) =
        TranslationIndexRecord("Localize/jp/JP_Bufs.json", id, "name", id, label, "@buf:$id")

    private val glossary = LegacyKeywordMarkup(listOf(
        entry("Vibration", "震颤"), entry("VibrationExplosion", "震颤引爆"),
        entry("Combustion", "烧伤"), entry("Charge", "充能"),
        entry("ChargeForceField", "充能力场"), entry("Vulnerable", "易损"),
        entry("Burst", "破裂"), entry("Laceration", "流血"), entry("Breath", "呼吸"),
        entry("Discard", "丢弃"),
        TranslationIndexRecord("Localize/jp/JP_BattleKeywords.json", "Bleeding", "name", "Bleeding", "流血", "@battle-keyword:Bleeding"),
        entry("SharedA", "同名特性"), entry("SharedB", "同名特性"), entry("SpecialBreath", "特殊呼吸")
    ))

    private val skills = "Localize/en/EN_Skills_Ego.json"
    private val gifts = "Localize/jp/JP_EGOgift_MirrorDungeon.json"

    private fun output(path: String, scope: String, field: String, source: String, target: String) =
        glossary.restoreLive(TranslationIndexRecord(path, "id", field, source, target, scope))

    @Test fun partialExistingLinksAndClauseOrderDoNotHideRemainingLinks() {
        assertEquals("12层[Charge] 、5层[Vulnerable] 、10级[Burst] 强度", output(
            skills, "@skill:2030321/level:4/coin:0/text:1", "desc",
            "Give 5 [Vulnerable], 10 [Burst], and +12 [Charge] Count to all allies",
            "12层[Charge] 、5层易损 、10级[Burst] 强度"))
    }

    @Test fun giftUpgradeFormattingAndNestedSourceLiteralAreIndependentOfLinks() {
        val styled = """<style="upgradeHighlight">1~2</style>点"""
        assertEquals("[Laceration] 强度或施加[Laceration] 层时，获得$styled[Breath] 强度",
            output(gifts, "@ego-gift:29195", "desc",
                """When inflicting [Laceration] Potency or Count of [Laceration], gain <style="upgradeHighlight">1<noparse>~</noparse>2</style> [Breath].""",
                "流血 强度或施加流血 层时，获得${styled}呼吸 强度"))
    }

    @Test fun authoredLinkIsIntactWhileAnotherStatusIsRestored() {
        val linked = """<sprite name="Vibration"><color=#AABBCC><u><link="Vibration">震颤</link></u></color>"""
        assertEquals("""<style="highlight">$linked</style> 、[Combustion] 强度""", output(
            skills, "@skill:2050411/level:4/coin:0/text:1", "desc",
            "Inflict [Vibration] equal to [Combustion].",
            """<style="highlight">$linked</style> 、烧伤 强度"""))
    }

    @Test fun unknownMarkupSharedAliasAndExcessCandidatesAreNotGuessed() {
        val unchanged = """<style="upgradeHighlight">强化</style>同名特性 、呼吸 强度，呼吸 强度"""
        assertEquals(unchanged, output(gifts, "@ego-gift:29195", "desc", "Gain [SharedA] and [Breath].", unchanged))
        val malformed = """<link="SharedA">呼吸 </link>"""
        assertEquals(malformed, output(gifts, "@ego-gift:29195", "desc", "Gain [Breath].", malformed))
        val wrong = """<style="upgradeHighlight">强化</style>[Charge] 层、呼吸 强度"""
        assertEquals(wrong, output(gifts, "@ego-gift:29195", "desc", "Gain [Breath].", wrong))
    }

    @Test fun suffixOfLongerTranslationIsNotAnIndependentLink() {
        val target = """<style="upgradeHighlight">强化</style>获得特殊呼吸 强度。"""
        assertEquals(target, output(gifts, "@ego-gift:29195", "desc", "Gain [Breath].", target))
    }

    @Test fun keywordModifyingSkillDoesNotTurnOrdinaryVerbIntoALink() {
        val target = """通过丢弃 技能丢弃 旧技能后，获得<style="upgradeHighlight">4</style>层"""
        assertEquals(target.replace("通过丢弃", "通过[Discard]"), output(gifts, "@ego-gift:19202", "desc",
            "[Discard]スキルを使用してそれを捨てたなら、4を得る", target))
    }

    @Test fun enrichedGiftMustSurviveExactPairedResourceAndModelRoute() {
        val source = "Gain [Breath] after the clash."
        val raw = """<style="upgradeHighlight">强化</style>：拼点后获得呼吸 强度"""
        val enriched = raw.replace("呼吸", "[Breath]")
        val scope = "@ego-gift:29195"
        fun json(desc: String) = JSONObject().put("dataList", JSONArray().put(
            JSONObject().put("id", 29195).put("desc", desc))).toString()
        val evidence = FreshSkillMerges()
        val result = TranslationJsonPairer.merge(gifts, json(source), json(raw), glossary, evidence::remember)!!
        assertEquals(enriched, JSONObject(result).getJSONArray("dataList").getJSONObject(0).getString("desc"))
        assertTrue(evidence.contains(scope, enriched, raw, "desc"))
        assertFalse(evidence.contains(scope, enriched, raw, "simpleDesc"))
        assertFalse(evidence.contains("@ego-gift:29196", enriched, raw, "desc"))
        val compiler = TranslationIndexCompiler()
        compiler.add(entry("Breath", "呼吸"))
        compiler.add(TranslationJsonPairer.pair(gifts, json(source), json(raw)).records.single())
        val index = compiler.compile("test", "0".repeat(64))
        assertEquals(enriched, index.contextualEntries["@legacy-skill-paired:$scope\u001fdesc\u001f$source"])
        assertEquals(raw, index.contextualEntries["@status-pair-raw:$scope\u001fdesc\u001f$source"])
        assertEquals(raw, index.contextualEntries["@status-pair-output:$scope\u001fdesc\u001f$enriched"])
        assertFalse(enriched in index.uniqueEntries.values)
    }
}
