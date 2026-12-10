package com.example.limbuszhcn.container

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.nio.file.Files
import java.util.Properties
import kotlin.io.path.exists
import kotlin.io.path.inputStream
import kotlin.io.path.readText

class TranslationIndexCompilerTest {

    @Test fun mirrorConfirmationKeepsOkAndPurchaseLabelsDistinct() {
        val base = """{"dataList":[{"id":"mainui_ok","content":"Confirm"},{"id":"mainui_buy","content":"Confirm"},{"id":"mainui_mirror_entrance_quit","content":"Quit exploring the dungeon?"}]}"""
        val translated = """{"dataList":[{"id":"mainui_ok","content":"确认"},{"id":"mainui_buy","content":"购买"},{"id":"mainui_mirror_entrance_quit","content":"要终止迷宫探索吗？"}]}"""
        val rewards = """{"dataList":[{"id":"mirrordungeon_acquire_rewards_no_chance_desc","content":"Claim the rewards?"}]}"""
        val rewardsZh = """{"dataList":[{"id":"mirrordungeon_acquire_rewards_no_chance_desc","content":"是否领取奖励？"}]}"""
        val index = TranslationIndexCompiler().apply {
            TranslationJsonPairer.pair("en/EN_MainUIText.json", base, translated).records.forEach(::add)
            TranslationJsonPairer.pair("en/EN_MirrorDungeonUI_2.json", rewards, rewardsZh).records.forEach(::add)
        }.compile("v", "archive")
        assertNull(index.uniqueEntries["Confirm"])
        assertNull(index.termEntries["Confirm"])
        fun output(id: String, source: String) =
            index.contextualEntries[TranslationIndexCompiler.contextKey(id, "content", source)]
        assertEquals("确认", output("mainui_ok", "Confirm"))
        assertEquals("购买", output("mainui_buy", "Confirm"))
        assertEquals("要终止迷宫探索吗？", index.uniqueEntries["Quit exploring the dungeon?"])
        assertEquals("是否领取奖励？", index.uniqueEntries["Claim the rewards?"])

        val catalogue = ReleasedModelFields().apply {
            add("jp/JP_MainUIText.json", translated)
            add("jp/JP_MirrorDungeonUI_2.json", rewardsZh)
            add("jp/JP_LoginUIText.json", translated.replace("确认", "其他界面"))
        }.fields()
        fun released(id: String) = catalogue["@mirror-confirm:$id\u001fcontent"]
        assertEquals("确认", released("mainui_ok"))
        assertEquals("要终止迷宫探索吗？", released("mainui_mirror_entrance_quit"))
        assertEquals("是否领取奖励？", released("mirrordungeon_acquire_rewards_no_chance_desc"))
        assertNull(released("mainui_buy"))
    }
    @Test fun modeRatingsCannotRewriteDescriptionsInOtherTables() {
        val index = TranslationIndexCompiler().apply {
            add(record("JP_ProjectGS.json", "project_gs_condition_highest", "content", "最高", "绝佳"))
            add(record("JP_ProjectGS.json", "project_gs_condition_lowest", "content", "最低", "糟糕"))
            add(record("JP_Bufs.json", "bleed", "name", "出血", "流血"))
            add(record("JP_BattleKeywords.json", "hit", "content", "[命中時]", "[命中时]"))
        }.compile("v", "archive")
        assertEquals("绝佳", index.uniqueEntries["最高"])
        assertEquals("糟糕", index.uniqueEntries["最低"])
        assertNull(index.termEntries["最高"])
        assertNull(index.termEntries["最低"])
        assertEquals("流血", index.termEntries["出血"])
        assertEquals("命中时", index.termEntries["命中時"])
    }
    @Test fun reorderedGameTokensNeverBecomeGlobalGlossaryEntries() {
        val source = """{"dataList":[{"id":"test","summary":"[Laceration] [ChargeRougeAlly]"}]}"""
        val target = """{"dataList":[{"id":"test","summary":"[ChargeRougeAlly] [Laceration]"}]}"""
        val compiler = TranslationIndexCompiler()
        TranslationJsonPairer.pair("jp/JP_BattleKeywords.json", source, target).records.forEach(compiler::add)
        compiler.add(TranslationIndexRecord("jp/JP_BattleKeywords.json", "bleed", "name", "出血", "流血", "@battle-keyword:Laceration"))
        val index = compiler.compile("v", "archive")
        assertNull(index.termEntries["Laceration"])
        assertNull(index.termEntries["ChargeRougeAlly"])
        assertEquals("流血", index.termEntries["出血"])
        // Whole identified sentences still retain the translator's token order.
        assertEquals("[ChargeRougeAlly] [Laceration]", index.uniqueEntries["[Laceration] [ChargeRougeAlly]"])
    }

