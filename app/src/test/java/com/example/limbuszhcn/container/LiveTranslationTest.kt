package com.example.limbuszhcn.container

import com.example.limbuszhcn.update.PatchFileEntry
import com.example.limbuszhcn.update.PatchManifest
import com.example.limbuszhcn.update.sha256
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import kotlin.io.path.writeText
import kotlin.io.path.readText

class LiveTranslationTest {
    @Test fun mixedFormationTagsAreResolvedBeforeTheGameJoinsTheirNames() {
        val company="formation_name_filter_Etc_L_CORP"
        val venue="formation_name_filter_contents_mirrordungeon"
        fun entry(id:String,name:String)="""{"dataList":[{"id":"$id","content":"$name"}]}"""
        val fields=ReleasedModelFields().apply{
            add("jp/JP_FormationNameEtcFilter.json",entry(company,"脑叶公司本部"))
            add("jp/JP_FormationNameFilterUI.json",entry(venue,"镜像迷宫"))
            add("jp/JP_Unrelated.json",entry(company,"同名但不同表"))
            add("jp/JP_FormationNameEtcFilter.json",entry("unrelated","无关"))
        }.fields()
        assertEquals("脑叶公司本部 · 镜像迷宫",listOf(company,venue).joinToString(" · "){fields.getValue("@ui:$itcontent")})
        assertFalse(fields.containsKey("@ui:unrelatedcontent"))
        assertFalse(fields.containsKey("$companycontent"))
    }

    @Test fun cachedCombatTextUsesTableAndSongIdentity() {
        fun line(text:String)="""{"dataList":[{"id":0,"content":"$text"}]}"""
        fun buff(text:String)="""{"dataList":[{"id":"START","description":"$text"}]}"""
        val released=ReleasedModelFields().apply {
            add("JP_BgmLyrics_A.json",line("第一首"))
            add("JP_BgmLyrics_B.json",line("第二首"))
            add("JP_ChoiceEventUI.json",line("事件"))
            add("JP_RailwayDungeonBuff.json",line("加成"))
            add("JP_DungeonStartBuffs.json",buff("初始经费"))
            add("JP_DungeonStartBuffs_MD6.json",buff("另一版本"))
            add("JP_DungeonStartBuffs_MD7.json",buff("初始经费"))
        }
        val fields=released.fields()
        assertEquals("第一首",fields["@lyrics:A/0\u001fcontent"])
        assertEquals("第二首",fields["@lyrics:B/0\u001fcontent"])
        assertEquals("事件",fields["@ui:0\u001fcontent"])
        assertEquals("加成",fields["@railway-buff:0\u001fcontent"])
        assertFalse(fields.containsKey("@start-buff:START\u001fdescription"))
        assertEquals("初始经费",ReleasedModelFields().apply{
            add("DungeonStartBuffs_MD7.json",buff("初始经费"))
        }.fields()["@start-buff:START\u001fdescription"])
    }

    @Test fun railwayChargeUsesTheActualCountParameter() {
        val table="en/EN_BuffAbilities.json"
        val source="""{"dataList":[{"id":"GiveBuffOnRoundStartToAllAlly","variation2":"Turn Start: Apply +{1} {0} Count to all allies"}]}"""
        val translated="""{"dataList":[{"id":"GiveBuffOnRoundStartToAllAlly","variation2":"全体友方获得{2}层{0}"}]}"""
        val pair=TranslationJsonPairer.pair(table,source,translated)
        assertEquals("全体友方获得{1}层{0}", pair.records.single().translation)
        assertTrue(TranslationJsonPairer.merge(table,source,translated)!!.contains("全体友方获得{1}层{0}"))
        val release=ReleasedModelFields().apply{add("JP_BuffAbilities.json",translated)}
        assertEquals("全体友方获得{1}层{0}",release.fields()["@buff-ability:GiveBuffOnRoundStartToAllAlly\u001fvariation2"])
        assertEquals("全体友方获得{2}层{0}",TranslationJsonPairer.pair("en/EN_Other.json", source, translated).records.single().translation)
    }

