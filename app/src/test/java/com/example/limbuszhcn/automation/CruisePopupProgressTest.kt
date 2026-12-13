package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruisePopupProgressTest {
    private fun model(type:String,id:Int)=JSONObject().put("type",type).put("instance",id)
    private fun frame(at:Long,vararg models:JSONObject)=CruiseFrame(99,at,at,1200,800,
        listOf(CruiseControl(7,"Canvas/EgoGiftInfoPopup/btn_cancel",emptyList(),400.0,600.0),
            CruiseControl(8,"Canvas/NetworkingUI/Retry",emptyList(),400.0,550.0)),
        "scene",JSONObject().put("models",JSONArray(models.toList())))

    @Test fun disabledBackgroundRetryKeepsWatchingFreshFramesWithoutPressingQuit() {
        val s=JSONObject().put("status","running")
        val m=model("NetworkingUI",7).put("errorActive",true).put("retryEnabled",false)
            .put("retryReachable",false).put("autoQuit",false)
        fun next(at:Long):CruisePopups.Decision {
            val f=frame(at,m)
            f.raw.put("privateDisplay",true).put("displayLastFrameElapsed",at-100)
            return CruisePopups.next(s,f,at)
        }
        assertNull(next(1000).action)
        assertNull(next(122000).action)
        assertEquals(0,s.getJSONObject("popupNetwork").getInt("attempts"))
        assertEquals("running",s.getString("status"))
        m.put("retry",8).put("retryReachable",true)
        assertNull(next(124000).action)
        m.put("retryEnabled",true)
        assertEquals(8,next(125000).action?.control?.id)
    }

    private fun gift(index:Int)=model("MainUI.EgoGiftPopup",45).put("acquired",true)
        .put("index",index).put("name","Gift $index").put("close",7).put("closeReachable",true)

    @Test fun distinctAwardsDoNotShareRetryBudgetsEvenAcross128Notices() {
        val s=JSONObject().put("status","running").put("giftNotices",128)
        for(i in 0..140) {
            val at=1000+i*4000L
            assertNull(CruiseMirrorScenes.giftNotice(s,frame(at,gift(i)),at))
            assertEquals(7,CruiseMirrorScenes.giftNotice(s,frame(at+1400,gift(i)),at+1400)?.control?.id)
        }
        assertEquals("running",s.getString("status"))
        assertEquals(1,s.getJSONObject("giftNoticeState").getInt("attempts"))
    }

    @Test fun stuckAwardRetriesOnlyAfterFreshFrameAndPausesAfterThreeAttempts() {
        val s=JSONObject().put("status","running")
        val p=gift(1)
        assertNull(CruiseMirrorScenes.giftNotice(s,frame(1000,p),1000))
        val first=frame(2500,p)
        assertEquals(7,CruiseMirrorScenes.giftNotice(s,first,2500)?.control?.id)
        assertNull(CruiseMirrorScenes.giftNotice(s,first,10_700))
        assertEquals(7,CruiseMirrorScenes.giftNotice(s,frame(11_000,p),11_000)?.control?.id)
        assertEquals(7,CruiseMirrorScenes.giftNotice(s,frame(20_000,p),20_000)?.control?.id)
        assertNull(CruiseMirrorScenes.giftNotice(s,frame(29_000,p),29_000))
        assertEquals("paused",s.getString("status"))
        CruisePopups.resumed(s,30_000)
        assertFalse(s.has("giftNoticeState"))
    }

    @Test fun coveredGiftDoesNotConcealForegroundConfirmation() {
        val s=JSONObject()
        val background=gift(1).put("closeReachable",false)
        val front=gift(8)
        assertNull(CruiseMirrorScenes.giftNotice(s,frame(1000,background,front),1000))
        assertEquals(7,CruiseMirrorScenes.giftNotice(s,frame(2500,background,front),2500)?.control?.id)
        assertNull(CruiseMirrorScenes.giftNotice(JSONObject(),frame(2600,background),2600))
    }

    @Test fun networkSelectsOnlyUniqueReachableRetryAbovePooledPanels() {
        val inactive=model("NetworkingUI",1)
        val connecting=model("NetworkingUI",2).put("connecting",true)
        val active=model("NetworkingUI",3).put("errorActive",true).put("retry",8).put("retryReachable",true)
        assertEquals(8,CruisePopups.next(JSONObject(),frame(1000,inactive,connecting,active),1000).action?.control?.id)
        val s=JSONObject()
        val other=model("NetworkingUI",4).put("errorActive",true).put("retry",7).put("retryReachable",true)
        assertNull(CruisePopups.next(s,frame(1000,active,other),1000).action)
        assertNull(CruisePopups.next(s,frame(14_000,active,other),14_000).action)
        assertEquals("paused",s.getString("status"))
    }

    @Test fun typedKeywordTriggerDoesNotRequireASelectableCloseButton() {
        val check=frame(1000)
        val trigger=CruiseControl(9,"Canvas/BuffKeywordToolTipUIPopup/[Trigger]Outside",emptyList(),
            400.0,500.0,"mirror_gift_keyword_dismiss")
        assertEquals(9,CruiseMirrorScenes.startingGiftKeywordClose(check.copy(controls=listOf(trigger)))?.id)
        assertNull(CruiseMirrorScenes.startingGiftKeywordClose(
            check.copy(controls=listOf(trigger.copy(role="")))))
        assertNull(CruiseMirrorScenes.startingGiftKeywordClose(
            check.copy(controls=listOf(trigger,trigger.copy(id=10)))))
    }

    @Test fun categoryOpeningDismissesVisibleKeywordBeforeSelectingNextCard() {
        val tooltip=CruiseControl(9,"Canvas/BuffKeywordToolTipUIPopup/[Trigger]Outside",emptyList(),
            400.0,500.0,"mirror_gift_keyword_dismiss")
        val frame=frame(3500).copy(controls=listOf(tooltip))
        val panel=model("MainUI.SelectEgoGiftCategorySetUIPanel",10).put("keyword","Sinking")
            .put("maximum",2).put("selectedCount",1)
        val action=CruiseTeamChoices.opening(JSONObject(),frame,panel,MirrorStrategy(),3500)
        assertEquals(9,action?.control?.id)
        assertEquals("plan_notice",action?.purpose)
    }

    @Test fun onlyReachableKeywordOverlayCloseIsEligible() {
        val f=frame(1000).copy(controls=listOf(
            CruiseControl(9,"Canvas/KeywordDescriptionPopup/[Button]Close",emptyList(),400.0,500.0),
            CruiseControl(10,"Canvas/Shop/[Button]Close",emptyList(),440.0,500.0)))
        f.raw.put("controls",JSONArray().put(JSONObject().put("id",9).put("navigationReachable",true))
            .put(JSONObject().put("id",10).put("navigationReachable",true)))
        assertEquals(9,CruiseMirrorScenes.startingGiftKeywordClose(f)?.id)
        f.raw.optJSONArray("controls").getJSONObject(0).put("navigationReachable",false)
        assertNull(CruiseMirrorScenes.startingGiftKeywordClose(f))
    }
}
