package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Generic reproduction of unresolved shop receipts; no reporter/account data. */
class CruiseShopFeedbackTest {
    private fun model(type:String)=JSONObject().put("type",type)
    private fun frame(at:Long,generation:Long,vararg models:JSONObject)=CruiseFrame(17,generation,at,1200,800,
        (1..8).map{CruiseControl(it,"Shop/Button$it",emptyList(),it*100.0,200.0)},
        "shop",JSONObject().put("models",JSONArray(models.toList())))
    private fun shop(balance:Int=1000,level:Int=0)=model("Dungeon.Shop.MirrorDungeonShopUIController")
        .put("cost",balance).put("inventory",JSONArray().put(JSONObject().put("gift",10).put("upgrade",level)))
    private fun slot()=model(CruiseShopServices.UPGRADE_SLOT).put("gift",10).put("upgrade",0).put("maximum",2)
    private fun panel()=model(CruiseShopServices.UPGRADE).put("gift",10).put("close",5).put("upgrade",2)
    private fun modal()=model(CruiseShopServices.UPGRADE_CONFIRM).put("instance",44).put("gift",10).put("upgrade",0)
        .put("target",2).put("beforeCost",1000).put("afterCost",950).put("confirm",3).put("close",6)
    private fun tx()=JSONObject().put("kind","enhance").put("phase","selected").put("gift",10).put("at",1000)
    private val rule=MirrorStrategy(shop=CruiseShopOptions(enhance=true,targetLevel=2,maxEnhancements=2))
    private fun sent()=tx().put("phase","sent").put("target",2).put("before",1000).put("price",50).put("generation",2)

    @Test fun enhancementRequiresFreshStationaryConfirmationBeforeAnyPayment() {
        val tx=tx();val s=JSONObject().put("shopTransaction",tx);val p=JSONObject();val quote=modal()
        fun tick(f:CruiseFrame)=CruiseShopServices.pending(s,f,rule,p,shop(),tx,f.elapsed).action
        val first=frame(2000,3,panel(),slot(),quote)
        assertNull(tick(first));assertEquals("selected",tx.getString("phase"))
        assertNull(tick(first.copy(elapsed=2400))) // Same generation is not a new sample.
        val moved=first.copy(controls=first.controls.map{if(it.id==3)it.copy(y=205.0)else it})
        assertNull(tick(moved.copy(elapsed=2500,generation=4)))
        assertNull(tick(moved.copy(elapsed=2700,generation=5)))
        assertEquals(3,tick(moved.copy(elapsed=2900,generation=6))?.control?.id)
        assertEquals("sent",tx.getString("phase"));assertEquals(0,p.optInt("spent"))
        assertNull(tick(moved.copy(elapsed=3500,generation=7)))
        assertNull(tick(frame(4000,8,panel(),slot().put("upgrade",2))))
        assertEquals(0,p.optInt("enhanced")) // Upgrade alone is not the matching debit.
        assertNull(CruiseShopServices.pending(s,frame(4500,9,panel(),slot().put("upgrade",2)),rule,p,shop(950,2),tx,4500).action)
        assertEquals(1,p.getInt("enhanced"));assertEquals(50,p.getInt("spent"))
    }

    @Test fun ownerLevelAndQuoteChangesRestartEnhancementStability() {
        val tx=tx();val s=JSONObject();val p=JSONObject();val quote=modal()
        fun tick(at:Long,gen:Long)=CruiseShopServices.pending(s,frame(at,gen,panel(),slot(),quote),rule,p,shop(),tx,at).action
        assertNull(tick(2000,3))
        quote.put("instance",45)
        assertNull(tick(2400,4))
        quote.put("afterCost",900)
        assertNull(tick(2800,5))
        assertEquals(3,tick(3200,6)?.control?.id)
        assertEquals(100,tx.getInt("price"))
    }

