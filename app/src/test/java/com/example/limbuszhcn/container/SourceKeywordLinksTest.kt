package com.example.limbuszhcn.container

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONArray
import org.json.JSONObject

class SourceKeywordLinksTest {
    private val raw = "拼点胜利时，对目标施加1层粉红丝带 。"
    private val scope = "@passive:2080211"
    private val sources = mapOf("en" to "On Clash Win, inflict 1 [PinkRibbon_Ishmael]",
        "jp" to "マッチ勝利時、桃色のリボン1を付与", "kr" to "합 승리 시 분홍 리본 1 부여")
    private val glossary = sources.keys.flatMap { language ->
        listOf("PinkRibbon", "PinkRibbon_Ishmael").map { id ->
            val name = when (language) { "en" -> "Pink Ribbons"; "jp" -> "桃色のリボン"; else -> "분홍 리본" }
            TranslationIndexRecord("Localize/$language/${language.uppercase()}_Bufs.json", id, "name", name, "粉红丝带", "@buf:$id")
        }
    }
    private fun row(locale: String, source: String = sources.getValue(locale), target: String = raw, id: String = scope) =
        TranslationIndexRecord("Localize/$locale/${locale.uppercase()}_Passive_Ego.json", "id", "desc", source, target, id)

    @Test fun duplicateLocalizedNamesResolveFromTheSameTypedLeafAcrossLocalesWithoutFrozenRecipes() {
        val records = sources.keys.map { row(it) }
        val resolver = LegacyKeywordMarkup(glossary + records)
        for (r in records) {
            assertNull(CanonicalCachedKeywordProof.prove(r, true))
            assertEquals(raw.replace("粉红丝带", "[PinkRibbon_Ishmael]"), resolver.restoreLive(r))
        }
        // The policy works for a newly introduced passive too, not a listed ID.
        val newRows = records.map { it.copy(stableId = "@passive:2999999") }
        assertEquals(raw.replace("粉红丝带", "[PinkRibbon_Ishmael]"),
            LegacyKeywordMarkup(glossary + newRows).restoreLive(newRows[1]))
    }

    @Test fun sameChineseTextInAnotherPassiveCannotLendItsIdentity() {
        val other = row("en", id = "@passive:2999999")
        val japanese = row("jp")
        assertEquals(raw, LegacyKeywordMarkup(glossary + listOf(other, japanese)).restoreLive(japanese))
        assertEquals(raw, LegacyKeywordMarkup(glossary + listOf(row("en", target = raw + "改动"), japanese)).restoreLive(japanese))
    }

    @Test fun conflictingSourceIdsAndChangedQuantitiesAreNotGuessed() {
        val records = listOf(row("en"), row("kr", "1 [PinkRibbon]"), row("jp"))
        assertEquals(raw, LegacyKeywordMarkup(glossary + records).restoreLive(records.last()))
        val changed = row("jp", sources.getValue("jp").replace("1", "2"))
        assertEquals(raw, LegacyKeywordMarkup(glossary + listOf(row("en"), changed)).restoreLive(changed))
    }

    @Test fun uniqueOfficialNameNeedsNoCuratedSkillList() {
        val entry = TranslationIndexRecord("Localize/kr/KR_Bufs.json", "NewStatus", "name", "새 효과", "新效果", "@buf:NewStatus")
        val r = row("kr", "[OnSucceedAttack] 새 효과 3 부여", "[OnSucceedAttack] 施加3层新效果 ", "@passive:2999999")
        assertEquals("[OnSucceedAttack] 施加3层[NewStatus] ", LegacyKeywordMarkup(listOf(entry, r)).restoreLive(r))
        assertEquals("[OnSucceedAttack] 施加3层新效果 ", LegacyKeywordMarkup(listOf(entry, r)).restoreLive(r.copy(source = "[OnSucceedAttack] unrelated 3")))
    }

    @Test fun identicalJapaneseChineseNamesRetainTheirGlossaryIdentity() {
        val entries = listOf(
            TranslationIndexRecord("Localize/jp/JP_Bufs.json", "Burst", "name", "破裂", "破裂", "@buf:Burst"),
            TranslationIndexRecord("Localize/jp/JP_Bufs.json", "Charge", "name", "充電", "充能", "@buf:Charge"))
        val r = row("jp", "[OnSucceedAttack] 破裂 3を付与", "[OnSucceedAttack] 施加3级破裂 强度")
        assertEquals("[OnSucceedAttack] 施加3级[Burst] 强度", LegacyKeywordMarkup(entries + r).restoreLive(r))
        assertNull(SourceKeywordLinks(entries.map { it.copy(source = it.translation) } + r).canonicalSource(r))
    }

