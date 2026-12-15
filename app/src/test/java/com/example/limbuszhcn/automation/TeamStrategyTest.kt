package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TeamStrategyTest {
    private fun profile()=AutomationProfile("p","test",AalcImportKind.Team,1,CruiseTestTeams.imported().data,emptyList())
    private val events=listOf(CruisePackEventChoice(15,27,"进门"),CruisePackEventChoice(15,28,"继续调查"))
    private val helm=CruiseBattleOptions(smart=SmartPolicy(enabled=true,guardTurns=3,guardIdentity=10415))
    @Test fun teamOwnsBattleAndQuickReopensWithSavedValues() {
        val profile=profile()
        profile.configuration.put("_bybus_team_plan",JSONObject().put("battleOptions",helm.json()))
        val next=quickCruisePlan("普通镜像迷宫").copy(mirrorRuns=4,saveRewards=false,missions=true,battleOptions=CruiseBattleOptions(firstRoundDefense=true))
        val p=CruisePreset("q","test","p","damage",next,19L)
        val picked=CruisePresetSelection.fromPreset(p,listOf(profile))
        assertTrue(CruisePresetSelection.isApplied(picked,p,profile))
        assertEquals(next.copy(battleOptions=helm),picked.plan)
        val reopened=CruisePresetSelection.read(mapOf("next_plan" to picked.plan.json().toString()))
        assertEquals(picked.plan,quickDraftPlan(reopened.plan,true))
        assertEquals(helm,quickTemplate("每日",picked.plan).battleOptions)
        assertEquals(quickCruisePlan("每日"),quickDraftPlan(CruisePlanSettings(),false))
    }
    @Test fun separateEventCodeRejectsOtherDocumentsAndDuplicateStages() {
        val share=CruiseEventShare.export(events)
        assertEquals(events,CruiseEventShare.preview(share))
        assertFalse(CruiseShareCode.decodeEvents(share).contains("team"))
        assertTrue(runCatching{CruiseEventShare.preview(SmartRuleShare.export(helm.smart))}.isFailure)
        assertTrue(runCatching{CruiseEventShare.export(events+events.first())}.isFailure)
        val raw=JSONObject(CruiseShareCode.decodeEvents(share)).put("extra",true)
        assertTrue(runCatching{CruiseEventShare.preview(CruiseShareCode.encodeEvents(raw.toString()))}.isFailure)
        assertTrue(runCatching{CruiseEventShare.preview(share.dropLast(7))}.isFailure)
        val max=List(200){CruisePackEventChoice(2,it+1,"选项".repeat(79))}
        assertEquals(max,CruiseEventShare.preview(CruiseEventShare.export(max)))
    }
    @Test fun fullCodeCarriesOpeningGuardRouteShopAndEventWithoutEnablingSpending() {
        val current=quickCruisePlan("困难镜像迷宫").copy(strategy=MirrorStrategy(route=CruiseRoute.Events,
            preferShop=true,eventChoices=events),battleOptions=helm)
        val doc=CruiseConfigExport.build(profile(),current,"winrate",false).text
        assertEquals(13,JSONObject(doc).getInt("version"))
        val saved=AalcImport(JSONObject()).read(CruiseShareCode.encode(doc).toByteArray(),AalcImportKind.TeamCode)
        assertEquals(current,CruisePlanSettings.parse(saved.data.getJSONObject("_bybus_plan")))
        assertTrue(runCatching{CruiseConfigExport.read(JSONObject(doc).put("version",12))}.isFailure)
    }
}
