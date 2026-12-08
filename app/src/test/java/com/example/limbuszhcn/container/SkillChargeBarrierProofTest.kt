package com.example.limbuszhcn.container

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SkillChargeBarrierProofTest {
    private val barrier = "[ChargeForceField]"
    private fun rich(label: String) =
        """<sprite name="ChargeForceField"><color=#f8c200><u><link="ChargeForceField">$label</color></link></u>"""

    @Test fun exactOfficialPlainKillEffectRestoresBothUptiesAndThreeLocales() {
        for ((level, amount) in listOf(3 to 3, 4 to 5)) {
            val scope = "@skill:1010603/level:$level/coin:2/text:2"
            val target = "[EnemyKill] 使自身获得${amount}层充能力场 "
            for (source in listOf("[EnemyKill] Gain $amount $barrier",
                "[EnemyKill] 充電力場 ${amount}を得る", "[EnemyKill] 충전 역장 $amount 얻음")) {
                checkProof(scope, source, target, target.replace("充能力场", barrier))
            }
        }
    }

    @Test fun exactOfficialConditionalRichEffectRestoresTheBarrierAndChargeCost() {
        for ((level, amount) in listOf(3 to 5, 4 to 7)) {
            val scope = "@skill:1040503/level:$level/coin:3/text:0"
            val target = "[EnemyKill] 若使用本技能时消耗了15层充能 ，则使自身与除自身以外随机1名友方单位获得${amount}层充能力场 "
            val sources = listOf(
                "[EnemyKill] If the skill consumed 15 Charge Count upon use, apply $amount ${rich("Charge Barrier")} to self and 1 other ally",
                "[EnemyKill] スキル使用時に充電 回数を15消耗したなら、自分と自分を除くランダムな味方1名へ${rich("充電力場")}を${amount}付与",
                "[EnemyKill] 스킬 사용시 충전 횟수를 15 소모했다면, 자신과 자신을 제외한 무작위 아군 1명에게 ${rich("충전 역장")} $amount 부여"
            )
            for (source in sources) {
                checkProof(scope, source, target, target.replace("充能 ", "[Charge] ").replace("充能力场", barrier))
                assertNull(LegacySkillKeywordProof.proveLiveOriginal(scope, source.replace("15", "16"), target))
                assertNull(LegacySkillKeywordProof.proveLiveOriginal(scope, source.replace("link=\"ChargeForceField\"", "link=\"Charge\""), target))
                assertNull(LegacySkillKeywordProof.proveLiveOriginal(scope, source.replace("</link>", ""), target))
                assertNull(LegacySkillKeywordProof.proveLiveOriginal(scope, source.replace("<u>", "<b>"), target))
                assertNull(LegacySkillKeywordProof.proveLiveOriginal(scope, source, target.replace("${amount}层充能力场", "8层充能力场")))
                assertNull(LegacySkillKeywordProof.proveLiveOriginal(scope, source, target.replace("随机1名", "随机2名")))
            }
        }
    }

    private fun checkProof(scope: String, source: String, raw: String, expected: String) {
        val row = TranslationIndexRecord("Skills.json", "", "desc", source, raw, scope)
        assertEquals(expected, LegacySkillKeywordProof.restore(row))
        assertEquals(expected, LegacySkillKeywordProof.liveWitness(row))
        assertEquals(expected, LegacySkillKeywordProof.proveLiveOriginal(scope, source, raw))
        assertNull(LegacySkillKeywordProof.proveLiveOriginal("@unscoped:1010603/level:3/coin:2/text:2", source, raw))
        assertNull(LegacySkillKeywordProof.proveLiveOriginal(scope, source.replace("[EnemyKill]", "[WhenUse]"), raw))
        val compiler = TranslationIndexCompiler()
        val key = scope.removePrefix("@skill:").split('/')
        val id = key[0].toInt()
        val level = key[1].substringAfter(':').toInt()
        val coin = key[2].substringAfter(':').toInt()
        val description = key[3].substringAfter(':').toInt()
        fun json(text: String): String {
            val coins = JSONArray()
            repeat(coin + 1) { pos ->
                val descriptions = JSONArray()
                if (pos == coin) repeat(description + 1) { i ->
                    descriptions.put(JSONObject().put("desc", if (i == description) text else "stub"))
                }
                coins.put(JSONObject().put("coindescs", descriptions))
            }
            return JSONObject().put("dataList", JSONArray().put(JSONObject().put("id", id)
                .put("levelList", JSONArray().put(JSONObject().put("level", level).put("coinlist", coins))))).toString()
        }
        val sinner = ((id / 10000) % 100).toString().padStart(2, '0')
        val path = "Localize/jp/JP_Skills_personality-$sinner.json"
        val proof = FreshSkillMerges()
        val merged = TranslationJsonPairer.merge(path, json(source), json(raw), LegacyKeywordMarkup(emptyList()), proof::remember)
        assertNotNull(merged)
        assertTrue(proof.contains(scope, expected, raw))
        TranslationJsonPairer.pair(path, json(source), json(raw)).records.forEach(compiler::add)
        assertEquals(expected, compiler.compile("test", "a".repeat(64)).contextualEntries[
            LegacySkillKeywordProof.CACHED_PROOF_PREFIX + "$scope\u001fdesc\u001f$raw"])
    }
}
