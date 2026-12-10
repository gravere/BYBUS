package com.example.limbuszhcn.container

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ReportedPassiveKeywordTest {
    private data class Case(val id: Int, val raw: String, val rich: String, val sources: List<String>)

    @Test fun reportedPassiveLeavesKeepTheirTypedKeywordsAcrossResourceRoutes() {
        val cases = listOf(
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
                "진동 횟수가 가장 높은 아군 1명이 스킬 효과로 얻는 진동 횟수 +1"))
        )
        for (sample in cases) {
            val scope = "@passive:${sample.id}"
            val key = "$scope\u001fdesc"
            fun packet(desc: String) = JSONObject().put("dataList", JSONArray().put(
                JSONObject().put("id", sample.id).put("desc", desc).put("summary", desc)
            )).toString()
            val compiler = TranslationIndexCompiler()
            for ((locale, source) in listOf("en", "jp", "kr").zip(sample.sources)) {
                val path = "Localize/$locale/${locale.uppercase(java.util.Locale.ROOT)}_Passives.json"
                val rows = TranslationJsonPairer.pair(path, packet(source), packet(sample.raw)).records
                val row = rows.single { it.field == "desc" }
                assertEquals(sample.rich, LegacySkillKeywordProof.restore(row))
                assertEquals(sample.rich, LegacySkillKeywordProof.proveLiveOriginal(scope, source, sample.raw))
                assertEquals(sample.rich, LegacySkillKeywordProof.liveWitness(row.copy(source = sample.raw)))
                assertNull(CanonicalCachedKeywordProof.prove(row.copy(source = "$source\u0000"), true))
                assertNull(CanonicalCachedKeywordProof.prove(row.copy(translation = sample.raw + "。"), false))
                assertNull(CanonicalCachedKeywordProof.prove(row.copy(field = "summary"), false))
                assertNull(CanonicalCachedKeywordProof.prove(row.copy(stableId = "@passive:1999999"), false))
                assertTrue(LegacySkillKeywordProof.contradictsCachedWitness(row.copy(source = "$source!"), sample.rich))
                rows.forEach(compiler::add)
            }
            val index = compiler.compile("test", "a".repeat(64)).contextualEntries
            assertEquals(sample.rich, index[LegacySkillKeywordProof.CACHED_PROOF_PREFIX + "$key\u001f${sample.raw}"])
            val snapshot = ReleasedModelFields().apply { add("Localize/en/EN_Passives.json", packet(sample.raw)) }.fields()
            assertEquals(sample.raw, snapshot[key])
            assertEquals(sample.rich, snapshot[LegacySkillKeywordProof.LIVE_WITNESS_PREFIX + key])
            assertNull(snapshot[LegacySkillKeywordProof.LIVE_WITNESS_PREFIX + "$scope\u001fsummary"])
        }
    }
}
