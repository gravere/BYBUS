package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseFusionScrollTest {
    private fun frame(width:Int=1200,height:Int=800)=CruiseFrame(1,2,1000,width,height,
        listOf(CruiseControl(80,"Shop/Fusion/List",emptyList(),width*.68,height*.48,"fusion_scroll")),"shop",JSONObject())
    private fun panel(width:Int=1200,height:Int=800)=JSONObject().put("scroll",80)
        .put("scrollLeft",width*.5).put("scrollRight",width*.9).put("scrollTop",height*.30).put("scrollBottom",height*.66)
        .put("scrollPosition",.6)
    private fun material(x:Double,y:Double)=JSONObject().put("gift",9079).put("centerX",x).put("centerY",y)

    @Test fun materialBelowClippedViewportScrollsWithinTheListAtPhoneAndTabletSizes() {
        for((w,h)in listOf(1200 to 800,3096 to 2064,2400 to 1080)) {
            val s=JSONObject().put("status","running");val tx=JSONObject();val f=frame(w,h)
            val action=CruiseFusionScroll.reveal(s,f,tx,panel(w,h),material(w*.65,h*.8),1000)?.action
            assertNotNull(action);assertEquals("plan_scroll_fusion",action!!.purpose)
            assertTrue(action.dragY<0);assertTrue(action.control.y+action.dragY*h>h*.30)
            assertTrue(action.control.y+action.dragY*h<h*.66)
        }
    }
    @Test fun visibleMaterialIsNotScrolledAndUnknownGeometryDoesNotTap() {
        val s=JSONObject().put("status","running");val tx=JSONObject()
        assertNull(CruiseFusionScroll.reveal(s,frame(),tx,panel(),material(800.0,400.0),1000))
        val unknown=CruiseFusionScroll.reveal(s,frame(),tx,JSONObject().put("scroll",80),material(800.0,700.0),1000)
        assertNotNull(unknown);assertNull(unknown!!.action)
    }
    @Test fun freshScrollPositionAllowsNextDragButUnmovedListDoesNotLoop() {
        val s=JSONObject().put("status","running");val tx=JSONObject();val p=panel();val m=material(800.0,760.0)
        assertNotNull(CruiseFusionScroll.reveal(s,frame(),tx,p,m,1000)?.action)
        assertNull(CruiseFusionScroll.reveal(s,frame(),tx,p,m,3000)?.action)
        p.put("scrollPosition",.3)
        assertNotNull(CruiseFusionScroll.reveal(s,frame(),tx,p,m,5000)?.action)
        assertNull(CruiseFusionScroll.reveal(s,frame(),tx,p,m,18000)?.action)
        assertEquals("recovering",s.optString("status"));assertTrue(s.getBoolean("takeoverRequested"))
    }
    @Test fun scrollAtItsEndCannotBecomeAHiddenMaterialTap() {
        val s=JSONObject().put("status","running")
        val step=CruiseFusionScroll.reveal(s,frame(),JSONObject(),panel().put("scrollPosition",0),material(800.0,700.0),1000)
        assertNotNull(step);assertNull(step!!.action);assertEquals("paused",s.optString("status"))
    }
}