    @Test fun redundantOriginalColorCloserCannotEraseMatchingSpriteAndLinkIdentity() {
        val linked = """<sprite name="Breath"><color=#f8c200><u><link="Breath">Poise</color></color></link></u>"""
        assertEquals("[Breath]", SkillRichKeywordEvidence.normalize(linked))
        val wrong = linked.replace("link=\"Breath\"", "link=\"Charge\"")
        assertEquals(wrong, SkillRichKeywordEvidence.normalize(wrong))
    }

    @Test fun perTurnDenominatorIsNotAnExtraEffectAmount() {
        val entries = listOf(TranslationIndexRecord("Localize/jp/JP_Bufs.json", "Breath", "name", "呼吸", "呼吸法", "@buf:Breath"))
        val r = row("jp", "呼吸 回数2を得る(1ターンにつき3回)", "获得2层呼吸法 (每回合最多3次)")
        assertEquals("获得2层[Breath] (每回合最多3次)", LegacyKeywordMarkup(entries + r).restoreLive(r))
        assertEquals(r.translation, LegacyKeywordMarkup(entries + r).restoreLive(r.copy(source = r.source.replace("回数2", "回数4"))))
    }

    @Test fun concreteStatusDomainDoesNotFallBackToDifferentHelpMechanics() {
        val entries = listOf(
            TranslationIndexRecord("Localize/en/EN_Bufs.json", "Laceration", "name", "Bleed", "流血", "@buf:Laceration"),
            TranslationIndexRecord("Localize/en/EN_BattleKeywords.json", "Bleeding", "name", "Bleed", "流血", "@battle-keyword:Bleeding"))
        val r = row("en", "[OnSucceedAttack] Inflict 3 Bleed", "[OnSucceedAttack] 施加3级流血 强度")
        assertEquals("[OnSucceedAttack] 施加3级[Laceration] 强度", LegacyKeywordMarkup(entries + r).restoreLive(r))
        val twoStatuses = entries + entries.first().copy(id = "Second", stableId = "@buf:Second")
        assertEquals(r.translation, LegacyKeywordMarkup(twoStatuses + r).restoreLive(r))
        val conflict = row("jp", "[Laceration] [Bleeding] 3", r.translation)
        assertEquals(r.translation, LegacyKeywordMarkup(entries + r + conflict).restoreLive(r))
    }

    @Test fun compiledProofStaysBoundToRawReleaseAndActualOriginal() {
        val compiler = TranslationIndexCompiler()
        (glossary + sources.keys.map { row(it) }).forEach(compiler::add)
        val index = compiler.compile("test", "0".repeat(64))
        val key = "$scope\u001fdesc\u001f${sources.getValue("jp")}"
        assertEquals(raw.replace("粉红丝带", "[PinkRibbon_Ishmael]"), index.contextualEntries["@legacy-skill-paired:$key"])
        assertEquals(raw, index.contextualEntries["@status-pair-raw:$key"])
    }

    @Test fun linkIdentityDoesNotDependOnTranslatedNumberGrammarOrMentionCount() {
        val entries = listOf(TranslationIndexRecord("Localize/en/EN_Bufs.json", "Burst", "name", "Rupture", "破裂", "@buf:Burst"))
        val r = row("en", "On hit, gain Rupture.", "命中时，获得1层破裂 ，额外的破裂 由其层数决定。")
        assertEquals("命中时，获得1层[Burst] ，额外的[Burst] 由其层数决定。", LegacyKeywordMarkup(entries + r).restoreLive(r))
        // A caller cannot reuse this proof for a different raw release field.
        assertNull(SourceKeywordLinks(entries + r).evidence(r.copy(translation = r.translation + "改动")))
    }