    @Test fun buffTemplatesKeepTypedIdentityBeforeNumbersAndKeywordsAreFormatted() {
        // Released BuffAbilities templates, not a sentence patched after formatting.
        val translated = """{"dataList":[
          {"id":"AtkDamageMultiplier","desc":"造成的伤害{0}%","variation":"{0}技能造成的伤害{1}%"},
          {"id":"RecoverSelfHpOnSucceedAttackByDmgRR2","desc":"恢复造成伤害{0}%的体力"},
          {"id":"Railway6PowderBuff","desc":"- {0}抗性+{2}，{1}抗性+{2}","variation":"- {0} 抗性+{1}","variation2":"- 无生效的效果"}
        ]}"""
        val fields = ReleasedModelFields()
        for (locale in listOf("jp", "en", "kr")) {
            val path = "$locale/${locale.uppercase()}_BuffAbilities.json"
            fields.add(path, translated)
            val original = """{"dataList":[{"id":"AtkDamageMultiplier","desc":"Damage {0}%","variation":"{0} Damage {1}%","value":99}]}"""
            val records = TranslationJsonPairer.pair(path, original, translated).records
            assertTrue(records.isNotEmpty())
            assertTrue(records.all { it.stableId == "@buff-ability:AtkDamageMultiplier" })
            val merged = JSONObject(TranslationJsonPairer.merge(path, original, translated)!!)
                .getJSONArray("dataList").getJSONObject(0)
            assertEquals(99, merged.getInt("value"))
            assertEquals("{0}技能造成的伤害{1}%", merged.getString("variation"))
        }
        assertEquals(6, fields.fields().size)
        assertEquals("恢复造成伤害{0}%的体力", fields.fields()["@buff-ability:RecoverSelfHpOnSucceedAttackByDmgRR2\u001fdesc"])
        assertEquals("- 无生效的效果", fields.fields()["@buff-ability:Railway6PowderBuff\u001fvariation2"])
        // The same ID in an unrelated table must never supply a buff template.
        fields.add("jp/JP_Bufs.json", """{"dataList":[{"id":"AtkDamageMultiplier","desc":"另一种状态说明"}]}""")
        fields.add("jp/JP_RailwayDungeonBuff.json", """{"dataList":[{"id":"AtkDamageMultiplier","content":"车站效果"}]}""")
        assertEquals("另一种状态说明", fields.fields()["@buf:AtkDamageMultiplier\u001fdesc"])
        assertEquals("造成的伤害{0}%", fields.fields()["@buff-ability:AtkDamageMultiplier\u001fdesc"])
        assertEquals("车站效果", fields.fields()["@railway-buff:AtkDamageMultiplier\u001fcontent"])
        fields.add("jp/JP_BuffAbilities-extra.json", translated.replace("造成的伤害{0}%", "冲突说明{0}%"))
        assertNull(fields.fields()["@buff-ability:AtkDamageMultiplier\u001fdesc"])
        assertEquals("{0}技能造成的伤害{1}%", fields.fields()["@buff-ability:AtkDamageMultiplier\u001fvariation"])
        assertTrue(ReleasedModelFields().apply { add("jp/JP_BuffAbilitiesOther.json", translated) }.fields().isEmpty())
    }

