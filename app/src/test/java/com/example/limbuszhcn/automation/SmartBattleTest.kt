package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SmartBattleTest {
    private val auto=SmartPolicy(enabled=true)
    private fun row(id:Int,i:Int=1,unit:Int=i)=JSONObject().apply{
        put("action",i);put("unit",unit);put("identity",id);put("playable",true)
        put("incoming",1);put("picked",i*10+1);put("portrait",100+i);put("defense",200+i);put("selectedDefense",false)
        put("hp",80);put("maxHp",100);put("sanity",35)
        put("hand",JSONArray((1..2).map{tier->JSONObject().put("id",i*10+tier)
            .put("skill",id*100+tier).put("tier",tier).put("power",tier*2)
            .put("scale",2).put("coins",tier).put("color",if(tier==2)7 else 1)}))
    }
    private fun board(vararg slots:JSONObject)=JSONObject().put("active",true).put("supported",true)
        .put("turnKnown",true).put("round",1).put("controllerId",54).put("tactics",true)
        .put("defenseComplete",true).put("selectedAll",true).put("slotCount",slots.size)
        .put("defenseSlots",JSONArray(slots.toList()))
    private fun state(opts:SmartPolicy=auto)=JSONObject()
        .put("battleOptions",CruiseBattleOptions(smart=opts).json()).put("battlePhase","selecting")
    private fun frame(b:JSONObject,gen:Long=5)=CruiseFrame(12,gen,3000,1600,720,
        listOf(101 to "battle_defense_portrait",201 to "battle_defense_skill",12 to "battle_smart_skill",
            402 to "battle_defense_target",500 to "battle_start",501 to "battle_winrate")
            .map{(i,role)->CruiseControl(i,"Battle/$i",emptyList(),100.0,200.0,role=role)},
        "battle",JSONObject().put("battle",b))

    private fun liveFrame(b:JSONObject,gen:Long):CruiseFrame {
        val base=frame(b,gen)
        val controls=base.controls.map { if(it.id==402) it.copy(x=620.0,y=120.0) else it }+
            listOf(CruiseControl(102,"portrait2",emptyList(),310.0,450.0,"battle_defense_portrait"),
                CruiseControl(202,"guard2",emptyList(),310.0,250.0,"battle_defense_skill"),
                CruiseControl(403,"enemy2",emptyList(),770.0,110.0,"battle_defense_target"))
        base.raw.put("width",1600).put("height",720).put("controls",JSONArray(controls.map {
            JSONObject().put("id",it.id).put("role",it.role).put("x",it.x).put("y",it.y)
                .put("enabled",true).put("located",true).put("centered",true) }))
        return base.copy(controls=controls)
    }

    // Reproduce the seven-slot thread hand. The tap was delivered, but the
    // drawer kept the single empty card and did not supply drawingFrom.
    private inner class ThreadHand(val swap:Boolean=false) {
        val owner=row(10316).put("equipped",false).put("targetAction",if(swap)51 else 0)
            .put("picked",if(swap)11 else 0)
        val peers=(2..7).map { row(10101+it*100,it).put("targetAction",if(it%2==0)51 else 52)
            .put("equipped",false) }
        val b=board(owner,*peers.toTypedArray()).put("stageType","THREAD_DUNGEON")
            .put("focused",true).put("round",6).put("guardDrawing",false).put("selectedAll",swap)
            .put("endEnabled",true).put("defenseTargets",JSONArray()
                .put(JSONObject().put("action",51).put("control",402))
                .put(JSONObject().put("action",52).put("control",403)))
        val hand=JSONObject().put("scope","12/54/6").put("focused",true).put("at",if(swap)0 else 1)
            .put("orders",0).put("generation",747).put("since",1000).put("links",JSONArray())
            .put("moves",JSONArray().put(JSONObject().put("action",1).put("unit",1).put("identity",10316)
                .put("control",12).put("skill",1031602).put("preferred",51).put("original",51)
                .put("source","调整选招")))
        val s=state().put("smartHand",hand)
        var user=0L
        var epoch=5L
        var shift=0.0
        fun sample(gen:Long,t:Long):CruiseFrame {
            val f=liveFrame(b,gen)
            f.raw.put("pid",12).put("generation",gen).put("displayEpoch",epoch).put("capturedElapsed",t)
            if(user>0)f.raw.put("lastUserInput",JSONObject().put("at",user))
            return f.copy(controls=f.controls.map { if(it.id==402)it.copy(x=it.x+shift)else it })
        }
        fun tick(gen:Long,t:Long)=SmartBattle.next(s,sample(gen,t),t).action?.control?.id
        fun ack(gen:Long,created:Long,time:Long){
            val input=s.getJSONObject("smartInput")
            val request=JSONObject().put("id","q$gen").put("pid",12).put("generation",gen)
                .put("createdAt",created).put("displayEpoch",5).put("battleController",54)
                .put("battleRound",6).put("purpose",SmartBattle.PURPOSE).put("control",input.getInt("control"))
                .put("slotEnd",input.optInt("slotEnd")).put("smartInput",JSONObject(input.toString()))
            s.put("pending",request)
            assertTrue(CruiseReceipts.settle(s,JSONObject().put("id","q$gen").put("at",time)
                .put("attempted",true).put("delivered",true)))
        }
        fun open() {
            if(!swap)assertNull(tick(751,2800))
            assertEquals(12,tick(753,3150))
            val linked=s.getJSONObject("smartInput")
            assertEquals(402,linked.optInt("slotEnd"))
            assertTrue(linked.optBoolean(if(swap)"focusSwap" else "vacantAttack"))
            assertTrue(com.lody.virtual.client.automation.LimbusSmartInput.canLink(sample(753,3150).raw,linked))
            ack(753,3150,3270)
            owner.put("picked",0).put("targetAction",0)
            b.put("selectedAll",false).put("guardDrawing",true)
            assertNull(tick(754,3500))
            assertEquals(402,tick(756,3675))
            assertFalse(s.getJSONObject("smartInput").optBoolean("witnessRetry"))
            ack(756,3675,3733)
        }
    }

    @Test fun aDeliveredPickerTapWithOneProvenVacancyHasOneTargetOnlyCorrection() {
        for(swap in listOf(false,true))with(ThreadHand(swap)) {
            open()
            assertNull(tick(757,3755))
            assertNull(tick(758,4470))
            shift=50.0
            assertNull(tick(761,5100))
            assertNull(tick(761,5200))
            assertEquals(402,tick(762,5390))
            val follow=s.getJSONObject("smartInput")
            assertTrue(follow.getBoolean("witnessRetry"))
            assertEquals(12,follow.getInt("sourceControl"))
            assertEquals(51,follow.getInt("target"))
            assertFalse(SmartBattle.canSubmit(s,b))
            ack(762,5390,5450)
            assertNull(tick(769,6450))
            assertNull(tick(770,6650))
            assertEquals(2,hand.getJSONObject("openPair").getInt("attempts"))
            owner.put("picked",12).put("targetAction",51)
            b.put("selectedAll",true).put("guardDrawing",false)
            assertNull(tick(771,6820))
            assertTrue(SmartBattle.canSubmit(s,b))
            assertEquals(1,hand.getInt("confirmed"))
            assertFalse(hand.has("openPair"))
        }
    }

    @Test fun onlyUnchangedPeersAndTheSameTargetPermitASecondTapWithoutTheDrawingSource() {
        for(case in listOf("manual","epoch","peer","target","ally","anotherSkill","otherLine","partial","two","ego","delay","wrongUnit","recycle")) {
            with(ThreadHand()){
                open()
                assertNull(tick(757,3970))
                when(case) {
                    "manual"->user=3980
                    "epoch"->epoch=6
                    "peer"->peers.last().put("picked",72)
                    "target"->peers.first().put("targetAction",52)
                    "ally"->owner.getJSONArray("hand").getJSONObject(1).put("allyRisk",true)
                    "anotherSkill"->owner.getJSONArray("hand").getJSONObject(1).put("skill",1031603)
                    "otherLine"->b.put("drawingFrom",JSONObject().put("action",2))
                    "partial"->b.put("defenseComplete",false)
                    "two"->peers.first().put("picked",0).put("targetAction",0)
                    "ego"->b.put("ego",JSONObject().put("open",true))
                    "wrongUnit"->owner.put("unit",19)
                    "recycle"->b.getJSONArray("defenseTargets").getJSONObject(0).put("control",404)
                }
                val now=if(case=="delay")7800L else 5200L
                assertNull(case,tick(764,now))
                assertNull(case,tick(766,now+280))
                assertFalse(case,SmartBattle.canSubmit(s,b))
            }
        }
    }

    @Test fun focusSwapKeepsTheOriginalTargetAndRollsBackOnlyAPreDownRefusal() {
        with(ThreadHand(true)) {
            assertEquals(12,tick(753,3150))
            val input=s.getJSONObject("smartInput")
            fun valid()=com.lody.virtual.client.automation.LimbusSmartInput.canLink(sample(753,3150).raw,input)
            assertTrue(valid())
            owner.put("targetAction",52);assertFalse(valid());owner.put("targetAction",51)
            owner.put("picked",12);assertFalse(valid());owner.put("picked",11)
            b.put("guardDrawing",true);assertFalse(valid());b.put("guardDrawing",false)
            peers.first().put("picked",22);assertFalse(valid());peers.first().put("picked",21)
            val pending=JSONObject().put("id","drag").put("purpose",SmartBattle.PURPOSE).put("control",12).put("slotEnd",402)
            val refused=JSONObject().put("id","drag").put("reason","occluded").put("attempted",false).put("delivered",false)
            assertTrue(SmartBattle.rejected(s,pending,refused))
            assertEquals(12,tick(757,3800))
            assertFalse(s.getJSONObject("smartInput").has("slotEnd"))
        }
    }

    @Test fun finishOneMissingTargetBeforeEditingTheNextSkillEvenWithTwoPlannedChanges() {
        for(variant in listOf("linked","drift","manual","two","delayed")) {
            val first=row(10316).put("picked",0).put("targetAction",0).put("equipped",false)
            val other=row(10215,2).put("targetAction",52).put("equipped",false)
            val peers=(3..7).map { row(10100+it,it).put("targetAction",50+it) }
            val b=board(first,other,*peers.toTypedArray()).put("focused",true).put("endEnabled",true)
                .put("round",6).put("guardDrawing",false).put("selectedAll",false)
                .put("defenseTargets",JSONArray().put(JSONObject().put("action",51).put("control",402))
                    .put(JSONObject().put("action",52).put("control",403)))
            fun edit(id:Int,index:Int)=JSONObject().put("action",index).put("unit",index).put("identity",id).put("source","指定技能")
                .put("skill",id*100+2).put("control",index*10+2).put("original",50+index).put("preferred",50+index)
            val hand=JSONObject().put("scope","12/54/6").put("focused",true).put("at",0).put("orders",0)
                .put("generation",541).put("since",1000).put("links",JSONArray()).put("stage","target")
                .put("moves",JSONArray().put(edit(10316,1)).put(edit(10215,2)))
            val s=state().put("smartHand",hand)
            fun tick(gen:Long,now:Long):Int? {
                val f=liveFrame(b,gen)
                f.raw.put("capturedElapsed",now).put("pid",12).put("generation",gen).put("displayEpoch",12)
                if(variant=="manual" && gen>=547)f.raw.put("lastUserInput",JSONObject().put("at",2000))
                val card=CruiseControl(22,"Battle/22",emptyList(),320.0,355.0,"battle_smart_skill")
                f.raw.getJSONArray("controls").put(JSONObject().put("id",22).put("role",card.role)
                    .put("x",card.x).put("y",card.y).put("centered",true).put("located",true).put("enabled",true))
                return SmartBattle.next(s,f.copy(controls=f.controls+card),now).action?.control?.id
            }
            assertNull(tick(546,2900))
            assertEquals(1,hand.getInt("at"))
            assertTrue(hand.has("closingEdit"))
            assertFalse(SmartBattle.canSubmit(s,b))
            if(variant=="two")peers.last().put("picked",0).put("targetAction",0)
            if(variant=="drift")first.put("unit",50)
            if(variant=="delayed"){
                first.put("picked",12).put("targetAction",51)
                b.put("selectedAll",true)
                assertEquals(22,tick(547,3260))
            } else if(variant=="linked") {
                assertEquals(12,tick(547,3260))
                assertTrue(s.getJSONObject("smartInput").getBoolean("vacantAttack"))
                assertNull(tick(548,3480))
                first.put("picked",12).put("targetAction",51)
                b.put("selectedAll",true)
                assertFalse(SmartBattle.canSubmit(s,b))
                assertEquals(22,tick(549,3690))
                assertFalse(hand.has("closingEdit"))
                assertEquals(1,hand.getInt("verified"))
            } else {
                assertNull(variant,tick(547,3260))
                assertNull(variant,tick(571,10100))
                assertEquals(variant,"paused",s.getString("status"))
            }
        }
    }

    @Test fun deliveredEmptySlotRecoveryFinishesOnlyTheOriginalPickerAfterTheLateDrawingFrame() {
        for(block in listOf("","otherLine","peer","newEgo","manual","stalePair","expired")) {
            val owner=row(10316).put("picked",0).put("targetAction",0).put("equipped",false)
            val allies=(2..7).map{row(10101+it*100,it).put("targetAction",50+it)}
            val battle=board(owner,*allies.toTypedArray()).put("focused",true).put("endEnabled",true)
                .put("round",2).put("guardDrawing",false).put("selectedAll",false)
                .put("defenseTargets",JSONArray().put(JSONObject().put("action",51).put("control",402)))
            val hand=JSONObject().put("scope","12/54/2").put("focused",true).put("at",1).put("orders",0)
                .put("generation",1248).put("since",5000).put("links",JSONArray())
                .put("moves",JSONArray().put(JSONObject().put("action",1).put("unit",1).put("identity",10316)
                    .put("skill",1031602).put("control",12).put("original",51).put("preferred",51)))
            val s=state().put("smartHand",hand)
            fun tick(gen:Long,at:Long):CruiseDefense.Decision {
                val f=liveFrame(battle,gen)
                f.raw.put("pid",12).put("generation",gen).put("displayEpoch",5).put("capturedElapsed",at)
                if(block=="manual" && at>6400)f.raw.put("lastUserInput",JSONObject().put("at",6311))
                return SmartBattle.next(s,f,at)
            }
            assertNull(tick(1253,5800).action)
            assertEquals(12,tick(1255,6000).action?.control?.id)
            val input=JSONObject(s.getJSONObject("smartInput").toString())
            if(block=="stalePair")input.put("skill",1031601)
            val request=JSONObject().put("id","empty").put("generation",1255).put("createdAt",6100)
                .put("pid",12).put("battleController",54).put("battleRound",2).put("displayEpoch",5)
                .put("control",12).put("slotEnd",402).put("purpose",SmartBattle.PURPOSE).put("smartInput",input)
            s.put("pending",request)
            assertTrue(CruiseReceipts.settle(s,JSONObject().put("id","empty").put("at",6300)
                .put("attempted",true).put("delivered",true)))
            assertNull(tick(1256,6710).action)
            battle.put("guardDrawing",true)
            when(block) {
                "otherLine"->battle.put("drawingFrom",JSONObject().put("action",2))
                "peer"->allies.last().put("picked",0)
                "newEgo"->battle.put("ego",JSONObject().put("open",true))
            }
            val at=if(block=="expired")11000L else 6890L
            assertNull(block,tick(1258,at).action)
            assertNull(block,tick(1258,at).action)
            val second=tick(1259,at+240).action
            if(block.isEmpty()) {
                assertEquals(402,second?.control?.id)
                assertTrue(s.getJSONObject("smartInput").getBoolean("pairPicker"))
                assertNull(tick(1260,at+810).action)
            } else assertNull(block,second)
        }
    }

    @Test fun optionalTargetTapThatEmptiesOneSlotUsesOnlyTheLostSkillAndTarget() {
        val row=row(10316).put("picked",0).put("targetAction",0).put("equipped",false)
        val others=(2..7).map{row(10101+it*100,it).put("targetAction",50+it)}
        val b=board(row,*others.toTypedArray()).put("focused",true).put("endEnabled",true)
            .put("round",7).put("guardDrawing",false).put("selectedAll",false)
            .put("defenseTargets",JSONArray().put(JSONObject().put("action",51).put("control",402)))
        val plan=JSONObject().put("scope","12/54/7").put("focused",true).put("at",2).put("orders",0)
            .put("generation",598).put("since",5000).put("links",JSONArray())
            .put("moves",JSONArray().put(JSONObject().put("action",2).put("identity",10301).put("skill",1030101))
                .put(JSONObject().put("action",1).put("unit",1).put("identity",10316)
                    .put("skill",1031602).put("control",12).put("original",51).put("preferred",51)))
        val s=state().put("smartHand",plan)
        fun run(gen:Long)=SmartBattle.next(s,liveFrame(b,gen),6000+gen)
        assertFalse(SmartBattle.canSubmit(s,b))
        assertNull(run(603).action)
        assertNull(run(603).action)
        assertFalse(plan.optBoolean("logged"))
        assertEquals(12,run(604).action?.control?.id)
        val pair=s.getJSONObject("smartInput")
        assertTrue(pair.optBoolean("vacantAttack"))
        assertEquals(402,pair.getInt("slotEnd"))
        assertEquals(51,pair.getInt("target"))
        fun checked()=com.lody.virtual.client.automation.LimbusSmartInput.canLink(liveFrame(b,605).raw,pair)
        assertTrue(checked())
        row.put("unit",16);assertFalse(checked());row.put("unit",1)
        row.put("equipped",true);assertFalse(checked());row.put("equipped",false)
        others.first().put("picked",0);assertFalse(checked());others.first().put("picked",21)
        b.put("guardDrawing",true);assertFalse(checked())
        fun picker(gen:Long):CruiseDefense.Decision {
            val frame=liveFrame(b,gen)
            frame.raw.put("capturedElapsed",6000+gen)
            return SmartBattle.next(s,frame,6000+gen)
        }
        assertNull(picker(901).action)
        assertNull(picker(901).action)
        assertEquals(402,picker(902).action?.control?.id)
        assertEquals(12,s.getJSONObject("smartInput").getInt("sourceControl"))
        assertNull(picker(903).action)
        row.put("picked",12).put("targetAction",51)
        b.put("selectedAll",true).put("guardDrawing",false)
        assertFalse(checked())
        assertNull(run(909).action)
        assertTrue(SmartBattle.canSubmit(s,b))
        assertEquals(1,plan.getInt("pairRepairs"))
        assertEquals(2,plan.getInt("at"))
    }

    @Test fun aFocusedGuardBindsBothEndsBeforeDispatchAndWaitsForTheExactSlot() {
        val first=row(10101).put("targetAction",52)
        val second=row(10201,2).put("targetAction",53)
        val b=board(first,second).put("focused",true).put("endEnabled",true)
            .put("defenseTargets",JSONArray().put(JSONObject().put("action",52).put("control",402))
                .put(JSONObject().put("action",53).put("control",403)))
        val s=state(auto.copy(guardTurns=-1,rules=emptyList()))
        fun tick(gen:Long,t:Long)=CruiseBattle.next(s,liveFrame(b,gen),t)?.control?.id
        assertEquals(101,tick(1,100))
        first.put("equipped",true)
        assertEquals(201,tick(2,300))
        assertEquals(402,s.getJSONObject("smartInput").optInt("slotEnd"))
        b.put("selectedAll",false).put("guardDrawing",false)
        first.put("picked",0).put("targetAction",0)
        // An input receipt is not a target confirmation. No stray tap on the enemy.
        assertNull(tick(3,660))
        first.put("selectedDefense",true).put("picked",201).put("targetAction",52)
        b.put("selectedAll",true)
        assertEquals(102,tick(4,705))
        second.put("selectedDefense",true).put("picked",202).put("equipped",true)
        assertEquals(500,tick(5,895))
    }

    private fun focusedTargets(vararg actions:Int)=JSONArray(actions.map { action ->
        JSONObject().put("action",action).put("control",if(action==52)402 else 403)
    })

    private data class TargetCase(val s:JSONObject,val b:JSONObject,val first:JSONObject) {
        val hand get()=s.getJSONObject("smartHand")
        val move get()=hand.getJSONArray("moves").getJSONObject(0)
    }

    private fun focusTargetCase(from:Int=52,vararg visible:Int):TargetCase {
        val first=row(10101).put("targetAction",from)
        // A second, unmodified slot exposes any premature advancement. Its
        // existing target is neither A nor B, so B is not a reserved fallback.
        val second=row(10201,2).put("targetAction",54)
        val b=board(first,second).put("focused",true).put("endEnabled",true)
            .put("guardDrawing",false).put("defenseTargets",focusedTargets(*visible))
        val s=state(auto.copy(guardTurns=-1,rules=emptyList())).put("status","running")
        assertEquals(101,SmartBattle.next(s,liveFrame(b,1),100).action?.control?.id)
        first.put("equipped",true)
        assertEquals(201,SmartBattle.next(s,liveFrame(b,2),300).action?.control?.id)
        assertEquals(0,s.getJSONObject("smartHand").getJSONArray("moves").getJSONObject(0).optInt("preferred"))
        return TargetCase(s,b,first)
    }

    private fun TargetCase.tick(gen:Long,time:Long)=SmartBattle.next(s,liveFrame(b,gen),time).action?.control?.id

    @Test fun multiTargetGuardOpensCardThenTracksActionAcrossCameraPan() {
        val first=row(10101).put("targetAction",52)
        val b=board(first,row(10201,2).put("targetAction",53)).put("focused",true)
            .put("guardDrawing",false).put("defenseTargets",focusedTargets(52,53))
        val s=state(auto.copy(guardTurns=-1,rules=emptyList())).put("status","running")
        fun tick(gen:Long,now:Long,x:Double=620.0):CruiseControl? {
            val f=liveFrame(b,gen)
            f.raw.put("capturedElapsed",now).put("displayEpoch",1)
            return SmartBattle.next(s,f.copy(controls=f.controls.map { if(it.id==402)it.copy(x=x) else it }),now).action?.control
        }
        assertEquals(101,tick(1,100)?.id)
        first.put("equipped",true)
        assertEquals(201,tick(2,300)?.id)
        assertFalse(s.getJSONObject("smartInput").has("slotEnd"))
        b.put("selectedAll",false).put("guardDrawing",true)
        first.put("picked",201).put("selectedDefense",true).put("targetAction",0)
        assertNull(tick(3,610,370.0))
        assertNull(tick(3,682,370.0)) // Do not aim twice on one camera sample.
        assertNull(tick(4,715,341.0))
        val target=tick(5,835,340.0)
        assertEquals(402,target?.id)
        assertEquals(340.0,requireNotNull(target).x,0.01)
        assertEquals(52,s.getJSONObject("smartInput").getInt("target"))
        first.put("targetAction",52)
        b.put("selectedAll",true).put("guardDrawing",false)
        assertEquals(102,tick(6,1100)?.id)
    }

    @Test fun focusedGuardPairWaitsForExactTargetBeforeAdvancingInEitherBoardState() {
        for(allSelected in listOf(true,false)) {
            val c=focusTargetCase(52,52,53)
            val sent=c.s.getJSONObject("smartInput")
            assertTrue(sent.getBoolean("guardPair"))
            assertEquals(52,sent.getInt("target"));assertEquals(402,sent.getInt("slotEnd"))
            c.first.put("selectedDefense",true).put("picked",201).put("targetAction",53)
            c.b.put("selectedAll",allSelected)
            assertNull("Do not retoggle, retarget or open slot two on the wrong target",c.tick(3,700))
            assertEquals(0,c.hand.getInt("at"));assertEquals(0,c.hand.optInt("verified"))
            assertFalse(c.move.has("linkedTarget"));assertFalse(SmartBattle.canSubmit(c.s,c.b))
            c.first.put("targetAction",52)
            c.b.put("selectedAll",true)
            assertEquals(102,c.tick(4,900))
            assertEquals(1,c.hand.getInt("at"));assertEquals(1,c.hand.getInt("verified"))
            assertEquals(52,c.move.getInt("linkedTarget"))
        }
    }

    @Test fun focusedGuardPairWithPersistentWrongTargetPausesWithoutConfirmingOrRetoggling() {
        val c=focusTargetCase(52,52,53)
        assertTrue(c.s.getJSONObject("smartInput").getBoolean("guardPair"))
        c.first.put("selectedDefense",true).put("picked",201).put("targetAction",53)
        c.b.put("selectedAll",false)
        assertNull(c.tick(3,700));assertEquals(0,c.hand.getInt("at"))
        assertNull(c.tick(4,1200));assertEquals("running",c.s.getString("status"))
        c.b.put("selectedAll",true)
        assertNull(c.tick(5,7600));assertEquals("paused",c.s.getString("status"))
        assertEquals(0,c.hand.getInt("at"));assertEquals(0,c.hand.optInt("verified"))
        assertFalse(c.move.has("linkedTarget"));assertFalse(SmartBattle.canSubmit(c.s,c.b))
    }

    @Test fun focusedGuardPairCannotSkipAWrongTargetWhileItsCardIsTemporarilyNotPlayable() {
        val c=focusTargetCase(52,52,53)
        assertTrue(c.s.getJSONObject("smartInput").getBoolean("guardPair"))
        c.first.put("selectedDefense",true).put("picked",201).put("targetAction",53).put("playable",false)
        assertNull(c.tick(3,700));assertEquals(0,c.hand.getInt("at"))
        // Past the general 1.6s wait for playable card controls, but the
        // observed wrong link still owns this slot until it is verified.
        assertNull(c.tick(4,2100));assertEquals(0,c.hand.getInt("at"))
        assertEquals(0,c.hand.optInt("skipped"));assertFalse(c.move.has("linkedTarget"))
        c.first.put("playable",true).put("targetAction",52)
        assertEquals(102,c.tick(5,2400));assertEquals(52,c.move.getInt("linkedTarget"))
    }

    @Test fun focusedGuardPickerOnlyCompletesTheExactPairAfterItsTargetReturns() {
        val c=focusTargetCase(52,52,53)
        assertTrue(c.s.getJSONObject("smartInput").getBoolean("guardPair"))
        c.first.put("picked",0).put("targetAction",0)
        c.b.put("selectedAll",false).put("guardDrawing",true).put("defenseTargets",focusedTargets(53))
        assertNull("B being the only exposed target does not substitute for A",c.tick(3,710))
        assertEquals(0,c.hand.getInt("at"));assertEquals("card",c.hand.getString("stage"))
        c.b.put("defenseTargets",focusedTargets(52,53))
        assertEquals(402,c.tick(4,950))
        assertEquals(52,c.s.getJSONObject("smartInput").getInt("target"))
        assertEquals("target",c.hand.getString("stage"));assertEquals(0,c.hand.getInt("at"))
        c.first.put("selectedDefense",true).put("picked",201).put("targetAction",52)
        c.b.put("selectedAll",true).put("guardDrawing",false)
        assertEquals(102,c.tick(5,1250));assertEquals(52,c.move.getInt("linkedTarget"))
    }

    @Test fun focusedGuardWaitingAfterTargetTapNeverAcceptsOrFollowsAnotherTarget() {
        val c=focusTargetCase(52,52,53)
        c.first.put("picked",0).put("targetAction",0)
        c.b.put("selectedAll",false).put("guardDrawing",true)
        assertEquals(402,c.tick(3,700))
        assertEquals("target",c.hand.getString("stage"))
        c.first.put("selectedDefense",true).put("picked",201).put("targetAction",53)
        c.b.put("guardDrawing",false).put("defenseTargets",focusedTargets(53))
        assertNull(c.tick(4,1250));assertEquals(0,c.hand.getInt("at"))
        // Remain in the readback window even after the legacy 1.5s stage timeout.
        assertNull(c.tick(5,2450));assertEquals(0,c.hand.getInt("at"))
        assertFalse(c.move.has("linkedTarget"));assertEquals(0,c.hand.optInt("verified"))
        c.first.put("targetAction",52)
        c.b.put("selectedAll",true)
        assertEquals(102,c.tick(6,2600));assertEquals(52,c.move.getInt("linkedTarget"))
    }

    @Test fun focusedGuardWithoutAnExplicitTargetCanConfirmAValidFirstAutomaticLink() {
        val c=focusTargetCase(0)
        assertEquals(0,c.move.optInt("original"))
        assertEquals(0,c.s.getJSONObject("smartInput").optInt("target"))
        assertFalse(c.s.getJSONObject("smartInput").has("slotEnd"))
        c.first.put("selectedDefense",true).put("picked",201).put("targetAction",53)
        c.b.put("defenseTargets",focusedTargets(53))
        assertEquals(102,c.tick(3,700));assertEquals(1,c.hand.getInt("verified"))
        assertEquals(53,c.move.getInt("linkedTarget"))
    }

    @Test fun rejectedDirectGuardFallsBackToOneSplitPathWithoutSkippingItsSlot() {
        val first=row(10101).put("targetAction",52)
        val second=row(10201,2).put("targetAction",53)
        val b=board(first,second).put("focused",true).put("guardDrawing",false)
            .put("defenseTargets",JSONArray().put(JSONObject().put("action",52).put("control",402))
                .put(JSONObject().put("action",53).put("control",403)))
        val s=state(auto.copy(guardTurns=-1,rules=emptyList()))
        fun tick(gen:Long,at:Long)=SmartBattle.next(s,liveFrame(b,gen),at).action?.control?.id
        assertEquals(101,tick(1,100))
        first.put("equipped",true)
        assertEquals(201,tick(2,300))
        assertEquals(402,s.getJSONObject("smartInput").getInt("slotEnd"))
        s.put("pending",JSONObject().put("id","pair").put("purpose",SmartBattle.PURPOSE)
            .put("control",201).put("slotEnd",402).put("createdAt",300).put("generation",2))
        val rejected=JSONObject().put("id","pair").put("attempted",false)
            .put("delivered",false).put("reason","target_missing")
        assertTrue(SmartBattle.rejected(s,s.getJSONObject("pending"),rejected))
        CruiseReceipts.settle(s,rejected)
        assertEquals(0,s.getJSONObject("smartHand").getInt("at"))
        assertEquals(201,tick(3,600))
        assertFalse(s.getJSONObject("smartInput").has("slotEnd"))
        first.put("picked",0).put("targetAction",0)
        b.put("selectedAll",false).put("guardDrawing",true)
        assertEquals(402,tick(4,920))
        assertEquals(52,s.getJSONObject("smartInput").getInt("target"))
        assertEquals(0,s.getJSONObject("smartHand").getInt("at"))
        first.put("selectedDefense",true).put("picked",201).put("targetAction",52)
        b.put("selectedAll",true).put("guardDrawing",false)
        assertEquals(102,tick(5,1200))
        assertEquals(1,s.getJSONObject("smartHand").getInt("guardPairs"))
    }

    @Test fun focusedSelectedGuardWithZeroTargetNeverAdvancesOrRetoggles() {
        for(recover in listOf(true,false)) {
            val first=row(10101).put("targetAction",52)
            val second=row(10201,2).put("targetAction",53)
            val b=board(first,second).put("focused",true).put("guardDrawing",false)
                .put("defenseTargets",JSONArray().put(JSONObject().put("action",52).put("control",402))
                    .put(JSONObject().put("action",53).put("control",403)))
            val s=state(auto.copy(guardTurns=-1,rules=emptyList()))
            fun tick(gen:Long,at:Long)=SmartBattle.next(s,liveFrame(b,gen),at).action?.control?.id
            assertEquals(101,tick(1,100))
            first.put("equipped",true)
            assertEquals(201,tick(2,300))
            first.put("selectedDefense",true).put("picked",201).put("targetAction",0)
            assertNull(tick(3,700))
            assertEquals(0,s.getJSONObject("smartHand").getInt("at"))
            assertFalse(SmartBattle.canSubmit(s,b))
            assertNull(tick(4,1500))
            if(recover) {
                first.put("targetAction",52)
                assertEquals(102,tick(5,1700))
            } else {
                assertNull(tick(5,5000))
                assertEquals("paused",s.getString("status"))
                assertEquals(0,s.getJSONObject("smartHand").getInt("at"))
                s.put("status","running")
                SmartBattle.resumed(s,60000)
                assertNull(tick(6,61000))
                assertEquals("running",s.getString("status"))
                assertNull(tick(7,63499))
                assertEquals("running",s.getString("status"))
                assertNull(tick(8,63500))
                assertEquals("paused",s.getString("status"))
            }
        }
    }

    @Test fun continueOnlyRenewsReadbackWindowsAndNeverResetsInputsOrBudgets() {
        val move=JSONObject().put("targetReadSince",700).put("controlsSince",800)
            .put("retargets",2).put("paired",true).put("rearmed",true)
        val hand=JSONObject().put("guardFinalSince",500).put("guardAudit",600).put("waitingSince",400)
            .put("since",300).put("generation",2).put("at",1).put("guardPairs",1)
            .put("moves",JSONArray().put(move))
        val input=JSONObject().put("action",1).put("stage","target").put("control",402)
        val s=state().put("smartHand",hand).put("smartInput",input).put("soloDefenseUsed",2)
        SmartBattle.resumed(s,60000)
        assertEquals(60000,hand.getLong("guardFinalSince"));assertEquals(60000,hand.getLong("guardAudit"))
        assertEquals(60000,move.getLong("targetReadSince"));assertEquals(60000,move.getLong("controlsSince"))
        assertFalse(hand.has("waitingSince"))
        assertEquals(300,hand.getLong("since"));assertEquals(2,hand.getLong("generation"))
        assertEquals(1,hand.getInt("at"));assertEquals(1,hand.getInt("guardPairs"))
        assertEquals(2,move.getInt("retargets"));assertTrue(move.getBoolean("paired"));assertTrue(move.getBoolean("rearmed"))
        assertSame(input,s.getJSONObject("smartInput"));assertEquals(2,s.getInt("soloDefenseUsed"))
    }

    @Test fun disablingHelmDoesNotKeepEnforcingItsOldRequiredGuardPlan() {
        val r=row(10315).put("targetAction",52)
        val b=board(r).put("focused",true).put("endEnabled",true)
        val s=state(auto.copy(rules=listOf(SmartRuleGuide.opener(10315))))
        assertEquals(101,SmartBattle.next(s,frame(b),1000).action?.control?.id)
        assertFalse(SmartBattle.canSubmit(s,b))
        s.put("battleOptions",CruiseBattleOptions(smart=SmartPolicy()).json())
        assertTrue(SmartBattle.canSubmit(s,b))
        assertFalse(SmartBattle.next(s,frame(b,6),1400).handled)
        s.put("battleOptions",CruiseBattleOptions(smart=auto.copy(rules=emptyList())).json())
        assertTrue(SmartBattle.canSubmit(s,b))
    }

    @Test fun deliveredGuardPairNeverRetogglesAfterPlayerChangesTheHand() {
        val first=row(10101).put("targetAction",52)
        val b=board(first,row(10201,2).put("targetAction",53)).put("focused",true)
            .put("guardDrawing",false).put("defenseTargets",JSONArray()
                .put(JSONObject().put("action",52).put("control",402)))
        val s=state(auto.copy(guardTurns=-1,rules=emptyList()))
        fun tick(gen:Long,at:Long,userAt:Long=0):Int? {
            val f=liveFrame(b,gen)
            if(userAt>0)f.raw.put("lastUserInput",JSONObject().put("at",userAt))
            return SmartBattle.next(s,f,at).action?.control?.id
        }
        assertEquals(101,tick(1,100))
        first.put("equipped",true)
        assertEquals(201,tick(2,300))
        assertEquals(402,s.getJSONObject("smartInput").getInt("slotEnd"))
        assertNull(tick(3,1400,800))
        assertNull(tick(4,3000,800))
        assertEquals("paused",s.optString("status"))
        assertEquals(0,s.getJSONObject("smartHand").getInt("at"))
        assertFalse(s.getJSONObject("smartHand").getJSONArray("moves").getJSONObject(0).optBoolean("splitOnly"))
    }

    @Test fun splitGuardMissUsesTheOriginalPairBeforeTouchingAnotherPortrait() {
        val first=row(10101).put("targetAction",52)
        val b=board(first,row(10201,2).put("targetAction",53)).put("focused",true)
        val s=state(auto.copy(guardTurns=-1,rules=emptyList()))
        fun tick(gen:Long,t:Long)=CruiseBattle.next(s,liveFrame(b,gen),t)?.control?.id
        assertEquals(101,tick(1,100))
        first.put("equipped",true)
        assertEquals(201,tick(2,300)) // no visible target until opening the drawer
        first.put("picked",0).put("targetAction",0)
        b.put("selectedAll",false).put("guardDrawing",true)
            .put("defenseTargets",JSONArray().put(JSONObject().put("action",52).put("control",402)))
        assertEquals(402,tick(3,650))
        b.put("guardDrawing",false)
        assertEquals(201,tick(4,1300))
        assertEquals(402,s.getJSONObject("smartInput").optInt("slotEnd"))
        assertEquals(0,s.getJSONObject("smartHand").optInt("at"))
        assertNull(tick(5,1740))
        first.put("selectedDefense",true).put("picked",201).put("targetAction",52)
        assertEquals(102,tick(6,1930))
    }

    @Test fun restoredAttackCannotSatisfyAConditionalGuardEvenWhenStartIsReady() {
        for (focused in listOf(false,true)) {
            val first=row(10315).put("targetAction",52)
            val b=board(first).put("focused",focused).put("endEnabled",true)
            val s=state(auto.copy(rules=listOf(SmartRuleGuide.opener(10315))))
            fun tick(gen:Long)=CruiseBattle.next(s,liveFrame(b,gen),gen*300)?.control?.id
            assertEquals(101,tick(1))
            first.put("selectedDefense",true).put("equipped",true).put("picked",201)
            assertFalse(SmartBattle.next(s,liveFrame(b,2),600).handled)
            first.put("selectedDefense",false).put("picked",11)
            assertEquals(201,tick(3))
            assertNull(tick(4))
            first.put("selectedDefense",true).put("picked",201)
            assertEquals(500,tick(5))
        }
    }

    @Test fun conditionalGuardMustRemainVisibleAtFinalStartEvenWithReadyButton() {
        for(focused in listOf(false,true)) {
            val first=row(10315).put("targetAction",52)
            val b=board(first).put("focused",focused).put("endEnabled",true)
            val s=state(auto.copy(rules=listOf(SmartRuleGuide.opener(10315))))
            assertEquals(101,CruiseBattle.next(s,liveFrame(b,1),300)?.control?.id)
            first.put("selectedDefense",true).put("equipped",true).put("picked",201)
            assertFalse(SmartBattle.next(s,liveFrame(b,2),600).handled)
            assertTrue(SmartBattle.canSubmit(s,b))
            first.put("selectedDefense",false).put("picked",11)
            assertFalse("A ready Start cannot replace the required guard",SmartBattle.canSubmit(s,b))
            b.put("defenseComplete",false).put("defenseSlots",JSONArray())
            assertTrue("An incomplete hand must not take the completed-hand shortcut",
                SmartBattle.next(s,liveFrame(b,3),900).handled)
            assertFalse(SmartBattle.canSubmit(s,b))
            b.put("defenseComplete",true).put("defenseSlots",JSONArray().put(first))
            first.put("selectedDefense",true).put("picked",201)
            assertEquals(500,CruiseBattle.next(s,liveFrame(b,4),1200)?.control?.id)
        }
    }

    @Test fun guardWaitStartsAtTheReceiptEvenIfTheInputSpentTimeInTransit() {
        val r=row(10315)
        val b=board(r).put("focused",false).put("endEnabled",true)
        val s=state(auto.copy(rules=listOf(SmartRuleGuide.opener(10315))))
        assertEquals(101,CruiseBattle.next(s,liveFrame(b,1),1000)?.control?.id)
        s.put("pending",JSONObject().put("purpose",SmartBattle.PURPOSE).put("id","a").put("createdAt",1000)
            .put("generation",1).put("control",101).put("smartInput",s.getJSONObject("smartInput")))
        CruiseReceipts.settle(s,JSONObject().put("id","a").put("delivered",true).put("attempted",true).put("at",2850))
        assertNull(CruiseBattle.next(s,liveFrame(b,2),2900))
        assertEquals(0,s.getJSONObject("smartHand").optInt("at"))
        r.put("equipped",true)
        assertEquals(201,CruiseBattle.next(s,liveFrame(b,3),3080)?.control?.id)
    }

    @Test fun openerUsesWholeLiveHandOfOnlyTheChosenIdentity() {
        val rule = SmartRuleGuide.opener(10315)
        val p = SmartRuleGuide.prioritize(auto, rule)
        fun guards(b: JSONObject, policy: SmartPolicy = p) =
            SmartPlanner.plan(b, policy).filter { it.guard && it.source == "规则 1" }.map { it.action }
        for (focused in listOf(false, true)) {
            val second = row(10315, 2, 1)
            val other = row(10314, 3)
            val b = board(row(10315), second, other).put("focused", focused)
            assertEquals(listOf(1, 2), guards(b))
            assertTrue(guards(b.put("round", 2)).isEmpty())
            b.put("round", 1)
            val pair = second.getJSONArray("hand")
            val last = pair.getJSONObject(1)
            last.put("tier", 3).put("skill", 1031503)
            assertTrue(guards(b).isEmpty())
            assertEquals(listOf(1), guards(b, SmartPolicy(true, listOf(rule.copy(wholeHand = false)))))
            last.put("tier", 0)
            assertTrue(guards(b).isEmpty())
            last.put("tier", 2).put("id", 21)
            assertTrue(guards(b).isEmpty())
            pair.remove(1)
            assertTrue(guards(b).isEmpty())
            assertTrue(guards(board(row(10314))).isEmpty())
            assertTrue(guards(board(row(10315)).put("turnKnown",false)).isEmpty())
            assertTrue(guards(board(row(10315)).put("slotCount",2)).isEmpty())
        }
    }

    @Test fun priorityTemplateDrivesStandaloneAndCruiseThroughSameGuardPath() {
        val p = SmartRuleGuide.prioritize(auto, SmartRuleGuide.opener(10315))
        for (focused in listOf(false, true)) for (standalone in listOf(true, false)) {
            val r = row(10315).put("targetAction", 52)
            val b = board(r).put("focused", focused).put("endEnabled",true)
            val s = state(p).put("status", "running")
            val next = if (standalone) {
                s.put("smartOnly", true)
                CruiseBattle.next(s, frame(b), 1000)
            } else {
                val plan = AutomationPlan(listOf(AutomationStep(AutomationJob.Mirror, 1)), AutomationBudget(),
                    battleOptions = CruiseBattleOptions(smart = p))
                s.put("plan", plan.json())
                CruisePlanRunner.next(s, frame(b), 1000)
            }
            assertEquals("focused=$focused standalone=$standalone", 101, next?.control?.id)
            r.put("equipped", true)
            assertEquals(201, SmartBattle.next(s, frame(b, 6), 1400).action?.control?.id)
        }
    }

    @Test fun starterAndAdvancedRulesRoundTripWithoutErasingGuardsOrTuning() {
        val rule = SmartRuleGuide.opener(10315)
        val advanced = rule.copy(identity=11298, every=2, maxSanity=15, slot=2, target=SmartTarget.Weak,
            venue=SmartVenue.Mirror, effect="Shield", minCount=2, lineup=listOf(10315), atLeast=1)
        val tuned = standardRules.first { it.family == SmartFamily.Reload }.copy(wholeHand = true)
        val old = rule.copy(wholeHand=false)
        assertFalse(old.json().has("wholeHand"))
        assertEquals(old, SmartRule.parse(old.json()))
        val before = SmartPolicy(false, listOf(advanced, tuned, rule.copy(enabled=false), old),
            guardTurns=3, guardFirstTurn=2, guardGift=41, guardIdentity=11298)
        val after = SmartRuleGuide.prioritize(before, rule)
        assertTrue(SmartRuleGuide.starter(SmartPolicy()))
        assertFalse(SmartRuleGuide.starter(before))
        assertFalse(after.enabled)
        assertEquals(listOf(rule, advanced, tuned, old), after.rules)
        assertEquals(after, SmartRuleGuide.prioritize(after, rule))
        assertEquals(after, SmartPolicy.parse(after.json()))
        assertEquals(after, SmartRuleShare.preview(SmartRuleShare.export(after), before))
        assertEquals(after.rules, SmartRuleGuide.automatic(after).rules)
        assertEquals(0, SmartRuleGuide.automatic(after).guardGift)
        assertTrue(SmartRuleGuide.simple(rule))
        assertFalse(SmartRuleGuide.simple(advanced))
        assertEquals("首回合没抽到三技能就守备", SmartRuleGuide.sentence(rule, SmartSkillBook.current))
        assertTrue(SmartRuleGuide.contradictory(rule.copy(move=SmartMove.Third)))
        assertFalse(SmartRuleGuide.contradictory(rule))
        val full = SmartPolicy(true, List(64){old})
        assertEquals(full, SmartRuleGuide.prioritize(full, rule))
    }

    @Test fun noTeamIdListNeededForNewPersonalitiesAndOneSlotCannotStealAnotherActorsCard() {
        val ids = SmartRuleGuide.actors(listOf(FormationMember(2,10298,0,emptyList()), FormationMember(3,10315,1,emptyList())))
        assertEquals(listOf(10315,10298), ids)
        val book = SmartSkillBook.decode(listOf("Personalities.json")) {
            JSONObject().put("dataList", JSONArray().put(JSONObject()
                .put("name", "浮士德").put("title", "新司书").put("id", 10298)))
        }
        assertTrue(SmartRuleGuide.scope(10298, book).contains("新司书"))
        val actor = row(10298)
        val mate = row(10315,2)
        mate.getJSONArray("hand").getJSONObject(0).put("tier",3)
        val p = SmartPolicy(true,listOf(SmartRuleGuide.opener(0)))
        assertEquals(10298, SmartPlanner.plan(board(actor,mate),p).single().identity)
    }

    @Test fun spiderEvadeStartsAtZeroOnlyWithADeployedSpiderAlly() {
        val ryoshu=row(10415)
        val ally=row(10716,2)
        fun steps(b:JSONObject,p:SmartPolicy=auto)=SmartPlanner.plan(b,p).filter{it.source==SmartFamily.Spider.title&&it.guard}
        assertEquals(1,steps(board(ryoshu,ally)).size)
        assertEquals(1,steps(board(ryoshu,row(10314,2))).size)
        assertTrue(steps(board(ryoshu,row(10101,2))).isEmpty())
        assertTrue(steps(board(ryoshu,ally.put("hp",0))).isEmpty())
        assertTrue(steps(board(ryoshu)).isEmpty())
        val threshold=auto.copy(rules=auto.rules.map{if(it.family==SmartFamily.Spider)it.copy(threshold=1) else it})
        val saved=SmartPolicy.parse(threshold.json())
        assertTrue(steps(board(ryoshu,row(10814,2)),saved).isEmpty())
        ryoshu.put("effects",JSONArray().put(JSONObject().put("key","SojiRyoshuEntangle").put("stack",1)))
        assertEquals(1,steps(board(ryoshu,row(10814,2)),saved).size)
    }
    @Test fun inactiveHouseMembersDoNotBecomeImaginaryGuardTargets() {
        val onlySpider=auto.copy(rules=auto.rules.filter{it.family==SmartFamily.Spider})
        val ally=row(10215,3).put("unableToAct",true).put("playable",false)
            .put("picked",0).put("hand",JSONArray())
        val b=board(row(10415),row(10415,2,1),ally)
        fun count()=SmartPlanner.plan(b,onlySpider).count{it.guard}
        ally.remove("hp")
        assertEquals(0,count())
        ally.put("hp",0)
        assertEquals(0,count())
        ally.put("hp",33).put("staggered",true)
        assertEquals(1,count())
        ally.put("unit",0)
        assertEquals(0,count())
    }

    @Test fun spiderEvadeRespectsLimitsAndRetainsEchoshear() {
        val a=row(10415)
        val b=row(10415,2,1)
        val c=row(10415,3,1)
        fun steps(vararg rows:JSONObject)=SmartPlanner.plan(board(*rows),auto).filter{it.source==SmartFamily.Spider.title&&it.guard}
        assertEquals(1,steps(a,b,c,row(10115,4)).size)
        assertEquals(2,steps(a,b,c,row(10115,4),row(10314,5),row(10814,6)).size)
        a.put("selectedDefense",true)
        assertTrue(steps(a,b,c,row(10115,4)).isEmpty())
        b.getJSONArray("hand").getJSONObject(1).put("skill",1041507).put("tier",3)
        assertEquals(3,steps(a,b,c,row(10115,4),row(10314,5)).single().action)
    }
    @Test fun resonanceAndSpeed() {
        assertEquals(6,SmartPlanner.resonant(listOf(true,true,true,false,true,true,true)).size)
        assertTrue(SmartPlanner.resonant(listOf(true,true,false,true,true,false,true,true)).isEmpty())
        val rows=listOf(11115,10715,10814,11012,10306,10507).mapIndexed{i,id->row(id,i+1)}
        val b=board(*rows.toTypedArray())
        val moves=SmartPlanner.plan(b,auto)
        assertEquals(5,moves.count{it.guard})
        assertEquals(1050702,moves.single{it.identity==10507}.skill)
        rows.forEach{it.put("incoming",0)}
        assertTrue(SmartPlanner.plan(b,auto).isEmpty())
        rows.first().put("incoming",1)
        rows.last().put("playable",false)
        assertTrue(SmartPlanner.plan(b,auto).isEmpty())
    }
    @Test fun mixedAndMultiSlot() {
        val team=listOf(10715,10715,10715,10814,11012,10101).mapIndexed{i,id->row(id,i+1,id)}
        val moves=SmartPlanner.plan(board(*team.toTypedArray()),auto)
        assertEquals(2,moves.count{it.guard&&it.identity==10715})
        assertEquals(1010102,moves.single{it.identity==10101}.skill)
        assertFalse(moves.single{it.action==3}.guard)
    }
    @Test fun clashEstimateUsesSanityAndSkipsUnknownOdds() {
        val hand=row(10115).getJSONArray("hand")
        val enemy=JSONObject().put("power",4).put("scale",0).put("coins",1)
        assertNull(CruiseSmartClash.estimate(hand.getJSONObject(1),35,enemy))
        enemy.put("sanity",0)
        assertEquals(1.0,CruiseSmartClash.estimate(hand.getJSONObject(1),35,enemy)!!,0.001)
        assertEquals(0.0,CruiseSmartClash.estimate(hand.getJSONObject(0),35,enemy)!!,0.001)
        val r=row(10115).put("targetAction",72).put("threats",JSONArray().put(enemy.put("action",72)))
        assertEquals(1011502,SmartPlanner.plan(board(r),auto).single().skill)
    }
    @Test fun soloProtectsSlash() {
        val r=row(10415)
        assertTrue(SmartPlanner.plan(board(r),auto).single().guard)
        val r2=row(10415,2,1)
        r2.getJSONArray("hand").getJSONObject(1).put("skill",1041507).put("tier",3)
        val plan=SmartPlanner.plan(board(r,r2),auto)
        assertEquals(1,plan.count{it.guard})
        assertEquals(1041507,plan.single{!it.guard}.skill)
        assertTrue(SmartPlanner.plan(board(r,row(10101,2)),auto).isEmpty())
    }

    @Test fun ordinarySoloGuardDoesNotRequireAnEnemySlotForItsThreatRecommendation() {
        val r=row(10415).put("targetAction",0).put("threats",JSONArray()
            .put(JSONObject().put("action",52).put("speed",7)))
        val b=board(r).put("focused",false).put("endEnabled",true)
        val s=state(auto.copy(rules=auto.rules.filter{it.family==SmartFamily.Solo}))
        assertEquals(101,CruiseBattle.next(s,frame(b,1),1000)?.control?.id)
        val move=s.getJSONObject("smartHand").getJSONArray("moves").getJSONObject(0)
        assertTrue(move.getBoolean("guard"));assertEquals(52,move.getInt("preferred"))
        r.put("selectedDefense",true).put("equipped",true).put("picked",201)
        assertEquals("start",CruiseBattle.next(s,frame(b,2),1300)?.purpose)
        assertTrue(SmartBattle.canSubmit(s,b));assertEquals(0,r.getInt("targetAction"))
    }
    @Test fun rabbitConsentRulesAreEphemeral() {
        val b=board(row(10212),row(10512,2),row(10115,3))
        val s=state(auto.copy(rules=auto.rules.filter{it.family!=SmartFamily.Rabbit}))
        assertFalse(SmartBattle.prepareEgos(s,b,SmartBattle.explicit(s)))
        val explicit=CruiseEgoRule(10115,20107,fromTurn=3,toTurn=3)
        val options=CruiseBattleOptions(egoRules=listOf(explicit),smart=auto)
        s.put("battleOptions",options.json())
        assertTrue(SmartBattle.prepareEgos(s,b,options))
        val out=CruiseBattleOptions.parse(s.getJSONObject("battleOptions"))
        assertEquals(listOf(20107,20211,20510),out.egoRules.map{it.ego})
        assertTrue(out.egoRules.drop(1).all{it.shortage==CruiseEgoShortage.Retry&&!it.allowFriendlyFire&&!it.allowUnstableOverclock})
        assertFalse(SmartBattle.prepareEgos(s,b,out))
        SmartBattle.finished(s)
        assertEquals(options,CruiseBattleOptions.parse(s.getJSONObject("battleOptions")))
    }
    @Test fun futureIdentityConditionalRuleAndFallthrough() {
        val slot=row(11297).put("effects",JSONArray().put(JSONObject().put("key","Other").put("stack",3)))
        val rule=SmartRule(11297,SmartMove.Second,from=2,every=2,minSanity=30,hpAtMost=80,missing=3,effect="Other",minStacks=3)
        val p=auto.copy(rules=listOf(SmartRule(move=SmartMove.Third),rule))
        val battle=board(slot)
        assertTrue(SmartPlanner.plan(battle,p).isEmpty())
        assertEquals(1129702,SmartPlanner.plan(battle.put("round",4),p).single().skill)
        for(k in listOf("sanity","hp","effects","playable")) {
            val old=slot.remove(k);assertTrue(SmartPlanner.plan(battle,p).isEmpty());slot.put(k,old)
        }
        assertTrue(SmartPlanner.plan(battle.put("slotCount",2),p).isEmpty())
    }
    @Test fun ordinaryAndFocusedFightsShareLiveRulesWithEveryBattleJob() {
        val jobs=listOf(AutomationJob.Experience,AutomationJob.Thread,AutomationJob.Mirror,AutomationJob.Battle)
        for(job in jobs)for(focused in listOf(false,true)) {
            val plan=AutomationPlan(listOf(AutomationStep(job,1)),AutomationBudget(),
                battleOptions=CruiseBattleOptions(smart=auto))
            val current=state().put("plan",plan.json()).put("status","running")
            val battle=board(row(10415)).put("focused",focused).put("endEnabled",true)
            val action=CruisePlanRunner.next(current,frame(battle),1000)
            assertEquals("$job focused=$focused",SmartBattle.PURPOSE,action?.purpose)
            assertEquals(101,action?.control?.id)
            assertTrue(current.optBoolean("seenBattle"))
            assertFalse(current.has("smartOnly"))
        }
    }

    @Test fun standaloneNeverNavigatesOrClaimsAndCanWaitForAnotherBattle() {
        val current=state().put("smartOnly",true).put("status","running")
        val quiet=frame(JSONObject().put("active",false))
        assertNull(CruiseBattle.next(current,quiet,1000))
        assertNull(CruiseBattle.next(current,quiet,6000))
        assertEquals("waiting",current.optString("status"))
        assertFalse(current.has("battlePhase"))
        assertTrue(SmartBattle.enabled(current))
    }

    @Test fun oneSelectionAndFreshReceipts() {
        val r=row(10415);val b=board(r);val s=state()
        assertEquals(101,SmartBattle.next(s,frame(b),1000).action?.control?.id)
        r.put("equipped",true)
        assertNull(SmartBattle.next(s,frame(b),1200).action)
        assertEquals(201,SmartBattle.next(s,frame(b,6),1320).action?.control?.id)
        r.put("selectedDefense",true)
        assertFalse(SmartBattle.next(s,frame(b,7),1500).handled)
        assertTrue(s.getString("smartEvidence").contains("confirmed=1"))
        assertFalse(SmartBattle.next(s,frame(b,8),1700).handled)
    }
    @Test fun focusedRyoshuKeepsPortraitGuardAndTargetsOnFreshFrameBeforeStarting() {
        val r=row(10415).put("targetAction",52)
        val battle=board(r,row(10716,2).put("targetAction",53)).put("focused",true)
        val s=state(auto.copy(rules=auto.rules.filter{it.family==SmartFamily.Spider}))
        fun step(gen:Long,now:Long)=CruiseBattle.next(s,frame(battle,gen),now)?.control?.id
        assertEquals(101,step(5,1000))
        r.put("selectedDefense",true).put("equipped",true).put("picked",201).put("targetAction",0)
        battle.put("selectedAll",false)
        assertNull(step(6,1300))
        battle.put("defenseTargets",JSONArray().put(JSONObject().put("action",52).put("control",402)))
        assertEquals(402,step(7,1500))
        assertEquals(52,s.getJSONObject("smartInput").getInt("target"))
        assertNull(step(7,1810))
        r.put("targetAction",52)
        battle.put("selectedAll",true).put("endEnabled",true)
        assertEquals(500,step(8,1990))
        assertEquals(1,s.getJSONObject("smartHand").getInt("confirmed"))
    }

    @Test fun focusedGuardSurvivesMissingSlotAndUsesLiveIncomingWhenOriginalVanished() {
        val r=row(10415).put("targetAction",55).put("threats",JSONArray().put(JSONObject().put("action",52)))
        val b=board(r).put("focused",true)
        val s=state()
        assertEquals(101,SmartBattle.next(s,frame(b),1000).action?.control?.id)
        b.put("selectedAll",false).put("defenseSlots",JSONArray())
        assertNull(SmartBattle.next(s,frame(b,6),1300).action)
        r.put("equipped",true).put("picked",0).put("targetAction",0)
        b.put("defenseSlots",JSONArray().put(r))
        assertEquals(201,SmartBattle.next(s,frame(b,7),1480).action?.control?.id)
        b.put("defenseTargets",JSONArray().put(JSONObject().put("action",52).put("control",402)))
        assertEquals(402,SmartBattle.next(s,frame(b,8),1810).action?.control?.id)
        r.put("selectedDefense",true).put("targetAction",52)
        assertFalse(SmartBattle.next(s,frame(b.put("selectedAll",true),9),2110).handled)
    }

    @Test fun noFocusedResetWhenNoLiveTargetOrAnUnconfirmedTap() {
        for(visible in listOf(true,false)) {
            val r=row(10415).put("targetAction",52)
            val b=board(r).put("focused",true)
            val s=state()
            assertEquals(101,SmartBattle.next(s,frame(b),1000).action?.control?.id)
            b.put("selectedAll",false)
            r.put("selectedDefense",true).put("equipped",true).put("targetAction",0)
            if(visible)b.put("defenseTargets",JSONArray().put(JSONObject().put("action",52).put("control",402)))
            val target=SmartBattle.next(s,frame(b,6),1400).action?.control?.id
            assertEquals(if(visible)402 else null,target)
            for(gen in 7L..10L)assertNull(SmartBattle.next(s,frame(b,gen),gen*500).action)
            assertFalse(s.has("smartInput"))
        }
    }

    @Test fun focusedGuardDoesNotResetWhenAnotherAttackLosesItsLink() {
        val r=row(10415).put("targetAction",52)
        val tail=row(10716,2).put("targetAction",53)
        val b=board(r,tail).put("focused",true)
        val s=state(auto.copy(rules=auto.rules.filter{it.family==SmartFamily.Spider}))
        fun step(gen:Long):Int? {
            val f=frame(b,gen)
            val controls=f.controls+CruiseControl(21,"hand/21", emptyList(),90.0,90.0,role="battle_smart_skill")
            return SmartBattle.next(s,CruiseFrame(12,gen,3000,1600,720,controls,"battle",f.raw),gen*400).action?.control?.id
        }
        assertEquals(101,step(5))
        b.put("selectedAll",false)
        r.put("selectedDefense",true).put("equipped",true)
        tail.put("picked",0).put("targetAction",0)
        assertEquals(21,step(6))
        b.put("defenseTargets",JSONArray().put(JSONObject().put("action",53).put("control",402)))
        assertEquals(402,step(7))
        assertEquals(2,s.getJSONObject("smartInput").getInt("action"))
        tail.put("picked",21).put("targetAction",53)
        b.put("selectedAll",true)
        assertNull(step(8))
        assertEquals(1,s.getJSONObject("smartHand").getInt("confirmed"))
    }

    @Test fun aPickedAttackWithALostTargetUsesOnlyTheVerifiedSlotPairAfterGuard() {
        for (change in listOf("none","user","card","target","other","missing","drawing")) {
            val guard=row(10415).put("targetAction",52)
            val tail=row(10716,2).put("targetAction",53)
            val b=board(guard,tail).put("focused",true).put("guardDrawing",false)
                .put("defenseTargets",JSONArray().put(JSONObject().put("action",53).put("control",402)))
            val s=state(auto.copy(rules=auto.rules.filter{it.family==SmartFamily.Spider}))
            fun tick(gen:Long):CruiseBattle.Action? {
                val f=frame(b,gen)
                val controls=f.controls+CruiseControl(21,"hand/21",emptyList(),90.0,90.0,role="battle_smart_skill")
                f.raw.put("width",1600).put("height",720).put("controls",JSONArray(controls.map {
                    JSONObject().put("id",it.id).put("role",it.role).put("x",it.x).put("y",it.y)
                        .put("enabled",true).put("centered",true).put("located",true) }))
                if(change=="user"&&gen>5)f.raw.put("lastUserInput",JSONObject().put("at",2200))
                return SmartBattle.next(s,f.copy(controls=controls),gen*400).action
            }
            assertEquals(101,tick(5)?.control?.id)
            guard.put("selectedDefense",true).put("equipped",true)
            b.put("selectedAll",false)
            tail.put("targetAction",0)
            when(change) {
                "card" -> tail.put("picked",22)
                "target" -> tail.put("targetAction",55)
                "other" -> guard.put("targetAction",0)
                "missing" -> b.remove("defenseTargets")
                "drawing" -> b.put("guardDrawing",true)
            }
            val next=tick(6)
            if(change!="none"){assertNull(change,next);continue}
            assertEquals(21,next?.control?.id)
            val request=s.getJSONObject("smartInput")
            assertEquals(402,request.getInt("slotEnd"))
            assertEquals(53,request.getInt("target"))
            assertEquals(21,request.getInt("picked"))
            assertNull(tick(7))
            tail.put("targetAction",53)
            b.put("selectedAll",true)
            assertNull(tick(8))
            assertTrue(guard.getBoolean("selectedDefense"))
        }
    }

    @Test fun aLostGuardPairRequiresTheOriginalDefenseAndBothLiveEndpoints() {
        val first=row(10101).put("targetAction",52)
        val second=row(10201,2).put("targetAction",53)
        val b=board(first,second).put("focused",true).put("guardDrawing",false)
            .put("defenseTargets",JSONArray().put(JSONObject().put("action",52).put("control",402)))
        val s=state(auto.copy(guardTurns=-1,rules=emptyList()))
        fun step(gen:Long):Int? {
            val f=frame(b,gen)
            val controls=f.controls.map{if(it.id==402)it.copy(x=620.0)else it}+
                CruiseControl(102,"p2",emptyList(),200.0,500.0,"battle_defense_portrait")
            f.raw.put("width",1600).put("height",720).put("controls",JSONArray(controls.map {
                JSONObject().put("id",it.id).put("role",it.role).put("x",it.x).put("y",it.y)
                    .put("enabled",true).put("centered",true).put("located",true) }))
            return CruiseBattle.next(s,f.copy(controls=controls),gen*400)?.control?.id
        }
        assertEquals(101,step(5))
        first.put("equipped",true).put("picked",0).put("targetAction",0)
        b.put("selectedAll",false)
        assertEquals(201,step(6))
        assertEquals(402,s.getJSONObject("smartInput").getInt("slotEnd"))
        assertEquals(52,s.getJSONObject("smartInput").getInt("target"))
        assertNull(step(7)) // The two-ended gesture already owns this exact enemy.
        first.put("selectedDefense",true).put("picked",201).put("targetAction",52)
        b.put("selectedAll",true)
        assertEquals(102,step(8))
        second.put("selectedDefense",true).put("equipped",true).put("picked",202)
        first.put("selectedDefense",false).put("picked",0).put("targetAction",0).put("defense",999)
        b.put("selectedAll",false)
        assertNull(step(9))
        first.put("defense",201)
        assertEquals(201,step(10))
        assertEquals(402,s.getJSONObject("smartInput").getInt("slotEnd"))
        assertNull(step(11))
        first.put("selectedDefense",true).put("targetAction",52).put("picked",201)
        b.put("selectedAll",true).put("endEnabled",true)
        assertEquals(500,step(12))
        assertFalse(s.has("smartInput"))
    }

    private fun finishedFocusedOrder(s:JSONObject):JSONObject {
        val order=JSONObject().put("action",1).put("identity",10315).put("skill",1031502)
            .put("control",999).put("ordered",true).put("preferred",52).put("original",53)
        return JSONObject().put("scope","12/54/1").put("focused",true).put("orders",1)
            .put("at",1).put("moves",JSONArray().put(order)).put("links",JSONArray().put(order))
            .put("generation",1).put("since",1000).also{s.put("smartHand",it)}
    }

    @Test fun orderedFocusedCardWithLostTargetRelinksTheLiveCardToTheExactEnemy() {
        val s=state()
        val hand=finishedFocusedOrder(s).put("orderWait",1000)
        val r=row(10315).put("picked",12).put("targetAction",0)
        val b=board(r).put("focused",true).put("selectedAll",false).put("guardDrawing",false)
            .put("defenseTargets",JSONArray().put(JSONObject().put("action",52).put("control",402))
                .put(JSONObject().put("action",53).put("control",403)))
        val result=SmartBattle.next(s,liveFrame(b,2),5000)
        assertEquals(12,result.action?.control?.id)
        val input=s.getJSONObject("smartInput")
        assertTrue(input.getBoolean("repairLink"))
        assertEquals(402,input.getInt("slotEnd"))
        assertFalse(hand.has("orderWait"))
        assertFalse(com.lody.virtual.client.automation.LimbusSmartInput.ordersMatch(b,hand))
        assertNull(SmartBattle.next(s,liveFrame(b,3),6700).action)
        assertEquals(1,hand.getInt("pairRepairs"))
        r.put("targetAction",52)
        b.put("selectedAll",true).put("endEnabled",true)
        assertEquals(500,CruiseBattle.next(s,liveFrame(b,4),7000)?.control?.id)
    }

    @Test fun resumedFocusedAnimationGetsBoundedGraceWithoutSubmitting() {
        val s=state().put("status","running")
        finishedFocusedOrder(s)
        val b=board().put("focused",true).put("slotCount",7).put("endEnabled",true)
            .put("barRead",7).put("defenseComplete",false)
        SmartBattle.resumed(s,2000)
        val initial=SmartBattle.next(s,liveFrame(b,2),2100)
        assertTrue(initial.handled)
        assertNull(initial.action)
        assertNull(SmartBattle.next(s,liveFrame(b,3),41000).action)
        assertEquals("running",s.getString("status"))
        val timedOut=SmartBattle.next(s,liveFrame(b,4),93000)
        assertTrue(timedOut.handled)
        assertNull(timedOut.action)
        assertEquals("paused",s.getString("status"))
    }

    @Test fun focusedGuardRepairsOnlyTheOpenReticleThenContinuesTheOtherSix() {
        val slots=(1..7).map { row(10001+it*100,it).put("targetAction",52) }
        val battle=board(*slots.toTypedArray()).put("focused",true).put("defenseTargets",JSONArray()
            .put(JSONObject().put("action",52).put("control",402)))
        val s=state(auto.copy(guardTurns=-1,rules=emptyList()))
        fun step(gen:Long,now:Long,y:Double=200.0):Int? {
            val f=frame(battle,gen)
            val controls=f.controls.map{if(it.id==402)it.copy(y=y)else it}+
                (2..7).map{CruiseControl(100+it,"p$it",emptyList(),it*100.0,500.0,"battle_defense_portrait")}
            val visible=if(gen==10L)controls.filterNot{it.role=="battle_defense_portrait"}else controls
            return SmartBattle.next(s,f.copy(controls=visible),now).action?.control?.id
        }
        assertEquals(101,step(5,1000))
        val first=slots.first().put("equipped",true).put("picked",0).put("targetAction",0)
        battle.put("selectedAll",false)
        assertEquals(201,step(6,1150))
        assertEquals(402,step(7,1450))
        assertNull(step(8,2030,270.0))
        assertEquals(402,step(9,2200,270.0))
        assertEquals(0,s.getJSONObject("smartHand").getInt("at"))
        assertFalse(SmartBattle.canSubmit(s,battle))
        first.put("selectedDefense",true).put("picked",201).put("targetAction",52)
        battle.put("selectedAll",true)
        assertNull(step(10,2410))
        assertEquals(1,s.getJSONObject("smartHand").getInt("at"))
        assertEquals("等待守备栏归位",s.optString("label"))
        for(i in 2..7){
            assertEquals(100+i,step(9L+i,2300L+200*i))
            slots[i-1].put("selectedDefense",true).put("picked",200+i).put("equipped",true)
        }
        assertNull(step(17,3900))
        assertEquals(7,s.getJSONObject("smartHand").getInt("confirmed"))
        assertTrue(SmartBattle.canSubmit(s,battle))
    }

    @Test fun resumeWithoutAPresetOnlyCompletesAnUnambiguousGuard() {
        val r=row(10415).put("targetAction",0).put("picked",0).put("equipped",true)
        val b=board(r).put("focused",true).put("selectedAll",false)
            .put("defenseTargets",JSONArray().put(JSONObject().put("action",52).put("control",402)))
        val s=state(auto.copy(guardTurns=-1,rules=emptyList())).apply{remove("battlePhase")}
        assertNull(CruiseBattle.next(s,frame(b),1000))
        assertEquals(402,CruiseBattle.next(s,frame(b,6),1400)?.control?.id)
        assertEquals(402,CruiseBattle.next(s,frame(b,7),2000)?.control?.id)
        assertEquals(402,CruiseBattle.next(s,frame(b,8),2600)?.control?.id)
        assertNull(CruiseBattle.next(s,frame(b,9),3600))
        assertNull(CruiseBattle.next(s,frame(b,10),6000))
        assertEquals("paused",s.optString("status"))
        val other=row(10212,2).put("targetAction",0).put("picked",0)
        assertNull(FocusedGuard.missing(listOf(r,other)))
        assertNull(SmartBattle.pendingGuard(b,auto.copy(guardTurns=-1,guardIdentity=10315)))
    }

    @Test fun idleFocusedPickerRearmsOnlyItsUnlinkedGuardOnce() {
        val r=row(10415).put("targetAction",52)
        val locked=row(10101,2).put("playable",false).put("picked",0)
        val finished=row(10315,3).put("equipped",true).put("selectedDefense",true).put("picked",203).put("targetAction",52)
        val b=board(r,locked,finished).put("focused",true).put("defenseTargets",JSONArray()
            .put(JSONObject().put("action",52).put("control",402)))
        val s=state(auto.copy(guardTurns=-1,rules=emptyList()))
        fun step(gen:Long,ms:Long)=SmartBattle.next(s,frame(b,gen),ms).action?.control?.id
        assertEquals(101,step(5,1000))
        r.put("equipped",true).put("picked",0).put("targetAction",0)
        b.put("selectedAll",false).put("guardDrawing",false)
        assertEquals(201,step(6,1150))
        assertEquals(402,step(7,1450))
        assertEquals(402,step(8,2000))
        assertNull(step(9,2200))
        assertEquals(201,step(10,2500))
        assertTrue(s.getJSONObject("smartInput").getBoolean("rearm"))
        assertFalse(SmartBattle.canSubmit(s,b))
        assertEquals(402,step(11,2850))
        assertEquals(402,step(12,3390))
        assertNull(step(15,4090))
        r.put("selectedDefense",true).put("picked",201).put("targetAction",52)
        b.put("selectedAll",true)
        assertNull(step(16,4200))
        assertTrue(SmartBattle.canSubmit(s,b))
        assertTrue(finished.getBoolean("selectedDefense"))
    }

    @Test fun activePickerChangedCardAndManualTouchCannotRearm() {
        for (condition in listOf("drawing","changed","user","unknown")) {
            val r=row(10415).put("targetAction",52)
            val b=board(r).put("focused",true).put("defenseTargets",JSONArray()
                .put(JSONObject().put("action",52).put("control",402)))
            val s=state(auto.copy(guardTurns=-1,rules=emptyList()))
            SmartBattle.next(s,frame(b),1000)
            r.put("equipped",true).put("picked",0).put("targetAction",0)
            b.put("selectedAll",false)
            SmartBattle.next(s,frame(b,6),1200)
            SmartBattle.next(s,frame(b,7),1550)
            SmartBattle.next(s,frame(b,8),2100)
            if(condition!="unknown")b.put("guardDrawing",condition=="drawing")
            if(condition=="changed")r.put("defense",202)
            val f=frame(b,11)
            if(condition=="user")f.raw.put("lastUserInput",JSONObject().put("at",2400))
            assertNotEquals(201,SmartBattle.next(s,f,2850).action?.control?.id)
            assertFalse(s.optJSONObject("smartInput")?.optBoolean("rearm")==true)
        }
    }

    private fun focusedThrill()=board(row(10101)).put("endEnabled",true).put("focused",true).put("stageType","MIRROR_DUNGEON")
        .put("guardGifts",JSONArray().put(9060)).put("waveIndex",0).put("enemyCount",1)
        .put("enemyCore",785).put("enemyCoreMax",1200).put("enemyCoreHp",1200)
    @Test fun onlyUneditedThrillCanUseAttacksAgainstHealingLure() {
        for (variant in listOf("guide","custom","team","floor","ordinary","missing","broken")) {
            val b=focusedThrill().put("enemyCoreType",1357)
            val policy=MirrorGuide.Thrill.battle().smart
            val s=state(if(variant=="custom")policy.copy(guardIdentity=10101) else policy)
            if(variant!="team")s.put("mirrorGuide","Thrill")
            if(variant=="floor")s.put("helmBase",policy.json())
            if(variant=="ordinary")b.put("focused",false)
            if(variant=="missing")b.remove("guardGifts")
            if(variant=="broken")b.put("selectedAll",false)
            val a=SmartBattle.next(s,frame(b),1500)
            assertEquals(variant,variant=="guide",SmartBattle.canSubmit(s,b))
            if(variant=="guide") {
                assertNull(a.action)
                assertEquals(500,CruiseBattle.next(s,frame(b,6),1600)?.control?.id)
                assertTrue(s.getString("label").contains("进攻"))
                SmartBattle.finished(s)
                assertFalse(s.has(ThrillTempo.KEY))
            }
        }
    }

    @Test fun progressUsesCoreHealthAndActualTurnsNotPollsOrNewWaves() {
        val b=focusedThrill()
        val opts=MirrorGuide.Thrill.battle()
        val s=state(opts.smart).put("mirrorGuide","Thrill")
        fun sample(round:Int,hp:Int):Boolean {
            b.put("round",round).put("enemyCoreHp",hp)
            ThrillTempo.read(s,frame(b),b,opts)
            return SmartBattle.canSubmit(s,b)
        }
        repeat(10){assertFalse(sample(1,1200))}
        assertFalse(sample(2,1180));assertFalse(sample(3,1190))
        assertTrue(sample(4,1198));assertTrue(sample(5,970));assertFalse(sample(6,810))
        assertFalse(sample(7,800));assertFalse(sample(8,790));assertFalse(sample(9,700))
        b.put("waveIndex",1)
        assertFalse(sample(10,1200))
        b.put("enemyCore",786)
        assertFalse(sample(11,1198));assertFalse(sample(12,1197));assertFalse(sample(13,1195))
        b.put("enemyCount",2)
        assertFalse(sample(14,1194))
    }

    @Test fun focusedTargetAndStaleReceipt() {
        val b=board(row(10415)).put("focused",true).put("defenseTargets",JSONArray()
            .put(JSONObject().put("action",52).put("control",402).put("hp",42)))
        val s=state(auto.copy(rules=listOf(SmartRule(move=SmartMove.Second,target=SmartTarget.Weak))))
        val pending=JSONObject().put("id","1").put("purpose",SmartBattle.PURPOSE)
        assertEquals(12,SmartBattle.next(s,frame(b),1000).action?.control?.id)
        assertFalse(SmartBattle.rejected(s,pending,JSONObject().put("id","2").put("attempted",false)))
        assertEquals(402,SmartBattle.next(s,frame(b.put("selectedAll",false),6),1400).action?.control?.id)
        b.getJSONArray("defenseSlots").getJSONObject(0).put("targetAction",52).put("picked",12)
        assertFalse(SmartBattle.next(s,frame(b.put("selectedAll",true),7),1700).handled)
        assertEquals(1,s.getJSONObject("smartHand").getInt("verified"))
    }
    @Test fun ordinaryChainRestoresUnchangedTailWithEgoObservation() {
        val first=row(10115);val last=row(10507,2)
        val b=board(first,last)
        val s=state(auto.copy(rules=listOf(SmartRule(identity=10115,move=SmartMove.Second))))
        fun next(gen:Long):CruiseDefense.Decision {
            val f=frame(b,gen)
            val augmented=CruiseFrame(12,gen,3000,1600,720,f.controls.filter{it.id!=12}+
                listOf(12,21).map{CruiseControl(it,"choice/$it",emptyList(),50.0,50.0,role="battle_ego_slot")},
                "battle",f.raw)
            return SmartBattle.next(s,augmented,gen*400)
        }
        assertEquals(12,next(1).action?.control?.id)
        first.put("picked",12);last.put("picked",0);b.put("selectedAll",false)
        assertEquals(21,next(2).action?.control?.id)
        assertNull(next(3).action)
        last.put("picked",21);b.put("selectedAll",true)
        assertFalse(next(4).handled)
        assertFalse(s.has("smartInput"))
        assertFalse(s.getJSONObject("smartHand").optBoolean("repaired"))
    }
    @Test fun neverLoopOnRejectedOrMissingControl() {
        val s=state();val b=board(row(10415))
        SmartBattle.next(s,frame(b),1000)
        val p=JSONObject().put("purpose",SmartBattle.PURPOSE).put("id","x")
        assertFalse(SmartBattle.rejected(s,p,JSONObject().put("attempted",false)))
        assertTrue(SmartBattle.rejected(s,p,JSONObject().put("id","x").put("attempted",false)))
        assertFalse(SmartBattle.next(s,frame(b,6),1200).handled)
        assertFalse(SmartBattle.next(s,frame(b,7),5500).handled)
        assertFalse(SmartBattle.next(state(),frame(board(row(10415,8))),1000).handled)
    }
    @Test fun liveChangeWaitsForInput() {
        val s=state().put("pending",JSONObject()).put("smartNext",auto.copy(enabled=false).json())
        SmartBattle.applyChange(s)
        assertEquals(auto,SmartBattle.explicit(s).smart)
        s.remove("pending");SmartBattle.applyChange(s)
        assertFalse(SmartBattle.explicit(s).smart.enabled)
        assertFalse(s.has("smartNext"))
    }
    @Test fun tuneOneFamilyAndLeaveOtherDecisionsAlone() {
        val changed=auto.copy(rules=auto.rules.map{if(it.family==SmartFamily.Solo)it.copy(threshold=0) else it})
        assertEquals(changed,SmartPolicy.parse(changed.json()))
        assertTrue(SmartPlanner.plan(board(row(10415)),changed).isEmpty())
        val team=listOf(10306,10507,10715,10814,11012,11115).mapIndexed{i,id->row(id,i+1)}
        val battle=board(*team.toTypedArray())
        assertEquals(SmartPlanner.plan(battle,auto),SmartPlanner.plan(battle,changed))
        val user=SmartRule(10306,SmartMove.Keep)
        assertFalse(SmartPlanner.plan(battle,changed.copy(rules=listOf(user)+changed.rules)).any{it.identity==10306})
    }
    @Test fun lineupTuningTracksDeployedPeopleNotSlotsAndKeepsOtherDefaults() {
        val custom=SmartRule(identity=10115,move=SmartMove.Second,lineup=listOf(10115,10212),atLeast=2)
        val family=standardRules.single{it.family==SmartFamily.Middle}
        val changed=auto.copy(rules=listOf(custom)+standardRules.map{
            if(it==family)it.copy(threshold=4,lineup=custom.lineup,atLeast=1)else it
        })
        val serialized=changed.json()
        val delta=SmartPlanner.rows(serialized.getJSONArray("rules")).single{it.optString("default")=="Middle"}.getJSONObject("tuning")
        assertEquals(setOf("threshold","lineup","atLeast"),delta.keys().asSequence().toSet())
        assertEquals(changed,SmartPolicy.parse(JSONObject(serialized.toString())))
        assertTrue(SmartPlanner.plan(board(row(10115),row(10115,2,1)),changed).none{it.source=="规则 1"})
        assertEquals(12,SmartPlanner.plan(board(row(10115),row(10212,2)),changed).first{it.source=="规则 1"}.control)
        assertThrows(IllegalArgumentException::class.java){custom.copy(lineup=listOf(10115,10116))}
        delta.put("family","Personal")
        assertThrows(IllegalArgumentException::class.java){SmartPolicy.parse(serialized)}
    }

    @Test fun ordinaryPreparesAllGuardsByScreenPositionBeforeBreakingChain() {
        val left=row(10115);val right=row(10212,2)
        val battle=board(right,left).put("focused",false)
        val current=state(auto.copy(rules=listOf(SmartRule(move=SmartMove.Defense))))
        fun step(gen:Long):Int? {
            val f=frame(battle,gen)
            val controls=f.controls+CruiseControl(102,"Battle/right",emptyList(),300.0,200.0,role="battle_defense_portrait")+
                CruiseControl(202,"Battle/right-def",emptyList(),300.0,150.0,role="battle_defense_skill")
            return SmartBattle.next(current,CruiseFrame(12,gen,3000,1600,720,controls,"battle",f.raw),gen*600).action?.control?.id
        }
        assertEquals(101,step(1))
        left.put("equipped",true)
        assertEquals(102,step(2))
        right.put("equipped",true).put("selectedDefense",true)
        assertEquals(201,step(3))
        left.put("selectedDefense",true)
        right.put("selectedDefense",false).put("picked",0)
        battle.put("selectedAll",false)
        assertEquals(202,step(4))
        right.put("selectedDefense",true)
        battle.put("selectedAll",true)
        assertNull(step(5))
        assertTrue(current.getString("smartEvidence").contains("confirmed=2"))
    }

    @Test fun aTransientIncompleteHandDoesNotFreezeAnEmptyPlanForThisRound() {
        val opts=auto.copy(rules=listOf(SmartRule(move=SmartMove.Second)))
        val current=state(opts)
        val battle=board(row(10115)).put("defenseComplete",false)
        assertTrue(SmartBattle.next(current,frame(battle),10000).handled)
        assertFalse(current.has("smartHand"))
        battle.put("defenseComplete",true)
        assertEquals(12,SmartBattle.next(current,frame(battle,6),10300).action?.control?.id)
        battle.getJSONArray("defenseSlots").getJSONObject(0).put("picked",12)
        assertFalse(SmartBattle.next(current,frame(battle,7),11300).handled)
        assertEquals("领航已调整 1 个行动",SmartBattle.startLabel(current,frame(battle,7)))
    }
    @Test fun partialReadingIsBoundedAndKeptHandsDoNotCountAsChanges() {
        // A real policy that has no match in this hand still needs data.
        val current=state(auto.copy(rules=listOf(standardRules.first{it.family==SmartFamily.Middle})))
        val battle=board(row(10115)).put("tactics",false)
        assertTrue(SmartBattle.next(current,frame(battle),10000).handled)
        assertFalse(SmartBattle.next(current,frame(battle,6),11600).handled)
        assertTrue(SmartBattle.startLabel(current,frame(battle,6)).contains("不全"))
        battle.put("round",2).put("tactics",true)
        assertFalse(SmartBattle.next(current,frame(battle,7),12200).handled)
        assertTrue(SmartBattle.startLabel(current,frame(battle,7)).contains("保留当前选招"))
    }

    @Test fun onlyUnchangedOrdinaryCardCanBeCorrectedOnce() {
        val rule=SmartRule(move=SmartMove.Second)
        val normal=auto.copy(rules=listOf(rule))
        val hand=row(10115)
        val battle=board(hand).put("focused",false)
        val current=state(normal)
        assertEquals(12,SmartBattle.next(current,frame(battle),1000).action?.control?.id)
        assertTrue(current.getJSONObject("smartInput").getBoolean("quick"))
        assertNull(SmartBattle.next(current,frame(battle,6),1600).action)
        assertEquals(12,SmartBattle.next(current,frame(battle,7),2600).action?.control?.id)
        assertFalse(current.getJSONObject("smartInput").getBoolean("quick"))
        // A still-visible explicit skill is not permission to start the old P choice.
        val held=SmartBattle.next(current,frame(battle,8),4400)
        assertTrue(held.handled);assertNull(held.action)
        assertNull(SmartBattle.next(current,frame(battle,9),8300).action)
        assertEquals("paused",current.optString("status"))
        assertFalse(current.getJSONObject("smartHand").optBoolean("repaired"))
        val already=state(normal)
        SmartBattle.next(already,frame(battle),1000)
        hand.put("picked",12)
        assertFalse(SmartBattle.next(already,frame(battle,6),2700).handled)
        assertTrue(already.getString("smartEvidence").contains("confirmed=1"))
        val other=state(normal)
        hand.put("picked",11)
        SmartBattle.next(other,frame(battle),1000)
        val touched=frame(battle,7)
        touched.raw.put("lastUserInput",JSONObject().put("at",1999))
        assertNull(SmartBattle.next(other,touched,2600).action)
        val focused=state(normal)
        SmartBattle.next(focused,frame(battle.put("focused",true)),1000)
        assertFalse(focused.getJSONObject("smartInput").optBoolean("quick"))
    }

    @Test fun bothVenuesRetainAnAlreadySelectedEquivalentCardAndNeverToggleIt() {
        for(focused in listOf(false,true))for(tier in 2..3) {
            val r=row(10115).put("picked",12)
            val cards=r.getJSONArray("hand")
            repeat(2){cards.getJSONObject(it).put("tier",tier).put("skill",1011500+tier)}
            val b=board(r).put("focused",focused).put("endEnabled",true)
            val rule=SmartRule(identity=10115,move=if(tier==2)SmartMove.Second else SmartMove.Third,
                encounter=if(focused)CruiseEgoEncounter.Focused else CruiseEgoEncounter.Normal)
            for(order in listOf(rule,rule.copy(move=SmartMove.Keep,specificSkill=1011500+tier))) {
                val opts=auto.copy(rules=listOf(order))
                val s=state(opts).put("battlePhase","ready")
                assertTrue(SmartPlanner.plan(b,opts).isEmpty())
                assertEquals("start",CruiseBattle.next(s,frame(b),1000)?.purpose)
                assertFalse(s.has("smartInput"))
                assertEquals(1,s.getJSONObject("smartHand").optInt("orders"))
            }
        }
    }

    @Test fun regularReconnectionUsesTheRuleInsteadOfTheOriginalOrAlternateCard() {
        val first=row(10115).put("targetAction",0);val tail=row(10315,2).put("targetAction",0)
        val b=board(first,tail).put("focused",false).put("endEnabled",true)
        val s=state(auto.copy(rules=listOf(SmartRule(move=SmartMove.Second))))
        fun step(g:Long,now:Long):CruiseBattle.Action? {
            val f=frame(b,g)
            f.raw.put("capturedElapsed",now).put("displayEpoch",1)
            val c=listOf(11,21,22,23).map{CruiseControl(it,"Battle/$it",emptyList(),it*15.0,500.0,"battle_smart_skill")}
            return CruiseBattle.next(s,f.copy(controls=f.controls+c),now)
        }
        assertEquals(12,step(1,1000)?.control?.id)
        assertTrue(OrdinaryLink.ownsPlan(s.getJSONObject("smartHand")))
        first.put("picked",12);tail.put("picked",0);b.put("selectedAll",false)
        assertNull(step(2,1400))
        assertEquals(22,step(3,1480)?.control?.id)
        s.put("pending",JSONObject().put("id","ordered-tail").put("purpose",SmartBattle.PURPOSE)
            .put("control",22).put("generation",3).put("createdAt",1483).put("pid",12)
            .put("battleController",54).put("battleRound",1).put("smartInput",JSONObject(s.getJSONObject("smartInput").toString())))
        assertTrue(CruiseReceipts.settle(s,JSONObject().put("id","ordered-tail").put("attempted",true)
            .put("delivered",true).put("at",1500)))
        // Unity rebinds the hand and the first receipt only opened the drawer.
        tail.getJSONArray("hand").getJSONObject(1).put("id",23)
        assertNull(step(4,3100))
        assertEquals(23,step(5,3400)?.control?.id)
        val link=s.getJSONObject("smartHand").getJSONArray("links").getJSONObject(1)
        assertEquals(1031502,link.getInt("skill"))
        assertFalse(link.has("alternate"))
        tail.put("picked",23);b.put("selectedAll",true)
        assertEquals("start",step(6,3600)?.purpose)
        assertTrue(s.getString("smartEvidence").contains("confirmed=2"))
    }

    private data class OrderedOcclusionCase(val s:JSONObject,val b:JSONObject,val slots:List<JSONObject>) {
        val hand get()=s.getJSONObject("smartHand")
        val first get()=slots.first()
        val picked get()=slots.map{it.getInt("picked")}
    }

    private fun orderedOcclusionCase():OrderedOcclusionCase {
        val ids=listOf(10115,10212,10315,10415,10507,10614)
        val slots=ids.mapIndexed { i,id -> row(id,i+1).also { r ->
            if(i in 1..3) r.put("picked",(i+1)*10+2)
        } }
        val b=board(*slots.toTypedArray()).put("focused",false).put("round",1)
            .put("endEnabled",true).put("tacticsDetail",true)
        val rules=ids.take(4).map{SmartRule(identity=it,move=SmartMove.Second,encounter=CruiseEgoEncounter.Normal)}
        return OrderedOcclusionCase(state(auto.copy(rules=rules)).put("status","running"),b,slots)
    }

    private fun OrderedOcclusionCase.orderTick(gen:Long,now:Long,userAt:Long=0,hide:Int=0,
        capturedAt:Long=now-20,epoch:Long=1):CruiseBattle.Action? {
        val f=frame(b,gen)
        val controls=f.controls.filterNot{it.role=="battle_smart_skill"}+slots.flatMap { r ->
            val hand=r.getJSONArray("hand")
            (0 until hand.length()).mapNotNull { i ->
                val id=hand.getJSONObject(i).getInt("id")
                if(id==hide)null else CruiseControl(id,"Battle/Order/$id",emptyList(),id*13.0,485.0,"battle_smart_skill")
            }
        }
        if(userAt>0)f.raw.put("lastUserInput",JSONObject().put("at",userAt))
        f.raw.put("capturedElapsed",capturedAt).put("displayEpoch",epoch)
        return SmartBattle.next(s,f.copy(controls=controls,elapsed=capturedAt),now).action
    }

    private fun OrderedOcclusionCase.orderRequest(gen:Long,sentAt:Long):JSONObject {
        val input=JSONObject(s.getJSONObject("smartInput").toString())
        return JSONObject().put("id","order-$gen").put("purpose",SmartBattle.PURPOSE)
            .put("pid",12).put("generation",gen).put("createdAt",sentAt).put("battleController",54)
            .put("battleRound",1).put("displayEpoch",1).put("control",input.getInt("control")).put("smartInput",input)
    }

    private fun OrderedOcclusionCase.rejectOrderBeforeDown(gen:Long,sentAt:Long,receiptAt:Long) {
        val pending=orderRequest(gen,sentAt)
        val receipt=JSONObject().put("id",pending.getString("id")).put("attempted",false)
            .put("delivered",false).put("at",receiptAt).put("reason","occluded")
        s.put("pending",pending)
        assertTrue(SmartBattle.rejected(s,pending,receipt))
        CruiseReceipts.settle(s,receipt)
    }

    @Test fun firstOrderedSkillRetriesAReboundSameSlotAfterTwoOccludedNoDownReceipts() {
        val c=orderedOcclusionCase()
        val picks=c.picked
        assertEquals(12,c.orderTick(21,1000)?.control?.id)
        assertEquals(4,c.hand.getInt("orders"));assertEquals(1,c.hand.getJSONArray("moves").length())
        assertFalse(c.hand.getBoolean("partial"));assertEquals(0,c.hand.getInt("at"))
        c.rejectOrderBeforeDown(21,1000,1500)
        assertNull(c.orderTick(21,2000)) // Do not send another touch against the same generation.
        assertEquals(12,c.orderTick(25,2300)?.control?.id)
        c.rejectOrderBeforeDown(25,2300,2750)
        assertNull(c.orderTick(25,3100))
        assertNull(c.orderTick(26,3475,hide=12)) // Same complete hand, briefly no hittable view.
        assertEquals(0,c.hand.getInt("at"));assertEquals(picks,c.picked)
        c.first.getJSONArray("hand").getJSONObject(0).put("id",18)
        c.first.put("picked",18) // Same originally selected skill, new view id.
        c.first.getJSONArray("hand").getJSONObject(1).put("id",17)
        val retry=c.orderTick(27,3700)
        assertEquals("Retry the rebound same skill, not another slot or P",17,retry?.control?.id)
        assertEquals(SmartBattle.PURPOSE,retry?.purpose)
        val exact=c.s.getJSONObject("smartInput")
        assertEquals(1,exact.getInt("action"));assertEquals(10115,exact.getInt("identity"))
        assertEquals(1011502,exact.getInt("skill"));assertEquals(18,exact.getInt("picked"))
        assertEquals(picks.drop(1),c.picked.drop(1))
        c.first.put("picked",17)
        assertNull(c.orderTick(28,4100))
        assertTrue(com.lody.virtual.client.automation.LimbusSmartInput.ordersMatch(c.b,c.hand))
        assertEquals(picks.drop(1),c.picked.drop(1));assertEquals(1,c.hand.getInt("confirmed"))
    }

    @Test fun repeatedlyOccludedOrderStopsWithoutChangingAnyOtherCardOrStarting() {
        val c=orderedOcclusionCase()
        val picks=c.picked
        var attempts=0
        for(i in 0..12) {
            if(c.s.optString("status")=="paused")break
            val gen=21L+i
            val now=1000L+i*1200
            c.orderTick(gen,now)?.also { a ->
                assertEquals(SmartBattle.PURPOSE,a.purpose);assertEquals(12,a.control.id)
                assertEquals(1,c.s.getJSONObject("smartInput").getInt("action"))
                c.rejectOrderBeforeDown(gen,now,now+200)
                attempts++
            }
        }
        assertTrue("Same-slot retries must be bounded",attempts in 2..4)
        assertEquals("paused",c.s.getString("status"))
        assertEquals(0,c.hand.getInt("at"));assertEquals(0,c.hand.optInt("verified"))
        assertEquals(picks,c.picked)
        assertFalse(com.lody.virtual.client.automation.LimbusSmartInput.ordersMatch(c.b,c.hand))
    }

    @Test fun playerTakingOverAfterAnOccludedOrderPreventsTheOutstandingRetry() {
        val c=orderedOcclusionCase()
        assertEquals(12,c.orderTick(21,1000)?.control?.id)
        c.rejectOrderBeforeDown(21,1000,1500)
        c.slots[1].put("picked",21)
        val picks=c.picked
        assertNull("A newer manual touch invalidates the old occluded request",c.orderTick(25,2400,userAt=1750))
        assertNull(c.orderTick(26,4300,userAt=1750))
        assertEquals(picks,c.picked);assertEquals(0,c.hand.optInt("verified"))
    }

    @Test fun occludedOrderedSkillCannotRetryWhileTheSelectedViewRepresentsADifferentSkill() {
        val c=orderedOcclusionCase()
        assertEquals(12,c.orderTick(21,1000)?.control?.id)
        c.rejectOrderBeforeDown(21,1000,1500)
        val selected=c.first.getJSONArray("hand").getJSONObject(0)
        assertEquals(c.first.getInt("picked"),selected.getInt("id"))
        selected.put("skill",1011503).put("tier",3)
        assertNull(c.orderTick(25,2300));assertNull(c.orderTick(26,4100))
        assertEquals(0,c.hand.getInt("at"));assertEquals(0,c.hand.optInt("verified"))
        assertEquals(11,c.first.getInt("picked"))
    }

    @Test fun occludedOrderedSkillWaitsForAPostReceiptCaptureAndRejectsDisplayEpochChanges() {
        val c=orderedOcclusionCase()
        assertEquals(12,c.orderTick(21,1000)?.control?.id)
        c.rejectOrderBeforeDown(21,1000,1500)
        assertNull("A larger generation alone is not a post-receipt observation",
            c.orderTick(25,2300,capturedAt=1490))
        assertNull("Do not replay a request on another display epoch",c.orderTick(26,2450,epoch=2))
        assertEquals(0,c.hand.getInt("at"));assertEquals(0,c.hand.optInt("verified"))
    }

    @Test fun orderedOccludedReceiptWithoutKnownNoDownNeverRefundsATouchOrAddsRetries() {
        for(outcome in listOf("attempted","unknown","delivered")) {
            val c=orderedOcclusionCase()
            assertEquals(12,c.orderTick(21,1000)?.control?.id)
            val pending=c.orderRequest(21,1000)
            val receipt=JSONObject().put("id",pending.getString("id")).put("reason","occluded")
                .put("at",1500).put("delivered",outcome=="delivered")
            if(outcome!="unknown")receipt.put("attempted",outcome=="attempted")
            val before=c.hand.toString()
            assertFalse(outcome,SmartBattle.rejected(c.s,pending,receipt))
            assertEquals(before,c.hand.toString())
        }
    }

    @Test fun recycledControlCannotFalselyConfirmAndUndoTheRuleAtStart() {
        val r=row(10115)
        val b=board(r).put("focused",false).put("endEnabled",true)
        val s=state(auto.copy(rules=listOf(SmartRule(move=SmartMove.Second))))
        fun step(g:Long,now:Long):CruiseBattle.Action? {
            val f=frame(b,g)
            return CruiseBattle.next(s,f.copy(controls=f.controls+
                CruiseControl(17,"Battle/17",emptyList(),200.0,100.0,"battle_smart_skill")),now)
        }
        assertEquals(12,step(1,1000)?.control?.id)
        val h=s.getJSONObject("smartHand")
        val cards=r.getJSONArray("hand")
        cards.getJSONObject(0).put("id",12)
        cards.getJSONObject(1).put("id",17)
        r.put("picked",12)
        assertFalse(com.lody.virtual.client.automation.LimbusSmartInput.ordersMatch(b,h))
        assertNull(step(2,1400))
        assertEquals(17,step(3,2600)?.control?.id)
        r.put("picked",17)
        assertEquals("start",step(4,2900)?.purpose)
        assertTrue(com.lody.virtual.client.automation.LimbusSmartInput.ordersMatch(b,h))
        r.put("picked",12)
        assertFalse(com.lody.virtual.client.automation.LimbusSmartInput.ordersMatch(b,h))
        assertNull(step(5,3300))
        assertFalse(h.optBoolean("repaired"))
    }

    @Test fun focusedThirdSkillBindsTwoDistinctLiveSlotsAndHonorsTheChosenEnemy() {
        for(role in listOf("battle_smart_skill","battle_ego_slot")) {
            val r=row(10115).put("targetAction",52)
            r.getJSONArray("hand").getJSONObject(1).put("tier",3).put("skill",1011503)
            val enemy=JSONObject().put("action",52).put("control",402)
            val b=board(r).put("focused",true).put("endEnabled",true)
                .put("defenseTargets",JSONArray().put(enemy))
            val s=state(auto.copy(rules=listOf(SmartRule(identity=10115,move=SmartMove.Third,encounter=CruiseEgoEncounter.Focused))))
            fun sample(g:Long):CruiseFrame {
                val base=frame(b,g)
                val controls=base.controls.map{if(it.id==12)it.copy(role=role,y=650.0)else it}
                base.raw.put("width",1600).put("height",720).put("controls",JSONArray(controls.map{
                    JSONObject().put("id",it.id).put("role",it.role).put("x",it.x).put("y",it.y)
                        .put("located",true).put("enabled",true).put("centered",true)}))
                return base.copy(controls=controls)
            }
            val f=sample(1)
            assertEquals(12,CruiseBattle.next(s,f,1000)?.control?.id)
            val input=s.getJSONObject("smartInput")
            assertEquals(402,input.getInt("slotEnd"))
            assertTrue(com.lody.virtual.client.automation.LimbusSmartInput.canLink(f.raw,input))
            enemy.put("control",404)
            assertFalse(com.lody.virtual.client.automation.LimbusSmartInput.canLink(f.raw,input))
            enemy.put("control",402)
            b.put("selectedAll",false);r.put("targetAction",0)
            assertNull(CruiseBattle.next(s,sample(2),1500))
            r.put("picked",12).put("targetAction",52);b.put("selectedAll",true)
            assertEquals("start",CruiseBattle.next(s,sample(3),1800)?.purpose)
        }
    }

    @Test fun focusedEnemyMayBecomeAvailableOnlyAfterOpeningTheWantedCard() {
        val r=row(10115).put("targetAction",52)
        val b=board(r).put("focused",true)
        val current=state(auto.copy(rules=listOf(SmartRule(move=SmartMove.Second))))
        assertEquals(12,SmartBattle.next(current,frame(b),1000).action?.control?.id)
        b.put("selectedAll",false)
        r.put("picked",0).put("targetAction",0)
        assertNull(SmartBattle.next(current,frame(b,6),2700).action)
        b.put("defenseTargets",JSONArray().put(JSONObject().put("action",52).put("control",402)))
        assertEquals(402,SmartBattle.next(current,frame(b,7),2950).action?.control?.id)
        assertEquals(12,current.getJSONObject("smartInput").getInt("sourceControl"))
        b.put("selectedAll",true);r.put("picked",12).put("targetAction",52)
        assertFalse(SmartBattle.next(current,frame(b,8),3250).handled)
        assertEquals(1,current.getJSONObject("smartHand").getInt("confirmed"))
    }

    @Test fun alreadyCorrectPriorityInTheTailCannotBeSwappedForAnAlternative() {
        val first=row(10115)
        val tail=row(10315,2).put("picked",22)
        val b=board(first,tail).put("focused",false)
        val s=state(auto.copy(rules=listOf(SmartRule(move=SmartMove.Second))))
        assertEquals(12,SmartBattle.next(s,frame(b),1000).action?.control?.id)
        first.put("picked",12);tail.put("picked",0);b.put("selectedAll",false)
        val next=frame(b,6)
        val f=next.copy(controls=next.controls+listOf(21,22).map {
            CruiseControl(it,"Battle/$it",emptyList(),it*15.0,600.0,"battle_smart_skill") })
        assertEquals(22,SmartBattle.next(s,f,1400).action?.control?.id)
        assertFalse(s.getJSONObject("smartInput").has("alternate"))
        val p=JSONObject().put("id","e").put("purpose",SmartBattle.PURPOSE)
        val r=JSONObject().put("id","e").put("attempted",false).put("delivered",false).put("reason","occluded")
        for(i in 1..2) {
            assertTrue(SmartBattle.rejected(s,p,r))
            assertEquals(22,SmartBattle.next(s,f.copy(generation=6L+i),1400L+800*i).action?.control?.id)
        }
        tail.put("picked",22);b.put("selectedAll",true)
        assertFalse(SmartBattle.next(s,f.copy(generation=9),3400).handled)
        assertFalse(s.getJSONObject("smartHand").optBoolean("usedAlternate"))
    }

    @Test fun theSecondViewCanArriveLaterThanTheGamesSelectedAllFlag() {
        val r=row(10115)
        val cards=r.getJSONArray("hand")
        val delayed=cards.remove(1)
        val b=board(r).put("endEnabled",true).put("focused",false)
        val order=SmartRule(move=SmartMove.Second,identity=10115)
        val s=state(auto.copy(rules=listOf(order)))
        assertNull(CruiseBattle.next(s,frame(b),1000))
        assertFalse(s.has("smartHand"))
        val other=state(auto.copy(rules=listOf(order.copy(identity=10315))))
        assertEquals("start",CruiseBattle.next(other,frame(b),1000)?.purpose)
        cards.put(delayed)
        assertEquals(12,CruiseBattle.next(s,frame(b,6),1240)?.control?.id)
        r.put("picked",12)
        assertEquals("start",CruiseBattle.next(s,frame(b,7),1480)?.purpose)
    }

    @Test fun exportCodeRoundtrip() {
        val profile=AutomationProfile("team","test",AalcImportKind.Team,1,CruiseTestTeams.imported().data,emptyList())
        val p=auto.copy(rules=listOf(SmartRule(10415,SmartMove.Defense,solo=true),SmartRule(move=SmartMove.Affinity,color=7,need=4)))
        val plan=CruisePlanSettings(daily=true,exp=1,battleOptions=CruiseBattleOptions(smart=p))
        val file=CruiseConfigExport.build(profile,plan,"winrate",false)
        assertEquals(11,JSONObject(file.text).getInt("version"))
        val data=AalcImport(JSONObject()).read(CruiseShareCode.encode(file.text).toByteArray()).data
        assertEquals(plan,CruisePlanSettings.parse(data.getJSONObject("_bybus_plan")))
        assertFalse(CruiseBattleOptions().json().has("smart"))
        assertThrows(IllegalArgumentException::class.java){SmartPolicy.parse(p.json().put("rules",JSONArray().put(JSONObject().put("default","Invalid"))))}
    }

    @Test fun scriptedAllGuardsPreemptBothFixedAndAutomaticChoices() {
        val policy=auto.copy(guardTurns=-1)
        val s=state().put("battleOptions",CruiseBattleOptions(firstRoundDefense=true,soloDefenseTurns=12,smart=policy).json())
        val a=row(10101)
        val z=row(10201,2)
        val b=board(a,z).put("endEnabled",true).put("round",47)
        assertFalse(CruiseDefense.next(s,frame(b),300).handled)
        assertEquals(SmartBattle.PURPOSE,CruiseBattle.next(s,frame(b),400)?.purpose)
        assertEquals(2,s.getJSONObject("smartHand").getJSONArray("moves").length())
        assertFalse(SmartBattle.canSubmit(s,b))
        a.put("selectedDefense",true)
        assertFalse(SmartBattle.canSubmit(s,b))
        z.put("selectedDefense",true)
        assertEquals("start",CruiseBattle.next(s,frame(b,6),800)?.purpose)
        assertTrue(SmartBattle.canSubmit(s,b))
        b.put("selectedAll",false)
        assertFalse(SmartBattle.canSubmit(s,b))
        assertNull(CruiseBattle.next(s,frame(b,7),1400))
    }

    @Test fun spiderOpeningUsesLiveRoundThenLeavesTheHandAlone() {
        val p=auto.copy(guardTurns=2,guardIdentity=10415)
        val s=state(p)
        val spider=row(10415).put("targetAction",52)
        val b=board(spider,row(10115,2)).put("endEnabled",true).put("focused",true).put("round",2)
        assertEquals(101,CruiseBattle.next(s,frame(b),1000)?.control?.id)
        assertEquals(1,s.getJSONObject("smartHand").getJSONArray("moves").length())
        spider.put("selectedDefense",true)
        assertEquals("start",CruiseBattle.next(s,frame(b,7),1300)?.purpose)
        SmartBattle.clear(s)
        spider.put("selectedDefense",false);b.put("round",3)
        assertEquals("start",CruiseBattle.next(s,frame(b,8),1500)?.purpose)
        assertFalse(s.has("smartHand"))
        b.put("round",1)
        assertEquals(101,CruiseBattle.next(s,frame(b,9),2000)?.control?.id)
        assertEquals(p,SmartRuleShare.preview(SmartRuleShare.export(p),auto))
    }

    @Test fun conditionalDefenseUsesCurrentRunGiftFloorAndRound() {
        val trigger=auto.copy(guardTurns=3,guardFirstTurn=2,guardGift=9060,guardFloor=2,guardLastFloor=4)
        val s=state(trigger)
        val battle=board(row(10101)).put("round",2).put("stageType","MIRROR_DUNGEON")
        assertFalse(SmartBattle.canSubmit(s,battle))
        battle.put("guardFloorIndex",1)
        assertNull(trigger.guardThisTurn(battle))
        battle.put("guardGifts",JSONArray(listOf(9059)))
        assertTrue(SmartBattle.canSubmit(s,battle))
        battle.put("guardGifts",JSONArray(listOf(9059,9060)))
        assertFalse(SmartBattle.canSubmit(s,battle))
        assertTrue(trigger.guardThisTurn(battle)==true)
        assertFalse(trigger.guardThisTurn(battle.put("round",4))!!)
        assertFalse(trigger.guardThisTurn(battle.put("round",1))!!)
        assertFalse(trigger.guardThisTurn(battle.put("round",2).put("guardFloorIndex",4))!!)
        assertFalse(trigger.guardThisTurn(battle.put("guardFloorIndex",0))!!)
        assertFalse(trigger.guardThisTurn(battle.put("guardFloorIndex",2).put("stageType","NORMAL_BATTLE"))!!)
        assertTrue(trigger.guardThisTurn(battle.put("stageType","MIRROR_DUNGEON"))!!)
        assertFalse(trigger.guardThisTurn(battle.put("guardGifts",JSONArray()))!!)
        assertEquals(trigger,SmartRuleShare.preview(SmartRuleShare.export(trigger),auto))
        assertEquals(trigger,SmartPolicy.parse(trigger.json()))
        assertTrue(runCatching{trigger.copy(guardLastFloor=1)}.isFailure)
        assertTrue(runCatching{trigger.copy(guardFirstTurn=4)}.isFailure)
    }

    @Test fun scriptedGuardNeverSubmitsUnknownTurnOrMissingHandAsAttack() {
        val s=state(auto.copy(guardTurns=-1)).put("phaseSince",500L)
        val b=board(row(10101)).put("endEnabled",true).put("turnKnown",false)
        assertNull(CruiseBattle.next(s,frame(b),600))
        b.put("turnKnown",true).put("defenseComplete",false)
        assertNull(CruiseBattle.next(s,frame(b,6),750))
        assertNull(CruiseBattle.next(s,frame(b,7),4800))
        assertFalse(s.has("smartHand"))
        assertFalse(s.has("egoIntent"))
        assertNull(CruiseBattle.next(s,frame(b,8),9000))
        assertEquals("paused",s.optString("status"))
        assertTrue(runCatching{SmartPolicy(guardTurns=31)}.isFailure)
        assertTrue(runCatching{SmartPolicy(guardTurns=-1,guardIdentity=10100)}.isFailure)
    }

    @Test fun sevenGuardsSurviveTheChainBreakingWithBothLiveConditions() {
        val s=state(auto.copy(guardTurns=1,guardFloor=1,guardLastFloor=1,guardGift=777))
        val slots=(1..7).map{row(10001+it*100,it)}
        val b=board(*slots.reversed().toTypedArray()).put("stageType","MIRROR_DUNGEON")
            .put("guardFloorIndex",0).put("guardGifts",JSONArray().put(777))
            .put("focused",false).put("endEnabled",true)
        var gen=0L
        fun step():Int? {
            val base=frame(b,++gen)
            val controls=base.controls.filter{it.id>=500}+(1..7).flatMap{i->
                listOf(CruiseControl(100+i,"Battle/p$i",emptyList(),i*90.0,200.0,role="battle_defense_portrait"),
                    CruiseControl(200+i,"Battle/d$i",emptyList(),i*90.0,150.0,role="battle_defense_skill"))
            }
            return SmartBattle.next(s,base.copy(controls=controls),gen*540).action?.control?.id
        }
        for((i,slot) in slots.withIndex()) {
            assertEquals(101+i,step())
            slot.put("equipped",true)
        }
        for((i,slot) in slots.withIndex()) {
            assertFalse(SmartBattle.canSubmit(s,b))
            assertEquals(201+i,step())
            if(i==0) {
                b.put("selectedAll",false)
                slots.drop(1).forEach{it.put("picked",0)}
            }
            slot.put("selectedDefense",true)
            if(i==1) {
                b.remove("guardGifts")
                assertNull(step())
                b.put("guardGifts",JSONArray().put(777))
            }
        }
        b.put("selectedAll",true)
        assertNull(step())
        assertTrue(SmartBattle.canSubmit(s,b))
        assertTrue(s.getString("smartEvidence").contains("confirmed=7"))
    }

    @Test fun ordinaryGuardFindsTheLiveGapAgainAfterResumeAndWhenEarlierSlotsDrop() {
        val s=state(auto.copy(guardTurns=-1)).apply{remove("battlePhase")}
        val slots=(1..7).map { i->row(10001+i*100,i).put("equipped",true).put("selectedDefense",i<6)
            .put("picked",if(i<6)200+i else 0) }
        val b=board(*slots.reversed().toTypedArray()).put("focused",false).put("selectedAll",false)
        fun next(gen:Long,hide:Int=0):Int? {
            val base=frame(b,gen)
            val live=(1..7).flatMap{i->listOf(
                CruiseControl(100+i,"Battle/portrait",emptyList(),i*90.0,200.0,role="battle_defense_portrait"),
                CruiseControl(200+i,"Battle/guard",emptyList(),i*90.0,150.0,role="battle_defense_skill"))}
            return CruiseBattle.next(s,base.copy(controls=base.controls.filter{it.id>=500}+
                live.filterNot{it.id==hide}),gen*400)?.control?.id
        }
        assertEquals(206,next(1))
        assertTrue(s.getJSONObject("smartInput").getBoolean("quick"))
        assertNull(next(1))
        slots[5].put("selectedDefense",true)
        slots[2].put("selectedDefense",false).put("picked",0)
        assertNull(next(2,203))
        assertEquals(203,next(3))
        slots[2].put("selectedDefense",true)
        assertEquals(207,next(4))
        slots[6].put("selectedDefense",true)
        b.put("selectedAll",true).put("endEnabled",true)
        assertEquals(500,next(5))
        assertTrue(SmartBattle.canSubmit(s,b))
    }

    @Test fun regularChainWaitsOnOneUnconfirmedCardAndNeverClicksPastIt() {
        val s=state(auto.copy(guardTurns=-1))
        val first=row(10101).put("equipped",true).put("picked",0)
        val second=row(10201,2).put("equipped",true).put("picked",0)
        val b=board(first,second).put("focused",false).put("selectedAll",false)
        fun poll(n:Long,t:Long):Int? {
            val f=frame(b,n)
            return SmartBattle.next(s,f.copy(controls=f.controls+
                CruiseControl(202,"Battle/tail",emptyList(),300.0,150.0,role="battle_defense_skill")),t).action?.control?.id
        }
        assertEquals(201,poll(1,1000))
        assertNull(poll(2,1250))
        assertEquals(201,poll(3,1600))
        assertFalse(s.getJSONObject("smartInput").optBoolean("quick"))
        assertEquals(201,poll(4,2400))
        assertNull(poll(5,3300))
        assertNull(poll(6,9300))
        assertEquals("paused",s.optString("status"))
        assertFalse(SmartBattle.canSubmit(s,b))
    }

    @Test fun ordinaryGuardReopensOnlyTheRetractedCardAfterTheTailCollapses() {
        val s=state(auto.copy(guardTurns=-1))
        val slots=(1..7).map{i->row(10001+i*100,i).put("equipped",true).put("selectedDefense",i<5)}
        val battle=board(*slots.toTypedArray()).put("focused",false)
        var gen=0L
        fun step(t:Long):Int? {
            val f=frame(battle,++gen)
            val controls=(1..7).flatMap{i->listOf(
                CruiseControl(100+i,"Battle/p$i",emptyList(),i*90.0,200.0,role="battle_defense_portrait"),
                CruiseControl(200+i,"Battle/d$i",emptyList(),i*90.0,150.0,role="battle_defense_skill"))}
            return SmartBattle.next(s,f.copy(controls=controls),t).action?.control?.id
        }
        assertEquals(205,step(1000))
        slots[4].put("selectedDefense",true)
        slots.drop(5).forEach{it.put("picked",0)}
        battle.put("selectedAll",false)
        assertNull(step(1136))
        assertEquals(206,step(1400))
        slots[5].put("equipped",false)
        assertNull(step(1550))
        assertEquals(106,step(1800))
        slots[5].put("equipped",true)
        assertNull(step(1900))
        assertEquals(206,step(2210))
        slots[5].put("selectedDefense",true)
        assertEquals(207,step(2600))
        slots[6].put("selectedDefense",true)
        battle.put("selectedAll",true)
        assertNull(step(2750))
        assertFalse(s.has("smartEvidence"))
        assertNull(step(3000))
        assertTrue(SmartBattle.canSubmit(s,battle))
    }

    @Test fun ordinaryChainDiscardsStaleTapAfterUserLinksOneGuard() {
        val s=state(auto.copy(guardTurns=-1))
        val first=row(10101).put("equipped",true).put("picked",0)
        val second=row(10201,2).put("equipped",true).put("picked",0)
        val b=board(first,second).put("focused",false).put("selectedAll",false)
        fun step(gen:Long,t:Long):Int? {
            val f=frame(b,gen)
            if(gen>1)f.raw.put("lastUserInput",JSONObject().put("at",1200))
            return SmartBattle.next(s,f.copy(controls=f.controls+
                CruiseControl(202,"Battle/tail",emptyList(),300.0,150.0,role="battle_defense_skill")),t).action?.control?.id
        }
        assertEquals(201,step(1,1000))
        first.put("selectedDefense",true)
        assertNull(step(2,1300))
        assertNull(step(3,2000))
        assertNull(step(3,2100))
        assertEquals(202,step(4,2200))
    }

    @Test fun ordinaryStartUsesFreshUnchangedGuardsOnceAndDoesNotCountTwice() {
        for(case in listOf("stable","manual","removed","slot","popup","frozen","private","epoch","button","animation","oldAnimation","sameFrame")){
            val s=state(auto.copy(guardTurns=-1)).put("status","running")
            val slots=(1..7).map{i->row(10001+i*100,i).put("selectedDefense",true)}
            val battle=board(*slots.toTypedArray()).put("focused",false).put("endEnabled",true)
            val key=OrdinaryGuard.startKey(s,battle)!!
            fun delivered(retry:Boolean){
                s.put("pending",JSONObject().put("id","c").put("purpose","start").put("createdAt",if(retry)3100 else 900)
                    .put("control",500).put("path","Battle/500").put("displayEpoch",1).put("pid",12)
                    .put("generation",if(retry)5 else 1).put("battleController",54).put("battleRound",1)
                    .put("guardChain",key).put("guardStartRetry",retry))
                assertTrue(CruiseReceipts.settle(s,JSONObject().put("id","c").put("delivered",true).put("at",if(retry)3200 else 1000)))
                assertEquals(1,s.optInt("turns"))
            }
            delivered(false)
            fun step(n:Long):String? {
                val at=n*600
                if(case!="oldAnimation")battle.put("barRead",if(case=="animation"&&n==3L)1 else 7)
                val f=frame(battle,if(case=="sameFrame")2 else n)
                f.raw.put("focused",true).put("displayEpoch",if(case=="epoch")2 else 1).put("capturedElapsed",at)
                if(case=="manual")f.raw.put("lastUserInput",JSONObject().put("at",1100))
                if(case=="slot")slots.last().put("action",94)
                if(case=="removed")slots.last().put("selectedDefense",false)
                if(case=="private"||case=="frozen")f.raw.put("privateDisplay",true)
                    .put("displayFrames",if(case=="private")n else 10).put("displayLastFrameElapsed",at-30)
                val controls=when(case){
                    "popup"->f.controls+CruiseControl(310,"UI/Popup(Clone)",emptyList(),5.0,7.0)
                    "button"->f.controls.map{if(it.id==500)it.copy(id=519) else it}
                    "animation","oldAnimation"->if(n==3L)emptyList() else f.controls
                    else->f.controls
                }
                return CruiseBattle.next(s,f.copy(elapsed=at,controls=controls),at).also{
                    if(it!=null)assertEquals(500,it.control.id)
                }?.purpose
            }
            for(n in 2L..4L)assertNull(case,step(n))
            if(case in listOf("stable","private")){
                assertEquals(case,"start",step(5))
                delivered(true)
            }else assertNull(case,step(5))
            for(n in 6L..11L)assertNull(case,step(n))
            assertEquals(case,1,s.getInt("turns"))
        }
    }

    @Test fun staggerOccupiesOneOfEightSlotsButOnlySevenCanGuard() {
        val s=state(auto.copy(guardTurns=-1))
        val live=(1..7).map{i->row(10001+i*100,i).put("equipped",true)}
        val inactive=JSONObject().put("identity",10201).put("action",8).put("unit",2)
            .put("playable",false).put("unableToAct",true).put("staggered",true).put("picked",0)
        val b=board(*live.reversed().toTypedArray(),inactive).put("focused",false).put("endEnabled",true)
        fun step(gen:Long):Int? {
            val f=frame(b,gen)
            val controls=(1..7).flatMap{i->listOf(
                CruiseControl(100+i,"Battle/p$i",emptyList(),i*90.0,200.0,role="battle_defense_portrait"),
                CruiseControl(200+i,"Battle/d$i",emptyList(),i*90.0,150.0,role="battle_defense_skill"))}
            return CruiseBattle.next(s,f.copy(controls=controls+f.controls.filter{it.id>=500}),gen*500)?.control?.id
        }
        for((i,row) in live.withIndex()){
            assertEquals(201+i,step(i+1L))
            row.put("selectedDefense",true)
            live.drop(i+1).forEach{it.put("picked",0)}
            b.put("selectedAll",i==6)
        }
        assertEquals(500,step(8))
        assertTrue(s.getString("smartEvidence").contains("confirmed=7 skipped=0"))
        assertNotNull(OrdinaryGuard.startKey(s,b))
        inactive.put("playable",true)
        assertFalse(SmartBattle.canSubmit(s,b))
        assertNull(OrdinaryGuard.startKey(s,b))
        b.getJSONArray("defenseSlots").remove(7)
        assertFalse(SmartBattle.canSubmit(s,b))
        assertNull(OrdinaryGuard.startKey(s,b))
        assertNull(step(9))
    }

    @Test fun fixingSlotFourRebuildsOnlyTheDroppedTailOfSevenGuards() {
        val s=state(auto.copy(guardTurns=1))
        val slots=(1..7).map{i->row(10001+i*100,i).put("equipped",true).put("selectedDefense",i!=4)}
        val battle=board(*slots.reversed().toTypedArray()).put("focused",false)
        fun step(gen:Long):Int? {
            val f=frame(battle,gen)
            val controls=(1..7).flatMap{i->listOf(
                CruiseControl(100+i,"Battle/p$i",emptyList(),i*90.0,200.0,role="battle_defense_portrait"),
                CruiseControl(200+i,"Battle/d$i",emptyList(),i*90.0,150.0,role="battle_defense_skill"))}
            return SmartBattle.next(s,f.copy(controls=controls),gen*600).action?.control?.id
        }
        assertEquals(204,step(1))
        slots[3].put("selectedDefense",true)
        slots.drop(4).forEach{it.put("picked",0).put("selectedDefense",false)}
        battle.put("selectedAll",false)
        assertEquals(205,step(2))
        // Game linked the default attack despite a delivered defense tap.
        slots[4].put("picked",51)
        assertNull(step(3))
        assertEquals(205,step(5))
        assertFalse(s.getJSONObject("smartInput").optBoolean("quick"))
        slots[4].put("selectedDefense",true)
        assertEquals(206,step(6))
        // Last slot has already been restored by the game. Never toggle it.
        slots.drop(5).forEach{it.put("selectedDefense",true)}
        battle.put("selectedAll",true)
        assertNull(step(7))
        assertTrue(SmartBattle.canSubmit(s,battle))
    }

    @Test fun aBrokenChainWillNotRetryAnotherCardOrFightUserInput() {
        for(reason in listOf("changed","input","unknown","empty")) {
            val s=state(auto.copy(guardTurns=1))
            val r=row(10115).put("equipped",true)
            val b=board(r).put("focused",false)
            assertEquals(201,SmartBattle.next(s,frame(b,1),1000).action?.control?.id)
            b.put("selectedAll",false)
            val next=frame(b,2)
            when(reason) {
                "changed"->r.put("defense",202)
                "input"->next.raw.put("lastUserInput",JSONObject().put("at",1500))
                "unknown"->r.put("picked",90)
                "empty"->r.remove("picked")
            }
            assertNull(SmartBattle.next(s,next,2700).action)
            assertFalse(SmartBattle.canSubmit(s,b))
        }
    }

    @Test fun anOccludedRepairRechecksTheSameLinkAndNeverReplaysTheGuard() {
        val s=state(auto.copy(guardTurns=-1,guardIdentity=10115))
        val left=row(10115)
        val next=row(10212,2)
        val b=board(left,next).put("focused",false)
        fun step(gen:Long):Int? {
            val f=frame(b,gen)
            val controls=f.controls+CruiseControl(102,"Battle/right",emptyList(),300.0,200.0,role="battle_defense_portrait")+
                CruiseControl(21,"Battle/right-card",emptyList(),300.0,150.0,role="battle_smart_skill")
            return SmartBattle.next(s,f.copy(controls=controls),gen*600).action?.control?.id
        }
        assertEquals(101,step(1))
        left.put("equipped",true).put("selectedDefense",true)
        next.put("picked",0); b.put("selectedAll",false)
        assertEquals(21,step(2))
        val req=JSONObject().put("purpose",SmartBattle.PURPOSE).put("id","one")
        val receipt=JSONObject().put("id","one").put("attempted",false).put("delivered",false).put("reason","occluded")
        assertTrue(SmartBattle.rejected(s,req,receipt))
        assertNull(step(2))
        assertEquals(21,step(3))
        assertTrue(SmartBattle.rejected(s,req,receipt))
        assertEquals(21,step(4))
        assertFalse(SmartBattle.rejected(s,req,receipt.put("attempted",true)))
        assertTrue(SmartBattle.rejected(s,req,receipt.put("attempted",false)))
        assertNull(step(5))
        assertFalse(SmartBattle.canSubmit(s,b))
        next.put("picked",21); b.put("selectedAll",true)
        assertTrue(SmartBattle.canSubmit(s,b))
    }

    @Test fun interruptedPortraitUsesOnlyTheUnsentActionOfTheSameSinner() {
        // The same sinner occupies two action slots after another sinner dies.
        for(case in listOf("retry","attempted","unknown","receipt","wrongSlot","changedPick","target","manual","guarded","old")) {
            val s=state(auto.copy(guardTurns=2,guardIdentity=10415))
            val first=row(10415,1,1).put("targetAction",7).put("equipped",false)
            val second=row(10415,13,1).put("targetAction",8).put("portrait",102).put("equipped",false)
            val b=board(first,second,row(10115,3)).put("focused",false).put("waveIndex",0)
            fun poll(gen:Long,now:Long):Int? {
                val f=liveFrame(b,gen)
                f.raw.put("capturedElapsed",now-5).put("displayEpoch",2)
                if(case=="manual" && gen>6)f.raw.put("lastUserInput",JSONObject().put("at",1500))
                return SmartBattle.next(s,f,now).action?.control?.id
            }
            assertEquals(case,101,poll(5,1000))
            first.put("equipped",true).put("selectedDefense",true).put("picked",201)
            assertEquals(case,102,poll(6,1300))
            val hand=s.getJSONObject("smartHand")
            fun interrupt(gen:Long,now:Long) {
                val input=JSONObject(s.getJSONObject("smartInput").toString())
                if(case=="wrongSlot")input.put("action",1)
                val p=JSONObject().put("id","command-$gen").put("purpose","battle_smart")
                    .put("pid",12).put("generation",gen).put("battleController",54).put("battleRound",1)
                    .put("createdAt",now).put("battleWave",0).put("displayEpoch",2).put("control",102)
                    .put("slotTopology",hand.getString("slotTopology")).put("smartInput",input)
                val receipt=JSONObject().put("id",if(case=="receipt")"other" else p.getString("id"))
                    .put("delivered",false).put("attempted",case=="attempted")
                    .put("reason","session_or_frame_changed").put("at",now+30)
                if(case=="unknown")receipt.remove("delivered")
                SmartBattle.rejected(s,p,receipt)
                SmartBattle.resumed(s,now+50)
            }
            interrupt(6,1300)
            when(case) {
                "changedPick"->second.put("picked",132)
                "target"->second.put("targetAction",7)
                "guarded"->second.put("selectedDefense",true).put("equipped",true).put("picked",202)
            }
            if(case=="old") {
                assertNull(poll(6,1500))
                assertEquals(1,hand.getInt("preparing"))
            }
            val retry=poll(7,1700)
            if(case=="retry" || case=="old") {
                assertEquals(case,102,retry)
                assertEquals(13,s.getJSONObject("smartInput").getInt("action"))
                interrupt(7,1700)
                assertNull("one retry per action",poll(8,2000))
            } else assertNull(case,retry)
        }
    }

    @Test fun incompleteOrdinaryHandMustNotDropQueuedGuardsOrRetoggleTheFirst() {
        val s=state(auto.copy(guardTurns=-1))
        val first=row(10415)
        val second=row(10716,2)
        val battle=board(first,second).put("focused",false)
        fun poll(gen:Long,at:Long):Int? {
            val f=frame(battle,gen)
            val controls=f.controls+CruiseControl(102,"Battle/right",emptyList(),300.0,200.0,role="battle_defense_portrait")
            return SmartBattle.next(s,f.copy(controls=controls),at).action?.control?.id
        }
        assertEquals(101,poll(5,1000))
        battle.put("defenseSlots",JSONArray().put(second))
        assertNull(poll(6,1400))
        assertNull(poll(9,5400))
        assertEquals(0,s.getJSONObject("smartHand").getInt("preparing"))
        battle.put("defenseSlots",JSONArray().put(second).put(second))
        assertNull(poll(10,6400))
        first.put("equipped",true)
        battle.put("defenseSlots",JSONArray().put(second).put(first))
        assertEquals(102,poll(11,7210))
        assertFalse(s.getJSONObject("smartHand").has("waitingSince"))
    }

    @Test fun missingGuardTargetBeforeDownCanRebindOnlyInTheSameLiveSlot() {
        val s=state(auto.copy(guardTurns=-1))
        val r=row(10415)
        val battle=board(r).put("focused",false)
        assertEquals(101,SmartBattle.next(s,frame(battle),1000).action?.control?.id)
        r.put("equipped",true)
        assertEquals(201,SmartBattle.next(s,frame(battle,6),1400).action?.control?.id)
        val req=JSONObject().put("purpose",SmartBattle.PURPOSE).put("id","one")
        val receipt=JSONObject().put("id","one").put("attempted",false).put("delivered",false).put("reason","target_missing")
        assertTrue(SmartBattle.rejected(s,req,receipt))
        assertNull(SmartBattle.next(s,frame(battle,6),2100).action)
        r.put("defense",301)
        val fresh=frame(battle,7)
        val live=fresh.copy(controls=fresh.controls+CruiseControl(301,"Battle/new",emptyList(),30.0,25.0,role="battle_defense_skill"))
        assertEquals(301,SmartBattle.next(s,live,2200).action?.control?.id)
        assertFalse(SmartBattle.rejected(s,req,receipt.put("attempted",true)))
    }
    @Test fun completedHandOnResumeCanStartWithoutOptionalRowsButNotWithoutGuardProof() {
        val slots=(1..6).map{row(10001+it*100,it)}
        val battle=board(*slots.toTypedArray()).put("round",2).put("focused",false).put("endEnabled",true)
        val s=state()
        val hand=JSONObject().put("scope","12/54/2").put("moves",JSONArray((1..6).map{JSONObject()}))
            .put("at",6).put("linkAt",2).put("linkRetries",2).put("generation",1245).put("prepared",true)
        s.put("smartHand",hand).put("smartInput",JSONObject().put("stage","card"))
        battle.put("defenseComplete",false).put("defenseSlots",JSONArray())
        assertNull(SmartBattle.next(s,frame(battle,1245),1000).action)
        assertTrue(hand.has("waitingSince"))
        battle.put("selectedAll",false)
        assertTrue(SmartBattle.next(s,frame(battle,1255),1500).handled)
        battle.put("selectedAll",true)
        val required=state(auto.copy(guardTurns=-1)).put("smartHand",JSONObject(hand.toString()))
        assertTrue(SmartBattle.next(required,frame(battle,1275),2000).handled)
        assertEquals("start",CruiseBattle.next(s,frame(battle,1275),3000)?.purpose)
        assertFalse(hand.has("waitingSince"))
        assertFalse(s.has("smartInput"))
        assertTrue(hand.getBoolean("boardReady"))
    }

    @Test fun ordinaryOcclusionNeverChangesTheOriginalSkillToGetPastTheGate() {
        val s=state(auto.copy(rules=listOf(SmartRule(identity=10115,move=SmartMove.Second))))
        val left=row(10115);val middle=row(10212,2);val right=row(10507,3)
        val battle=board(left,middle,right).put("focused",false)
        fun step(gen:Long):Int? {
            val f=frame(battle,gen)
            return SmartBattle.next(s,f.copy(controls=f.controls+(31..32).map {
                CruiseControl(it,"Battle/$it",emptyList(),300.0,150.0,role="battle_smart_skill")
            }),gen*650).action?.control?.id
        }
        assertEquals(12,step(1))
        left.put("picked",12)
        middle.put("selectedDefense",true).put("equipped",true)
        right.put("picked",0);battle.put("selectedAll",false)
        val req=JSONObject().put("purpose",SmartBattle.PURPOSE).put("id","one")
        val receipt=JSONObject().put("id","one").put("attempted",false).put("delivered",false).put("reason","occluded")
        assertEquals(31,step(2))
        assertTrue(SmartBattle.rejected(s,req,receipt))
        assertEquals(31,step(3))
        assertTrue(SmartBattle.rejected(s,req,receipt))
        assertEquals(31,step(4))
        assertTrue(SmartBattle.rejected(s,req,receipt))
        right.put("picked",31);battle.put("selectedAll",true)
        assertNull(step(5))
        assertTrue(middle.getBoolean("selectedDefense"))
        assertFalse(s.getJSONObject("smartHand").optBoolean("usedAlternate"))
    }

    @Test fun guardDroppedByLaterEditIsReconnectedBeforeTheRemainingAttacks() {
        val s=state(auto.copy(guardTurns=-1,guardIdentity=10115))
        val left=row(10115);val right=row(10507,2)
        val battle=board(left,right).put("focused",false)
        fun step(gen:Long):Int? {
            val f=frame(battle,gen)
            f.raw.put("capturedElapsed",gen*650).put("displayEpoch",1)
            return SmartBattle.next(s,f.copy(controls=f.controls+
                CruiseControl(21,"Battle/right-card",emptyList(),300.0,150.0,role="battle_smart_skill")),gen*650).action?.control?.id
        }
        assertEquals(101,step(1))
        left.put("equipped",true).put("selectedDefense",true)
        assertNull(step(2))
        left.put("selectedDefense",false).put("picked",0)
        right.put("picked",0);battle.put("selectedAll",false)
        assertEquals(201,step(3))
        s.put("pending",JSONObject().put("purpose",SmartBattle.PURPOSE).put("id","left-guard")
            .put("pid",12).put("battleController",54).put("battleRound",1).put("control",201)
            .put("generation",3).put("createdAt",1951)
            .put("smartInput",JSONObject(s.getJSONObject("smartInput").toString())))
        assertTrue(CruiseReceipts.settle(s,JSONObject().put("id","left-guard").put("attempted",true)
            .put("delivered",true).put("at",1952)))
        left.put("selectedDefense",true).put("picked",201)
        assertEquals(21,step(4))
    }

    @Test fun conditionalDefenseUsesThePickedCardPerSlotNotTheWholeSinnerOrAnotherTurn() {
        val left=row(10315,1,1)
        val right=row(10315,2,1).put("picked",22)
        val bystander=row(10415,3,2)
        for(focused in listOf(false,true)){
            val game=board(left,right,bystander).put("focused",focused)
            fun affected(rule:SmartRule) = SmartPlanner.plan(game,SmartPolicy(true,listOf(rule)))
                .filter{it.guard && it.requireGuard}.map{it.action}
            val skill1=SmartRule(identity=10315,move=SmartMove.Defense,guardOn=1)
            assertEquals(listOf(1),affected(skill1))
            assertEquals(listOf(2),affected(skill1.copy(guardOn=2)))
            assertTrue(affected(skill1.copy(guardOn=3)).isEmpty())
            assertEquals(listOf(1,2),affected(skill1.copy(guardOn=1031502,guardIfInHand=true)))
            assertEquals(listOf(2),affected(skill1.copy(guardOn=1031502)))
            assertTrue(affected(skill1.copy(from=2)).isEmpty())
            assertEquals(listOf(1,3),affected(skill1.copy(identity=0)))
            left.put("picked",777)
            assertTrue(affected(skill1).isEmpty())
            left.put("picked",11)
            val card=left.getJSONArray("hand").getJSONObject(1)
            card.put("id",11)
            assertTrue(affected(skill1).isEmpty())
            card.put("id",12)
        }
    }

    @Test fun conditionalGuardSurvivesSharingAndMalformedConditionsCannotTurnIntoBlanketDefense() {
        val r=SmartRule(identity=10315,move=SmartMove.Defense,guardOn=1031502,guardIfInHand=true)
        val tier=r.copy(guardOn=1,guardIfInHand=false)
        val policy=SmartPolicy(true,listOf(r,tier),scenes=mapOf(SmartVenue.Mirror to SmartPolicy(true,listOf(tier))))
        assertEquals(policy,SmartRuleShare.preview(SmartRuleShare.export(policy),SmartPolicy(true)))
        assertEquals(policy,SmartPolicy.parse(policy.json()))
        val blank=SmartRule(move=SmartMove.Defense)
        assertEquals("Defense",blank.json().getString("move"))
        assertFalse(blank.json().has("guardOn"))
        assertEquals("DefenseOnSkill",r.json().getString("move"))
        for(invalid in listOf(0,-1,4,1010102,1.4,"1",1L shl 33)) {
            assertThrows(IllegalArgumentException::class.java){SmartRule.parse(r.json().put("guardOn",invalid))}
        }
        assertThrows(IllegalArgumentException::class.java){SmartRule.parse(r.json().put("move","Defense"))}
        assertThrows(IllegalArgumentException::class.java){SmartRule.parse(r.json().put("guardIfInHand","true"))}
        assertFalse(SmartRuleGuide.sameConditions(tier,r))
        assertFalse(SmartRuleGuide.sameConditions(tier,blank))
        assertTrue(SmartRuleGuide.contradictory(tier.copy(missing=1)))
        assertFalse(SmartRuleGuide.simple(r))
        assertTrue(SmartRuleGuide.sentence(tier,SmartSkillBook.current).contains("已选中一技能"))
    }

    // Web 48: seven friendly actions, five enemies. Both a visible defense
    // and a collapsed drawer can still be reporting the previous attack.
    @Test fun focusedGuardAfterDeliveredTapChecksTheWholeBoardAndCorrectsOnlyThatSlot() {
        for(case in listOf("equipped","collapsed","late","touch","peer","owner","epoch","retarget","stale","repeated","popup","undelivered","preDown","exhausted")) {
            val owner=row(10101,1).put("equipped",true).put("targetAction",52)
            val peers=(2..7).map { i ->
                row(10001+100*i,i).put("equipped",i!=5).put("selectedDefense",i!=5)
                    .put("picked",if(i==5)51 else 200+i).put("targetAction",if(i==2)53 else 52)
            }
            val b=board(owner,*peers.toTypedArray()).put("focused",true).put("guardDrawing",false)
                .put("endEnabled",true).put("round",2).put("defenseTargets",JSONArray((52..56).map{
                    JSONObject().put("action",it).put("control",350+it)
                }))
            val opts=SmartPolicy(true,emptyList(),guardTurns=-1,guardIdentity=10101)
            val s=state(opts).put("status","running")
            var manual=0L
            var epoch=3
            fun sample(gen:Long,ms:Long):CruiseFrame {
                val f=liveFrame(b,gen)
                f.raw.put("capturedElapsed",ms).put("generation",gen).put("displayEpoch",epoch).put("pid",12)
                if(manual>0)f.raw.put("lastUserInput",JSONObject().put("at",manual))
                return f.copy(elapsed=ms)
            }
            fun tick(gen:Long,ms:Long)=SmartBattle.next(s,sample(gen,ms),ms).action?.control?.id
            fun ack(gen:Int,ms:Long) {
                val input=s.getJSONObject("smartInput")
                val pending=JSONObject().put("id","guard"+gen).put("pid",12).put("generation",gen)
                    .put("createdAt",ms).put("displayEpoch",epoch).put("battleController",54)
                    .put("battleRound",2).put("purpose",SmartBattle.PURPOSE).put("control",input.getInt("control"))
                    .put("slotEnd",input.optInt("slotEnd")).put("smartInput",JSONObject(input.toString()))
                s.put("pending",pending)
                assertTrue(CruiseReceipts.settle(s,JSONObject().put("id","guard"+gen).put("at",ms+50)
                    .put("attempted",true).put("delivered",true)))
            }
            assertEquals(case,201,tick(8025,1000))
            assertFalse(s.getJSONObject("smartInput").has("slotEnd"))
            if(case!="undelivered")ack(8025,1000)
            if(case=="collapsed")owner.put("equipped",false)
            assertNull(case,tick(8027,1270))
            when(case) {
                "late" -> owner.put("selectedDefense",true).put("picked",201)
                "touch" -> manual=1450
                "peer" -> peers[2].put("targetAction",53)
                "owner" -> owner.put("unit",81)
                "epoch" -> epoch=9
                "retarget" -> owner.put("targetAction",54)
                "popup" -> b.put("ego",JSONObject().put("open",true))
            }
            val result=tick(if(case=="repeated")8027 else 8031,if(case=="stale")5920 else 1790)
            if(case !in setOf("equipped","collapsed","preDown","exhausted")) {
                assertNull(case,result)
                if(case!="late")assertFalse(case,SmartBattle.canSubmit(s,b))
                continue
            }
            if(case=="collapsed") {
                assertEquals(case,101,result)
                val open=s.getJSONObject("smartInput")
                assertTrue(open.has("guardBoard"))
                ack(8031,1790)
                assertNull(tick(8032,1960))
                owner.put("equipped",true)
                assertNull(tick(8033,2130))
                assertEquals(case,201,tick(8034,2410))
            } else assertEquals(case,201,result)
            val pair=s.getJSONObject("smartInput")
            assertEquals(402,pair.getInt("slotEnd"))
            assertTrue(pair.getBoolean("guardPair"))
            assertEquals(52,pair.getInt("target"))
            val fresh=sample(8036,2550)
            val guest=com.lody.virtual.client.automation.LimbusSmartInput.canLink(fresh.raw,pair)
            assertTrue(case,guest)
            if(case=="preDown") {
                peers[3].put("targetAction",53)
                assertFalse(com.lody.virtual.client.automation.LimbusSmartInput.canLink(fresh.raw,pair))
            } else if(case=="exhausted") {
                assertNull(tick(8037,5200))
                assertEquals("paused",s.getString("status"))
                assertFalse(SmartBattle.canSubmit(s,b))
            } else {
                owner.put("selectedDefense",true).put("picked",201)
                assertNull(case,tick(8037,2830))
                assertTrue(case,SmartBattle.canSubmit(s,b))
                assertEquals(51,peers[3].getInt("picked"))
            }
        }
    }

    @Test fun sevenFriendlyActionsFourEnemiesRestoreOnlyTheGuardsOwnSharedAction() {
        val owner=row(10617,1,1).put("targetAction",52)
        val shared=row(10117,2,2).put("targetAction",52)
        val rest=(3..7).map{i->row(10001+i*100,i,i).put("targetAction",53+(i%3))}
        val game=board(owner,shared,*rest.toTypedArray()).put("focused",true).put("guardDrawing",false)
            .put("round",3).put("endEnabled",true).put("defenseTargets",JSONArray((52..55).map{
                JSONObject().put("action",it).put("control",350+it)
            }))
        val rule=SmartRule(identity=10617,move=SmartMove.Defense,guardOn=1)
        val task=state(SmartPolicy(true,listOf(rule))).put("status","running")
        fun tick(gen:Long,now:Long):Int? {
            val f=liveFrame(game,gen)
            val extra=listOf(CruiseControl(404,"enemy3",emptyList(),820.0,210.0,"battle_defense_target"),
                CruiseControl(405,"enemy4",emptyList(),920.0,220.0,"battle_defense_target"))
            f.raw.put("capturedElapsed",now).put("displayEpoch",1)
            return SmartBattle.next(task,f.copy(controls=f.controls+extra),now).action?.control?.id
        }
        assertEquals(101,tick(940,100))
        owner.put("equipped",true)
        assertEquals(201,tick(942,340))
        assertEquals(52,task.getJSONObject("smartInput").getInt("target"))
        owner.put("picked",0).put("targetAction",0)
        shared.put("targetAction",0)
        game.put("selectedAll",false).put("guardDrawing",true)
        assertEquals(402,tick(945,642))
        assertEquals("target",task.getJSONObject("smartInput").getString("stage"))
        assertEquals(52,task.getJSONObject("smartInput").getInt("target"))
        owner.put("selectedDefense",true).put("picked",201).put("targetAction",52)
        shared.put("targetAction",52)
        game.put("guardDrawing",false).put("selectedAll",true)
        val next=tick(949,3275)
        assertTrue(next==null || next==500)
        assertNotEquals("paused",task.optString("status"))
        assertEquals(21,shared.getInt("picked"))
        assertEquals(52,shared.getInt("targetAction"))
        assertTrue(SmartBattle.canSubmit(task,game))
    }

    @Test fun sharedTargetNeedsAnActualOriginalPairAndTheSameUnit() {
        val first=row(10315).put("targetAction",52)
        val other=row(10213,2).put("targetAction",52)
        val live=listOf(first,other)
        val b=board(first,other).put("focused",true).put("guardDrawing",false)
            .put("defenseTargets",focusedTargets(52,53))
        fun witness()=FocusedGuard.sharedTarget(b,live,first)
        assertEquals(52,witness())
        first.put("picked",0);assertEquals(0,witness());first.put("picked",11)
        other.put("targetAction",53);assertEquals(0,witness());other.put("targetAction",52)
        b.put("selectedAll",false);assertEquals(0,witness());b.put("selectedAll",true)
        b.put("defenseTargets",focusedTargets(52,52));assertEquals(0,witness())
        val step=JSONObject().put("sharedGuardTarget",52).put("original",52).put("action",1)
            .put("unit",1).put("identity",10315)
        assertTrue(FocusedGuard.mayReuseTarget(step,first))
        first.put("unit",2)
        assertFalse(FocusedGuard.mayReuseTarget(step,first))
    }

    @Test fun personalCardDefenseLimitsTheBuiltInEvadeToTheSelectedTier() {
        val autoEvade=SmartRule(family=SmartFamily.Solo,identity=10415,solo=true,threshold=1,move=SmartMove.Adaptive)
        val rule=SmartRule(identity=10415,move=SmartMove.Defense,guardOn=1)
        for(focus in listOf(false,true)) {
            val hand=board(row(10415).put("picked",12)).put("focused",focus)
            fun guards(vararg rules:SmartRule)=SmartPlanner.plan(hand,SmartPolicy(true,rules.toList())).filter{it.guard}
            assertEquals(1,guards(autoEvade).size)
            assertTrue(guards(autoEvade,rule).isEmpty())
            assertTrue(guards(rule,autoEvade).isEmpty())
            assertEquals(1,guards(autoEvade,rule.copy(from=2)).size)
            assertEquals(1,guards(rule.copy(guardIfInHand=true),autoEvade).single().guardOn)
            hand.getJSONArray("defenseSlots").getJSONObject(0).put("picked",11)
            assertEquals(1,guards(autoEvade,rule).single().guardOn)
        }
    }

    @Test fun expiredFifthGuardOnlyReacquiresAnUnchangedUnsentGap() {
        for (case in listOf("expired","wrong-action","move","epoch","late","picked","wave","guarded","attempted")) {
            val s=state(auto.copy(guardTurns=-1)).put("status","running")
            val slots=(1..8).map{i->row(10001+100*i,i).put("equipped",true)
                .put("selectedDefense",i !in 5..6).put("picked",if(i in 5..6)i*10+1 else 200+i)}
            val b=board(*slots.toTypedArray()).put("focused",false).put("waveIndex",0)
            fun tick(gen:Long,t:Long,epoch:Int=2):Int? {
                val f=frame(b,gen)
                val cs=(1..8).flatMap{i->listOf(
                    CruiseControl(100+i,"Battle/portrait",emptyList(),i*90.0,200.0,role="battle_defense_portrait"),
                    CruiseControl(200+i,"Battle/guard",emptyList(),i*90.0,150.0,role="battle_defense_skill"))}
                f.raw.put("capturedElapsed",t-5).put("displayEpoch",epoch)
                return SmartBattle.next(s,f.copy(controls=cs,elapsed=t),t).action?.control?.id
            }
            assertEquals(case,205,tick(4037,1000))
            val hand=s.getJSONObject("smartHand")
            val sent=JSONObject(s.getJSONObject("smartInput").toString())
            if(case=="wrong-action")sent.put("action",6)
            val p=JSONObject().put("id","expired").put("purpose","battle_smart").put("pid",12)
                .put("generation",4037).put("battleController",54).put("battleRound",1).put("control",205)
                .put("createdAt",1000L).put("expires",1900L).put("battleWave",0).put("displayEpoch",2)
                .put("slotTopology",hand.getString("slotTopology")).put("smartInput",sent)
            val r=JSONObject().put("id","expired").put("reason","expired").put("attempted",case=="attempted")
                .put("delivered",false).put("at",if(case=="late")1800 else 1920)
            assertEquals(case,case!="attempted",SmartBattle.rejected(s,p,r))
            if(case=="attempted")continue
            assertNull(tick(4037,1930))
            when(case) {
                "picked"->slots[4].put("picked",52)
                "move"->slots[4].put("defense",206)
                "guarded"->slots[4].put("selectedDefense",true).put("picked",205)
                "wave"->b.put("waveIndex",1)
            }
            val next=tick(4039,2120,if(case=="epoch")3 else 2)
            assertEquals(case,when(case){"expired"->205;"guarded"->206;else->null},next)
        }
    }

    @Test fun nineCustomGuardsKeepTheSameStartWitnessAndOnlyRetryOneSwallowedStart() {
        for(case in listOf("ready","edited","manual","foreign","partial","retarget","epoch","ordinaryAttack")){
            val rule=SmartRule(move=SmartMove.Defense,from=1,to=5)
            val s=state(SmartPolicy(true,listOf(rule))).put("status","running")
            val rows=(1..9).map{i->row(10001+100*((i-1)%5+1),i,(i-1)%5+1)
                .put("equipped",true).put("selectedDefense",true).put("picked",200+i).put("targetAction",i%2+1)}
            val b=board(*rows.toTypedArray()).put("focused",false).put("endEnabled",true)
                .put("barRead",7).put("round",4)
            val moves=JSONArray(rows.map{JSONObject().put("action",it.getInt("action"))
                .put("identity",it.getInt("identity")).put("unit",it.getInt("unit")).put("guard",true)
                .put("requireGuard",true)})
            val hand=JSONObject().put("scope","12/54/4").put("focused",false).put("moves",moves)
                .put("at",moves.length()).put("prepared",true)
            s.put("smartHand",hand)
            val key=requireNotNull(OrdinaryGuard.startKey(s,b,12))
            fun delivered(retry:Boolean) {
                s.put("pending",JSONObject().put("id","start").put("purpose","start")
                    .put("createdAt",if(retry)3100 else 900).put("pid",12).put("displayEpoch",4)
                    .put("generation",if(retry)694 else 689).put("battleController",54).put("battleRound",4)
                    .put("control",500).put("path","Battle/500").put("guardChain",key).put("guardStartRetry",retry))
                assertTrue(CruiseReceipts.settle(s,JSONObject().put("id","start")
                    .put("delivered",true).put("at",if(retry)3200 else 1000)))
                assertEquals(1,s.optInt("turns"))
            }
            delivered(false)
            when(case){
                "edited"->rows.last().put("picked",999)
                "foreign"->hand.put("scope","13/54/4")
                "partial"->hand.put("partial",true)
                "retarget"->moves.getJSONObject(6).put("unit",11)
                "ordinaryAttack"->rows.last().put("selectedDefense",false)
            }
            var retries=0
            for(i in 1..10){
                val at=1000L+i*500
                val f=frame(b,689L+i)
                f.raw.put("displayEpoch",if(case=="epoch")5 else 4).put("focused",true).put("capturedElapsed",at)
                if(case=="manual")f.raw.put("lastUserInput",JSONObject().put("at",1100L))
                val action=CruiseBattle.next(s,f.copy(elapsed=at),at)?:continue
                assertEquals(case,"start",action.purpose)
                ++retries
                delivered(true)
            }
            assertEquals(case,if(case=="ready")1 else 0,retries)
        }
    }

    @Test fun fiveGuardsTwoEnemiesAndAnIdlePickerRelinkOnlyOneVerifiedVacancy() {
        for(case in listOf("linked","recent-touch","other-drawing","two-gaps","captured","swapped","moving")){
            val owner=row(10617,1,1).put("targetAction",52)
            val others=(2..7).map{i->row(10001+100*i,i).put("targetAction",52+i%2).apply {
                if(i<=6)put("selectedDefense",true).put("equipped",true).put("picked",200+i)
            }}
            val b=board(owner,*others.toTypedArray()).put("focused",true).put("guardDrawing",false)
                .put("endEnabled",true).put("waveIndex",0).put("defenseTargets",focusedTargets(52,53))
            val s=state(SmartPolicy(true,listOf(SmartRule(identity=10617,move=SmartMove.Defense))))
                .put("status","running")
            fun tick(g:Long,t:Long):Int? {
                val f=liveFrame(b,g)
                f.raw.put("capturedElapsed",if(case=="captured"&&g>19)1300 else t).put("displayEpoch",3)
                if(g>19 && case=="recent-touch")f.raw.put("lastUserInput",JSONObject().put("at",1650))
                val controls=if(g>19 && case=="moving")f.controls.map{if(it.id==402)it.copy(x=824.0)else it}else f.controls
                return SmartBattle.next(s,f.copy(controls=controls,elapsed=t),t).action?.control?.id
            }
            assertEquals(case,101,tick(10,1000))
            owner.put("equipped",true)
            assertEquals(case,201,tick(12,1220))
            owner.put("picked",0).put("targetAction",0)
            b.put("selectedAll",false)
            assertEquals(case,402,tick(14,1550))
            assertEquals(case,402,tick(18,2060))
            when(case){
                "other-drawing"->b.put("drawingFrom",JSONObject().put("action",7))
                "two-gaps"->others.last().put("picked",0).put("targetAction",0)
                "swapped"->owner.put("unit",77)
            }
            val next=tick(21,2680)
            val input=s.optJSONObject("smartInput")
            if(case=="linked") {
                assertEquals(201,next)
                assertTrue(input!!.optBoolean("guardPair"))
                assertEquals(402,input.getInt("slotEnd"))
                assertEquals(52,input.getInt("target"))
                assertTrue(input.getBoolean("vacantGuard"))
                val guest=liveFrame(b,22)
                assertTrue(com.lody.virtual.client.automation.LimbusSmartInput.canLink(guest.raw,input))
                others.last().put("picked",0).put("targetAction",0)
                assertFalse(com.lody.virtual.client.automation.LimbusSmartInput.canLink(guest.raw,input))
                others.last().put("picked",71).put("targetAction",53)
                owner.put("selectedDefense",true).put("targetAction",52).put("picked",201)
                b.put("selectedAll",true)
                tick(25,3600)
                assertNotEquals("paused",s.getString("status"))
                assertTrue(SmartBattle.canSubmit(s,b))
            }else {
                assertFalse(case,input?.optBoolean("vacantGuard")==true)
                if(case=="recent-touch")assertNull(next)
            }
        }
    }
}
