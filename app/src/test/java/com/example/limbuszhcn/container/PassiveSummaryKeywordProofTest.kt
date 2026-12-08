package com.example.limbuszhcn.container

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PassiveSummaryKeywordProofTest {
    @Test fun passiveSummaryStaysDistinctFromAnIdenticalDescriptionAndCachesOnlyExactProof() {
        val id=1051121
        val scope="@passive:$id"
        val raw="速度值最高的1名友方单位拼点胜利时，下回合使其获得1层迅捷 "
        val rich=raw.replace("迅捷", "[Agility]")
        val originals=listOf("The fastest ally, on Clash Win, gains 1 [Agility] next turn",
            "速度が最も高い味方がマッチ勝利時、次のターンにクイックを得る",
            "속도가 가장 빠른 아군이 합 승리시 다음 턴에 신속 얻음")
        fun json(s:String)="""{"dataList":[{"id":$id,"summary":${JSONObject.quote(s)},"desc":${JSONObject.quote(s)}}]}"""
        val compiler=TranslationIndexCompiler()
        val models=ReleasedModelFields()
        val path="Localize/jp/JP_Passives.json"
        models.add(path,json(raw))
        val summaryKey="$scope\u001fsummary"
        val descKey="$scope\u001fdesc"
        val proofPrefix=LegacySkillKeywordProof.LIVE_WITNESS_PREFIX
        assertEquals(rich,models.fields()[proofPrefix+summaryKey])
        // The desc rule does not inherit summary evidence; its ordinary target-side
        // witness can still catalog this text, but it must not prove this source.
        for (s in originals) {
            val rows=TranslationJsonPairer.pair(path,json(s),json(raw)).records
            rows.forEach(compiler::add)
            assertNull(LegacySkillKeywordProof.restore(rows.single { it.field=="desc" }))
            assertEquals(rich,LegacySkillKeywordProof.proveLiveOriginal(scope,s,raw,"summary"))
            assertNull(LegacySkillKeywordProof.proveLiveOriginal(scope,s,raw,"desc"))
            assertNull(LegacySkillKeywordProof.proveLiveOriginal("@passive:1051122",s,raw,"summary"))
            assertNull(LegacySkillKeywordProof.proveLiveOriginal(scope,s,raw.trimEnd(),"summary"))
            val fresh=FreshSkillMerges()
            val merged=JSONObject(TranslationJsonPairer.merge(path,json(s),json(raw),LegacyKeywordMarkup(emptyList()),fresh::remember)!!)
                .getJSONArray("dataList").getJSONObject(0)
            assertEquals(rich,merged.getString("summary"))
            assertEquals(raw,merged.getString("desc"))
            assertTrue(fresh.contains(scope,rich,raw,"summary"))
            assertFalse(fresh.contains(scope,rich,raw,"desc"))
            assertFalse(fresh.contains(scope,rich,raw.trim(),"summary"))
        }
        val index=compiler.compile("test","a".repeat(64)).contextualEntries
        assertEquals(rich,index[LegacySkillKeywordProof.CACHED_PROOF_PREFIX+"$summaryKey\u001f$raw"])
        assertNull(index[LegacySkillKeywordProof.CACHED_PROOF_PREFIX+"$descKey\u001f$raw"])
    }
}
