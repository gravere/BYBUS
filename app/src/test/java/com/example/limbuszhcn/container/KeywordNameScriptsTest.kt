package com.example.limbuszhcn.container

import org.junit.Assert.*
import org.junit.Test

class KeywordNameScriptsTest {
    private val extensionB = String(Character.toChars(0x20000))

    @Test fun scriptMatchingRetainsSupplementaryHanAndRejectsOtherLetters() {
        for (value in listOf("汉", "〇", "々", "못", "ᄀ", "ㄱ", extensionB))
            assertTrue(value, KeywordNameScripts.singleHanOrHangul(value))
        for (value in listOf("", "汉字", "あ", "カ", "A", "Δ", "·", " ", "🙂", "\uD840", "\uDC00"))
            assertFalse(value, KeywordNameScripts.singleHanOrHangul(value))
    }

    @Test fun quotedNamesKeepTheExactOriginalAlphabetAndCodePointLimits() {
        for (value in listOf("脱线一击", "ネジの外れた一撃", "나사빠진 일격", "汉·字", "  ", extensionB + "汉",
                "字".repeat(60), extensionB.repeat(60)))
            assertTrue(value, KeywordNameScripts.quotedAsianName(value))
        for (value in listOf("", "汉", extensionB, "字".repeat(61), extensionB.repeat(61), "A汉", "汉1", "汉-字",
                "汉\t字", "汉\n字", "汉\u00a0字", "ハー", "か\u3099", "\uD840汉", "汉\uDC00", "汉<字"))
            assertFalse(value, KeywordNameScripts.quotedAsianName(value))
    }

    @Test fun scriptPredicatesMatchLegacyJvmSemanticsButNeedNoAndroidRegexAlias() {
        // A desktop regex oracle checks language semantics only. It is not an
        // Android runtime compatibility claim; the production path has no regex.
        val single = Regex("[\\p{IsHan}\\p{IsHangul}]")
        val quoted = Regex("[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}\\p{IsHangul}· ]{2,60}")
        val points = listOf(0, 0x20, 0xb7, 0x41, 0x1100, 0x2e80, 0x3005, 0x3007, 0x3042, 0x3099,
            0x30ab, 0x30fc, 0x3131, 0x3400, 0x4e00, 0xac00, 0xd840, 0xdc00, 0xf900, 0xffa1,
            0x1b000, 0x1b001, 0x1f600, 0x20000, 0x2f800)
        for (point in points) {
            val value = String(Character.toChars(point))
            assertEquals("U+${point.toString(16)}", single.matches(value), KeywordNameScripts.singleHanOrHangul(value))
            for (size in listOf(1, 2, 60, 61)) {
                val candidate = value.repeat(size)
                assertEquals("U+${point.toString(16)} x$size", quoted.matches(candidate), KeywordNameScripts.quotedAsianName(candidate))
            }
        }
    }

    @Test fun everyUnicodeCodePointAgreesWithLegacyScriptSemanticsIncludingSurrogates() {
        val one = java.util.regex.Pattern.compile("[\\p{IsHan}\\p{IsHangul}]").matcher("")
        val quoted = java.util.regex.Pattern.compile("[\\p{IsHan}\\p{IsHangul}\\p{IsHiragana}\\p{IsKatakana}· ]{2,60}").matcher("")
        for (point in 0..Character.MAX_CODE_POINT) {
            val v=String(Character.toChars(point))
            if (one.reset(v).matches()!=KeywordNameScripts.singleHanOrHangul(v) ||
                quoted.reset("文"+v).matches()!=KeywordNameScripts.quotedAsianName("文"+v))
                fail("Unicode script mismatch at U+"+point.toString(16))
        }
    }

    @Test fun bothLinkerInitializersAndCompilerAcceptTheReportedSourcePath() {
        val target = "使用E.G.O技能<${extensionB}击>时，获得3层迅捷 "
        val name = TranslationIndexRecord("Localize/kr/KR_Bufs.json", "Agility", "name", "신속", "迅捷", "@buf:Agility")
        val record = TranslationIndexRecord("Localize/kr/KR_Passive_Ego.json", "1", "desc",
            "<${extensionB}擊> E.G.O 스킬 사용시 신속 3을 얻음", target, "@passive:2080211")
        val records = listOf(name, record)
        assertNotNull(SourceKeywordLinks(records).canonicalSource(record))
        val expected = target.replace("迅捷", "[Agility]")
        assertEquals(expected, LegacyKeywordMarkup(records).restoreLive(record))
        val compiler = TranslationIndexCompiler()
        records.forEach(compiler::add)
        val index = compiler.compile("regex-compat", "0".repeat(64))
        assertEquals(expected, index.contextualEntries["@legacy-skill-paired:${record.stableId}\u001fdesc\u001f${record.source}"])
    }
}
