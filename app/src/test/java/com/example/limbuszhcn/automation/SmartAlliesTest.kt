package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SmartAlliesTest {
    private val base=standardRules.single{it.family==SmartFamily.Allies}
    private fun card(skill:Int,color:Int,power:Int=10)=JSONObject().put("id",skill+3000000)
        .put("skill",skill).put("tier",skill%100).put("color",color).put("power",power)
        .put("scale",1).put("coins",1).put("duel",true)
    private fun unit(id:Int,vararg cards:JSONObject)=JSONObject()
        .put("identity",id).put("unit",id+10).put("action",id+20)
        .put("picked",cards[0].getInt("id")).put("hand",JSONArray(cards.toList()))
        .put("playable",true).put("hp",100).put("maxHp",100).put("sanity",20)
        .put("speed",4).put("targetUnit",53).put("targetAction",59).put("targetHp",200)
        .put("incoming",0).put("effects",JSONArray())
    private fun game(vararg units:JSONObject)=JSONObject().put("round",1).put("tactics",true)
        .put("turnKnown",true).put("focused",true).put("defenseComplete",true)
        .put("slotCount",units.size).put("defenseSlots",JSONArray(units.toList()))
    private fun select(vararg units:JSONObject,rule:SmartRule=base)=
        SmartPlanner.plan(game(*units),SmartPolicy(true,listOf(rule))).map{it.skill}
    private fun buff(slot:JSONObject,key:String,n:Int=1):JSONObject {
        slot.getJSONArray("effects").put(JSONObject().put("key",key).put("turn",n))
        return slot
    }
    private fun don()=unit(10316,card(1031601,3),card(1031603,6))
    private fun sin()=unit(11017,card(1101701,4),card(1101703,6))
    @Test fun wedgeNeedsBothActualPartnersAndMatchingCards() {
        assertEquals(listOf(1031603,1101703),select(don(),sin()))
        assertTrue(select(don(),sin(),rule=base.copy(offices=false)).isEmpty())
        assertTrue(select(don(),don().put("action",12)).isEmpty())
        assertTrue(select(don(),sin().put("playable",false)).isEmpty())
        assertTrue(select(don(),unit(11009,card(1100901,6))).isEmpty())
        assertTrue(select(don(),sin().put("selectedDefense",true)).isEmpty())
        assertTrue(select(don(),unit(11017,card(1101701,4))).isEmpty())
        assertTrue(select(don(),sin().put("targetAction",0)).isEmpty())
    }
    @Test fun twoOfficeLeadsAlsoInteractAcrossOffices() {
        val outis=unit(11116,card(1111601,2))
        val greg=unit(11216,card(1121601,3),card(1121605,1))
        assertEquals(listOf(1121605),select(greg,outis))
        val faust=unit(10216,card(1021601,6),card(1021603,1))
        assertEquals(listOf(1021603,1121605),select(faust,greg))
        assertTrue(select(faust,outis).isEmpty())
    }
    @Test fun noirRecipientMustReallyBeNoir() {
        val captain=unit(10315,card(1031501,6),card(1031503,3))
        assertEquals(listOf(1031503),select(captain,unit(10416,card(1041601,7))))
        assertTrue(select(captain,unit(10816,card(1081601,1))).isEmpty())
        assertTrue(select(captain,unit(10416,card(1041601,7)),rule=base.copy(houses=false)).isEmpty())
    }
    @Test fun rougeWeavingUsesLiveLinkAndActualLust() {
        val greg=unit(11217,card(1121702,2),card(1121703,2))
        val heath=unit(10717,card(1071703,1),card(1071702,2,6))
        assertTrue(select(greg,heath).isEmpty())
        assertEquals(listOf(1121703,1071702),select(greg,buff(heath,"RougeGregLink")))
        assertEquals(listOf(1121703),select(greg,heath.put("hp",20)))
        assertTrue(select(greg,heath,rule=base.copy(houses=false)).isEmpty())
    }
    @Test fun neverSelectDrainForEndangeredRedAllies() {
        val sinclair=buff(unit(11016,card(1101606,4),card(1101611,2)),"HungrySinclair",150)
        val greg=unit(11217,card(1121702,2))
        val policy=SmartPolicy(true,listOf(standardRules.single{it.family==SmartFamily.Shift}))
        fun plan()=SmartPlanner.plan(game(sinclair,greg),policy)
        assertEquals(1101611,plan().single().skill)
        greg.put("incoming",1)
        assertTrue(plan().isEmpty())
        greg.put("incoming",0).put("hp",40)
        assertTrue(plan().isEmpty())
        greg.put("hp",100)
        sinclair.put("effects",JSONArray())
        assertTrue(plan().isEmpty())
    }
    @Test fun fullStopNeedsTwoArmedUnitsAndNoImaginedReserve() {
        val lu=buff(unit(10611,card(1061101,3),card(1061103,6)),"Bullet",3)
        val heath=unit(10711,card(1071102,7))
        assertTrue(select(lu,heath).isEmpty())
        assertTrue(select(lu,buff(heath,"Bullet",0)).isEmpty())
        assertEquals(listOf(1061103),select(lu,buff(unit(10711,card(1071102,7)),"Bullet",3)))
    }
    @Test fun molarAndSevenOnlyHandOffToSlowerAllyOnSameEnemy() {
        val fast=unit(11007,card(1100701,2),card(1100702,7)).put("speed",6)
        val slow=unit(11105,card(1110503,4))
        assertEquals(listOf(1100702),select(fast,slow))
        assertTrue(select(fast,slow,rule=base.copy(relay=false)).isEmpty())
        assertTrue(select(fast,slow.put("targetUnit",99)).isEmpty())
        assertTrue(select(fast,slow.put("targetUnit",53).put("speed",6)).isEmpty())
        assertTrue(select(fast,slow.put("speed",7)).isEmpty())
        assertTrue(select(fast,slow.put("speed",3).put("unit",fast.getInt("unit"))).isEmpty())
        val h=unit(10706,card(1070601,5),card(1070602,4)).put("speed",6)
        assertEquals(listOf(1070602),select(h,unit(10206,card(1020602,5))))
        assertTrue(select(h,unit(11105,card(1110503,4))).isEmpty())
    }
    @Test fun noGreenTradeOrRiskyExchangeForACombo() {
        val row=don().put("incoming",1)
        val threat=card(7,5,5).put("action",59).put("clashing",true).put("sanity",0)
        row.put("threats",JSONArray().put(threat))
        assertEquals(2,select(row,sin()).size)
        for(g in listOf(99,2)){
            threat.put("grades",JSONArray().put(g))
            assertTrue(select(row,sin()).isEmpty())
        }
        threat.remove("grades")
        threat.put("weight",3)
        assertTrue(select(row,sin()).isEmpty())
        threat.put("weight",1).put("power",19)
        assertTrue(select(row,sin()).isEmpty())
        assertTrue(select(don().put("targetDefense",true),sin()).isEmpty())
        val d=don()
        d.getJSONArray("hand").getJSONObject(1).put("support",true)
        assertTrue(select(d,sin()).isEmpty())
    }
    @Test fun keepsEarlierPicksAndReservedEgoOutOfJointSearch() {
        val d=don();val s=sin()
        val policy=SmartPolicy(true)
        assertEquals(2,SmartPlanner.plan(game(d,s),policy).size)
        assertTrue(SmartPlanner.plan(game(d,s),policy,null,setOf(d.getInt("action"))).isEmpty())
        val keep=SmartRule(identity=10316,move=SmartMove.Keep)
        assertTrue(SmartPlanner.plan(game(d,s),SmartPolicy(true,listOf(keep,base))).isEmpty())
        val guard=keep.copy(move=SmartMove.Defense)
        assertTrue(SmartPlanner.plan(game(d,s),SmartPolicy(true,listOf(guard,base))).single().guard)
    }
    @Test fun preservesCustomTuningAndUpdatesOnlyCompleteLegacyProfiles() {
        val custom=SmartRule(identity=10201,move=SmartMove.Second)
        val p=SmartPolicy(true,listOf(custom)+standardRules.map{
            if(it.family==SmartFamily.Allies)base.copy(threshold=70,offices=false,relay=false)else it
        })
        assertEquals(p,SmartPolicy.parse(JSONObject(p.json().toString())))
        val legacy=SmartPolicy(true,p.rules.filterNot{it.family==SmartFamily.Allies})
        val updated=SmartPolicy.parse(legacy.json())
        assertEquals(custom,updated.rules.first())
        assertEquals(base,updated.rules.single{it.family==SmartFamily.Allies})
        assertEquals(listOf(custom),SmartPolicy.parse(SmartPolicy(true,listOf(custom)).json()).rules)
    }
}
