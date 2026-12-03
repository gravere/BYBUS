package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class CruiseThemeRulesTest {
    private val schema=JSONObject(File("src/main/assets/automation/aalc-v1.6.2-schema.json").readText())
    private fun imported():JSONObject=AalcImport(schema).read("""
        team_number: 1
        use_custom_theme_pack_weight: true
        custom_theme_pack_weight:
          preferred_thresholds: 0
          theme_pack_list_cn:
            漫溢的暴食: 9
            暴食: 1
            未知: -7
          theme_pack_list_hard_cn:
            漫溢的暴食: 4
          theme_pack_list:
            Factory: 3
    """.trimIndent().toByteArray()).data.apply {
        put("use_team_code",true).put("team_code",CruiseTestTeams.imported().data.getString("team_code"))
    }
    @Test fun aalcGroupedNamesKeepFirstMatchAndHardOverride() {
        val strategy=MirrorStrategy.fromAalc(imported())
        assertEquals(9,strategy.themeScore(1,listOf("<color=red>漫溢的 暴食</color>"),false))
        assertEquals(4,strategy.themeScore(1,listOf("漫溢的暴食"),true))
        assertEquals(1,strategy.themeScore(1,listOf("暴食"),false))
        assertEquals(3,strategy.themeScore(1,listOf("AUTOMATED FACTORY"),true))
        assertEquals(-7,strategy.themeScore(1,listOf("新卡包"),true))
        assertEquals(strategy,MirrorStrategy.parse(strategy.json()))
        assertTrue(MirrorStrategy.fromAalc(imported().put("use_custom_theme_pack_weight",false)).themeRules.isEmpty())
    }
    @Test fun aalcExportKeepsNamedGroupsAndOrder() {
        val data=imported();val strategy=MirrorStrategy.fromAalc(data)
        val profile=AutomationProfile("id","测试",AalcImportKind.Team,0,data,emptyList())
        val output=CruiseConfigExport.build(profile,CruisePlanSettings(mirror=true,strategy=strategy),"winrate",true)
        assertFalse(output.text.contains(CruiseThemeRules.ORDER))
        val reimport=AalcImport(schema).read(output.text.toByteArray()).data
        val result=MirrorStrategy.fromAalc(reimport)
        assertEquals(strategy.themeRules,result.themeRules)
        assertEquals(4,result.themeScore(1,listOf("漫溢的暴食"),true))
    }
    @Test fun numericPreferencesRemainLocalAndMalformedRulesAreRejected() {
        val original=MirrorThemeImport.apply(MirrorStrategy(),JSONObject("{\"123\":8}"))
        assertEquals(8,original.themeScore(123,emptyList(),false))
        val profile=AutomationProfile("id","测试",AalcImportKind.Team,0,CruiseTestTeams.imported().data,emptyList())
        val out=CruiseConfigExport.build(profile,CruisePlanSettings(mirror=true,strategy=original),"winrate",true)
        assertFalse(out.text.contains("custom_theme_pack_weight:"))
        assertTrue(out.warnings.any{it.contains("编号")})
        val fractional=JSONObject()
        CruiseThemeRules.preserve(mapOf("theme_pack_list" to mapOf("bad" to 1.5)),fractional)
        assertThrows(IllegalArgumentException::class.java){CruiseThemeRules.read(fractional)}
    }
}