    @Test fun reorderedVisibleLabelsCannotCreatePositionBasedGlossary() {
        val index = TranslationIndexCompiler().apply {
            add(record("BattleKeywords.json", "multi", "summary", "[攻撃時] と [命中時]", "[命中时]与[攻击时]"))
            add(record("BattleKeywords.json", "single", "summary", "[使用時] [Laceration] +1", "[使用时] [Laceration] +1"))
        }.compile("v", "archive")
        assertNull(index.termEntries["攻撃時"])
        assertNull(index.termEntries["命中時"])
        assertEquals("使用时", index.termEntries["使用時"])
    }
    @Test
    fun skillConditionsKeepSkillLevelAndCoinIdentity() {
        val source = """{"dataList":[{"id":100,"levelList":[{"level":1,"desc":"同じ説明","coinlist":[{"coindescs":[{"desc":"条件"}]}]},{"level":4,"desc":"同じ説明"}]},{"id":200,"levelList":[{"level":1,"desc":"同じ説明"}]}]}"""
        val target = """{"dataList":[{"id":200,"levelList":[{"level":1,"desc":"技能乙说明"}]},{"id":100,"levelList":[{"level":4,"desc":"强化说明"},{"level":1,"desc":"初始说明","coinlist":[{"coindescs":[{"desc":"硬币条件"}]}]}]}]}"""
        val paired = TranslationJsonPairer.pair("jp/JP_Skills_Test.json", source, target)
        assertEquals(4, paired.records.size)
        val compiler = TranslationIndexCompiler().apply { paired.records.forEach(::add) }.compile("v", "archive")
        fun description(id: String) = compiler.contextualEntries[
            TranslationIndexCompiler.contextKey(id, "desc", "同じ説明")]
        assertEquals("初始说明", description("@skill:100/level:1"))
        assertEquals("强化说明", description("@skill:100/level:4"))
        assertEquals("技能乙说明", description("@skill:200/level:1"))
        assertEquals("@skill:100/level:1/coin:0/text:0", paired.records.single { it.source == "条件" }.stableId)
        assertNull(compiler.uniqueEntries["同じ説明"])
        val changedCoinCount = target.replace("[{\"desc\":\"硬币条件\"}]", "[{\"desc\":\"硬币条件\"},{\"desc\":\"新增\"}]")
        assertTrue(TranslationJsonPairer.pair("jp/JP_Skills_Test.json", source, changedCoinCount)
            .records.none { it.source == "条件" })
        // Other tables must never acquire a skill identity just because a field is called levelList.
        assertTrue(TranslationJsonPairer.pair("jp/JP_Other.json", source, target)
            .records.none { it.stableId?.startsWith("@skill:") == true })
    }

    @Test
    fun decorativeMarkupCannotCreateTermsFromAngleBracketProseOrLiteralTags() {
        val result = TranslationIndexCompiler().apply {
            add(record("JP_Bufs.json", "literal", "name", "<敵>攻撃", "<敌人>攻击"))
            add(record("JP_Bufs.json", "noparse", "name", "<noparse><b>防御</b></noparse>", "<noparse><b>抵御</b></noparse>"))
            add(record("JP_Bufs.json", "color", "name", "<color=red>回避</color>", "<color=red>闪避</color>"))
        }.compile("v", "archive")
        assertNull(result.termEntries["攻撃"])
        assertNull(result.termEntries["防御"])
        assertEquals("闪避", result.termEntries["回避"])
        assertEquals("<敌人>攻击", result.uniqueEntries["<敵>攻撃"])
    }

