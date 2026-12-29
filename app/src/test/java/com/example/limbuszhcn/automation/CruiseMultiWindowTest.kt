package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusPlayWindow
import com.lody.virtual.client.automation.LimbusResolutionPolicy
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseMultiWindowTest {
    private fun visible()=JSONObject().put("status","observing").put("pid",18).put("generation",7L)
        .put("focused",false).put("privateDisplay",false).put("capturedElapsed",5_000L)
        .put("displayEpoch",19L).put("multiWindowEpoch",19L).put("multiWindowAt",4_880L)
        .put("multiWindowReady",true).put("touchActive",false)

    @Test fun aLiveUnfocusedGameCanRemainInItsOwnTask() {
        val game=visible()
        assertTrue(CruiseFrameLoss.playable(game))
        assertTrue(LimbusPlayWindow.multi(game))
        assertFalse(game.getBoolean("focused"))
        assertFalse(game.getBoolean("privateDisplay"))
        val state=JSONObject().put("status","running").put("startedElapsed",4000)
        assertEquals(CruiseFrameLoss.Result.NONE,CruiseFrameLoss.observe(state,
            CruiseFrameLoss.playable(game),5000,4000,9000,false))
        assertFalse(state.has("takeoverRequested"))
        for ((key,value) in listOf("status" to "paused","pid" to 0,"multiWindowAt" to 3_499L,
            "multiWindowReady" to false,"displayTransition" to true,"truncated" to true,
            "multiWindowEpoch" to 18L,"capturedElapsed" to 8000,"generation" to 0)) {
            assertFalse(key,CruiseFrameLoss.playable(visible().put(key,value)))
        }
        for (key in listOf("multiWindowEpoch","multiWindowAt","multiWindowReady","privateDisplay","pid","displayEpoch")) {
            assertFalse(key,CruiseFrameLoss.playable(visible().also{it.remove(key)}))
        }
    }

    @Test fun normalAndPrivateWindowsKeepTheirOwnReadiness() {
        val bare=JSONObject().put("focused",false).put("privateDisplay",false)
        assertFalse(CruiseFrameLoss.playable(bare))
        assertTrue(CruiseFrameLoss.playable(bare.put("focused",true)))
        assertTrue(CruiseFrameLoss.playable(bare.put("focused",false).put("privateDisplay",true)))
        assertFalse(CruiseFrameLoss.rendering(bare,100))
        assertFalse(CruiseFrameLoss.usableForExplicitResume(visible().put("touchActive",true),true,5000))
        assertFalse(CruiseFrameLoss.usableForExplicitResume(visible().put("displayTransition",true),true,5000))
    }

    @Test fun vendorLandscapeWindowMustAgreeWithThePhysicalRoot() {
        for(w in listOf(2389,2397))assertTrue(LimbusResolutionPolicy.rotatedWindow(w,1440,1440,3200,w,1440))
        assertFalse(LimbusResolutionPolicy.rotatedWindow(3200,1440,1440,3200,3200,1440))
        assertFalse(LimbusResolutionPolicy.rotatedWindow(2397,1440,3200,1440,2397,1440))
        assertFalse(LimbusResolutionPolicy.rotatedWindow(2397,1440,1440,3200,3200,1440))
        assertFalse(LimbusResolutionPolicy.rotatedWindow(1440,2352,1440,3200,1440,2352))
    }

    @Test fun remeasureAnOldBufferWithoutOverridingAValidReducedResolution() {
        val dims=listOf(3200 to 1440,2389 to 1301,2397 to 1301,1280 to 576)
        for((w,h)in dims)for((ow,oh)in dims) {
            assertEquals(ow!=w||oh!=h,LimbusResolutionPolicy.staleWindow(ow,oh,w,h,ow,oh))
            assertFalse(LimbusResolutionPolicy.staleWindow(ow,oh,w,h,w,h))
            for(percent in listOf(50,75)) {
                val (a,b)=LimbusResolutionPolicy.size(w,h,percent)
                assertFalse(LimbusResolutionPolicy.staleWindow(0,0,w,h,a,b))
            }
        }
        assertFalse(LimbusResolutionPolicy.staleWindow(0,0,2397,1301,0,0))
        assertTrue(LimbusResolutionPolicy.staleWindow(0,0,2397,1301,3200,1440))
    }
}
