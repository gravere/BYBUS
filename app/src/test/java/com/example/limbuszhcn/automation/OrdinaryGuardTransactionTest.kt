package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Regression of the Dec 19 R2 outcome: first guard linked, second drawer collapsed. */
class OrdinaryGuardTransactionTest {
    private fun identity(i:Int)=if(i<=3)10415 else 10100+i
    private fun skill(i:Int,n:Int)=identity(i)*100+n
    private fun row(i:Int)=JSONObject().put("action",i).put("unit",if(i in 1..3)1 else i)
        .put("identity",identity(i)).put("playable",true).put("picked",i*10+1)
        .put("portrait",100+i).put("defense",0).put("equipped",false).put("selectedDefense",false)
        .put("targetAction",0).put("hand",JSONArray((1..2).map { n ->
            JSONObject().put("id",i*10+n).put("skill",skill(i,n)).put("tier",n) }))
    private class Case {
        private val owner=OrdinaryGuardTransactionTest()
        val rows=(1..6).map(owner::row)
        val first=rows[0].put("equipped",true).put("selectedDefense",true).put("defense",201).put("picked",201)
        val second=rows[1].put("equipped",true).put("defense",202).put("picked",0)
        val b=JSONObject().put("active",true).put("supported",true).put("turnKnown",true).put("focused",false)
            .put("controllerId",1768398).put("round",2).put("tactics",true).put("defenseComplete",true)
            .put("selectedAll",false).put("endEnabled",true).put("barRead",7).put("slotCount",6)
            .put("guardDrawing",false).put("defenseSlots",JSONArray(rows))
        val moves=JSONArray((1..2).map { i -> JSONObject().put("action",i).put("identity",owner.identity(i))
            .put("guard",true).put("skill",0).put("requireGuard",true).put("source","regression").apply {
                if(i==1)put("linkedDefense",201) } })
        val links=JSONArray(rows.map { r -> JSONObject().put("action",r.getInt("action")).put("identity",r.getInt("identity")).apply {
            val i=r.getInt("action")
            if(i<=2){put("guard",true);put("skill",0);if(i==1)put("linkedDefense",201)}
            else {put("control",i*10+1);put("skill",owner.skill(i,1))}
        } })
        val hand=JSONObject().put("scope","12/1768398/2").put("focused",false).put("partial",false)
            .put("prepared",true).put("at",1).put("verified",1).put("orders",0)
            .put("moves",moves).put("links",links)
        val s=JSONObject().put("status","running").put("battlePhase","selecting")
            .put("battleOptions",CruiseBattleOptions(smart=SmartPolicy(enabled=true,rules=standardRules.filter{it.family==SmartFamily.Spider})).json())
            .put("smartHand",hand)
        fun frame(gen:Long,now:Long):CruiseFrame {
            val controls=rows.flatMap { r ->
                val i=r.getInt("action")
                listOf(CruiseControl(100+i,"Battle/$i/portrait",emptyList(),100.0+i*130,450.0,role="battle_defense_portrait"))+
                    if(r.getInt("defense")!=0)listOf(CruiseControl(r.getInt("defense"),"Battle/$i/guard",emptyList(),100.0+i*130,240.0,role="battle_defense_skill")) else emptyList()
            }+listOf(CruiseControl(500,"Battle/Start",emptyList(),1400.0,400.0,role="battle_start"),
                CruiseControl(501,"Battle/P",emptyList(),1450.0,400.0,role="battle_winrate"))
            return CruiseFrame(12,gen,now,1600,720,controls,"battle",JSONObject().put("battle",b)
                .put("focused",true).put("displayEpoch",1).put("capturedElapsed",now).put("width",1600).put("height",720)
                .put("controls",JSONArray(controls.map{ JSONObject().put("id",it.id).put("role",it.role)
                    .put("x",it.x).put("y",it.y).put("enabled",true).put("located",true).put("centered",true) })))
        }
        fun tick(gen:Long,now:Long,change:(CruiseFrame)->CruiseFrame={it})=SmartBattle.next(s,change(frame(gen,now)),now)
        fun send() { assertEquals(202,tick(217,1000).action?.control?.id) }
        fun pending(gen:Long,created:Long):JSONObject {
            val input=JSONObject(s.getJSONObject("smartInput").toString())
            return JSONObject().put("id","guard-$gen").put("purpose",SmartBattle.PURPOSE)
                .put("pid",12).put("generation",gen).put("createdAt",created).put("battleController",1768398)
                .put("battleRound",2).put("control",input.getInt("control")).put("smartInput",input)
                .also{s.put("pending",it)}
        }
        fun deliver(gen:Long=217,created:Long=1003,at:Long=1100) {
            pending(gen,created)
            assertTrue(CruiseReceipts.settle(s,JSONObject().put("id","guard-$gen").put("attempted",true)
                .put("delivered",true).put("at",at)))
        }
        fun collapse() {second.put("equipped",false).put("selectedDefense",false).put("defense",0).put("picked",0);b.put("selectedAll",false)}
        fun begin() {send();deliver();collapse()}
        fun reopen() {
            assertNull(tick(218,2400).action)
            assertEquals(102,tick(219,2700).action?.control?.id)
            assertTrue(s.getJSONObject("smartInput").has("ordinaryGuardReopen"))
            assertEquals(1,hand.getInt("at"));assertEquals(1,hand.getInt("verified"))
        }
    }
    // Scheduled all-guard walks the live gaps, not the mixed-move index.
    private fun scheduled()=Case().apply {
        s.remove("smartHand")
        s.put("battleOptions",CruiseBattleOptions(smart=SmartPolicy(enabled=true,guardTurns=-1)).json())
        rows.drop(2).forEach { it.put("picked",0).put("equipped",true).put("defense",200+it.getInt("action")) }
    }

