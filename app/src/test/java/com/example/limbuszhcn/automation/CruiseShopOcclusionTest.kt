package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseShopOcclusionTest {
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
