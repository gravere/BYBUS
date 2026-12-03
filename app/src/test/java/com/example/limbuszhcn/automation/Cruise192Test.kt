package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class Cruise192Test {
    private fun formation(extra:Boolean=false)=Formation("bitset-553",(1..12).map {i->
        FormationMember(i,10000+i*100+if(extra&&i==1)2 else 1,if(i<=6)i else 0,
            listOf(20000+i*100+1,0,0,0,0))
    })
    private fun inventory(f:Formation=formation())=JSONObject().put("ready",true).put("complete",true).put("session","7-1")
        .put("identities",JSONArray(f.members.map{it.identity})).put("egos",JSONArray(f.members.flatMap{it.egos}.filter{it>0}))
    private fun team(f:Formation=formation())=JSONObject().put("team_code",FormationCode.write(f)).put("use_team_code",true)
    private fun frame(vararg models:JSONObject)=CruiseFrame(7,3,3000,1200,800,
        (1..5).map{CruiseControl(it,"UI/Button$it",emptyList(),100.0+it,100.0)},"mirror",JSONObject().put("models",JSONArray(models.toList())))
    @Test fun everyTargetFloorAndFifteenthShopSurviveConfigurationRoundTrip() {
        for(hard in listOf(false,true))for(floor in 1..if(hard)15 else 5) {
            val plan=CruisePlanSettings(mirror=true,hard=hard,endFloor=floor,saveRewards=false,mirrorRuns=0)
            assertEquals(floor,CruisePlanSettings.parse(plan.json()).plan().steps.single().options.getInt("endFloor"))
        }
        val t=team().put("ignore_shop",JSONArray(List(15){if(it==14)1 else 0}))
        assertTrue(CruiseTeamChoices.skipShop(t,14));assertFalse(CruiseTeamChoices.skipShop(t,15))
        val profile=AutomationProfile("id","测试",AalcImportKind.Team,1,t,emptyList())
        val plan=CruisePlanSettings(mirror=true,endFloor=13,saveRewards=false,mirrorRuns=0,
            strategy=MirrorStrategy(floorThemes=mapOf("hard:13" to listOf(1304))))
        val exported=CruiseConfigExport.build(profile,plan,"damage",false)
        val imported=CruiseConfigExport.read(JSONObject(exported.text))
        assertEquals(plan,CruisePlanSettings.parse(imported.data.getJSONObject("_bybus_plan")))
        assertEquals("damage",imported.data.getString("_bybus_policy"));assertTrue(CruiseTeamChoices.skipShop(imported.data,14))
    }
    @Test fun unknownInventoryNeverClaimsMissingAndFallbackPreservesOriginal() {
        val desired=team(formation(true).let{f->f.copy(members=f.members.map{if(it.sinner==1)it.copy(egos=listOf(20102,0,0,0,0))else it})});val original=desired.toString()
        assertNull(CruiseInventory.owned(null,10102));assertTrue(CruiseInventory.missing(desired,null).isEmpty())
        val rows=JSONArray().put(JSONObject().put("defaultCode",FormationCode.write(formation())))
        val actual=CruiseInventory.execution(desired,inventory(),rows)
        assertEquals(original,desired.toString());assertEquals(1,CruiseInventory.missing(desired,inventory()).size)
        assertEquals(10101,(FormationCode.read(actual.getString("team_code")) as FormationRead.Known).formation.members.first().identity)
        assertEquals(20101,(FormationCode.read(actual.getString("team_code")) as FormationRead.Known).formation.members.first().egos.first())
        assertEquals(desired.getString("team_code"),actual.getString("_requestedCode"))
        val owned=inventory(formation(true)).put("identities",JSONArray(formation().members.map{it.identity}+10102))
        val restored=CruiseInventory.execution(actual,owned,rows)
        assertEquals(10102,(FormationCode.read(restored.getString("team_code")) as FormationRead.Known).formation.members.first().identity)
    }
    @Test fun gameSyncKeepsFallbackTemplateButAdoptsActualEditsAndName() {
        val dir=Files.createTempDirectory("cruise192").toFile()
        try {
            val store=AutomationStore(dir)
            val desired=FormationCode.write(formation(true));val before=FormationCode.write(formation())
            val p=store.import(AalcImportResult(AalcImportKind.Team,team(formation(true)),emptyList(),1))
            fun row(code:String,name:String)=JSONObject().put("id",2).put("code",code).put("name",name).put("nameParts",JSONArray())
            store.bind(p.id,row(before,"破裂"))
            store.syncGameTeams(JSONArray().put(row(before,"破裂")))
            assertEquals(desired,store.profiles().single().configuration.getString("team_code"))
            val changed=formation().copy(members=formation().members.map{if(it.sinner==2)it.copy(identity=10202)else it})
            store.syncGameTeams(JSONArray().put(row(FormationCode.write(changed),"沉沦")))
            val updated=store.profiles().single()
            val merged=(FormationCode.read(updated.configuration.getString("team_code")) as FormationRead.Known).formation
            assertEquals(10102,merged.members[0].identity);assertEquals(10202,merged.members[1].identity)
            assertEquals("沉沦",updated.name);assertEquals(desired,updated.configuration.getString("_importTemplateCode"))
        } finally {dir.deleteRecursively()}
    }
    @Test fun zeroRoundsRepeatsOnlyMirrorAndDoesNotRepeatResourcePurchases() {
        val plan=CruisePlanSettings(refill=true,modules=true,mirror=true,mirrorRuns=0,saveRewards=false).plan()
        assertEquals(listOf(AutomationJob.RefillEnergy,AutomationJob.MakeModules,AutomationJob.Mirror),plan.steps.map{it.job})
        assertTrue(plan.steps[1].count<1000)
        val s=JSONObject().put("plan",plan.json()).put("planStep",2).put("completedInStep",0)
        CruisePlanRunner.finishStep(s,plan.steps[2]);CruisePlanRunner.finishStep(s,plan.steps[2])
        assertEquals(2,s.getInt("planStep"));assertEquals(2,s.getInt("completedInStep"))
        assertEquals(2,s.getInt("mirrorRoundsDone"))
        CruisePlanRunner.stopRepeating(s,"模块不足")
        assertEquals(3,s.getInt("planStep"));assertEquals(2,s.getInt("mirrorRoundsDone"))
    }
    @Test fun insufficientStockChecksConvertibleEnergyBeforeAnotherRun() {
        val plan=CruisePlanSettings(mirror=true,mirrorRuns=0,saveRewards=false,mail=true).plan()
        val s=JSONObject().put("plan",plan.json()).put("status","running").put("mirrorLastCost",5)
        val f=frame(JSONObject().put("type","Cruise.UserResources").put("modules",4),
            JSONObject().put("type","MainUI.MirrorDungeonEntranceScrollUIPanel").put("running",false))
        assertNull(CruiseMirror.next(s,f,plan.steps.first(),3000))
        assertEquals(0,s.optInt("planStep"));assertFalse(s.has("mirrorRoundsDone"))
        assertTrue(CruiseSupply.pending(s));assertEquals(5,s.getJSONObject("supplyState").getInt("target"))
        assertEquals("running",s.getString("status"))
    }
    @Test fun partialFloorExitDoesNotAcceptUnrelatedConfirmation() {
        val plan=CruisePlanSettings(mirror=true,hard=false,endFloor=3,saveRewards=false).plan()
        val s=JSONObject().put("plan",plan.json()).put("status","running")
        val saved=JSONObject().put("type","Dungeon.Mirror.MirrorDungeonUIManager").put("running",true).put("floor",3).put("clearedFloor",2)
        val theme=JSONObject().put("type","MirrorDungeonSelectThemeUIPanel").put("settings",2)
        val item=JSONObject().put("type","MirrorDungeonSelectThemeItemUI").put("select",1)
        assertEquals(2,CruiseMirror.next(s,frame(saved,theme,item),plan.steps.first(),3000)?.control?.id)
        val wrong=JSONObject().put("type","MirrorDungeonExitPopup").put("giveUp",false).put("confirm",3)
        assertNull(CruiseMirror.next(s,frame(saved,wrong),plan.steps.first(),4000));assertEquals("paused",s.getString("status"))
    }
    @Test fun repeatWaitsForStableIneligibilityAndDoesNotPretendLaterTasksRan() {
        val plan=CruisePlanSettings(mirror=true,constraints=0,mirrorRuns=0,saveRewards=false,mail=true).plan()
        val s=JSONObject().put("status","running").put("plan",plan.json())
        val panel=JSONObject().put("type","MainUI.MirrorDungeonRewardPopup_Season4").put("hard",true)
            .put("remainingBonus",3).put("selectedBonus",0).put("rewardBonus",0).put("moduleCost",5)
            .put("starlightCost",0).put("confirmable",false)
        val f=frame(panel,JSONObject().put("type","Cruise.UserResources").put("modules",20))
        assertNull(CruiseMirrorRewards.next(s,f,plan.steps.first(),3000));assertEquals("running",s.getString("status"))
        assertNull(CruiseMirrorRewards.next(s,f,plan.steps.first(),9000));assertEquals("running",s.getString("status"))
        assertNull(CruiseMirrorRewards.next(s,f.copy(generation=4),plan.steps.first(),9500));assertEquals("ended",s.getString("status"))
        assertEquals("未执行",CruiseProgress.tasks(s).last().detail)
        assertFalse(s.has("mirrorRewardTx"))
    }
    @Test fun earningsUseObservedDeltasAndNeverCombineDifferentSessions() {
        val s=JSONObject()
        fun value(level:Int,cards:Int,thread:Int)=inventory().put("passLevel",level).put("experienceTickets",cards).put("thread",thread)
        CruiseEarnings.observe(s,value(10,20,30));CruiseEarnings.observe(s,value(13,24,38))
        assertEquals(listOf("+3 级","+4 张","+8 个"),CruiseEarnings.summary(s).map{it.second})
        s.put("plan",JSONObject())
        assertTrue(CruiseEarnings.settling(s,value(13,24,38),1000))
        assertFalse(CruiseEarnings.settling(s,value(14,25,40),4000))
        assertEquals(listOf("+4 级","+5 张","+10 个"),CruiseEarnings.summary(s).map{it.second})
        CruiseEarnings.observe(s,value(15,30,50).put("session","8-1"))
        assertTrue(CruiseEarnings.summary(s).all{it.second=="未读取"})
        assertTrue(CruiseEarnings.summary(JSONObject()).all{it.second=="未读取"})
    }
}