    @Test fun allGuardReopensOnlyAfterMatchingDeliveryAndTwoStableReads() {
        val c=scheduled()
        c.begin()
        assertNull(c.tick(218,2400).action)
        assertNull(c.tick(218,2650).action)
        assertEquals(102,c.tick(219,2700).action?.control?.id)
        assertTrue(c.s.getJSONObject("smartInput").has("ordinaryGuardReopen"))
        c.deliver(219,2703,2800)
        c.second.put("equipped",true).put("defense",202)
        assertNull(c.tick(220,2890).action)
        assertNull(c.tick(221,3200).action)
        assertEquals(202,c.tick(222,3500).action?.control?.id)
        assertTrue(c.s.getJSONObject("smartInput").has("ordinaryGuardCommit"))
        c.deliver(222,3503,3600)
        c.second.put("selectedDefense",true).put("picked",202)
        assertEquals(203,c.tick(223,3850).action?.control?.id)
        assertTrue(c.first.getBoolean("selectedDefense"))
    }

    @Test fun scheduledGuardNeverRetriesOnMissingReceiptOrChangedNeighbor() {
        for(mode in listOf("missing","neighbor","transition","earlier")) {
            val c=scheduled()
            c.send()
            if(mode!="missing")c.deliver()
            c.collapse()
            if(mode=="neighbor")c.rows[4].put("picked",51)
            if(mode=="earlier")c.first.put("selectedDefense",false).put("picked",0)
            for(i in 0..3)assertNull(mode,c.tick(218L+i,2400L+300*i) {
                it.apply{if(mode=="transition")raw.put("displayTransition",true)}
            }.action)
            assertFalse(SmartBattle.canSubmit(c.s,c.b))
        }
    }

    @Test fun scheduledGuardDoesNotRetoggleDirectPortraitSelectionOrTrustStaleStart() {
        val c=scheduled()
        c.begin()
        assertNull(c.tick(218,2400).action)
        assertEquals(102,c.tick(219,2700).action?.control?.id)
        c.deliver(219,2703,2800)
        c.second.put("equipped",true).put("selectedDefense",true).put("defense",202).put("picked",202)
        assertNull(c.tick(220,3000){it.apply{raw.put("capturedElapsed",2750L)}}.action)
        assertEquals(203,c.tick(221,3200).action?.control?.id)
    }