    @Test
    fun numericLabelsRequireResourceContextAndCannotRewriteTimers() {
        val inputs = listOf("30", "04:30", "133 / 133", "251.91", "<color=yellow>30</color>")
        val compiled = TranslationIndexCompiler().apply {
            inputs.forEachIndexed { i, source ->
                add(TranslationIndexRecord("JP_Floors.json", "floor-$i", "name", source, "第${i}层", "floor-$i"))
            }
            add(TranslationIndexRecord("JP_UI.json", "no-identity", "name", "60", "六十"))
            add(TranslationIndexRecord("JP_UI.json", "word", "name", "Sinner", "罪人"))
        }.compile("v", "archive")
        assertEquals(mapOf("Sinner" to "罪人"), compiled.uniqueEntries)
        assertEquals(mapOf("Sinner" to "罪人"), compiled.termEntries)
        inputs.forEachIndexed { i, source ->
            assertEquals("第${i}层", compiled.contextualEntries[TranslationIndexCompiler.contextKey("floor-$i", "name", source)])
        }
        assertEquals(inputs.size, compiled.contextualEntries.size)
    }

    @Test
    fun unknownNameMarkersCannotRewriteProgressCounters() {
        val result = TranslationIndexCompiler().apply {
            for (source in listOf("?", "??", "???", "0/??", "??/??", "<color=#ebcaa2>0</color><color=#a16a3b>/??</color>")) {
                add(TranslationIndexRecord("JP_Announcer.json", "name-$source", "name", source, "？？？", "name-$source"))
            }
        }.compile("v", "archive")
        assertTrue(result.uniqueEntries.isEmpty())
        assertTrue(result.termEntries.isEmpty())
        assertEquals("？？？", result.contextualEntries[TranslationIndexCompiler.contextKey("name-???", "name", "???")])
    }

    @Test
    fun unchangedApprovedHanLabelsKeepFontProvenanceWithoutLatinOrKanaRules() {
        val compiled = TranslationIndexCompiler().apply {
            listOf("罪人", "特性", "NORMAL", "123", "回復する", "……").forEach {
                add(record("JP_UI.json", "label", "content", it, it))
            }
        }.compile("v", "archive")
        assertEquals(mapOf("特性" to "特性", "罪人" to "罪人"), compiled.uniqueEntries)
        assertTrue(compiled.termEntries.isEmpty())
        assertEquals(0, compiled.sourceRecordCount)
        assertFalse(compiled.inputSha256 == TranslationIndexCompiler().compile("v", "archive").inputSha256)
    }

    @Test
    fun fontOnlyIdentityCannotResolveOrOverrideAmbiguousTranslations() {
        val compiler = TranslationIndexCompiler().apply {
            add(record("JP_UI.json", "same", "content", "囚人", "囚人"))
            add(record("JP_UI.json", "a", "content", "囚人", "罪人"))
            add(record("JP_UI.json", "same2", "dialog", "了解", "了解"))
            add(record("JP_UI.json", "b", "dialog", "了解", "明白"))
            add(record("JP_UI.json", "c", "dialog", "了解", "收到"))
        }
        val compiled = compiler.compile("v", "archive")
        assertEquals("囚人", compiled.uniqueEntries["囚人"])
        assertEquals("了解", compiled.uniqueEntries["了解"])
        assertFalse(compiled.termEntries.containsKey("了解"))
    }

