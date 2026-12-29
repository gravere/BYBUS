package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusSmartInput
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class FocusedCoverTest {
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

    private val response=standardRules.single{it.family==SmartFamily.Response}
    private val guardOrder=SmartRule(identity=11297,move=SmartMove.Defense)
    private inner class Fight(rules:List<SmartRule> = listOf(guardOrder,response)) {
        val threat=attack(31,5).put("clashing",true).put("actor",61).put("skill",7101)
            .put("multi",false).put("random",false)
        val free=slot(1)
        val guard=slot(2).put("targetAction",31).put("defense",202).put("equipped",true)
            .put("guardCard",JSONObject().put("kind","GUARD"))
        val victim=slot(3,threat).put("targetAction",77)
        val target=JSONObject().put("action",31).put("control",131).put("helpers",JSONArray(listOf(1,2)))
        val battle=board(free,guard,victim).put("focused",true).put("selectedAll",true).put("supported",true)
            .put("controllerId",58).put("tacticsDetail",true).put("endEnabled",true)
            .put("guardDrawing",false).put("defenseTargets",JSONArray().put(target))
        val state=JSONObject().put("status","running").put("battlePhase","selecting")
            .put("battleOptions",CruiseBattleOptions(smart=SmartPolicy(true,rules)).json())
        val hand get()=state.getJSONObject("smartHand")
        var epoch=1L
        var user=0L
        var showTarget=true
        fun frame(gen:Long):CruiseFrame {
            val now=1000+gen*200
            val controls=buildList {
                add(CruiseControl(10,"Free",emptyList(),210.0,510.0,"battle_smart_skill"))
                add(CruiseControl(202,"Guard",emptyList(),330.0,510.0,"battle_defense_skill"))
                if(showTarget)add(CruiseControl(131,"Enemy",emptyList(),950.0,180.0,"battle_defense_target"))
            }
            val raw=JSONObject().put("battle",battle).put("focused",true).put("displayEpoch",epoch)
                .put("pid",12).put("generation",gen).put("capturedElapsed",now)
                .put("width",1600).put("height",720)
                .put("controls",JSONArray(controls.map { c -> JSONObject().put("id",c.id).put("role",c.role)
                    .put("x",c.x).put("y",c.y).put("enabled",true).put("located",true).put("centered",true) }))
            if(user>0)raw.put("lastUserInput",JSONObject().put("at",user))
            return CruiseFrame(12,gen,now,1600,720,controls,"battle",raw)
        }
        fun tick(gen:Long) {
            val frame=frame(gen)
            SmartBattle.next(state,frame,frame.elapsed)
        }
        fun change(kind:String="GUARD") {
            tick(1)
            assertEquals(202,state.getJSONObject("smartInput").optInt("control"))
            guard.put("selectedDefense",true).put("picked",202)
                .put("guardCard",JSONObject().put("kind",kind))
            threat.put("clashing",false)
        }
    }

    private fun openPair():Fight{
        val c=Fight()
        c.change();c.tick(2)
        val request=JSONObject().put("id","pair").put("generation",2L).put("createdAt",1400L)
            .put("pid",12).put("battleController",58).put("battleRound",1).put("displayEpoch",1L)
            .put("control",10).put("slotEnd",131).put("purpose",SmartBattle.PURPOSE)
        c.state.put("pending",request)
        val receipt=JSONObject().put("id","pair").put("at",1480L).put("attempted",true).put("delivered",true)
        assertTrue(CruiseReceipts.settle(c.state,receipt))
        assertTrue(c.hand.has("openPair"))
        c.free.put("picked",0).put("targetAction",0).put("equipped",false)
        c.battle.put("selectedAll",false).put("guardDrawing",true)
        return c
    }
    @Test fun aDeliveredCoverMayOnlyOpenTheTargetPicker(){
        // One move verified, second delivered. The game is still in drawing
        // state and has left only the second source unselected.
        for(native in listOf(true,false)){
            val c=openPair()
            val line=JSONObject().put("unit",1).put("identity",11298).put("action",1)
                .put("control",10).put("skill",510)
            if(native)c.battle.put("drawingFrom",line)
            val rows=c.battle.getJSONArray("defenseSlots")
            for(i in 4..7)rows.put(slot(i))
            c.battle.put("slotCount",7)
            fun run(gen:Long):CruiseBattle.Action?=SmartBattle.next(c.state,c.frame(gen),c.frame(gen).elapsed).action
            assertNull(run(3));assertNull(run(3))
            assertEquals(1,c.hand.getInt("at"))
            assertEquals(131,run(4)?.control?.id)
            val input=c.state.getJSONObject("smartInput")
            assertTrue(input.getBoolean("pairPicker"));assertEquals(31,input.getInt("target"))
            assertEquals(10,input.getInt("sourceControl"))
            assertNull(run(5))
            c.free.put("picked",10).put("targetAction",31);c.battle.put("selectedAll",true).put("guardDrawing",false)
            run(6)
            assertFalse(c.hand.has("openPair"))
            assertEquals(2,c.hand.getInt("confirmed"));assertTrue(c.guard.getBoolean("selectedDefense"))
            assertTrue(SmartBattle.canSubmit(c.state,c.battle))
        }
    }
    @Test fun pickerCannotFollowARecycledSourceOrTwoGaps(){
        val c=openPair()
        val proof=c.hand.getJSONObject("openPair")
        fun accepts()=LimbusSmartInput.openPair(c.frame(4).raw,proof,131)
        assertTrue(accepts())
        val line=JSONObject().put("unit",1).put("identity",11298).put("action",1).put("control",10).put("skill",510)
        c.battle.put("drawingFrom",line)
        for(k in listOf("action","identity","unit","control","skill")){
            val id=line.getInt(k);line.put(k,id+1);assertFalse(k,accepts());line.put(k,id)
        }
        c.guard.put("picked",0);assertFalse(accepts());c.guard.put("picked",202)
        c.user=1510;assertFalse(accepts());c.user=0
        c.epoch=2;assertFalse(accepts());c.epoch=1
        c.battle.put("round",2);assertFalse(accepts());c.battle.put("round",1)
        c.free.put("targetAction",88);assertFalse(accepts());c.free.put("targetAction",0)
        c.battle.put("selectedAll",true);assertFalse(accepts())
    }

    @Test fun guardArrowWithoutDuelGetsOneExactPairAndWaitsForNewTarget() {
        val c=Fight()
        c.change()
        c.tick(2)
        val pair=c.state.getJSONObject("smartInput")
        assertEquals(10,pair.getInt("control"))
        assertEquals(131,pair.getInt("slotEnd"))
        assertEquals(31,pair.getInt("target"))
        assertTrue(LimbusSmartInput.canLink(c.frame(2).raw,pair))
        c.tick(3)
        assertEquals(1,c.hand.getInt("at"))
        c.free.put("targetAction",31)
        c.tick(4)
        assertEquals(2,c.hand.getInt("confirmed"))
        assertFalse(c.state.has("smartInput"))
        c.tick(5)
        assertEquals(2,c.hand.getJSONArray("moves").length())
        assertTrue(c.guard.getBoolean("selectedDefense"))
    }

    @Test fun checkAgainAtDispatchEvenWhenOnlyTheEnemyActionOrUserInputChanged() {
        val c=Fight()
        c.change()
        c.tick(2)
        val pair=c.state.getJSONObject("smartInput")
        fun valid()=LimbusSmartInput.canLink(c.frame(3).raw,pair)
        assertTrue(valid())
        c.threat.put("clashing",true)
        assertFalse(valid())
        c.threat.put("clashing",false)
        c.target.put("helpers",JSONArray(listOf(2)))
        assertFalse(valid())
        c.target.put("helpers",JSONArray(listOf(1)))
        c.free.put("targetAction",92)
        assertFalse(valid())
        c.free.put("targetAction",88)
        c.user=1350L
        assertFalse(valid())
    }

    @Test fun absentEvidenceOrProtectedTargetsKeepTheGuardAndDoNotTakeASecondAction() {
        val cases=listOf<Pair<String,Fight.()->Unit>>(
            "still clashing" to {threat.put("clashing",true)},
            "missing read" to {threat.remove("clashing")},
            "new actor" to {threat.put("actor",72)},
            "new skill" to {threat.put("skill",8101)},
            "other attacker" to {victim.put("targetAction",31)},
            "fixed" to {threat.put("redirect",false)},
            "no duel" to {threat.put("duel",false)},
            "area" to {threat.put("multi",true)},
            "same speed" to {free.put("speed",3)},
            "helper restricted" to {target.put("helpers",JSONArray(listOf(2)))},
            "open input" to {user=1250L},
            "new display" to {epoch++},
            "hidden" to {showTarget=false},
            "control reused" to {free.put("picked",11)},
            "counter" to {guard.getJSONObject("guardCard").put("kind","COUNTER")},
            "evade" to {guard.getJSONObject("guardCard").put("kind","EVADE")},
            "unknown" to {guard.remove("guardCard")},
            "already helping" to {free.put("targetAction",31)}
        )
        for((label,change) in cases) {
            val c=Fight()
            c.change()
            change(c)
            c.tick(2)
            assertEquals(label,1,c.hand.getJSONArray("moves").length())
            assertFalse(label,c.state.has("smartInput"))
        }
    }

    @Test fun doNotRetryAnUnacknowledgedPairOrOverwriteAnExistingGuard() {
        val c=Fight()
        c.change()
        c.tick(2)
        assertTrue(c.state.getJSONObject("smartInput").has("assist"))
        c.tick(8)
        c.tick(9)
        assertFalse(c.state.has("smartInput"))
        assertEquals(1,c.hand.optInt("confirmed"))
        assertEquals(2,c.hand.getJSONArray("moves").length())
        assertTrue(c.guard.getBoolean("selectedDefense"))
    }

    @Test fun onlyNewGapsWithConsentAreCovered() {
        for(rules in listOf(listOf(guardOrder,response.copy(cover=false)),listOf(guardOrder),
            listOf(guardOrder,SmartRule(identity=11298,move=SmartMove.First),response))) {
            val c=Fight(rules)
            c.change()
            c.tick(2)
            assertFalse(c.state.has("smartInput"))
            assertFalse(c.hand.has("assists"))
        }
        val c=Fight()
        c.threat.put("clashing",false)
        c.change()
        c.tick(2)
        assertFalse(c.hand.has("assists"))
    }

    @Test fun reservationsApplyEvenWhenTheOriginalOrFastestCandidateIsTaken() {
        val first=attack(31,8).put("speed",8)
        val second=attack(32,4)
        val targets=listOf(first,second)
        val defender=slot(3,first,second)
        for(original in listOf(0,31)) {
            assertSame(second,FocusedGuard.target(targets,original,defender){it==31})
            assertNull(FocusedGuard.target(targets,original,defender){true})
        }
        assertNull(FocusedGuard.target(listOf(first),31,defender){true})
        assertSame(first,FocusedGuard.target(targets,31,defender))
    }

    @Test fun soloRespectsHeldSlotExistingEvadeAndFinisher() {
        val solo=standardRules.single{it.family==SmartFamily.Solo}
        val policy=SmartPolicy(true,listOf(solo))
        val a=slot(1).put("identity",10415)
        val b=slot(2).put("identity",10415).put("unit",1)
        val battle=board(a,b)
        fun guards()=SmartPlanner.plan(battle,policy,held=setOf(1)).filter{it.guard}.map{it.action}
        assertEquals(listOf(2),guards())
        a.put("selectedDefense",true).put("guardCard",JSONObject().put("kind","EVADE"))
        assertTrue(guards().isEmpty())
        a.put("selectedDefense",false)
        b.getJSONArray("hand").getJSONObject(0).put("skill",1041507)
        assertTrue(guards().isEmpty())
    }

    @Test fun unchangedEarlierClashCanNeverBecomeFreeJustBecauseAnArrowIsReused() {
        val c=Fight()
        c.change()
        c.tick(2)
        val pair=c.state.getJSONObject("smartInput")
        val raw=c.frame(3).raw
        assertTrue(LimbusSmartInput.canLink(raw,pair))
        c.victim.getJSONArray("threats").put(attack(88,3).put("clashing",true))
        c.victim.put("incoming",2)
        assertFalse(LimbusSmartInput.canLink(raw,pair))
    }

    @Test fun actualGuestValidationRequiresTheSamePlanAndTheSameLiveEnemy() {
        val c=Fight()
        c.change()
        c.tick(2)
        val raw=c.frame(3).raw
        val pair=JSONObject(c.state.getJSONObject("smartInput").toString())
        val request=JSONObject().put("smartInput",pair).put("battleRound",1).put("battleController",58)
            .put("control",10).put("slotEnd",131).put("purpose",SmartBattle.PURPOSE)
        val hit=raw.getJSONArray("controls").getJSONObject(0)
        val matches=LimbusSmartInput::class.java.getDeclaredMethod("matches",JSONObject::class.java,
            JSONObject::class.java,JSONObject::class.java,JSONObject::class.java).apply{isAccessible=true}
        fun valid()=matches.invoke(null,c.state,raw,request,hit) as Boolean
        assertTrue(valid())
        c.target.put("control",141)
        assertFalse(valid())
        c.target.put("control",131)
        pair.getJSONObject("assist").put("since",1800)
        assertFalse(valid())
        pair.remove("assist")
        assertFalse(valid())
    }

    @Test fun missingEndpointAndRejectedDispatchNeverDowngradeToSingleTap() {
        val c=Fight()
        c.change()
        val frame=c.frame(2)
        frame.raw.getJSONArray("controls").getJSONObject(2).put("enabled",false)
        SmartBattle.next(c.state,frame,frame.elapsed)
        assertFalse(c.state.has("smartInput"))
        assertFalse(c.hand.has("stage"))
        val fresh=Fight()
        fresh.change()
        fresh.tick(2)
        val pending=JSONObject().put("id","assist").put("purpose",SmartBattle.PURPOSE)
            .put("control",10).put("slotEnd",131).put("generation",2).put("createdAt",1400)
        fresh.state.put("pending",pending)
        val result=JSONObject().put("id","assist").put("attempted",false)
            .put("delivered",false).put("reason","target_missing")
        assertTrue(SmartBattle.rejected(fresh.state,pending,result))
        CruiseReceipts.settle(fresh.state,result)
        fresh.tick(3)
        assertFalse(fresh.state.has("smartInput"))
        assertEquals(1,fresh.hand.optInt("confirmed"))
    }

    @Test fun initialCoverAlsoNeedsAnExactPairAndLivePermission() {
        val c=Fight(listOf(response))
        c.threat.put("clashing",false)
        c.guard.put("targetAction",42)
        c.target.put("helpers",JSONArray(listOf(1)))
        c.tick(1)
        val pair=c.state.getJSONObject("smartInput")
        assertEquals(131,pair.optInt("slotEnd"))
        assertTrue(LimbusSmartInput.canLink(c.frame(1).raw,pair))
        c.target.put("helpers",JSONArray(listOf(2)))
        assertFalse(LimbusSmartInput.canLink(c.frame(2).raw,pair))
    }

    @Test fun dispatchCannotCrossAControllerOrTurnOrRecycleAPortrait() {
        val c=Fight()
        c.change()
        c.tick(2)
        val pair=c.state.getJSONObject("smartInput")
        val raw=c.frame(3).raw
        for((key,value) in listOf("controllerId" to 19,"round" to 2)) {
            val actual=c.battle.getInt(key)
            c.battle.put(key,value)
            assertFalse(LimbusSmartInput.canLink(raw,pair))
            c.battle.put(key,actual)
        }
        c.guard.put("unit",18)
        assertFalse(LimbusSmartInput.canLink(raw,pair))
        c.guard.put("unit",2)
        c.victim.put("identity",10102)
        assertFalse(LimbusSmartInput.canLink(raw,pair))
    }

    @Test fun sameTargetRedCoinCanBeSharedByASoloEvadeAndAnAttack() {
        val solo=standardRules.single{it.family==SmartFamily.Solo}
        val first=slot(1,attack(31,4,2).put("speed",9)).put("identity",10415).put("targetAction",77)
        val second=slot(2,attack(32,4)).put("identity",10415).put("unit",1).put("targetAction",31)
        val policy=SmartPolicy(true,listOf(solo))
        val picks=SmartPlanner.plan(board(first,second).put("focused",true),policy)
        assertEquals(31,picks.single{it.guard}.target)
        first.getJSONArray("threats").getJSONObject(0).put("grades",JSONArray(listOf(1)))
        assertEquals(32,SmartPlanner.plan(board(first,second).put("focused",true),policy).single{it.guard}.target)
    }

    @Test fun middleMaintainsIncomingForTheCounterEvenIfThereIsAFreeAssistant() {
        val middle=standardRules.single{it.family==SmartFamily.Middle}.copy(threshold=3,limit=1)
        val target=JSONObject().put("action",31).put("control",131).put("helpers",JSONArray(listOf(1)))
        val free=slot(1)
        val other=slot(2)
        val victim=slot(3,attack(31,5).put("clashing",false)).put("identity",10306).put("targetAction",77)
        listOf(free,other).forEach{it.getJSONArray("hand").getJSONObject(0).put("color",7)}
        val battle=board(free,other,victim).put("focused",true).put("defenseTargets",JSONArray().put(target))
        val picks=SmartPlanner.plan(battle,SmartPolicy(true,listOf(response,middle)))
        assertTrue(picks.any{it.action==3&&it.guard})
        assertFalse(picks.any{it.cover})
        assertTrue(SmartPlanner.plan(battle,SmartPolicy(true,listOf(response))).any{it.cover})
        victim.put("selectedDefense",true).put("guardCard",JSONObject().put("kind","COUNTER"))
        assertFalse(SmartPlanner.plan(battle,SmartPolicy(true,listOf(response))).any{it.cover})
    }

    @Test fun middleReservesTheCounterForTheActualIncomingSlot() {
        val middle=standardRules.single{it.family==SmartFamily.Middle}.copy(threshold=3,limit=1)
        val slots=(1..3).map{id->slot(id).put("identity",10306).put("unit",1).also{
            it.getJSONArray("hand").getJSONObject(0).put("color",7)
        }}
        slots[2].put("incoming",1)
        val picks=SmartPlanner.plan(board(*slots.toTypedArray()),SmartPolicy(true,listOf(middle)))
        assertEquals(listOf(3),picks.filter{it.guard}.map{it.action})
    }
}
