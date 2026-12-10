package com.example.limbuszhcn.container

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ScopedSkillSummaryTest {
    private data class Case(val id: Int, val level: Int, val coin: Int, val raw: String,
                            val rich: String, val sources: List<String>) {
        val scope = "@skill:$id/level:$level/coin:$coin/text:0"
        fun packet(summary: String) = JSONObject().put("dataList", JSONArray().put(
            JSONObject().put("id", id).put("levelList", JSONArray().put(
                JSONObject().put("level", level).put("coinlist", JSONArray().apply {
                    repeat(coin) { put(JSONObject().put("coindescs", JSONArray())) }
                    put(JSONObject().put("coindescs", JSONArray().put(
                        JSONObject().put("summary", summary))))
                })
            ))
        )).toString()
    }

    @Test fun b506SummariesKeepExactScopedLinksInCompiledLiveAndFreshOutputs() {
        val cases = listOf(
            Case(1050503, 3, 3, "[OnSucceedAttack] 使目标[VibrationExplosion]，并使目标的震颤 层数减少3层。消耗充能 层数，并使混乱阈值的前移量增加", "[OnSucceedAttack] 使目标[VibrationExplosion]，并使目标的[Vibration] 层数减少3层。消耗[Charge] 层数，并使混乱阈值的前移量增加", listOf(
                "[OnSucceedAttack] Trigger [VibrationExplosion], then reduce [Vibration] Count by 3; Spend Charge Count to further raise Stagger Threshold",
                "[OnSucceedAttack] [VibrationExplosion]。振動 回数が3減少。充電 回数を消耗し、混乱区間前進量が増加",
                "[OnSucceedAttack] [VibrationExplosion]. 진동 횟수 3 감소. 충전 횟수를 소모하여 흐트러짐 피해량이 증가")),
            Case(1050503, 4, 3, "[OnSucceedAttack] 使目标[VibrationExplosion]，并使目标的震颤 层数减少3层。消耗充能 层数，并使混乱阈值的前移量增加", "[OnSucceedAttack] 使目标[VibrationExplosion]，并使目标的[Vibration] 层数减少3层。消耗[Charge] 层数，并使混乱阈值的前移量增加", listOf(
                "[OnSucceedAttack] Trigger [VibrationExplosion], then reduce [Vibration] Count by 3; Spend Charge Count to further raise Stagger Threshold",
                "[OnSucceedAttack] [VibrationExplosion]。振動 回数が3減少。充電 回数を消耗し、混乱区間前進量が増加",
                "[OnSucceedAttack] [VibrationExplosion]. 진동 횟수 3 감소. 충전 횟수를 소모하여 흐트러짐 피해량이 증가")),
            Case(1090502, 1, 1, "[OnSucceedAttack] 使目标震颤引爆 。\n满足条件时重复使用本硬币。重复使用时，使目标额外增加2级震颤 强度。\n第2次重复使用时，使目标震颤引爆 ，并使目标的震颤 层数减少", "[OnSucceedAttack] 使目标[VibrationExplosion] 。\n满足条件时重复使用本硬币。重复使用时，使目标额外增加2级[Vibration] 强度。\n第2次重复使用时，使目标[VibrationExplosion] ，并使目标的[Vibration] 层数减少", listOf(
                "[OnSucceedAttack] Trigger [VibrationExplosion].\nReuse Coin if conditions are met; Inflict +2 [Vibration] if reused.\nIf the Coin is reused twice, trigger [VibrationExplosion], then reduce [Vibration] Count",
                "[OnSucceedAttack] 振動爆発。\n条件を満たした場合にコインを再使用。再使用時、付与する振動 +2。\n2回再使用時に振動爆発し、振動 回数が減少",
                "[OnSucceedAttack] 진동 폭발.\n조건 만족 시 코인 재사용. 재사용 시 부여 진동 +2.\n2회 재사용 시 진동 폭발 후 진동 횟수 감소")),
            Case(1090502, 2, 1, "[OnSucceedAttack] 使目标震颤引爆 。\n满足条件时重复使用本硬币。重复使用时，使目标额外增加2级震颤 强度。\n第2次重复使用时，使目标震颤引爆 ，并使目标的震颤 层数减少", "[OnSucceedAttack] 使目标[VibrationExplosion] 。\n满足条件时重复使用本硬币。重复使用时，使目标额外增加2级[Vibration] 强度。\n第2次重复使用时，使目标[VibrationExplosion] ，并使目标的[Vibration] 层数减少", listOf(
                "[OnSucceedAttack] Trigger [VibrationExplosion].\nReuse Coin if conditions are met; Inflict +2 [Vibration] if reused.\nIf the Coin is reused twice, trigger [VibrationExplosion], then reduce [Vibration] Count",
                "[OnSucceedAttack] 振動爆発。\n条件を満たした場合にコインを再使用。再使用時、付与する振動 +2。\n2回再使用時に振動爆発し、振動 回数が減少",
                "[OnSucceedAttack] 진동 폭발.\n조건 만족 시 코인 재사용. 재사용 시 부여 진동 +2.\n2회 재사용 시 진동 폭발 후 진동 횟수 감소")),
            Case(1090502, 4, 1, "[OnSucceedAttack] 使目标震颤引爆 。\n满足条件时重复使用本硬币。重复使用时，使目标额外增加2级震颤 强度。\n第2次重复使用时，使目标震颤引爆 ，并使目标的震颤 层数减少", "[OnSucceedAttack] 使目标[VibrationExplosion] 。\n满足条件时重复使用本硬币。重复使用时，使目标额外增加2级[Vibration] 强度。\n第2次重复使用时，使目标[VibrationExplosion] ，并使目标的[Vibration] 层数减少", listOf(
                "[OnSucceedAttack] Trigger [VibrationExplosion]\nReuse Coin if conditions are met; Inflict +2 [Vibration] if reused.\nIf the Coin is reused twice, trigger [VibrationExplosion], then reduce [Vibration] Count",
                "[OnSucceedAttack] 振動爆発。\n条件を満たした場合にコインを再使用。再使用時、付与する振動 +2。\n2回再使用時に振動爆発し、振動 回数が減少",
                "[OnSucceedAttack] 진동 폭발.\n조건 만족 시 코인 재사용. 재사용 시 부여 진동 +2.\n2회 재사용 시 진동 폭발 후 진동 횟수 감소"))
        )
        for (sample in cases) {
            val context = "${sample.scope}\u001fsummary"
            val compiler = TranslationIndexCompiler()
            val catalogue = ReleasedModelFields()
            val fresh = FreshSkillMerges()
            val glossary = LegacyKeywordMarkup(emptyList())
            val raw = sample.packet(sample.raw)
            for ((locale, source) in listOf("en", "jp", "kr").zip(sample.sources)) {
                val path = "Localize/$locale/${locale.uppercase(java.util.Locale.ROOT)}_Skills.json"
                val original = sample.packet(source)
                val row = TranslationJsonPairer.pair(path, original, raw).records.single()
                assertEquals(sample.scope, row.stableId)
                assertEquals("summary", row.field)
                assertEquals(sample.rich, LegacySkillKeywordProof.restore(row))
                assertEquals(sample.rich, LegacySkillKeywordProof.proveLiveOriginal(sample.scope, source, sample.raw, "summary"))
                assertNull(LegacySkillKeywordProof.proveLiveOriginal(sample.scope, source + "!", sample.raw, "summary"))
                assertNull(CanonicalCachedKeywordProof.prove(row.copy(field = "desc"), true))
                assertNull(CanonicalCachedKeywordProof.prove(row.copy(stableId = sample.scope.replace("/text:0", "/text:1")), false))
                assertNull(CanonicalCachedKeywordProof.prove(row.copy(translation = "${sample.raw} "), false))
                assertTrue(TranslationJsonPairer.merge(path, original, raw, glossary, fresh::remember) != null)
                assertTrue(fresh.contains(sample.scope,sample.rich,sample.raw,"summary"))
                assertFalse(fresh.contains(sample.scope,sample.rich,sample.raw,"desc"))
                assertFalse(fresh.contains(sample.scope,sample.rich,sample.raw+" ","summary"))
                assertFalse(fresh.contains(sample.scope.substringBefore("/coin:"),sample.rich,sample.raw,"summary"))
                compiler.add(row)
                catalogue.add(path, raw)
            }
            val compiled = compiler.compile("test", "0".repeat(64))
            assertEquals(sample.raw,catalogue.fields()[context])
            assertEquals(sample.rich,catalogue.fields()[LegacySkillKeywordProof.LIVE_WITNESS_PREFIX + context])
            assertEquals(sample.rich,compiled.contextualEntries[
                LegacySkillKeywordProof.CACHED_PROOF_PREFIX + "$context\u001f${sample.raw}"])
            for (source in sample.sources) {
                assertEquals(sample.raw,compiled.contextualEntries["$context\u001f$source"])
                assertEquals(sample.rich,compiled.contextualEntries[
                    LegacySkillKeywordProof.INDEX_PROOF_PREFIX + "$context\u001f$source"])
                assertNull(compiled.uniqueEntries[source])
                assertNull(compiled.termEntries[source])
            }
            assertFalse(sample.rich in compiled.uniqueEntries.values)
            assertFalse(sample.rich in compiled.termEntries.values)
        }
    }

    @Test fun foreignSummaryAndConflictingExactSourceCannotEmitEvidence() {
        val scope = "@skill:1090502/level:1/coin:1/text:0"
        for (foreign in listOf(scope.substringBefore("/coin:"), "$scope/extra", "@skill:bad/level:1/coin:1/text:0",
            "@ego-gift:1090502", "@passive:10905020", "@skill:1090502/level:1/coin:1234/text:0")) {
            assertFalse(KeywordModelScope.isSkillCoinSummary(foreign,"summary"))
            val fresh = FreshSkillMerges()
            fresh.remember(TranslationIndexRecord("Localize/en/EN_Skills.json","field","summary","a","b",foreign),"c")
            assertFalse(fresh.contains(foreign,"c","b","summary"))
        }
        val compiler = TranslationIndexCompiler()
        val a = TranslationIndexRecord("Localize/en/EN_Skills.json","one","summary","Claim [Status]","one",scope)
        compiler.add(a)
        compiler.add(a.copy(id="two",translation="two"))
        val compiled = compiler.compile("test", "0".repeat(64))
        assertTrue(compiled.contextualEntries.keys.none { scope in it })
        assertFalse(a.source in compiled.uniqueEntries)
    }
}
