package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseShopScrollTest {
    @Test fun rewindBeforeSkillEntryThenOpenOnlyWhenTheCorrectButtonIsVisible() {
        val s=JSONObject().put("status","running")
        val progress=JSONObject()
        val strategy=MirrorStrategy(shop=CruiseShopOptions(skillExchange=SkillExchange.OneToTwo,skillPersonalities=listOf(10103)))
        val store=shop().put("scrollPosition",.15)
        val row=JSONObject().put("instance",42).put("kind","skill").put("clickable",true).put("select",91)
            .put("personality",10103).put("centerX",2000).put("centerY",30)
        val f=frame().let{it.copy(controls=it.controls+CruiseControl(91,"Shop/Skill",emptyList(),100.0,80.0))}
        val rewind=CruiseShopServices.begin(s,f,strategy,progress,store,listOf(row),1000)?.action
        assertEquals("plan_scroll_shop",rewind?.purpose)
        assertTrue(rewind!!.dragY>0)
        assertFalse(s.has("shopTransaction"))
        assertNull(CruiseShopServices.begin(s,f,strategy,progress,store,listOf(row),1300)?.action)
        store.put("scrollPosition",1.0)
        assertEquals(91,CruiseShopServices.begin(s,f.copy(elapsed=2400),strategy,progress,store,listOf(row),2400)?.action?.control?.id)
        assertEquals("enter",s.getJSONObject("shopTransaction").getString("phase"))
    }
    @Test fun skillListOwnsOffscreenButtonAndStopsIfGestureDoesNotMoveIt() {
        val s=JSONObject().put("status","running")
        val p=JSONObject()
        val item=JSONObject().put("instance",42).put("centerY",120)
        val store=shop().put("skillViewport",shop().put("scrollPosition",.2).put("entries",JSONArray().put(42)))
        val start=CruiseShopScroll.prepareSkill(s,frame(),p,store,item,1000)
        assertTrue(start!!.action!!.dragY>0)
        for(t in 1..3)CruiseShopScroll.prepareSkill(s,frame(at=1000L+t*2000),p,store,item,1000L+t*2000)
        assertTrue(p.optBoolean("skillDone_42"))
        assertFalse(s.has("shopTransaction"))
        assertEquals("running",s.optString("status"))
    }
    private fun frame(w:Int=3200,h:Int=1440,at:Long=1000)=CruiseFrame(1,at,at,w,h,
        listOf(CruiseControl(80,"Shop/List",emptyList(),w*.68,h*.52,"shop_scroll")),"shop",JSONObject())
    private fun shop(w:Int=3200,h:Int=1440)=JSONObject().put("type","Dungeon.Shop.MirrorDungeonShopUIController")
        .put("instance",10).put("cost",837).put("productViewportRequired",true).put("scroll",80)
        .put("scrollLeft",w*.4).put("scrollRight",w*.92).put("scrollTop",h*.24).put("scrollBottom",h*.8)
        .put("scrollPosition",1.0)
    private fun product(w:Int=3200,h:Int=1440)=JSONObject().put("type","Dungeon.Shop.MirrorDungeonShopItemSlot")
        .put("instance",90).put("gift",9104).put("kind","gift").put("select",91).put("sold",false)
        .put("clickable",true).put("price",246).put("keyword","Combustion").put("tier",3)
        .put("centerX",w*.728).put("centerY",h*.868)
    @Test fun clippedProductScrollsBeforeOpeningAPurchaseOnPhoneAndTablet() {
        for((w,h) in listOf(3200 to 1440,3096 to 2064,1920 to 1080)) {
            val s=JSONObject().put("status","running");val p=JSONObject();val f=frame(w,h)
            val action=CruiseShopScroll.reveal(s,f,p,shop(w,h),product(w,h),1000)!!.action!!
            assertEquals("plan_scroll_shop",action.purpose);assertTrue(action.dragY<0)
            assertTrue(action.control.y+action.dragY*h>h*.24)
            assertTrue(action.control.y+action.dragY*h<h*.8)
            assertFalse(s.has("shopTransaction"))
        }
    }
    @Test fun aProductOutsideTheScreenIsNotSilentlySkippedOrPurchased() {
        val s=JSONObject().put("status","running");val p=product().put("centerY",1800)
        val f=frame().copy(raw=JSONObject().put("models",JSONArray().put(shop()).put(p)))
        val action=CruiseShop.next(s,f,MirrorStrategy(system=MirrorSystem.Burn,buy=true),1000)
        assertEquals("plan_scroll_shop",action?.purpose);assertFalse(s.has("shopTransaction"))
    }
    @Test fun visibleProductProceedsImmediatelyButMissingViewportWaits() {
        val s=JSONObject().put("status","running");val p=JSONObject();val f=frame()
        assertNull(CruiseShopScroll.reveal(s,f,p,shop(),product().put("centerY",700),1000))
        val unknown=shop().apply{remove("scrollTop")}
        assertNull(CruiseShopScroll.reveal(s,f,p,unknown,product(),2000)!!.action)
        assertFalse(s.has("shopTransaction"));assertEquals("running",s.getString("status"))
    }
    @Test fun unmovedListWaitsForDeliveryAndFreshGeometryThenStopsAfterTwoRetries() {
        val s=JSONObject().put("status","running");val p=JSONObject();val panel=shop();val item=product()
        assertNotNull(CruiseShopScroll.reveal(s,frame(),p,panel,item,1000)!!.action)
        assertNull(CruiseShopScroll.reveal(s,frame(at=1000),p,panel,item,3000)!!.action)
        for(i in 1..3) {
            val previous=p.getJSONObject("productScroll").getLong("at")
            s.put("lastInput",JSONObject().put("purpose","plan_scroll_shop").put("delivered",true).put("at",previous+100))
            val now=previous+2500
            val next=CruiseShopScroll.reveal(s,frame(at=now),p,panel,item,now)!!.action
            if(i<3)assertNotNull(next) else assertNull(next)
        }
        assertEquals("paused",s.getString("status"));assertFalse(s.has("shopTransaction"))
    }
    @Test fun postScrollPositionAndProductAreReadBackBeforeOpening() {
        val s=JSONObject().put("status","running");val p=JSONObject();val panel=shop();val item=product()
        assertNotNull(CruiseShopScroll.reveal(s,frame(),p,panel,item,1000)!!.action)
        panel.put("scrollPosition",.6);item.put("centerY",750)
        assertNull(CruiseShopScroll.reveal(s,frame(at=3000),p,panel,item,3000));assertFalse(p.has("productScroll"))
    }
    @Test fun restartingTheSameShopKeepsSettledRefreshAndSpendingWithoutAPendingPurchase() {
        val p=JSONObject().put("key","99:3:5:1:0:8").put("spent",100).put("keywordRefresh",1).put("bought",2).put("healDone",true)
        val s=JSONObject().put("status","running").put("shopVisit","3:5:1:0").put("shopProgress",p)
        val run=JSONObject().put("type","Dungeon.Mirror.MirrorDungeonUIManager").put("running",true).put("floor",3)
        val node=JSONObject().put("type","Dungeon.Mirror.Map.UI.MirrorDungeonNodeUI").put("sector",5).put("room",1)
            .put("visited",true).put("next",true).put("encounterName","MIRROR_SHOP")
        val f=frame().copy(raw=JSONObject().put("models",JSONArray().put(shop().put("shopMode",true)).put(run).put(node)))
        CruiseShop.next(s,f,MirrorStrategy(buy=false,fusion=FusionPolicy.Off,shop=CruiseShopOptions(enhance=false,heal=false)),2000)
        val actual=s.getJSONObject("shopProgress")
        assertEquals("1:3:5:1:0:10",actual.getString("key"))
        assertEquals(100,actual.getInt("spent"));assertEquals(1,actual.getInt("keywordRefresh"));assertEquals(2,actual.getInt("bought"))
    }
}
