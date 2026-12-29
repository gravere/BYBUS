package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Normalized historical receipt/ledger shapes; all game models and controls are synthetic. */
class ShopEnhancementReadbackTest {
    private val evidence=JSONObject(requireNotNull(javaClass.getResourceAsStream("/feedback/shop-enhancement-journal.json"))
        .bufferedReader().use{it.readText()})
    private val rule=MirrorStrategy(shop=CruiseShopOptions(enhance=true,targetLevel=2,maxEnhancements=2))
    private val pid=7
    private val issued=10_000L
    private val sendGeneration=10L
    private val key="lastShopEnhancementReadback"
    private fun case(label:String)=evidence.getJSONArray("cases").let{a->
        (0 until a.length()).map(a::getJSONObject).single{it.getString("label")==label}
    }
    private fun gift(c:JSONObject)=c.getInt("gift")
    private fun before(c:JSONObject)=c.getInt("openingBalanceSynthetic")
    private fun after(c:JSONObject)=before(c)-c.getInt("quotedDebit")
    private fun target(c:JSONObject)=c.getInt("targetLevel")
    private fun overlay()=JSONObject().put("type",CruiseShopServices.UPGRADE)
    private fun owned(gift:Int,level:Int)=JSONObject().put("gift",gift).put("upgrade",level)
    private fun slot(gift:Int,level:Int)=owned(gift,level).put("type",CruiseShopServices.UPGRADE_SLOT)
    private fun shop(cost:Int,vararg inventory:JSONObject)=JSONObject().put("type","Dungeon.Shop.MirrorDungeonShopUIController")
        .put("cost",cost).apply{if(inventory.isNotEmpty())put("inventory",JSONArray(inventory.toList()))}
    private fun quote(c:JSONObject,gift:Int=gift(c))=JSONObject().put("type",CruiseShopServices.UPGRADE_CONFIRM)
        .put("gift",gift).put("upgrade",c.getInt("quoteLevel")).put("target",target(c)).put("instance",44)
        .put("beforeCost",before(c)).put("afterCost",after(c)).put("confirm",3)
    private fun frame(at:Long,gen:Long,vararg models:JSONObject)=CruiseFrame(pid,gen,at,1200,800,
        listOf(CruiseControl(3,"Synthetic/Confirm",emptyList(),500.0,400.0)),"shop",
        JSONObject().put("pid",pid).put("generation",gen).put("receivedElapsed",at).put("capturedElapsed",at)
            .put("focused",true).put("models",JSONArray(models.toList())))
    private fun state(c:JSONObject)=JSONObject().put("id","synthetic-shop").put("status","running")
        .put("checkpoint",JSONObject().put("pid",pid))
        .put("lastInput",JSONObject().put("pid",pid).put("at",issued+1).put("generation",sendGeneration)
            .put("purpose","plan_shop_service").put("attempted",true).put("delivered",true).put("reason","delivered"))
        .put("shopProgress",JSONObject().put("spent",200).put("enhanced",if(c.getString("label")=="late-observed")1 else 0))
        .put("shopTransaction",JSONObject().put("kind","enhance").put("phase","sent").put("gift",gift(c))
            .put("at",issued).put("generation",sendGeneration).put("target",target(c))
            .put("before",before(c)).put("price",c.getInt("quotedDebit")))
    private fun journal(s:JSONObject)=s.getJSONObject("shopTransaction")
    private fun progress(s:JSONObject)=s.getJSONObject("shopProgress")
    private fun tick(s:JSONObject,f:CruiseFrame,m:JSONObject?)=
        CruiseShopServices.pending(s,f,rule,progress(s),m,journal(s),f.elapsed).action
    private fun snapshot(s:JSONObject,f:CruiseFrame)=CruiseDiagnostics.snapshot(s,f.raw,null,null,f.elapsed)
    private fun resume(s:JSONObject,f:CruiseFrame) {
        s.put("status","paused")
        assertTrue(CruiseResume.begin(s,f,null,f.elapsed,true))
        s.put("status","running")
    }