    @Test fun allDeclaredTutorialTablesKeepIdentityWhenJapaneseTextIsShared() {
        val families = listOf("TutorialDesc", "TutorialDesc0-4", "TutorialPopUpDesc",
            "TutorialNewUpperSkillInfoUI", "TutorialDesc_Ab", "TutorialRenewalDesc", "TutorialRenewalMainUIDesc")
        val models = ReleasedModelFields()
        val compiler = TranslationIndexCompiler()
        for (locale in listOf("jp", "en", "kr")) {
            for ((index, family) in families.withIndex()) {
                val path = "$locale/${locale.uppercase()}_$family.json"
                val original = """{"dataList":[{"id":"tutorial_$index","content":"情報を最大限表示する設定です。"}]}"""
                val translated = """{"dataList":[{"id":"tutorial_$index","content":"最大信息显示设置 $index。"}]}"""
                models.add(path, translated)
                val records = TranslationJsonPairer.pair(path, original, translated).records
                assertEquals("@tutorial:tutorial_$index", records.single().stableId)
                records.forEach(compiler::add)
            }
        }
        assertEquals(families.size, models.fields().size)
        families.indices.forEach { index ->
            assertEquals("最大信息显示设置 $index。", models.fields()["@tutorial:tutorial_$index\u001fcontent"])
        }
        assertNull(compiler.compile("release", "hash").uniqueEntries["情報を最大限表示する設定です。"])
        for (family in listOf("TutorialMainUIText", "TutorialMirrorDungeon", "Skills_Tutorial")) {
            assertTrue(ReleasedModelFields().apply {
                add("jp/JP_$family.json", """{"dataList":[{"id":"tutorial_0","content":"其他表。"}]}""")
            }.fields().isEmpty())
        }
    }

    @Test fun firstRunTutorialAndSpeakerModelsAreAvailableWithoutOriginalResources() {
        val fields = ReleasedModelFields().apply {
            add("jp/JP_TutorialRenewalDesc.json", """{"dataList":[{"id":"tuto_00_01_01_02","content":"首先请确认仪表盘。"}]}""")
            add("jp/JP_TutorialDesc0.json", """{"dataList":[{"id":"old_tutorial","content":"教程。"}]}""")
            add("jp/JP_Characters.json", """{"dataList":[{"id":2,"name":"浮士德"}]}""")
            add("jp/JP_ScenarioModelCodes-AutoCreated.json", """{"dataList":[{"id":"파우스트","name":"浮士德","nickName":"2号罪人","model":"原始模型"}]}""")
            add("jp/JP_MainUIText.json", """{"dataList":[{"id":"tuto_00_01_01_02","content":"其他表。"},{"id":2,"name":"其他名字"}]}""")
        }.fields()
        assertEquals("首先请确认仪表盘。", fields["@tutorial:tuto_00_01_01_02\u001fcontent"])
        assertEquals("教程。", fields["@tutorial:old_tutorial\u001fcontent"])
        assertEquals("浮士德", fields["@character:2\u001fname"])
        assertEquals("浮士德", fields["@scenario-model:파우스트\u001fname"])
        assertEquals("2号罪人", fields["@scenario-model:파우스트\u001fnickName"])
        assertEquals(5, fields.size)
        val conflicts = ReleasedModelFields().apply {
            add("jp/JP_TutorialDesc.json", """{"dataList":[{"id":"same","content":"甲"}]}""")
            add("jp/JP_TutorialRenewalDesc.json", """{"dataList":[{"id":"same","content":"乙"}]}""")
        }
        assertTrue(conflicts.fields().isEmpty())
    }

    @Test fun typedModelFieldsDoNotDependOnPageSourceOrResourceOrder() {
        val a = """{"dataList":[{"id":"Burn","name":"烧伤","desc":"获得[Burn]。","icon":"internal"}]}"""
        val b = a.replace("烧伤", "技能标签")
        val first = ReleasedModelFields().apply {
            add("jp/JP_BattleKeywords.json", a); add("jp/JP_SkillTag.json", b)
            add("jp/JP_BattleKeywords-extra.json", a)
        }.fields()
        val second = ReleasedModelFields().apply {
            add("jp/JP_BattleKeywords-extra.json", a); add("jp/JP_SkillTag.json", b)
            add("jp/JP_BattleKeywords.json", a)
        }.fields()
        assertEquals(first, second)
        assertEquals("烧伤", first["@battle-keyword:Burn\u001fname"])
        assertEquals("技能标签", first["@skill-tag:Burn\u001fname"])
        assertEquals("获得[Burn]。", first["@battle-keyword:Burn\u001fdesc"])
        assertFalse(first.keys.any { it.endsWith("icon") })
        for (rows in listOf(listOf(a, b, a), listOf(b, a, a))) {
            val conflicts = ReleasedModelFields()
            rows.forEachIndexed { i, row -> conflicts.add("jp/JP_BattleKeywords-$i.json", row) }
            assertFalse(conflicts.fields().containsKey("@battle-keyword:Burn\u001fname"))
        }
        assertTrue(ReleasedModelFields().apply { add("jp/JP_Unknown.json", a) }.fields().isEmpty())
        assertTrue(ReleasedModelFields().apply {
            add("jp/JP_BattleKeywords.json", """{"files":["BattleKeywords.json"]}""")
        }.fields().isEmpty())
    }

