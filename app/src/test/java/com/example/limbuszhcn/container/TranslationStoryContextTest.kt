package com.example.limbuszhcn.container

import org.junit.Assert.*
import org.junit.Test

class TranslationStoryContextTest {
    @Test fun identicalNarratorIdsRequireUniqueNeighboursOnBothSides() {
        fun story(a:String,b:String,c:Int=13) = """{"dataList":[{"id":10,"content":"start"},{"id":11,"content":"$a"},{"id":12,"place":"room","content":"!"},{"id":11,"content":"$b"},{"id":$c,"content":"end"}]}"""
        val path="en/StoryData/EN_A.json"
        val original=story("light","walk")
        val result=TranslationJsonPairer.pair(path,original,story("光","走近"))
        assertEquals(listOf("光","走近"),result.records.filter{it.stableId=="@story:A/dialog:11"}.map{it.translation})
        val changed=TranslationJsonPairer.pair(path,original,story("光","走近",14))
        assertTrue(changed.records.none{it.source=="walk"})
        val repeated="""[{"id":1,"content":"a"},{"id":2,"content":"b"},{"id":1,"content":"c"},{"id":2,"content":"d"},{"id":1,"content":"e"}]"""
        assertTrue(TranslationJsonPairer.pair(path,repeated,repeated.replace("content\":\"b","content\":\"乙"))
            .records.none { it.source=="b" || it.source=="d" })
    }

    @Test fun absentIdDoesNotBorrowTheOpeningLineEvenIfUnityDefaultsToZero() {
        val path="en/StoryData/EN_B.json"
        val source="""{"dataList":[{"id":0,"content":"intro"},{"model":"speaker","content":"voice"},{"id":1,"content":"end"}]}"""
        val target=source.replace("intro","开场").replace("voice","对白").replace("end","结束")
        val models=ReleasedModelFields().apply { add(path,target) }.fields()
        assertFalse(models.containsKey("@story:B/dialog:0\u001fcontent"))
        assertFalse(models.containsKey("@story:B\u001fcontent"))
        assertEquals("结束",models["@story:B/dialog:1\u001fcontent"])
        val index=TranslationIndexCompiler().apply {
            TranslationJsonPairer.pair(path,source,target).records.forEach(::add)
        }.compile("v","sha")
        // A globally unique line is stored only once by the production compiler.
        assertEquals("对白",index.uniqueEntries["voice"])
        assertEquals("开场",index.uniqueEntries["intro"])
    }

    @Test fun verifyReleasedStoryCorpusWhenPresent() {
        val resources = System.getenv("BYBUS_STORY_SOURCES")
        org.junit.Assume.assumeNotNull(resources)
        val translations = java.io.File(requireNotNull(System.getenv("BYBUS_STORY_RELEASE")))
        for (lang in listOf("en","kr","jp")) {
            val directory = java.io.File(resources,"$lang/StoryData")
            val prefix = lang.uppercase()+"_"
            for ((scene,indices) in listOf("S737B" to listOf(171,172,173,174), "E620B" to listOf(0,102,103,104))) {
                val path="$lang/StoryData/$prefix$scene.json"
                val src=directory.resolve("$prefix$scene.json").readText().removePrefix("\uFEFF")
                val dst=translations.resolve("$scene.json").readText().removePrefix("\uFEFF")
                val expected=org.json.JSONObject(dst).getJSONArray("dataList")
                val before=org.json.JSONObject(src).getJSONArray("dataList")
                val after=org.json.JSONObject(requireNotNull(TranslationJsonPairer.merge(path,src,dst))).getJSONArray("dataList")
                val records=TranslationJsonPairer.pair(path,src,dst).records
                val index=TranslationIndexCompiler().apply { records.forEach(::add) }.compile("v","sha")
                val models=ReleasedModelFields().apply { add(path,dst) }.fields()
                for (i in indices) {
                    val line=before.getJSONObject(i)
                    val output=after.getJSONObject(i)
                    for (field in listOf("id","model","voicefile")) assertEquals(line.opt(field),output.opt(field))
                    val translated=expected.getJSONObject(i).getString("content")
                    assertEquals("$lang/$scene/$i",translated,output.getString("content"))
                    val id="@story:$scene/dialog:${line.optInt("id",0)}"
                    val text=line.getString("content")
                    fun lookup(scope:String)=index.contextualEntries[TranslationIndexCompiler.contextKey(scope,"content",text)]
                    val resolved=lookup(id) ?: lookup("@story:$scene") ?: models["$id\u001fcontent"]
                        ?: index.uniqueEntries[text] ?: text
                    assertEquals("$lang/$scene/$i typed",translated,resolved)
                }
            }
        }
    }

