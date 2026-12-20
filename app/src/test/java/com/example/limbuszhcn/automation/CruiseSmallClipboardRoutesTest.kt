package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Like the copy buttons: build through the real business exporter, pick a
 * clipboard token, and import that exact String instead of reserializing it. */
class CruiseSmallClipboardRoutesTest {
    private fun shorter(ascii:String,prefix:String,decode:(String)->Unit) {
        assertTrue("Fixture must exercise the old under-160 bypass",ascii.length < 160)
        val short=CruiseShareCode.forClipboard(ascii)
        val legacy=oldOfflineFixture(ascii)
        assertTrue(short.startsWith(prefix))
        assertTrue(short.length<ascii.length)
        // Codes produced by previous clients remain importable.
        assertTrue(legacy.all { it.code in 33..126 })
        assertEquals(ascii,CruiseShortArmor.restoreIfCompact(short))
        for (text in listOf(ascii,short,legacy))decode(text)
    }
    @Test fun aSingleThemeActuallyUsesShortTextWhenSelected() {
        val s=MirrorStrategy(themeWeights=mapOf(1004 to 8))
        val exported=CruiseThemeExport.build("主题",s,false).text
        val raw=AalcImport(JSONObject()).read(exported.toByteArray(),AalcImportKind.ThemeWeights)
        shorter(CruiseShareCode.encode(exported),"BYBUS-S1:") {
            val decoded=AalcImport(JSONObject()).read(it.toByteArray(),AalcImportKind.ThemeWeights)
            assertEquals(raw.kind,decoded.kind)
            assertTrue(raw.data.similar(decoded.data))
        }
    }
    @Test fun aSingleEventActuallyUsesShortTextWhenSelected() {
        val rules=listOf(CruisePackEventChoice(CruisePackEventChoices.SHARED,200010,"继续前进"))
        shorter(CruiseEventShare.export(rules),"BYBUS-ES1:"){assertEquals(rules,CruiseEventShare.preview(it))}
    }
    @Test fun aSingleHelmRuleActuallyUsesShortTextWhenSelected() {
        val rules=SmartPolicy.parse(JSONObject().put("enabled",true)
            .put("rules",JSONArray().put(JSONObject().put("default","Spider"))))
        shorter(SmartRuleShare.export(rules),"BYBUS-PS1:"){assertEquals(rules,SmartRuleShare.preview(it,rules))}
    }
    @Test fun shortArmorDoesNotAddOverheadToATinyPayloadOrChangeAnUnrecognizedFamily() {
        assertEquals("BYBUS3:AA",CruiseShortArmor.compact("BYBUS3:AA"))
        assertEquals("other code",CruiseShortArmor.compact("other code"))
        assertThrows(IllegalArgumentException::class.java) { CruiseShareCode.forClipboard("other code") }
        assertThrows(IllegalArgumentException::class.java) { CruiseShareCode.forClipboard("BYBUS3:AA") }
    }
}
