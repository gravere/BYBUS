package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class Cruise183Test {
    @Test fun missingAalcShopStrategyUsesItsNoFusionDefault() {
        assertEquals(FusionPolicy.Off,MirrorStrategy.fromAalc(JSONObject().put("team_number",1)).fusion)
    }
    @Test fun selectingLegacyTeamKeepsCurrentTasksAndSpending() {
        val old=CruisePlanSettings(mirror=true,hard=true,constraints=15,refill=true,refillTarget=5,
            missions=true,strategy=MirrorStrategy(system=MirrorSystem.Bleed,buy=true),
            battleOptions=CruiseBattleOptions(firstRoundDefense=true))
        val team=AutomationProfile("team","队伍",AalcImportKind.Team,1,
            JSONObject().put("team_number",2).put("_gameFormationId",1).put("_bybus_plan",old.json()),emptyList())
        val current=CruisePlanSettings(daily=true,exp=4,thread=0,hard=false,refill=false,missions=false)
        val selected=CruiseTeams.selectPlan(team,current)
        assertEquals(current.copy(strategy=old.strategy,battleOptions=old.battleOptions),selected)
        assertEquals(0,selected.plan().budget.maxLunacyRefills)
    }
    @Test fun savingTeamWithoutATaskKeepsRulesAndDoesNotStoreSpending() {
        val dir=Files.createTempDirectory("cruise-team-settings").toFile()
        try {
            val store=AutomationStore(dir);val p=store.import(CruiseTestTeams.imported())
            val plan=CruisePlanSettings(battle=false,strategy=MirrorStrategy(system=MirrorSystem.Poise,buy=true))
            val saved=store.update(p.id,p.name,p.configuration,plan)
            val config=saved.configuration.getJSONObject("_bybus_team_plan")
            assertFalse(config.has("refill"));assertFalse(config.has("hard"));assertFalse(saved.configuration.has("_bybus_plan"))
            assertEquals(plan.strategy,CruiseTeams.selectPlan(store.profiles().single(),CruisePlanSettings()).strategy)
        } finally {dir.deleteRecursively()}
    }
    @Test fun unrelatedEditsAndExportsKeepAalcAggressiveCombination() {
        val raw=JSONObject().put("team_number",1).put("_gameFormationId",0).put("shop_strategy",2).put("only_aggressive_fuse",false)
            .put("do_not_system_fuse",true).put("aggressive_save_systems",true)
            .put("team_code",CruiseTestTeams.imported().data.getString("team_code"))
        val plan=CruisePlanSettings(strategy=MirrorStrategy.fromAalc(raw))
        val edited=CruiseTeams.writeOptions(raw,plan)
        assertFalse(edited.getBoolean("only_aggressive_fuse"))
        assertTrue(edited.getBoolean("do_not_system_fuse"));assertTrue(edited.getBoolean("aggressive_save_systems"))
        val profile=AutomationProfile("a","保留原策略",AalcImportKind.Team,1,raw,emptyList())
        val text=CruiseConfigExport.build(profile,plan,"winrate",true).text
        assertTrue(text.contains("only_aggressive_fuse: false"))
        val changed=CruiseTeams.writeOptions(raw,plan.copy(strategy=plan.strategy.copy(fusion=FusionPolicy.Fixed)))
        assertTrue(changed.getBoolean("only_system_fuse"));assertFalse(changed.getBoolean("do_not_system_fuse"))
    }
    @Test fun connectionNeverReportsAnExpiredFrameAsConnected() {
        val frame=JSONObject().put("receivedElapsed",1000).put("status","observing")
        assertEquals("画面读取正常",CruiseConnection.label(true,true,frame,2000))
        assertEquals("画面读取已中断",CruiseConnection.label(true,true,frame,10000))
        assertEquals("等待开始任务",CruiseConnection.label(true,false,frame,2000))
        assertEquals("巡航未启用",CruiseConnection.label(false,true,frame,2000))
    }
}