    @Test fun collapsedSecondGuardReopensOnlyItsPortraitAndPreservesTheFirstGuard() {
        val c=Case();val first=c.first.toString();c.begin();c.reopen();c.deliver(219,2703,2800)
        c.second.put("equipped",true).put("defense",202)
        assertNull(c.tick(220,3000).action)
        assertNull(c.tick(221,3200).action)
        assertEquals(202,c.tick(222,3500).action?.control?.id)
        assertTrue(c.s.getJSONObject("smartInput").has("ordinaryGuardCommit"))
        c.deliver(222,3503,3600)
        c.second.put("selectedDefense",true).put("picked",202);c.b.put("selectedAll",true)
        assertNull(c.tick(223,3900).action)
        assertEquals(2,c.hand.getInt("verified"));assertEquals(first,c.first.toString())
        assertTrue(SmartBattle.canSubmit(c.s,c.b));assertFalse(c.hand.optBoolean("repaired"))
    }
    @Test fun collapsingPreviouslySelectedAttackRetainsItsOriginalGuardIntent() {
        val c=Case();c.second.put("picked",21);c.b.put("selectedAll",true)
        c.send();assertTrue(c.s.getJSONObject("smartInput").getBoolean("quick"));c.deliver();c.collapse();c.reopen()
        assertTrue(c.first.getBoolean("selectedDefense"));assertEquals(1,c.hand.getInt("verified"))
    }
    @Test fun portraitThatAlreadyConfirmsGuardNeedsNoAdditionalCardTap() {
        val c=Case();c.begin();c.reopen();c.deliver(219,2703,2800)
        c.second.put("equipped",true).put("defense",202).put("selectedDefense",true).put("picked",202)
        c.b.put("selectedAll",true)
        assertNull(c.tick(220,3200).action)
        assertEquals(2,c.hand.getInt("verified"));assertTrue(SmartBattle.canSubmit(c.s,c.b))
    }
    @Test fun twoFreshStableSamplesAreNecessaryBeforeReopening() {
        val c=Case();c.begin()
        assertNull(c.tick(218,2400).action)
        assertNull(c.tick(218,2700).action)
        assertEquals(102,c.tick(219,3000).action?.control?.id)
        val duplicate=Case();duplicate.begin()
        assertNull(duplicate.tick(218,2400).action)
        assertNull(duplicate.tick(219,2500).action)
        assertEquals(102,duplicate.tick(220,2700).action?.control?.id)
    }
    private fun Case.network(gen:Long,now:Long,active:Boolean) {
        val f=frame(gen,now)
        f.raw.put("models",if(active)JSONArray().put(JSONObject().put("type","NetworkingUI").put("connecting",true)) else JSONArray())
        assertEquals(active,CruisePopups.next(s,f,now).handled)
    }

    @Test fun longVerifiedNetworkOverlayDoesNotConsumeGuardReadbackTime() {
        val c=Case();c.begin()
        c.network(218,1200,true);c.network(219,31200,false)
        assertNull(c.tick(220,32400).action)
        assertEquals(102,c.tick(221,32700).action?.control?.id)
    }

    @Test fun passiveNetworkObservationAlsoFencesReadbackWhileReceiptsArePending() {
        val c=Case();c.begin()
        assertNull(c.tick(218,2400).action)
        val f=c.frame(219,2450)
        f.raw.put("models",JSONArray().put(JSONObject().put("type","NetworkingUI").put("connecting",true)))
        CruisePopups.observeNetworkBlock(c.s,f,2450)
        CruiseWaitClock.observe(c.s,true,2520) // The display hands off while the same modal is active.
        c.network(220,32500,false)
        assertEquals(1550L,CruiseWaitClock.elapsed(c.s,1100,32700))
        assertNull(c.tick(221,32700).action)
        assertEquals(102,c.tick(222,33000).action?.control?.id)
    }

    @Test fun verifiedNetworkOverlaySeparatesPreAndPostReconnectSamples() {
        val c=Case();c.begin()
        assertNull(c.tick(218,2400).action)
        c.network(219,2450,true);c.network(220,2500,false)
        assertNull(c.tick(221,2700).action)
        assertEquals(102,c.tick(222,3000).action?.control?.id)
    }

