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
}
