package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SmartEncounterTest {
    private val policy=SmartPolicy(true)
    private val clash=CruiseSmartClash
    private fun roll(power:Int,scale:Int=0,count:Int=1,grade:Int=1)=JSONObject()
        .put("power",power).put("scale",scale).put("coins",count).put("sanity",0)
        .put("grades",JSONArray(List(count){grade}))
    private fun card(id:Int,power:Int,scale:Int=0,count:Int=1)=roll(power,scale,count)
        .put("id",id).put("skill",500+id).put("tier",1)
    private fun attack(id:Int,power:Int,grade:Int=1)=roll(power,0,1,grade)
        .put("action",id).put("duel",true).put("redirect",true).put("speed",3)
    private fun slot(id:Int,vararg threats:JSONObject)=JSONObject().apply{
        put("action",id);put("unit",id);put("identity",11299-id);put("hp",60);put("maxHp",100)
        put("sanity",0);put("playable",true);put("incoming",threats.size)
        put("threats",JSONArray(threats.toList()));put("speed",6);put("picked",10*id)
        put("targetAction",threats.firstOrNull()?.getInt("action")?:88)
        put("hand",JSONArray(listOf(card(10*id,6),card(10*id+1,16))))
    }
    private fun board(vararg slots:JSONObject)=JSONObject().put("active",true).put("turnKnown",true)
        .put("round",1).put("tactics",true).put("defenseComplete",true).put("slotCount",slots.size)
        .put("defenseSlots",JSONArray(slots.toList()))
    @Test fun multiClashAccountsForLostCoinsTiesAndLevels(){
        // To win, the one-coin card must win both rolls. The first opposing
        // roll is 1, 2, or 3. A one-coin card rolling 0 or 4 wins 1/2 twice.
        val c=roll(0,4);val enemy=roll(1,1,2)
        assertEquals(.25,clash.estimate(c,0,enemy)!!,1e-8)
        assertEquals(.75,clash.estimate(enemy,0,c)!!,1e-8)
        assertNull(clash.estimate(roll(4),0,roll(4)))
        assertEquals(1.0,clash.estimate(roll(4).put("offense",9),0,roll(5).put("offense",3))!!,1e-8)
        assertTrue(clash.estimate(roll(8,-5),-40,roll(5))!!>clash.estimate(roll(8,-5),40,roll(5))!!)
        assertNull(clash.estimate(roll(0,2,13),0,enemy))
        assertNull(clash.estimate(c,0,roll(6,2,2).put("scales",JSONArray(listOf(2)))))
    }
    @Test fun excisionSuppressesRedInsuranceButPersistsOnLoss(){
        val red=roll(6,2,1,2);val green=roll(13,1,1,99)
        assertTrue(clash.forecast(red,0,roll(13))!!.outgoing>0)
        assertEquals(0.0,clash.forecast(red,0,green)!!.outgoing,.0001)
        assertTrue(clash.forecast(roll(16),0,green)!!.incoming>=13)
        assertEquals(0.0,clash.forecast(roll(16,0,1,99),0,red)!!.incoming,.0001)
        assertTrue(clash.green(roll(5,1,2).put("grades",JSONArray(listOf(2,99)))))
        assertNull(clash.forecast(red,0,roll(6,2,1,77)))
    }
    @Test fun dangerGoesBeforeSynergyWithoutTeamOrBossList(){
        val one=slot(1,attack(60,12,99))
        val move=SmartPlanner.plan(board(one),policy).single()
        assertEquals(11,move.control)
        assertEquals(SmartFamily.Response.title,move.source)
        val keep=policy.copy(rules=listOf(SmartRule(move=SmartMove.Keep,threat=SmartThreat.Green))+policy.rules)
        assertTrue(SmartPlanner.plan(board(one),keep).isEmpty())
        assertEquals(11,SmartPlanner.plan(board(slot(1,attack(60,12,2))),keep).single().control)
        one.put("playable",false)
        assertTrue(SmartPlanner.plan(board(one),policy).isEmpty())
    }
    @Test fun doNotAssumeWinningMeansSafeOrGuardWithCounter(){
        val angry=attack(60,14,99)
        val low=slot(1,angry).put("hp",12)
        val guard=roll(16).put("kind","EVADE")
        low.put("guardCard",guard)
        assertTrue(SmartPlanner.plan(board(low),policy).single().guard)
        angry.put("weight",4)
        assertFalse(SmartPlanner.plan(board(low),policy).single().guard)
        angry.put("weight",1).put("duel",false)
        assertNull(clash.estimate(card(5,30),0,angry))
        assertTrue(SmartPlanner.plan(board(low),policy).single().guard)
        guard.put("kind","COUNTER")
        assertTrue(SmartPlanner.plan(board(low),policy).isEmpty())
    }
    @Test fun realResistanceCanBeatTheLargerRawAttack(){
        val one=slot(1).put("targetHp",40)
        val hand=one.getJSONArray("hand")
        hand.getJSONObject(1).put("physicalResist",.25).put("sinResist",.25)
        assertTrue(SmartPlanner.plan(board(one),policy).isEmpty())
        hand.getJSONObject(1).put("physicalResist",2)
        assertEquals(11,SmartPlanner.plan(board(one),policy).single().control)
        one.put("targetKind","COUNTER")
        assertTrue(SmartPlanner.plan(board(one),policy).isEmpty())
        one.put("targetKind","ATTACK");hand.getJSONObject(1).put("allyRisk",true)
        assertTrue(SmartPlanner.plan(board(one),policy).isEmpty())
    }
    @Test fun assistMatchesPairsGloballyWithoutTakingOverExistingClashes(){
        val x=attack(31,5);val y=attack(32,3)
        val victim=slot(3,x,y).put("targetAction",77)
        val a=slot(1);val b=slot(2)
        fun target(action:Int,allowed:List<Int>)=JSONObject().put("action",action)
            .put("control",action+100).put("helpers",JSONArray(allowed))
        val targets=listOf(target(31,listOf(1,2)),target(32,listOf(1)))
        val all=listOf(a,b,victim)
        val pairs=SmartEncounter.cover(all,targets,listOf(a,b),65)
        assertEquals(32,pairs.getValue(1).target)
        assertEquals(31,pairs.getValue(2).target)
        val fight=board(*all.toTypedArray()).put("focused",true).put("defenseTargets",JSONArray(targets))
        assertEquals(2,SmartPlanner.plan(fight,policy).count{it.cover})
        assertEquals(0,SmartPlanner.plan(fight.put("focused",false),policy).count{it.cover})
        val pause=SmartPolicy(true,policy.rules.map{if(it.family==SmartFamily.Response)it.copy(cover=false) else it})
        assertEquals(pause,SmartPolicy.parse(pause.json()))
        assertEquals(0,SmartPlanner.plan(fight.put("focused",true),pause).count{it.cover})
        x.put("redirect",false);a.put("speed",3)
        assertTrue(SmartEncounter.cover(all,targets,listOf(a,b),65).isEmpty())
        x.put("redirect",true).put("duel",false)
        assertTrue(SmartEncounter.cover(all,targets,listOf(a,b),65).isEmpty())
        x.put("duel",true);b.put("targetAction",31)
        assertTrue(SmartEncounter.cover(all,targets,listOf(a,b),65).isEmpty())
    }
    @Test fun previousTuningRetainsItsPriorityWhenThreatAssessmentIsAdded(){
        val custom=SmartRule(11298,SmartMove.First)
        val previous=SmartPolicy(true,listOf(custom)+standardRules.filterNot{it.family==SmartFamily.Response}.map{
            if(it.family==SmartFamily.Middle)it.copy(threshold=5) else it})
        val upgraded=SmartPolicy.parse(previous.json())
        assertEquals(custom,upgraded.rules.first())
        assertEquals(5,upgraded.rules.single{it.family==SmartFamily.Middle}.threshold)
        assertEquals(SmartFamily.Response,upgraded.rules[1].family)
        assertEquals(upgraded,SmartPolicy.parse(upgraded.json()))
    }
    @Test fun editedConditionsDoNotSilentlyChangeOrMatchMissingData(){
        for((type,threat) in listOf(SmartThreat.Green to attack(60,5,99),
            SmartThreat.Area to attack(60,5).put("multi",true),
            SmartThreat.Unclashable to attack(60,5).put("duel",false),
            SmartThreat.Fixed to attack(60,5).put("redirect",false))){
            val p=SmartPolicy(true,listOf(SmartRule(move=SmartMove.Defense,threat=type)))
            assertEquals(p,SmartPolicy.parse(p.json()))
            assertTrue(SmartPlanner.plan(board(slot(1,threat)),p).single().guard)
            assertTrue(SmartPlanner.plan(board(slot(1)),p).isEmpty())
        }
    }
}