    @Test
    fun identityRecordsAndTranslationChainsKeepTheirOwnContexts() {
        val compiler = TranslationIndexCompiler()
        fun add(id: String, source: String, target: String) = compiler.add(
            record("BattleKeywords.json", id, "name", source, target).copy(stableId = id))
        add("identity", "精神", "精神")
        repeat(10) { add("translated-$it", "精神", "精神力") }
        add("guard", "ガード", "防御")
        add("defense", "防御", "抵御")
        add("unused", "unused", "unused")
        add("unused-translated", "unused", "未使用")
        val result = compiler.compile("v", "archive")
        fun target(id: String, source: String) = result.contextualEntries[
            TranslationIndexCompiler.contextKey(id, "name", source)] ?: result.uniqueEntries[source] ?: source
        assertEquals("精神", target("identity", "精神"))
        assertEquals("精神力", target("translated-0", "精神"))
        assertEquals("抵御", target("defense", "防御"))
        assertEquals("防御", target("guard", "ガード"))
        assertEquals("unused", target("unused", "unused"))
        assertEquals("未使用", target("unused-translated", "unused"))
        assertEquals("精神", result.uniqueEntries["精神"])
        assertFalse(result.termEntries.containsKey("精神"))
    }

    @Test
    fun reusedIdentityWithConflictingTargetsPreservesOriginal() {
        val result = TranslationIndexCompiler().apply {
            add(record("A", "same", "name", "保存", "保存").copy(stableId = "same"))
            add(record("B", "same", "name", "保存", "检查点").copy(stableId = "same"))
        }.compile("v", "archive")
        assertEquals("保存", result.contextualEntries[TranslationIndexCompiler.contextKey("same", "name", "保存")])
    }

    @Test
    fun descriptionClausesCannotOverrideStandaloneGlossaryNames() {
        val compiled = TranslationIndexCompiler().apply {
            add(record("JP_AbnormalityGuides.json", "butterfly", "name", "羅生蝶", "罗生蝶"))
            add(record("JP_Bufs.json", "condition", "desc", "羅生蝶、追加効果", "与罗生蝶，附加效果"))
            add(record("JP_Bufs.json", "conditional", "desc", "開花E.G.O、追加効果", "若处于绽放E.G.O，附加效果"))
            add(record("JP_UI.json", "ego", "content", "開花E.G.O", "绽放E.G.O"))
        }.compile("2026092102", "archive")
        assertEquals("罗生蝶", compiled.uniqueEntries["羅生蝶"])
        assertEquals("罗生蝶", compiled.termEntries["羅生蝶"])
        assertEquals("绽放E.G.O", compiled.uniqueEntries["開花E.G.O"])
        assertNull(compiled.termEntries["開花E.G.O"]) // Ordinary UI labels remain whole-string rules.
    }

    @Test
    fun keepsOnlyUnambiguousSourceMappingsInFastIndex() {
        val compiler = TranslationIndexCompiler()
        compiler.add(record("MainUIText.json", "1", "content", "Sinner", "罪人"))
        compiler.add(record("OtherUIText.json", "2", "content", "Sinner", "罪人"))
        compiler.add(record("Battle.json", "3", "dialog", "Ready", "准备"))
        compiler.add(record("Story.json", "4", "dialog", "Ready", "出发"))
        compiler.add(record("Same.json", "5", "teller", "Dante", "Dante"))

        val compiled = compiler.compile("2026071001", "archive")

        assertEquals(mapOf("Sinner" to "罪人"), compiled.uniqueEntries)
        assertNull(compiled.termEntries["Sinner"])
        assertEquals(4, compiled.sourceRecordCount)
        assertEquals(1, compiled.conflictCount)
        assertEquals(0, compiled.dominantEntryCount)
        assertEquals(64, compiled.inputSha256.length)
    }

