package com.example.limbuszhcn.container

import com.example.limbuszhcn.update.PatchFileEntry
import com.example.limbuszhcn.update.PatchManifest
import com.example.limbuszhcn.update.sha256
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.file.Files
import kotlin.io.path.writeText

/** #158 screenshots cross-checked against game509 EN + LLC2026121101 tables.
 * These are exact table/ID regressions, not Android rendered-screen acceptance.
 */
class Issue158TranslationPathsTest {
    @get:Rule val temporary = TemporaryFolder()
    private val cache get() = temporary.root.toPath()

    private fun table(field: String = "content", vararg rows: Pair<String, String>): String =
        JSONObject().put("dataList", JSONArray().apply {
            rows.forEach { (id, text) -> put(JSONObject().put("id", id).put(field, text).put("value", 17)) }
        }).toString()

    private fun runtime(tables: Map<String, String>): LiveResourceTranslator {
        val directory = cache.resolve("patch-cache/158")
        Files.createDirectories(directory)
        val entries = tables.entries.mapIndexed { index, (name, text) ->
            val path = directory.resolve("$index.json")
            path.writeText(text)
            PatchFileEntry("$index.json", "$index.json", "jp/JP_$name.json", Files.size(path), path.sha256())
        }
        val manifest = PatchManifest("158", 158, "a".repeat(64), entries.size, entries.size, entries)
        return LiveTranslationStore(cache).also { it.prepare(directory, manifest) { key -> key } }.open()!!
    }

    @Test fun eventAndHealingTitlesCarryExactUiIdentityBeforeFormatting() {
        val choices = table(rows = arrayOf("event_expected_success_rate_format" to "预计成功率：{0}"))
        val healing = table(rows = arrayOf(
            "dungeon_shop_heal_title_all_season5" to "全体罪人少量恢复。",
            "dungeon_shop_heal_title_one_season5" to "1名罪人大量恢复。",
            "dungeon_shop_revive_title_one_season5" to "复活一名罪人。",
        ))
        val released = ReleasedModelFields().apply {
            add("jp/JP_ChoiceEventUI.json", choices)
            add("jp/JP_MirrorDungeonUI_5.json", healing)
        }
        assertEquals("预计成功率：{0}", released.fields()["@ui:event_expected_success_rate_format\u001fcontent"])
        assertEquals("1名罪人大量恢复。", released.fields()["@ui:dungeon_shop_heal_title_one_season5\u001fcontent"])
        assertEquals(4, released.fields().size)
        assertFalse(released.fields().keys.any { it.startsWith("@tutorial:") || it.endsWith("\u001fvalue") })
        // A matching bare ID in an unrelated file cannot supply a UI override.
        released.add("jp/JP_Unrelated.json", choices.replace("预计成功率", "错误归属"))
        assertEquals("预计成功率：{0}", released.fields()["@ui:event_expected_success_rate_format\u001fcontent"])
    }

    @Test fun eventAndHealingExactResourcePathsWorkAcrossAllSupportedLocales() {
        val id = "event_expected_success_rate_format"
        val healId = "dungeon_shop_heal_title_one_season5"
        val run = runtime(mapOf(
            "ChoiceEventUI" to table(rows = arrayOf(id to "预计成功率：{0}")),
            "MirrorDungeonUI_5" to table(rows = arrayOf(healId to "1名罪人大量恢复。")),
        ))
        for (locale in listOf("en", "jp", "kr")) {
            for ((file, key, source) in listOf(
                Triple("ChoiceEventUI", id, "Predicted Odds: {0}"),
                Triple("MirrorDungeonUI_5", healId, "Greatly heal a single Sinner."),
            )) {
                val path = "Localize/Temp/LocalizeTemp_$locale/LocalizeTemp_$locale/${locale.uppercase()}_$file.json"
                val row = JSONObject(run.translate(path, table(rows = arrayOf(key to source)))!!)
                    .getJSONArray("dataList").getJSONObject(0)
                assertEquals(if (key == id) "预计成功率：{0}" else "1名罪人大量恢复。", row.getString("content"))
                assertEquals(key, row.getString("id"))
                assertEquals(17, row.getInt("value"))
            }
        }
        assertNull(run.translate("en/EN_Unrelated.json", table(rows = arrayOf(id to "Predicted Odds: {0}"))))
        assertNull(run.translate("en/KR_ChoiceEventUI.json", table(rows = arrayOf(id to "Predicted Odds: {0}"))))
    }

