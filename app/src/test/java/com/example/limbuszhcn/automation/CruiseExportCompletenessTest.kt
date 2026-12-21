package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class CruiseExportCompletenessTest {
    private fun profile()=AutomationProfile("team","完整队伍",AalcImportKind.Team,1,CruiseTestTeams.imported().data,emptyList())
    private fun plan()=CruisePlanSettings(daily=true,exp=7,thread=8,expStage=5,threadStage=3,expContinuous=true,threadContinuous=true,
        expBatch=4,threadBatch=2,refill=true,refillTarget=3,lunacyLimit=199,modules=true,moduleCount=7,mirror=true,hard=true,
        constraints=13,mirrorRuns=0,saveRewards=false,missions=true,pass=true,mail=true,battle=false,maxModules=67,
        automaticLunacy=false,automaticModules=false,fillModuleStock=false,floorLimit=11,endFloor=14,weeklyBonus=2,
        existingMirror=ExistingMirrorAction.Claim,boxes=true,boxCount=3,mirrorSupply=CruiseSupplySettings(true,7,true,0,false),
        battleOptions=CruiseBattleOptions(true,12,true),strategy=MirrorStrategy(system=MirrorSystem.Rupture,route=CruiseRoute.Shop,
            buy=true,reserve=71,spendLimit=876,maxPurchases=9,fusion=FusionPolicy.Fixed,maxFusions=11,protectUpgraded=false,
            protectedGifts=setOf(911,912),preferredGifts=setOf(913),themeWeights=mapOf(101 to 22),
            themeRules=listOf(CruiseThemeRule("theme_pack_list_cn","测试卡包",45)),themeThreshold=12,themeRefreshLimit=4,
            floorThemes=mapOf("hard:1" to listOf(111,222),"hard:15" to listOf(333),"normal:4" to listOf(444)),
            shop=CruiseShopOptions(true,9,1,true,12,3,4,SkillExchange.OneThenTwo,7,12,true),
            startBuffs=listOf(101,102,106),useAvailableSubstitutes=true,skipGiftObservation=false,
            observedGifts=listOf(2,8,51),observationBudget=377,convertRemainingPoints=true,purchasePriority=listOf(9157,9003,9053)))
    @Test fun endingAStandaloneDeliveryDoesNotRetryThatDraftOnGameLaunch() {
        val p=profile()
        p.configuration.put("_gameCreatePending",true)
        val state=JSONObject().put("teamSyncOnly",true).put("status","ended")
            .put("teamTransfer",JSONObject().put("profile",p.id))
        assertTrue(CruiseTeamTransfer.autoSyncAllowed(null,listOf(p)))
        assertFalse(CruiseTeamTransfer.autoSyncAllowed(state,listOf(p)))
        assertTrue(CruiseTeamTransfer.pending(listOf(p)).contains(p))
        assertTrue(CruiseTeamTransfer.autoSyncAllowed(state,listOf(p.copy(id="next"))))
    }

    @Test fun selectedProfileAndOnlineShortCodeKeepSavedTaskLatestRulesAndBenchOnExplicitReuse() {
        val p=profile()
        val original=plan()
        val spider=standardRules.single{it.family==SmartFamily.Spider}.copy(spiderVideo=true)
        val base=SmartPolicy(enabled=true)
        val global=base.copy(guardTurns=3,guardIdentity=10415,guardOpeningBattle=true,
            floors=mapOf(4 to SmartPolicy(true,listOf(spider),guardTurns=1)))
        val tuned=base.copy(rules=listOf(spider))
        val options=original.battleOptions.copy(helmMode=HelmMode.Tune,adjustedFrom=base,
            smart=tuned,accelerateEgo=true)
        val strategy=original.strategy.copy(fusionStars=20,fusionTriplesOnly=true,preferShop=true,
            eventChoices=listOf(CruisePackEventChoice(CruisePackEventChoices.SHARED,200010,"继续前进")),
            picks=MirrorPicks(common=listOf(1101),packBudget=100,packPerFloor=20,skipPackFloors=setOf(2,5),highTierAtFloorEnd=true),
            possibilityGifts=listOf(111,123),startBuffLevels=mapOf(101 to 2),spendStartStarlight=true)
        val config=CruiseSinners.set(p.configuration,listOf(3,1,5)).put("ignore_shop",org.json.JSONArray(listOf(1,0,1)))
            .put("_bybus_plan",original.json()).put("_bybus_policy","damage")
            .put("_bybus_team_plan",JSONObject().put("strategy",strategy.json()).put("battleOptions",options.json()))
        val sender=p.copy(configuration=CruiseBench.withPool(config,listOf(10916,10901)))
        val current=CruisePlanSettings()
        val draft=CruiseTeams.share(sender,p.id,current,"winrate",global)
        val expected=original.copy(strategy=strategy,battleOptions=options.copy(
            smart=global.copy(rules=listOf(spider)),helmMode=HelmMode.Local,adjustedFrom=null))
        assertEquals(expected,draft.plan);assertEquals("damage",draft.policy)
        assertEquals(draft,CruiseTeams.share(sender,"another",current,"winrate",global))
        assertEquals("winrate",CruiseTeams.share(sender,p.id,current,"winrate",global,true).policy)
        val file=CruiseConfigExport.build(sender,draft.plan,draft.policy,false)
        val code=CruiseShareCode.encode(file.text)
        var payload=JSONObject()
        val api=CruiseOnlineShare {route,data,_ ->
            if(route=="create")payload=JSONObject(data).put("id","23AB45CD67EF")
            payload
        }
        val short=api.publish(ShortShareKind.Team,code)
        val incoming=api.preview(AalcImport(JSONObject()),short,false)
        assertEquals(code,api.resolve(short,ShortShareKind.Team))
        val old=p.copy(configuration=JSONObject(p.configuration.toString())
            .put("_gameFormationId",11).put("_bybus_team_plan",JSONObject().put("battleOptions",
                CruiseBattleOptions(smart=base,helmMode=HelmMode.Local).json())))
        val offer=requireNotNull(CruiseTeams.importOffer(old,incoming))
        assertEquals(expected,offer.plan)
        val accepted=CruiseTeams.acceptSharedTask(old,offer,incoming.data)
        assertEquals(11,accepted.configuration.getInt("_gameFormationId"))
        assertEquals(listOf(3,1,5),CruiseSinners.order(accepted.configuration))
        assertEquals(listOf(10916,10901),CruiseBench.validate(accepted.configuration))
        assertEquals("[1,0,1]",accepted.configuration.getJSONArray("ignore_shop").toString())
        assertEquals(draft,CruiseTeams.share(accepted,p.id,current,"winrate",SmartPolicy()))
        assertEquals(base,CruiseTeams.teamHelm(old)?.smart)
    }

    @Test fun fullFileAndShareCodePreserveEverySettingThroughPersistentImport() {
        val p=profile();val expected=plan();val file=CruiseConfigExport.build(p,expected,"damage",false)
        for(text in listOf(file.text,CruiseShareCode.encode(file.text))) {
            val parsed=AalcImport(JSONObject()).read(text.toByteArray(),if(text.startsWith("BYBUS"))AalcImportKind.TeamCode else null)
            val store=AutomationStore(Files.createTempDirectory("bybus-export-").toFile());val imported=store.import(parsed)
            val saved=CruisePlanSettings.parse(imported.configuration.getJSONObject("_bybus_plan"))
            assertEquals(expected,saved);assertEquals(expected,CruiseTeams.selectPlan(imported,saved))
            assertEquals("damage",imported.configuration.getString("_bybus_policy"))
            assertTrue(CruiseTeamBinding.sameCode(CruiseTeams.displayCode(CruiseTeams.resolve(p)),CruiseTeams.displayCode(CruiseTeams.resolve(imported))))
            assertEquals(expected,CruiseTeams.exportPlan(imported,"another",CruisePlanSettings()))
        }
    }
    @Test fun exportingInactiveTeamUsesItsTaskButLatestEditedGifts() {
        val p=profile();val expected=plan()
        p.configuration.put("_bybus_plan",expected.json()).put("_bybus_team_plan",JSONObject()
            .put("strategy",expected.strategy.copy(observedGifts=listOf(7,9),observationBudget=270).json())
            .put("battleOptions",expected.battleOptions.json()))
        val saved=CruiseTeams.exportPlan(p,"other",CruisePlanSettings())
        assertEquals(expected.copy(strategy=expected.strategy.copy(observedGifts=listOf(7,9),observationBudget=270)),saved)
    }
    @Test fun gameNameChoicesArePortableButDeviceBindingsAreNot() {
        val p=profile()
        val name=FormationNameCatalog.json(listOf(FormationNamePart(2,7),FormationNamePart(3,12)))
        p.configuration.put("_gameFormationId",9).put("_gameNameParts",name)
        val file=CruiseConfigExport.build(p,plan(),"winrate",false)
        assertFalse(file.text.contains("_gameFormationId"))
        val parsed=AalcImport(JSONObject()).read(CruiseShareCode.encode(file.text).toByteArray())
        val imported=AutomationStore(Files.createTempDirectory("bybus-name-export-").toFile()).import(parsed)
        assertEquals(name.toString(),imported.configuration.getJSONArray("_pendingGameNameParts").toString())
        assertFalse(imported.configuration.has("_gameFormationId"))
        val again=JSONObject(CruiseConfigExport.build(imported,plan(),"winrate",false).text)
        assertEquals(name.toString(),again.getJSONArray("nameParts").toString())
    }
    @Test fun androidEscapedSlashesRoundtripThroughFileAndShareCode() {
        val p=profile().copy(name="A/B\\C")
        val expected=plan()
        val androidJson=CruiseConfigExport.build(p,expected,"damage",false).text.replace("/","\\/")
        assertTrue(androidJson.contains("\\/"))
        for(text in listOf(androidJson,CruiseShareCode.encode(androidJson))) {
            val parsed=AalcImport(JSONObject()).read(text.toByteArray(),AalcImportKind.TeamCode)
            assertEquals(p.name,parsed.title)
            assertEquals(expected,CruisePlanSettings.parse(parsed.data.getJSONObject("_bybus_plan")))
            assertEquals(CruiseTeams.displayCode(CruiseTeams.resolve(p)),parsed.data.getString("team_code"))
        }
    }
    @Test fun jsonImportKeepsRuleOrderAndRejectsAmbiguousOrExcessiveData() {
        val text="""{"theme_pack_list_cn":{"A\/B":10,"A":5},"preferred_thresholds":2}"""
        val result=AalcImport(JSONObject()).read(text.toByteArray())
        assertEquals(listOf("A/B","A"),CruiseThemeRules.read(result.data).map{it.text})
        for(bad in listOf("""{"a":1,"\u0061":2}""","""{"a":1,}""","""{"a":01}""",
            """{"a":1e10000}""","""{"a":"bad\q"}""","{} {}","{"+"\"a\":{".repeat(13)+"}".repeat(14))) {
            assertThrows(IllegalArgumentException::class.java){AalcImport(JSONObject()).read(bad.toByteArray())}
        }
        assertEquals(3,AalcImport(JSONObject()).read("{theme_pack_list: {test: 3}}".toByteArray())
            .data.getJSONObject("theme_pack_list").getInt("test"))
    }
    @Test fun themeOnlyRoundtripDoesNotReplaceTasksOrGiftSettings() {
        val expected=plan();val exported=CruiseThemeExport.build("卡包",expected.strategy,false)
        val result=AalcImport(JSONObject()).read(exported.text.toByteArray())
        assertEquals(AalcImportKind.ThemeWeights,result.kind)
        assertFalse(JSONObject(exported.text).has("team"));assertFalse(JSONObject(exported.text).has("plan"))
        val base=MirrorStrategy(observedGifts=listOf(17),observationBudget=70,system=MirrorSystem.Poise)
        val applied=MirrorThemeImport.apply(base,result.data)
        assertEquals(expected.strategy.floorThemes,applied.floorThemes);assertEquals(expected.strategy.themeWeights,applied.themeWeights)
        assertEquals(expected.strategy.themeRules,applied.themeRules);assertEquals(expected.strategy.themeRefreshLimit,applied.themeRefreshLimit)
        assertEquals(listOf(17),applied.observedGifts);assertEquals(70,applied.observationBudget);assertEquals(MirrorSystem.Poise,applied.system)
        val draft=CruiseExportDraft(Files.createTempDirectory("theme-export-").resolve("draft").toFile())
        draft.save(exported);assertEquals(exported.text,draft.read()?.text)
    }
    @Test fun aalcThemeOrderAndThresholdSurviveAndLossIsExplicit() {
        val source=plan().strategy
        val exported=CruiseThemeExport.build("主题",source,true)
        assertEquals(2,exported.warnings.size)
        val result=AalcImport(JSONObject()).read(exported.text.toByteArray())
        val restored=MirrorThemeImport.apply(MirrorStrategy(),result.data)
        assertEquals(source.themeRules,restored.themeRules);assertEquals(source.themeThreshold,restored.themeThreshold)
        assertThrows(IllegalArgumentException::class.java){CruiseThemeExport.build("只有逐层",MirrorStrategy(floorThemes=source.floorThemes),true)}
    }
}
