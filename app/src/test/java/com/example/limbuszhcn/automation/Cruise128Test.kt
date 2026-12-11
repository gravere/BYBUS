package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Cruise128Test {
    private val panelType="MainUI.MirrorDungeonRewardPopup_Season4"
    private val expected="确认消耗 5 个模块并领取本轮奖励？"
    private val root="[Canvas]RatioMainUI/[Rect]PopupRoot/TextOkPopup_Canvas Variant(Clone)/PanelGroup/PopupBase/Container/[Rect]Buttons"
    private val resources=JSONObject().put("type","Cruise.UserResources").put("modules",40)
    private val step=AutomationStep(AutomationJob.Mirror,1,JSONObject().put("hard",false)
        .put("saveRewards",false).put("weeklyBonus",0))
    private fun reward()=JSONObject().put("type",panelType).put("instance",20)
        .put("hard",false).put("cleared",true).put("selectedBonus",0).put("rewardBonus",0)
        .put("remainingBonus",0).put("moduleCost",5).put("starlightCost",0)
        .put("confirmable",true).put("confirm",1).put("receiveExpectedText",expected)
    private fun prompt()=JSONObject().put("type","MainUI.TextOkUIPopup").put("instance",32)
        .put("confirm",3).put("receive",3).put("cancel",4)
        .put("confirmReachable",true).put("cancelReachable",true).put("hasConfirmAction",true)
        .put("description",expected)
    private fun control(id:Int,path:String)=CruiseControl(id,path,emptyList(),280.0,310.0)
    private fun frame(gen:Long, at:Long, panel:JSONObject, vararg popups:JSONObject)=
        CruiseFrame(7,gen,at,1200,800,listOf(control(1,"UI/Reward/Review"),
            control(3,root+"/[Button]Ok"),control(4,root+"/[Button]Cancel")),"settlement",
            JSONObject().put("models",JSONArray(listOf(panel,resources)+popups)))
    private fun reviewed(panel:JSONObject=reward()):JSONObject {
        val s=JSONObject().put("status","running").put("plan",AutomationPlan(listOf(step),AutomationBudget(40)).json())
        val opened=CruiseMirrorRewards.next(s,frame(3745,3000,panel),step,3000)
        assertEquals("plan_mirror_review",opened?.purpose)
        s.put("lastInput",JSONObject().put("pid",7).put("at",3100).put("generation",3745)
            .put("purpose","plan_mirror_review").put("delivered",true))
        return s
    }

    @Test fun ownerlessExactConfirmationAfterDeliveredReviewIsHandledOnce() {
        val s=reviewed()
        val next=frame(3746,4000,reward(),prompt())
        assertFalse(CruisePopups.next(s,next,4000).handled)
        assertEquals("plan_mirror_receive",CruiseMirrorRewards.next(s,next,step,4000)?.purpose)
        assertEquals("sent",s.getJSONObject("mirrorRewardTx").getString("phase"))
        assertNull(CruiseMirrorRewards.next(s,next,step,5000))
    }

    @Test fun ownedFreshReviewSurvivesLocalizedDescriptionButNeverChangedCostsOrOldReceipt() {
        val popup=prompt().put("confirmationOwner",20).put("description","将消耗5个脑啡肽模块。领取奖励？")
        val next=frame(3746,4000,reward(),popup)
        val s=reviewed()
        assertFalse(CruisePopups.next(s,next,4000).handled)
        assertEquals("plan_mirror_receive",CruiseMirrorRewards.next(s,next,step,4000)?.purpose)
        assertNull(CruiseMirrorRewards.next(s,next,step,5000))
        assertNull(CruiseMirrorRewards.next(reviewed(),frame(3746,4000,reward().put("moduleCost",6),popup),step,4000))
        assertNull(CruiseMirrorRewards.next(reviewed(),frame(3746,4000,reward(),
            JSONObject(popup.toString()).put("confirmationOwner",21)),step,4000))
        assertNull(CruiseMirrorRewards.next(reviewed(),next.copy(elapsed=130000),step,130000))
        assertNull(CruiseMirrorRewards.next(reviewed().apply{getJSONObject("lastInput").put("delivered",false)},next,step,4000))
    }

    @Test fun unknownPopupDuringReviewIsNotCancelledOrConfirmed() {
        val s=reviewed()
        val next=frame(3746,4000,reward(),prompt().apply{remove("description")})
        assertFalse(CruisePopups.next(s,next,4000).handled)
        assertNull(CruiseMirrorRewards.next(s,next,step,4000))
        assertEquals("review",s.getJSONObject("mirrorRewardTx").getString("phase"))
        assertTrue(s.optString("label").contains("无法核对领奖确认框"))
        assertNull(CruiseMirrorRewards.next(s,next,step,130000))
        assertEquals("paused",s.getString("status"))
    }

    @Test fun refusesDifferentOwnersTextsFramesReceiptsAndTouch() {
        val standard=frame(3746,4000,reward(),prompt())
        val changed=listOf(
            frame(3746,4000,reward(),prompt().put("confirmationOwner",99)),
            frame(3746,4000,reward(),prompt().put("description","丢弃奖励？")),
            frame(3746,4000,reward().put("instance",22),prompt()),
            frame(3746,4000,reward().put("moduleCost",6),prompt()),
            frame(3746,4000,reward(),prompt(),prompt().put("instance",33)),
            standard.copy(pid=8), standard.copy(generation=3745),
            standard.copy(raw=JSONObject(standard.raw.toString()).put("lastUserInput",JSONObject().put("at",3800))),
            standard.copy(controls=listOf(control(3,root+"/[Button]Ok"),control(4,"UI/other/[Button]Cancel")))
        )
        changed.forEach{assertNull(CruiseMirrorRewards.next(reviewed(),it,step,4000))}
        val noReceipt=reviewed().apply{getJSONObject("lastInput").put("delivered",false)}
        assertNull(CruiseMirrorRewards.next(noReceipt,standard,step,4000))
    }

    @Test fun englishCaptionNeitherBlocksRewardNorAuthorizesTerminateExploration() {
        val s = reviewed()
        val reward = reward()
        val valid = frame(3746, 4000, reward, prompt())
        val mixedLabels = valid.controls.map {
            when (it.id) {
                3 -> it.copy(labels = listOf("Confirm"))
                4 -> it.copy(labels = listOf("取消"))
                else -> it
            }
        }
        val unrelated = frame(3746, 4000, reward, prompt().put("description", "要终止迷宫探索吗?"))
            .copy(controls = mixedLabels)
        assertNull(CruiseMirrorRewards.next(reviewed(), unrelated, step, 4000))
        assertEquals("plan_mirror_receive", CruiseMirrorRewards.next(
            s, valid.copy(controls = mixedLabels), step, 4000
        )?.purpose)
    }

    @Test fun duplicateNavigationDoesNotMarkConfirmationSubmitted() {
        val s=reviewed()
        s.put("planNavigation",JSONObject().put("scene","settlement").put("id",3).put("at",3900))
        assertNull(CruiseMirrorRewards.next(s,frame(3746,4000,reward(),prompt()),step,4000))
        assertEquals("review",s.getJSONObject("mirrorRewardTx").getString("phase"))
    }
}
