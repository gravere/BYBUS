package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Cruise244Test {
    private fun model(type:String)=JSONObject().put("type",type)
    private fun frame(now:Long,vararg models:JSONObject)=CruiseFrame(17,now,now,1200,800,
        (1..8).map{CruiseControl(it,"Canvas/$it",emptyList(),100.0*it,100.0)},
        "shop",JSONObject().put("models",JSONArray(models.toList())))
    private fun state()=JSONObject().put("status","running")
    private fun handle(s:JSONObject,f:CruiseFrame,now:Long):CruisePopups.Decision {
        val decision=CruisePopups.next(s,f,now)
        CruisePopups.holdNavigationClock(s,decision.handled,now)
        return decision
    }
    private fun network()=model("NetworkingUI").put("connecting",true)

    @Test fun reconnectTimeDoesNotExpireTheOriginalActionOrPermitADuplicate() {
        var s=state();val f=frame(1000)
        assertNotNull(CruisePlanRunner.send(s,f,f.controls.first(),"打开商店",1000))
        assertTrue(handle(s,frame(5000,network()),5000).handled)
        assertTrue(handle(s,frame(95000,network()),95000).handled)
        s=JSONObject(s.toString())
        assertFalse(handle(s,frame(105000),105000).handled)
        assertNull(CruisePlanRunner.send(s,frame(170000),f.controls.first(),"打开商店",170000))
        assertEquals("running",s.getString("status"))
        assertEquals(69000L,CruiseWaitClock.elapsed(s,1000,170000))
        assertEquals(101000L,s.getJSONObject("planNavigation").getLong("at"))
        val stalled=JSONObject(s.toString())
        assertNull(CruisePlanRunner.send(stalled,frame(221001),f.controls.first(),"打开商店",221001))
        assertEquals("recovering",stalled.getString("status"));assertTrue(stalled.getBoolean("takeoverRequested"))
        // A new page is used immediately, without waiting for the old deadline.
        assertNotNull(CruisePlanRunner.send(s,frame(170001).copy(scene="next"),f.controls[1],"下一步",170001))
    }
    @Test fun stalledNavigationStillHasABoundedDeadline() {
        val s=state();val f=frame(1000)
        CruisePlanRunner.send(s,f,f.controls.first(),"打开商店",1000)
        assertNull(CruisePlanRunner.send(s,frame(120000),f.controls.first(),"打开商店",120000))
        assertEquals("running",s.getString("status"))
        assertNull(CruisePlanRunner.send(s,frame(121001),f.controls.first(),"打开商店",121001))
        assertEquals("recovering",s.getString("status"));assertTrue(s.getBoolean("takeoverRequested"))
    }
    @Test fun clockCreditsOnlyOverlappingNetworkPeriodsAndSurvivesPersistence() {
        var s=state()
        CruiseWaitClock.observe(s,true,100);CruiseWaitClock.observe(s,false,200)
        CruiseWaitClock.observe(s,true,300);CruiseWaitClock.observe(s,true,350)
        s=JSONObject(s.toString())
        assertEquals(100L,CruiseWaitClock.elapsed(s,150,450))
        CruiseWaitClock.observe(s,false,500)
        assertEquals(200L,CruiseWaitClock.elapsed(s,150,600))
        assertEquals(0L,CruiseWaitClock.elapsed(s,700,600))
        assertEquals(0L,CruiseWaitClock.elapsed(s,-1,600))
        repeat(70){CruiseWaitClock.observe(s,true,1000L+it*10);CruiseWaitClock.observe(s,false,1005L+it*10)}
        assertEquals(64,s.getJSONObject("networkWaitClock").getJSONArray("spans").length())
        assertTrue(CruiseWaitClock.elapsed(s,0,2000)>=0)
    }
    @Test fun malformedAndOverlappingSavedClockCannotCreditTimeTwice() {
        val s=state().put("networkWaitClock",JSONObject().put("spans",JSONArray()
            .put(JSONArray(listOf(-1,400))).put(JSONArray(listOf(100,300)))
            .put(JSONArray(listOf(200,400))).put(JSONArray(listOf(400,9000)))))
        assertEquals(200L,CruiseWaitClock.elapsed(s,0,500))
    }
    @Test fun transientGiftPopupOverlapWaitsAndThenClosesTheConfirmedAcquisition() {
        val popup=model("MainUI.EgoGiftPopup").put("instance",40).put("acquired",true).put("index",1).put("close",7)
        val tx=JSONObject().put("phase","sent").put("kind","buy").put("gift",9001)
        val s=state().put("shopTransaction",tx)
        assertNull(CruiseMirrorScenes.giftNotice(s,frame(1000,popup,popup),1000))
        assertNull(CruiseMirrorScenes.giftNotice(s,frame(61000,popup,popup),61000))
        assertEquals("running",s.getString("status"))
        assertNull(CruiseMirrorScenes.giftNotice(s,frame(62000,popup),62000))
        assertEquals(7,CruiseMirrorScenes.giftNotice(s,frame(63300,popup),63300)?.control?.id)
        assertEquals("sent",tx.getString("phase"));assertEquals(9001,tx.getInt("gift"))
        assertFalse(s.has("planWait"))
        val details=state()
        assertEquals(7,CruiseMirrorScenes.giftNotice(details,frame(70000,popup.put("acquired",false)),70000)?.control?.id)
        assertEquals("running",details.getString("status"))
    }
    @Test fun incompleteGiftDataWaitsButNeverClosesAnUnknownPopupForever() {
        val popup=model("MainUI.EgoGiftPopup").put("close",7)
        val s=state()
        assertNull(CruiseMirrorScenes.giftNotice(s,frame(1000,popup),1000))
        assertNull(CruiseMirrorScenes.giftNotice(s,frame(90000,popup),90000))
        assertEquals("running",s.getString("status"))
        assertNull(CruiseMirrorScenes.giftNotice(s,frame(121001,popup),121001))
        assertEquals("paused",s.getString("status"))
    }
    private fun shop(balance:Int,level:Int=0)=model("Dungeon.Shop.MirrorDungeonShopUIController")
        .put("cost",balance).put("inventory",JSONArray().put(JSONObject().put("gift",9001).put("upgrade",level)))
    private fun upgradePanel()=model(CruiseShopServices.UPGRADE).put("gift",9001).put("close",5).put("upgrade",2)
    private fun upgradeSlot()=model(CruiseShopServices.UPGRADE_SLOT).put("gift",9001).put("upgrade",0).put("maximum",2)
    private fun confirmation(balance:Int)=model(CruiseShopServices.UPGRADE_CONFIRM).put("gift",9001).put("upgrade",0)
        .put("target",1).put("beforeCost",balance).put("afterCost",balance-60).put("confirm",3).put("close",6)
        .put("levels",JSONArray().put(JSONObject().put("level",2).put("select",4)))
    private fun tx()=JSONObject().put("kind","enhance").put("phase","selected").put("gift",9001).put("at",1000)
    @Test fun insufficientFundsCancelBeforeTryingADisabledHigherLevel() {
        val strategy=MirrorStrategy(reserve=100,shop=CruiseShopOptions(enhance=true,targetLevel=2))
        val tx=tx();val s=state().put("shopTransaction",tx)
        val f=frame(3000,upgradePanel(),upgradeSlot(),confirmation(102)).copy(controls=frame(3000).controls.filter{it.id!=4})
        assertEquals(6,CruiseShopServices.pending(s,f,strategy,JSONObject(),shop(102),tx,3000).action?.control?.id)
        assertEquals("cancel",tx.getString("phase"));assertFalse(tx.has("price"))
        assertEquals("running",s.getString("status"))
    }
    @Test fun explicitDisabledTargetIsSkippedButAnAbsentControlWaitsForLoading() {
        val strategy=MirrorStrategy(reserve=0,shop=CruiseShopOptions(enhance=true,targetLevel=2))
        val tx=tx();val s=state().put("shopTransaction",tx)
        val f=frame(3000,upgradePanel(),upgradeSlot(),confirmation(1000)).copy(controls=frame(3000).controls.filter{it.id!=4})
        assertNull(CruiseShopServices.pending(s,f,strategy,JSONObject(),shop(1000),tx,3000).action)
        assertEquals("selected",tx.getString("phase"))
        f.raw.put("controls",JSONArray().put(JSONObject().put("id",4).put("enabled",false)))
        assertEquals(6,CruiseShopServices.pending(s,f,strategy,JSONObject(),shop(1000),tx,4000).action?.control?.id)
        assertEquals("cancel",tx.getString("phase"))
    }
    @Test fun lateEnhancementReceiptCountsOnceWithoutResubmitting() {
        val tx=tx().put("phase","sent").put("before",1000).put("price",60).put("target",1).put("generation",1)
        var s=state().put("shopTransaction",tx);val p=JSONObject()
        val strategy=MirrorStrategy(shop=CruiseShopOptions(enhance=true,targetLevel=1,maxEnhancements=1))
        handle(s,frame(5000,network()),5000)
        handle(s,frame(105000),105000)
        s=JSONObject(s.toString());val restored=s.getJSONObject("shopTransaction")
        assertNull(CruiseShopServices.pending(s,frame(150000,upgradePanel(),upgradeSlot(),confirmation(1000)),
            strategy,p,shop(1000),restored,150000).action)
        assertEquals("running",s.getString("status"));assertEquals("sent",restored.getString("phase"))
        assertEquals(0,p.optInt("spent"))
        CruiseShopServices.pending(s,frame(151000,upgradePanel(),upgradeSlot().put("upgrade",1)),strategy,p,shop(940,1),restored,151000)
        assertEquals(1,p.getInt("enhanced"));assertEquals(60,p.getInt("spent"))
        CruiseShopServices.pending(s,frame(152000,upgradePanel()),strategy,p,shop(940,1),restored,152000)
        assertEquals(1,p.getInt("enhanced"));assertEquals(60,p.getInt("spent"))
    }
    @Test fun restartRebuildsOnlyUnsubmittedShopSelectionAtTheSameSavedVisit() {
        val p=JSONObject().put("key","12:0:5:1:0:80")
        val s=state().put("shopVisit","0:5:1:0")
        val current=shop(102).put("instance",90).put("shopMode",true)
        val run=model("Dungeon.Mirror.MirrorDungeonUIManager").put("running",true).put("floor",0)
        val node=model("Dungeon.Mirror.Map.UI.MirrorDungeonNodeUI").put("sector",5).put("room",1)
            .put("visited",true).put("next",true).put("encounterName","MIRROR_SHOP")
        val f=frame(1000,current,run,node)
        val tx=tx().put("before",162).put("price",60)
        assertTrue(CruiseShop.canRestartServiceSelection(s,f,p,current,tx))
        tx.put("phase","sent")
        assertFalse(CruiseShop.canRestartServiceSelection(s,f,p,current,tx))
        tx.put("phase","selected");node.put("room",2)
        assertFalse(CruiseShop.canRestartServiceSelection(s,f,p,current,tx))
    }
}