    @Test fun missingLineIdsUseOnlyUnambiguousTextInTheSameScenario() {
        val compiler = TranslationIndexCompiler()
        val result = TranslationJsonPairer.pair("jp/StoryData/JP_A.json",
            """{"dataList":[{"content":"はい。"},{"content":"はい。"},{"content":"来た。"}]}""",
            """{"dataList":[{"content":"是。"},{"content":"好的。"},{"content":"来了。"}]}""")
        result.records.forEach(compiler::add)
        compiler.add(TranslationIndexRecord("jp/StoryData/JP_B.json", "row", "content", "来た。", "到了。", "@story:B"))
        val index = compiler.compile("v", "sha")
        assertTrue(result.records.all { it.stableId == "@story:A" })
        assertNull(index.contextualEntries[TranslationIndexCompiler.contextKey("@story:A", "content", "はい。")])
        assertEquals("来了。", index.contextualEntries[TranslationIndexCompiler.contextKey("@story:A", "content", "来た。")])
        assertEquals("到了。", index.contextualEntries[TranslationIndexCompiler.contextKey("@story:B", "content", "来た。")])
    }

    @Test fun identicalLineIdsAndOriginalsRemainSpecificToTheScenario() {
        val compiler = TranslationIndexCompiler()
        val records = listOf("P10612" to "驯鹿队", "P10914" to "驯鹿部队").flatMap { (file, title) ->
            TranslationJsonPairer.pair("jp/StoryData/JP_$file.json",
                """{"dataList":[{"id":8,"title":"トナカイチーム","model":"model_1"}]}""",
                """{"dataList":[{"id":8,"title":"$title","model":"model_1"}]}""").records
        }
        records.forEach(compiler::add)
        val index = compiler.compile("v", "sha")
        for (row in records) assertEquals(row.translation, index.contextualEntries[
            TranslationIndexCompiler.contextKey(row.stableId, row.field, row.source)])
        assertNull(index.contextualEntries[TranslationIndexCompiler.contextKey("8", "title", "トナカイチーム")])
        assertEquals(setOf("@story:P10612/dialog:8", "@story:P10914/dialog:8"), records.map { it.stableId }.toSet())
    }

    @Test fun unambiguousOldLineContextRemainsAvailableWithoutAScenarioHook() {
        val compiler = TranslationIndexCompiler()
        for ((file, id, title) in listOf(Triple("A", 8, "队长"), Triple("B", 8, "队长"), Triple("C", 9, "首领"))) {
            TranslationJsonPairer.pair("jp/StoryData/JP_$file.json",
                """{"dataList":[{"id":$id,"title":"リーダー"}]}""",
                """{"dataList":[{"id":$id,"title":"$title"}]}""").records.forEach(compiler::add)
        }
        val index = compiler.compile("v", "sha")
        assertEquals("队长", index.contextualEntries[TranslationIndexCompiler.contextKey("8", "title", "リーダー")])
        assertEquals("首领", index.contextualEntries[TranslationIndexCompiler.contextKey("9", "title", "リーダー")])
    }

    @Test fun anotherTableCannotInheritTheStoryLineFallback() {
        val compiler = TranslationIndexCompiler()
        TranslationJsonPairer.pair("jp/StoryData/JP_A.json",
            """{"dataList":[{"id":8,"content":"いい。"}]}""",
            """{"dataList":[{"id":8,"content":"好的。"}]}""").records.forEach(compiler::add)
        compiler.add(TranslationIndexRecord("jp/JP_Other.json", "row", "content", "いい。", "不错。", "8"))
        val index = compiler.compile("v", "sha")
        assertEquals("好的。", index.contextualEntries[TranslationIndexCompiler.contextKey("@story:A/dialog:8", "content", "いい。")])
        assertNull(index.contextualEntries[TranslationIndexCompiler.contextKey("8", "content", "いい。")])
    }

    @Test fun scenarioFallbackCannotOverrideTwoDifferentTranslationsInsideTheScenario() {
        val compiler = TranslationIndexCompiler()
        TranslationJsonPairer.pair("jp/StoryData/JP_A.json",
            """{"dataList":[{"id":1,"content":"はい。"},{"id":2,"content":"はい。"}]}""",
            """{"dataList":[{"id":1,"content":"是。"},{"id":2,"content":"好的。"}]}""").records.forEach(compiler::add)
        val index = compiler.compile("v", "sha")
        assertNull(index.contextualEntries[TranslationIndexCompiler.contextKey("@story:A", "content", "はい。")])
        assertEquals("是。", index.contextualEntries[TranslationIndexCompiler.contextKey("@story:A/dialog:1", "content", "はい。")])
        assertEquals("好的。", index.contextualEntries[TranslationIndexCompiler.contextKey("@story:A/dialog:2", "content", "はい。")])
    }
}
