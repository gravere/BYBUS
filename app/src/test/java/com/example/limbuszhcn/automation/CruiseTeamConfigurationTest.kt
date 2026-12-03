package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class CruiseTeamConfigurationTest {
    @Test fun restoredPartyRefreshesOnceThenRequiresFreshDisplayAgreement() {
        val state=JSONObject().put("status","running").put("teamSnapshot",CruiseSinners.set(JSONObject().put("team_number",1),listOf(0,3)))
        fun member(id:Int,order:Int)=JSONObject().put("type","MainUI.FormationPersonalityUI").put("identity",id)
            .put("selected",true).put("order",order).put("blocked",false).put("hasData",true).put("select",id)
        val first=member(10113,1);val last=member(10412,2)
        val model=JSONObject().put("instance",42).put("stage",123).put("maximum",2)
            .put("selectedCount",0).put("dataSelectedCount",2).put("canStart",false)
        val raw=JSONObject().put("models",JSONArray().put(first).put(last)
            .put(JSONObject().put("type","MainUI.FormationUIDeckToggle").put("index",0).put("selected",true)))
        val frame=CruiseFrame(1,2,1000,1200,800,listOf(10113,10412).map{
            CruiseControl(it,"Formation/$it",emptyList(),100.0,100.0)},"formation",raw)
        assertFalse(CruiseFormation.ready(state,frame,model))
        assertEquals(10412,CruiseFormation.select(state,frame,model,2000)?.control?.id)
        assertNull(CruiseFormation.select(state,frame.copy(generation=3),model,3000))
        last.put("selected",false).put("order",-1)
        model.put("selectedCount",1).put("dataSelectedCount",1).put("canStart",true)
        assertEquals(10412,CruiseFormation.select(state,frame.copy(generation=4),model,4000)?.control?.id)
        last.put("selected",true).put("order",2);model.put("selectedCount",2).put("dataSelectedCount",2)
        assertTrue(CruiseFormation.ready(state,frame.copy(generation=5),model))
        model.put("dataSelectedCount",1)
        assertFalse(CruiseFormation.ready(state,frame.copy(generation=6),model))
    }
    @Test fun resumedEncounterUsesVisibleSelectionAndTypedStartButton() {
        val state=JSONObject().put("status","running").put("teamSnapshot",CruiseSinners.set(JSONObject().put("team_number",1),listOf(0,3)))
        fun member(id:Int)=JSONObject().put("type","MainUI.FormationPersonalityUI").put("identity",id)
            .put("selected",false).put("order",-1).put("blocked",false).put("hasData",true).put("select",id)
        val first=member(10113);val second=member(10412)
        val formation=JSONObject().put("type","MainUI.FormationUIPanel").put("battle",true)
            .put("maximum",2).put("dataSelectedCount",0).put("selectedCount",0).put("canStart",false).put("start",600)
        val raw=JSONObject().put("models",JSONArray().put(first).put(second).put(formation)
            .put(JSONObject().put("type","MainUI.FormationUIDeckToggle").put("index",0).put("selected",true)))
        val controls=listOf(10113,10412).map {CruiseControl(it,"Formation/$it",emptyList(),100.0,100.0)}
        val frame=CruiseFrame(1,2,1000,1200,800,controls,"formation",raw)
        assertFalse(CruiseFormation.ready(state,frame,formation))
        assertEquals(10113,CruiseFormation.select(state,frame,formation,2000)?.control?.id)
        state.remove("planNavigation")
        first.put("selected",true).put("order",1);second.put("selected",true).put("order",2)
        formation.put("selectedCount",2).put("dataSelectedCount",2).put("canStart",true)
        val current=CruiseControl(600,"Formation/ContinuousStart",emptyList(),100.0,100.0)
        val obsolete=current.copy(id=601,path="Formation/[Button]StartBattle")
        val ready=frame.copy(controls=controls+listOf(current,obsolete),generation=3)
        assertTrue(CruiseFormation.ready(state,ready,formation))
        val step=CruisePlanSettings(mirror=true).plan().steps.single()
        assertEquals(600,CruiseMirror.next(state,ready,step,4000)?.control?.id)
        state.remove("planNavigation");state.remove("expectedBattleEntry")
        formation.put("canStart",false)
        assertNull(CruiseMirror.next(state,ready.copy(controls=controls+obsolete,generation=4),step,5000))
    }
    @Test fun savedMirrorTeamIsVerifiedWithoutReimportAndMismatchStopsClearly() {
        val members=(1..12).map {FormationMember(it,10000+it*100+1,if(it<=7)it else 0,listOf(20000+it*100+1,0,0,0,0))}
        val team=JSONObject().put("team_code",FormationCode.write(Formation("bitset-553",members)))
        val state=JSONObject().put("status","running").put("teamSnapshot",team)
        val actual=JSONArray(members.map {JSONObject().put("type","MainUI.FormationPersonalityUI")
            .put("identity",it.identity).put("hasData",true).put("egos",JSONArray(it.egos))})
        val frame=CruiseFrame(1,2,2000,1200,800,emptyList(),"saved-formation",JSONObject().put("models",actual))
        assertTrue(CruiseTeamApply.matches(state,frame))
        assertFalse(state.has("appliedTeamCode"))
        team.put("_gameFormationId",5)
        assertFalse(CruiseTeamApply.matches(state,frame))
        val locked=JSONObject().put("type","MainUI.FormationUIPanel").put("battle",true).put("mirrorFormation",true).put("showDeck",false)
        actual.put(locked).put(JSONObject().put("type","Dungeon.Mirror.MirrorDungeonUIManager").put("running",true))
        assertTrue(CruiseTeamApply.matches(state,frame))
        locked.put("showDeck",true);assertFalse(CruiseTeamApply.matches(state,frame));locked.put("showDeck",false)
        actual.getJSONObject(8).put("identity",10902)
        assertFalse(CruiseTeamApply.matches(state,frame))
        assertNull(CruiseTeamApply.next(state,frame,JSONObject(),2000))
        assertEquals("paused",state.getString("status"))
        assertTrue(state.getString("label").contains("已锁定队伍"))
        actual.getJSONObject(8).put("identity",10901).put("egos",JSONArray(listOf(20902,0,0,0,0)))
        assertFalse(CruiseTeamApply.matches(state,frame))
    }
    @Test fun aalcFusionMasterAndExportDoNotSilentlyDisableSelectedPolicy() {
        assertEquals(FusionPolicy.Off,MirrorStrategy.fromAalc(JSONObject().put("shop_strategy",0).put("only_system_fuse",true)).fusion)
        assertEquals(FusionPolicy.Aggressive,MirrorStrategy.fromAalc(JSONObject().put("shop_strategy",2)).fusion)
        val profile=AutomationProfile("id","队伍",AalcImportKind.Team,0,CruiseTestTeams.imported().data.put("_gameFormationId",0),emptyList())
        FusionPolicy.entries.forEach {policy->
            val plan=CruisePlanSettings(mirror=true,strategy=MirrorStrategy(system=MirrorSystem.Bleed,fusion=policy))
            val text=CruiseConfigExport.build(profile,plan,"winrate",true).text
            val yaml=org.yaml.snakeyaml.Yaml(org.yaml.snakeyaml.constructor.SafeConstructor(org.yaml.snakeyaml.LoaderOptions()))
            val team=JSONObject(yaml.load<Map<String,Any>>(text))
            assertEquals(policy.aalcShopStrategy(),team.getInt("shop_strategy"))
            assertEquals(policy,MirrorStrategy.fromAalc(team).fusion)
        }
    }
    @Test fun selectedTeamEditorDoesNotRestoreOldTaskSettings() {
        val dir=Files.createTempDirectory("cruise-editor").toFile()
        try {
            val store=AutomationStore(dir);val profile=store.import(CruiseTestTeams.imported())
            val old=CruisePlanSettings(daily=true,exp=1,mirror=false)
            val saved=store.update(profile.id,profile.name,CruiseTeams.resolve(profile),old)
            val current=old.copy(exp=3,mirror=true,floorLimit=1)
            assertEquals(current,CruiseTeams.editorPlan(saved,saved.id,current))
            assertEquals(current,CruiseTeams.editorPlan(saved,"another",current))
        } finally {dir.deleteRecursively()}
    }
    @Test fun budgetsFollowJobsWhileExplicitLimitsRemainFixed() {
        val daily=CruisePlanSettings(daily=true,exp=1,thread=3)
        assertEquals(9,daily.moduleBudget())
        assertEquals(27,daily.copy(mirror=true,hard=true).moduleBudget())
        assertEquals(14,daily.copy(mirror=true,hard=false).moduleBudget())
        assertEquals(8,daily.copy(automaticModules=false,maxModules=8,exp=50).moduleBudget())
        assertEquals(daily,CruisePlanSettings.parse(daily.json()))
    }
    @Test fun automaticProductionIsTargetStockAndStandaloneProductionRetainsCount() {
        val plan=CruisePlanSettings(daily=true,exp=2,thread=3,modules=true).plan()
        assertEquals(12,plan.steps.first().options.getInt("targetStock"))
        val standalone=CruisePlanSettings(modules=true,moduleCount=2).plan().steps.single()
        assertEquals(2,standalone.count);assertEquals(0,standalone.options.getInt("targetStock"))
    }
    @Test fun sinnerRanksAreContinuousAndMapToCurrentIdentities() {
        val t=CruiseSinners.set(JSONObject(),listOf(3,0,11))
        assertEquals(listOf(3,0,11),CruiseSinners.order(t))
        val visible=listOf(11209,10113,10412).map{JSONObject().put("identity",it)}
        assertEquals(listOf(10412,10113),CruiseSinners.identities(t,visible,2))
        assertThrows(IllegalArgumentException::class.java){CruiseSinners.identities(t,visible.dropLast(1),3)}
        t.getJSONArray("sinner_order").put(0,3)
        assertThrows(IllegalArgumentException::class.java){CruiseSinners.order(t)}
    }
    @Test fun matchingMembersInWrongOrderAreReorderedBeforeStarting() {
        fun member(id:Int,order:Int)=JSONObject().put("type","MainUI.FormationPersonalityUI").put("identity",id)
            .put("selected",true).put("order",order).put("blocked",false).put("hasData",true).put("select",id)
        val state=JSONObject().put("status","running").put("teamSnapshot",CruiseSinners.set(JSONObject().put("team_number",1),listOf(3,0)))
        val m=JSONObject().put("maximum",6).put("selectedCount",2).put("canStart",true)
        val raw=JSONObject().put("models",JSONArray().put(member(10113,1)).put(member(10412,2))
            .put(JSONObject().put("type","MainUI.FormationUIDeckToggle").put("index",0).put("selected",true)))
        val f=CruiseFrame(1,2,1000,1200,800,listOf(10113,10412).map{CruiseControl(it,"Formation/$it",emptyList(),100.0,100.0)},"formation",raw)
        assertFalse(CruiseFormation.ready(state,f,m))
        assertEquals(10412,CruiseFormation.select(state,f,m,2000)?.control?.id)
        raw.getJSONArray("models").getJSONObject(0).put("order",2)
        raw.getJSONArray("models").getJSONObject(1).put("order",1)
        assertTrue(CruiseFormation.ready(state,f,m))
    }
    @Test fun editingPreservesProfileIdentityAndFrozenTask() {
        val dir=Files.createTempDirectory("cruise-profile").toFile()
        try {
            val store=AutomationStore(dir);val saved=store.import(CruiseTestTeams.imported(),now=50)
            val frozen=CruiseTeams.resolve(saved)
            val updated=store.update(saved.id,saved.name,CruiseSinners.set(frozen,listOf(0,2,4,6)),CruisePlanSettings(mirror=true))
            assertEquals(saved.id,updated.id);assertEquals(50L,updated.addedAt);assertEquals(1,store.profiles().size)
            assertFalse(frozen.has("chosen_sinners"));assertEquals(4,CruiseSinners.order(CruiseTeams.resolve(updated))!!.size)
        } finally {dir.deleteRecursively()}
    }
    @Test fun rewardPrioritiesAndOpeningOrderFollowAalc() {
        assertTrue(CruiseTeamChoices.rewardRank("COST",2)<CruiseTeamChoices.rewardRank("EGOGIFT",2))
        assertTrue(CruiseTeamChoices.rewardRank("EGOGIFT",3)<CruiseTeamChoices.rewardRank("COST",3))
        assertEquals(99,CruiseTeamChoices.rewardRank("NEW_TYPE",0))
        val options=(0..2).map{JSONObject().put("index",it)}
        assertEquals(listOf(2,0,1),CruiseTeamChoices.openingCandidates(JSONObject().put("opening_items",true).put("opening_items_select",4),options).map{it.getInt("index")})
    }
    @Test fun importedShopFlagsKeepAalcIntegerMeaning() {
        val team=JSONObject().put("ignore_shop",JSONArray(listOf(0,1,0,1,0)))
        assertFalse(CruiseTeamChoices.skipShop(team,0));assertTrue(CruiseTeamChoices.skipShop(team,1))
        assertFalse(CruiseTeamChoices.skipShop(team,-1));assertFalse(CruiseTeamChoices.skipShop(team,5))
        team.getJSONArray("ignore_shop").put(0,true)
        assertTrue(CruiseTeamChoices.skipShop(team,0))
    }
    @Test fun floorLimitRequiresAdvancementAndFreshClear() {
        val step=CruisePlanSettings(mirror=true,floorLimit=1).plan().steps.single()
        val state=JSONObject().put("planStep",0).put("status","running")
        fun frame(floor:Int,cleared:Int)=CruiseFrame(1,2,2000,1200,800,emptyList(),"map",JSONObject().put("models",JSONArray().put(JSONObject()
            .put("type","Dungeon.Mirror.MirrorDungeonUIManager").put("floor",floor).put("clearedFloor",cleared).put("running",true).put("hard",true))))
        CruiseMirror.next(state,frame(1,0),step,2000)
        assertEquals(0,state.optInt("planStep"))
        CruiseMirror.next(state,frame(1,1),step,4000)
        assertEquals(0,state.optInt("planStep"))
        CruiseMirror.next(state,frame(2,1),step,6000)
        // Saved floor changes before all queued gifts have been shown.
        assertEquals(0,state.optInt("planStep"))
        val card=CruiseControl(10,"theme",listOf("Theme"),10.0,10.0,"mirror_theme")
        val ready=frame(2,1).let { old->
            old.raw.getJSONArray("models")
                .put(JSONObject().put("type","MirrorDungeonSelectThemeUIPanel"))
                .put(JSONObject().put("type","MirrorDungeonSelectThemeItemUI").put("select",10))
            old.copy(controls=listOf(card))
        }
        for(type in listOf("MainUI.EgoGiftPopup","MainUI.SelectEgoGiftPanel")) {
            val withGift=ready.copy(raw=JSONObject(ready.raw.toString()).apply {
                getJSONArray("models").put(JSONObject().put("type",type))
            })
            CruiseMirror.next(state,withGift,step,8000)
            assertEquals(0,state.optInt("planStep"))
        }
        CruiseMirror.next(state,ready.copy(controls=emptyList()),step,10000)
        assertEquals(0,state.optInt("planStep"))
        CruiseMirror.next(state,ready,step,12000)
        assertEquals(1,state.optInt("planStep"))
    }
    @Test fun floorLimitCountsClearBeforeTheNextThemeChangesCurrentFloor() {
        val step=CruisePlanSettings(mirror=true,floorLimit=1).plan().steps.single()
        val state=JSONObject().put("planStep",0).put("status","running")
            .put("mirrorStartFloor",2).put("mirrorStartClearedFloor",1)
        val models=JSONArray()
            .put(JSONObject().put("type","Dungeon.Mirror.MirrorDungeonUIManager")
                .put("floor",2).put("clearedFloor",2).put("running",true).put("hard",true))
            .put(JSONObject().put("type","MirrorDungeonSelectThemeUIPanel"))
            .put(JSONObject().put("type","MirrorDungeonSelectThemeItemUI").put("select",10))
        val card=CruiseControl(10,"theme",listOf("Theme"),10.0,10.0,"mirror_theme")
        val frame=CruiseFrame(1,2,2000,1200,800,listOf(card),"themes",JSONObject().put("models",models))
        val alreadyCleared=JSONObject(state.toString()).put("mirrorStartClearedFloor",2)
        CruiseMirror.next(alreadyCleared,frame,step,2000)
        assertEquals(0,alreadyCleared.optInt("planStep"))
        assertNull(CruiseMirror.next(state,frame,step,2000))
        assertEquals(1,state.optInt("planStep"))
    }
}