    @Test fun passiveScopeComesFromTheResourceFamilyNotPlayerIdLength() {
        val original = """{"dataList":[{"id":800101,"name":"Apple","desc":"Inflict 1 Burn"}]}"""
        val release = """{"dataList":[{"id":800101,"name":"苹果","desc":"施加1级烧伤 强度"}]}"""
        val path = "Localize/en/EN_Passives_Abnormality-a1c10p1.json"
        val entries = listOf(TranslationIndexRecord("Localize/en/EN_Bufs.json", "Combustion", "name", "Burn", "烧伤", "@buf:Combustion"))
        val rows = TranslationJsonPairer.pair(path, original, release).records
        assertTrue(rows.all { it.stableId == "@passive:800101" })
        val merged = TranslationJsonPairer.merge(path, original, release, LegacyKeywordMarkup(entries + rows))!!
        assertEquals("施加1级[Combustion] 强度", JSONObject(merged).getJSONArray("dataList").getJSONObject(0).getString("desc"))
        val wrong = TranslationJsonPairer.pair("Localize/en/EN_StoryData.json", original, release).records
        assertTrue(wrong.none { it.stableId?.startsWith("@passive:") == true })
        assertFalse(KeywordModelScope.isPassiveTable("PassiveUI.json"))
    }

    @Test fun singleCharacterOriginalNameRequiresQuantityAndSameLeafCorroboration() {
        val name = TranslationIndexRecord("Localize/kr/KR_Bufs.json", "NailPersonality", "name", "못", "尖钉", "@buf:NailPersonality")
        val r = row("kr", "대상에게 못이 5 이상 있으면, 피해량 +50%", "若目标的尖钉 层数不低于5层，则伤害+50%")
        val sibling = row("en", "At 5 [NailPersonality], damage +50%", r.translation)
        assertEquals(r.translation.replace("尖钉", "[NailPersonality]"), LegacyKeywordMarkup(listOf(name, r, sibling)).restoreLive(r))
        assertEquals(r.translation, LegacyKeywordMarkup(listOf(name, r)).restoreLive(r))
        val word = r.copy(source = "못하다 5 50")
        assertEquals(word.translation, LegacyKeywordMarkup(listOf(name, word, sibling)).restoreLive(word))
    }

    @Test fun supplementaryAliasesStillRequireCorroborationAndDoNotMatchInsideCompoundWords() {
        val han=String(Character.toChars(0x20000))
        val name=TranslationIndexRecord("Localize/kr/KR_Bufs.json","NailPersonality","name",han,"尖钉","@buf:NailPersonality")
        val r=row("kr","대상에게 ${han}이 5 이상 있으면, 피해량 +50%","若目标的尖钉 层数不低于5层，则伤害+50%")
        val sibling=row("en","At 5 [NailPersonality], damage +50%",r.translation)
        assertEquals(r.translation.replace("尖钉","[NailPersonality]"), LegacyKeywordMarkup(listOf(name,r,sibling)).restoreLive(r))
        assertEquals(r.translation, LegacyKeywordMarkup(listOf(name,r)).restoreLive(r))
        val noCount = r.copy(source="대상에게 ${han}이 있으면, 피해량 +50%")
        assertEquals(noCount.translation, LegacyKeywordMarkup(listOf(name,noCount,sibling)).restoreLive(noCount))
        val compound = r.copy(source="대상에게 ${han}못이 5 이상 있으면, 피해량 +50%")
        assertEquals(compound.translation, LegacyKeywordMarkup(listOf(name.copy(source="못"),compound,sibling)).restoreLive(compound))
    }

    @Test fun explicitCurrentIdDisambiguatesRepeatedNamesWithoutTranslationMentionCount() {
        val names = listOf("SelfCharge", "SelfChargeAlly").map {
            TranslationIndexRecord("Localize/en/EN_Bufs.json", it, "name", "Self-charge", "自体发电", "@buf:$it")
        }
        val r = row("en", "Gain 50 Shield for every [SelfCharge]. Spend 1 Self-charge.", "每1层自体发电 获得50护盾；消耗自体发电 ，每层自体发电 减少护盾。")
        assertEquals(r.translation.replace("自体发电", "[SelfCharge]"), LegacyKeywordMarkup(names + r).restoreLive(r))
        val conflict = r.copy(source = "[SelfCharge] [SelfChargeAlly] Self-charge")
        assertEquals(conflict.translation, LegacyKeywordMarkup(names + conflict).restoreLive(conflict))
    }

    @Test fun officialAngleQuotedEgoNamesAreOpaqueInEitherLanguageOrder() {
        for ((locale, sourceName, original) in listOf(
            Triple("jp", "クイック", "<ネジの外れた一撃>E.G.Oスキル使用時、クイック3を得る"),
            Triple("kr", "신속", "<나사빠진 일격> E.G.O 스킬 사용시 신속 3을 얻음"))) {
            val entry = TranslationIndexRecord("Localize/$locale/${locale.uppercase()}_Bufs.json", "Agility", "name", sourceName, "迅捷", "@buf:Agility")
            val r = row(locale, original, "使用E.G.O技能<脱线一击>时，获得3层迅捷 ")
            assertEquals(r.translation.replace("迅捷", "[Agility]"), LegacyKeywordMarkup(listOf(entry, r)).restoreLive(r))
            val bad = r.copy(source = original.replace(original.substringAfter('<').substringBefore('>'), "sprite name='Agility'"))
            assertEquals(bad.translation, LegacyKeywordMarkup(listOf(entry, bad)).restoreLive(bad))
        }
    }