    @Test fun historicalLedgersSeparatePurchasesFromLateAndUnresolvedEnhancements() {
        val prompt=case("prompt-observed");val late=case("late-observed");val unresolved=case("unresolved")
        assertEquals("diagnostic-derived-normalized",evidence.getString("evidenceKind"))
        assertEquals(listOf(300,150,150),listOf(prompt,late,unresolved).map{it.getInt("quotedDebit")})
        assertEquals(listOf(300,150,0),listOf(prompt,late,unresolved).map{it.getInt("journalSpentDelta")})
        assertEquals(listOf(1,1,0),listOf(prompt,late,unresolved).map{it.getInt("journalEnhancedDelta")})
        assertEquals(listOf("select","select","sent"),listOf(prompt,late,unresolved).map{it.getString("journalFinalPhase")})
        assertEquals(149,late.getInt("previousPurchaseDebit"));assertEquals(148,unresolved.getInt("previousPurchaseDebit"))
        assertTrue(listOf(prompt,late,unresolved).all{it.getBoolean("confirmTapDelivered")})
        assertTrue(late.getLong("journalAgeMs") in 1..CruiseWaitClock.RESPONSE_LIMIT)
        assertTrue(unresolved.getLong("journalAgeMs")>CruiseWaitClock.RESPONSE_LIMIT)
        assertTrue(late.getJSONObject("otherQuoteWhileAwaiting").getBoolean("differentGift"))
    }

    @Test fun lateMatchingDebitAndSameGiftSlotAreLoggedBeforeTheLiveJournalDropsTheGift() {
        val c=case("late-observed");val s=state(c)
        val restarts=c.getJSONArray("historicalRecoverySamplesMs")
        for(i in 0 until restarts.length()) {
            val sameQuote=shop(before(c),owned(gift(c),0))
            val f=frame(issued+restarts.getLong(i),11L+i,sameQuote,overlay(),slot(gift(c)+100,1))
            resume(s,f); assertEquals(issued,journal(s).getLong("at"))
            assertNull(tick(s,f,sameQuote));assertFalse(s.has(key));assertEquals(200,progress(s).getInt("spent"))
        }
        // Archived journal did not serialize this frame. Supply a hypothetical
        // exact balance and same-item slot to exercise the existing receipt contract.
        val read=shop(after(c));val f=frame(issued+c.getLong("journalAgeMs"),20,read,overlay(),slot(gift(c),target(c)))
        assertNull(tick(s,f,read));assertEquals(350,progress(s).getInt("spent"));assertEquals(2,progress(s).getInt("enhanced"))
        assertFalse(journal(s).has("gift"));assertEquals("select",journal(s).getString("phase"));assertFalse(s.has("pending"))
        s.remove("shopTransaction")
        val beforeSnapshot=s.toString();val later=frame(f.elapsed+1500,21)
        val o=snapshot(s,later).getJSONObject(key)
        assertEquals(gift(c),o.getInt("gift"));assertEquals(target(c),o.getInt("target"))
        assertEquals(before(c),o.getInt("beforeCost"));assertEquals(after(c),o.getInt("afterCost"))
        assertEquals(sendGeneration,o.getLong("requestGeneration"));assertEquals(f.generation,o.getLong("observedGeneration"))
        assertEquals(f.elapsed,o.getLong("at"));assertEquals(pid,o.getInt("pid"))
        assertFalse(o.getBoolean("inventoryTarget"));assertTrue(o.getBoolean("slotTarget"));assertEquals(beforeSnapshot,s.toString())
    }

    @Test fun matchingInventoryWithoutEnhancementPanelCanLeaveSameTypedReadback() {
        val c=case("prompt-observed");val s=state(c)
        val read=shop(after(c),owned(gift(c),target(c)))
        val f=frame(issued+c.getLong("journalAgeMs"),11,read)
        assertNull(tick(s,f,read));assertEquals(500,progress(s).getInt("spent"))
        assertEquals(1,progress(s).getInt("enhanced"))
        val stamp=snapshot(s,f).getJSONObject(key)
        assertTrue(stamp.getBoolean("inventoryTarget"));assertFalse(stamp.getBoolean("slotTarget"))
    }

