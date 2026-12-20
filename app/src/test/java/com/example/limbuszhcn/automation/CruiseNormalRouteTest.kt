package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseNormalRouteTest {
    private fun node(id:Int,sector:Int,kind:String,vararg next:Int,shown:Boolean=true,floor:Int=2)=JSONObject()
        .put("type","Dungeon.Mirror.Map.UI.MirrorDungeonNodeUI").put("node",id).put("sector",sector)
        .put("room",id).put("encounterName",kind).put("shown",shown).put("nodeFloor",floor)
        .put("routeNext",JSONArray(next.toList()))

    @Test fun olderRabbitPresetsDoNotRestoreTheKnightOrRaiseAnObservationLimit() {
        val oldFloors=mapOf("normal:1" to listOf(1003),"normal:2" to listOf(1101),
            "normal:4" to listOf(1119),"hard:5" to listOf(1109))
        val oldCommon=listOf(1109,1112,1111,1313,1017,1102,1004,1206,1309,1312,1321)
        for (third in listOf(listOf(1306),listOf(1306,1206))) {
            val old=MirrorGuide.Rabbit.strategy().copy(floorThemes=oldFloors+("normal:3" to third),
                picks=MirrorPicks(common=oldCommon,packBudget=20,line2Only=true))
            val expected=old.copy(floorThemes=old.floorThemes+("normal:4" to listOf(1017,1313)))
            val migrated=MirrorStrategy.parse(old.json())
            assertEquals(expected,migrated)
            assertEquals(migrated,MirrorStrategy.parse(migrated.json()))
            val free=old.copy(picks=MirrorPicks())
            assertEquals(expected.copy(picks=MirrorPicks()),MirrorStrategy.parse(free.json()))
            for (manual in listOf(old.copy(guide=null,guideBattle=null,rabbitReserve=false),
                old.copy(floorThemes=mapOf("normal:4" to listOf(1119))),
                old.copy(floorThemes=old.floorThemes+("normal:2" to listOf(1004))),
                old.copy(picks=MirrorPicks(common=listOf(1119,1003))),
                old.copy(themeWeights=mapOf(1119 to 4)))) {
                assertEquals(manual.floorThemes,MirrorStrategy.parse(manual.json()).floorThemes)
            }
        }
    }

    @Test fun soloAvoidsEliteChainEvenWhenItLeadsToAnExtraEvent() {
        val nodes=listOf(node(1,1,"HARD_BATTLE",3),node(2,1,"BATTLE",4),
            node(3,2,"EVENT",4),node(4,3,"MIRROR_SHOP",5),node(5,4,"BOSS"))
        assertSame(nodes[0],CruiseNormalRoute.choose(nodes,nodes.take(2),CruiseRoute.Events,false,true))
        assertSame(nodes[1],CruiseNormalRoute.choose(nodes,nodes.take(2),CruiseRoute.Events,false,true,true))
        assertNull(CruiseNormalRoute.choose(nodes.dropLast(1),nodes.take(2),CruiseRoute.Events,false,true,true))
    }
    @Test fun soloAvoidsDenseAbnormalitiesAndExtraBattlesEvenForAnExtraEvent() {
        for(kind in listOf("HARD_AB_BATTLE","EVENT_AB_BATTLE","AB_BATTLE","BATTLE")){
            val nodes=listOf(node(1,1,kind,3),node(2,1,"BATTLE",5),node(3,2,"EVENT",4),
                node(4,3,"BATTLE",5),node(5,4,"BOSS"))
            assertSame(nodes[0],CruiseNormalRoute.choose(nodes,nodes.take(2),CruiseRoute.Events,false))
            assertSame(nodes[1],CruiseNormalRoute.choose(nodes,nodes.take(2),CruiseRoute.Events,false,true,true))
        }
    }
    @Test fun rabbitDoesNotTreatSpiralAsAnEasySingleFront(){
        val nodes=listOf(node(1,1,"HARD_AB_BATTLE",4),node(2,1,"BATTLE",3),
            node(3,2,"BATTLE",4),node(4,3,"BOSS"))
        assertSame(nodes[1],CruiseNormalRoute.choose(nodes,nodes.take(2),CruiseRoute.Events,false,true,true,1319))
        assertTrue(CruiseNormalRoute.pressure(1319,"HARD_AB_BATTLE")>2*CruiseNormalRoute.pressure(1319,"BATTLE"))
        assertSame(nodes[0],CruiseNormalRoute.choose(nodes,nodes.take(2),CruiseRoute.Short,false))
    }

    @Test fun rabbitPricesTheRevealedEncounterPoolBeforeItsNodeIcon() {
        val nodes=listOf(node(1,1,"HARD_BATTLE",3),node(2,1,"AB_BATTLE",4),
            node(3,2,"EVENT",4),node(4,3,"BOSS"))
        fun route(theme:Int,rabbit:Boolean=true)=CruiseNormalRoute.choose(nodes,nodes.take(2),
            CruiseRoute.Events,false,true,rabbit,theme)
        assertSame(nodes[1],route(1306)) // 2063327 is a 6+4, AB encounters here have four.
        assertSame(nodes[0],route(1306,false))
        assertSame(nodes[0],route(0))
        assertSame(nodes[0],route(1206))
        assertEquals(null,RabbitThemes.routePressure(999999,"BATTLE"))
        assertEquals(3,CruiseNormalRoute.pressure(1017,"BATTLE"))
        assertEquals(0,CruiseNormalRoute.pressure(1101,"BATTLE"))
        assertEquals(3,CruiseNormalRoute.pressure(1101,"HARD_BATTLE"))
        val guide=MirrorStrategy.parse(MirrorGuide.Rabbit.strategy().json())
        assertEquals(listOf(1306,1309,1312),CruiseFloorThemes.choices(guide,false,3))
        assertFalse(1206 in guide.picks.common)
        assertEquals(listOf(1017,1313),CruiseFloorThemes.choices(guide,false,4))
        val legacy=guide.copy(floorThemes=guide.floorThemes+("normal:4" to listOf(1119,1017,1313)))
        assertEquals(guide.floorThemes,MirrorStrategy.parse(legacy.json()).floorThemes)
        val manual=legacy.copy(floorThemes=mapOf("normal:4" to listOf(1119,1313)))
        assertEquals(manual.floorThemes,MirrorStrategy.parse(manual.json()).floorThemes)
        assertEquals(3,guide.themeRefreshLimit)
        assertEquals(0,guide.picks.packBudget)
        assertNull(MirrorGuide.Thrill.strategy().floorThemes["normal:3"])
    }

    private fun graph()=listOf(node(1,1,"EVENT",3),node(2,1,"BATTLE",4),node(3,2,"HARD_BATTLE",6),
        node(4,2,"EVENT",5),node(5,3,"MIRROR_SELECT_EVENT",6),node(6,4,"BOSS"))

    @Test fun eventsCountsWholeRouteInsteadOfChoosingTheNextEvent() {
        val nodes=graph()
        assertSame(nodes[1],CruiseNormalRoute.choose(nodes,nodes.take(2),CruiseRoute.Events,false))
    }

    @Test fun shopPreferenceLooksAheadAndIsIgnoredOnSkipFloors() {
        val nodes=listOf(node(1,1,"EVENT",3),node(2,1,"BATTLE",4),node(3,2,"EVENT",6),
            node(4,2,"MIRROR_SHOP",6),node(6,3,"BOSS"))
        assertSame(nodes[1],CruiseNormalRoute.choose(nodes,nodes.take(2),CruiseRoute.Shop,false))
        assertSame(nodes[0],CruiseNormalRoute.choose(nodes,nodes.take(2),CruiseRoute.Shop,true))
    }

    @Test fun reachingOneShopIsEnoughAndShortRouteAvoidsHardBattle() {
        val nodes=listOf(node(1,1,"MIRROR_SHOP",3,4),node(2,1,"EVENT",5),node(3,2,"MIRROR_SHOP",7),
            node(4,2,"EVENT",8),node(5,3,"MIRROR_SHOP",8),node(7,3,"HARD_BATTLE",8),node(8,4,"BOSS"))
        assertSame(nodes[0],CruiseNormalRoute.choose(nodes,nodes.take(2),CruiseRoute.Shop,false))
        val quick=listOf(node(10,1,"EVENT",12),node(11,1,"BATTLE",13),node(12,2,"HARD_BATTLE",14),
            node(13,2,"EVENT",14),node(14,3,"BOSS"))
        assertSame(quick[1],CruiseNormalRoute.choose(quick,quick.take(2),CruiseRoute.Short,false))
    }

    @Test fun replanningDoesNotChaseAnotherShopAlreadyVisitedOnThisFloor() {
        val visited=node(1,1,"MIRROR_SHOP",2,3).put("visited",true)
        val nodes=listOf(visited,node(2,2,"BATTLE",4),node(3,2,"EVENT",5),
            node(4,3,"MIRROR_SHOP",5),node(5,4,"BOSS"))
        val candidates=nodes.subList(1,3)
        assertSame(nodes[2],CruiseNormalRoute.choose(nodes,candidates,CruiseRoute.Shop,false))
        visited.put("nodeFloor",1)
        assertSame(nodes[1],CruiseNormalRoute.choose(nodes,candidates,CruiseRoute.Shop,false))
    }

    @Test fun battlePreferenceCountsPlainBattlesAndTieKeepsLegacyOrder() {
        val nodes=listOf(node(1,1,"BATTLE",3),node(2,1,"EVENT",4),node(3,2,"AB_BATTLE",6),
            node(4,2,"BATTLE",5),node(5,3,"BATTLE",6),node(6,4,"BOSS"))
        assertSame(nodes[1],CruiseNormalRoute.choose(nodes,nodes.take(2),CruiseRoute.Battle,false))
        val equal=listOf(node(1,1,"EVENT",3),node(2,1,"EVENT",3),node(3,2,"BOSS"))
        assertSame(equal[1],CruiseNormalRoute.choose(equal,equal.take(2).reversed(),CruiseRoute.Events,false))
    }

    @Test fun incompleteHiddenAndInvalidConnectionDataUsesFallback() {
        for(change in listOf<(List<JSONObject>)->Unit>(
            {it[2].remove("routeNext");Unit},
            {it[2].put("routeNext",JSONArray(listOf(1)));Unit},
            {it[2].put("routeNext",JSONArray(listOf(6,6)));Unit},
            {it[2].put("routeNext",JSONArray(listOf("6")));Unit},
            {it[4].put("shown",false);Unit},
            {it[4].put("nodeFloor",3);Unit},
            {it[4].put("encounterName","UNKNOWN");Unit},
            {it[5].put("encounterName","EVENT");Unit}
        )) {
            val nodes=graph()
            change(nodes)
            assertNull(CruiseNormalRoute.choose(nodes,nodes.take(2),CruiseRoute.Events,false))
        }
        val nodes=graph()
        assertNull(CruiseNormalRoute.choose(nodes+JSONObject(nodes[2].toString()),nodes.take(2),CruiseRoute.Events,false))
    }

    @Test fun plannerUsesVerifiedNormalAndHardGraphsAndNeverClicksFutureOrUnavailableNodes() {
        fun action(hard:Boolean?,planHard:Boolean=hard==true,canClickTwo:Boolean=true):Int? {
            val models=graph()
            val save=JSONObject().put("type","Dungeon.Mirror.MirrorDungeonUIManager").put("running",true).put("floor",2)
            if(hard!=null)save.put("hard",hard)
            models.take(2).forEachIndexed {i,node->node.put("next",true).put("interactable",true).put("enter",i+1)}
            val controls=(1..if(canClickTwo)2 else 1).map{CruiseControl(it,"Map/MirrorDungeonNodeUI/Node$it",emptyList(),40.0,50.0)}
            val f=CruiseFrame(5,4,3000L,1200,800,controls,"mirror",JSONObject().put("models",JSONArray(listOf(save)+models)))
            val step=CruisePlanSettings(mirror=true,hard=planHard).plan().steps.single()
            return CruiseMirror.next(JSONObject().put("status","running"),f,step,3000)?.control?.id
        }
        assertEquals(2,action(false))
        assertEquals(2,action(true))
        assertNull(action(null,true))
        assertEquals(1,action(false,canClickTwo=false))
    }

    @Test fun routingCombinesShopWithTheChosenGoalAndHonoursFloorExclusions(){
        val nodes=listOf(node(1,1,"MIRROR_SHOP",3),node(2,1,"EVENT",4),
            node(3,2,"BATTLE",5),node(4,2,"EVENT",5),node(5,3,"BOSS"))
        val candidates=nodes.take(2)
        assertSame(nodes[0],CruiseNormalRoute.choose(nodes,candidates,CruiseRoute.Events,false,true))
        assertSame(nodes[1],CruiseNormalRoute.choose(nodes,candidates,CruiseRoute.Events,true,true))
        assertSame(nodes[1],CruiseNormalRoute.choose(nodes,candidates,CruiseRoute.Short,false,false))
        assertSame(nodes[0],CruiseNormalRoute.choose(nodes,candidates,CruiseRoute.Battle,false,false))
        assertTrue(CruiseMirror.routePriority("EVENT",CruiseRoute.Shop,false,true)<
            CruiseMirror.routePriority("MIRROR_SHOP",CruiseRoute.Shop,false,true))
        val old=MirrorStrategy.parse(MirrorStrategy(route=CruiseRoute.Shop).json())
        assertTrue(old.visitShop)
        assertEquals(CruiseRoute.Short,old.travelMode)
        assertTrue(old.routing(CruiseRoute.Battle).visitShop)
        assertFalse(old.routing(shop=false).visitShop)
    }
}