    @Test
    fun resolvesDominantTerminologyAndExtractsBracketedTerms() {
        val compiler = TranslationIndexCompiler()
        repeat(10) { index ->
            compiler.add(record("Main$index.json", index.toString(), "content", "囚人", "罪人"))
        }
        compiler.add(record("Story.json", "other", "title", "囚人", "罪人们"))
        compiler.add(record("Keyword.json", "before", "content", "[攻撃前]", "[攻击前]"))
        compiler.add(record("Keyword.json", "tremor", "name", "振動", "震颤"))
        compiler.add(record("Keyword.json", "above", "content", "以上", "或以上"))
        compiler.add(record(
            "UnitKeyword.json",
            "sister",
            "content",
            "<color=#d40000><s>長姉</s></color>",
            "<color=#d40000><s>长姊</s></color>"
        ))
        compiler.add(record(
            "Keyword.json",
            "formatted-bracket-name",
            "name",
            "代行[テスト指令]",
            "代行[测试指令]"
        ))

        val compiled = compiler.compile("2026071001", "archive")

        assertEquals("罪人", compiled.uniqueEntries["囚人"])
        assertNull(compiled.termEntries["囚人"])
        assertEquals("攻击前", compiled.termEntries["攻撃前"])
        assertEquals("震颤", compiled.termEntries["振動"])
        assertEquals("长姊", compiled.termEntries["長姉"])
        assertEquals("测试指令", compiled.termEntries["テスト指令"])
        assertEquals("或以上", compiled.termEntries["以上"])
        assertEquals(1, compiled.dominantEntryCount)
    }

    /** 验证剧情、章节关联文本和解锁编号进入显示字段策略；同文汉字保留字体身份。 */
    @Test
    fun includesVerifiedStoryAndUnlockDisplayFields() {
        val compiler = TranslationIndexCompiler().apply {
            add(record("Guide.json", "story", "story", "記録を読む。", "阅读记录。"))
            add(record("Unlock.json", "chapter", "relatedChapterText", "第九章", "第九章"))
            add(record("Unlock.json", "condition", "openConditionNumber", "九・五―十四", "9.5-14"))
        }

        val compiled = compiler.compile("2026080601", "archive")

        assertEquals("阅读记录。", compiled.uniqueEntries["記録を読む。"])
        assertEquals("9.5-14", compiled.uniqueEntries["九・五―十四"])
        assertEquals("第九章", compiled.uniqueEntries["第九章"])
        assertTrue(TranslationTextPolicy.isDisplayField("story"))
        assertTrue(TranslationTextPolicy.isDisplayField("relatedChapterText"))
        assertTrue(TranslationTextPolicy.isDisplayField("openConditionNumber"))
    }

    /** 验证确定损坏的 Unicode/control 文本被跳过，而剧情符号文本仍被保留。 */
    @Test
    fun rejectsDefinitivelyCorruptedDisplayText() {
        val compiler = TranslationIndexCompiler().apply {
            add(record("Broken.json", "replacement", "content", "壊れた一", "损坏\uFFFD文本"))
            add(record("Broken.json", "control", "content", "壊れた二", "损坏\u0085文本"))
            add(record("Good.json", "symbol", "content", "信号", "?!>@!#$@!?!>#!#!"))
        }

        val compiled = compiler.compile("2026080601", "archive")

        assertFalse(compiled.uniqueEntries.containsKey("壊れた一"))
        assertFalse(compiled.uniqueEntries.containsKey("壊れた二"))
        assertEquals("?!>@!#$@!?!>#!#!", compiled.uniqueEntries["信号"])
    }