    @get:Rule val temporary = TemporaryFolder()
    private val cache get() = temporary.root.toPath()
    private val source = """{"dataList":[{"id":2,"content":"次の文","voicefile":"v2"},{"id":1,"content":"開始","model":"source","cost":17}]}"""
    private val translated = """{"dataList":[{"id":1,"content":"开始","model":"wrong","cost":999},{"id":2,"content":"下一句","voicefile":"wrong"}]}"""
    private fun prepare(names: List<String> = listOf("JP_UI.json"), text: String = translated,
                        texts: Map<String, String> = emptyMap()): LiveTranslationStore {
        val directory = cache.resolve("patch-cache/200")
        Files.createDirectories(directory)
        val entries = names.mapIndexed { i, key ->
            val path = directory.resolve("$i.json"); path.writeText(texts[key] ?: text)
            PatchFileEntry("$i.json", "$i.json", "jp/$key", Files.size(path), path.sha256())
        }
        val manifest = PatchManifest("200", 200, "a".repeat(64), entries.size, entries.size, entries)
        return LiveTranslationStore(cache).also { it.prepare(directory, manifest) { key -> key } }
    }

    @Test fun oneSessionKeepsNoticesOnTheVerifiedGenerationAndPreservesFontChecks() {
        val store = prepare()
        val session = store.openSession()
        assertEquals("200", session.notices!!.version)
        assertTrue(session.translator!!.translate("JP_UI", source)!!.contains("开始"))
        cache.resolve("translation-index/live-fonts.bin").writeText("corrupt")
        val badFont = store.openSession()
        assertNull(badFont.translator)
        assertEquals(session.notices, badFont.notices)
        store.deactivate()
        assertEquals(LiveTranslationStore.Session(null, null), store.openSession())
    }

    @Test fun startupGeneratesOnlyRequiredSourcePathsAndStopsAtTheFirstValidOriginal() {
        val primary = Files.createDirectories(cache.resolve("primary"))
        val secondary = Files.createDirectories(cache.resolve("secondary"))
        val storage = ContainerWorkspaceStorage(primary, indexFallbackRoot = secondary)
        storage.indexSourceReaderForLocale { error("No competing sources") }
        Files.createDirectories(secondary.resolve("jp"))
        storage.indexSourceReaderForLocale { error("Only one source") }
        Files.createDirectories(primary.resolve("jp")).resolve("JP_UI.json").writeText(source)
        val path = "${storage.rootPath()}/jp/JP_UI.json"
        val read = storage.indexSourceReaderForLocale { locale ->
            assertEquals("jp", locale)
            sequence { yield(path); error("Traversed beyond the first valid original") }
        }
        assertArrayEquals(source.toByteArray(), read(path, 4096))
    }

    @Test fun releasedMixedScriptNamesKeepFontProvenanceAndOldCataloguesRebuild() {
        val mixed = translated.replace("开始", "し协会 南部5科")
        val store = prepare(text = mixed)
        val fonts = cache.resolve("translation-index/live-fonts.bin")
        assertTrue(Files.readAllBytes(fonts).toString(Charsets.UTF_8).contains("し协会 南部5科"))
        assertTrue(store.open()!!.translate("JP_UI", source)!!.contains("し协会 南部5科"))
        val descriptor = cache.resolve("translation-index/live-resources.json")
        val json = JSONObject(descriptor.readText()).put("schema", 2)
        descriptor.writeText(json.toString())
        assertNull(store.read())
        assertNotNull(prepare(text = mixed).open())
    }

