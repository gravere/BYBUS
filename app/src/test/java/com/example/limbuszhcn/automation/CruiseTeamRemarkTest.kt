package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class CruiseTeamRemarkTest {
    private fun store()=AutomationStore(Files.createTempDirectory("bybus-team-remark-").toFile())
    private fun parts()=JSONArray().put(JSONObject().put("k",4).put("v",28))
    private fun catalog()=FormationNameCatalog(3," · ",listOf(
        FormationNameGroup(4,"特性",listOf(FormationNameChoice(FormationNamePart(4,28),"破裂")))))
    private fun row(code:String,name:String="破裂")=JSONObject().put("id",1).put("code",code)
        .put("name",name).put("nameParts",parts()).put("namesReady",true)

    @Test fun oldUnknownRecoversWithoutAChangedCaptureStampThenUsesCachedKeywords() {
        val s=store();val input=CruiseTestTeams.imported()
        val p=s.import(input)
        val config=JSONObject(p.configuration.toString()).put("_gameFormationId",1)
            .put("_gameName","未知").put("_gameNameParts",parts()).put("remark_name","未知")
        s.write("profiles.json",JSONObject().put("schema",1).put("profiles",JSONArray().put(JSONObject()
            .put("id",p.id).put("name","未知").put("kind",p.kind.name).put("addedAt",p.addedAt)
            .put("configuration",config).put("warnings",JSONArray()))))
        assertEquals("编队 2",s.profiles().single().name)
        assertTrue(s.profiles().single().configuration.optBoolean(FormationNames.UNAVAILABLE))
        s.recoverNames(catalog())
        val restored=s.profiles().single()
        assertEquals("破裂",restored.name)
        assertFalse(restored.configuration.optBoolean(FormationNames.UNAVAILABLE))
        assertEquals(config.getString("team_code"),restored.configuration.getString("team_code"))
        assertEquals(p.id,restored.id)
    }

    @Test fun remarkSurvivesBindingSyncEditingAndReloadWithoutRenamingGame() {
        val s=store();val p=s.import(CruiseTestTeams.imported())
        val code=CruiseTeams.displayCode(CruiseTeams.resolve(p))
        s.updateRemark(p.id,"十五层挑战")
        s.bind(p.id,row(code))
        s.syncGameTeams(JSONArray().put(row(code,"烧伤")))
        var saved=s.profiles().single()
        assertEquals("烧伤",saved.name)
        assertEquals("十五层挑战",saved.displayName)
        assertEquals("十五层挑战",CruiseTeams.resolve(saved).getString("profileName"))
        assertFalse(saved.configuration.has("_pendingGameNameParts"))
        s.update(saved.id,saved.name,CruiseTeams.resolve(saved),CruisePlanSettings(mirror=true))
        saved=s.profiles().single()
        assertEquals("十五层挑战",saved.remark)
        assertEquals(parts().toString(),saved.configuration.getJSONArray("_gameNameParts").toString())
        assertTrue(CruiseTeamLabels.matches(saved,"十五层"))
        assertTrue(CruiseTeamLabels.matches(saved,"烧伤"))
        s.updateRemark(saved.id,"")
        assertEquals("烧伤",s.profiles().single().displayName)
        assertFalse(s.profiles().single().configuration.has(CruiseTeamLabels.KEY))
    }

    @Test fun configurationRootRemarkCanBeEditedAndClearedWithoutTouchingGameWords() {
        val s=store();val team=CruiseTestTeams.imported().data
        val config=JSONObject().put("teams",JSONObject().put("1",team)).put("teams_active_queue",JSONArray().put("1"))
        val p=s.import(AalcImportResult(AalcImportKind.Configuration,config,emptyList(),1))
        s.updateRemark(p.id,"我的配置")
        val current=s.profiles().single()
        val edited=CruiseTeams.resolve(current).put(CruiseTeamLabels.KEY,"")
        s.update(current.id,current.name,edited,CruisePlanSettings(mirror=true))
        assertEquals("",s.profiles().single().remark)
        assertEquals(current.name,s.profiles().single().name)
        assertFalse(s.profiles().single().configuration.has("_pendingGameNameParts"))
    }

    @Test fun clearingProfileRemarkDoesNotResurrectAnImportedNestedRemark() {
        val s=store();val team=CruiseTestTeams.imported().data.put(CruiseTeamLabels.KEY,"嵌套旧备注")
        val config=JSONObject().put("teams",JSONObject().put("1",team)).put("teams_active_queue",JSONArray().put("1"))
        val p=s.import(AalcImportResult(AalcImportKind.Configuration,config,emptyList(),1))
        s.updateRemark(p.id,"新备注");s.updateRemark(p.id,"")
        val current=s.profiles().single()
        assertFalse(CruiseTeams.resolve(current).has(CruiseTeamLabels.KEY))
        s.update(current.id,current.name,CruiseTeams.resolve(current),CruisePlanSettings(mirror=true))
        assertEquals("",s.profiles().single().remark)
    }

    @Test fun bybusFileAndCodeCarrySeparateRemarkAndPreserveDuplicateIdentity() {
        val s=store();val p=s.import(CruiseTestTeams.imported())
        val before=AutomationImportIdentity.fingerprint(p.kind,p.configuration)
        val marked=s.updateRemark(p.id,"困难五层 · 烧伤")
        assertEquals(before,AutomationImportIdentity.fingerprint(marked.kind,marked.configuration))
        val export=CruiseConfigExport.build(marked,CruisePlanSettings(mirror=true),"winrate",false)
        val parsed=CruiseConfigExport.read(JSONObject(export.text))
        val imported=store().import(parsed)
        assertEquals("困难五层 · 烧伤",imported.remark)
        assertEquals(p.name,imported.name)
        assertFalse(imported.configuration.has("_pendingGameNameParts"))
        val code=CruiseShareCode.encode(export.text)
        assertTrue(code.startsWith("BYBUS3:") || code.startsWith("BYBUS4:"))
    }

    @Test fun unavailableRemoteNameCannotOverwriteAValidNameOrLocalRemark() {
        val s=store();val p=s.import(CruiseTestTeams.imported())
        val code=CruiseTeams.displayCode(CruiseTeams.resolve(p))
        s.bind(p.id,row(code));s.updateRemark(p.id,"随时可用")
        for(value in listOf("Unknown","未知 · 未知",""))s.syncGameTeams(JSONArray().put(row(code,value)))
        assertEquals("破裂",s.profiles().single().name)
        assertEquals("随时可用",s.profiles().single().remark)
        assertFalse(s.profiles().single().configuration.optBoolean(FormationNames.UNAVAILABLE))
        assertEquals("未知强度",FormationNames.resolve(row(code,"未知强度"),null))
    }

    @Test fun unicodeRemarkHasBoundedLengthAndNoControlLines() {
        assertEquals("困难五层 烧伤",CruiseTeamLabels.normalize("  困难五层\n烧伤  "))
        assertEquals("🚌".repeat(40),CruiseTeamLabels.normalize("🚌".repeat(40)))
        assertTrue(runCatching{CruiseTeamLabels.normalize("字".repeat(41))}.isFailure)
    }
}