    /** 验证格式化术语全部从下载包派生，并优先采用包内关键词词典。 */
    @Test
    fun derivesFormattedTermsFromDownloadedGlossaries() {
        val compiler = TranslationIndexCompiler().apply {
            // 普通页面即使重复使用同一日文，也不能压过 Bufs 中的正式关键词译名。
            repeat(4) { index ->
                add(record("Passives.json", "passive-$index", "name", "呼吸", "喘息未定"))
            }
            add(record("Localize/jp/JP_Bufs.json", "Breath", "name", "呼吸", "呼吸法"))
            add(record("Localize/jp/JP_Bufs-a1c9p1.json", "KarmaOfIndexAlly", "name", "カルマ", "业"))
            add(record(
                "Localize/jp/JP_Bufs-a1c9p3.json",
                "StackRienSpecialSkill",
                "name",
                "代行[ヘルメス]",
                "代行[赫尔墨斯]"
            ))
            add(record(
                "Bufs-a1c9p3.json",
                "coin-condition",
                "desc",
                "- 打撃ダメージを与える\n- 破壊されずに命中時、自身に呼吸を2付与",
                "- 造成打击伤害\n- 未摧毁并命中时，使自身获得2层呼吸法"
            ))
        }

        val compiled = compiler.compile("2026080601", "archive")

        assertEquals("呼吸法", compiled.uniqueEntries["呼吸"])
        assertEquals("呼吸法", compiled.termEntries["呼吸"])
        assertEquals("业", compiled.termEntries["カルマ"])
        assertEquals("赫尔墨斯", compiled.termEntries["ヘルメス"])
        assertEquals("未摧毁并命中时", compiled.termEntries["破壊されずに命中時"])
        assertFalse(compiled.termEntries.containsKey("喘息未定"))
    }

    @Test
    fun activatesImmutableBinaryIndexAndPointer() {
        val root = Files.createTempDirectory("limbus-index-test")
        val compiler = TranslationIndexCompiler().apply {
            add(record("BattleKeywords.json", "1", "name", "Sinner", "罪人"))
        }
        val compiled = compiler.compile("2026071001", "archive-sha")

        val indexFile = TranslationIndexStore(root).activate(compiled)

        assertTrue(indexFile.exists())
        assertTrue(indexFile.parent.fileName.toString().contains("-s11-"))
        assertEquals(indexFile.toString().replace('\\', '/'), root.resolve("active-index.path").readText().trim())
        DataInputStream(indexFile.inputStream()).use { input ->
            assertEquals("LZTI1\u0000", String(input.readNBytes(6), Charsets.US_ASCII))
            assertEquals(11, input.readInt())
            assertEquals(1, input.readInt())
            assertEquals(1, input.readInt())
            assertEquals(0, input.readInt()) // No redundant contexts for unambiguous text.
            assertEquals("Sinner", input.readSizedUtf8())
            assertEquals("罪人", input.readSizedUtf8())
            assertEquals("Sinner", input.readSizedUtf8())
            assertEquals("罪人", input.readSizedUtf8())
        }
        val properties = Properties().apply {
            indexFile.parent.resolve("manifest.properties").inputStream().use(::load)
        }
        assertEquals("1", properties.getProperty("uniqueEntryCount"))
        assertEquals("1", properties.getProperty("termEntryCount"))
        assertEquals("1", properties.getProperty("sourceRecordCount"))
        assertEquals("0", properties.getProperty("conflictCount"))
    }

    @Test
    fun deactivationOnlyRemovesActivePointer() {
        val root = Files.createTempDirectory("limbus-index-test")
        val compiled = TranslationIndexCompiler().apply {
            add(record("MainUIText.json", "1", "content", "Sinner", "罪人"))
        }.compile("2026071001", "archive")
        val store = TranslationIndexStore(root)
        val indexFile = store.activate(compiled)

        assertTrue(store.deactivate())

        assertFalse(root.resolve("active-index.path").exists())
        assertTrue(indexFile.exists())
    }

    @Test
    fun persistsAcrossStoreInstancesAndRepairsCorruptIndex() {
        val root = Files.createTempDirectory("limbus-persistent-index")
        val compiled = TranslationIndexCompiler().apply {
            add(record("MainUIText.json", "1", "content", "囚人", "罪人"))
        }.compile("2026092102", "archive")
        val indexFile = TranslationIndexStore(root).activate(compiled)
        val expected = Files.readAllBytes(indexFile)

        assertEquals("2026092102", TranslationIndexStore(root).activeManifest()?.getProperty("version"))
        Files.write(indexFile, byteArrayOf(1, 2, 3))
        assertNull(TranslationIndexStore(root).activeManifest())

        TranslationIndexStore(root).activate(compiled)
        assertArrayEquals(expected, Files.readAllBytes(indexFile))
        assertEquals("2026092102", TranslationIndexStore(root).activeManifest()?.getProperty("version"))
        Files.delete(indexFile)
        assertNull(TranslationIndexStore(root).activeManifest())
        TranslationIndexStore(root).activate(compiled)
        assertArrayEquals(expected, Files.readAllBytes(indexFile))
    }

