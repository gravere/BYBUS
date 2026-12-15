package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Cruise185Test {
    private fun model(type:String,id:Int=1)=JSONObject().put("type",type).put("instance",id)
    private fun frame(vararg models:JSONObject)=CruiseFrame(7,3,3000,1200,800,
        listOf(CruiseControl(2,"Energy/Confirm",emptyList(),100.0,100.0)),"page",JSONObject().put("models",JSONArray(models.toList())))
    @Test fun threadBindsItsPopupCounterWhenTheWeekCarouselAlsoHasOne() {
        val stage=model("MainUI.ThreadDungeonSelectStageButton",20).put("stage",32).put("index",4)
        val popup=model("MainUI.ThreadDungeonCheckPopup").put("stages",JSONArray(listOf(20,21))).put("counter",4)
        val old=model("MainUI.ContMineCounterUI",3).put("minCount",1).put("maxCount",3)
        val current=model("MainUI.ContMineCounterUI",4).put("minCount",1).put("maxCount",10)
        assertSame(current,CruiseDaily.counter(frame(stage,popup,old,current),stage))
        assertEquals(10,CruiseDaily.batch(12,true,CruiseDaily.counter(frame(stage,popup,old,current),stage),stage))
        assertNull(CruiseDaily.counter(frame(stage,old,current),stage))
    }
    @Test fun catalogueKeepsNamesLocksAndActualLimitsWithoutInventingExtraStages() {
        val a=model("MainUI.ExpDungeonItem").put("stage",9).put("numberText","03").put("name","<b>不谐之舞</b>")
            .put("unlocked",true).put("level",33).put("maxCount",10)
        val b=JSONObject(a.toString()).put("stage",12).put("numberText","04").put("unlocked",false)
        val saved=CruiseDailyCatalog.capture(null,frame(a,b),100)!!
        val rows=CruiseDailyCatalog.choices(saved,true)
        assertEquals(listOf(3,4),rows.map{it.number});assertEquals("不谐之舞",rows[0].name)
        assertEquals(10,rows[0].maximum);assertFalse(rows[1].unlocked)
        assertNull(CruiseDailyCatalog.capture(saved,frame(a,b),200))
    }
    @Test fun aNewThreadRotationReplacesOnlyTheThreadCatalogue() {
        val exp=model("MainUI.ExpDungeonItem").put("stage",16).put("numberText","10").put("name","经验10").put("unlocked",true).put("maxCount",10)
        val thread=model("MainUI.ThreadDungeonSelectStageButton").put("stage",32).put("index",4).put("name","今日异想体").put("unlocked",true)
        val initial=CruiseDailyCatalog.capture(null,frame(exp),100)
        val rotated=CruiseDailyCatalog.capture(initial,frame(thread),200)!!
        assertEquals(16,CruiseDailyCatalog.choices(rotated,true).single().stage)
        assertEquals("今日异想体",CruiseDailyCatalog.choices(rotated,false).single().name)
    }
    @Test fun onlyThisSessionsReadOnlyTaskReturnsAndItDoesNotReplay() {
        val s=JSONObject().put("status","done").put("hostSession","same").put("syncOnly",true)
        assertEquals(1,CruiseCompletion.returnTab(s));assertTrue(CruiseCompletion.shouldReturn(s,"same"));assertFalse(CruiseCompletion.shouldReturn(s,"other"))
        s.put("returnClaimed",true);assertFalse(CruiseCompletion.shouldReturn(s,"same"))
        s.remove("returnClaimed");s.remove("syncOnly");assertFalse(CruiseCompletion.shouldReturn(s,"same"))
        s.put("catalogOnly",true);assertTrue(CruiseCompletion.shouldReturn(s,"same"))
        s.put("status","ended");assertFalse(CruiseCompletion.shouldReturn(s,"same"))
    }
    @Test fun loginSlotsCanArriveBeforeTheirTeamCodes() {
        val s=JSONObject().put("status","running")
        val rows=org.json.JSONArray().put(JSONObject().put("id",0))
        assertFalse(CruiseTeamSync.update(s,rows,27,1000){throw IllegalArgumentException("游戏内没有可用的参战编队")})
        assertEquals("running",s.getString("status"))
        assertTrue(CruiseTeamSync.update(s,rows,27,3000){5})
        assertEquals("done",s.getString("status"));assertEquals(27,s.getInt("completionPid"))
        val failed=JSONObject().put("status","running")
        assertFalse(CruiseTeamSync.update(failed,rows,27,1000){throw IllegalArgumentException("队伍已满")})
        assertFalse(CruiseTeamSync.update(failed,rows,27,61000){throw IllegalArgumentException("队伍已满")})
        assertEquals("paused",failed.getString("status"));assertEquals("队伍已满",failed.getString("label"))
    }
    @Test fun connectionUsesTheGuestReceiptClockNotTheWindowClock() {
        val f=JSONObject().put("status","observing").put("receivedElapsed",9000)
        assertEquals("画面读取正常",CruiseConnection.label(true,true,f,10000))
        assertEquals("画面读取已中断",CruiseConnection.label(true,true,f,20000))
    }
    @Test fun notificationProgressDistinguishesMainJobsAndInternalRepetitions() {
        val p=CruisePlanSettings(daily=true,exp=4,thread=3,missions=true).plan()
        val s=JSONObject().put("plan",p.json()).put("status","running").put("planStep",1).put("completedInStep",2)
        assertEquals("主任务 1 / 3 · 纺锤采光",CruiseProgress.mainProgress(s))
        assertEquals(listOf("done","current","pending"),CruiseProgress.tasks(s).map{it.state})
        assertEquals("2 / 3",CruiseProgress.tasks(s)[1].detail)
        s.put("status","paused");assertEquals("paused",CruiseProgress.tasks(s)[1].state)
        s.put("planStep",3).put("status","done");assertEquals("主任务 3 / 3",CruiseProgress.mainProgress(s))
    }
    @Test fun arrowsPointIntoDockAndBackIntoScreen() {
        for((edge,collapse,expand)in listOf(Triple("top","up","down"),Triple("bottom","down","up"),Triple("left","left","right"),Triple("right","right","left"))) {
            assertEquals(collapse,CruiseOverlayPlacement.arrow(edge,false));assertEquals(expand,CruiseOverlayPlacement.arrow(edge,true))
        }
    }
    @Test fun neverAttemptedNavigationWaitsForAnotherFrameEvenIfReceiptArrivesFirst() {
        val f=frame().copy(raw=JSONObject().put("focused",true))
        val s=JSONObject().put("pending",JSONObject().put("id","nav").put("purpose","plan_navigate")
            .put("pid",f.pid).put("generation",f.generation).put("createdAt",1000).put("path",f.controls[0].path))
        val receipt=JSONObject().put("id","nav").put("attempted",false).put("delivered",false).put("reason","target_not_ready")
        assertTrue(CruiseReceipts.retryNavigation(s,f,receipt,1500))
        assertEquals(3500,s.getLong("nextActionAt"))
        receipt.put("attempted",true);assertFalse(CruiseReceipts.retryNavigation(s,f,receipt,1500))
        receipt.put("attempted",false)
        assertFalse(CruiseReceipts.retryNavigation(s,f.copy(generation=f.generation-1),receipt,1500))
    }
    @Test fun readOnlyCatalogReplansWhenALoginTransitionRemovesItsOldBackButton() {
        val f=frame().copy(raw=JSONObject().put("focused",true))
        val s=JSONObject().put("catalogOnly",true).put("pending",JSONObject().put("id","nav").put("purpose","plan_navigate")
            .put("pid",f.pid).put("generation",f.generation).put("createdAt",1000).put("path","old-formation/Back"))
        val receipt=JSONObject().put("id","nav").put("attempted",false).put("delivered",false).put("reason","target_missing")
        repeat(3){assertTrue(CruiseReceipts.retryNavigation(s,f,receipt,1500))}
        assertFalse(CruiseReceipts.retryNavigation(s,f,receipt,1500))
        s.remove("navigationRetry");s.remove("catalogOnly")
        assertTrue(CruiseReceipts.retryNavigation(s,f,receipt,1500))
        s.put("catalogOnly",true);receipt.put("attempted",true)
        assertFalse(CruiseReceipts.retryNavigation(s,f,receipt,1500))
    }
    @Test fun catalogDoesNotNavigateAPooledPageDuringLoginTransition() {
        val c=CruiseControl(2,"[UIPanel]PersonalityFormationUIPanel(Clone)/[Button]Back",emptyList(),100.0,100.0)
        val f=frame().copy(controls=listOf(c))
        val s=JSONObject().put("status","running")
        assertNull(CruiseDailyCatalog.next(s,f,1000))
        assertNull(CruiseDailyCatalog.next(s,f.copy(generation=4),2100))
        assertNull(CruiseDailyCatalog.next(s,f.copy(scene="lobby",generation=5),2200))
        assertFalse(s.has("planNavigation"))
    }
    private fun panel(used:Int,price:Int,energy:Int,balance:Int)=model("MainUI.ChargeEnkephalinByLunacyPanel")
        .put("purchasedToday",used).put("price",price).put("priceText",price.toString()).put("energyBefore",energy)
        .put("energyAfter",energy+100).put("lunacy",balance).put("confirm",2).put("dailyLimit",10)
    @Test fun secondPurchaseNeedsFreshCountMatchingPriceAndConfirmedFirstReceipt() {
        val step=CruisePlanSettings(refill=true).withRefillTarget(2).plan().steps.first()
        val s=JSONObject().put("status","running")
        assertNotNull(CruiseEnergy.refill(s,frame(panel(0,26,10,200)),step,1000))
        assertNotNull(CruiseEnergy.refill(s,frame(panel(1,52,110,174)),step,4000))
        assertEquals(1,s.getInt("refillsUsed"));assertEquals(52,s.getJSONObject("planTransaction").getInt("cost"))
        assertNull(CruiseEnergy.refill(s,frame(panel(2,78,210,122)),step,7000))
        assertEquals(2,s.getInt("refillsUsed"));assertEquals(78,s.getInt("lunacyUsed"));assertEquals(1,s.getInt("planStep"))
    }
    @Test fun changingPriceWaitsWithoutCreatingAnUnconfirmedCharge() {
        val s=JSONObject().put("status","running");val p=panel(1,26,100,200).put("priceText","52")
        val step=CruisePlanSettings(refill=true).withRefillTarget(2).plan().steps.first()
        assertNull(CruiseEnergy.refill(s,frame(p),step,1000));assertFalse(s.has("planTransaction"));assertEquals("running",s.getString("status"))
        assertNull(CruiseEnergy.refill(s,frame(p),step,5000));assertFalse(s.has("planTransaction"));assertEquals("paused",s.getString("status"))
    }
}