    @Test fun confirmationWithoutOwnerNeverSubmitsOrFabricatesReceipt() {
        val tx=tx();val s=JSONObject();val quote=modal().apply{remove("instance")}
        for(i in 0..2)assertNull(CruiseShopServices.pending(s,frame(2000L+i*500,3L+i,panel(),slot(),quote),rule,JSONObject(),shop(),tx,2000L+i*500).action)
        assertEquals("selected",tx.getString("phase"));assertFalse(tx.has("price"))
    }

    @Test fun resumedSentPaymentKeepsOriginalDeadlineAndDoesNotPayAgain() {
        for(automatic in listOf(false,true)) {
            val tx=sent();val s=JSONObject().put("id","shop-test").put("status","paused")
                .put("shopTransaction",tx).put("checkpoint",JSONObject().put("pid",17))
            for(at in listOf(20_000L,80_000L,120_000L)) {
                assertTrue(CruiseResume.begin(s,frame(at,20,panel(),slot(),modal()),null,at,automatic))
                assertEquals(1000L,tx.getLong("at"))
                s.put("status","paused")
            }
            s.put("status","running")
            val p=JSONObject()
            assertNull(CruiseShopServices.pending(s,frame(121_001,21,panel(),slot(),modal()),rule,p,shop(),tx,121_001).action)
            assertEquals("paused",s.getString("status"));assertEquals("sent",tx.getString("phase"))
            assertEquals(0,p.optInt("spent"));assertFalse(s.has("pending"))
        }
    }

    @Test fun matchingReceiptStillSettlesBeforeExpiredDeadlineAfterResume() {
        val tx=sent();val s=JSONObject().put("id","shop-test").put("status","paused").put("shopTransaction",tx)
        val f=frame(130_000,20,panel(),slot().put("upgrade",2))
        assertTrue(CruiseResume.begin(s,f,null,130_000))
        val p=JSONObject()
        assertNull(CruiseShopServices.pending(s,f,rule,p,shop(950,2),tx,130_000).action)
        assertEquals(1,p.getInt("enhanced"));assertEquals(50,p.getInt("spent"))
        assertEquals("select",tx.getString("phase"))
    }

    @Test fun debitWithoutInventoryReopensOnlyReadPageInSameProcess() {
        val tx=sent();val s=JSONObject().put("shopTransaction",tx);val p=JSONObject()
        val paid=shop(950).apply{remove("inventory")}
        val entry=model("Dungeon.Shop.MirrorDungeonShopItemSlot").put("kind","enhance").put("clickable",true).put("select",7)
        assertNull(CruiseShopServices.pending(s,frame(1800,3,entry),rule,p,paid,tx,1800).action)
        val action=CruiseShopServices.pending(s,frame(2500,4,entry),rule,p,paid,tx,2500).action
        assertEquals(7,action?.control?.id);assertEquals("plan_navigate",action?.purpose)
        assertEquals("sent",tx.getString("phase"));assertEquals(0,p.optInt("spent"))
        assertNull(CruiseShopServices.pending(s,frame(2900,5,panel(),slot().put("upgrade",2)),rule,p,paid,tx,2900).action)
        assertEquals(1,p.getInt("enhanced"));assertEquals(50,p.getInt("spent"))
    }

    @Test fun wrongDebitDoesNotOpenAnotherPageOrSubmitAgain() {
        val tx=sent();val s=JSONObject().put("shopTransaction",tx);val p=JSONObject()
        val entry=model("Dungeon.Shop.MirrorDungeonShopItemSlot").put("kind","enhance").put("clickable",true).put("select",7)
        assertNull(CruiseShopServices.pending(s,frame(2500,4,entry),rule,p,shop(949).apply{remove("inventory")},tx,2500).action)
        assertEquals("sent",tx.getString("phase"));assertEquals(0,p.optInt("spent"))
    }

    @Test fun rebootedMonotonicClockAndUnsentNavigationCanRestartTheirWait() {
        for(phase in listOf("selected","sent")) {
            val tx=sent().put("phase",phase).put("at",500_000L)
            val s=JSONObject().put("id","shop-test").put("status","paused").put("shopTransaction",tx)
            assertTrue(CruiseResume.begin(s,frame(5000,4),null,5000))
            assertEquals(5000L,tx.getLong("at"))
            assertEquals(phase,tx.getString("phase"))
        }
    }