    // The source strings/IDs here are from the archived b509 EN resources, not
    // reconstructed from the rendered screenshots. A host-side substitution
    // only checks preservation of the format arguments, not the game renderer.
    @Test fun exactEventSuccessBandsAndOddsTemplateKeepTheirOwnResourceIdentity() {
        val bands = "Localize/Temp/LocalizeTemp_en/LocalizeTemp_en/EN_SuccessRate.json"
        val odds = "Localize/Temp/LocalizeTemp_en/LocalizeTemp_en/EN_ChoiceEventUI.json"
        val oddsId = "event_expected_success_rate_format"
        val source = table(rows = arrayOf(
            "event-very-high" to "Very High", "event-normal" to "Normal", "event-low" to "Low",
            "normal" to "Neutral", "low" to "Struggling", "unrelated-band" to "Normal",
        ))
        val run = runtime(mapOf(
            "SuccessRate" to table(rows = arrayOf(
                "event-low" to "低", "event-normal" to "一般", "event-very-high" to "极高",
                "normal" to "均势", "low" to "劣势",
            )),
            "ChoiceEventUI" to table(rows = arrayOf(oddsId to "预计成功率：{0}")),
        ))
        val translated = rowsById(run.translate(bands, source)!!)
        assertEquals(listOf("event-very-high", "event-normal", "event-low", "normal", "low", "unrelated-band"),
            translated.keys.toList())
        assertEquals(listOf("极高", "一般", "低", "均势", "劣势", "Normal"),
            translated.values.map { it.getString("content") })
        assertTrue(translated.values.all { it.getInt("value") == 17 })
        val oddsSource = table(rows = arrayOf(oddsId to "Predicted Odds: {0}"))
        val pattern = rowsById(run.translate(odds, oddsSource)!!).getValue(oddsId).getString("content")
        assertEquals("预计成功率：{0}", pattern)
        assertEquals("预计成功率：极高", pattern.replace("{0}", translated.getValue("event-very-high").getString("content")))
        assertNull(run.translate(odds, source))
        assertNull(run.translate(bands, oddsSource))
        assertNull(run.translate("en/EN_Unrelated.json", source))
    }

    @Test fun exactHealingDescriptionsRetainBothArgumentsAndDoNotBorrowAcrossTables() {
        val one = "dungeon_shop_heal_desc_one_hp_perc_mp_int"
        val all = "dungeon_shop_heal_desc_all_hp_perc_mp_int"
        val oneEn = "The selected Sinner heals {0}% HP and {1} SP"
        val allEn = "All Sinners heal {0}% HP and {1} SP"
        val oneZh = "所选罪人恢复{0}%体力和{1}点理智值"
        val allZh = "全体罪人恢复{0}%体力和{1}点理智值"
        val release = table(rows = arrayOf(all to allZh, one to oneZh))
        val title = "dungeon_shop_heal_title_one_season5"
        val run = runtime(mapOf(
            "MirrorDungeonUI_2" to release,
            "MirrorDungeonUI_5" to table(rows = arrayOf(title to "1名罪人大量恢复。")),
        ))
        val source = table(rows = arrayOf(one to oneEn, all to allEn, "unrelated-heal" to oneEn))
        val path = "Localize/Temp/LocalizeTemp_en/LocalizeTemp_en/EN_MirrorDungeonUI_2.json"
        val translated = rowsById(run.translate(path, source)!!)
        assertEquals(listOf(one, all, "unrelated-heal"), translated.keys.toList())
        assertEquals(listOf(oneZh, allZh, oneEn), translated.values.map { it.getString("content") })
        assertTrue(translated.values.all { it.getInt("value") == 17 })
        assertEquals("所选罪人恢复50%体力和45点理智值",
            translated.getValue(one).getString("content").replace("{0}", "50").replace("{1}", "45"))
        assertEquals("全体罪人恢复20%体力和15点理智值",
            translated.getValue(all).getString("content").replace("{0}", "20").replace("{1}", "15"))
        assertNull(run.translate("en/EN_MirrorDungeonUI_5.json", source))
        assertNull(run.translate("en/EN_Unrelated.json", source))

        val fields = ReleasedModelFields().apply { add("JP_MirrorDungeonUI_2.json", release) }.fields()
        assertEquals(setOf("@ui:$one\u001fcontent", "@ui:$all\u001fcontent"), fields.keys)
        assertEquals(oneZh, fields["@ui:$one\u001fcontent"])
        assertEquals(allZh, fields["@ui:$all\u001fcontent"])
    }