    @Test fun markedKeywordAndOrdinaryVerbRemainSeparate() {
        val entry = TranslationIndexRecord("Localize/en/EN_BattleKeywords.json", "Discard", "name", "Discard", "丢弃", "@battle-keyword:Discard")
        val r = row("en", "Discard Skills discard a Skill.", "丢弃 技能丢弃了技能时，丢弃 效果生效。", "@ego-gift:9203")
        assertEquals("[Discard] 技能丢弃了技能时，[Discard] 效果生效。", LegacyKeywordMarkup(listOf(entry, r)).restoreLive(r))
    }

    @Test fun oneBorrowedIdentityDoesNotBlockAnIndependentDirectKeyword() {
        val entries = listOf(
            TranslationIndexRecord("Localize/en/EN_BattleKeywords.json", "Discard", "name", "Discard", "丢弃", "@battle-keyword:Discard"),
            TranslationIndexRecord("Localize/en/EN_Bufs.json", "DefenseA", "name", "Guard", "防护", "@buf:DefenseA"),
            TranslationIndexRecord("Localize/en/EN_Bufs.json", "DefenseB", "name", "Guard", "防护", "@buf:DefenseB"))
        val r = row("en", "Discard Skills gain 2 Guard", "丢弃 技能获得3层防护 ")
        val sibling = row("jp", "[DefenseA]2", r.translation)
        assertEquals("[Discard] 技能获得3层防护 ", LegacyKeywordMarkup(entries + r + sibling).restoreLive(r))
    }

    @Test fun liveGlossaryIncludesSeasonPartitionsAndDoesNotRereadPresentFiles() {
        fun data(id: String, field: String, value: String) = JSONObject().put("dataList", JSONArray().put(JSONObject().put("id", id).put(field, value))).toString()
        val names = "jp/JP_Bufs-a1c10p3.json"
        val skill = "jp/JP_Passives-a1c10p3.json"
        val originals = mutableMapOf(names to data("ChapterStatus", "name", "新章の効果"),
            skill to data("555001", "desc", "新章の効果3を得る"))
        val releases = mapOf(names to data("ChapterStatus", "name", "新章状态"), skill to data("555001", "desc", "获得3层新章状态 "))
        var reads = 0
        var now = 0L
        val live = LiveKeywordSources({ reads++; originals[it] }, { releases[it] }, listOf(names), { now })
        fun resolve(): String {
            val source = originals.getValue(skill)
            val translated = releases.getValue(skill)
            val proof = live.keywords(skill, "jp", source, translated)!!
            return TranslationJsonPairer.merge("Localize/$skill", source, translated, proof)!!
        }
        assertTrue(resolve().contains("[ChapterStatus]"))
        val loaded = reads
        assertTrue(resolve().contains("[ChapterStatus]"))
        assertEquals(3, reads - loaded) // current + two sibling leaves, no glossary IO
        now = 10_000
        originals["en/EN_Bufs-a1c10p3.json"] = data("ChapterStatus", "name", "New chapter effect")
        resolve() // Missing language resources can become available after download.
        assertTrue(reads - loaded > 3)
        assertFalse(SourceKeywordLinks.isGlossaryTable("BufsUI.json"))
    }

