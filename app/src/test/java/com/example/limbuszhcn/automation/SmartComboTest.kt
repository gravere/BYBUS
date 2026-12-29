package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusEgoInput
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SmartComboTest {
    private val enabled=SmartPolicy(enabled=true)
    private val options=CruiseBattleOptions(smart=enabled,egoRules=listOf(
        CruiseEgoRule(10212,20211,toTurn=2,maxUses=2,shortage=CruiseEgoShortage.Retry)))
    private fun skill(base:Int,coins:Int=1,step:Int=2,weight:Int=1)=JSONObject().put("id",9).put("skill",1021201)
        .put("power",base).put("coins",coins).put("scale",step).put("weight",weight)
    private fun ready(after:Int,card:JSONObject)=JSONObject().put("known",true)
        .put("available",true).put("sanityAfter",after).put("friendlyFire",false).put("roll",card)
    private fun scene(stage:String="MIRROR_DUNGEON")=JSONObject().apply {
        val row=JSONObject().put("unit",23).put("identity",10212).put("action",41).put("playable",true)
            .put("picked",9).put("hand",JSONArray().put(skill(6))).put("incoming",0)
            .put("hp",90).put("targetHp",104).put("sanity",45).put("egos",JSONArray().put(20211))
        put("stageType",stage);put("focused",false);put("enemyCount",4);put("waves",1)
        put("defenseSlots",JSONArray().put(row));put("defenseComplete",true);put("slotCount",1)
        put("turnKnown",true);put("round",1);put("selectedAll",true);put("tactics",true);put("active",true)
        put("controllerId",22)
        val card=JSONObject().put("id",20211).put("awakening",ready(30,skill(6,1,5).put("noDuel",true)))
            .put("overclock",ready(8,skill(16,3,-3,7).put("allyRisk",true))
                .put("stable",true).put("confirmedSolo",true).put("friendlyFire",true))
        val slot=JSONObject().put("action",41).put("identity",10212).put("selected",0)
            .put("holdMs",850).put("portrait",7).put("candidates",JSONArray().put(card))
        put("ego",JSONObject().put("slots",JSONArray().put(slot)).put("theme",222))
    }
    private fun candidate(b:JSONObject)=b.getJSONObject("ego").getJSONArray("slots").getJSONObject(0)
        .getJSONArray("candidates").getJSONObject(0)
    private fun row(b:JSONObject)=b.getJSONArray("defenseSlots").getJSONObject(0)
    private fun pick(b:JSONObject,opts:CruiseBattleOptions=options)=
        SmartCombo.choose(b,opts,0,JSONObject(),JSONObject(),null)
    @Test fun overclockForOneRequiresLiveProofAndRoundTrips() {
        val policy=enabled.copy(rules=enabled.rules.map{if(it.family in setOf(SmartFamily.Solo,SmartFamily.Rabbit))it.copy(soloUnstable=true) else it})
        assertEquals(policy,SmartRuleShare.preview(SmartRuleShare.export(policy),enabled))
        val b=scene()
        val over=candidate(b).getJSONObject("overclock").put("stable",false).put("available",false)
            .put("unstableAvailable",true).put("resourceAvailable",false)
        val selected=pick(b,options.copy(smart=policy))!!
        assertEquals("UnstableOverclock",LimbusEgoInput.resolveMode(candidate(b),selected.rule.json()))
        val manual=CruiseEgoRule(10212,20211,mode=CruiseEgoMode.StableOverclock,soloUnstable=true)
        assertEquals(manual,CruiseEgoRule.parse(manual.json()))
        assertEquals("UnstableOverclock",LimbusEgoInput.resolveMode(candidate(b),manual.json()))
        val intent=JSONObject().put("rule",0).put("mode","UnstableOverclock").put("action",41)
        val state=JSONObject().put("egoIntent",intent).put("battleOptions",CruiseBattleOptions(egoRules=listOf(manual)).json())
        val request=JSONObject().put("purpose","battle_ego_open").put("battleRound",1).put("battleController",22).put("control",7).put("holdMs",850)
        assertTrue(LimbusEgoInput.allowed(state,JSONObject().put("battle",b),request))
        over.remove("confirmedSolo")
        assertFalse(LimbusEgoInput.allowed(state,JSONObject().put("battle",b),request))
        assertFalse(CruiseEgo.usable(candidate(b),manual))
        over.put("confirmedSolo",true).put("sanityAfter",-1)
        assertFalse(CruiseEgo.usable(candidate(b),manual))
        over.put("sanityAfter",8).put("unstableAvailable",false)
        assertFalse(CruiseEgo.usable(candidate(b),manual))
        over.put("available",true).put("stable",true).put("friendlyFire",false)
        assertEquals("StableOverclock",LimbusEgoInput.resolveMode(candidate(b),manual.json()))
    }
    @Test fun ryoshuEvaluatesEquippedCardsAndHonorsLimitAndEvade() {
        val policy=enabled.copy(rules=enabled.rules.map{if(it.family==SmartFamily.Solo)it.copy(soloUnstable=true) else it})
        val b=scene().put("round",2)
        row(b).put("identity",10415).put("egos",JSONArray(listOf(20401,20409)))
        b.getJSONObject("ego").getJSONArray("slots").getJSONObject(0).put("identity",10415)
        candidate(b).put("id",20409).getJSONObject("overclock").put("stable",false).put("available",false).put("unstableAvailable",true)
        val s=JSONObject()
        assertFalse(SmartBattle.prepareEgos(s,b,CruiseBattleOptions(smart=enabled)))
        assertTrue(SmartBattle.prepareEgos(s,b,CruiseBattleOptions(smart=policy)))
        val opts=CruiseBattleOptions.parse(s.getJSONObject("battleOptions"))
        assertEquals(20409,pick(b,opts)!!.rule.ego)
        assertNull(SmartCombo.choose(b,opts,0,JSONObject().put("0",1),JSONObject(),null))
        row(b).put("selectedDefense",true)
        assertNull(pick(b,opts))
        row(b).put("selectedDefense",false).getJSONArray("hand").getJSONObject(0).put("skill",1041507)
        assertNull(pick(b,opts))
    }
    @Test fun soloDeploymentIsOptInAndRequiresCurrentMirrorStockAndSingleSafeWave() {
        val m=JSONObject().put("ordinaryNode",true).put("hasBoss",false).put("waveCount",1)
            .put("rabbitHp",9000).put("rabbitSp",45).put("hollowStock",JSONArray(listOf(3,6,3)))
        val faust=JSONObject().put("identity",10212).put("blocked",false).put("egos",JSONArray(listOf(20211)))
        val defaults=CruiseBattleOptions(smart=SmartPolicy(enabled=true))
        val rules=defaults.smart.rules.map{if(it.family==SmartFamily.Rabbit)it.copy(rabbitSprint=true) else it}
        val opts=CruiseBattleOptions.parse(defaults.copy(smart=SmartPolicy(true,rules)).json())
        assertFalse(SmartCombo.singleStarter(m,faust,defaults))
        assertTrue(SmartCombo.singleStarter(m,faust,opts))
        for((key,bad) in listOf("hasBoss" to true,"ordinaryNode" to false,"waveCount" to 2,
            "rabbitHp" to 8499,"rabbitSp" to 37,"hollowStock" to JSONArray(listOf(3,5,3)))) {
            assertFalse(SmartCombo.singleStarter(JSONObject(m.toString()).put(key,bad),faust,opts))
            assertFalse(SmartCombo.singleStarter(JSONObject(m.toString()).apply{remove(key)},faust,opts))
        }
        assertFalse(SmartCombo.singleStarter(m,faust.put("egos",JSONArray()),opts))
    }

    @Test fun tabletHollowHealthAndAutoOrdersUseTheLiveUnitsAndDoNotMaskCustomOrders() {
        // Captured on floor five of the zero-observation trial. Old builds
        // compared hp=10000 with 85..100 and rejected even a full-health unit.
        val formation=JSONObject().put("ordinaryNode",true).put("hasBoss",false).put("waveCount",1)
            .put("rabbitHp",10000).put("rabbitSp",45).put("hollowStock",JSONArray(listOf(22,83,17)))
        val faust=JSONObject().put("identity",10212).put("blocked",false).put("egos",JSONArray(listOf(20211)))
        val rules=enabled.rules.map{if(it.family==SmartFamily.Rabbit)it.copy(rabbitSprint=true,to=3,venue=SmartVenue.Mirror) else it}
        val s=JSONObject().put("battleOptions",options.copy(smart=SmartPolicy(true,rules)).json())
        assertFalse(SmartCombo.singleStarter(formation,faust,SmartBattle.explicit(s)))
        s.put("smartGenerated",1)
        val auto=SmartBattle.explicit(s)
        for(hp in listOf(10000,9999,8500))assertTrue(SmartCombo.singleStarter(formation.put("rabbitHp",hp),faust,auto))
        for(hp in listOf(8499,100,0,-1,10001))assertFalse(SmartCombo.singleStarter(formation.put("rabbitHp",hp),faust,auto))
    }

    @Test fun mirrorSoloCanPreferStableEvenWithActualClashButNotWithGreenCoin() {
        val battle=scene()
        val hit=skill(3).put("action",12).put("sanity",0).put("duel",true).put("clashing",true)
        row(battle).put("targetAction",12).put("incoming",1).put("threats",JSONArray().put(hit))
        val chosen=requireNotNull(pick(battle))
        assertTrue(chosen.rule.soloOnly)
        assertEquals(CruiseEgoMode.StableOverclock,chosen.rule.mode)
        assertFalse(chosen.rule.allowFriendlyFire||chosen.rule.allowUnstableOverclock)
        assertEquals(chosen.rule,CruiseEgoRule.parse(chosen.rule.json()))
        hit.put("grades",JSONArray().put(99))
        assertNull(pick(battle))
    }
    @Test fun activeStageOverridesSavedMirrorAndSingleTargetAndLowResources() {
        val battle=scene()
        assertTrue(pick(battle)!!.rule.soloOnly)
        for(type in listOf("NORMAL_BATTLE","STORY_DUNGEON","EXP_DUNGEON","STORY_MIRROR_DUNGEON","NONE","")) {
            battle.put("stageType",type)
            assertNull(pick(battle))
        }
        assertNull(pick(scene().put("enemyCount",1)))
        val empty=scene()
        for(kind in listOf("awakening","overclock"))candidate(empty).getJSONObject(kind).put("available",false).put("resourceAvailable",false)
        assertNull(pick(empty))
        assertNull(pick(scene().also{row(it).put("selectedDefense",true)}))
        assertNull(pick(scene().also{row(it).put("hand",JSONArray().put(skill(80,2,7,7)))}))
    }
    @Test fun storyCanUseSafeWideAwakeningButReservesForNextWave() {
        val b=scene("NORMAL_BATTLE")
        candidate(b).getJSONObject("awakening").put("roll",skill(12,2,3,7))
        assertEquals(CruiseEgoMode.Awakening,pick(b)!!.rule.mode)
        assertNull(pick(b.put("waves",2).put("waveIndex",0)))
        assertNotNull(pick(b.put("waveIndex",1)))
        candidate(b).getJSONObject("awakening").put("sanityAfter",1)
        assertNull(pick(b))
    }
    @Test fun soloProofRecheckedEvenAfterCardChosen() {
        val b=scene()
        val card=candidate(b)
        val rule=pick(b)!!.rule
        assertTrue(CruiseEgo.usable(card,rule))
        val over=card.getJSONObject("overclock")
        over.remove("confirmedSolo")
        assertFalse(CruiseEgo.usable(card,rule))
        assertFalse(pick(b)?.rule?.soloOnly==true)
        over.put("confirmedSolo",true).put("stable",false).put("unstableAvailable",true)
        assertFalse(CruiseEgo.usable(card,rule))
        over.put("stable",true).put("sanityAfter",-1)
        assertFalse(CruiseEgo.usable(card,rule))
        val other=JSONObject(row(b).toString()).put("unit",66).put("action",44).put("identity",10103)
        b.getJSONArray("defenseSlots").put(other);b.put("slotCount",2)
        over.put("sanityAfter",30)
        assertFalse(pick(b)?.rule?.soloOnly==true)
    }
    @Test fun dispatchUsesOriginalSlotAndLiveProof() {
        val b=scene()
        val f=CruiseFrame(5,1,1000,1200,800,listOf(
            CruiseControl(7,"Battle/Portrait",emptyList(),100.0,100.0,"battle_defense_portrait")
        ),"battle",JSONObject().put("battle",b))
        val s=JSONObject().put("battleOptions",options.json()).put("smartGenerated",1)
        val opening=CruiseEgo.next(s,f,1010)
        assertEquals("battle_ego_open",opening.action?.purpose)
        assertEquals("StableOverclock",s.getJSONObject("egoIntent").getString("mode"))
        val request=JSONObject().put("purpose","battle_ego_open").put("control",7)
            .put("holdMs",850).put("battleController",22).put("battleRound",1)
        assertTrue(LimbusEgoInput.allowed(s,f.raw,request))
        candidate(b).getJSONObject("overclock").remove("confirmedSolo")
        assertFalse(LimbusEgoInput.allowed(s,f.raw,request))
        SmartBattle.finished(s)
        assertEquals(0,SmartBattle.explicit(s).egoRules.size)
    }
    @Test fun noCandidateIfNoEquippedHollowOrExistingManualOrder() {
        val b=scene()
        val s=JSONObject()
        row(b).put("egos",JSONArray().put(20201))
        assertFalse(SmartBattle.prepareEgos(s,b,options.copy(egoRules=emptyList())))
        assertNull(pick(b.also{candidate(it).put("id",20201)}))
        assertFalse(SmartBattle.prepareEgos(s,scene(),options))
        assertNull(SmartCombo.choose(scene(),options,0,JSONObject().put("0",2),JSONObject(),null))
        val top=SmartRule(identity=10212,move=SmartMove.Keep)
        assertNull(pick(scene(),options.copy(smart=enabled.copy(rules=listOf(top)+enabled.rules))))
    }
    @Test fun explicitEgoReservesOneUsableSlotAndIgnoresStaleMirrorTheme() {
        val b=scene()
        val f=CruiseFrame(5,1,1000,1200,800,emptyList(),"battle",JSONObject().put("battle",b))
        val s=JSONObject().put("battleOptions",options.copy(egoRules=listOf(
            options.egoRules.single().copy(themes=setOf(222)))).json())
        assertEquals(setOf(41),SmartBattle.reserved(s,f,b))
        b.put("stageType","NORMAL_BATTLE")
        assertTrue(SmartBattle.reserved(s,f,b).isEmpty())
        b.put("stageType","MIRROR_DUNGEON")
        candidate(b).getJSONObject("awakening").put("available",false)
        assertTrue(SmartBattle.reserved(s,f,b).isEmpty())
    }
    @Test fun venueAndOptOutArePerRuleAndRoundTrip() {
        val rules=enabled.rules.map{if(it.family==SmartFamily.Rabbit)it.copy(soloBurst=false,venue=SmartVenue.Mirror) else it}
        val adjusted=options.copy(smart=enabled.copy(rules=rules))
        assertEquals(adjusted,CruiseBattleOptions.parse(adjusted.json()))
        assertFalse(pick(scene(),adjusted)?.rule?.soloOnly==true)
        val t=scene("EXP_DUNGEON")
        assertFalse(SmartVenue.Mirror.accepts(t))
        assertTrue(SmartVenue.Daily.accepts(t)&&SmartVenue.Outside.accepts(t))
        assertFalse(SmartVenue.Outside.accepts(JSONObject()))
        val scoped=SmartPolicy(true,listOf(SmartRule(move=SmartMove.Defense,venue=SmartVenue.Mirror)))
        assertEquals(1,SmartPlanner.plan(scene(),scoped).size)
        assertTrue(SmartPlanner.plan(t,scoped).isEmpty())
    }
    @Test fun fixedGuardsTakeOneTurnAndNeverSpendSoloBudgetOnMultipleActors() {
        val opts=CruiseBattleOptions(soloDefenseTurns=2,smart=enabled)
        assertEquals(0,opts.turnPolicy().rules.single{it.family==SmartFamily.Solo}.threshold)
        assertEquals(1,opts.smart.rules.single{it.family==SmartFamily.Solo}.threshold)
        val b=scene()
        row(b).put("portrait",7)
        val f=CruiseFrame(5,1,1000,1200,800,listOf(
            CruiseControl(7,"Battle/Portrait",emptyList(),100.0,100.0,"battle_defense_portrait"),
            CruiseControl(8,"Battle/Win",emptyList(),100.0,100.0,"battle_winrate")),
            "battle",JSONObject().put("battle",b))
        val s=JSONObject().put("battleOptions",opts.json()).put("status","running")
        assertEquals("battle_defense",CruiseBattle.next(s,f,1000)?.purpose)
        assertFalse(s.has("egoIntent")||s.has("smartHand"))
        val other=JSONObject(row(b).toString()).put("unit",123).put("action",55)
        b.getJSONArray("defenseSlots").put(other);b.put("slotCount",2)
        assertFalse(CruiseDefense.next(s,f,1050).handled)
        assertEquals("running",s.getString("status"))
        assertEquals(0,s.optInt("soloDefenseUsed"))
    }

    @Test fun equippedPairHealsCanRescueAnAllyInMappingWithoutRecommendingALockedCard(){
        for(code in listOf(21004,21109,20807,20907,20908,20909)){
            val identity=(code/100-100)*100+11
            val b=scene("BOSS_RAID").put("focused",true).put("slotCount",2)
            val team=b.getJSONArray("defenseSlots")
            team.getJSONObject(0).put("identity",identity).put("maxHp",100).put("targetAction",771)
                .put("egos",JSONArray().put(code))
            team.put(JSONObject().put("unit",25).put("identity",10415).put("hp",37).put("maxHp",100))
            val slot=b.getJSONObject("ego").getJSONArray("slots").getJSONObject(0).put("identity",identity)
            val card=slot.getJSONArray("candidates").getJSONObject(0).put("id",code)
            val mode=ready(30,skill(13));card.put("awakening",mode)
            val opt=enabled.copy(rules=enabled.rules.map{if(it.family==SmartFamily.Response)it.copy(recoveryEgo=true)else it})
            val state=JSONObject()
            assertTrue(SmartBattle.prepareEgos(state,b,options.copy(smart=opt,egoRules=emptyList())))
            val now=CruiseBattleOptions.parse(state.getJSONObject("battleOptions"))
            fun pick()=SmartCombo.choose(b,now,0,JSONObject(),JSONObject(),null)
            assertEquals(code,pick()?.rule?.ego)
            mode.put("available",false)
            assertNull(pick())
        }
    }
    @Test fun mappingSustainIsOptInAndMustRecheckTheLiveCastAndAlly() {
        val b=scene("BOSS_RAID").put("focused",true).put("slotCount",2)
        val team=b.getJSONArray("defenseSlots")
        val caster=team.getJSONObject(0).put("maxHp",100).put("targetAction",771)
            .put("egos",JSONArray().put(20202))
        val ally=JSONObject().put("unit",25).put("identity",10415).put("hp",37).put("maxHp",100)
        team.put(ally)
        val card=b.getJSONObject("ego").getJSONArray("slots").getJSONObject(0)
            .getJSONArray("candidates").getJSONObject(0).put("id",20202)
        card.put("awakening",ready(30,skill(13)))
        val enabled=this.enabled.copy(rules=this.enabled.rules.map{if(it.family==SmartFamily.Response)it.copy(recoveryEgo=true)else it})
        val state=JSONObject()
        assertFalse(SmartBattle.prepareEgos(state,b,options.copy(egoRules=emptyList())))
        assertFalse(SmartBattle.prepareEgos(state,b,options.copy(smart=enabled)))
        assertTrue(SmartBattle.prepareEgos(state,b,options.copy(smart=enabled,egoRules=emptyList())))
        val now=CruiseBattleOptions.parse(state.getJSONObject("battleOptions"))
        fun pick()=SmartCombo.choose(b,now,0,JSONObject(),JSONObject(),null)
        assertEquals(20202,pick()?.rule?.ego)
        assertTrue(SmartBattle.explicit(state).egoRules.isEmpty())
        assertFalse(SmartBattle.prepareEgos(state,b,now))
        ally.put("hp",85);assertNull(pick())
        ally.put("hp",27)
        caster.put("selectedDefense",true);assertNull(pick())
        caster.put("selectedDefense",false)
        val live=card.getJSONObject("awakening")
        live.put("available",false);assertNull(pick())
        live.put("available",true).put("friendlyFire",true);assertNull(pick())
        live.put("friendlyFire",false).put("sanityAfter",9);assertNull(pick())
        live.put("sanityAfter",20)
        assertNotNull(pick())
        b.put("stageType","MIRROR_DUNGEON");assertNull(pick())
    }
}
