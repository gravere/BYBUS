package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Cruise322Test {
    @Test fun onlyConfirmedNonBossEliteReinforcementsCanTemporarilyUseReserves() {
        val party=listOf(10106,10212,10301,10401,10501,10601,10701,10801,10901,11001,11101,11201)
        val guide=MirrorGuide.Rabbit
        val screen=JSONObject().put("eliteBattle",true).put("hasBoss",false).put("battle",true)
            .put("mirrorFormation",true).put("showDeck",false).put("activeMaximum",7)
        fun line(f:JSONObject=screen,reserve:Boolean=true)=guide.deployment(party,party,12,f,reserve)
        assertEquals(12,line().distinct().size)
        assertEquals(10212,line().first())
        for(id in 2062726..2062730)assertEquals(listOf(10212),line(JSONObject(screen.toString()).put("stage",id)))
        assertEquals(12,line(JSONObject(screen.toString()).put("stage",2063327)).size)
        assertEquals(12,line(JSONObject(screen.toString()).put("stage",999999)).size)
        assertEquals(listOf(10212),line(reserve=false))
        for(k in screen.keys())assertEquals(listOf(10212),line(JSONObject(screen.toString()).apply{remove(k)}))
        assertEquals(listOf(10212),line(JSONObject(screen.toString()).put("hasBoss",true)))
        assertEquals(listOf(10212),line(JSONObject(screen.toString()).put("activeMaximum",12)))
        assertTrue(guide.deployment(party,party-10212,12,screen,true).isEmpty())
        val old=guide.strategy().json().apply{remove("rabbitReserve")}
        assertFalse(MirrorStrategy.parse(old).rabbitReserve)
        assertTrue(MirrorStrategy.parse(guide.strategy().json()).rabbitReserve)
    }
    @Test fun ordinaryReinforcementUsesCurrentStageAndResetsForNextEncounter() {
        val guide=MirrorGuide.Rabbit
        val party=listOf(10106,10212,10301,10401,10501,10601,10701,10801,10901,11001,11101,11201)
        val screen=JSONObject().put("ordinaryNode",true).put("hasBoss",false).put("battle",true)
            .put("mirrorFormation",true).put("showDeck",false).put("activeMaximum",7)
        fun line(stage:Int,enable:Boolean=true,visible:List<Int> = party)=
            guide.deployment(party,visible,12,screen.put("stage",stage),enable)
        for(stage in 2070601..2070615)assertEquals(listOf(10212)+(party-10212),line(stage))
        for(stage in listOf(0,-1,2070600,2070616,2070626))assertEquals(listOf(10212),line(stage))
        assertEquals(listOf(10212),line(2070601,false))
        assertEquals(11,line(2070601,visible=party-10501).size)
        assertTrue(line(2070601,visible=party-10212).isEmpty())
        for(k in screen.keys())assertEquals(listOf(10212),
            guide.deployment(party,party,12,JSONObject(screen.toString()).apply{remove(k)},true))
        screen.put("hasBoss",true)
        assertEquals(listOf(10212),line(2070601))
    }

    @Test fun onlyDefaultRabbitRechecksLiveEnemyCountForFollowups() {
        val guide=MirrorGuide.Rabbit
        val state=JSONObject().put("mirrorGuide",guide.name)
        val opts=guide.battle().freeze()
        val rule=opts.egoRules.single()
        assertEquals(3,rule.maxUses)
        assertTrue(rule.matches(3,null,true))
        assertTrue(rule.matches(5,null,true))
        assertTrue(rule.matches(9,null,true))
        assertFalse(rule.matches(10,null,true))
        val old=opts.copy(egoRules=listOf(rule.copy(toTurn=4)))
        assertTrue(CruiseEgo.skipSoloRepeat(state,JSONObject().put("enemyCount",1),old,1))
        val legacy=old.copy(egoRules=listOf(old.egoRules.single().copy(shortage=CruiseEgoShortage.Retry)))
        assertTrue(CruiseEgo.skipSoloRepeat(state,JSONObject().put("enemyCount",1),legacy,1))
        val knight=JSONObject().put("enemyCount",1).put("round",2).put("ego",JSONObject().put("theme",1119))
        val deployed=JSONObject().put("stage",2068201).put("verified",1)
        val solo=JSONObject(state.toString()).put("rabbitLineup",deployed)
        assertFalse(CruiseEgo.skipSoloRepeat(solo,knight,opts,1))
        assertTrue(CruiseEgo.skipSoloRepeat(solo,knight,legacy,1))
        deployed.put("verified",2)
        assertTrue(CruiseEgo.skipSoloRepeat(solo,knight,opts,1))
        deployed.put("verified",1)
        knight.getJSONObject("ego").put("theme",1118)
        assertTrue(CruiseEgo.skipSoloRepeat(solo,knight,opts,1))
        val battle=JSONObject()
        assertFalse(CruiseEgo.skipSoloRepeat(state,battle,opts,0))
        assertTrue(CruiseEgo.skipSoloRepeat(state,battle,opts,1))
        assertTrue(CruiseEgo.skipSoloRepeat(state,battle.put("enemyCount",1),opts,1))
        assertFalse(CruiseEgo.skipSoloRepeat(state,battle.put("enemyCount",4),opts,1))
        assertFalse(CruiseEgo.skipSoloRepeat(state,battle.put("enemyCount",1),opts.copy(egoRules=listOf(rule.copy(maxUses=2))),1))
        assertFalse(CruiseEgo.skipSoloRepeat(JSONObject(),battle,opts,1))
    }
    private val plain=SmartPolicy(enabled=true,rules=emptyList())
    private val defend=plain.copy(guardTurns=-1)
    private val segmented=plain.copy(floors=mapOf(1 to defend,2 to defend,15 to plain.copy(guardTurns=2)))

    @Test fun proposalsSelectOwnedSupportsAndKeepAllTwelveWithoutEquippingExtraEgo(){
        val inventory=JSONObject("""{"ready":true,"complete":true,"identities":[10101,10106,10212],"personalityPoints":[{"id":10101,"startBonus":1},{"id":10106,"startBonus":8},{"id":10199,"startBonus":9}]}""")
        for(guide in MirrorGuide.entries){
            val result=MirrorGuideRoster.proposal(guide,inventory)
            val team=AutomationProfile("speed","速刷",result.kind,0,result.data,emptyList())
            val code=CruiseTeams.displayCode(CruiseTeams.resolve(team))
            val formation=(FormationCode.read(code) as FormationRead.Known).formation
            assertEquals(12,formation.active.size)
            assertEquals(if(guide==MirrorGuide.Rabbit)10106 else 10101,formation.members.first().identity)
            assertNull(guide.warning(formation.members))
            val draft=CruiseTeams.importOffer(team,result)!!
            assertEquals(guide,draft.plan.strategy.guide)
            assertEquals(if(guide==MirrorGuide.Rabbit)100 else 0,draft.plan.strategy.picks.packBudget)
            assertEquals(0,draft.plan.weeklyBonus)
            assertEquals(1,draft.plan.plan().steps.size)
        }
    }

    @Test fun tuningKeepsOnlyChangedSectionsWhenGlobalIsEdited() {
        val global=SmartPolicy(enabled=true)
        val next=global.copy(enabled=false,floors=mapOf(1 to plain,2 to defend),
            rules=global.rules.mapIndexed{i,r->if(i==0)r.copy(enabled=!r.enabled)else r})
        val local=global.copy(guardTurns=2,floors=mapOf(1 to defend))
        val tuned=CruiseBattleOptions(smart=local,accelerateEgo=true,helmMode=HelmMode.Tune,adjustedFrom=global)
        val changed=CruiseBattleOptions.parse(JSONObject(tuned.json().toString())).inherit(next)
        assertEquals(next.copy(guardTurns=2,floors=mapOf(1 to defend,2 to defend)),changed.smart)
        assertTrue(changed.accelerateEgo)
        assertEquals(next,CruiseBattleOptions().inherit(next).smart)
        assertEquals(local,CruiseBattleOptions(smart=local).inherit(next).smart)
        assertEquals(changed,changed.inherit(next))
    }
    @Test fun floorShareAndNestedGuardsAreValidated(){
        val code=SmartRuleShare.export(segmented)
        assertEquals(segmented.copy(enabled=false),SmartRuleShare.preview(code,SmartPolicy()))
        val data=segmented.json()
        assertEquals(2,data.getJSONArray("floors").length())
        for(v in listOf(0,16,"1",2.5,1)) {
            val copy=JSONObject(data.toString())
            copy.getJSONArray("floors").getJSONObject(0).getJSONArray("on").put(v)
            assertThrows(IllegalArgumentException::class.java){SmartPolicy.parse(copy)}
        }
        data.getJSONArray("floors").getJSONObject(0).getJSONObject("use").put("floors",JSONArray())
        assertThrows(IllegalArgumentException::class.java){SmartPolicy.parse(data)}
    }
    @Test fun selectByLiveFloorOnlyAndRevertOnLeavingMirror(){
        val state=JSONObject().put("battleOptions",CruiseBattleOptions(smart=segmented).json())
        val b=JSONObject().put("stageType","MIRROR_DUNGEON")
        fun current()=SmartPolicy.parse(state.getJSONObject("battleOptions").getJSONObject("smart"))
        assertFalse(HelmFloor.select(state,b))
        assertEquals(segmented,current())
        assertTrue(HelmFloor.select(state,b.put("guardFloorIndex",0)));assertEquals(defend,current())
        state.put("pending",JSONObject())
        assertFalse(HelmFloor.select(state,b.put("guardFloorIndex",14)))
        state.remove("pending")
        assertTrue(HelmFloor.select(state,b));assertEquals(2,current().guardTurns)
        assertTrue(HelmFloor.select(state,b.put("guardFloorIndex",7)));assertEquals(plain,current())
        assertTrue(HelmFloor.select(state,b.put("guardFloorIndex",1)));assertEquals(defend,current())
        assertTrue(HelmFloor.select(state,b.put("stageType","MAIN")));assertEquals(plain,current())
    }
    @Test fun routesSurviveTaskTeamAndEncodedSharing(){
        val p=AutomationProfile("test","速刷",AalcImportKind.Team,0,CruiseTestTeams.imported().data,emptyList())
        for(guide in MirrorGuide.entries){
            val plan=guide.task(150).copy(battleOptions=CruiseBattleOptions(smart=segmented,helmMode=HelmMode.Tune,adjustedFrom=plain))
            val file=CruiseConfigExport.build(p,plan,"winrate",false)
            assertEquals(15,JSONObject(file.text).getInt("version"))
            val restored=AalcImport(JSONObject()).read(CruiseShareCode.encode(file.text).toByteArray(),AalcImportKind.TeamCode)
            assertEquals(plan,CruisePlanSettings.parse(restored.data.getJSONObject("_bybus_plan")))
            assertThrows(IllegalArgumentException::class.java){CruiseConfigExport.read(JSONObject(file.text).put("version",14))}
            val step=plan.plan().steps.single()
            assertEquals(AutomationJob.Mirror,step.job)
            assertEquals(guide,MirrorStrategy.parse(step.options.getJSONObject("strategy")).guide)
            assertTrue(plan.saveRewards);assertEquals(0,plan.weeklyBonus)
        }
    }
    @Test fun rabbitSoloOnlyAndHardFinalPack(){
        val route=MirrorGuide.Rabbit
        val task=route.task(150)
        assertEquals(5,task.hardFromFloor);assertEquals(5,task.endFloor)
        assertEquals(listOf(1109,1112,1111),CruiseFloorThemes.choices(task.strategy,true,5))
        assertEquals(listOf(9068,9705),task.strategy.observedGifts)
        assertEquals(listOf(10212),route.line(listOf(10101),listOf(10101,10212,10301),7))
        assertTrue(route.line(listOf(10212),listOf(10101),7).isEmpty())
        val faust=FormationMember(2,10212,1,listOf(20201,0,0,20211,0))
        assertNull(route.warning(listOf(faust)))
        assertNotNull(route.warning(listOf(faust.copy(egos=listOf(20201,20202,0,20211,0)))))
        assertTrue(route.battle().accelerateEgo)
        val rule=route.battle().egoRules.single()
        assertTrue(rule.soloUnstable);assertFalse(rule.allowFriendlyFire)
        assertTrue(rule.matches(2,1003,false,true))
    }
    @Test fun thrillChangesAtActualOwnershipAndReservesEnhancementMoney(){
        val route=MirrorGuide.Thrill
        val task=route.task(150)
        assertEquals(3,task.endFloor);assertFalse(task.hard)
        assertTrue(task.strategy.skipGiftObservation);assertEquals(0,task.strategy.observationBudget)
        val policy=route.battle().smart
        val b=JSONObject().put("turnKnown",true).put("round",1).put("stageType","MIRROR_DUNGEON")
        assertNull(policy.guardThisTurn(b))
        assertEquals(false,policy.guardThisTurn(b.put("guardGifts",JSONArray(listOf(9047)))))
        assertEquals(true,policy.guardThisTurn(b.put("guardGifts",JSONArray(listOf(9060)))))
        val roster=listOf(10701,10901,10801,10501,10101,11001)
        assertEquals(listOf(10801,10501,10101),route.line(roster,roster,3))
        val offer=JSONObject().put("clickable",true).put("kind","gift").put("sold",false).put("price",100)
            .put("gift",9010).put("tier",2)
        assertNull(CruiseShop.purchase(listOf(offer),task.strategy,579,0))
        assertEquals(offer,CruiseShop.purchase(listOf(offer),task.strategy,580,0))
        assertNull(CruiseShop.purchase(listOf(offer.put("tier",1)),task.strategy,1000,0))
    }
    @Test fun rabbitNeedsCompleteEncounterBeforeChangingTheWholePartyOrStarting() {
        val priority=listOf(1,0)+(2..11).toList()
        val team=CruiseSinners.set(JSONObject().put("team_number",1),priority)
        val s=JSONObject().put("status","running").put("teamSnapshot",team)
            .put("plan",MirrorGuide.Rabbit.task(160).plan().json())
        MirrorGuide.update(s,250)
        val people=(1..12).map {i->JSONObject().put("type","MainUI.FormationPersonalityUI").put("hasData",true)
            .put("identity",if(i==2)10212 else 10001+i*100).put("selected",i==2).put("blocked",false)
            .put("order",priority.indexOf(i-1)+1).put("select",i)}
        val panel=JSONObject().put("type","MainUI.FormationUIPanel").put("maximum",7).put("activeMaximum",7)
            .put("battle",true).put("mirrorFormation",true).put("showDeck",false)
            .put("selectedCount",1).put("dataSelectedCount",1).put("canStart",true)
        val deck=JSONObject().put("type","MainUI.FormationUIDeckToggle").put("index",0).put("selected",true)
        val controls=(1..12).map{CruiseControl(it,"UI/$it",emptyList(),100.0,100.0)}
        fun frame(n:Int)=CruiseFrame(12,4,5000,1200,800,controls,"formation",
            JSONObject().put("models",JSONArray(people.take(n)+panel+deck)))
        assertFalse(CruiseFormation.ready(s,frame(11),panel))
        assertNull(CruiseFormation.select(s,frame(11),panel,5000))
        assertTrue(CruiseFormation.ready(s,frame(12),panel))
        panel.remove("showDeck")
        assertFalse(CruiseFormation.ready(s,frame(12),panel))
        panel.put("showDeck",false).put("selectedCount",2).put("dataSelectedCount",2)
        people.first().put("selected",true)
        assertFalse(CruiseFormation.ready(s,frame(12),panel))
        assertEquals(1,CruiseFormation.select(s,frame(12),panel,6500)?.control?.id)
    }
    @Test fun speedPlanNeverOverridesDailyOrPermanentTeam(){
        val draft=MirrorGuide.Thrill.task(0).copy(daily=true,exp=1,thread=0)
        val team=JSONObject().put("opening_items",true).put("ignore_shop",JSONArray(listOf(1)))
        val state=JSONObject().put("policy","damage").put("teamSnapshot",team).put("battleOptions",CruiseBattleOptions(smart=segmented).json())
            .put("plan",draft.plan().json())
        MirrorGuide.update(state,100)
        assertNull(MirrorGuide.active(state))
        assertEquals("damage",state.getString("policy"))
        MirrorGuide.update(state.put("planStep",1),200)
        assertEquals("winrate",state.getString("policy"))
        assertEquals(MirrorGuide.Thrill,MirrorGuide.active(state))
        assertTrue(team.getBoolean("opening_items"))
        assertFalse(state.getJSONObject("teamSnapshot").optBoolean("opening_items"))
        assertEquals(9060,SmartBattle.explicit(state).smart.guardGift)
        MirrorGuide.update(state,201)
        assertEquals(200,state.getInt("guideStartedAt"))
        MirrorGuide.update(state.put("planStep",2),300)
        assertEquals(segmented,SmartBattle.explicit(state).smart)
        assertEquals(team.toString(),state.getJSONObject("teamSnapshot").toString())
        assertEquals("damage",state.getString("policy"))
    }
    @Test fun prioritizeVideoTiersOnlyWithinLiveFusionTable(){
        val strategy=MirrorGuide.Thrill.strategy()
        val panel=JSONObject("""{"maximum":3,"poolIds":[9060],"fusionScores":[{"tier":2,"points":2},{"tier":3,"points":3},{"tier":4,"points":4}],"fusionTiers":[{"tier":4,"min":8,"max":9}]}""")
        val items=listOf(2,2,3,3,4).mapIndexed{i,t->JSONObject().put("gift",9010+i).put("tier",t)
            .put("owned",true).put("allowed",true).put("noCombine",false).put("constraint",false).put("hardship",false).put("upgrade",0)}
        fun choose()=CruiseTargetFusion.materials(panel,items,strategy,strategy.fusionGoals.single())?.items?.map{it.getInt("tier")}?.sorted()
        assertEquals(listOf(2,3,3),choose())
        items[2].put("gift",9047);assertEquals(listOf(2,2,4),choose())
        panel.put("poolIds",JSONArray());assertNull(choose())
    }
    @Test fun staleOrPartialFramesCannotSkipTransitionSettle(){
        val raw=JSONObject().put("generation",12).put("pid",2).put("status","observing")
            .put("capturedElapsed",2040).put("receivedElapsed",2060)
        val f=CruiseFrame(2,12,2060,640,360,listOf(CruiseControl(9,"a",emptyList(),10.0,20.0)),"shop",raw)
        assertTrue(CruisePacing.settled(f,11,2000,2060))
        assertFalse(CruisePacing.settled(f,12,2000,2060))
        assertFalse(CruisePacing.settled(f,11,2040,2060))
        raw.put("truncated",true)
        assertFalse(CruisePacing.settled(f,11,2000,2060))
    }
    @Test fun completeIdentityRefreshCanAddNewActorsButRejectsMisassignedIds(){
        val input=JSONObject()
        fun add(id:Int,sinner:Int){input.put(id.toString(),JSONObject().put("sinnerId",sinner).put("name","新成员$id"))}
        (1..12).forEach{add((100+it)*100+1,it)}
        add(10399,3)
        assertEquals(13,CruiseIdentityIndex.compact(input).length())
        add(10399,4)
        assertThrows(IllegalArgumentException::class.java){CruiseIdentityIndex.compact(input)}
        System.getenv("BYBUS_ACTOR_DATA")?.let{
            val data=JSONObject(java.io.File(it).readText())
            assertEquals(data.length(),CruiseIdentityIndex.compact(data).length())
        }
    }
}
