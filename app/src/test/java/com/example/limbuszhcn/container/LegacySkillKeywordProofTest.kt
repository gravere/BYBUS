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

    @Test fun typedNewReportsUseCanonicalIdsAcrossResourceIndexAndCache() {
        val hit = "[OnSucceedAttack]"
        val raw = "$hit 对目标施加2层破绽 "
        val expected = raw.replace("破绽", "[Disarming]")
        val sources = listOf("$hit Inflict 2 Defense Power Down","$hit 守備威力減少 2を付与","$hit 수비 위력 감소 2 부여")
        val key = "@skill:2060211/level:3/coin:0/text:0\u001fdesc"
        val rows = sources.flatMap { pair(it,raw,2060211,3) }
        for (row in rows) {
            assertEquals(expected,LegacySkillKeywordProof.restore(row))
            assertEquals(expected,LegacySkillKeywordProof.proveLiveOriginal(row.stableId!!,row.source,raw))
            assertTrue(merge(row.source,raw,2060211,3)!!.contains(expected))
            assertNull(LegacySkillKeywordProof.restore(row.copy(source=row.source.replace("2","3"))))
        }
        val compiled=TranslationIndexCompiler().apply { rows.forEach(::add) }.compile("v","test")
        assertEquals(expected,compiled.contextualEntries[LegacySkillKeywordProof.CACHED_PROOF_PREFIX+"$key\u001f$raw"])
        val dimensionRaw = "$hit 对目标施加(自身的[Charge]强度-1)层次元裂痕 (最多<style=\"highlight\">2</style>层)"
        val dimensionSource = "$hit Inflict ([Charge] - 1) [DimensionRift] (max <style=\"highlight\">2</style>)"
        val dimension = pair(dimensionSource,dimensionRaw,2110711,3).single()
        assertEquals(dimensionRaw.replace("次元裂痕","[DimensionRift]"),LegacySkillKeywordProof.restore(dimension))
        assertNull(LegacySkillKeywordProof.restore(dimension.copy(source=dimensionSource.replace("[DimensionRift]","[Burst]"))))
        val crimson = pair("[EndSkill] Apply 1 Wrath DMG Up to all allies next turn",
            "[EndSkill] 下回合使全体友方单位获得1层暴怒伤害强化 ",2080411,3).single()
        assertTrue(LegacySkillKeywordProof.restore(crimson)!!.contains("[CrimsonDamageUp]"))
    }

    @Test fun restoresLongMergedClausesTogetherWithoutChoosingOneKeywordFamily() {
        val raw="""[OnSucceedAttack] 使目标增加2级震颤 强度
若自身的充能 层数不低于3层，且本硬币的朝向为正面，重复使用本硬币(最多重复2次)
本硬币重复使用时，使目标额外增加2级震颤 强度
本硬币第2次重复使用时，在使目标增加震颤 强度后震颤引爆 ，并使目标的震颤 层数减少1层"""
        val originals = listOf(
            """[OnSucceedAttack] Inflict 2 [Vibration]
At 3+ Charge Count, reuse this Coin if it lands Heads (Up to 2 times)
Inflict 2 more [Vibration] each time the Coin is reused
If the Coin is reused twice, inflict [Vibration], then trigger [VibrationExplosion]
After [VibrationExplosion], reduce [Vibration] Count by 1""",
            """[OnSucceedAttack] 振動 2を付与
自分の充電 回数が3以上なら、表面が出る度にこのコインを再使用(最大2回)
再使用する度に付与する振動 +2
このコインが2回再使用された場合、振動 を付与して振動爆発
振動爆発時、振動 回数が1減少""",
            """[OnSucceedAttack] 진동 2 부여
자신의 충전 횟수가 3 이상이면, 앞면이 나올 때마다 이 코인 재사용 (최대 2회)
재사용 시마다 부여하는 진동 + 2
이 코인이 2회 재사용된 경우, 진동 부여 후 진동 폭발
진동 폭발 시 진동 횟수 1 감소""")
        val expected = raw.replace("震颤引爆","[VibrationExplosion]").replace("震颤","[Vibration]").replace("充能","[Charge]")
        val rows = originals.flatMap { pair(it,raw,1090502,4) }
        assertTrue(raw.toByteArray(Charsets.UTF_8).size > 256)
        for (row in rows) {
            assertEquals(expected,LegacySkillKeywordProof.restore(row))
            assertEquals(expected,LegacySkillKeywordProof.proveLiveOriginal(row.stableId!!,row.source,raw))
            assertNull(LegacySkillKeywordProof.restore(row.copy(source=row.source.replace("3","4"))))
            assertNull(LegacySkillKeywordProof.restore(row.copy(source=row.source.replace("[OnSucceedAttack]","[EndSkill]"))))
        }
        assertNull(LegacySkillKeywordProof.restore(rows.first().copy(singleCoinDescription=false)))
        assertNull(LegacySkillKeywordProof.restore(rows.first().copy(stableId="@passive:1090502")))
        val swapped = originals.first().replace("2 [Vibration]","2 [Charge]").replace("3+ Charge Count","3+ [Vibration] Count")
        assertNull(LegacySkillKeywordProof.restore(rows.first().copy(source=swapped)))
        assertEquals(expected,LegacySkillKeywordProof.restore(rows.first().copy(translation=raw.replaceFirst("震颤","[Vibration]"))))
        val compiled=TranslationIndexCompiler().apply { rows.forEach(::add) }.compile("v","test")
        val key="@skill:1090502/level:4/coin:0/text:0\u001fdesc"
        assertEquals(expected,compiled.contextualEntries[LegacySkillKeywordProof.CACHED_PROOF_PREFIX+"$key\u001f$raw"])
        val models=ReleasedModelFields().apply { add(path,document(raw,1090502,4)) }
        assertEquals(expected,models.fields()[LegacySkillKeywordProof.LIVE_WITNESS_PREFIX+key])
    }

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
        val cachedKey = LegacySkillKeywordProof.CACHED_PROOF_PREFIX + "$scope\u001fdesc\u001f$zero"
        assertEquals(rich,result.contextualEntries[cachedKey])
        assertNull(TranslationIndexCompiler().apply { pair(source=en.replace("4","3")).forEach(::add) }
            .compile("v","test").contextualEntries[cachedKey])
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

    @Test fun latestReportSymptomsUseCanonicalTermsAcrossPersonasAndEgo() {
        val hit = "[OnSucceedAttack]"
        data class Case(val id: Int, val raw: String, val term: String, val key: String, val sources: List<String>)
        val cases = listOf(
            Case(1080403, "消耗1发弹药\n$hit 对目标施加5层易损 ", "易损", "Vulnerable",
                listOf("Spend 1 Ammo\n$hit Inflict 5 Fragile")),
            Case(1020401, "$hit 对目标施加1层尖钉 ", "尖钉", "NailPersonality",
                listOf("$hit Inflict 1 [NailPersonality]","$hit 釘 1を付与","$hit 못 1 부여")),
            Case(2050311, "$hit 使目标震颤引爆 ", "震颤引爆", "VibrationExplosion",
                listOf("$hit Trigger [VibrationExplosion]","$hit 振動爆発","$hit 진동 폭발")),
            Case(2090111, "$hit 使目标增加2级流血 强度", "流血", "Laceration",
                listOf("$hit Inflict 2 [Laceration]"))
        )
        for ((id, raw, term, key, sources) in cases) {
            val rows = sources.flatMap { source ->
                pair(source, raw, id).also { assertTrue(merge(source,raw,id)!!.contains("[$key]")) }
            }
            val compiled = TranslationIndexCompiler().apply { rows.forEach(::add) }.compile("v", "test")
            val cacheKey = "@skill:$id/level:2/coin:0/text:0\u001fdesc\u001f$raw"
            assertEquals(raw.replace(term,"[$key]"), compiled.contextualEntries[LegacySkillKeywordProof.CACHED_PROOF_PREFIX + cacheKey])
            assertFalse(compiled.uniqueEntries.containsKey(raw))
            assertNull(LegacySkillKeywordProof.restore(rows.first().copy(source=raw)))
        }
        val bleed = cases.last()
        val row = pair(bleed.sources.single(),bleed.raw,bleed.id).single()
        assertNull(LegacySkillKeywordProof.restore(row.copy(source="$hit Inflict 2 [Bleeding]")))
        assertNull(LegacySkillKeywordProof.restore(row.copy(source="$hit Inflict 2 Bleed")))
        val contradicted = TranslationIndexCompiler().apply {
            add(row); add(row.copy(source="$hit Inflict 2 [Bleeding]"))
        }.compile("v","test")
        assertNull(contradicted.contextualEntries[LegacySkillKeywordProof.CACHED_PROOF_PREFIX +
            "@skill:2090111/level:2/coin:0/text:0\u001fdesc\u001f${bleed.raw}"])
        assertNull(LegacySkillKeywordProof.restore(row.copy(source="$hit Inflict 2 [Laceration] [Bleeding]")))
        val nails = cases[1]
        val nail = pair(nails.sources.first(),nails.raw,nails.id).single()
        assertNull(LegacySkillKeywordProof.restore(nail.copy(source="$hit Inflict 1 [Nail]")))
    }

    @Test fun restoresIshmaelMixedTremorAndTypedFragilityWithoutConfusingDebuffs() {
        val hit = "[OnSucceedAttack]"
        val raw = "$hit 使目标震颤引爆 ；对目标施加1层打击易损 "
        val expected = "$hit 使目标[VibrationExplosion] ；对目标施加1层[HitTakeDamageUp] "
        val originals = listOf(
            "$hit Trigger [VibrationExplosion]; Inflict 1 Blunt Fragility",
            "$hit 振動爆発。打撃脆弱 1を付与",
            "$hit 진동 폭발. 타격 취약 1 부여"
        )
        for (original in originals) {
            val row = pair(original,raw,1080103,3).single()
            assertEquals(expected, LegacySkillKeywordProof.restore(row))
            assertEquals(expected, LegacySkillKeywordProof.proveLiveOriginal(row.stableId!!,original,raw))
            assertTrue(merge(original,raw,1080103,3)!!.contains(expected))
        }
        val blunt = pair(originals.first(),raw,1080103,3).single()
        assertNull(LegacySkillKeywordProof.restore(blunt.copy(source=blunt.source.replace("Blunt ",""))))
        assertNull(LegacySkillKeywordProof.restore(blunt.copy(source=blunt.source.replace("Blunt","Slash"))))
        assertNull(LegacySkillKeywordProof.restore(blunt.copy(source=blunt.source.replace("1 Blunt","2 Blunt"))))
        for ((english, chinese, tag) in listOf(
            Triple("Slash Fragility","斩击易损","SlashTakeDamageUp"),
            Triple("Pierce Fragility","突刺易损","PenetrateTakeDamageUp"),
            Triple("Blunt Fragility","打击易损","HitTakeDamageUp"))) {
            val row = pair("$hit Inflict 1 $english","$hit 对目标施加1层${chinese} ",2010211,4).single()
            assertEquals("$hit 对目标施加1层[$tag] ",LegacySkillKeywordProof.restore(row))
            assertNull(LegacySkillKeywordProof.restore(row.copy(translation=row.translation.replace(chinese,"易损"))))
        }
    }

    @Test fun restoresRealOldPersonalityAndEgoAliasesAtTheirTypedLeaves() {
        val rip = pair(id=1030201).single().copy(stableId="@skill:1030201/level:4",
            translation="若自身的充能 层数不低于5层，则使本技能的硬币威力+2")
        for (original in listOf("At 5+ Charge Count, Coin Power +2",
            "充電 回数が5以上なら、コイン威力 +2", "충전 횟수가 5 이상이면, 코인 위력 +2")) {
            assertEquals("若自身的[Charge] 层数不低于5层，则使本技能的硬币威力+2",
                LegacySkillKeywordProof.restore(rip.copy(source=original)))
        }
        val egoPath = "Localize/en/EN_Skills_Ego.json"
        val ego = """{"dataList":[{"id":2050211,"levelList":[{"level":1,"desc":"[EndSkill] Gain 3 Protection"}]}]}"""
        val zh = ego.replace("Gain 3 Protection","使自身获得3层守护 ")
        val merged = TranslationJsonPairer.merge(egoPath, ego, zh, LegacyKeywordMarkup(emptyList()))
        assertTrue(merged!!.contains("使自身获得3层[Protection] "))
        val records = TranslationJsonPairer.pair(egoPath, ego, zh).records
        val index = TranslationIndexCompiler().apply { records.forEach(::add) }.compile("v","test")
        assertEquals("[EndSkill] 使自身获得3层守护 ",index.uniqueEntries["[EndSkill] Gain 3 Protection"])
        assertEquals("[EndSkill] 使自身获得3层[Protection] ",index.contextualEntries[
            "${LegacySkillKeywordProof.INDEX_PROOF_PREFIX}@skill:2050211/level:1\u001fdesc\u001f[EndSkill] Gain 3 Protection"])
    }

    @Test fun tremorInLegacyJapaneseAndExactNumericStyleKeepTheirStructure() {
        val tremor = pair().single().copy(stableId="@skill:1050103/level:4/coin:1/text:0",
            source="[OnSucceedAttackHead] 振動 1を付与", translation="[OnSucceedAttackHead] 使目标增加1级震颤 强度")
        assertEquals("[OnSucceedAttackHead] 使目标增加1级[Vibration] 强度",LegacySkillKeywordProof.restore(tremor))
        val style = """<style="highlight">75</style>"""
        val ego = tremor.copy(stableId="@skill:2010411/level:3",
            source="[BeforeAttack] Spend [Charge] Count to deal more damage (Max $style%)",
            translation="[BeforeAttack] 消耗充能 层数并相应使本技能造成的伤害增加(最多+$style%)")
        assertEquals(ego.translation.replace("充能 ","[Charge] "),LegacySkillKeywordProof.restore(ego))
    }

    @Test fun refusesSubtypesUnscopedRowsAndDifferentClauses() {
        val base = pair().single().copy(stableId="@skill:2050211/level:1", translation="使自身获得3层守护 ")
        for (original in listOf("Gain 3 Slash Protection", "斬撃保護 3を得る", "참격 보호 3 얻음",
            "Apply 3 Rupture Protection", "Gain 3 [BurstProtection]")) {
            assertNull(original,LegacySkillKeywordProof.restore(base.copy(source=original)))
        }
        assertNull(LegacySkillKeywordProof.restore(base.copy(stableId="@passive:3050211",source="Gain 3 Protection")))
        assertNull(LegacySkillKeywordProof.restore(base.copy(source="Gain 3 Protection",translation="获得3层突刺守护 ")))
        assertNull(LegacySkillKeywordProof.restore(base.copy(source="Protection appears here\nSomething else",
            translation="别的内容\n使自身获得3层守护 ")))
        assertNull(LegacySkillKeywordProof.restore(base.copy(source="Inflict 4 Bleed",
            translation="使目标增加4级流血 强度")))
        assertNull(LegacySkillKeywordProof.restore(base.copy(source="Charge into battle",
            translation="充能 ")))
    }

    @Test fun reporterScreenshotsCoverPoiseHasteParalysisDefenseAndSurgery() {
        val base = pair().single()
        fun check(scope: String, source: String, target: String, expected: String) {
            assertEquals(expected, LegacySkillKeywordProof.restore(base.copy(stableId=scope,source=source,translation=target)))
        }
        check("@skill:1010301/level:4", "[WhenUse] 呼吸 回数を2得る",
            "[WhenUse] 使自身获得2层呼吸法 ", "[WhenUse] 使自身获得2层[Breath] ")
        for (source in listOf("At 2+ Haste, Final Power +1", "自分のクイック が2以上なら、最終威力 +1",
            "자신의 신속 이 2 이상이면, 최종 위력 +1")) {
            check("@skill:1060701/level:4",source,"若自身的迅捷 层数不低于2层，则使本技能的最终威力+1",
                "若自身的[Agility] 层数不低于2层，则使本技能的最终威力+1")
        }
        check("@skill:1020101/level:1/coin:0/text:0","[OnSucceedAttackHead] 麻痺 1を付与",
            "[OnSucceedAttackHead] 对目标施加1层麻痹 ","[OnSucceedAttackHead] 对目标施加1层[Paralysis] ")
        val defense = "[WhenUse] 使自身获得2层防御等级提升 \n[DefeatDuel] 使自身获得(自身的防御等级提升 层数 × 5)点护盾。下回合使自身获得2层防御等级提升 。"
        check("@skill:1120601/level:4",
            "[WhenUse] Gain 2 Defense Level Up\n[DefeatDuel] Gain Shield by (5 * Defense Level Up on self); Gain 2 Defense Level Up next turn",
            defense, defense.replace("防御等级提升 ", "[DefenseUp] "))
        check("@skill:2050211/level:3","[EndSkill] Gain 3 Protection\n[EndSkill] Gain 1 Surgery next turn",
            "[EndSkill] 使自身获得3层守护 \n[EndSkill] 下回合使自身获得1层手术 ",
            "[EndSkill] 使自身获得3层[Protection] \n[EndSkill] 下回合使自身获得1层[Operation] ")
    }

    @Test fun additionalAmbiguousEffectRequiresExactMechanicTriggerAmountAndPosition() {
        val tail = pair().single().copy(stableId="@skill:1100501/level:1/coin:1/text:0",
            source="[OnSucceedAttackTail] Inflict 2 Burn",
            translation="[OnSucceedAttackTail] 使目标增加2级烧伤 强度")
        assertEquals("[OnSucceedAttackTail] 使目标增加2级[Combustion] 强度",
            LegacySkillKeywordProof.restore(tail))
        assertNull(LegacySkillKeywordProof.restore(tail.copy(source=tail.source.replace("Tail","Head"))))
        assertNull(LegacySkillKeywordProof.restore(tail.copy(stableId="@skill:1100501/level:1/coin:0/text:0")))
        val critical = tail.copy(stableId="@skill:1090203/level:3/coin:0/text:0",
            source="[CriticalOnSucceedAttack] Inflict 10 Bleed",
            translation="[CriticalOnSucceedAttack] 使目标增加10级流血 强度")
        assertEquals("[CriticalOnSucceedAttack] 使目标增加10级[Laceration] 强度",
            LegacySkillKeywordProof.restore(critical))
        assertNull(LegacySkillKeywordProof.restore(critical.copy(source=critical.source.replace("10","9"))))
    }

    @Test fun liveTypedOriginalCanReproveSameCoinInThreeLocalesButNotRawModelOrAmbiguousText() {
        val id = "@skill:2050111/level:3/coin:0/text:4"
        val zh = "[OnSucceedAttackHead] 下回合使自身获得2层守护 "
        val expected = "[OnSucceedAttackHead] 下回合使自身获得2层[Protection] "
        for (source in listOf("[OnSucceedAttackHead] Gain 2 Protection next turn",
            "[OnSucceedAttackHead] 次のターンに保護 2を得る", "[OnSucceedAttackHead] 다음 턴에 보호 2 얻음")) {
            assertEquals(expected,LegacySkillKeywordProof.proveLiveOriginal(id,source,zh))
        }
        assertNull(LegacySkillKeywordProof.proveLiveOriginal(id,zh,zh))
        assertNull(LegacySkillKeywordProof.proveLiveOriginal(id,"Gain 2 Slash Protection next turn",zh))
        assertNull(LegacySkillKeywordProof.proveLiveOriginal(id,"[OnSucceedAttackHead] Gain 3 Protection next turn",zh))
        assertNull(LegacySkillKeywordProof.proveLiveOriginal(id,"[OnSucceedAttack] Gain 2 Protection next turn",zh))
        assertNull(LegacySkillKeywordProof.proveLiveOriginal(id,"[OnSucceedAttackHead] Gain 2 Protection this turn",zh))
        assertNull(LegacySkillKeywordProof.proveLiveOriginal("@unscoped:2050111","Gain 2 Protection next turn",zh))
        assertNull(LegacySkillKeywordProof.proveLiveOriginal(scope,en,zero))
    }

    @Test fun restoresFaustOffenseAndPowerDownInAllOriginalLocales() {
        val examples = listOf(
            listOf("@skill:1020102/level:2/coin:1/text:0", "攻击等级降低", "AttackDown", "3",
                "Inflict 3 Offense Level Down next turn", "次のターンに攻撃レベル減少 3を付与", "다음 턴에 공격 레벨 감소 3 부여"),
            listOf("@skill:1020103/level:3/coin:1/text:0", "虚弱", "Reduction", "1",
                "Inflict 1 Attack Power Down next turn", "次のターンに攻撃威力減少 1を付与", "다음 턴에 공격 위력 감소 1 부여")
        )
        for (example in examples) {
            val (scope, alias, id, amount) = example
            val raw = "[OnSucceedAttack] 下回合对目标施加" + amount + "层" + alias + " "
            val expected = raw.replace(alias, "[$id]")
            for (clause in example.drop(4)) {
                val source = "[OnSucceedAttack] $clause"
                val row = TranslationIndexRecord("Skills.json", "", "desc", source, raw, scope)
                assertEquals(expected, LegacySkillKeywordProof.restore(row))
                assertEquals(expected, LegacySkillKeywordProof.proveLiveOriginal(scope, source, raw))
                assertNull(LegacySkillKeywordProof.restore(row.copy(source = source.replace(amount, "0"))))
            }
        }
    }

    @Test fun restoresOriginalProvenIdentityAndEgoPassivesInPlayerTables() {
        val cases = listOf(
            listOf("Passives.json", "1020121",
                "1 ally with the highest Max HP inflicts 2 Offense Level Down with attacks at a 25% chance.",
                "令体力上限最高的1名友方单位的攻击命中时以25%的概率对目标施加2层攻击等级降低 。",
                "攻击等级降低", "AttackDown"),
            listOf("Passive_Ego.json", "2050111",
                "전투 시작 시 자신이 3개 이상의 스킬의 타겟이 되었다면, 보호 3을 얻음",
                "战斗开始时，若自身被不低于3个技能指定为目标，则使自身获得3层守护 。",
                "守护", "Protection"),
            listOf("Passive_Ego.json", "2020111",
                "When attacking, if the enemy is Staggered, apply +2 SP Heal Efficiency next turn to the 1 ally with the lowest SP (3 times per turn).",
                "若自身攻击过程中有敌方单位陷入混乱，则使理智值最低的1名友方单位在下回合理智值恢复效率 +2。(每回合最多3次)",
                "理智值恢复效率", "MentalSystemResultIncrease_Typo"),
            listOf("Passive_Ego.json", "2020111",
                "자신의 공격 중 적이 흐트러짐 상태가 되었으면, 정신력이 가장 낮은 아군 1명의 다음 턴 정신력 회복 효율 +2 (턴당 최대 3회)",
                "若自身攻击过程中有敌方单位陷入混乱，则使理智值最低的1名友方单位在下回合理智值恢复效率 +2。(每回合最多3次)",
                "理智值恢复效率", "MentalSystemResultIncrease_Typo")
        )
        for (parts in cases) {
            val (table, id, source, raw, alias) = parts
            val keyword = parts[5]
            fun json(desc: String) = """{"dataList":[{"id":$id,"desc":"$desc"}]}"""
            val path = "Localize/en/EN_$table"
            val scope = "@passive:$id"
            val expected = raw.replace(alias, "[$keyword]")
            val proof = LegacyKeywordMarkup(emptyList())
            val row = TranslationJsonPairer.pair(path, json(source), json(raw)).records.single { it.field == "desc" }
            assertEquals(scope, row.stableId)
            assertEquals(expected, LegacySkillKeywordProof.restore(row))
            assertEquals(expected, LegacySkillKeywordProof.proveLiveOriginal(scope, source, raw))
            assertTrue(TranslationJsonPairer.merge(path, json(source), json(raw), proof)!!.contains(expected))
            // Passive resource families share the verified passive model. The
            // exact ID/source must survive a split into another passive table.
            assertTrue(TranslationJsonPairer.merge("Localize/en/EN_Passives_Enemy.json", json(source), json(raw), proof)!!.contains(expected))
            assertFalse(TranslationJsonPairer.merge("Localize/en/EN_MainUIText.json", json(source), json(raw), proof)!!.contains(expected))
            val stale = source.replaceFirst(Regex("[0-9]+"), "9")
            assertNull(LegacySkillKeywordProof.proveLiveOriginal(scope, stale, raw))
        }
        val source = "2 allies inflict 1 Offense Level Down at a 25% chance."
        val raw = "1名友方以25%的概率施加2层攻击等级降低 。"
        assertNull(LegacySkillKeywordProof.proveLiveOriginal("@passive:1020121", source, raw))
    }
}