    @Test fun matchingDeliveryIsRequiredAndNoUncertainTapIsRepeated() {
        val c=Case();c.send();c.collapse()
        assertNull(c.tick(218,2400).action);assertNull(c.tick(219,2700).action)
        assertEquals("paused",c.s.optString("status"));assertEquals(1,c.hand.getInt("at"))
    }
    @Test fun anyOtherSlotChangeOrManualInputCancelsReopenWithoutSelectingAgain() {
        for(kind in listOf("manual","firstGuard","attack","identity","portrait","scope","display")) {
            val c=Case();c.begin()
            when(kind) {
                "firstGuard"->c.first.put("selectedDefense",false).put("picked",11)
                "attack"->c.rows[3].put("picked",42)
                "identity"->c.second.put("identity",10901)
                "portrait"->c.second.put("portrait",999)
                "scope"->c.b.put("round",3)
            }
            fun change(f:CruiseFrame)=f.also {
                if(kind=="manual")it.raw.put("lastUserInput",JSONObject().put("at",1200))
                if(kind=="display")it.raw.put("displayEpoch",2)
            }
            assertNull(kind,c.tick(218,2400,::change).action)
            assertNull(kind,c.tick(219,2700,::change).action)
            assertFalse(kind,c.hand.optBoolean("repaired"));assertEquals(kind,1,c.hand.getInt("at"))
        }
    }
    @Test fun aSecondCollapseCannotReopenAgainOrRepressTheGameSelector() {
        val c=Case();c.begin();c.reopen();c.deliver(219,2703,2800)
        c.second.put("equipped",true).put("defense",202)
        assertNull(c.tick(220,3200).action)
        assertEquals(202,c.tick(221,3500).action?.control?.id);c.deliver(221,3503,3600);c.collapse()
        assertNull(c.tick(222,4800).action);assertNull(c.tick(223,5200).action)
        assertEquals("running",c.s.getString("status")) // UP=3600; 5200 is still within the 1800ms window.
        assertNull(c.tick(224,5400).action)
        assertEquals("paused",c.s.getString("status"));assertEquals(1,c.hand.getInt("at"))
        assertTrue(c.first.getBoolean("selectedDefense"));assertFalse(c.hand.optBoolean("repaired"))
    }
    @Test fun anotherSlotChangingAfterReopenPreventsTheCommitCard() {
        val c=Case();c.begin();c.reopen();c.deliver(219,2703,2800)
        c.second.put("equipped",true).put("defense",202)
        assertNull(c.tick(220,3200).action)
        c.rows[3].put("picked",42)
        assertNull(c.tick(221,3500).action)
        assertEquals("paused",c.s.getString("status"));assertEquals(1,c.hand.getInt("at"))
        assertTrue(c.first.getBoolean("selectedDefense"));assertFalse(c.hand.optBoolean("repaired"))
    }

