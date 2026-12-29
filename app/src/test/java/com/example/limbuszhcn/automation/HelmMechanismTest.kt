package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class HelmMechanismTest {
    private val response=standardRules.single{it.family==SmartFamily.Response}
    private val allies=standardRules.single{it.family==SmartFamily.Allies}
    private fun slot(id:Int=10316,a:Int=11,def:Int=id*100+4)=JSONObject().apply {
        put("identity",id);put("unit",id+111);put("action",a);put("hp",98);put("maxHp",100)
        put("speed",4);put("sanity",10);put("playable",true);put("incoming",0)
        put("picked",a*10+1);put("targetAction",41);put("targetUnit",510)
        put("effects",JSONArray());put("guardCard",JSONObject().put("skill",def).put("kind","EVADE"))
        put("hand",JSONArray((1..2).map{n->
            JSONObject().put("skill",id*100+n).put("id",a*10+n).put("tier",n)
                .put("duel",true).put("color",if(n==1)4 else 6).put("power",10).put("coins",1).put("scale",2)
        }))
    }
    private fun enemy(action:Int,move:Int,actor:Int=510)=JSONObject().apply{
        put("action",action);put("control",action+500);put("hp",900);put("enemyActor",actor)
        put("targetSkill",move);put("effects",JSONArray());put("speed",3)
    }
    private fun add(row:JSONObject,key:String,n:Int):JSONObject {
        row.getJSONArray("effects").put(JSONObject().put("key",key).put("stack",n).put("turn",n))
        return row
    }
    private fun board(members:List<JSONObject>,targets:List<JSONObject>)=JSONObject().apply {
        put("tactics",true);put("defenseComplete",true);put("turnKnown",true);put("round",1)
        put("stageType","BOSS_RAID");put("focused",true);put("slotCount",members.size)
        put("defenseSlots",JSONArray(members));put("defenseTargets",JSONArray(targets))
    }
    private fun attack(s:JSONObject,action:Int=41,speed:Int=4):JSONObject {
        val t=JSONObject().put("action",action).put("speed",speed).put("clashing",true)
        return s.put("incoming",1).put("threats",JSONArray().put(t))
    }
    @Test fun nightDrifterUsesRealRecipientsAndDoesNotRetargetAClash(){
        val boss=enemy(41,502107).put("recipient",700)
        val snake=enemy(45,502201,700)
        val s=slot()
        val b=board(listOf(s),listOf(boss,enemy(44,502203,620),snake))
        val p=SmartPolicy(true,listOf(response.copy(smallEvade=0)))
        val action=SmartPlanner.plan(b,p).single()
        assertEquals(45,action.target);assertEquals(1031602,action.skill)
        assertTrue(SmartPlanner.plan(b,p,held=setOf(11)).isEmpty())
        boss.remove("recipient")
        assertEquals(0,SmartPlanner.plan(b,p).single().target)
        add(snake,"Vulnerable",5)
        assertEquals(45,SmartPlanner.plan(b,p).single().target)
        attack(s)
        assertTrue(SmartPlanner.plan(b,p).isEmpty())
    }
    @Test fun improveAFavorableMappingClashWithoutChangingTheCoveredTarget() {
        val s=attack(slot())
        val threat=s.getJSONArray("threats").getJSONObject(0)
        threat.put("duel",true).put("power",2).put("coins",1).put("scale",1).put("sanity",0)
        val boss=enemy(41,502107).put("recipient",700)
        val snake=enemy(45,502201,700)
        val b=board(listOf(s),listOf(boss,snake))
        val policy=SmartPolicy(true,listOf(response.copy(smallEvade=0)))
        val action=SmartPlanner.plan(b,policy).single()
        assertEquals(0,action.target)
        assertEquals(1031602,action.skill)
        threat.put("power",30)
        assertTrue(SmartPlanner.plan(b,policy).isEmpty())
        s.put("incoming",2)
        assertTrue(SmartPlanner.plan(b,policy).none{it.target==45})
    }
    @Test fun phaseAndSceneChangesNeverCarryAStaleOverride(){
        val s=slot()
        val boss=enemy(41,502306)
        val b=board(listOf(s),listOf(boss))
        s.put("picked",112)
        val p=SmartPolicy(true,listOf(response))
        assertEquals(1031601,SmartPlanner.plan(b,p).single().skill)
        boss.put("targetSkill",502305)
        assertEquals(HelmMapping.Phase.Duel,HelmMapping.read(b,listOf(boss),listOf(s),emptySet())?.phase)
        val proof=HelmMapping.receipt(b,listOf(s),0)
        assertTrue(proof.contains("mapping=Duel"))
        assertTrue(proof.contains("skills=502305"))
        assertFalse(proof.contains("10316"))
        assertTrue(SmartPlanner.plan(b,p.copy(rules=listOf(response.copy(raidMechanics=false)))).isEmpty())
        for(stage in listOf("RAILWAY_DUNGEON","EXP_DUNGEON","NORMAL_BATTLE","MIRROR_DUNGEON","UNKNOWN")){
            b.put("stageType",stage)
            assertEquals("",HelmMapping.receipt(b,listOf(s),0))
            assertTrue(stage,SmartPlanner.plan(b,p).isEmpty())
        }
    }
    @Test fun conditionalAttackAndExplicitGuardOutrankRaidScoring(){
        val s=slot()
        val b=board(listOf(s),listOf(enemy(41,502107)))
        assertTrue(SmartPlanner.plan(b,SmartPolicy(true,listOf(SmartRule(10316,SmartMove.First),response))).isEmpty())
        assertTrue(SmartPlanner.plan(b,SmartPolicy(true,listOf(SmartRule(10316,SmartMove.Defense),response))).single().guard)
    }
    @Test fun eachEvadeFollowsItsOwnThreatAndCanBeDisabled(){
        val a=attack(slot(10316),41,3)
        val b=attack(slot(11017,12),42,7).put("targetAction",42)
        val game=board(listOf(a,b),listOf(enemy(41,9),enemy(42,10)))
        fun selected(r:SmartRule)=SmartPlanner.plan(game,SmartPolicy(true,listOf(r)))
        assertTrue(selected(response).isEmpty())
        val enabled=response.copy(smallEvade=2)
        assertEquals(mapOf(11 to 41,12 to 42),selected(enabled).associate{it.action to it.target})
        assertTrue(selected(enabled.copy(evadeOpening=false)).isEmpty())
        a.put("selectedDefense",true)
        assertEquals(12,selected(enabled).single().action)
    }
    @Test fun dawnAndWedgeConversionsNeedTheCorrectBuffGuardAndCurrentTarget(){
        val s=attack(add(slot(10216),"StigmaWorkshopCelloCaseTest",30))
        val other=slot(10216,14)
        val target=enemy(41,5)
        val b=board(listOf(s,other),listOf(target))
        val p=SmartPolicy(true,listOf(allies))
        assertTrue(SmartPlanner.plan(b,p).isEmpty())
        add(s,"StigmaWorkshopCelloCaseTwo",30)
        assertTrue(SmartPlanner.plan(b,p).single().guard)
        add(s,"CaseOverheating",1)
        assertTrue(SmartPlanner.plan(b,p).isEmpty())
        val w=slot()
        add(target,"WedgeMarkGreen",4)
        val wedge=board(listOf(w),listOf(target))
        assertTrue(SmartPlanner.plan(wedge,p).single().guard)
        w.getJSONObject("guardCard").put("skill",1031504)
        assertTrue(SmartPlanner.plan(wedge,p).isEmpty())
    }
    @Test fun meterAndStatusTogglesRoundTripThroughRealRules(){
        val policy=SmartPolicy(true,listOf(response.copy(raidMechanics=false,smallEvade=3,evadeOpening=false),
            allies.copy(techniques=false,retreat=true,avoidSurge=true,avoidExplosion=true,conserveStacks=true)))
        assertEquals(policy,SmartPolicy.parse(policy.json()))
        assertThrows(IllegalArgumentException::class.java){response.copy(smallEvade=4)}
    }

    @Test fun preparationNeedsLiveResourcesAnUncontestedSlotAndRealReserve() {
        val ally=attack(slot(10911,21),42)
        val enemy=enemy(41,502302)
        val order=listOf(ally)
        fun pick(self:JSONObject,reserves:Int=-1,rule:SmartRule=allies):SmartEncounter.Choice? {
            val agent=HelmTechniques(order+self,listOf(enemy),emptySet(),SmartSkillBook.current,reserves)
            val hand=SmartPlanner.rows(self.optJSONArray("hand"))
            return agent.joint(self,hand,hand.first(),rule)
        }
        val x=slot(11113)
        assertTrue(pick(x)?.defend==true)
        add(x,"TimeRentalTwoPersonality",1)
        assertNull(pick(x))
        val y=add(slot(10910),"DevyatDimensionalSack",30)
        assertNull(pick(y,1))
        assertNull(pick(y,0,allies.copy(retreat=true)))
        assertTrue(pick(y,1,allies.copy(retreat=true))?.defend==true)
        val z=slot(10211)
        assertNull(pick(z))
        add(z,"Combustion",28)
        assertTrue(pick(z)?.defend==true)
        z.put("incoming",1)
        assertNull(pick(z))
        val u=slot(10310)
        assertNull(pick(u))
        add(u,"BloodDinner",50)
        assertTrue(pick(u)?.defend==true)
        enemy.put("hp",1)
        assertNull(pick(u))
    }
}