    @Test fun sameInstalledPackageRebuildsPreBuffModelCatalogue() {
        val json = """{"dataList":[{"id":"AtkDamageMultiplier","desc":"造成的伤害{0}%"}]}"""
        val store = prepare(listOf("JP_BuffAbilities.json"), json)
        val descriptor = cache.resolve("translation-index/live-resources.json")
        descriptor.writeText(JSONObject(descriptor.readText()).put("schema", 8).toString())
        assertNull(store.read())
        assertNotNull(prepare(listOf("JP_BuffAbilities.json"), json).open())
        val catalogue = Files.readAllBytes(cache.resolve("translation-index/live-fonts.bin"))
            .toString(Charsets.UTF_8)
        assertTrue(catalogue.contains("@buff-ability:AtkDamageMultiplier\u001fdesc"))
        assertTrue(Files.isRegularFile(cache.resolve("patch-cache/200/0.json")))
    }

    @Test fun previousProofCatalogueRemainsReadableUntilSameReleaseIsRebuilt() {
        val skill = """{"dataList":[{"id":2050111,"levelList":[{"level":3,"desc":"[WhenUse] 使自身获得2层守护 "}]}]}"""
        val names = listOf("JP_Skills_Ego.json")
        val store = prepare(names,skill)
        val descriptor = cache.resolve("translation-index/live-resources.json")
        val fonts = cache.resolve("translation-index/live-fonts.bin")
        val oldHash = fonts.sha256()
        val freshRevision = requireNotNull(store.read()).catalogueRevision
        for (previous in listOf(19, 20, 21, 22, 23, 24, 28, 30)) {
            descriptor.writeText(JSONObject(descriptor.readText()).put("schema", previous).toString())
            assertEquals(previous, store.read()?.catalogueRevision)
            assertNotNull(store.open())
        }
        descriptor.writeText(JSONObject(descriptor.readText()).put("schema", 10).toString())
        assertEquals(10,store.read()?.catalogueRevision)
        assertNotNull(store.open())
        val invalid = cache.resolve("patch-cache/201")
        Files.createDirectories(invalid)
        val path = invalid.resolve("bad.json")
        path.writeText("broken json")
        val file = PatchFileEntry("bad.json","bad.json","jp/JP_Skills_Ego.json",Files.size(path),path.sha256())
        val bad = PatchManifest("201",201,"b".repeat(64),1,1,listOf(file))
        assertThrows(IllegalArgumentException::class.java) { store.prepare(invalid,bad) { it } }
        assertEquals(oldHash,fonts.sha256())
        assertEquals(10,store.read()?.catalogueRevision)
        assertNotNull(store.open())
        val rebuilt = prepare(names,skill)
        assertEquals(freshRevision, rebuilt.read()?.catalogueRevision)
        assertTrue(Files.readAllBytes(fonts).toString(Charsets.UTF_8)
            .contains("@legacy-skill-proof:@skill:2050111/level:3\u001fdesc"))
    }

    @Test fun firstSessionTranslatesResourcesAsTheyArriveWithoutOriginalFilesOrRestart() {
        val store = prepare(listOf("JP_UI.json", "JP_Story.json"))
        assertFalse(Files.exists(cache.resolve("Localize")))
        val running = requireNotNull(store.open())
        val ui = JSONObject(requireNotNull(running.translate("JP_UI", source))).getJSONArray("dataList")
        assertEquals("下一句", ui.getJSONObject(0).getString("content"))
        assertEquals("v2", ui.getJSONObject(0).getString("voicefile"))
        assertEquals("开始", ui.getJSONObject(1).getString("content"))
        assertEquals("source", ui.getJSONObject(1).getString("model"))
        assertEquals(17, ui.getJSONObject(1).getInt("cost"))
        // A later read in this same instance models text downloaded after login.
        assertNotNull(running.translate("Localize/jp/JP_Story.json", source))
        val changed = source.replace("次の文", "更新後の文")
        assertNotNull(running.translate("JP_Story", changed))
        assertNull(running.translate("JP_Story", """{"dataList":[{"id":9,"content":"新章"}]}"""))
        assertNotNull(store.open()!!.translate("JP_UI", source))
        val installer = ContainerPatchInstaller(cache, ContainerWorkspaceStorage(cache.resolve("Localize")))
        assertEquals("200", installer.uninstallLatest().version)
        assertNull(store.open())
    }

