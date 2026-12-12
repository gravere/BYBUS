package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseShopOcclusionTest {
    @Test fun onlyUnsubmittedNavigationCanCloseADifferentKnownPanel() {
        val panel=JSONObject().put("type",CruiseShopServices.UPGRADE).put("close",19).put("hitOwner",41)
        val base=frame(1000)
        base.raw.getJSONArray("models").put(panel)
        val slot=JSONObject().put("type","Dungeon.Shop.MirrorDungeonShopItemSlot")
            .put("instance",123).put("kind","skillSearch").put("select",20)
        base.raw.getJSONArray("models").put(slot)
        val f=base.copy(controls=listOf(CruiseControl(19,"Shop/Upgrade/Close",emptyList(),12.0,12.0),
            CruiseControl(20,"Shop/Skill",emptyList(),52.0,12.0)))
        val tx=JSONObject().put("kind","skillSearch").put("phase","enter").put("entry",123)
        val evidence=JSONObject().put("centreAncestors",JSONArray(listOf(51,41,31)))
        assertSame(panel,CruiseShopOcclusion.coveringPanel(f,tx,evidence))
        assertNull(CruiseShopOcclusion.coveringPanel(f,tx,null))
        assertNull(CruiseShopOcclusion.coveringPanel(f,tx,JSONObject().put("centreAncestors",JSONArray(listOf(99)))))
        assertNull(CruiseShopOcclusion.coveringPanel(f,JSONObject(tx.toString()).put("phase","sent"),evidence))
        assertNull(CruiseShopOcclusion.coveringPanel(f,JSONObject(tx.toString()).put("kind","enhance"),evidence))
        assertNull(CruiseShopOcclusion.coveringPanel(f,null,evidence))
        val request=pending(f,"Shop/Skill").put("control",20)
        val state=JSONObject().put("status","running").put("shopTransaction",tx).put("pending",request)
        val result=receipt(request).put("occlusionEvidence",evidence)
        assertFalse(CruiseShopOcclusion.rejected(state,f,request,result,1000))
        assertTrue(CruiseReceipts.settle(state,result))
        assertFalse(state.has("shopTransaction"))
        assertTrue(CruiseShopOcclusion.hasRecovery(state,request))
        slot.put("instance",999)
        assertNull(CruiseShopOcclusion.recover(state,f,1010))
        slot.put("instance",123)
        panel.put("hitOwner",51)
        assertNull(CruiseShopOcclusion.recover(state,f,1020))
        panel.put("hitOwner",41)
        assertNull(CruiseShopOcclusion.recover(state.put("planStep",1),f,1030))
        state.put("planStep",0)
        val spend=JSONObject().put("phase","sent")
        assertNull(CruiseShopOcclusion.recover(state.put("shopTransaction",spend),f,1040))
        assertSame(spend,state.remove("shopTransaction"))
        repeat(2) { n ->
            state.remove("planNavigation")
            assertEquals("plan_shop_clear_layer",CruiseShopOcclusion.recover(state,f,1100+n*1000L)?.purpose)
        }
        state.remove("planNavigation")
        assertNull(CruiseShopOcclusion.recover(state,f,4000))
        assertEquals("paused",state.getString("status"))
        f.raw.getJSONArray("models").put(JSONObject().put("type",CruiseShopServices.UPGRADE_CONFIRM))
        assertNull(CruiseShopOcclusion.coveringPanel(f,tx,evidence))
    }
    private val path = "[Canvas]MirrorDungeonShop/[Button]Close"
    private fun frame(at: Long, pid: Int = 7, display: Long = 11L, shop: Boolean = true) =
        CruiseFrame(pid,at,at,500,320,emptyList(),"scene-$at",JSONObject()
            .put("displayEpoch",display).put("models",JSONArray().apply {
                if(shop)put(JSONObject().put("type","Dungeon.Shop.MirrorDungeonShopUIController"))
            }))

    private fun pending(f:CruiseFrame, path:String=this.path, id:String="id-${f.generation}", purpose:String="plan_navigate") =
        JSONObject().put("id",id).put("path",path).put("purpose",purpose)
            .put("pid",f.pid).put("generation",f.generation).put("displayEpoch",f.raw.getLong("displayEpoch"))
            .put("createdAt",f.elapsed)
    private fun receipt(p:JSONObject, attempted:Boolean=false, delivered:Boolean=false) =
        JSONObject().put("id",p.getString("id")).put("reason","occluded")
            .put("attempted",attempted).put("delivered",delivered)
    private fun reject(s:JSONObject,t:Long,path:String=this.path):Boolean {
        val f=frame(t);val p=pending(f,path)
        return CruiseShopOcclusion.rejected(s,f,p,receipt(p),t+500)
    }

    @Test fun repeatedRejectionsSkipOnlyTheUnopenedOptionalSkillSlot() {
        val progress=JSONObject().put("instance",44)
        val state=JSONObject().put("status","running").put("shopProgress",progress)
        for(i in 1..3) {
            val f=frame(1000L*i).copy(controls=listOf(CruiseControl(20,"Shop/Skill",emptyList(),13.0,14.0)))
            val rows=f.raw.getJSONArray("models")
            rows.getJSONObject(0).put("instance",44).put("shopMode",true)
            rows.put(JSONObject().put("type","Dungeon.Shop.MirrorDungeonShopItemSlot")
                .put("instance",123).put("kind","skill").put("select",20))
            val request=pending(f,"Shop/Skill").put("control",20)
            val tx=JSONObject().put("kind","skill").put("phase","enter").put("entry",123)
            state.put("shopTransaction",tx).put("pending",request)
            assertFalse(CruiseShopOcclusion.rejected(state,f,request,receipt(request),i*1000L))
            assertTrue(CruiseReceipts.settle(state,receipt(request)))
            assertEquals(i==3,progress.optBoolean("skillDone_123"))
        }
        assertFalse(state.has("shopTransaction"))
        assertEquals("running",state.getString("status"))
    }

    @Test fun sameShopRoutePausesBeforeAnotherNavigationWithoutClearingResourceJournal() {
        val tx=JSONObject().put("kind","buy").put("phase","sent")
        val s=JSONObject().put("status","running").put("shopTransaction",tx).put("takeoverRequested",true)
        assertFalse(reject(s,1000))
        assertFalse(reject(s,5000))
        assertTrue(reject(s,8000))
        assertEquals("paused",s.getString("status"))
        assertSame(tx,s.getJSONObject("shopTransaction"))
        assertFalse(s.has("takeoverRequested"))
        assertEquals(3,s.getJSONObject(CruiseShopOcclusion.KEY).getInt("attempts"))
    }

    @Test fun duplicatesAndUnprovenNoTouchNeverCount() {
        val s=JSONObject(); val f=frame(1000);val p=pending(f);val r=receipt(p)
        assertFalse(CruiseShopOcclusion.rejected(s,f,p,r,1500))
        assertFalse(CruiseShopOcclusion.rejected(s,f,p,r,1600))
        val next=frame(2000);val later=pending(next)
        assertFalse(CruiseShopOcclusion.rejected(s,next,later,receipt(later,true),2500))
        assertFalse(CruiseShopOcclusion.rejected(s,next,later,receipt(later).apply{remove("attempted")},2600))
        assertEquals(1,s.getJSONObject(CruiseShopOcclusion.KEY).getInt("attempts"))
    }

    @Test fun changedRouteOrDisplayDoesNotInheritTheLimitAndDeliveryClearsIt() {
        val s=JSONObject()
        assertFalse(reject(s,1000))
        assertFalse(reject(s,5000))
        assertFalse(reject(s,8000,"[Canvas]MirrorDungeonShop/[Button]Back"))
        assertEquals(1,s.getJSONObject(CruiseShopOcclusion.KEY).getInt("attempts"))
        val switched=frame(11000,display=12);val p=pending(switched,"[Canvas]MirrorDungeonShop/[Button]Back")
        assertFalse(CruiseShopOcclusion.rejected(s,switched,p,receipt(p),11300))
        assertEquals(1,s.getJSONObject(CruiseShopOcclusion.KEY).getInt("attempts"))
        assertFalse(CruiseShopOcclusion.rejected(s,switched,p,receipt(p,true,true),11400))
        assertFalse(s.has(CruiseShopOcclusion.KEY))
    }

    @Test fun onlyShopNavigationInStableCurrentSceneCounts() {
        val s=JSONObject();val noShop=frame(1000,shop=false);val p=pending(noShop)
        assertFalse(CruiseShopOcclusion.rejected(s,noShop,p,receipt(p),1200))
        val f=frame(2000);val buy=pending(f,purpose="plan_shop_buy")
        assertFalse(CruiseShopOcclusion.rejected(s,f,buy,receipt(buy),2200))
        val nav=pending(f);f.raw.put("displayTransition",true)
        assertFalse(CruiseShopOcclusion.rejected(s,f,nav,receipt(nav),2300))
        f.raw.put("displayTransition",false).put("battle",JSONObject().put("active",true))
        assertFalse(CruiseShopOcclusion.rejected(s,f,nav,receipt(nav),2400))
        assertFalse(s.has(CruiseShopOcclusion.KEY))
    }

    @Test fun exportedEvidenceDoesNotContainPrivatePathOrUnrecognizedValues() {
        val f=frame(1000);val p=pending(f,"[Canvas]MirrorDungeonShop/[Button]privatePlayerName")
        val s=JSONObject(); val r=receipt(p).put("occlusionEvidence",JSONObject()
            .put("generation",1000).put("hitCategory","shop").put("hitPart","blockedPlayerName")
            .put("targetRawPath","privatePlayerName").put("hittableKnown",true).put("hittable",false))
        assertFalse(CruiseShopOcclusion.rejected(s,f,p,r,1500))
        val report=CruiseDiagnostics.snapshot(s,f.raw,null,r,1500)
        val evidence=report.getJSONObject("shopOcclusion").getJSONObject("evidence")
        assertEquals("shop",evidence.getString("hitCategory"))
        assertFalse(evidence.has("hitPart")); assertFalse(evidence.getBoolean("hittable"))
        assertFalse(report.toString().contains("privatePlayerName"))
        assertFalse(report.toString().contains("blockedPlayerName"))
    }
}