    @Test
    fun refusesIndexPointerOutsidePersistentVersions() {
        val firstRoot = Files.createTempDirectory("limbus-index-first")
        val secondRoot = Files.createTempDirectory("limbus-index-second")
        val compiled = TranslationIndexCompiler().apply {
            add(record("MainUIText.json", "1", "content", "囚人", "罪人"))
        }.compile("2026092102", "archive")
        val outsideIndex = TranslationIndexStore(firstRoot).activate(compiled)
        Files.write(secondRoot.resolve("active-index.path"), outsideIndex.toString().toByteArray(Charsets.UTF_8))

        assertNull(TranslationIndexStore(secondRoot).activeManifest())
    }

    @Test
    fun requiresNinetyPercentOfJapaneseSourcesBeforeActivation() {
        assertTrue(hasSufficientOriginalSources(90, 100))
        assertTrue(hasSufficientOriginalSources(9, 10))
        assertFalse(hasSufficientOriginalSources(89, 100))
        assertFalse(hasSufficientOriginalSources(0, 0))
    }

    @Test
    fun resolvesLuxcavationByIdentityFieldAndOriginalWithoutGuessingGlobalText() {
        val compiler = TranslationIndexCompiler()
        fun paired(file: String, id: String, source: String, target: String) {
            TranslationJsonPairer.pair("jp/JP_$file.json",
                """{"dataList":[{"id":"$id","content":"$source"}]}""",
                """{"dataList":[{"id":"$id","content":"$target"}]}""")
                .records.forEach(compiler::add)
        }
        paired("ProjectGS", "project_gs_exp", "経験値", "经验值")
        paired("RewardDungeonUI", "reward_dungeon_exp", "経験値", "经验")
        // Matching a reused id still requires the entire original and display field.
        paired("Other", "reward_dungeon_exp", "別の原文", "另一段原文")
        val compiled = compiler.compile("1", "archive")
        assertNull(compiled.uniqueEntries["経験値"])
        assertEquals("经验", compiled.contextualEntries[TranslationIndexCompiler.contextKey("reward_dungeon_exp", "content", "経験値")])
        assertEquals("经验值", compiled.contextualEntries[TranslationIndexCompiler.contextKey("project_gs_exp", "content", "経験値")])
        assertEquals(2, compiled.contextualEntries.size)
        assertNull(compiled.contextualEntries[TranslationIndexCompiler.contextKey("reward_dungeon_exp", "name", "経験値")])

        val file = TranslationIndexStore(Files.createTempDirectory("limbus-context")).activate(compiled)
        DataInputStream(file.inputStream()).use { input ->
            input.skipNBytes(10)
            val regular = input.readInt()
            val terms = input.readInt()
            val contexts = input.readInt()
            repeat(regular + terms) { input.readSizedUtf8(); input.readSizedUtf8() }
            val loaded = (0 until contexts).associate { input.readSizedUtf8() to input.readSizedUtf8() }
            assertEquals(compiled.contextualEntries, loaded)
            assertEquals(-1, input.read())
        }
    }

