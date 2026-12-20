package com.example.limbuszhcn.container

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Run on the affected Android version as well as a current device. JVM passes
 * cannot demonstrate compatibility with the device's ICU regex engine. */
@RunWith(AndroidJUnit4::class)
class KeywordScriptCompatibilityDeviceTest {
    @Test fun translationKeywordClassesInitializeAndCompileOnAndroid() {
        val target = "使用E.G.O技能<脱线一击>时，获得3层迅捷 "
        val name = TranslationIndexRecord("Localize/kr/KR_Bufs.json", "Agility", "name", "신속", "迅捷", "@buf:Agility")
        val row = TranslationIndexRecord("Localize/kr/KR_Passive_Ego.json", "1", "desc",
            "<나사빠진 일격> E.G.O 스킬 사용시 신속 3을 얻음", target, "@passive:2080211")
        val records = listOf(name, row)
        assertNotNull(SourceKeywordLinks(records).canonicalSource(row))
        assertEquals(target.replace("迅捷", "[Agility]"), LegacyKeywordMarkup(records).restoreLive(row))
        val compiler = TranslationIndexCompiler()
        records.forEach(compiler::add)
        assertNotNull(compiler.compile("android-regex", "0".repeat(64)))
        val extensionB = String(Character.toChars(0x20000))
        assertTrue(KeywordNameScripts.singleHanOrHangul(extensionB))
        assertTrue(KeywordNameScripts.quotedAsianName(extensionB.repeat(60)))
        assertFalse(KeywordNameScripts.quotedAsianName(extensionB.repeat(61)))
        assertFalse(KeywordNameScripts.quotedAsianName("sprite name='Agility'"))
    }
}