    @Test fun resourcesAreScopedAndAmbiguousNamesAreNotGuessed() {
        val runtime = prepare(listOf("a/JP_UI.json", "b/JP_UI.json")).open()!!
        assertNull(runtime.translate("JP_UI", source))
        assertNotNull(runtime.translate("jp/a/JP_UI.json", source))
        assertNull(runtime.translate("en/a/JP_UI.json", source))
        assertNull(runtime.translate("jp/a/../b/JP_UI.json", source))
        assertNull(runtime.translate("/other/JP_UI.json", source))
        assertNull(runtime.translate("JP_Unknown", source))
    }

    @Test fun rpgRouteFilesResolveIdenticalLineKeysBeforeModelRegistration() {
        fun line(text: String, speaker: String = "？？？") = """{"dataList":[{"key":"D1011","texts":[{"index":0,"text":"$text","speaker":"$speaker"}]}]}"""
        val first = "RPGSystem/JP_rpg-loc-dialogue-floor-1.json"
        val second = "RPGSystem/JP_rpg-loc-dialogue-floor-1-b.json"
        val texts = mapOf(first to line("真是意外……"), second to line("怎么会……"))
        val fields = ReleasedModelFields().apply { texts.forEach { (file, text) -> add("jp/$file", text) } }
        assertNull(fields.fields()["@rpg-dialogue:D1011/text:0\u001ftext"])
        val runtime = prepare(texts.keys.toList(), texts = texts).open()!!
        for (locale in listOf("en", "jp", "kr")) {
            for ((file, expected) in listOf(first to "真是意外……", second to "怎么会……")) {
                val path = "/game/files/Assets/Resources_moved/Localize/$locale/" + file.replace("JP_", "${locale.uppercase()}_")
                val result = JSONObject(requireNotNull(runtime.translate(path, line("Surprise, surprise...", "???"))))
                    .getJSONArray("dataList").getJSONObject(0)
                assertEquals("D1011", result.getString("key"))
                val row = result.getJSONArray("texts").getJSONObject(0)
                assertEquals(0, row.getInt("index"))
                assertEquals(expected, row.getString("text"))
                assertEquals("？？？", row.getString("speaker"))
            }
        }
        assertNull(runtime.translate("Localize/en/Other/EN_rpg-loc-dialogue-floor-1.json", line("Surprise, surprise...")))
        assertNull(runtime.translate("Localize/en/RPGSystem/EN_rpg-loc-dialogue-floor-1-c.json", line("Surprise, surprise...")))
    }

    @Test fun rpgLogUsesLocalizedSpeakerEvenWhenTheDialogueIsOnlyPunctuation() {
        val file = "RPGSystem/JP_rpg-loc-dialogue-floor-1.json"
        val ui = "RPGSystem/JP_rpg-loc-ui-common-a1c10p1.json"
        val source = """{"dataList":[{"key":"D1012","texts":[{"index":1,"text":"......","speaker":"Sinclair"}]}]}"""
        val texts = mapOf(file to source.replace("Sinclair", "辛克莱").replace("......", "……"),
            ui to """{"dataList":[{"key":"Common_Ok","text":"确认"}]}""")
        val runtime = prepare(texts.keys.toList(), texts = texts).open()!!
        val row = JSONObject(requireNotNull(runtime.translate("Localize/en/" + file.replace("JP_", "EN_"), source)))
            .getJSONArray("dataList").getJSONObject(0).getJSONArray("texts").getJSONObject(0)
        assertEquals("辛克莱", row.getString("speaker"))
        assertEquals("……", row.getString("text"))
        val button = JSONObject(requireNotNull(runtime.translate("Localize/en/" + ui.replace("JP_", "EN_"),
            """{"dataList":[{"key":"Common_Ok","text":"Confirm"}]}""")))
            .getJSONArray("dataList").getJSONObject(0)
        assertEquals("确认", button.getString("text"))
    }