    @Test fun diagnosticContainsOnlyPendingGiftReceiptAndNoPrivateInventoryOrText() {
        val task=JSONObject().put("shopTransaction",sent())
        val stock=shop(950,2).put("account","PRIVATE-ACCOUNT")
        stock.getJSONArray("inventory").getJSONObject(0).put("name","PRIVATE-GIFT")
        stock.getJSONArray("inventory").put(JSONObject().put("gift",999).put("upgrade",1).put("name","PRIVATE-OTHER"))
        val quote=modal().put("caption","PRIVATE-CAPTION")
        val raw=frame(3000,5,stock,panel(),slot().put("upgrade",2),quote).raw
        val snapshot=CruiseDiagnostics.snapshot(task,raw,null,null,3000)
        val evidence=snapshot.getJSONObject("shopPayment")
        assertEquals(950,evidence.getInt("cost"));assertEquals(1,evidence.getInt("matchingInventoryRows"))
        assertEquals(2,evidence.getJSONObject("owned").getInt("upgrade"))
        assertTrue(evidence.getBoolean("confirmationPresent"));assertTrue(evidence.getBoolean("inventoryComplete"))
        assertFalse(snapshot.toString().contains("PRIVATE"));assertFalse(evidence.toString().contains("999"))
    }

    @Test fun readOnlyInspectionAlsoStopsAfterOriginalDeadline() {
        val tx=sent();val s=JSONObject().put("status","running").put("shopTransaction",tx)
        val entry=model("Dungeon.Shop.MirrorDungeonShopItemSlot").put("kind","enhance").put("clickable",true).put("select",7)
        assertNull(CruiseShopServices.pending(s,frame(121_001,4,entry),rule,JSONObject(),shop(950).apply{remove("inventory")},tx,121_001).action)
        assertEquals("paused",s.getString("status"));assertEquals("sent",tx.getString("phase"))
    }

    @Test fun missingUpgradeIsNotAnImplicitZeroInPaymentProof() {
        val tx=tx();val quote=modal().apply{remove("upgrade")}
        assertNull(CruiseShopServices.pending(JSONObject(),frame(2000,3,panel(),slot(),quote),rule,JSONObject(),shop(),tx,2000).action)
        assertEquals("selected",tx.getString("phase"));assertFalse(tx.has("enhancementWindow"))
    }

    @Test fun malformedQuoteAndBalanceNeverAuthorizeACharge() {
        val invalid=listOf("beforeCost" to "1000","afterCost" to "950","afterCost" to 950.25,
            "afterCost" to JSONObject.NULL,"upgrade" to "0","upgrade" to false,"upgrade" to 0.25,
            "upgrade" to -1,"target" to "2","target" to 2.25,"target" to JSONObject.NULL,
            "target" to 0,"target" to 4_294_967_298L,"gift" to "10","cost" to "1000","slotUpgrade" to "0")
        for((key,bad) in invalid) {
            val tx=tx();val state=JSONObject().put("shopTransaction",tx);val p=JSONObject();val quote=modal()
            val balance=shop();val item=slot()
            when(key){"cost"->balance.put(key,bad);"slotUpgrade"->item.put("upgrade",bad);else->quote.put(key,bad)}
            for(i in 0..1) {
                val at=2000L+i*400
                val action=CruiseShopServices.pending(state,frame(at,3L+i,panel(),item,quote),rule,p,balance,tx,at).action
                assertNotEquals("$key=$bad", "plan_shop_service",action?.purpose)
            }
            assertNotEquals("$key=$bad","sent",tx.getString("phase"));assertFalse(tx.has("enhancementWindow"))
            assertEquals(0,p.optInt("spent"))
        }
    }

