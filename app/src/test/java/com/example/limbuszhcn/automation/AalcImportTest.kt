package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Base64

class AalcImportTest {
    private val schema=JSONObject(File("src/main/assets/automation/aalc-v1.6.2-schema.json").readText())
    private val importer=AalcImport(schema)

    @Test fun teamRetainsStrategiesAndDoesNotExecuteAnything() {
        val result=importer.read("""
            team_number: 2
            team_system: 4
            remark_name: 破裂队
            chosen_sinners: [1,1,1,1,1,1,0,0,0,0,0,0]
            sinner_order: [1,2,3,4,5,6,0,0,0,0,0,0]
            use_team_code: true
            team_code: example-team-code
            avoid_skill_3: false
            max_keyword_refresh: 2
            custom_theme_pack_weight:
              preferred_thresholds: 0
              theme_pack_list:
                forgot: -2
                faith: 5
            future_option: keep-me
        """.trimIndent().toByteArray())
        assertEquals(AalcImportKind.Team,result.kind)
        assertEquals(2,result.data.getInt("max_keyword_refresh"))
        assertEquals(-2,result.data.getJSONObject("custom_theme_pack_weight").getJSONObject("theme_pack_list").getInt("forgot"))
        assertEquals("keep-me",result.data.getString("future_option"))
        assertEquals(listOf("保留未识别设置：future_option"),result.warnings)
    }

    @Test fun fullConfigurationKeepsBothTeamsAndDesktopSettingsAreExplicit() {
        val result=importer.read("""
            config_version: 20261119
            daily_task: true
            set_EXP_count: 3
            set_thread_count: 2
            after_completion_power_action: shutdown
            teams:
              '1':
                team_number: 1
                team_system: 0
              '2':
                team_number: 2
                team_system: 4
        """.trimIndent().toByteArray())
        assertEquals(AalcImportKind.Configuration,result.kind)
        assertEquals(2,result.teamCount)
        assertEquals("shutdown",result.data.getString("after_completion_power_action"))
        assertTrue(result.warnings.any {it.contains("电脑端")})
    }

    @Test fun base64WeightsRoundTripWithNegativeAndFractionalValues() {
        val yaml="preferred_thresholds: 0\ntheme_pack_list:\n  faith: 0.5\n  forgot: -5\n"
        val code=Base64.getEncoder().encodeToString(yaml.toByteArray())
        val result=importer.read(code.toByteArray(),AalcImportKind.ThemeWeights)
        assertEquals(-5,result.data.getJSONObject("theme_pack_list").getInt("forgot"))
        assertEquals(.5,result.data.getJSONObject("theme_pack_list").getDouble("faith"),.0001)
    }

    @Test fun refusesAmbiguousOrExecutableYamlAndInvalidUtf8() {
        val invalid=listOf("team_number: 1\nteam_number: 2", "!!javax.script.ScriptEngineManager []",
            "team_number: '1'", "chosen_sinners: [1,2]", "a: &x [1,2]\nb: *x", "theme_pack_list: {faith: .nan}")
        for(text in invalid) assertThrows(IllegalArgumentException::class.java) {importer.read(text.toByteArray())}
        assertThrows(IllegalArgumentException::class.java) {importer.read(byteArrayOf(0xc0.toByte(),0x80.toByte()))}
    }

    @Test fun profileNamesAreUniqueAndPersistAcrossStoreInstances() {
        val directory=Files.createTempDirectory("bybus-automation-test").toFile()
        try {
            val value=importer.read(("team_number: 1\nremark_name: 采光\nuse_team_code: true\nteam_code: "+
                CruiseTestTeams.imported().data.getString("team_code")).toByteArray())
            val store=AutomationStore(directory)
            val a=store.import(value,10);val b=store.import(value,20,forceNew=true)
            assertNotEquals(a.id,b.id)
            assertEquals(listOf("采光","采光 2"),AutomationStore(directory).profiles().map{it.name})
            store.delete(a.id)
            assertEquals(b.id,AutomationStore(directory).profiles().single().id)
            assertFalse(File(directory,"task.json").exists())
        } finally {directory.deleteRecursively()}
    }
}