    @Test fun liveSourcesRequireCurrentBodyAndDoNotReadUnrelatedTables() {
        fun json(id: Any, field: String, value: String) = JSONObject().put("dataList", JSONArray().put(
            JSONObject().put("id", id).put(field, value))).toString()
        val originals = mutableMapOf<String, String>()
        val releases = mutableMapOf("jp/JP_Passive_Ego.json" to json(2080211, "desc", raw),
            "jp/JP_BattleKeywords.json" to "{\"dataList\":[]}")
        releases["jp/JP_Bufs.json"] = JSONObject().put("dataList", JSONArray().apply {
            listOf("PinkRibbon", "PinkRibbon_Ishmael").forEach { put(JSONObject().put("id", it).put("name", "粉红丝带")) }
        }).toString()
        for (language in sources.keys) {
            originals["$language/${language.uppercase()}_Passive_Ego.json"] = json(2080211, "desc", sources.getValue(language))
            originals["$language/${language.uppercase()}_BattleKeywords.json"] = "{\"dataList\":[]}"
            originals["$language/${language.uppercase()}_Bufs.json"] = JSONObject().put("dataList", JSONArray().apply {
                glossary.filter { SourceKeywordLinks.locale(it.path) == language }.forEach { put(JSONObject().put("id", it.id).put("name", it.source)) }
            }).toString()
        }
        var reads = 0
        val live = LiveKeywordSources({ reads++; originals[it] }, { releases[it] })
        val current = originals.getValue("jp/JP_Passive_Ego.json")
        val released = releases.getValue("jp/JP_Passive_Ego.json")
        val resolver = live.keywords("jp/JP_Passive_Ego.json", "jp", current, released)!!
        val merged = TranslationJsonPairer.merge("Localize/jp/JP_Passive_Ego.json", current, released, resolver)!!
        assertEquals(raw.replace("粉红丝带", "[PinkRibbon_Ishmael]"), JSONObject(merged).getJSONArray("dataList").getJSONObject(0).getString("desc"))
        assertNull(live.keywords("jp/JP_Passive_Ego.json", "jp", current + " ", released))
        val previous = reads
        assertNull(live.keywords("jp/JP_StoryData.json", "jp", current, released))
        assertEquals(previous, reads)
    }

    @Test fun obsoleteLocaleSpellingNeedsTwoIndependentSourcesAndUnchangedSemantics() {
        val names = mapOf("en" to "Lust DMG Up", "jp" to "色欲ダメージ量増加", "kr" to "색욕 피해량 증가")
        val entries = names.map { (loc, name) -> TranslationIndexRecord("Localize/$loc/${loc.uppercase()}_Bufs.json", "ScarletDamageUp", "name", name, "色欲伤害强化", "@buf:ScarletDamageUp") } +
            TranslationIndexRecord("Localize/jp/JP_Bufs.json", "AttackDmgUp", "name", "ダメージ量増加", "伤害提升", "@buf:AttackDmgUp")
        val raw = "回合开始时，获得1层色欲伤害强化 。理智值低于0点时额外获得1层。"
        val jp = row("jp", "毎ターン、色欲属性ダメージ量増加1を得る。精神力0未満なら追加で1得る。", raw)
        val en = row("en", "Gain 1 [ScarletDamageUp]. At below 0 SP gain 1 more.", raw)
        val kr = row("kr", "색욕 피해량 증가 1, 정신력 0 미만이면 1 추가", raw)
        assertEquals(raw.replace("色欲伤害强化", "[ScarletDamageUp]"), LegacyKeywordMarkup(entries + listOf(jp, en, kr)).restoreLive(jp))
        assertEquals(raw, LegacyKeywordMarkup(entries + listOf(jp, en)).restoreLive(jp))
        val changed = jp.copy(source = jp.source.replace("増加1", "増加2"))
        assertEquals(raw, LegacyKeywordMarkup(entries + listOf(changed, en, kr)).restoreLive(changed))
        val foreign = jp.copy(stableId = "@passive:9999999")
        assertEquals(raw, LegacyKeywordMarkup(entries + listOf(foreign, en, kr)).restoreLive(foreign))
        val newIdentity = jp.copy(source = "[UnknownNewStatus] 1, 0, 1")
        assertEquals(raw, LegacyKeywordMarkup(entries + listOf(newIdentity, en, kr)).restoreLive(newIdentity))
        val differentIdentity = jp.copy(source = "[AttackDmgUp] 1, 0, 1")
        assertEquals(raw, LegacyKeywordMarkup(entries + listOf(differentIdentity, en, kr)).restoreLive(differentIdentity))
    }

    @Test fun japaneseAmountSuffixIsNotPartOfAStatusCompound() {
        val glossary = listOf(
            TranslationIndexRecord("Localize/jp/JP_Bufs.json", "Burst", "name", "破裂", "破裂", "@buf:Burst"),
            TranslationIndexRecord("Localize/jp/JP_Bufs.json", "Vibration", "name", "振動", "震颤", "@buf:Vibration")
        )
        val raw = "根据正面数量，使目标增加相应的破裂 强度"
        val value = row("jp", "スキルのコイン表面分破裂 を付与。", raw)
        assertEquals(raw.replace("破裂", "[Burst]"), LegacyKeywordMarkup(glossary + value).restoreLive(value))
    }
}