    @Test fun successRateModelSeparatesCombatFromEventBandsAndRejectsConflicts() {
        // The b509 RemoteLocalizeFileList.ui manifest names SuccessRate.
        // Similar combat odds must not become event model substitutions.
        val labels = linkedMapOf("event-very-high" to "极高", "event-high" to "高", "event-normal" to "一般",
            "event-low" to "低", "event-very-low" to "极低", "event-impossible" to "不可选中",
            "very-high" to "绝对优势", "high" to "优势", "normal" to "均势", "low" to "劣势",
            "very-low" to "绝对劣势", "impossible" to "不可选中")
        val release = table(rows = (labels.toList() + listOf(
            "unknown" to "不应纳入", "event-unknown" to "不应纳入",
        )).toTypedArray())
        val other = ReleasedModelFields().apply { add("jp/JP_Unrelated.json", release) }
        assertTrue(other.fields().isEmpty())
        val models = ReleasedModelFields().apply { add("jp/JP_SuccessRate.json", release) }
        assertEquals(labels.mapKeys { "@ui:${it.key}\u001fcontent" }, models.fields())
        models.add("jp/JP_Unrelated.json", table(rows = arrayOf("event-normal" to "错误归属")))
        assertEquals("一般", models.fields()["@ui:event-normal\u001fcontent"])
        models.add("jp/JP_ChoiceEventUI.json", table(rows = arrayOf("event-normal" to "不应借用")))
        models.add("jp/JP_SuccessRate.json", release)
        assertFalse(models.fields().containsKey("@ui:event-normal\u001fcontent"))
        assertEquals("极高", models.fields()["@ui:event-very-high\u001fcontent"])
        assertEquals("均势", models.fields()["@ui:normal\u001fcontent"])
        models.add("jp/JP_SuccessRate.json", table(rows = arrayOf("high" to "冲突")))
        assertFalse(models.fields().containsKey("@ui:high\u001fcontent"))
        assertEquals("高", models.fields()["@ui:event-high\u001fcontent"])
    }

    @Test fun japaneseClashLabelIsNotAGlobalReplacement() {
        val rows = table(rows = arrayOf("high" to "有利", "event-high" to "高い", "other" to "有利"))
        val run = runtime(mapOf("SuccessRate" to table(rows = arrayOf("high" to "优势", "event-high" to "高"))))
        val result = rowsById(run.translate("jp/JP_SuccessRate.json", rows)!!)
        assertEquals(listOf("优势","高","有利"), result.values.map { it.getString("content") })
        assertNull(run.translate("jp/JP_Unrelated.json", rows))
    }

    private fun rowsById(text: String): Map<String, JSONObject> {
        val data = JSONObject(text).getJSONArray("dataList")
        return (0 until data.length()).map(data::getJSONObject).associateBy { it.getString("id") }
    }

    @Test fun aReusablePreEventOddsCatalogueIsRebuiltWithoutRedownloadingTheRelease() = verifyRebuild(30)

    @Test fun eventOnlyCatalogueRebuildsCombatOddsFromSamePack() = verifyRebuild(31)

    private fun verifyRebuild(revision: Int) {
        val directory=cache.resolve("patch-cache/158-upgrade")
        Files.createDirectories(directory)
        val prefix="@ui:"
        val suffix="\u001fcontent"
        val id="event_expected_success_rate_format"
        val bands=linkedMapOf("event-very-high" to "极高","event-high" to "高","event-normal" to "一般",
            "event-low" to "低","event-very-low" to "极低","event-impossible" to "不可选中",
            "high" to "优势","low" to "劣势")
        val entries=listOf(
            "ChoiceEventUI" to table(rows=arrayOf(id to "预计成功率：{0}")),
            "SuccessRate" to table(rows=bands.toList().toTypedArray())
        ).map { (name,contents) ->
            val file=directory.resolve("$name.json")
            file.writeText(contents)
            PatchFileEntry(file.fileName.toString(),file.fileName.toString(),"jp/JP_$name.json",Files.size(file),file.sha256())
        }
        val manifest=PatchManifest("158-cache",158,"a".repeat(64),entries.size,entries.size,entries)
        val store=LiveTranslationStore(cache)
        store.prepare(directory,manifest) { it }
        val font=cache.resolve("translation-index/live-fonts.bin")
        val descriptor=cache.resolve("translation-index/live-resources.json")
        val (labels,fields)=readCatalogue(font)
        val expected=bands.mapKeys { prefix+it.key+suffix }
        assertEquals(expected,fields.filterKeys(expected::containsKey))

        // Exact old LZFC2 wire shape: 1.3 (revision 30) knew the odds
        // wrapper but had no scoped SuccessRate bands. Its manifest/content
        // hashes remain valid, so only proof-catalogue revision can miss reuse.
        val stale=fields.filterKeys { it !in expected || revision == 31 && it.startsWith("@ui:event-") }
        val header=byteArrayOf(76,90,70,67,50,0)
        DataOutputStream(Files.newOutputStream(font)).use { out->
            fun text(value:String) {
                val bytes=value.toByteArray(Charsets.UTF_8)
                out.writeInt(bytes.size);out.write(bytes)
            }
            out.write(header);out.writeInt(labels.size);labels.forEach(::text)
            out.writeInt(stale.size);stale.forEach { (key,value)->text(key);text(value) }
        }
        val cached=JSONObject(String(Files.readAllBytes(descriptor), Charsets.UTF_8)).put("schema", revision).put("fontHash", font.sha256())
        descriptor.writeText(cached.toString())
        assertEquals(revision,store.read()?.catalogueRevision)
        val prepared=store.prepare(directory,manifest) { it }
        assertEquals(expected,readCatalogue(font).second.filterKeys(expected::containsKey))
        assertTrue(prepared.catalogueRevision > revision)
        var rebuiltAgain=false
        val reused=store.prepare(directory,manifest,progress={_,_->rebuiltAgain=true}) { it }
        assertFalse(rebuiltAgain)
        assertEquals(prepared.fontHash,reused.fontHash)
    }

