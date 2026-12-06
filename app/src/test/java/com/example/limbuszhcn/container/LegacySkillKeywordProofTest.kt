package com.example.limbuszhcn.container

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LegacySkillKeywordProofTest {
    private val path = "Localize/en/EN_Skills.json"
    private val zero = "[OnSucceedAttackHead] 使目标增加4级流血 强度"
    private val rich = "[OnSucceedAttackHead] 使目标增加4级[Laceration] 强度"
    private val en = "[OnSucceedAttackHead] Inflict 4 Bleed"
    private val scope = "@skill:1060301/level:2/coin:0/text:0"

    private fun document(text:String, id:Int=1060301, level:Int=2, duplicate:Boolean=false):String {
        val desc = JSONObject().put("desc",text).toString()
        return """{"dataList":[{"id":$id,"levelList":[{"level":$level,"coinlist":[{"coindescs":[$desc${if(duplicate) ",$desc" else ""}]}]}]}]}"""
    }
    private fun pair(source:String=en,target:String=zero,id:Int=1060301,level:Int=2,duplicate:Boolean=false) =
        TranslationJsonPairer.pair(path,document(source,id,level,duplicate),document(target,id,level,duplicate)).records
    private fun merge(source:String=en,target:String=zero,id:Int=1060301,level:Int=2,duplicate:Boolean=false) =
        TranslationJsonPairer.merge(path,document(source,id,level,duplicate),document(target,id,level,duplicate),LegacyKeywordMarkup(emptyList()))

    @Test fun enrichesExactCurrentLeavesForThreeLocalesAndEffectFamilies() {
        assertTrue(merge()!!.contains(rich))
        assertTrue(merge("[OnSucceedAttackHead] 出血 4を付与")!!.contains(rich))
        assertTrue(merge("[OnSucceedAttackHead] 출혈 4 부여")!!.contains(rich))
        val rupture = merge("[OnSucceedAttackHead] Inflict 1 Rupture",
            "[OnSucceedAttackHead] 使目标增加1级破裂 强度",1030201,1)!!
        assertTrue(rupture.contains("1级[Burst] 强度"))
        val burn = merge("[OnSucceedAttackHead] Inflict 1 Burn",
            "[OnSucceedAttackHead] 使目标增加1级烧伤 强度",1050201,1)!!
        assertTrue(burn.contains("1级[Combustion] 强度"))
    }

    @Test fun rejectsDriftDuplicatesAndUnprovedScopesWithoutChangingExistingRichOutput() {
        assertFalse(merge(id=1060302)!!.contains("[Laceration]"))
        assertFalse(merge(level=3)!!.contains("[Laceration]"))
        assertFalse(merge(source=en.replace("Inflict","Apply"))!!.contains("[Laceration]"))
        assertFalse(merge(source=en.replace("4","2"))!!.contains("[Laceration]"))
        assertFalse(merge(source=en.replace("Bleed","[Bleeding]"))!!.contains("[Laceration]"))
        assertFalse(merge(target=zero.replace("4","3"))!!.contains("[Laceration]"))
        assertFalse(merge(duplicate=true)!!.contains("[Laceration]"))
        assertTrue(merge(target=rich)!!.contains(rich))
        assertNull(LegacySkillKeywordProof.restore(pair().single().copy(source=rich)))
    }

    @Test fun leavesUnscopedIndexPlainAndExportsOnlyAnUnambiguousLiveWitness() {
        val result = TranslationIndexCompiler().apply {
            (pair() + pair(id=1060302)).forEach(::add)
        }.compile("v","test")
        assertEquals(zero,result.uniqueEntries[en])
        val scopedKey = "$scope\u001fdesc\u001f$en"
        assertEquals(rich,result.contextualEntries[LegacySkillKeywordProof.INDEX_PROOF_PREFIX + scopedKey])
        assertNotEquals(rich,result.contextualEntries[scopedKey])
        assertFalse(result.contextualEntries.containsKey("@skill:1060302/level:2/coin:0/text:0\u001fdesc\u001f$en"))
        val key = "$scope\u001fdesc"
        val proofKey = LegacySkillKeywordProof.LIVE_WITNESS_PREFIX + key
        val models = ReleasedModelFields().apply { add(path,document(zero)) }
        assertEquals(zero,models.fields()[key])
        assertEquals(rich,models.fields()[proofKey])
        models.add(path,document(zero,duplicate=true))
        assertFalse(models.fields().containsKey(proofKey))
        assertEquals(zero,models.fields()[key])
    }
}