    @Test
    fun refusesConflictingContextAndPreservesMinorityContextOfDominantTranslation() {
        val compiler = TranslationIndexCompiler().apply {
            add(record("A", "diagA", "content", "同文", "第一").copy(stableId = "1"))
            add(record("B", "diagB", "content", "同文", "第二").copy(stableId = "1"))
            repeat(4) { add(record("C$it", "$it", "content", "提示", "提示甲").copy(stableId = "common$it")) }
            add(record("D", "other", "content", "提示", "提示乙").copy(stableId = "other"))
        }.compile("1", "archive")
        assertNull(compiler.contextualEntries[TranslationIndexCompiler.contextKey("1", "content", "同文")])
        assertEquals("提示甲", compiler.uniqueEntries["提示"])
        assertEquals("提示乙", compiler.contextualEntries[TranslationIndexCompiler.contextKey("other", "content", "提示")])
        assertNull(TranslationIndexCompiler.contextKey("bad\u001fid", "content", "同文"))
    }

    @Test
    fun keepsSkillNameWhenDerivedGlossaryUsesAnotherSpelling() {
        val index = TranslationIndexCompiler().apply {
            add(record("JP_Skills.json", "skill", "name", "急襲", "突击")
                .copy(stableId = "@skill:1/level:1"))
            add(record("JP_Bufs.json", "buff", "name", "[急襲]", "[突袭]")
                .copy(stableId = "@buf:1"))
        }.compile("1", "archive")
        assertEquals("突袭", index.uniqueEntries["急襲"])
        assertEquals("突击", index.contextualEntries[
            TranslationIndexCompiler.contextKey("@skill:1/level:1", "name", "急襲")])
    }

    @Test
    fun separatesStatusAndBattleKeywordWithSameIdAndOriginal() {
        val compiler = TranslationIndexCompiler()
        for ((file, target) in listOf("Bufs" to "防御等级+2", "BattleKeywords_Mirror5" to "防御等级 +2")) {
            TranslationJsonPairer.pair("jp/JP_$file.json",
                """{"dataList":[{"id":"MD512","desc":"防御レベル +2"}]}""",
                """{"dataList":[{"id":"MD512","desc":"$target"}]}""")
                .records.forEach(compiler::add)
        }
        val index = compiler.compile("1", "archive")
        assertEquals("防御等级+2", index.contextualEntries[
            TranslationIndexCompiler.contextKey("@buf:MD512", "desc", "防御レベル +2")])
        assertEquals("防御等级 +2", index.contextualEntries[
            TranslationIndexCompiler.contextKey("@battle-keyword:MD512", "desc", "防御レベル +2")])
        assertNull(index.contextualEntries[
            TranslationIndexCompiler.contextKey("MD512", "desc", "防御レベル +2")])
    }

    @Test
    fun schemaUpgradeRetainsValidatedPreviousGenerationButDoesNotReuseIt() {
        val root = Files.createTempDirectory("limbus-schema-upgrade")
        val old = root.resolve("versions/old-s10/index.bin")
        Files.createDirectories(old.parent)
        java.io.DataOutputStream(Files.newOutputStream(old)).use { output ->
            output.write("LZTI1\u0000".toByteArray()); output.writeInt(10)
            output.writeInt(0); output.writeInt(0)
        }
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(old))
            .joinToString("") { "%02x".format(it) }
        Files.write(old.parent.resolve("manifest.properties"), "schema=10\nversion=old\nindexSha256=$hash\n".toByteArray())
        Files.write(root.resolve("active-index.path"), old.toString().toByteArray())
        val store = TranslationIndexStore(root)
        assertNull(store.activeManifest())
        val compiled = TranslationIndexCompiler().apply {
            add(record("A", "1", "content", "文章", "中文"))
        }.compile("new", "archive")
        val active = store.activate(compiled)
        assertEquals(setOf("old", "new"), store.pruneAndRetainedVersions())
        assertTrue(Files.isRegularFile(old))
        assertTrue(Files.isRegularFile(active))
    }

    private fun record(
        path: String,
        id: String,
        field: String,
        source: String,
        translation: String
    ) = TranslationIndexRecord(path, id, field, source, translation)

    private fun DataInputStream.readSizedUtf8(): String {
        val size = readInt()
        return String(readNBytes(size), Charsets.UTF_8)
    }
}