    @Test fun anAlreadyConfirmedGuardCannotBeOpenedOrToggledOff() {
        val c=Case();c.send();c.deliver()
        c.second.put("selectedDefense",true).put("picked",202);c.b.put("selectedAll",true)
        assertNull(c.tick(218,2400).action)
        assertEquals(2,c.hand.getInt("verified"));assertTrue(SmartBattle.canSubmit(c.s,c.b))
    }
    @Test fun missingPortraitOrStaleCaptureWaitsThenPausesWithoutInventingCoordinates() {
        for(kind in listOf("missing","stale","truncated","touch")) {
            val c=Case();c.begin()
            fun change(f:CruiseFrame):CruiseFrame=when(kind) {
                "missing"->f.copy(controls=f.controls.filterNot{it.id==102})
                "stale"->f.also{it.raw.put("capturedElapsed",1000)}
                "truncated"->f.also{it.raw.put("truncated",true)}
                else->f.also{it.raw.put("touchActive",true)}
            }
            assertNull(kind,c.tick(218,2400,::change).action);assertNull(kind,c.tick(219,2700,::change).action)
            assertNull(kind,c.tick(220,6500,::change).action)
            assertEquals(kind,"paused",c.s.getString("status"));assertFalse(kind,c.hand.optBoolean("repaired"))
        }
    }
    @Test fun rejectedReopenOrCommitRetainsItsProofAndCannotFallIntoGenericRetry() {
        for(stage in listOf("reopen","commit")) {
            val c=Case();c.begin();c.reopen()
            if(stage=="commit") {
                c.deliver(219,2703,2800);c.second.put("equipped",true).put("defense",202)
                assertNull(c.tick(220,3200).action);assertEquals(202,c.tick(221,3500).action?.control?.id)
            }
            val gen=if(stage=="commit")221L else 219L
            val created=if(stage=="commit")3503L else 2703L
            val pending=c.pending(gen,created)
            val receipt=JSONObject().put("id","guard-$gen").put("delivered",false).put("attempted",false)
                .put("reason","target_missing").put("at",created+40)
            assertTrue(stage,SmartBattle.rejected(c.s,pending,receipt))
            assertTrue(CruiseReceipts.settle(c.s,receipt))
            assertEquals(stage,"paused",c.s.getString("status"))
            val input=c.s.getJSONObject("smartInput")
            assertTrue(stage,input.has(if(stage=="commit")"ordinaryGuardCommit" else "ordinaryGuardReopen"))
            c.s.put("status","running") // A Continue cannot turn the same proof into an unowned tap.
            assertNull(stage,c.tick(gen+1,created+400).action)
            assertEquals(stage,"paused",c.s.getString("status"))
            assertEquals(stage,1,c.hand.getInt("at"));assertTrue(c.first.getBoolean("selectedDefense"))
        }
    }
    @Test fun inactiveSlotWithoutPortraitOrTargetCanStillProveTheRestOfTheBoard() {
        val c=Case();val inactive=c.rows.last()
        inactive.put("unableToAct",true).put("playable",false).put("picked",0)
        inactive.remove("portrait");inactive.remove("targetAction")
        c.begin();c.reopen()
        assertEquals(10415,c.first.getInt("identity"));assertEquals(10415,c.second.getInt("identity"))
        assertEquals(c.first.getInt("unit"),c.second.getInt("unit"))
        assertTrue(c.first.getBoolean("selectedDefense"))
    }
    @Test fun malformedInactiveSlotCannotCreateARecoveryJournal() {
        for(kind in listOf("missingPlayable","picked","guard")) {
            val c=Case();val inactive=c.rows.last()
            inactive.put("unableToAct",true).put("playable",false).put("picked",0)
            inactive.remove("portrait");inactive.remove("targetAction")
            when(kind) {
                "missingPlayable"->inactive.remove("playable")
                "picked"->inactive.put("picked",61)
                else->inactive.put("selectedDefense",true)
            }
            c.send()
            assertFalse(kind,c.moves.getJSONObject(1).has("guardTransaction"))
        }
    }

    @Test fun ordinaryInitialSuccessDoesNotFreezeUnrelatedTailSelections() {
        val c=Case();c.send();c.deliver()
        c.second.put("selectedDefense",true).put("picked",202)
        c.rows[3].put("picked",42) // Game relinks a normal tail while the first guard settles.
        c.b.put("selectedAll",true)
        assertNull(c.tick(218,2400).action)
        assertEquals("running",c.s.getString("status"))
        assertEquals(2,c.hand.getInt("verified"));assertEquals(2,c.hand.getInt("at"))
        assertTrue(c.first.getBoolean("selectedDefense"));assertTrue(SmartBattle.canSubmit(c.s,c.b))
        assertFalse(c.moves.getJSONObject(1).getJSONObject("guardTransaction").optBoolean("reopened"))
    }
    @Test fun trackedTargetThatBecomesUnreadableCannotBeSkippedOrReplaced() {
        for(kind in listOf("identity","action","unplayable")) {
            val c=Case();c.begin()
            when(kind) {
                "identity"->c.second.put("identity",10901)
                "action"->c.second.put("action",99)
                else->c.second.put("playable",false)
            }
            assertNull(kind,c.tick(218,2400).action)
            assertEquals(kind,1,c.hand.getInt("at"));assertEquals(kind,1,c.hand.getInt("verified"))
            assertNull(kind,c.tick(219,3100).action)
            assertEquals(kind,"paused",c.s.getString("status"))
            assertEquals(kind,1,c.hand.getInt("at"));assertEquals(kind,1,c.hand.getInt("verified"))
            assertTrue(kind,c.first.getBoolean("selectedDefense"));assertFalse(kind,c.hand.optBoolean("repaired"))
        }
    }

}