    @Test fun unchangedModalMayOnlyDismissTheExactUnpaidDialog() {
        val c=case("unresolved");val s=state(c);val tx=journal(s)
        val g=gift(c);val level=c.getInt("quoteLevel")
        val m=shop(before(c),owned(g,level));val row=slot(g,level).put("maximum",2)
        val q=quote(c).put("close",4)
        val f=frame(issued+18_000L,sendGeneration+2,m,overlay(),q,row)
        f.raw.put("displayEpoch",2)
        tx.put("enhancementWindow",JSONObject().put("pid",pid).put("owner",44).put("upgrade",level)
            .put("displayEpoch",2).put("after",after(c)))
        assertTrue(CruiseShopServices.stalledEnhancement(tx,m,q,row,f))
        assertFalse(CruiseShopServices.stalledEnhancement(tx,shop(after(c)),q,row,f))
        assertFalse(CruiseShopServices.stalledEnhancement(tx,m,quote(c,g+1),row,f))
        assertFalse(CruiseShopServices.stalledEnhancement(tx,m,q.put("instance",77),row,f))
        val live=f.copy(controls=f.controls+CruiseControl(4,"Synthetic/Close",emptyList(),300.0,400.0))
        q.put("instance",44)
        assertNotNull(tick(s,live,m))
        assertEquals("dismissUnpaid",tx.getString("phase"))
        assertTrue(progress(s).getBoolean("recoverLeaveOnly"))
        assertNull(tick(s,live,m))
        assertFalse(s.has(key))
    }

    @Test fun ambiguousArchiveCadenceDoesNotResetTheDeadlineOrEmitAnotherPayAction() {
        val c=case("unresolved");val s=state(c);val history=c.getJSONArray("historicalRecoverySamplesMs")
        val still=shop(before(c),owned(gift(c),c.getInt("quoteLevel")))
        for(i in 0..history.length()) {
            val age=if(i==history.length())c.getLong("journalAgeMs") else history.getLong(i)
            val f=frame(issued+age,sendGeneration+i+1,still,overlay())
            resume(s,f);assertEquals(issued,journal(s).getLong("at"))
            assertNull(tick(s,f,still));assertEquals("sent",journal(s).getString("phase"))
            assertEquals(200,progress(s).getInt("spent"));assertEquals(0,progress(s).getInt("enhanced"))
            assertFalse(s.has("pending"));assertFalse(snapshot(s,f).has(key))
            if(age>CruiseWaitClock.RESPONSE_LIMIT)assertEquals("paused",s.getString("status"))
        }
    }

    @Test fun quoteUiAndEitherHalfAloneNeverProduceTheObservedReceipt() {
        val c=case("unresolved");val s=state(c)
        val expectedForWrongGift=shop(after(c),owned(gift(c)+100,target(c)))
        val levelWithoutDebit=shop(before(c),owned(gift(c),target(c)))
        val both=shop(after(c),owned(gift(c),target(c)))
        val scenarios=listOf(
            frame(issued+1500,11,expectedForWrongGift,overlay(),quote(c,gift(c)+100)) to expectedForWrongGift,
            frame(issued+1800,12,expectedForWrongGift,overlay(),slot(gift(c)+100,target(c))) to expectedForWrongGift,
            frame(issued+2100,13,levelWithoutDebit,overlay()) to levelWithoutDebit,
            frame(issued+2400,14,both,overlay(),quote(c)) to both,
            frame(issued+2700,sendGeneration,both,overlay()) to both
        )
        for((f,m) in scenarios) {
            assertNull(tick(s,f,m));assertEquals("sent",journal(s).getString("phase"))
            assertEquals(200,progress(s).getInt("spent"));assertEquals(0,progress(s).getInt("enhanced"))
            assertFalse(s.has(key));assertFalse(snapshot(s,f).has(key))
        }
    }

    @Test fun exportedStampDeniesArbitraryReceiptFieldsAndDoesNotMutateTask() {
        val c=case("late-observed");val s=state(c)
        val f=frame(issued+1000,11)
        assertFalse(snapshot(s,f).has(key))
        s.put(key,JSONObject().put("pid","PRIVATE-PID").put("gift",gift(c)).put("target",target(c))
            .put("inventoryTarget",false).put("slotTarget","PRIVATE-SLOT").put("path","PRIVATE-PATH")
            .put("label","PRIVATE-LABEL").put("inventory",JSONArray().put(999999)))
        val original=s.toString();val o=snapshot(s,f).getJSONObject(key)
        assertEquals(setOf("gift","target","inventoryTarget"),o.keySet())
        assertFalse(o.toString().contains("PRIVATE"));assertEquals(original,s.toString())
    }

