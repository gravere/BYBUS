package com.example.limbuszhcn.container

import java.nio.file.Files
import kotlin.io.path.readBytes
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TranslationRecordRunsTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun rows() = listOf(
        TranslationIndexRecord("en/EN_UI.json", "accept", "content", "Confirm", "确定", "a"),
        TranslationIndexRecord("en/EN_UI.json", "same", "name", "用意", "用意", "keep"),
        TranslationIndexRecord("jp/JP_Bufs.json", "bleed", "name", "出血", "流血", "@buf:Bleeding"),
        TranslationIndexRecord("jp/JP_UI.json", "v", "name", "出血", "出血状态", "ui"),
        TranslationIndexRecord("jp/JP_Skills.json", "cn", "desc", "[Bleeding] +1", "流血 层数+1",
            "@skill:1020101/level:2"),
        TranslationIndexRecord("jp/JP_Skills.json", "coin", "summary", "Coin", "投掷硬币",
            "@skill:1030101/level:1/coin:0/text:0", true),
        TranslationIndexRecord("jp/JP_Skills.json", "summary", "desc", "Coin", "硬币"),
        TranslationIndexRecord("jp/JP_UI.json", "word", "name", "用意", "准备", "ui"),
        TranslationIndexRecord("en/EN_UI.json", "buy", "content", "Confirm", "购买", "b"),
        TranslationIndexRecord("jp/JP_UI.json", "number", "content", "??", "未知", "n"),
        TranslationIndexRecord("kr/KR_Story.json", "k", "content", "故事".repeat(42_000), "正文🚌", "s"),
        TranslationIndexRecord("jp/JP_Bufs.json", "other", "name", "[攻撃時]", "[攻击时]", "@buf:Attack")
    )

    @Test fun mergePreservesOrderAcrossRunsAndDoesNotLoseConflictsOrLargeFields() {
        val root = temporary.root.toPath()
        val input = rows() + rows().reversed() + rows().take(3)
        val memory = TranslationIndexCompiler().apply { input.forEach(::add) }.compile("release", "sha")
        val expected = TranslationIndexStore(root.resolve("reference")).activate(memory).readBytes()
        for (batch in listOf(1, 3, 128)) {
            val scratch = root.resolve("scratch")
            TranslationRecordRuns(scratch, batch).use { runs ->
                val progress = mutableListOf<Int>()
                val disk = TranslationIndexCompiler(runs = runs).apply { input.forEach(::add) }
                    .compile("release", "sha") { done, total ->
                        assertEquals(1000, total)
                        progress.add(done)
                    }
                assertEquals(0, progress.first())
                assertEquals(1000, progress.last())
                assertEquals(progress.sorted(), progress)
                assertEquals(memory.inputSha256, disk.inputSha256)
                assertEquals(memory.uniqueEntryCount, disk.uniqueEntryCount)
                assertEquals(memory.sourceRecordCount, disk.sourceRecordCount)
                assertEquals(memory.conflictCount, disk.conflictCount)
                assertEquals(memory.dominantEntryCount, disk.dominantEntryCount)
                assertEquals(memory.contextualEntries, disk.contextualEntries)
                assertEquals(memory.termEntries, disk.termEntries)
                val actual = TranslationIndexStore(root.resolve("result-$batch")).activate(disk)
                assertArrayEquals(expected, actual.readBytes())
            }
            assertTrue(Files.list(scratch).use { it.count() == 0L })
        }
    }

    @Test fun interruptedBuildLeavesPriorGenerationAndNoWorkFile() {
        val root = temporary.root.toPath()
        val old = TranslationIndexCompiler().apply { add(rows().first()) }.compile("before", "sha")
        val store = TranslationIndexStore(root)
        val active = store.activate(old)
        val original = active.readBytes()
        val failed = runCatching {
            TranslationRecordRuns(root, 2).use { runs ->
                val next = TranslationIndexCompiler(runs = runs).apply { rows().forEach(::add) }
                    .compile("after", "sha") { n, _ -> if (n >= 700) error("interrupted") }
                store.activate(next)
            }
        }
        assertEquals("interrupted", failed.exceptionOrNull()?.message)
        assertEquals("before", store.activeManifest()?.getProperty("version"))
        assertArrayEquals(original, active.readBytes())
        assertTrue(Files.list(root).use { paths -> paths.noneMatch { it.toString().endsWith(".work") } })
    }

    @Test fun emptyAndContextOnlyInputsDoNotCreateUnscopedEntries() {
        val root = temporary.root.toPath()
        for (input in listOf(emptyList(), listOf(rows()[5]))) {
            TranslationRecordRuns(root, 1).use { runs ->
                val index = TranslationIndexCompiler(runs = runs).apply { input.forEach(::add) }
                    .compile("release", "sha")
                assertEquals(0, index.uniqueEntryCount)
                assertEquals(input.size, index.contextualEntries.size)
                assertTrue(TranslationIndexStore(root).activate(index).readBytes().isNotEmpty())
            }
        }
    }
}
