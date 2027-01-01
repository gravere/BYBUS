package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class OrdinaryLinkTest {
    private fun row(i:Int)=JSONObject().put("action",i).put("identity",10001+i*100).put("unit",i)
        .put("playable",true).put("picked",i*10+1).put("portrait",100+i).put("defense",200+i)
        .put("selectedDefense",false).put("equipped",false).put("targetAction",0)
        .put("hp",80).put("maxHp",100).put("sanity",35).put("incoming",1)
        .put("hand",JSONArray((1..2).map { n->JSONObject().put("id",i*10+n).put("skill",1000100+i*10000+n)
            .put("tier",n).put("power",n*2).put("scale",2).put("coins",n).put("color",1) }))

    private fun frame(b:JSONObject,gen:Long,now:Long):CruiseFrame {
        val rows=SmartPlanner.rows(b.getJSONArray("defenseSlots"))
        val controls=rows.flatMap { r->
            val x=r.getInt("action")*180.0
            listOf(CruiseControl(r.getInt("portrait"),"portrait/${r.getInt("action")}",emptyList(),x,480.0,"battle_defense_portrait"),
                CruiseControl(r.getInt("defense"),"guard/${r.getInt("action")}",emptyList(),x,380.0,"battle_defense_skill"))+
                SmartPlanner.rows(r.getJSONArray("hand")).map { card ->
                    CruiseControl(card.getInt("id"),"card/${card.getInt("id")}",emptyList(),x,300.0,"battle_smart_skill") }
        }+listOf(CruiseControl(500,"start",emptyList(),1400.0,450.0,"battle_start"),
            CruiseControl(501,"winrate",emptyList(),1400.0,250.0,"battle_winrate"))
        return CruiseFrame(12,gen,now,1600,720,controls,"battle",JSONObject().put("battle",b).put("displayEpoch",1)
            .put("capturedElapsed",now).put("width",1600).put("height",720))
    }

    private inner class Case(val guard:Boolean=false) {
        val slots=(1..6).map(::row).onEach { if(it.getInt("action") in 3..4)
            it.put("selectedDefense",true).put("equipped",true).put("picked",it.getInt("defense")) }
        val tail=slots.last().put("picked",0).put("equipped",guard)
        val b=JSONObject().put("active",true).put("supported",true).put("turnKnown",true)
            .put("controllerId",2947194).put("round",1).put("focused",false).put("tactics",true)
            .put("defenseComplete",true).put("selectedAll",false).put("endEnabled",true)
            .put("guardDrawing",false).put("slotCount",6).put("defenseSlots",JSONArray(slots))
        val links=JSONArray(slots.map { r->
            JSONObject().put("action",r.getInt("action")).put("identity",r.getInt("identity")).put("unit",r.getInt("unit")).apply {
                if(r.optBoolean("selectedDefense")||guard&&r===tail)
                    put("guard",true).put("skill",0).put("linkedDefense",r.getInt("defense"))
                else put("control",r.getInt("action")*10+1).put("skill",r.getJSONArray("hand").getJSONObject(0).getInt("skill"))
            }
        })
        val hand=JSONObject().put("scope","12/2947194/1").put("focused",false).put("links",links)
            .put("moves",JSONArray(slots.filter{it.optBoolean("selectedDefense")}.map { r->
                JSONObject().put("action",r.getInt("action")).put("identity",r.getInt("identity"))
                    .put("guard",true).put("linkedDefense",r.getInt("defense")).put("requireGuard",true) }))
            .put("at",2).put("verified",2).put("orders",0).put("partial",false).put("prepared",true)
        val s=JSONObject().put("status","running").put("battlePhase","selecting")
            .put("battleOptions",CruiseBattleOptions(smart=SmartPolicy(enabled=true)).json()).put("smartHand",hand)
        val wanted get()=if(guard)206 else 61
        fun tick(gen:Long,now:Long,modify:(CruiseFrame)->CruiseFrame={it})=
            SmartBattle.next(s,modify(frame(b,gen,now)),now)
        fun send() {
            assertEquals(wanted,tick(1058,1000).action?.control?.id)
            assertEquals(5,hand.getInt("linkAt"))
            assertEquals(guard,s.getJSONObject("smartInput").optBoolean("quick"))
        }
        fun request(gen:Long=1058,time:Long=1003)=JSONObject().put("id","tail-$gen").put("purpose",SmartBattle.PURPOSE)
            .put("control",s.getJSONObject("smartInput").getInt("control")).put("generation",gen).put("createdAt",time).put("pid",12)
            .put("battleController",2947194).put("battleRound",1)
            .put("smartInput",JSONObject(s.getJSONObject("smartInput").toString()))
        fun deliver(p:JSONObject=request(),r:JSONObject=JSONObject().put("id",p.getString("id"))
            .put("delivered",true).put("attempted",true).put("at",1100)) {
            s.put("pending",p)
            assertTrue(CruiseReceipts.settle(s,r))
            assertFalse(s.has("pending"))
        }
        fun complete() {
            tail.put("picked",wanted)
            if(guard)tail.put("selectedDefense",true)
            b.put("selectedAll",true)
        }
    }

    private fun rejectCovered(c:Case, gen:Long=1058, owner:Int=62, skill:Int=1060102, touched:Boolean=false) {
        val request=c.request(gen,1001)
        val evidence=JSONObject().put("generation",gen+1).put("kind","battle_smart")
            .put("displayEpoch",1).put("hittable",false).put("slotMatches",true)
            .put("hitSamples",14).put("targetRole","battle_smart_skill")
            .put("centreOwner","same_slot_other_card").put("lastReportedOwner","same_slot_other_card")
            .put("blockedControl",61).put("coverControl",owner).put("coverSkill",skill)
        val receipt=JSONObject().put("id",request.getString("id")).put("attempted",touched)
            .put("delivered",false).put("reason","occluded").put("occlusionEvidence",evidence)
        assertEquals(!touched, SmartBattle.rejected(c.s,request,receipt))
    }

    @Test fun twoConfirmedGuardsSurviveTheCoveredSixthCardInAnEightSlotChain() {
        val c=Case()
        val extra=listOf(row(7),row(8))
        for(row in extra) {
            val i=row.getInt("action")
            c.b.getJSONArray("defenseSlots").put(row)
            c.links.put(JSONObject().put("identity",row.getInt("identity")).put("action",i).put("unit",i)
                .put("skill",row.getJSONArray("hand").getJSONObject(0).getInt("skill")).put("control",i*10+1))
        }
        c.tail.put("picked",61);c.b.put("slotCount",8).put("selectedAll",true)
        OrdinaryLink.seed(c.hand,frame(c.b,1050,100),c.b,100)
        for(row in extra)row.put("picked",0)
        c.tail.put("picked",0);c.b.put("selectedAll",false)
        assertNull(c.tick(1057,750).action)
        assertEquals(61,c.tick(1058,1000).action?.control?.id)
        rejectCovered(c)
        assertNull(c.tick(1060,1700).action)
        assertEquals(62,c.tick(1061,1920).action?.control?.id)
        assertFalse(SmartBattle.canSubmit(c.s,c.b))
        assertEquals(1,c.hand.optInt("linkRetries"))
        assertTrue(c.slots[2].getBoolean("selectedDefense") && c.slots[3].getBoolean("selectedDefense"))
        val p=c.request(1061,1921)
        c.deliver(p,JSONObject().put("id",p.getString("id")).put("delivered",true).put("attempted",true).put("at",2000))
        c.tail.put("picked",62)
        assertNull(c.tick(1064,2570).action)
        assertEquals(71,c.tick(1066,2820).action?.control?.id)
    }

    @Test fun thirdTurnWithRepeatedUnitsAndThreeMissingLinksKeepsBothConfirmedGuards() {
        // Observed action order and hand tiers. Runtime IDs and geometry are synthetic.
        val c=Case()
        val ids=listOf(1,6,8,2,7,5,3,4)
        val units=listOf(1,1,1,2,2,5,3,4)
        val tiers=listOf(listOf(2),listOf(1),listOf(2,3),listOf(1,3),listOf(1,1),
            listOf(1,2),listOf(1,3),listOf(1,1))
        val slots=ids.mapIndexed { i,act ->
            val id=when(units[i]){ 1->10415;5->10614;else->10001+units[i]*100 }
            val cards=tiers[i].mapIndexed { k,tier->JSONObject().put("id",act*10+1+k)
                .put("skill",id*100+tier).put("tier",tier).put("power",4).put("scale",2).put("coins",2).put("color",1) }
            val picked=when(i){0,1->200+act;2,3,5->act*10+2;else->act*10+1}
            row(act).put("identity",id).put("unit",units[i]).put("picked",picked)
                .put("equipped",i<2).put("selectedDefense",i<2).put("hand",JSONArray(cards))
        }
        c.b.put("round",3).put("slotCount",8).put("defenseSlots",JSONArray(slots)).put("selectedAll",true)
        val links=JSONArray()
        for((i,r) in slots.withIndex()){
            val link=JSONObject().put("action",ids[i]).put("identity",r.getInt("identity")).put("unit",units[i])
            if(i<2)link.put("guard",true).put("linkedDefense",200+ids[i]).put("skill",0)
            else link.put("control",r.getInt("picked")).put("skill",
                SmartPlanner.rows(r.optJSONArray("hand")).single{it.optInt("id")==r.optInt("picked")}.getInt("skill"))
            links.put(link)
        }
        c.hand.put("scope","12/2947194/3").put("links",links)
            .put("moves",JSONArray(slots.take(2).map { r->JSONObject().put("action",r.getInt("action"))
                .put("identity",r.getInt("identity")).put("unit",1).put("guard",true)
                .put("requireGuard",true).put("linkedDefense",r.getInt("defense")) }))
        fun live(g:Long,now:Long)=frame(c.b,g,now).also{it.raw.put("displayEpoch",7)}
        fun choose(g:Long,now:Long)=SmartBattle.next(c.s,live(g,now),now).action?.control?.id
        OrdinaryLink.seed(c.hand,live(29363,100),c.b,100)
        c.b.put("selectedAll",false)
        slots.drop(5).forEach { it.put("picked",0) }
        assertNull(choose(29413,750))
        assertEquals(52,choose(29414,1000))
        val p=c.request(29414,1001).put("battleRound",3)
        val hit=JSONObject().put("kind","battle_smart").put("generation",29415).put("displayEpoch",7)
            .put("slotMatches",true).put("hitSamples",14).put("targetRole","battle_smart_skill").put("hittable",false)
            .put("centreOwner","same_slot_other_card").put("lastReportedOwner","same_slot_other_card")
            .put("blockedControl",52).put("coverControl",51).put("coverSkill",1061401)
        assertTrue(SmartBattle.rejected(c.s,p,JSONObject().put("id",p.getString("id"))
            .put("attempted",false).put("delivered",false).put("reason","occluded").put("occlusionEvidence",hit)))
        assertNull(choose(29417,1700))
        assertEquals(51,choose(29419,1950))
        assertTrue(slots.take(2).all{it.getBoolean("selectedDefense")})
        assertFalse(SmartBattle.canSubmit(c.s,c.b))
        fun ack(gen:Long,t:Long) {
            val command=c.request(gen,t).put("battleRound",3)
            c.deliver(command,JSONObject().put("id",command.getString("id"))
                .put("attempted",true).put("delivered",true).put("at",t+40))
            assertEquals(t+40,c.hand.getJSONObject("ordinaryLink").getLong("deliveredAt"))
        }
        // An observed selection alone is not a receipt. Keep the cursor there until
        // the game confirms the command for this exact controller and turn.
        slots[5].put("picked",51)
        assertFalse(OrdinaryLink.canAdvance(c.hand,live(29420,1960),c.b,1960))
        ack(29419,1961)
        assertNull(choose(29422,2670))
        assertEquals(31,choose(29424,2990))
        ack(29424,2991)
        slots[6].put("picked",31)
        assertNull(choose(29426,3540))
        assertEquals(41,choose(29428,3950))
        ack(29428,3951)
        slots[7].put("picked",41); c.b.put("selectedAll",true)
        assertTrue(SmartBattle.canSubmit(c.s,c.b))
    }

    @Test fun changedCoverControlOrExplicitOrderNeverBecomesAnAlternate() {
        for(test in listOf("otherSlot","changedSkill","ordered","touched","ego","guard")) {
            val c=Case()
            c.tail.put("picked",61);c.b.put("selectedAll",true)
            OrdinaryLink.seed(c.hand,frame(c.b,1050,100),c.b,100)
            c.tail.put("picked",0);c.b.put("selectedAll",false)
            c.tick(1057,750);c.tick(1058,1000)
            rejectCovered(c,owner=if(test=="otherSlot")52 else 62,
                skill=if(test=="changedSkill")1060103 else 1060102,touched=test=="touched")
            val link=c.links.getJSONObject(5)
            if(test=="ordered")link.put("ordered",true)
            if(test=="guard")link.put("guard",true)
            if(test=="ego")c.s.put("egoIntent",JSONObject())
            assertNull(test,OrdinaryLink.coveredFiller(c.s,c.hand,frame(c.b,1062,1940),c.b,c.tail,link))
        }
    }

    @Test fun manualRechainRequiresExplicitResumeStableMatchingHandAndUntouchedGuards() {
        for(change in listOf("none","touch","wrongRound","differentOwner","newCard","pending")) {
            val c=Case()
            c.tail.put("picked",61);c.b.put("selectedAll",true)
            OrdinaryLink.seed(c.hand,frame(c.b,1050,100),c.b,100)
            c.tail.put("picked",0);c.b.put("selectedAll",false)
            c.tick(1057,750);c.tick(1058,1000)
            rejectCovered(c)
            c.s.remove("smartInput")
            c.s.put("lastInput",JSONObject().put("pid",12).put("generation",1058).put("at",1100)
                .put("attempted",false).put("delivered",false).put("purpose","battle_smart").put("reason","occluded"))
            c.hand.put("skip",true)
            c.tail.put("picked",62);c.b.put("selectedAll",true)
            c.slots[2].put("selectedDefense",false).put("equipped",false).put("picked",31)
            fun seen(g:Long,t:Long,manual:Long)=frame(c.b,g,t).also { it.raw.put("lastUserInput",JSONObject().put("at",manual)) }
            val f=seen(1090,1999,1701)
            if(change=="wrongRound")c.b.put("round",2)
            if(change=="pending")c.s.put("pending",JSONObject())
            OrdinaryLink.armGuardReview(c.s,f,2000)
            if(change=="differentOwner")c.tail.put("identity",10114)
            if(change=="newCard")c.tail.put("picked",61)
            OrdinaryLink.reviewGuards(c.s,c.hand,seen(1091,2280,if(change=="touch")2090 else 1701),c.b,2280)
            assertEquals(change,change=="none",c.hand.optBoolean("guardReviewUsed"))
            if(change=="none") {
                assertFalse(c.hand.has("skip"))
                assertEquals(62,c.hand.getJSONArray("links").getJSONObject(5).getInt("control"))
                assertFalse(SmartBattle.canSubmit(c.s,c.b))
                assertTrue(c.slots[3].optBoolean("selectedDefense"))
                val next=SmartBattle.next(c.s,seen(1092,2550,1701),2550)
                assertEquals("missing guard must reopen its own portrait",103,next.action?.control?.id)
                assertEquals(62,c.tail.getInt("picked"))
                assertTrue(c.slots[3].getBoolean("selectedDefense"))
            }
        }
    }

    @Test fun twiceCoveredOrdinaryFillerUsesTheOtherCardOnlyAtTheSameUnorderedGap() {
        val c=Case()
        c.tail.put("picked",61);c.b.put("selectedAll",true)
        OrdinaryLink.seed(c.hand,frame(c.b,1050,100),c.b,100)
        c.tail.put("picked",0);c.b.put("selectedAll",false)
        assertNull(c.tick(1057,750).action)
        assertEquals(61,c.tick(1058,1000).action?.control?.id)
        fun reject(gen:Long,time:Long) {
            val p=c.request(gen,time)
            val evidence=JSONObject().put("generation",gen+1).put("kind","battle_smart")
                .put("displayEpoch",1).put("hittable",false).put("slotMatches",true)
                .put("hitSamples",10).put("targetRole","battle_smart_skill")
                .put("centreOwner","same_slot_other_card").put("lastReportedOwner","same_slot_other_card")
            assertTrue(SmartBattle.rejected(c.s,p,JSONObject().put("id",p.getString("id"))
                .put("attempted",false).put("delivered",false).put("reason","occluded")
                .put("occlusionEvidence",evidence)))
        }
        reject(1058,1001)
        assertNull(c.tick(1060,1700).action)
        assertEquals(61,c.tick(1061,1920).action?.control?.id)
        assertTrue(c.s.getJSONObject("smartInput").getBoolean("quick"))
        reject(1061,1921)
        assertNull(c.tick(1063,2550).action)
        assertEquals(62,c.tick(1064,2800).action?.control?.id)
        assertFalse(SmartBattle.canSubmit(c.s,c.b))
        c.tail.put("picked",62)
        c.b.put("selectedAll",true)
        assertTrue(SmartBattle.canSubmit(c.s,c.b))
    }

    @Test fun rejectedLastAttackReprovesTheMovingCardBeforeRetryingWithAShortTap() {
        val c=Case()
        c.tail.put("picked",61)
        val last=row(7).put("identity",10215)
        last.getJSONArray("hand").getJSONObject(0).put("skill",1021502)
        last.getJSONArray("hand").getJSONObject(1).put("skill",1021501)
        c.b.put("slotCount",7).put("selectedAll",true).getJSONArray("defenseSlots").put(last)
        c.links.put(JSONObject().put("identity",10215).put("action",7).put("unit",7)
            .put("skill",1021502).put("control",71))
        OrdinaryLink.seed(c.hand,frame(c.b,1500,100),c.b,100)
        last.put("picked",0)
        c.b.put("selectedAll",false)
        assertNull(c.tick(1517,680).action)
        assertEquals(71,c.tick(1518,910).action?.control?.id)
        val first=c.request(1518,920)
        assertTrue(SmartBattle.rejected(c.s,first,JSONObject().put("id",first.getString("id"))
            .put("attempted",false).put("delivered",false).put("reason","target_unlocated")))
        assertNull(c.tick(1520,1610).action)
        assertNull(c.tick(1520,1615).action)
        assertEquals(71,c.tick(1522,1950).action?.control?.id)
        val retry=c.s.getJSONObject("smartInput")
        assertTrue(retry.getBoolean("quick"))
        assertTrue(retry.has("ordinaryGap"))
        assertEquals(1021502,retry.getInt("skill"))
        assertEquals(1,c.hand.getInt("linkRetries"))
        c.deliver(c.request(1522,1960),JSONObject().put("id","tail-1522").put("delivered",true).put("at",2050))
        assertNull(c.tick(1524,3300).action)
        assertEquals(71,c.tick(1526,3620).action?.control?.id)
        assertFalse(c.s.getJSONObject("smartInput").getBoolean("quick"))
        c.deliver(c.request(1526,3630),JSONObject().put("id","tail-1526").put("delivered",true).put("at",3750))
        assertNull(c.tick(1528,5200).action)
        assertFalse(SmartBattle.canSubmit(c.s,c.b))
        last.put("picked",71)
        c.b.put("selectedAll",true)
        assertTrue(SmartBattle.canSubmit(c.s,c.b))
    }

    @Test fun sixSlotMixedChainReconcilesOnlyTheSameAttackAfterConfirmedDelivery() {
        val c=Case();c.send();c.deliver()
        assertFalse(SmartBattle.canSubmit(c.s,c.b))
        assertNull(c.tick(1059,2000).action)
        assertNull(c.tick(1060,2400).action)
        assertNull(c.tick(1060,2650).action) // same capture is not a second sample
        assertEquals(61,c.tick(1061,2700).action?.control?.id)
        assertEquals(2,c.hand.getInt("verified"))
        assertTrue(c.slots[2].getBoolean("selectedDefense"));assertTrue(c.slots[3].getBoolean("selectedDefense"))
        assertFalse(c.s.getJSONObject("smartInput").getBoolean("quick"))
        c.deliver(c.request(1061,2703),JSONObject().put("id","tail-1061").put("delivered",true).put("at",2800))
        assertNull(c.tick(1062,4100).action) // bounded to one delivered correction
        assertFalse(SmartBattle.canSubmit(c.s,c.b))
        c.complete()
        assertNull(c.tick(1063,4400).action)
        assertTrue(SmartBattle.canSubmit(c.s,c.b))
    }

    @Test fun equippedGuardTailUsesShortThenPacedTapWithoutChangingOtherGuards() {
        val c=Case(true);c.send();c.deliver()
        assertNull(c.tick(1060,2400).action)
        assertEquals(206,c.tick(1061,2700).action?.control?.id)
        assertFalse(c.s.getJSONObject("smartInput").getBoolean("quick"))
        assertFalse(SmartBattle.canSubmit(c.s,c.b))
        c.complete()
        assertNull(c.tick(1062,3000).action)
        assertTrue(SmartBattle.canSubmit(c.s,c.b))
    }

    @Test fun missingOrUncertainDeliveryNeverAuthorizesAnotherTap() {
        for(delivered in listOf<Boolean?>(null,false)) {
            val c=Case();c.send()
            if(delivered!=null)c.deliver(r=JSONObject().put("id","tail-1058").put("delivered",false)
                .put("attempted",true).put("at",1100))
            assertNull(c.tick(1060,2400).action);assertNull(c.tick(1061,2700).action)
            assertFalse(SmartBattle.canSubmit(c.s,c.b))
        }
    }

    @Test fun receiptMustBelongToThisExactRepairNotAnotherTouch() {
        val changes=listOf<(JSONObject)->Unit>(
            {it.put("control",62)}, {it.put("generation",1057)}, {it.put("createdAt",999)},
            {it.put("pid",13)}, {it.put("battleController",2947195)}, {it.put("battleRound",2)},
            {it.getJSONObject("smartInput").put("skill",999)},
            {it.getJSONObject("smartInput").put("identity",999)},
            {it.getJSONObject("smartInput").put("quick",true)})
        for(change in changes) {
            val c=Case();c.send();c.deliver(c.request().also(change))
            assertNull(c.tick(1060,2400).action);assertNull(c.tick(1061,2700).action)
            assertFalse(SmartBattle.canSubmit(c.s,c.b))
        }
    }

    @Test fun userInputOrBoardChangeInvalidatesRatherThanRepurposesTheRepair() {
        val changes=listOf<(Case)->Unit>(
            {it.tail.put("equipped",true)}, // do not invent a guard intent
            {it.tail.put("identity",999)},
            {it.tail.getJSONArray("hand").getJSONObject(0).put("skill",999)},
            {it.slots[2].put("selectedDefense",false).put("picked",31)},
            {it.slots[0].put("picked",12)})
        for(change in changes) {
            val c=Case();c.send();c.deliver();change(c)
            assertNull(c.tick(1060,2400).action);assertNull(c.tick(1061,2700).action)
        }
        val manual=Case();manual.send();manual.deliver()
        fun touch(f:CruiseFrame)=f.also { it.raw.put("lastUserInput",JSONObject().put("at",1050)) }
        assertNull(manual.tick(1060,2400,::touch).action)
        assertNull(manual.tick(1061,2700,::touch).action)
    }

    @Test fun changedGuardControlOrLostGuardProvenanceCannotBeGuessed() {
        for(change in listOf<(Case)->Unit>({it.tail.put("defense",306)},
            {it.links.getJSONObject(5).remove("linkedDefense")})) {
            val c=Case(true);c.send();c.deliver();change(c)
            assertNull(c.tick(1060,2400).action);assertNull(c.tick(1061,2700).action)
        }
    }

    @Test fun repairedSlotOrUnrelatedGenerationNeverGetsToggledAgain() {
        val selected=Case(true);selected.send();selected.deliver();selected.complete()
        assertNull(selected.tick(1060,2400).action)
        assertNull(selected.tick(1061,2700).action)
        for(change in listOf<(CruiseFrame)->CruiseFrame>(
            {it.copy(pid=13)}, {it.also { f->f.raw.put("displayEpoch",2) }},
            {it.copy(width=1400)}, {it.also { f->f.raw.getJSONObject("battle").put("round",2) }})) {
            val c=Case();c.send();c.deliver()
            assertNull(c.tick(1060,2400,change).action);assertNull(c.tick(1061,2700,change).action)
        }
    }

    @Test fun freshCompleteStableControlsAreRequiredAndUnreadableFramesCannotWaitForever() {
        val c=Case(true);c.send();c.deliver()
        fun move(f:CruiseFrame)=f.copy(controls=f.controls.map { if(it.id==206)it.copy(x=1100.0) else it })
        assertNull(c.tick(1060,2400).action)
        assertNull(c.tick(1061,2700,::move).action)
        assertNull(c.tick(1062,2800,::move).action)
        assertEquals(206,c.tick(1063,3000,::move).action?.control?.id)
        for(change in listOf<(CruiseFrame)->CruiseFrame>(
            {it.copy(generation=1058)}, {it.also { f->f.raw.put("capturedElapsed",1000) }},
            {it.also { f->f.raw.put("touchActive",true) }},
            {it.also { f->f.raw.put("truncated",true) }},
            {it.copy(controls=it.controls.filterNot{control->control.id==61})})) {
            val stale=Case();stale.send();stale.deliver()
            assertNull(stale.tick(1060,2400,change).action)
            assertNull(stale.tick(1061,2700,change).action)
            assertFalse(stale.tick(1062,6500,change).handled)
        }
    }

    @Test fun rejectedCorrectionCannotEnterAlternateCardOrFreshRetryBudget() {
        val c=Case();c.links.getJSONObject(5).put("alternate",62).put("alternateSkill",c.tail.getJSONArray("hand").getJSONObject(1).getInt("skill"))
        c.send();c.deliver()
        assertNull(c.tick(1060,2400).action)
        assertEquals(61,c.tick(1061,2700).action?.control?.id)
        assertTrue(c.s.getJSONObject("smartInput").has("ordinaryCorrection"))
        val p=c.request(1061,2703)
        val r=JSONObject().put("id",p.getString("id")).put("attempted",false).put("delivered",false).put("reason","occluded")
        assertTrue(SmartBattle.rejected(c.s,p,r));assertTrue(SmartBattle.rejected(c.s,p,r))
        assertFalse(c.hand.has("retryLink"));assertFalse(c.hand.has("tryAlternate"))
        assertNull(c.tick(1062,4100).action);assertNull(c.tick(1063,6000).action)
        assertFalse(c.hand.optBoolean("usedAlternate"));assertFalse(SmartBattle.canSubmit(c.s,c.b))
    }

    @Test fun exhaustedOptionalTailNeverFallsThroughToReselectTheWholeBoard() {
        val c=Case()
        c.hand.put("moves",JSONArray().put(JSONObject().put("action",1).put("identity",10101)
            .put("guard",false).put("control",11).put("skill",1010101))).put("at",1)
        for(i in 2..3) {
            c.slots[i].put("selectedDefense",false).put("equipped",false).put("picked",(i+1)*10+1)
            c.links.getJSONObject(i).remove("guard");c.links.getJSONObject(i).remove("linkedDefense")
        }
        c.send();c.deliver()
        assertNull(c.tick(1060,2400).action)
        assertEquals(61,c.tick(1061,2700).action?.control?.id)
        val p=c.request(1061,2703)
        assertTrue(SmartBattle.rejected(c.s,p,JSONObject().put("id",p.getString("id"))
            .put("attempted",false).put("delivered",false).put("reason","occluded")))
        assertNull(c.tick(1062,4100).action)
        assertFalse(c.hand.optBoolean("repaired"))
    }

    @Test fun privateDisplayRequiresDistinctPostDeliveryRendersNotOnlyNewCaptureNumbers() {
        val c=Case(true)
        var draws=10L
        var rendered=900L
        fun privateFrame(f:CruiseFrame)=f.also { it.raw.put("privateDisplay",true)
            .put("displayFrames",draws).put("displayLastFrameElapsed",rendered) }
        assertEquals(206,c.tick(1058,1000,::privateFrame).action?.control?.id);c.deliver()
        assertNull(c.tick(1060,2400,::privateFrame).action)
        draws=11;rendered=2450
        assertNull(c.tick(1061,2500,::privateFrame).action)
        assertNull(c.tick(1062,2800,::privateFrame).action)
        draws=12;rendered=2850
        assertEquals(206,c.tick(1063,2900,::privateFrame).action?.control?.id)
    }

    @Test fun guardSelectedBeforeTheFirstPlannedMoveKeepsItsOwnProvenance() {
        val first=row(1).put("selectedDefense",true).put("equipped",true).put("picked",201)
        val second=row(2)
        val b=JSONObject().put("active",true).put("supported",true).put("turnKnown",true)
            .put("controllerId",54).put("round",1).put("focused",false).put("tactics",true)
            .put("defenseComplete",true).put("selectedAll",true).put("slotCount",2)
            .put("defenseSlots",JSONArray().put(first).put(second))
        val policy=SmartPolicy(enabled=true,rules=listOf(SmartRule(identity=second.getInt("identity"),move=SmartMove.Second)))
        val s=JSONObject().put("battlePhase","selecting").put("battleOptions",CruiseBattleOptions(smart=policy).json())
        assertEquals(22,SmartBattle.next(s,frame(b,1,1000),1000).action?.control?.id)
        val hand=s.getJSONObject("smartHand")
        assertEquals(1,hand.getJSONArray("moves").length())
        assertEquals(201,hand.getJSONArray("links").getJSONObject(0).getInt("linkedDefense"))
        second.put("picked",22);first.put("selectedDefense",false).put("picked",0);b.put("selectedAll",false)
        assertNull(SmartBattle.next(s,frame(b,2,2000),2000).action)
        assertEquals(201,SmartBattle.next(s,frame(b,3,2080),2080).action?.control?.id)
        assertEquals(0,s.getJSONObject("smartInput").getInt("skill"))
    }

    @Test fun deliveredGapCanRelocateTheSameSkillButNotACopyOrSubstitute() {
        for(kind in listOf("same","duplicate","different")) {
            val c=Case();c.send();c.deliver()
            val hand=c.tail.getJSONArray("hand")
            val card=hand.getJSONObject(0)
            val original=card.getInt("skill")
            card.put("id",661)
            if(kind=="duplicate")hand.getJSONObject(1).put("skill",original)
            if(kind=="different")card.put("skill",original+4)
            assertNull(kind,c.tick(1060,2400).action)
            val send=c.tick(1061,2700).action
            assertEquals(kind,if(kind=="same")661 else null,send?.control?.id)
            if(send!=null) {
                val input=c.s.getJSONObject("smartInput")
                assertEquals(original,input.getInt("skill"))
                assertTrue(input.getJSONObject("ordinaryCorrection").getBoolean("rebound"))
                assertEquals(1000,input.getJSONObject("ordinaryCorrection").getLong("after"))
            }
        }
    }

    @Test fun anEarlierUntouchedGapCanRecoverAfterALaterRepairOnlyWhenThatRepairTook() {
        for(laterTook in listOf(true,false)) {
            val c=Case();c.tail.put("picked",61);c.b.put("selectedAll",true)
            OrdinaryLink.seed(c.hand,frame(c.b,1057,900),c.b,900)
            c.tail.put("picked",0);c.b.put("selectedAll",false)
            assertNull(c.tick(1058,1000).action)
            assertEquals(c.wanted,c.tick(1059,1080).action?.control?.id)
            assertTrue(c.s.getJSONObject("smartInput").getBoolean("quick"))
            c.deliver(c.request(1059,1083))
            if(laterTook)c.tail.put("picked",61)
            val earlier=c.slots[1].put("picked",0)
            earlier.getJSONArray("hand").getJSONObject(0).put("id",221)
            assertNull(c.tick(1060,2400).action)
            assertEquals(if(laterTook)221 else null,c.tick(1061,2700).action?.control?.id)
            if(laterTook) {
                val input=c.s.getJSONObject("smartInput")
                assertEquals(2,input.getInt("action"))
                assertEquals(900,input.getJSONObject("ordinaryRelocation").getLong("after"))
                earlier.put("picked",221);c.b.put("selectedAll",true)
                assertTrue(SmartBattle.canSubmit(c.s,c.b));assertTrue(c.slots[2].getBoolean("selectedDefense"))
                c.tail.put("picked",62)
                assertFalse("A later repair cannot conceal a changed earlier repair",SmartBattle.canSubmit(c.s,c.b))
            }
        }
    }

    @Test fun anotherSelectedCardChangingAfterRepairBlocksStartEvenWithTheEndButtonLit() {
        val c=Case();c.send();c.deliver();c.complete()
        assertTrue(SmartBattle.canSubmit(c.s,c.b))
        c.slots[0].put("picked",12)
        assertFalse(SmartBattle.canSubmit(c.s,c.b))
        assertNull(CruiseBattle.next(c.s,frame(c.b,1062,3300),3300))
    }

    @Test fun networkOverlayDoesNotAgeTheRepairOrJoinSamplesAcrossAnInterveningFrame() {
        val c=Case();c.send();c.deliver()
        assertNull(c.tick(1060,2400).action)
        CruiseWaitClock.observe(c.s,true,2500)
        CruiseWaitClock.observe(c.s,false,10200)
        assertNull(c.tick(1061,10300).action)
        assertEquals(61,c.tick(1062,10600).action?.control?.id)
        val unreadable=Case();unreadable.send();unreadable.deliver()
        assertNull(unreadable.tick(1060,2400).action)
        unreadable.b.put("defenseComplete",false)
        assertNull(unreadable.tick(1061,2500).action)
        unreadable.b.put("defenseComplete",true)
        assertNull(unreadable.tick(1062,2700).action)
        assertEquals(61,unreadable.tick(1063,3000).action?.control?.id)
    }

    @Test fun aMovingReboundControlNeverHangsOrRestartsTheGameSelection() {
        val c=Case();c.tail.put("picked",61);c.b.put("selectedAll",true)
        OrdinaryLink.seed(c.hand,frame(c.b,1057,900),c.b,900)
        c.tail.put("picked",0);c.b.put("selectedAll",false)
        c.tail.getJSONArray("hand").getJSONObject(0).put("id",661)
        for((i,now) in listOf(1000L,2300L,3700L,5200L,5800L).withIndex()) {
            assertNull(c.tick(1058L+i,now){f->f.copy(controls=f.controls.map{
                if(it.id==661)it.copy(x=1000.0+10*i) else it})}.action)
            if(i<4)assertEquals("running",c.s.getString("status"))
        }
        assertEquals("paused",c.s.getString("status"))
        assertFalse(c.hand.optBoolean("repaired"));assertFalse(c.hand.has("linkAt"))
        assertTrue(c.slots[2].optBoolean("selectedDefense"))
    }

    @Test fun finalApprovalRequiresAllSlotsAndOnlyRecognizesTheCommittedSameActionEgo() {
        val c=Case();c.send();c.deliver();c.complete()
        val row=c.slots[0].put("picked",871)
        val options=CruiseBattleOptions(smart=SmartPolicy(enabled=true),egoRules=listOf(CruiseEgoRule(identity=10101,ego=20101)))
        c.s.put("battleOptions",options.json()).put("egoLedger",JSONObject().put("scope","0:0:12:2947194")
            .put("round",1).put("done",JSONObject().put("0","selected")))
        val chain=JSONObject().put("action",1).put("unit",1).put("selectedSkill",2010101).put("selectedControl",871)
        val ego=JSONObject().put("encounterKnown",true).put("focused",false).put("open",false)
            .put("slots",JSONArray().put(JSONObject().put("action",1).put("identity",row.getInt("identity"))
                .put("selected",20101).put("selectedSkill",2010101).put("mode","Awakening")))
            .put("chain",JSONArray().put(chain))
        c.b.put("ego",ego)
        assertTrue(SmartBattle.canSubmit(c.s,c.b))
        c.b.put("defenseComplete",false)
        assertFalse(SmartBattle.canSubmit(c.s,c.b))
        c.b.put("defenseComplete",true);chain.put("unit",2)
        assertFalse(SmartBattle.canSubmit(c.s,c.b))
        chain.put("unit",1);c.s.getJSONObject("egoLedger").put("round",2)
        assertFalse(SmartBattle.canSubmit(c.s,c.b))
    }


    private inner class SpiderSecondTurn {
        // Model the recorded R2: eight actual slots, two confirmed guards on
        // one unit, then action 5 restoring skill 1061403 before the remaining tail.
        val slots=listOf(1,2,5,4,6,8,7,3).map(::row)
        val candidate=slots[2]
        val selectedView=19398820
        val knownSkill=1061403
        val knownTarget=10
        val framesStart=5165L
        val b=JSONObject().put("active",true).put("supported",true).put("turnKnown",true)
            .put("controllerId",19399628).put("round",2).put("focused",false).put("tactics",true)
            .put("defenseComplete",true).put("selectedAll",false).put("endEnabled",true).put("barRead",7)
            .put("guardDrawing",false).put("slotCount",8).put("defenseSlots",JSONArray(slots))
        val hand:JSONObject
        val s=JSONObject().put("status","running").put("battlePhase","selecting")
            .put("battleOptions",CruiseBattleOptions(smart=SmartPolicy(enabled=true)).json())
        private var gen=framesStart
        private var now=5000L
        init {
            slots.take(2).forEach{g->g.put("unit",1).put("identity",10415)
                .put("picked",g.optInt("defense")).put("equipped",true).put("selectedDefense",true)}
            slots.drop(2).forEach{it.put("picked",0)}
            candidate.put("identity",10614).getJSONArray("hand").getJSONObject(0).put("skill",knownSkill)
            val links=JSONArray(slots.map{r->JSONObject().put("action",r.optInt("action"))
                .put("unit",r.optInt("unit")).put("identity",r.optInt("identity")).apply {
                    if(r.optBoolean("selectedDefense")) put("guard",true).put("skill",0).put("linkedDefense",r.optInt("defense"))
                    else put("control",r.getJSONArray("hand").getJSONObject(0).optInt("id"))
                        .put("skill",r.getJSONArray("hand").getJSONObject(0).optInt("skill"))
                    if(r===candidate)put("original",knownTarget)
                }})
            val committedGuards=JSONArray(slots.take(2).map{r->JSONObject().put("action",r.optInt("action"))
                .put("identity",10415).put("guard",true).put("linkedDefense",r.optInt("defense"))})
            hand=JSONObject().put("scope","12/19399628/2").put("focused",false).put("links",links)
                .put("moves",committedGuards).put("at",2).put("verified",2).put("orders",0)
                .put("partial",false).put("prepared",true)
            s.put("smartHand",hand)
        }
        fun tick(ms:Long=300L):CruiseBattle.Action? {
            gen++;now+=ms
            return CruiseBattle.next(s,frame(b,gen,now),now)
        }
        fun deliver(a:CruiseBattle.Action) {
            val pending=JSONObject().put("id","spider-"+gen).put("purpose",a.purpose).put("pid",12)
                .put("battleController",19399628).put("battleRound",2).put("control",a.control.id)
                .put("generation",gen).put("displayEpoch",1).put("createdAt",now+1)
            s.optJSONObject("smartInput")?.let{pending.put("smartInput",JSONObject(it.toString()))}
            s.put("pending",pending)
            val receipt=JSONObject().put("id",pending.getString("id")).put("delivered",true).put("attempted",true).put("at",now+50)
            assertTrue(CruiseReceipts.settle(s,receipt))
        }
        fun sendCandidate() {
            val touch=tick() ?:error("expected candidate")
            assertEquals(SmartBattle.PURPOSE,touch.purpose);assertEquals(51,touch.control.id)
            deliver(touch)
        }
        fun targetOnly() {candidate.put("targetAction",knownTarget)}
    }

    @Test fun spiderEighthActionWaitsForExactLinkedSkillThenAdvancesWithoutReplayingThirdSlot() {
        val c=SpiderSecondTurn()
        c.sendCandidate()
        c.targetOnly()
        assertNull(c.tick(1300))
        assertEquals("targetOnly",c.hand.getJSONObject("ordinaryLink").getString("readback"))
        assertNull(c.tick(320))
        assertEquals(0,c.hand.getJSONObject("ordinaryLink").getInt("corrections"))
        // Current live game action and its selected view prove THIS ordinary skill.
        // The view id is deliberately not present in either exposed card position.
        c.candidate.put("picked",c.selectedView).put("linkedOrdinarySkill",c.knownSkill)
        for(row in c.slots.drop(3)) {
            val a=c.tick()?:error("missing next action")
            val want=row.getJSONArray("hand").getJSONObject(0).getInt("id")
            assertEquals(SmartBattle.PURPOSE,a.purpose);assertEquals(want,a.control.id)
            c.deliver(a)
            row.put("picked",want)
        }
        c.b.put("selectedAll",true)
        val start=c.tick()?:error("verified complete hand did not start")
        assertEquals("start",start.purpose)
        c.deliver(start)
        assertEquals("await_transition",c.s.getString("battlePhase"))
        c.b.put("round",3)
        assertNull(c.tick())
        assertEquals("ready",c.s.getString("battlePhase"))
        assertFalse(c.s.has("smartHand"))
        assertEquals(c.selectedView,c.candidate.getInt("picked"))
    }

    @Test fun targetOnlyOrMismatchedSkillNeverAuthorizesRetryOrStart() {
        for(outcome in listOf("targetOnly","wrongSkill","targetReverts")) {
            val c=SpiderSecondTurn()
            c.sendCandidate()
            c.targetOnly()
            assertNull(c.tick(1300))
            if(outcome=="wrongSkill")c.candidate.put("picked",c.selectedView).put("linkedOrdinarySkill",1061402)
            if(outcome=="targetReverts")c.candidate.put("targetAction",0)
            repeat(5){assertNull(c.tick(840))}
            assertEquals(0,c.hand.getJSONObject("ordinaryLink").getInt("corrections"))
            assertFalse(SmartBattle.canSubmit(c.s,c.b))
            assertTrue(c.hand.getJSONObject("ordinaryLink").optBoolean("blocked"))
            assertEquals(if(outcome=="wrongSkill")"boardChanged" else "targetOnlyTimedOut",
                c.hand.getJSONObject("ordinaryLink").getString("blockReason"))
            assertEquals(0,c.s.optInt("turns"))
        }
    }


    // A stable complete chain can contain the *other* attack in the last gap.
    // Reproduce this with both a middle gap and a final one, preserving two guards.
    private fun wrongGap(full:Boolean=true):Case {
        val c=Case()
        c.b.put("selectedAll",true);c.tail.put("picked",61)
        val slot=if(full)5 else 4
        c.links.getJSONObject(slot).put("original",9)
        OrdinaryLink.seed(c.hand,frame(c.b,1057,900),c.b,900)
        c.b.put("selectedAll",false)
        c.tail.put("picked",0)
        c.slots[slot].put("picked",0)
        assertNull(c.tick(1058,1000).action)
        assertEquals(slot*10+11,c.tick(1059,1100).action?.control?.id)
        c.deliver(c.request(1059,1100),JSONObject().put("id","tail-1059").put("delivered",true).put("at",1110))
        c.slots[slot].put("picked",slot*10+12).put("targetAction",9)
        c.b.put("selectedAll",full)
        return c
    }

    @Test fun wrongAttackAfterGapRequiresTwoFreshReadsAndOnlyReplacesThatSlot() {
        for(full in listOf(true,false)) {
            val c=wrongGap(full)
            val slot=if(full)5 else 4
            val id=slot*10+11
            assertFalse(SmartBattle.canSubmit(c.s,c.b))
            assertNull(c.tick(1060,1300).action)
            assertNull(c.tick(1060,1530).action)
            assertEquals(id,c.tick(1061,1600).action?.control?.id)
            val input=c.s.getJSONObject("smartInput")
            assertEquals(id+1,input.getInt("picked"))
            assertFalse(input.getBoolean("quick"))
            val request=JSONObject(c.request(1061,1601).toString())
            val raw=frame(c.b,1061,1600).raw.put("generation",1061)
            val hit=JSONObject().put("role","battle_smart_skill").put("id",id)
            val json=JSONObject::class.java
            val validator=com.lody.virtual.client.automation.LimbusSmartInput::class.java
                .getDeclaredMethod("matches",json,json,json,json).apply { isAccessible=true }
            fun matches()=validator.invoke(null,c.s,raw,request,hit) as Boolean
            assertTrue(matches())
            raw.put("lastUserInput",JSONObject().put("at",920));assertFalse(matches());raw.remove("lastUserInput")
            c.slots[2].put("selectedDefense",false);assertFalse(matches());c.slots[2].put("selectedDefense",true)
            c.slots[slot].put("targetAction",12);assertFalse(matches());c.slots[slot].put("targetAction",9)
            c.slots[slot].put("picked",id);assertFalse(matches());c.slots[slot].put("picked",id+1)
            raw.put("capturedElapsed",4400);assertFalse(matches());raw.put("capturedElapsed",1650)
            assertTrue(matches())
            c.deliver(request,JSONObject().put("id",request.getString("id")).put("delivered",true).put("at",1690))
            c.slots[slot].put("picked",id)
            assertNull(c.tick(1062,1900).action)
            assertEquals(full,SmartBattle.canSubmit(c.s,c.b))
            if(!full)assertEquals(61,c.tick(1063,2200).action?.control?.id)
        }
    }

    @Test fun foldedPairStartsOnTheRealSelectionAndTracksOnlyItsOwnOtherCard() {
        val c=wrongGap()
        fun tick(g:Long,t:Long)=c.tick(g,t){ f->f.copy(controls=f.controls.map{if(it.id==62)it.copy(y=340.0)else it}) }
        assertNull(tick(1060,1300).action)
        assertEquals(62,tick(1061,1650).action?.control?.id)
        val request=JSONObject(c.request(1061,1651).toString())
        val input=request.getJSONObject("smartInput")
        assertEquals(61,input.getInt("swapTo"))
        fun point(id:Int,y:Int)=JSONObject().put("id",id).put("x",1070).put("y",y).put("role","battle_smart_skill")
            .put("located",true).put("enabled",true).put("centered",true)
        val start=point(62,340)
        val end=point(61,300)
        val raw=frame(c.b,1061,1650).raw.put("generation",1061).put("controls",JSONArray(listOf(start,end)))
        val json=JSONObject::class.java
        val cls=com.lody.virtual.client.automation.LimbusSmartInput::class.java
        val validator=cls.getDeclaredMethod("matches",json,json,json,json).apply{isAccessible=true}
        fun valid()=validator.invoke(null,c.s,raw,request,start) as Boolean
        assertTrue(valid())
        val slide=cls.getDeclaredMethod("swapEnd",json,json).apply{isAccessible=true}
        val xy=slide.invoke(null,raw,input) as FloatArray
        assertEquals(1070f,xy[0],0.01f)
        assertEquals(220f,xy[1],0.01f)
        end.put("x",720)
        assertFalse(valid())
        end.put("x",1070).put("enabled",false)
        assertFalse(valid())
        end.put("enabled",true)
        input.put("swapTo",31)
        assertFalse(valid())
        input.put("swapTo",61)
        c.complete()
        assertFalse(valid())
    }

    @Test fun wrongAttackDoesNotAuthorizeChangingAnotherSlotOrIgnoringManualInput() {
        for(reason in listOf("other","identity","target","manual","uncertain","recycled")) {
            val c=wrongGap()
            when(reason) {
                "other"->c.slots[0].put("picked",12)
                "identity"->c.tail.put("unit",11)
                "target"->c.tail.put("targetAction",99)
                "uncertain"->c.hand.getJSONObject("ordinaryLink").remove("deliveredAt")
                "recycled"->c.tail.getJSONArray("hand").getJSONObject(0).put("skill",9999)
            }
            repeat(8){i->
                assertNull(reason,c.tick(1060L+i,1300L+800*i){f->
                    if(reason=="manual")f.raw.put("lastUserInput",JSONObject().put("at",1002))
                    f
                }.action)
            }
            assertFalse(SmartBattle.canSubmit(c.s,c.b))
        }
    }

    @Test fun noToggleIfTheDesiredSkillArrivesLateAndNoLoopWhenCorrectionFails() {
        val late=wrongGap()
        assertNull(late.tick(1060,1300).action)
        late.complete()
        assertNull(late.tick(1061,1700).action)
        assertTrue(SmartBattle.canSubmit(late.s,late.b))
        val c=wrongGap()
        assertNull(c.tick(1060,1300).action)
        assertEquals(61,c.tick(1061,1700).action?.control?.id)
        c.deliver(c.request(1061,1701),JSONObject().put("id","tail-1061").put("delivered",true).put("at",1720))
        repeat(8){assertNull(c.tick(1062L+it,1800L+it*800).action)}
        assertEquals("paused",c.s.getString("status"))
        assertTrue(c.s.getString("label").contains("第6槽"))
        assertFalse(SmartBattle.canSubmit(c.s,c.b))
    }

    private fun mixedGap():Case {
        val c=Case(true)
        c.tail.put("picked",61)
        c.b.put("selectedAll",true)
        OrdinaryLink.seed(c.hand,frame(c.b,1057,900),c.b,900)
        c.b.put("selectedAll",false)
        c.tail.put("picked",0)
        c.slots[4].put("picked",0)
        val moves=c.hand.getJSONArray("moves")
        val links=c.hand.getJSONArray("links")
        for(i in 4..5)moves.put(JSONObject(links.getJSONObject(i).toString())
            .put("source","Test").put("original",i+20))
        return c
    }

    @Test fun mixedChainWaitsForMovingAttackAndShortTapsOnlyFirstHole() {
        val c=mixedGap()
        fun tick(gen:Long,ms:Long,y:Double)=c.tick(gen,ms){f->f.copy(controls=f.controls.map {
            if(it.id==51)it.copy(y=y) else it
        })}
        assertNull(tick(1058,1000,326.0).action)
        assertNull(tick(1059,1080,301.0).action)
        assertNull(tick(1059,1080,301.0).action)
        assertEquals(51,tick(1060,1160,300.0).action?.control?.id)
        assertTrue(c.s.getJSONObject("smartInput").getBoolean("quick"))
        c.deliver(c.request(1060,1160),JSONObject().put("id","tail-1060").put("delivered",true).put("at",1175))
        // Unity can recycle the same bottom view as a defense card.
        c.slots[4].put("equipped",true).put("defense",51).getJSONArray("hand").remove(0)
        repeat(7){assertNull(c.tick(1061L+it,1400L+it*900).action)}
        assertFalse(SmartBattle.canSubmit(c.s,c.b))
        assertEquals("paused",c.s.optString("status"))
    }

    @Test fun recycledAttackCanCloseOnlyItsOwnEmptyDefenseAndRecoverItsOriginalCardOnce() {
        val c=mixedGap()
        val slot=c.slots[4].put("defense",0)
        assertNull(c.tick(1058,1000).action)
        assertEquals(51,c.tick(1059,1080).action?.control?.id)
        c.deliver(c.request(1059,1083))
        val deck=slot.getJSONArray("hand")
        val card=deck.remove(0)
        slot.put("equipped",true).put("defense",51)
        assertNull(c.tick(1060,1360).action)
        assertEquals(105,c.tick(1061,1460).action?.control?.id)
        val input=c.s.getJSONObject("smartInput")
        assertEquals("restoreAttack",input.getString("stage"))
        assertEquals(51,input.getInt("restoreCard"))
        assertFalse(input.getBoolean("quick"))
        c.deliver(c.request(1061,1462),JSONObject().put("id","tail-1061").put("delivered",true).put("at",1520))
        assertNull(c.tick(1062,1600).action)
        slot.put("equipped",false).put("defense",0)
        deck.put(card)
        assertNull(c.tick(1063,1750).action)
        assertEquals(51,c.tick(1064,1840).action?.control?.id)
        c.deliver(c.request(1064,1842),JSONObject().put("id","tail-1064").put("delivered",true).put("at",1900))
        slot.put("equipped",true).put("defense",51)
        deck.remove(1)
        repeat(6){assertNull(c.tick(1065L+it,2150L+it*800).action)}
        assertEquals("paused",c.s.optString("status"))
        assertFalse(SmartBattle.canSubmit(c.s,c.b))
    }

    @Test fun guestRechecksStableGapAfterJsonRoundTripAndRejectsRecycledSlot() {
        val c=mixedGap()
        assertNull(c.tick(1058,1000).action)
        assertEquals(51,c.tick(1059,1080).action?.control?.id)
        val input=JSONObject(c.request(1059,1081).toString())
        val raw=frame(c.b,1059,1080).raw.put("generation",1059L)
        val hit=JSONObject().put("role","battle_smart_skill").put("id",51).put("x",900.0).put("y",300.0)
        val json=JSONObject::class.java
        val validator=com.lody.virtual.client.automation.LimbusSmartInput::class.java
            .getDeclaredMethod("matches",json,json,json,json).apply { isAccessible=true }
        fun matches()=validator.invoke(null,c.s,raw,input,hit) as Boolean
        assertTrue(matches())
        hit.put("y",318.0)
        assertFalse(matches())
        hit.put("y",300.0).put("role","battle_defense_skill")
        assertFalse(matches())
        hit.put("role","battle_smart_skill")
        raw.put("lastUserInput",JSONObject().put("at",1050))
        assertFalse(matches())
        raw.remove("lastUserInput")
        raw.put("capturedElapsed",2900)
        assertFalse(matches())
        raw.put("capturedElapsed",1100)
        assertTrue(matches())
        c.slots[1].put("picked",0)
        assertFalse(matches())
    }

    @Test fun mixedChainDoesNotJumpOverAnEarlierBrokenSlot() {
        val c=mixedGap()
        c.slots[1].put("picked",0)
        repeat(8){assertNull(c.tick(1058L+it,1000L+it*780).action)}
        assertEquals("paused",c.s.optString("status"))
        assertFalse(SmartBattle.canSubmit(c.s,c.b))
    }
}