    @Test fun paidUpgradeDoesNotLeaveAnOutstandingQuoteForTheNextShop() {
        val c=case("prompt-observed")
        val s=state(c)
        val m=shop(after(c),owned(gift(c),target(c)))
        val f=frame(issued+c.getLong("journalAgeMs"),11,m)
        assertNull(tick(s,f,m))
        assertEquals(1,progress(s).getInt("enhanced"))
        assertEquals("select",journal(s).getString("phase"))
        assertFalse(CruiseShop.saleMayHaveBeenSubmitted(journal(s)))
        assertEquals(after(c),journal(s).getInt("before"))
        CruiseShopServices.discardOnMap(s)
        assertFalse(s.has("shopTransaction"))
        assertEquals(1,progress(s).getInt("enhanced"))
        assertEquals(gift(c),s.getJSONObject(key).getInt("gift"))
    }

    private fun settledLegacy():JSONObject {
        val quote=JSONObject().put("price",300).put("target",2).put("before",594).put("after",294)
            .put("pid",pid).put("gift",9070).put("generation",1748)
        val journal=JSONObject().put("phase","select").put("kind","enhance").put("price",300).put("target",2)
            .put("before",594).put("generation",1748).put("at",40000).put("enhancementWindow",quote)
        val receipt=JSONObject().put("pid",pid).put("gift",9070).put("target",2).put("beforeCost",594)
            .put("afterCost",294).put("requestGeneration",1748).put("observedGeneration",1753)
            .put("inventoryTarget",true).put("slotTarget",true).put("at",20000)
        return JSONObject().put("status","running").put("shopTransaction",journal).put(key,receipt)
            .put("shopVisit","4:2:7:0").put("completedInStep",0)
            .put("shopProgress",JSONObject().put("key","7:3:1:4:0:7").put("spent",315).put("enhanced",1))
    }

    @Test fun oldSavedUpgradeIsRetiredOnlyWithAnExactMatchingLedger(){
        val s=settledLegacy()
        CruiseShopServices.discardOnMap(s)
        assertFalse(s.has("shopTransaction"))
        assertEquals(315,progress(s).getInt("spent"))
        assertEquals(1,progress(s).getInt("enhanced"))
        for(field in listOf("gift","pid","target","beforeCost","afterCost","requestGeneration","observedGeneration","inventoryTarget","slotTarget")){
            val changed=settledLegacy()
            changed.getJSONObject(key).remove(field)
            CruiseShopServices.discardOnMap(changed)
            assertTrue(field,changed.has("shopTransaction"))
        }
        for(variant in 0..4){
            val changed=settledLegacy()
            when(variant){
                0->journal(changed).put("phase","sent")
                1->journal(changed).put("gift",9070)
                2->changed.put("pending",JSONObject())
                3->changed.put("unconfirmedInput",JSONObject())
                4->journal(changed).getJSONObject("enhancementWindow").put("gift",9000)
            }
            CruiseShopServices.discardOnMap(changed)
            assertTrue(changed.has("shopTransaction"))
        }
    }

    @Test fun resumeOnAChangedShopNeverReplaysAnAlreadySettledUpgrade(){
        val s=settledLegacy()
        val shop=shop(760).put("shopMode",true).put("instance",123)
        val action=CruiseShop.next(s,frame(41000,2250,shop),MirrorStrategy(),41000)
        assertNotEquals("商店已变化，上一笔结果需要确认",s.optString("label"))
        assertFalse(s.has("shopTransaction"))
        assertNotEquals("plan_shop_service",action?.purpose)
        assertEquals(0,s.getJSONObject("shopProgress").optInt("spent"))
        val outstanding=settledLegacy()
        journal(outstanding).put("phase","sent").put("gift",9070)
        assertNull(CruiseShop.next(outstanding,frame(41000,2250,shop),MirrorStrategy(),41000))
        assertEquals("paused",outstanding.getString("status"))
        assertTrue(outstanding.has("shopTransaction"))
    }
}