    @Test fun gameLanguageDoesNotChangeTheIdentityOfATranslatedTable() {
        val runtime = prepare(listOf("menu/JP_UI.json")).open()!!
        for ((key, first, second) in listOf(
            Triple("en/menu/EN_UI.json", "Next", "Start"),
            Triple("assets/Localize/kr/menu/KR_UI.json", "다음", "시작"),
            Triple("JP_UI", "次の文", "開始")
        )) {
            val original = source.replace("次の文", first).replace("開始", second)
            val items = JSONObject(requireNotNull(runtime.translate(key, original))).getJSONArray("dataList")
            assertEquals("下一句", items.getJSONObject(0).getString("content"))
            assertEquals("v2", items.getJSONObject(0).getString("voicefile"))
            assertEquals(17, items.getJSONObject(1).getInt("cost"))
            assertEquals("开始", items.getJSONObject(1).getString("content"))
        }
        assertNull(runtime.translate("en/menu/KR_UI.json", source))
        assertNull(runtime.translate("en/battle/EN_UI.json", source))
        assertNull(runtime.translate("de/menu/DE_UI.json", source))
    }

    @Test fun readsExactLocaleTablesFromTheGameDownloadStagingLayout() {
        val runtime = prepare(listOf("menu/JP_UI.json", "other/JP_UI.json")).open()!!
        val english = """{"dataList":[{"id":1,"content":"Next"},{"id":2,"content":"Start"}]}"""
        val stable = runtime.translate("Localize/en/menu/EN_UI.json", english)
        assertNotNull(stable)
        assertEquals(stable, runtime.translate(
            "/game/files/Assets/Resources_moved/Localize/Temp/LocalizeTemp_en/LocalizeTemp_en/menu/EN_UI.json",
            english,
        ))
        assertEquals(stable, runtime.translate(
            "Temp/LocalizeTemp_en/LocalizeTemp_en/menu/EN_UI", english,
        ))
        assertNull(runtime.translate("Localize/Temp/LocalizeTemp_en/LocalizeTemp_jp/menu/EN_UI.json", english))
        assertNull(runtime.translate("Localize/Temp/LocalizeTemp_en/LocalizeTemp_en/menu/KR_UI.json", english))
        assertNull(runtime.translate("Localize/Temp/LocalizeTemp_en/LocalizeTemp_en/unknown/EN_UI.json", english))
        assertNull(runtime.translate("Localize/Temp/LocalizeTemp_en/LocalizeTemp_en/menu//EN_UI.json", english))
        assertNull(runtime.translate("Localize/Temp/LocalizeTemp_en/LocalizeTemp_en/../menu/EN_UI.json", english))
    }

    @Test fun duplicateIdsAndUnmatchedLeavesRetainTheOriginal() {
        assertTrue(TranslationJsonPairer.releasedTexts("""{"files":["UI.json"]}""").isEmpty())
        val original = """{"dataList":[{"id":1,"content":"甲"},{"id":1,"content":"乙"},{"id":3,"content":"未翻訳"}]}"""
        assertNull(TranslationJsonPairer.merge("jp/JP_UI.json", original, translated))
        val target = """{"dataList":[{"id":2,"content":""},{"id":1,"content":"开始"}]}"""
        val out = JSONObject(TranslationJsonPairer.merge("jp/JP_UI.json", source, target)!!).getJSONArray("dataList")
        assertEquals("次の文", out.getJSONObject(0).getString("content"))
        assertEquals("开始", out.getJSONObject(1).getString("content"))
    }

