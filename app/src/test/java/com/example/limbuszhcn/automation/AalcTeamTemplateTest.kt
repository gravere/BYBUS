package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AalcTeamTemplateTest {
    private val importer=AalcImport(JSONObject(File("src/main/assets/automation/aalc-v1.6.2-schema.json").readText()))
    @Test fun lcbLoadoutsWithoutSelectedRanksImportPreviewSaveAndExport() {
        val code="H4sIAAAAAAAACnMMdEx3BAInR2cQ5ejq6AmmqSLsaGsLANDKykhgAAAA"
        val expected=(1..12).map {10001+100*it}
        val result=importer.read(code.toByteArray(),AalcImportKind.TeamCode)
        val preview=AalcTeamTemplate.preparePreview(result)
        assertTrue(preview.defaultOrder)
        assertEquals(expected,preview.members.map{it.identity})
        val dir=Files.createTempDirectory("bybus-lcb").toFile()
        try {
            val store=AutomationStore(dir)
            val saved=store.import(result)
            val team=CruiseTeams.resolve(store.profiles().single())
            assertEquals(code,team.getString("team_code"))
            assertEquals(expected.take(6),CruiseSinners.identities(team,emptyList(),6))
            assertEquals(expected.take(7),CruiseSinners.identities(team,emptyList(),7))
            val export=CruiseConfigExport.build(saved,CruisePlanSettings(mirror=true),"winrate",false)
            val restored=importer.read(export.text.toByteArray())
            assertEquals(expected,AalcTeamTemplate.preparePreview(restored).members.map{it.identity})
            assertTrue(CruiseTeamChanges.known(code)!!.active.isEmpty())
            val rows=JSONArray().put(JSONObject().put("id",4).put("name","LCB").put("code",code))
            assertEquals(1,store.syncGameTeams(rows))
        } finally { dir.deleteRecursively() }
    }

    @Test fun invalidInputsCannotReachTheConfirmationBody() {
        val empty=FormationCode.write(Formation("bitset-553",(1..12).map {FormationMember(it,0,0,List(5){0})}))
        for (code in listOf(empty,"not-a-code")) {
            val result=importer.read(code.toByteArray(),AalcImportKind.TeamCode)
            assertTrue(runCatching { AalcTeamTemplate.preparePreview(result) }.isFailure)
        }
    }

    private val example="""
        team_number: 2
        team_system: 0
        use_team_code: false
        team_code: ''
        chosen_sinners: [0,1,0,0,1,0,1,0,1,1,0,1]
        sinner_order: [0,3,0,0,1,0,5,0,6,2,0,4]
        observe_ego_gift: true
        observe_ego_gift_selected: [burn_3_2_3]
        max_normal_refresh: 1
        max_keyword_refresh: 1
        skill_replacement: true
        skill_replacement_mode: 2
        skill_replacement_select: 2
        use_custom_theme_pack_weight: true
        custom_theme_pack_weight:
          theme_pack_list:
            example: 7
    """.trimIndent()

    private fun withTeam(test:(AutomationStore,AutomationProfile,CruisePresetSelection.Draft)->Unit) {
        val dir=Files.createTempDirectory("aalc-template").toFile()
        try {
            val store=AutomationStore(dir)
            store.syncGameTeams(JSONArray().put(CruiseTestTeams.row(1)))
            val id=store.profiles().single().id
            store.updateRemark(id,"本地队伍")
            val plan=CruisePlanSettings(daily=true,exp=2,battleOptions=CruiseBattleOptions(accelerateEgo=true))
            val draft=CruisePresetSelection.Draft(id,"damage",plan)
            val team=store.saveTask(id,draft)
            test(AutomationStore(dir),team,draft)
            assertEquals(1,AutomationStore(dir).profiles().size)
            assertFalse(File(dir,"task.json").exists())
        } finally {dir.deleteRecursively()}
    }

    @Test fun explicitTeamSelectionSurvivesReloadWithoutChangingRosterOrTask()=withTeam {store,target,draft->
        val result=importer.read(example.toByteArray())
        val template=requireNotNull(AalcTeamTemplate.validatePreview(result))
        assertTrue(template.matches(target))
        assertTrue(template.giftWarning.orEmpty().contains("烧伤 Ⅲ · 第2行第3列"))
        assertThrows(IllegalArgumentException::class.java){store.import(result)}
        store.applyTemplate(target,template,draft)
        val saved=store.profiles().single()
        assertEquals(target.id,saved.id)
        assertEquals("本地队伍",saved.displayName)
        assertEquals(CruiseTestTeams.code(),CruiseTeams.displayCode(CruiseTeams.resolve(saved)))
        assertEquals(1,saved.configuration.getInt("_gameFormationId"))
        assertFalse(saved.configuration.optBoolean("_gameCreatePending"))
        assertEquals(listOf(4,9,1,11,6,8),CruiseTeams.rosterPreview(saved).second)
        val attached=requireNotNull(CruiseTeams.attachedTask(saved,"winrate"))
        assertEquals("damage",attached.policy)
        assertEquals(2,attached.plan.exp)
        assertTrue(attached.plan.battleOptions.accelerateEgo)
        val strategy=attached.plan.strategy
        assertTrue(strategy.skipGiftObservation)
        assertEquals(1,strategy.themeRules.size)
        assertEquals(7,strategy.shop.skillSinnerCount)
        assertEquals(1,strategy.shop.refreshLimit)
        assertEquals(1,strategy.shop.keywordRefreshLimit)
    }

    @Test fun disabledCodeAndForeignBindingsAreNotAuthority()=withTeam {store,target,draft->
        val data=importer.read(example.toByteArray())
        data.data.put("team_code",CruiseTestTeams.code(2)).put("_gameFormationId",24).put("_gameCreatePending",true)
        val t=requireNotNull(AalcTeamTemplate.validatePreview(data))
        val saved=store.applyTemplate(target,t,draft)
        assertEquals(CruiseTestTeams.code(),CruiseTeams.displayCode(CruiseTeams.resolve(saved)))
        assertEquals(1,saved.configuration.optInt("_gameFormationId"))
        assertFalse(saved.configuration.has("_gameCreatePending"))
        assertThrows(IllegalArgumentException::class.java){t.withCode("bad")}
        val code=t.withCode(CruiseTestTeams.code(3))
        assertNull(AalcTeamTemplate.validatePreview(code))
        assertEquals(CruiseTestTeams.code(3),code.data.getString("team_code"))
        assertThrows(IllegalArgumentException::class.java){store.applyTemplate(target,t,draft)}
    }

    @Test fun partialImportDoesNotResetPrivateRulesOrBudgets()=withTeam {store,target,draft->
        val t=requireNotNull(AalcTeamTemplate.find(importer.read("team_number: 2\nmax_normal_refresh: 2".toByteArray())))
        val base=draft.plan.strategy.copy(spendLimit=35,reserve=15,buy=false,route=CruiseRoute.Battle,
            shop=CruiseShopOptions(freeRefreshOnly=true,keywordRefreshLimit=3))
        val saved=store.applyTemplate(target,t,draft.copy(plan=draft.plan.copy(strategy=base)))
        assertEquals(base.copy(shop=base.shop.copy(refreshLimit=2)),CruiseTeams.selectPlan(saved,draft.plan).strategy)
    }

    @Test fun malformedImportStopsBeforeComposition() {
        val bad=importer.read(example.replace("use_team_code: false","use_team_code: true").toByteArray())
        assertThrows(IllegalArgumentException::class.java){AalcTeamTemplate.validatePreview(bad)}
        bad.data.put("use_team_code",false).getJSONArray("sinner_order").put(1,1)
        assertThrows(IllegalArgumentException::class.java){AalcTeamTemplate.validatePreview(bad)}
        assertNull(AalcTeamTemplate.validatePreview(CruiseTestTeams.imported()))
    }

    @Test fun fullConfigurationOffersAnItineraryWithoutApplyingIt()=withTeam {store,target,draft->
        val result=importer.read("""
            daily_task: true
            set_EXP_count: 4
            teams_active_queue: [2]
            teams:
              '1': {team_number: 1}
              '2': {team_number: 2, team_system: 0, use_team_code: false, normal_to_hard_floor: 3}
        """.trimIndent().toByteArray())
        val t=requireNotNull(AalcTeamTemplate.validatePreview(result))
        assertTrue(t.matches(target))
        val applied=store.applyTemplate(target,t,draft)
        assertEquals(4,t.taskOffer(applied)?.plan?.exp)
        assertEquals(3,t.taskOffer(applied)?.plan?.hardFromFloor)
        assertEquals(2,CruiseTeams.attachedTask(applied,"winrate")?.plan?.exp)
    }

    @Test fun localStrategyArchiveWhenProvided() {
        val path=System.getenv("BYBUS_TEST_AALC")?:return
        val file=File(path)
        val result=importer.read(file.readBytes())
        val t=requireNotNull(AalcTeamTemplate.validatePreview(result))
        withTeam {store,target,draft->
            store.applyTemplate(target,t,draft)
            val saved=store.profiles().single()
            val plan=CruiseTeams.selectPlan(saved,draft.plan)
            assertEquals(198,plan.strategy.themeRules.size)
            assertEquals(listOf(4,9,1,11,6,8),CruiseTeams.rosterPreview(saved).second)
            assertEquals(7,plan.strategy.shop.skillSinnerCount)
            assertNotEquals(SkillExchange.Off,plan.strategy.shop.skillExchange)
            assertEquals(1,plan.strategy.shop.keywordRefreshLimit)
            assertEquals(1,plan.strategy.shop.refreshLimit)
            assertTrue(plan.strategy.skipGiftObservation)
            assertEquals(CruiseTestTeams.code(),CruiseTeams.displayCode(CruiseTeams.resolve(saved)))
            println("External AALC archive verified: ${file.length()} bytes, ${plan.strategy.themeRules.size} themes")
        }
    }
}