    private fun readCatalogue(file:java.nio.file.Path):Pair<List<String>,Map<String,String>> =
        DataInputStream(Files.newInputStream(file)).use { input->
            val header=ByteArray(6).also(input::readFully)
            assertArrayEquals(byteArrayOf(76,90,70,67,50,0),header)
            fun text():String {
                val bytes=ByteArray(input.readInt()).also(input::readFully)
                return bytes.toString(Charsets.UTF_8)
            }
            val labels=List(input.readInt()) { text() }
            val fields=(0 until input.readInt()).associate { text() to text() }
            assertEquals(-1,input.read())
            labels to fields
        }

    @Test fun startBuffSeasonCollisionsNeverChooseTheNewestOrLastLoadedText() {
        val id = "ADDITIONAL_FLOOR_THEME_SLOT"
        val base = "<color=#5bffde>主题卡包出现数量</color> +{0}"
        val md6 = "<color=#5bffde>主题卡包</color>出现数量 +{0}"
        val md7 = "<color=#627eff>主题卡包</color>出现数量 +{0}"
        val tables = linkedMapOf(
            "DungeonStartBuffs" to table("description", id to base),
            "DungeonStartBuffs_MD6" to table("description", id to md6),
            "DungeonStartBuffs_MD7" to table("description", id to md7),
        )
        for (order in listOf(tables.entries.toList(), tables.entries.reversed())) {
            val released = ReleasedModelFields()
            order.forEach { (name, text) -> released.add("jp/JP_$name.json", text) }
            assertNull(released.fields()["@start-buff:$id\u001fdescription"])
        }
        // The resource path still proves the season. The model catalogue's
        // deliberate conflict rejection must not prevent exact resource merge.
        val run = runtime(tables)
        for ((name, expected) in listOf("DungeonStartBuffs" to base,
            "DungeonStartBuffs_MD6" to md6, "DungeonStartBuffs_MD7" to md7)) {
            val source = table("description", id to "<color=#5bffde>Theme Pack Selection</color> +{0}")
            val row = JSONObject(run.translate("en/EN_$name.json", source)!!).getJSONArray("dataList").getJSONObject(0)
            assertEquals(expected, row.getString("description"))
            assertEquals(17, row.getInt("value"))
        }
        assertNull(run.translate("en/EN_DungeonStartBuffs_MD8.json", table("description", id to "unknown season")))
    }

    @Test fun incompleteAndConflictingUiRecordsRemainUnscopedInsteadOfBorrowingText() {
        val id = "event_expected_success_rate_format"
        val released = ReleasedModelFields().apply {
            add("JP_ChoiceEventUI.json", table(rows = arrayOf(id to "预计成功率：{0}")))
            add("JP_MirrorDungeonUI_5.json", table(rows = arrayOf(id to "另一个含义：{0}")))
            add("JP_ChoiceEventUI.json", table(rows = arrayOf(id to "预计成功率：{0}")))
        }
        assertFalse(released.fields().containsKey("@ui:$id\u001fcontent"))
        val source = table(rows = arrayOf("unmatched" to "Keep original"))
        assertNull(TranslationJsonPairer.merge("EN_ChoiceEventUI.json", source,
            table(rows = arrayOf(id to "预计成功率：{0}"))))
    }
}
