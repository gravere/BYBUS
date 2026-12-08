package com.example.limbuszhcn.container

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CanonicalCachedKeywordProofTest {
    @Test fun actualDieciPassiveWorksWithOriginalAndWithAlreadyTranslatedModel() {
        val id=1090701
        val scope="@passive:$id"
        val raw="根据本回合自身受到的伤害，下回合使自身获得相应层数的打击伤害强化 。\n(计入护盾受到的伤害。受到自身体力上限25%的伤害时，回合开始时获得最多层数。打击伤害强化 最多获得层数：5)\n回合结束时，若自身带有3层[KnowledgeExplored]，则解除自身带有的1种负面状态"
        val rich="根据本回合自身受到的伤害，下回合使自身获得相应层数的[HitDamageUp] 。\n(计入护盾受到的伤害。受到自身体力上限25%的伤害时，回合开始时获得最多层数。打击伤害强化 最多获得层数：5)\n回合结束时，若自身带有3层[KnowledgeExplored]，则解除自身带有的1种负面状态"
        val sources=listOf("Gain <sprite name=\"HitDamageUp\"><color=#f8c200><u><link=\"HitDamageUp\">Blunt DMG Up</link></u></color> next turn based on the damage that this unit took this turn.\n(Shield damage included in the calculation. Maxes out when taking damage equal to 25% of Max HP at turn start. Max Blunt DMG Up gained by this effect: 5)\nIf this unit has 3 [KnowledgeExplored] at the end of the turn, remove 1 negative effect applied to self",
            "このターンの間受けたダメージ量に比例し、次のターンに<sprite name=\"HitDamageUp\"><color=#f8c200><u><link=\"HitDamageUp\">打撃ダメージ量増加</link></u></color>を得る。\n(バリアで受けたダメージを含む。ターン開始時の体力の25%だけダメージを受けたときに最大で獲得。最大獲得値 : 5)\nターン終了時、[KnowledgeExplored]が3なら、自分に付与されたマイナス効果のうち1つを除去",
            "이번 턴 동안 받은 피해량에 비례하여 다음 턴에 <sprite name=\"HitDamageUp\"><color=#f8c200><u><link=\"HitDamageUp\">타격 피해량 증가</link></u></color>를 얻음.\n(보호막으로 받은 피해도 받은 피해량에 포함됨. 턴 시작 시 체력의 25%만큼 피해를 받았을 때 최대로 획득. 최대 획득 값: 5)\n턴 종료 시 [KnowledgeExplored]이 3 이면, 자신에게 부여된 부정적인 효과 중 1개를 제거")
        val path="Localize/en/EN_Passives.json"
        fun packet(value: String)=JSONObject().put("dataList",org.json.JSONArray()
            .put(JSONObject().put("id",id).put("desc",value).put("summary",value))).toString()
        val compiler=TranslationIndexCompiler()
        val context="$scope\u001fdesc"
        val cached=LegacySkillKeywordProof.CACHED_PROOF_PREFIX+"$context\u001f$raw"
        for (source in sources) {
            val rows=TranslationJsonPairer.pair(path,packet(source),packet(raw)).records
            val record=rows.single { it.field=="desc" }
            assertEquals(rich, LegacySkillKeywordProof.restore(record))
            assertEquals(rich, LegacySkillKeywordProof.proveLiveOriginal(scope,source,raw))
            assertEquals(rich, LegacySkillKeywordProof.liveWitness(record.copy(source=raw)))
            assertNull(LegacySkillKeywordProof.proveLiveOriginal(scope,source.replace("25%","24%"),raw))
            assertNull(CanonicalCachedKeywordProof.prove(record.copy(translation=raw+" "),false))
            assertNull(CanonicalCachedKeywordProof.prove(record.copy(field="summary"),false))
            assertNull(CanonicalCachedKeywordProof.prove(record.copy(stableId="@passive:1090702"),false))
            assertTrue(LegacySkillKeywordProof.contradictsCachedWitness(record.copy(source=source+"!"),rich))
            rows.forEach(compiler::add)
        }
        val index=compiler.compile("test","a".repeat(64)).contextualEntries
        assertEquals(rich,index[cached])
        val snapshot=ReleasedModelFields().apply { add(path,packet(raw)) }.fields()
        assertEquals(raw,snapshot[context])
        assertEquals(rich,snapshot[LegacySkillKeywordProof.LIVE_WITNESS_PREFIX+context])
        assertNull(snapshot[LegacySkillKeywordProof.LIVE_WITNESS_PREFIX+"$scope\u001fsummary"])
    }
}
