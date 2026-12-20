package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CruiseRevisionTest {
    @Test fun pendingExportSurvivesPickerRecreationAndCancellationRemovesIt() {
        val root=Files.createTempDirectory("cruise-export").toFile()
        try {
            val file=File(root,"pending.json")
            val value=CruiseExport("BYBUS-巡航配置.json","中文配置",emptyList())
            CruiseExportDraft(file).save(value)
            assertEquals(value,CruiseExportDraft(file).read())
            CruiseExportDraft(file).clear()
            assertNull(CruiseExportDraft(file).read())
        } finally {root.deleteRecursively()}
    }
    private fun importer():AalcImport {
        val root=File("src/main/assets/automation/aalc-v1.6.2-schema.json").takeIf{it.exists()}
            ?:File("app/src/main/assets/automation/aalc-v1.6.2-schema.json")
        return AalcImport(JSONObject(root.readText()))
    }
    @Test fun ownConfigRoundTripsLimitsAndNeverExportsUnknownPrivateFields() {
        val team=CruiseTestTeams.imported().data.put("team_number",8).put("api_key","never-export-this").put("account","private-account")
        val profile=AutomationProfile("private-id","我的队伍",AalcImportKind.Team,0,team,emptyList())
        val plan=CruisePlanSettings(daily=true,exp=2,thread=3,refill=true,automaticLunacy=false,lunacyLimit=61,
            battleOptions=CruiseBattleOptions(true,5,true),strategy=MirrorStrategy(system=MirrorSystem.Poise,protectedGifts=setOf(35)))
        val output=CruiseConfigExport.build(profile,plan,"damage",false)
        assertFalse(output.text.contains("never-export-this"));assertFalse(output.text.contains("private-account"))
        assertFalse(output.text.contains("private-id"))
        val result=importer().read(output.text.toByteArray())
        assertEquals(plan,CruisePlanSettings.parse(result.data.getJSONObject("_bybus_plan")))
        assertEquals("damage",result.data.getString("_bybus_policy"));assertEquals(8,result.data.getInt("team_number"))
        assertFalse(result.data.has("api_key"))
    }
    @Test fun aalcExportUsesSupportedTypesAndRestoresSharedOptions() {
        val profile=AutomationProfile("id","测试队伍",AalcImportKind.Team,0,CruiseTestTeams.imported().data.put("team_number",2),emptyList())
        val plan=CruisePlanSettings(daily=true,mirror=true,exp=2,thread=1,refill=true,refillTarget=3,lunacyLimit=156,
            battleOptions=CruiseBattleOptions(true,7),strategy=MirrorStrategy(system=MirrorSystem.Burn))
        val output=CruiseConfigExport.build(profile,plan,"winrate",true)
        val result=importer().read(output.text.toByteArray())
        assertEquals(AalcImportKind.Team,result.kind)
        assertEquals(plan.battleOptions,CruiseBattleOptions.fromAalc(result.data))
        assertEquals(2,result.data.getInt("team_number"));assertFalse(result.data.has("teams"))
        assertTrue(output.warnings.any{it.contains("上限")})
        // Optional private output lets the upstream Pydantic TeamSetting load this exact export.
        System.getenv("BYBUS_QA_EXPORT_DIR")?.let{dir->File(dir,"aalc-export-validation.yaml").writeText(output.text)}
    }
    @Test fun quickSetupsDoNotEnableSpendingOrStartAnything() {
        for(mode in listOf("每日","普通镜牢","困难镜牢")) {
            val p=quickCruisePlan(mode);assertFalse(p.refill);assertFalse(p.strategy.buy)
            assertTrue(p.plan().steps.isNotEmpty());assertTrue(p.saveRewards)
        }
    }
}
