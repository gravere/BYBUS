package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class Cruise238Test {
    @Test fun removedLibraryCleanupPreservesTeamsTranslationsAndKeysAndCanRepeat() {
        val root=Files.createTempDirectory("bybus-retired-").toFile()
        try {
            val retired=root.resolve("automation-analysis/entries").apply{mkdirs()}
            retired.resolve("finding.json").writeText("old analysis")
            val keep=listOf("automation/profiles.json","translation-cache/ai.json","api-settings.json","container-workspace/save")
                .map{root.resolve(it).apply{parentFile.mkdirs();writeText("keep")}}
            RetiredCruiseData.clear(root);RetiredCruiseData.clear(root)
            assertFalse(root.resolve("automation-analysis").exists())
            keep.forEach{assertEquals("keep",it.readText())}
        } finally {root.deleteRecursively()}
    }
    private fun frame(vararg models:JSONObject,generation:Long=3)=CruiseFrame(17,generation,5000,1200,800,
        (1..8).map{CruiseControl(it,"Shop/Button$it",emptyList(),it*100.0,200.0)},
        "shop",JSONObject().put("models",JSONArray(models.toList())))
    private fun rule(ids:List<Int>?=listOf(11009,10407))=CruiseShopOptions(skillExchange=SkillExchange.OneToThree,skillPersonalities=ids)
    private fun entry(id:Int,button:Int)=JSONObject().put("kind","skill").put("clickable",true).put("sold",false)
        .put("personality",id).put("instance",button).put("select",button)
    private fun person(id:Int,button:Int)=JSONObject().put("type","MainUI.DungeonShopPersonalityChoiceButtonUI")
        .put("personality",id).put("select",button)
    private fun shop()=JSONObject().put("cost",1000)

    @Test fun explicitSelectionPersistsEmptyDistinctFromLegacyAndRejectsInvalidTargets() {
        for(ids in listOf(null,emptyList(),listOf(11009,10407)))assertEquals(ids,CruiseShopOptions.parse(rule(ids).json()).skillPersonalities)
        assertNull(CruiseShopOptions.parse(JSONObject()).skillPersonalities)
        assertThrows(IllegalArgumentException::class.java){rule(listOf(11009,11009))}
        assertThrows(IllegalArgumentException::class.java){rule(listOf(11000))}
        assertFalse(CruiseSkillSelection(null,rule(emptyList())).accepts(11009))
    }

    @Test fun exactIdentitiesNeverFallBackToAnotherPersonalityOfTheSameSinner() {
        val selected=CruiseSkillSelection(null,rule())
        assertEquals(0,selected.rank(11009));assertEquals(1,selected.rank(10407))
        assertFalse(selected.accepts(11001));assertFalse(selected.accepts(10401))
        assertFalse(selected.allUsed(setOf(11001,10407)))
        assertTrue(selected.allUsed(setOf(10407,11009)))
        val legacy=CruiseSkillSelection(CruiseSinners.set(JSONObject(),listOf(9,3)),rule(null).copy(skillSinnerCount=1))
        assertTrue(legacy.accepts(11009));assertFalse(legacy.accepts(10407))
    }

    @Test fun storefrontFollowsExplicitOrderAndEmptySelectionOpensNothing() {
        val s=JSONObject();val p=JSONObject();val items=listOf(entry(10407,1),entry(11001,2),entry(11009,3))
        val action=CruiseShopServices.begin(s,frame(),MirrorStrategy(shop=rule()),p,shop(),items,1000)?.action
        assertEquals(3,action?.control?.id)
        assertEquals(11009,s.getJSONObject("shopTransaction").getInt("personality"))
        assertNull(CruiseShopServices.begin(JSONObject(),frame(),MirrorStrategy(shop=rule(emptyList())),p,shop(),items,1000))
    }

    @Test fun selectedPersonalityIsFrozenBeforeConfirmationAndWrongPanelCannotBeConfirmed() {
        val tx=JSONObject().put("kind","skillSearch").put("phase","enter").put("at",1000)
        val s=JSONObject().put("shopTransaction",tx)
        assertEquals(3,CruiseShopServices.pending(s,frame(person(10407,1),person(11001,2),person(11009,3)),
            MirrorStrategy(shop=rule()),JSONObject(),shop(),tx,2000).action?.control?.id)
        assertEquals(11009,tx.getInt("personality"))
        val wrong=JSONObject().put("type",CruiseShopServices.SKILL).put("personality",10407).put("confirm",4)
        assertNull(CruiseShopServices.pending(s,frame(wrong),MirrorStrategy(shop=rule()),JSONObject(),shop(),tx,3000).action)
        assertEquals("paused",s.getString("status"));assertEquals("enter",tx.getString("phase"))
    }

    @Test fun shareCodeAndFilePreserveOrderedTargetsAndAalcCannotSilentlyBroadenThem() {
        val profile=AutomationProfile("team","队伍",AalcImportKind.Team,1,CruiseTestTeams.imported().data,emptyList())
        val expected=CruisePlanSettings(strategy=MirrorStrategy(shop=rule()))
        val file=CruiseConfigExport.build(profile,expected,"winrate",false)
        assertEquals(5,JSONObject(file.text).getInt("version"))
        for(text in listOf(file.text,CruiseShareCode.encode(file.text))) {
            val parsed=AalcImport(JSONObject()).read(text.toByteArray())
            assertEquals(expected,CruisePlanSettings.parse(parsed.data.getJSONObject("_bybus_plan")))
        }
        val aalc=CruiseConfigExport.build(profile,expected,"winrate",true)
        assertTrue(aalc.warnings.any{it.contains("指定人格")})
        val schema=JSONObject(java.io.File("src/main/assets/automation/aalc-v1.6.2-schema.json").readText())
        val parsed=AalcImport(schema).read(aalc.text.toByteArray())
        assertFalse(parsed.data.optBoolean("skill_replacement",true))
    }

    @Test fun soldEntryForDifferentIdentityIsNotASkillExchangeReceipt() {
        val tx=JSONObject().put("kind","skill").put("phase","sent").put("entry",7).put("at",1000)
            .put("personality",11009).put("before",1000).put("price",100).put("generation",2)
        val s=JSONObject().put("shopTransaction",tx);val p=JSONObject()
        val sold=entry(11001,7).put("type","Dungeon.Shop.MirrorDungeonShopItemSlot").put("sold",true)
        assertNull(CruiseShopServices.pending(s,frame(sold),MirrorStrategy(shop=rule()),p,shop().put("cost",900),tx,2000).action)
        assertFalse(p.has("exchanged"));assertEquals("sent",tx.getString("phase"))
    }
}