    @Test fun unreadableQuoteBreaksTheSequenceEvenIfItsOriginalValuesReturn() {
        val tx=tx();val s=JSONObject();val p=JSONObject();val quote=modal()
        fun tick(at:Long,gen:Long)=CruiseShopServices.pending(s,frame(at,gen,panel(),slot(),quote),rule,p,shop(),tx,at).action
        assertNull(tick(2000,3))
        quote.put("beforeCost",999)
        assertNull(tick(2200,4));assertFalse(tx.has("enhancementWindow"))
        quote.put("beforeCost",1000)
        assertNull(tick(2500,5))
        assertEquals(3,tick(2900,6)?.control?.id)
    }

    @Test fun aRepublishedCaptureCannotVoteTwiceEvenWithNewReceiveTime() {
        val tx=tx();val s=JSONObject();val p=JSONObject();val quote=modal()
        fun tick(at:Long,gen:Long,capture:Long):CruiseBattle.Action? {
            val f=frame(at,gen,panel(),slot(),quote)
            f.raw.put("capturedElapsed",capture).put("displayEpoch",9)
            return CruiseShopServices.pending(s,f,rule,p,shop(),tx,at).action
        }
        assertNull(tick(2000,3,1900))
        assertNull(tick(2400,4,1900))
        assertNull(tick(2500,5,2150)) // native samples only 250ms apart
        assertEquals(3,tick(2600,6,2300)?.control?.id)
    }

    @Test fun paymentSamplesCannotCombineAcrossDisplayEpochs() {
        val tx=tx();val s=JSONObject();val p=JSONObject();val quote=modal()
        fun tick(at:Long,gen:Long,epoch:Long):CruiseBattle.Action? {
            val f=frame(at,gen,panel(),slot(),quote)
            f.raw.put("capturedElapsed",at-50).put("displayEpoch",epoch)
            return CruiseShopServices.pending(s,f,rule,p,shop(),tx,at).action
        }
        assertNull(tick(2000,3,9))
        assertNull(tick(2400,4,10))
        assertEquals(3,tick(2800,5,10)?.control?.id)
    }

    @Test fun oldNativeCaptureCannotSeedNewEpochWhenOnlyWindowStateChanges() {
        val tx=tx();val s=JSONObject();val p=JSONObject();val quote=modal()
        fun tick(at:Long,gen:Long,epoch:Long,capture:Long):CruiseBattle.Action? {
            val f=frame(at,gen,panel(),slot(),quote)
            f.raw.put("capturedElapsed",capture).put("displayEpoch",epoch)
            return CruiseShopServices.pending(s,f,rule,p,shop(),tx,at).action
        }
        assertNull(tick(2000,3,9,1950))
        assertNull(tick(2400,4,10,1950))
        assertNull(tick(2500,5,10,2450))
        assertEquals(3,tick(2900,6,10,2850)?.control?.id)
    }

    @Test fun excessiveNegativeBalanceStaysUnaffordableWithoutOverflow() {
        val tx=tx();val s=JSONObject();val p=JSONObject();val quote=modal().put("afterCost",Int.MIN_VALUE)
        assertEquals(6,CruiseShopServices.pending(s,frame(2000,3,panel(),slot(),quote),rule,p,shop(),tx,2000).action?.control?.id)
        assertEquals("cancel",tx.getString("phase"));assertFalse(tx.has("price"));assertEquals(0,p.optInt("spent"))
    }

    @Test fun canSelectAnotherGradeWithoutSubmittingAnUnreadableQuote() {
        val tx=tx();val s=JSONObject();val p=JSONObject()
        val quote=modal().apply{remove("afterCost")}
            .put("levels",JSONArray().put(JSONObject().put("level",1).put("select",4)))
        val strategy=rule.copy(shop=rule.shop.copy(targetLevel=1))
        val result=CruiseShopServices.pending(s,frame(5000,3,panel(),slot(),quote),strategy,p,shop(),tx,5000).action
        assertEquals(4,result?.control?.id);assertEquals("plan_navigate",result?.purpose)
        assertEquals("selected",tx.getString("phase"));assertFalse(tx.has("price"))
    }
}
