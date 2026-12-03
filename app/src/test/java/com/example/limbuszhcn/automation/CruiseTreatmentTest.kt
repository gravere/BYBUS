package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseTreatmentTest {
    private val rule=MirrorStrategy(reserve=50,spendLimit=200,shop=CruiseShopOptions(heal=true))
    private fun person(id:Int=10115,hp:Int=40)=JSONObject().put("identity",id).put("hp",hp).put("maxHp",100)
    private fun shop(cost:Int=500,hp:Int=40)=JSONObject().put("cost",cost).put("shopMode",true).put("itemsVisible",false).put("main",2).put("mainText","返回商店")
        .put("party",JSONArray().put(person(hp=hp))).put("treatmentChoices",JSONArray().put(JSONObject()
            .put("title","全体治疗").put("shownTitle","全体治疗").put("price",100).put("allowed",true).put("usesCost",true).put("select",1)))
    private fun frame(generation:Long=4)=CruiseFrame(17,generation,5000,1200,800,
        (1..3).map{CruiseControl(it,"Shop/Button$it",emptyList(),it*100.0,200.0)},"shop",JSONObject())
    private fun state()=JSONObject().put("shopTransaction",JSONObject().put("kind","heal").put("phase","open").put("at",1000))
    @Test fun paymentNeedsMatchingHealthAndBalanceAndIsNeverReplayed() {
        val s=state();val tx=s.getJSONObject("shopTransaction");val p=JSONObject()
        assertEquals(1,CruiseTreatment.pending(s,frame(),rule,p,shop(),tx,2000)?.control?.id)
        assertEquals("sent",tx.getString("phase"))
        assertNull(CruiseTreatment.pending(s,frame(5),rule,p,shop(),tx,3000))
        assertEquals(0,p.optInt("spent"))
        assertNull(CruiseTreatment.pending(s,frame(6),rule,p,shop(400,40),tx,4000))
        assertEquals(2,CruiseTreatment.pending(s,frame(7),rule,p,shop(400,100),tx,5000)?.control?.id)
        assertEquals(100,p.getInt("spent"));assertTrue(p.getBoolean("healDone"))
        CruiseTreatment.pending(s,frame(8),rule,p,shop(400,100).put("itemsVisible",true)
            .put("mainText","离开").put("treatmentChoices",JSONArray()),tx,6000)
        assertFalse(s.has("shopTransaction"));assertEquals(100,p.getInt("spent"))
    }
    @Test fun insufficientBudgetDoesNotTreat() {
        val s=state();val p=JSONObject().put("spent",150)
        assertEquals(2,CruiseTreatment.pending(s,frame(),rule,p,shop(),s.getJSONObject("shopTransaction"),2000)?.control?.id)
        assertEquals("closing",s.getJSONObject("shopTransaction").getString("phase"));assertEquals(150,p.getInt("spent"))
    }
    @Test fun missingOrChangedRosterDoesNotSettlePayment() {
        val s=state();val tx=s.getJSONObject("shopTransaction")
        CruiseTreatment.pending(s,frame(),rule,JSONObject(),shop(),tx,2000)
        assertFalse(CruiseTreatment.received(tx,shop(400,100).put("party",JSONArray().put(person(10215,100))),5))
        assertFalse(CruiseTreatment.received(tx,shop(350,100),5))
        assertFalse(CruiseTreatment.received(tx,shop(400,100),4))
    }
    @Test fun unknownTreatmentOrCurrencyNeverPays() {
        for(title in listOf("复活一名罪人","全体治疗？")) {
            val s=state();val m=shop();m.getJSONArray("treatmentChoices").getJSONObject(0).put("title",title)
            assertNull(CruiseTreatment.pending(s,frame(),rule,JSONObject(),m,s.getJSONObject("shopTransaction"),2000))
            assertEquals("open",s.getJSONObject("shopTransaction").getString("phase"))
        }
        val s=state();val m=shop();m.getJSONArray("treatmentChoices").getJSONObject(0).put("usesCost",false)
        assertNull(CruiseTreatment.pending(s,frame(),rule,JSONObject(),m,s.getJSONObject("shopTransaction"),2000))
        assertEquals("paused",s.getString("status"))
    }
    @Test fun disabledOrFinishedTreatmentNeverOpensAgain() {
        val item=JSONObject().put("kind","heal").put("clickable",true).put("select",1)
        assertNull(CruiseTreatment.begin(JSONObject(),frame(),MirrorStrategy(),JSONObject(),listOf(item),2000))
        assertNull(CruiseTreatment.begin(JSONObject(),frame(),rule,JSONObject().put("healDone",true),listOf(item),2000))
    }
    @Test fun treatmentSettingRoundTripsAndHonorsAalcOptOut() {
        assertTrue(CruiseShopOptions.parse(rule.shop.json()).heal)
        assertTrue(CruiseShopOptions.fromAalc(JSONObject().put("do_not_heal",false)).heal)
        assertFalse(CruiseShopOptions.fromAalc(JSONObject().put("do_not_heal",true)).heal)
        assertFalse(CruiseShopOptions.parse(JSONObject()).heal)
    }
    @Test fun frozenLegacyOptionIsRecoveredButExplicitTaskOptOutWins() {
        val team=JSONObject().put("_bybus_plan",JSONObject().put("strategy",rule.json()))
        assertTrue(CruiseTreatment.strategy(JSONObject(),team).shop.heal)
        assertFalse(CruiseTreatment.strategy(MirrorStrategy().json(),team).shop.heal)
        assertFalse(CruiseTreatment.strategy(JSONObject(),JSONObject()).shop.heal)
    }
    @Test fun translatedChoiceCanDifferWithoutBindingAnotherService() {
        val s=state();val m=shop().put("itemsVisible",true);val choice=m.getJSONArray("treatmentChoices").getJSONObject(0)
        choice.put("title","2. 全体罪人少量恢复。").put("shownTitle","2. 全部罪人少量恢复。")
        assertEquals(1,CruiseTreatment.pending(s,frame(),rule,JSONObject(),m,s.getJSONObject("shopTransaction"),2000)?.control?.id)
        val other=state();choice.put("shownTitle","3. 复活一名罪人。")
        assertNull(CruiseTreatment.pending(other,frame(),rule,JSONObject(),m,other.getJSONObject("shopTransaction"),2000))
    }
    @Test fun revivalRequiresSelectedDeadIdentityAndExactReceipt() {
        val s=state().put("teamSnapshot",CruiseSinners.set(JSONObject(),listOf(0)))
        val tx=s.getJSONObject("shopTransaction");val p=JSONObject();val m=shop(hp=0)
        val unit=m.getJSONArray("party").getJSONObject(0).put("dead",true).put("blocked",false).put("select",3)
        m.put("treatmentUsesConfirm",false)
        m.getJSONArray("treatmentChoices").getJSONObject(0).put("title","3. 复活一名罪人。").put("shownTitle","3. 复活一名罪人。")
        assertEquals(1,CruiseTreatment.pending(s,frame(),rule,p,m,tx,2000)?.control?.id)
        assertEquals("reviveSelect",tx.getString("phase"));assertEquals(10115,tx.getInt("identity"))
        assertEquals(3,CruiseTreatment.pending(s,frame(5),rule,p,m,tx,3000)?.control?.id)
        assertEquals("sent",tx.getString("phase"))
        assertNull(CruiseTreatment.pending(s,frame(6),rule,p,m,tx,4000))
        m.put("cost",400);unit.put("hp",40).put("dead",false)
        assertEquals(2,CruiseTreatment.pending(s,frame(7),rule,p,m,tx,5000)?.control?.id)
        assertEquals(100,p.getInt("spent"));assertEquals(10115,p.getJSONArray("revived").getInt(0));assertFalse(p.optBoolean("healDone"))
    }
    @Test fun explicitRevivalConfirmMustMatchSelectedMember() {
        val s=state().put("teamSnapshot",CruiseSinners.set(JSONObject(),listOf(0)));val tx=s.getJSONObject("shopTransaction");val m=shop(hp=0)
        m.getJSONArray("party").getJSONObject(0).put("dead",true).put("blocked",false).put("select",3)
        m.put("treatmentUsesConfirm",true).put("treatmentConfirm",1)
        m.getJSONArray("treatmentChoices").getJSONObject(0).put("title","复活一名罪人").put("shownTitle","复活一名罪人")
        val p=JSONObject();CruiseTreatment.pending(s,frame(),rule,p,m,tx,2000)
        CruiseTreatment.pending(s,frame(5),rule,p,m,tx,3000)
        assertEquals("reviveConfirm",tx.getString("phase"))
        m.put("treatmentSelectedIdentity",10215)
        assertNull(CruiseTreatment.pending(s,frame(6),rule,p,m,tx,4000))
        m.put("treatmentSelectedIdentity",10115)
        assertEquals(1,CruiseTreatment.pending(s,frame(7),rule,p,m,tx,5000)?.control?.id)
        assertEquals("sent",tx.getString("phase"))
    }
    @Test fun rejectedRevivalRetriesOnlyTheUnsentStep() {
        for (phase in listOf("reviveSelect", "reviveConfirm")) {
            val s=JSONObject().put("shopTransaction",JSONObject().put("kind","heal")
                .put("action","revive").put("phase","sent").put("retryPhase",phase))
                .put("pending",JSONObject().put("id","revival").put("purpose","plan_shop_service"))
            assertTrue(CruiseReceipts.settle(s,JSONObject().put("id","revival")
                .put("delivered",false).put("attempted",false)))
            assertEquals(phase,s.getJSONObject("shopTransaction").getString("phase"))
        }
        val s=JSONObject().put("shopTransaction",JSONObject().put("kind","heal")
            .put("action","revive").put("phase","sent").put("retryPhase","reviveConfirm"))
            .put("pending",JSONObject().put("id","revival").put("purpose","plan_shop_service"))
        assertTrue(CruiseReceipts.settle(s,JSONObject().put("id","revival")
            .put("delivered",false).put("attempted",true)))
        assertEquals("sent",s.getJSONObject("shopTransaction").getString("phase"))
    }
    @Test fun additionalRecoveryReopensChoicesWithoutRepeatingTheSettledCharge() {
        val s=state();val tx=s.getJSONObject("shopTransaction").put("phase","closing")
        val p=JSONObject().put("spent",100).put("revived",JSONArray(listOf(10115)))
        val result=shop(400,100).put("mainText","离开").put("treatmentChoices",JSONArray())
            .put("treatmentAgain",3).put("treatmentAgainText","额外恢复。")
        assertEquals(3,CruiseTreatment.pending(s,frame(),rule,p,result,tx,2000)?.control?.id)
        assertEquals("reopen",tx.getString("phase"))
        assertNull(CruiseTreatment.pending(s,frame(5),rule,p,result,tx,2500))
        assertNull(CruiseTreatment.pending(s,frame(6),rule,p,shop(400,100),tx,3000))
        assertEquals("open",s.getJSONObject("shopTransaction").getString("phase"));assertEquals(100,p.getInt("spent"))
        val finish=s.getJSONObject("shopTransaction").put("phase","closing")
        p.put("healDone",true)
        assertEquals(2,CruiseTreatment.pending(s,frame(7),rule,p,result,finish,4000)?.control?.id)
        assertFalse(s.has("shopTransaction"));assertEquals(100,p.getInt("spent"))
    }
}
