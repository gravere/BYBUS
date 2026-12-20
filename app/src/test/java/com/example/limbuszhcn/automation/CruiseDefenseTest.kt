package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseDefenseTest {
    private fun state(options:CruiseBattleOptions)=JSONObject().put("status","running").put("battleOptions",options.json())
    private fun frame(selected:Boolean=true,defense:Boolean=false,equipped:Boolean=false,evade:Boolean=true,
        round:Int=1,action:Int=101,unit:Int=1)=CruiseFrame(7,1,1000,1200,800,listOf(
        CruiseControl(1,"Battle/Win",emptyList(),100.0,100.0,"battle_winrate"),
        CruiseControl(2,"Battle/Start",emptyList(),200.0,100.0,"battle_start"),
        CruiseControl(3,"Battle/Portrait",emptyList(),300.0,100.0,"battle_defense_portrait"),
        CruiseControl(4,"Battle/Defense",emptyList(),400.0,100.0,"battle_defense_skill")),"battle",
        JSONObject().put("battle",JSONObject().put("supported",true).put("active",true).put("selectedAll",selected)
            .put("endEnabled",true).put("turnKnown",true).put("firstRound",round==1).put("round",round)
            .put("controllerId",10).put("slotCount",1).put("defenseComplete",true)
            .put("defenseSlots",JSONArray().put(JSONObject().put("action",action).put("unit",unit)
                .put("selectedDefense",defense).put("equipped",equipped).put("evade",evade).put("portrait",3).put("defense",4)))))
    private fun delivered(s:JSONObject,purpose:String,at:Long=1000){
        s.put("pending",JSONObject().put("id","test").put("purpose",purpose).put("createdAt",at))
        CruiseReceipts.settle(s,JSONObject().put("id","test").put("delivered",true))
    }
    @Test fun temporaryMissingSlotDuringFixedGuardDoesNotCancelTheTurn() {
        val s=state(CruiseBattleOptions(firstRoundDefense=true))
        assertEquals(3,CruiseDefense.next(s,frame(),1000).action?.control?.id)
        val waiting=frame(equipped=true).copy(generation=2)
        waiting.raw.getJSONObject("battle").put("defenseSlots",JSONArray())
        assertNull(CruiseDefense.next(s,waiting,1350).action)
        assertEquals("running",s.getString("status"))
        assertEquals(4,CruiseDefense.next(s,frame(equipped=true).copy(generation=3),1590).action?.control?.id)
    }
    @Test fun fixedGuardReceiptStartsItsWaitAfterCrossProcessDelivery() {
        val s=state(CruiseBattleOptions(firstRoundDefense=true))
        assertEquals(3,CruiseDefense.next(s,frame(),1000).action?.control?.id)
        s.put("pending",JSONObject().put("id","slow").put("purpose","battle_defense").put("createdAt",1000))
        CruiseReceipts.settle(s,JSONObject().put("id","slow").put("delivered",true).put("at",9500))
        assertEquals(9500,s.getLong("defenseWaitingAt"))
        assertNull(CruiseDefense.next(s,frame().copy(generation=2),9700).action)
        assertEquals("running",s.getString("status"))
        assertEquals(4,CruiseDefense.next(s,frame(equipped=true).copy(generation=3),9800).action?.control?.id)
    }

    @Test fun missingFixedGuardRowsDoNotRestartOrSpendTheDefenseBudget() {
        val s=state(CruiseBattleOptions(soloDefenseTurns=2))
        assertEquals(3,CruiseDefense.next(s,frame(),1000).action?.control?.id)
        val round=s.getString("defenseRound")
        fun partial(gen:Long)=frame().copy(generation=gen).also {
            it.raw.getJSONObject("battle").put("defenseSlots",JSONArray()).put("defenseComplete",false).put("barRead",true)
        }
        assertNull(CruiseDefense.next(s,partial(2),1600).action)
        assertNull(CruiseDefense.next(s,partial(3),8400).action)
        assertEquals(round,s.getString("defenseRound"))
        assertEquals(0,s.optInt("soloDefenseUsed"))
        assertTrue(s.has("defenseWaiting"))
        assertNull(CruiseDefense.next(s,frame().copy(generation=4),8500).action)
        assertEquals("running",s.getString("status"))
        assertEquals(4,CruiseDefense.next(s,frame(equipped=true).copy(generation=5),8600).action?.control?.id)
    }

    @Test fun missingFixedGuardRowsEventuallyPauseWithoutFallingBackToAttack() {
        val s=state(CruiseBattleOptions(firstRoundDefense=true))
        assertEquals(3,CruiseDefense.next(s,frame(),1000).action?.control?.id)
        val f=frame().also{it.raw.getJSONObject("battle").put("defenseSlots",JSONArray())}
        assertNull(CruiseDefense.next(s,f.copy(generation=2),1500).action)
        assertNull(CruiseDefense.next(s,f.copy(generation=3),9501).action)
        assertEquals("paused",s.getString("status"))
        assertEquals(0,s.optInt("soloDefenseUsed"))
        assertTrue(s.has("defenseWaiting"))
    }

    @Test fun disabledOptionsLeaveNormalBattleUntouched(){
        assertFalse(CruiseDefense.next(state(CruiseBattleOptions()),frame(),1000).handled)
        assertFalse(CruiseDefense.next(state(CruiseBattleOptions(firstRoundDefense=true)),frame(round=2),1000).handled)
    }
    @Test fun fixedDefenseWaitsForTheRightControlWithoutRetoggling() {
        for (o in listOf(CruiseBattleOptions(firstRoundDefense=true),CruiseBattleOptions(soloDefenseTurns=2))) {
            val s=state(o)
            val f=frame()
            val moving=f.copy(controls=f.controls.filterNot{it.id==3})
            assertNull(CruiseBattle.next(s,moving,1000))
            assertEquals("running",s.getString("status"))
            val reused=f.copy(controls=f.controls.map{if(it.id==3)it.copy(role="battle_defense_target") else it})
            assertNull(CruiseBattle.next(s,reused,1250))
            assertEquals(3,CruiseBattle.next(s,f,1300)?.control?.id)
            delivered(s,"battle_defense",1300)
            val opening=frame(equipped=true)
            assertNull(CruiseBattle.next(s,opening.copy(controls=opening.controls.filterNot{it.id==4}),1600))
            assertEquals(4,CruiseBattle.next(s,opening,1700)?.control?.id)
            delivered(s,"battle_defense",1700)
            assertEquals("start",CruiseBattle.next(s,frame(defense=true,equipped=true),1850)?.purpose)
        }
    }

    @Test fun fixedDefenseMissingControlRemainsBoundedAcrossPause() {
        val s=state(CruiseBattleOptions(firstRoundDefense=true))
        val f=frame().let{it.copy(controls=it.controls.filterNot{v->v.id==3})}
        assertNull(CruiseBattle.next(s,f,1000))
        CruiseDefense.resumed(s,9400,1)
        assertNull(CruiseBattle.next(s,f,9700))
        assertEquals("running",s.getString("status"))
        assertNull(CruiseBattle.next(s,f,12910))
        assertEquals("paused",s.getString("status"))
    }

    @Test fun actualSelectedDefenseIsRequiredBeforeStart(){
        val s=state(CruiseBattleOptions(firstRoundDefense=true))
        assertEquals(3,CruiseBattle.next(s,frame(),1000)?.control?.id)
        delivered(s,"battle_defense")
        assertNull(CruiseBattle.next(s,frame(),1200)) // Delivery alone is insufficient.
        assertEquals(4,CruiseBattle.next(s,frame(equipped=true),1400)?.control?.id)
        delivered(s,"battle_defense",1400)
        assertEquals("start",CruiseBattle.next(s,frame(defense=true,equipped=true),1600)?.purpose)
    }
    @Test fun uncertainDefenseAndNonEvadeStopWithoutAttackFallback(){
        val s=state(CruiseBattleOptions(true,requireEvade=true))
        assertNull(CruiseBattle.next(s,frame(defense=true,evade=false),1000))
        assertEquals("paused",s.getString("status"))
        val missing=state(CruiseBattleOptions(true))
        val f=frame();f.raw.getJSONObject("battle").put("defenseComplete",false)
        assertNull(CruiseBattle.next(missing,f,1000));assertEquals("paused",missing.getString("status"))
    }
    @Test fun soloBudgetCreditsObservedTurnsOnceAndSurvivesBattleChanges(){
        val s=state(CruiseBattleOptions(soloDefenseTurns=2))
        assertEquals("start",CruiseBattle.next(s,frame(defense=true),1000)?.purpose)
        delivered(s,"start")
        assertNull(CruiseBattle.next(s,frame(defense=true),1200));assertEquals(0,s.optInt("soloDefenseUsed"))
        CruiseBattle.next(s,frame(defense=true).copy(controls=emptyList()),1400)
        assertEquals(1,s.getInt("soloDefenseUsed"));CruiseDefense.transitioned(s);assertEquals(1,s.getInt("soloDefenseUsed"))
        // The controller may be pooled and both battles start on turn one.
        assertEquals("start",CruiseBattle.next(s,frame(defense=true,action=202),2000)?.purpose)
        delivered(s,"start",2000);CruiseBattle.next(s,frame(defense=true,action=202).copy(controls=emptyList()),2400)
        assertEquals(2,s.getInt("soloDefenseUsed"))
        assertFalse(CruiseDefense.next(s,frame(round=2,action=202),2600).handled)
        s.put("completedInStep",1)
        assertTrue(CruiseDefense.next(s,frame(defense=true),3000).handled)
        assertEquals(0,s.getInt("soloDefenseUsed"))
    }
    @Test fun unavailableStartAndUnconfirmedSelectionHaveBoundedWaits(){
        val s=state(CruiseBattleOptions(true))
        val f=frame(defense=true).copy(controls=frame().controls.filter{it.role!="battle_start"})
        assertNull(CruiseBattle.next(s,f,1000));assertNull(CruiseBattle.next(s,f,10000));assertEquals("paused",s.getString("status"))
        val waiting=state(CruiseBattleOptions(true))
        assertEquals("battle_defense",CruiseBattle.next(waiting,frame(),1000)?.purpose)
        assertNull(CruiseBattle.next(waiting,frame(),10000));assertEquals("paused",waiting.getString("status"))
    }
    @Test fun neverDeliveredStartCannotSpendDefenseBudget(){
        val s=state(CruiseBattleOptions(soloDefenseTurns=2))
        assertEquals("start",CruiseBattle.next(s,frame(defense=true),1000)?.purpose)
        s.put("pending",JSONObject().put("id","x").put("purpose","start"))
        CruiseReceipts.settle(s,JSONObject().put("id","x").put("delivered",false).put("attempted",false))
        CruiseDefense.transitioned(s);assertEquals(0,s.optInt("soloDefenseUsed"))
    }
    private fun targetingFrame(target:Int=501,generation:Long=2):CruiseFrame {
        val f=frame(equipped=true).copy(generation=generation)
        f.raw.getJSONObject("battle").getJSONArray("defenseSlots").getJSONObject(0).put("targetAction",target)
        f.raw.getJSONObject("battle").put("defenseTargets",JSONArray().put(JSONObject().put("action",501).put("control",9)))
        return f.copy(controls=f.controls+CruiseControl(9,"Battle/Enemy",emptyList(),600.0,200.0,"battle_defense_target"))
    }
    private fun focusedFixed(gen:Long,target:Int,guard:Boolean,ready:Boolean=target!=0)=
        targetingFrame(target,generation=gen).also { f ->
            val b=f.raw.getJSONObject("battle").put("focused",true).put("selectedAll",ready)
            b.getJSONArray("defenseSlots").getJSONObject(0).put("selectedDefense",guard)
                .put("identity",10115).put("playable",true).put("picked",if(guard)4 else 11)
        }

    @Test fun focusedFixedDefenseDoesNotStartWithADifferentTargetThanItSent() {
        val s=state(CruiseBattleOptions(firstRoundDefense=true))
        assertEquals(4,CruiseBattle.next(s,focusedFixed(1,501,false),1000)?.control?.id)
        delivered(s,"battle_defense",1000)
        assertEquals(9,CruiseBattle.next(s,focusedFixed(3,0,true),1600)?.control?.id)
        assertEquals(501,s.getJSONObject("defenseInput").getInt("target"))
        delivered(s,"battle_defense",1600)
        assertNull(CruiseBattle.next(s,focusedFixed(4,502,true,ready=false),2100))
        assertNull("Start must not accept the selected guard aimed at B",
            CruiseBattle.next(s,focusedFixed(5,502,true),2400))
        assertFalse(s.has("defenseStarted"));assertEquals(0,s.optInt("soloDefenseUsed"))
        assertEquals("start",CruiseBattle.next(s,focusedFixed(6,501,true),2700)?.purpose)
    }

    @Test fun focusedFixedDefensePausesOnPersistentMismatchWithoutSpendingBudget() {
        val s=state(CruiseBattleOptions(soloDefenseTurns=1))
        assertEquals(4,CruiseBattle.next(s,focusedFixed(1,501,false),1000)?.control?.id)
        delivered(s,"battle_defense",1000)
        assertEquals(9,CruiseBattle.next(s,focusedFixed(3,0,true),1600)?.control?.id)
        delivered(s,"battle_defense",1600)
        assertNull(CruiseBattle.next(s,focusedFixed(4,502,true),2300))
        assertEquals("running",s.getString("status"))
        assertNull(CruiseBattle.next(s,focusedFixed(5,502,true),12500))
        assertEquals("paused",s.getString("status"))
        assertFalse(s.has("defenseStarted"));assertEquals(0,s.optInt("soloDefenseUsed"))
        s.put("status","running")
        CruiseDefense.resumed(s,60000,5)
        assertNull(CruiseBattle.next(s,focusedFixed(6,502,true),61000))
        assertEquals("running",s.getString("status"));assertFalse(s.has("defenseStarted"))
        assertEquals("start",CruiseBattle.next(s,focusedFixed(7,501,true),61200)?.purpose)
        assertEquals(0,s.optInt("soloDefenseUsed"))
    }

    @Test fun fixedGuardBeforeAnyExplicitTargetAllowsALegalAutomaticLinkAndAnOrdinaryNoTargetGuard() {
        val focused=state(CruiseBattleOptions(firstRoundDefense=true))
        assertEquals(4,CruiseBattle.next(focused,focusedFixed(1,501,false),1000)?.control?.id)
        assertEquals(0,focused.getJSONObject("defenseInput").getInt("target")) // Card tap, not an aim.
        delivered(focused,"battle_defense",1000)
        assertEquals("start",CruiseBattle.next(focused,focusedFixed(2,502,true),1500)?.purpose)
        val ordinary=state(CruiseBattleOptions(firstRoundDefense=true))
        assertEquals(4,CruiseBattle.next(ordinary,frame(equipped=true),1000)?.control?.id)
        delivered(ordinary,"battle_defense",1000)
        val linked=frame(defense=true,equipped=true).copy(generation=2)
        linked.raw.getJSONObject("battle").put("focused",false).getJSONArray("defenseSlots")
            .getJSONObject(0).put("targetAction",0)
        assertEquals("start",CruiseBattle.next(ordinary,linked,1500)?.purpose)
    }

    @Test fun focusedFixedGuardWithoutTargetCannotStartOrRetoggleItsCard() {
        val s=state(CruiseBattleOptions(firstRoundDefense=true))
        fun current(gen:Long)=targetingFrame(target=0,generation=gen).also {
            it.raw.getJSONObject("battle").put("focused",true).put("selectedAll",true)
                .getJSONArray("defenseSlots").getJSONObject(0).put("selectedDefense",true)
        }
        assertNull(CruiseBattle.next(s,current(1),1000))
        assertFalse(s.has("defenseStarted"))
        assertFalse(s.has("defenseInput"))
        assertNull(CruiseBattle.next(s,current(2),4400))
        assertEquals("running",s.getString("status"))
        assertNull(CruiseBattle.next(s,current(3),4600))
        assertEquals("paused",s.getString("status"))
        assertEquals(0,s.optInt("soloDefenseUsed"))
    }

    @Test fun focusedFixedGuardFinishesPendingTargetWithoutSelectingTheCardAgain() {
        val s=state(CruiseBattleOptions(firstRoundDefense=true))
        fun current(gen:Long,target:Int,selected:Boolean)=targetingFrame(target,generation=gen).also {
            val b=it.raw.getJSONObject("battle").put("focused",true).put("selectedAll",target!=0)
            b.getJSONArray("defenseSlots").getJSONObject(0).put("selectedDefense",selected)
                .put("identity",10115).put("playable",true).put("picked",if(selected)4 else 11)
        }
        assertEquals(4,CruiseBattle.next(s,current(1,501,false),1000)?.control?.id)
        val card=s.getJSONObject("defenseInput")
        assertEquals("card",card.getString("stage"));assertEquals(10115,card.getInt("identity"))
        assertEquals(501,card.getInt("fromTarget"));assertEquals(0,card.getInt("target"))
        delivered(s,"battle_defense",1000)
        assertEquals(9,CruiseBattle.next(s,current(3,0,true),1600)?.control?.id)
        val aim=s.getJSONObject("defenseInput")
        assertEquals("target",aim.getString("stage"));assertEquals(501,aim.getInt("target"))
        assertEquals(0,aim.getInt("fromTarget"));assertTrue(aim.getBoolean("selectedDefense"))
        delivered(s,"battle_defense",1600)
        assertNull(CruiseBattle.next(s,current(4,0,true),1700))
        assertEquals("start",CruiseBattle.next(s,current(5,501,true),1900)?.purpose)
        assertEquals(0,s.optInt("soloDefenseUsed"))
    }

    @Test fun counterKeepsOriginalTargetAndWaitsForActualDefenseSelection(){
        val s=state(CruiseBattleOptions(true))
        assertEquals(4,CruiseBattle.next(s,targetingFrame(),1000)?.control?.id)
        delivered(s,"battle_defense")
        assertNull(CruiseBattle.next(s,targetingFrame(generation=2),2000)) // Old observation cannot confirm target mode.
        assertEquals(9,CruiseBattle.next(s,targetingFrame(target=0,generation=3),2200)?.control?.id)
        delivered(s,"battle_defense",2200)
        assertNull(CruiseBattle.next(s,targetingFrame(generation=4),3000)) // Never replay the target click.
        assertEquals("start",CruiseBattle.next(s,frame(defense=true,equipped=true),3200)?.purpose)
    }
    @Test fun pendingCounterCanSelectOriginalTargetWhileDefenseButtonIsHidden(){
        val s=state(CruiseBattleOptions(true))
        assertEquals(4,CruiseBattle.next(s,targetingFrame(),1000)?.control?.id)
        delivered(s,"battle_defense")
        fun selector(generation:Long):CruiseFrame = targetingFrame(target=0,generation=generation).let {
            it.copy(controls=it.controls.filterNot { control -> control.id==4 })
        }
        assertNull(CruiseBattle.next(s,selector(2),2000))
        assertEquals("running",s.getString("status")) // The old pending selector is not actionable.
        assertEquals(9,CruiseBattle.next(s,selector(3),2200)?.control?.id)
        delivered(s,"battle_defense",2200)
        assertNull(CruiseBattle.next(s,selector(4),3000)) // Do not resend the target click.
        assertEquals("running",s.getString("status"))
    }
    @Test fun unknownOrAmbiguousTargetDoesNotChooseAnotherEnemy(){
        val s=state(CruiseBattleOptions(true))
        assertEquals(4,CruiseBattle.next(s,targetingFrame(target=999),1000)?.control?.id)
        delivered(s,"battle_defense")
        assertNull(CruiseBattle.next(s,targetingFrame(generation=3),2500))
        assertNull(CruiseBattle.next(s,targetingFrame(generation=4),10000))
        assertEquals("paused",s.getString("status"))
    }
    @Test fun pauseTimeDoesNotExpireDefenseWaitOrPermitStaleTargetSelection(){
        val s=state(CruiseBattleOptions(true))
        CruiseBattle.next(s,targetingFrame(),1000);delivered(s,"battle_defense")
        CruiseDefense.resumed(s,60000,3)
        assertNull(CruiseBattle.next(s,targetingFrame(generation=3),61000))
        assertEquals("running",s.getString("status"))
        assertEquals(9,CruiseBattle.next(s,targetingFrame(generation=4),62000)?.control?.id)
    }
}