    @Test fun consolidatedSeasonPartitionsRequireCompleteIdentityCoverage() {
        val runtime = prepare(listOf("JP_UserBanner.json")).open()!!
        val partition = """{"dataList":[{"id":1,"content":"Start","model":"actual"}]}"""
        for (path in listOf("EN_UserBanner-a1c7p3", "Localize/jp/JP_UserBanner-a1c8p1.json",
            "Temp/LocalizeTemp_kr/LocalizeTemp_kr/KR_UserBanner-a1c8p1.json")) {
            val row = JSONObject(runtime.translate(path, partition)!!).getJSONArray("dataList").getJSONObject(0)
            assertEquals("开始", row.getString("content"))
            assertEquals("actual", row.getString("model"))
        }
        assertNull(runtime.translate("EN_UserBanner-a1c7p3", partition.replace("Start", "Start\",\"desc\":\"Unmapped")))
        assertNull(runtime.translate("EN_UserBanner-a1c7p3", partition.replace("\"id\":1,", "")))
        assertNull(runtime.translate("EN_UserBanner-a1c7p3", partition.replace("\"id\":1", "\"id\":3")))
        assertNull(runtime.translate("EN_OtherBanner-a1c7p3", partition))
        assertNull(runtime.translate("jp/other/JP_UserBanner-a1c7p3.json", partition))
        assertNull(runtime.translate("EN_UserBanner-unrelated", partition))
        assertNull(runtime.translate("EN_UserBanner-a1c7p3", """{"dataList":[]}"""))
        // An exact partition always wins; no base fallback when it has missing IDs.
        val exact = prepare(listOf("JP_UserBanner.json", "JP_UserBanner-a1c7p3.json"),
            """{"dataList":[{"id":3,"content":"其他"}]}""").open()!!
        assertNull(exact.translate("EN_UserBanner-a1c7p3", partition))
    }

    @Test fun allReleasedDisplayFieldsKeepFontCoverageWithoutRelaxingTranslationPairing() {
        val official = """{"dataList":[
            {"id":1,"name":"雪原岔道","model":"内部模型","simpleDesc":[
                {"abilityID":3,"simpleDesc":"增加强度"},
                {"abilityID":3,"simpleDesc":"增加层数"}]},
            {"id":1,"name":"雪原十字路口","result":["事件结果"],
             "files":["内部文件"],"desc":"坏字\ufffd"}]}"""
        assertEquals(setOf("雪原岔道", "雪原十字路口", "增加强度", "增加层数", "事件结果"),
            TranslationJsonPairer.releasedTexts(official).toSet())
        val source = """{"dataList":[{"id":1,"name":"原文一"},{"id":1,"name":"原文二"}]}"""
        assertNull(TranslationJsonPairer.merge("jp/JP_UI.json", source, official))
        val store = prepare(text = official)
        val catalogue = Files.readAllBytes(cache.resolve("translation-index/live-fonts.bin")).toString(Charsets.UTF_8)
        assertTrue(catalogue.contains("雪原岔道") && catalogue.contains("增加层数"))
        assertFalse(catalogue.contains("内部模型") || catalogue.contains("内部文件"))
        assertNotNull(store.open())
    }

    @Test fun nestedSkillDescriptionsUseTheExistingPairingPolicyAndKeepNumbers() {
        val original = """{"dataList":[{"id":11,"name":"技","levelList":[{"level":1,"coinlist":[{"coindescs":[{"desc":"命中時"}]}],"power":7}]}]}"""
        val target = original.replace("技", "技能").replace("命中時", "命中时").replace("\"power\":7", "\"power\":99")
        val merged = TranslationJsonPairer.merge("jp/JP_Skills.json", original, target)!!
        assertTrue(merged.contains("命中时")); assertTrue(merged.contains("\"power\":7"))
        assertFalse(merged.contains("99"))
    }

    @Test fun corruptSnapshotOrResourceCannotBeUsedAndDisableRemovesTheLivePath() {
        val store = prepare(); val running = store.open()!!
        cache.resolve("patch-cache/200/0.json").writeText(translated.replace("开始", "错误"))
        assertThrows(IllegalArgumentException::class.java) { running.translate("JP_UI", source) }
        cache.resolve("translation-index/live-fonts.bin").writeText("corrupt")
        assertNull(store.open())
        store.deactivate(); assertNull(store.read())
    }
}
