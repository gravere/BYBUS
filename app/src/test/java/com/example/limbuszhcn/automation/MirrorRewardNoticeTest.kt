package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MirrorRewardNoticeTest {
    private val base = "[Canvas]RatioMainUI/[Rect]PopupRoot/"
    private val standard = base + "ElementListPopup(Clone)/MainPanel/Button_TypeA_Ok"
    private val variant = standard.replace("TypeA", "TypeB")
    private val legacy = base + "ElementListUIPopup(Clone)/Panel/[Button]Confirm"
    private val foreign = base + "ConfirmPurchasePopup(Clone)/MainPanel/Button_TypeA_Ok"
    private val dungeon = "[Canvas]MirrorDungeonPanels/ElementListPopup/MainPanel/Button_TypeA_Ok"
    private val step = CruisePlanSettings(mirror = true, weeklyBonus = 0, saveRewards = false).plan().steps.single()
    private fun control(path: String, id: Int = 3, label: String = "") =
        CruiseControl(id, path, listOf(label), 100.0, 200.0)
    private fun frame(vararg controls: CruiseControl, at: Long = 6000, running: Boolean = false,
                      modules: Int = 35) = CruiseFrame(7, at, at, 1280, 720, controls.toList(),
        controls.joinToString { it.path }, JSONObject()
            .put("models", JSONArray()
                .put(JSONObject().put("type", "Cruise.MirrorSave").put("running", running))
                .put(JSONObject().put("type", "Cruise.UserResources").put("modules", modules)))
            .put("capturedMs", at).put("inventory", JSONObject().put("ready", true)
                .put("session", "7-1").put("sampledAt", at).put("starlight", 250)
                .put("personalityPoints", JSONArray())))
    private fun state(phase: String = "sent", cost: Int = 5) =
        JSONObject().put("status", "running").put("planStep", 0)
            .put("mirrorRewardTx", JSONObject().put("pid", 7).put("at", 4000)
                .put("phase", phase).put("before", 40).put("cost", cost)
                .put("remainingBonus", 1).put("starlightCost", 0).put("starBefore", 250))

    @Test fun futureCurrencyLabelsNeverParticipateInDismissalChoice() {
        for (path in listOf(standard, variant, legacy)) for (label in listOf("", "活动代币", "任意未见过的奖励", "OK")) {
            val s = state()
            val action = CruiseMirrorRewards.next(s, frame(control(path, label = label)), step, 6000)
            assertEquals(path, action?.control?.path)
            assertEquals("plan_mirror_notice", action?.purpose)
            assertEquals("sent", s.getJSONObject("mirrorRewardTx").getString("phase"))
            assertTrue(s.getJSONObject("mirrorRewardTx").getBoolean("observed"))
        }
    }

    @Test fun twoSequentialKnownSheetsOneDismissalEachThenOneLedgerCommit() {
        val s = state()
        assertEquals(standard, CruiseMirrorRewards.next(s, frame(control(standard)), step, 6000)?.control?.path)
        assertNull(CruiseMirrorRewards.next(s, frame(control(standard), at = 6100), step, 6100))
        assertEquals(variant, CruiseMirrorRewards.next(s, frame(control(variant), at = 6500), step, 6500)?.control?.path)
        assertNull(CruiseMirrorRewards.next(s, frame(at = 7000), step, 7000))
        assertEquals(0, s.optInt("modulesUsed"))
        assertNull(CruiseMirrorRewards.next(s, frame(at = 10001), step, 10001))
        assertEquals(1, s.optInt("planStep"))
        assertEquals(5, s.optInt("modulesUsed"))
        assertFalse(s.has("mirrorRewardTx"))
    }

    @Test fun unsubmittedOrUnobservedClaimDoesNotDismissEvenAnExactSheet() {
        val review = state(phase = "review", cost = 0)
        assertNull(CruiseMirrorRewards.next(review, frame(control(standard), modules = 40), step, 6000))
        assertFalse(review.getJSONObject("mirrorRewardTx").optBoolean("observed"))
        for (f in listOf(frame(control(variant), running = true), frame(control(variant), modules = 34))) {
            val sent = state()
            assertNull(CruiseMirrorRewards.next(sent, f, step, 6000))
            assertFalse(sent.getJSONObject("mirrorRewardTx").optBoolean("observed"))
        }
    }

    @Test fun foreignModalAndAmbiguousDismissalCannotBeClickedOrCounted() {
        for (f in listOf(frame(control(foreign)), frame(control(variant), control(foreign,4)),
            frame(control(standard), control(variant,4)),
            frame(control(standard), control(standard.replace("TypeA_Ok", "TypeA_Cancel"),4)),
            frame(control("another/" + legacy)))) {
            assertNull(CruiseMirrorRewardNotices.dismissal(f))
            if (f.controls.first().path.startsWith(base)) {
                val s = state()
                assertNull(CruiseMirrorRewards.next(s, f, step, 6000))
                assertFalse(s.getJSONObject("mirrorRewardTx").has("clearSince"))
                assertEquals(0,s.optInt("modulesUsed"))
                assertNull(CruiseMirrorRewards.next(s, f, step, 200000))
                assertEquals("paused",s.optString("status"))
                assertTrue(s.has("mirrorRewardTx"))
            }
        }
    }

    private fun summary(vararg controls:CruiseControl, page:Int=4,last:Int=4):CruiseFrame {
        val f=frame(*controls)
        f.raw.getJSONArray("models").put(JSONObject().put("type",CruiseMirrorSummary.TYPE)
            .put("page",page).put("lastPage",last).put("nextAvailable",page<last)
            .put("instance",31).put("confirm",71).put("next",72))
        return f
    }

    private fun ownedDungeonReceipt(f: CruiseFrame, confirm: Int = 3): CruiseFrame = f.also {
        it.raw.getJSONArray("models").put(JSONObject().put("type","ElementListUIPopup")
            .put("instance",56).put("confirm",confirm)
            .put("root",JSONArray(listOf("[Canvas]MirrorDungeonPanels","ElementListPopup"))))
    }

    @Test fun dungeonReceiptRequiresActualOwnerAndDoesNotCollapseOtherCanvas() {
        assertNull(CruiseMirrorRewardNotices.dismissal(frame(control(dungeon))))
        assertNull(CruiseMirrorRewardNotices.dismissal(ownedDungeonReceipt(frame(control(dungeon)),77)))
        assertEquals(dungeon, CruiseMirrorRewardNotices.dismissal(ownedDungeonReceipt(frame(control(dungeon))))?.path)
        assertNull(CruiseMirrorRewardNotices.dismissal(ownedDungeonReceipt(frame(control(dungeon),control(standard,4)))))
    }

    @Test fun dungeonReceiptKeepsLedgerPendingUntilItDisappears() {
        val s=state()
        val f=ownedDungeonReceipt(frame(control(dungeon)))
        assertEquals("plan_mirror_notice",CruiseMirrorRewards.next(s,f,step,6000)?.purpose)
        assertTrue(s.has("mirrorRewardTx"))
        assertEquals(0,s.optInt("modulesUsed"))
        assertNull(CruiseMirrorRewards.next(s,frame(at=7000),step,7000))
        assertNull(CruiseMirrorRewards.next(s,frame(at=10001),step,10001))
        assertEquals(5,s.optInt("modulesUsed"))
        assertEquals(1,s.optInt("planStep"))
    }

    @Test fun lateReceiptClosesBeforeNextRoundAndBeforeTaskCompletionWithoutRecounting() {
        for (completed in listOf(0,1)) {
            val s=JSONObject().put("status","running").put("planStep",completed)
                .put("plan",CruisePlanSettings(mirror=true,weeklyBonus=0,saveRewards=false).plan().json())
                .put("mirrorRoundsDone",1).put("modulesUsed",5)
            val f=ownedDungeonReceipt(summary(control(dungeon)))
            assertEquals("plan_mirror_notice",CruisePlanRunner.next(s,f,6000)?.purpose)
            assertEquals("running",s.getString("status"))
            assertEquals(1,s.getInt("mirrorRoundsDone"))
            assertEquals(5,s.getInt("modulesUsed"))
            assertEquals(completed,s.getInt("planStep"))
            if(completed==1) {
                assertNull(CruisePlanRunner.next(s,frame(at=7000),7000))
                assertEquals("done",s.getString("status"))
            }
        }
    }

    @Test fun summaryEventReceiptDoesNotNeedClaimJournalOrChangeRewardChoice() {
        val s=JSONObject().put("status","running").put("planStep",0)
        val confirm=control("[Canvas]MirrorDungeonPanels/MirrorDungeonFinishedPanel/Confirm",71)
        val popup=control(standard,label="确认")
        val f=summary(confirm,popup)
        val keep=step.copy(options=JSONObject(step.options.toString()).put("saveRewards",true))
        val a=CruiseMirrorSummary.next(s,f,keep,6000)
        assertEquals("plan_mirror_notice",a?.purpose)
        assertEquals(popup,a?.control)
        assertFalse(s.has("mirrorRewardTx"))
        assertEquals(0,s.optInt("modulesUsed"))
        assertEquals(0,s.optInt("planStep"))
        assertNull(CruiseMirrorSummary.next(s,f,keep,6100))
        assertNull(CruiseMirrorSummary.next(s,summary(confirm),keep,7000))
        assertEquals(1,s.optInt("planStep"))
    }

    @Test fun summaryNeverTreatsForeignModalAsNotice() {
        val s=JSONObject()
        val f=summary(control(foreign,label="确认"))
        assertNull(CruiseMirrorSummary.next(s,f,step,6000))
        assertFalse(s.has("mirrorRewardNoticeAck"))
    }

    @Test fun deliveredClaimCanCloseNotificationBeforeBalancesRefresh() {
        val s=state()
        val tx=s.getJSONObject("mirrorRewardTx").put("claimGeneration",4500).put("claimTouch",0)
        val sent=JSONObject().put("purpose","plan_mirror_receive").put("pid",7)
            .put("generation",4500).put("at",4800).put("delivered",true)
        val f=frame(control(standard),running=true,modules=40)
        for (bad in listOf(JSONObject(sent.toString()).put("delivered",false),
            JSONObject(sent.toString()).put("pid",8),JSONObject(sent.toString()).put("generation",4499))) {
            s.put("lastInput",bad)
            assertNull(CruiseMirrorRewards.next(s,f,step,6000))
            assertFalse(tx.has("claimDeliveredAt"))
        }
        s.put("lastInput",sent)
        assertEquals("plan_mirror_notice",CruiseMirrorRewards.next(s,f,step,6000)?.purpose)
        assertFalse(tx.optBoolean("observed"))
        assertEquals(0,s.optInt("modulesUsed"))
        s.put("lastInput",JSONObject().put("purpose","plan_mirror_notice").put("delivered",true))
        val f2=frame(control(variant,4),at=6500,running=true,modules=40)
        assertEquals(4,CruiseMirrorRewards.next(s,f2,step,6500)?.control?.id)
        val covered=frame(control(variant,4),at=6600,running=true,modules=40)
        covered.raw.put("lastUserInput",JSONObject().put("at",6570))
        assertNull(CruiseMirrorRewards.next(s,covered,step,6600))
        assertFalse(tx.optBoolean("observed"))
    }

    @Test fun repeatedReceiptAcknowledgementRequiresNewFrameAndIsBounded() {
        val s=JSONObject().put("status","running")
        val c=control(standard)
        val f=frame(c)
        val first=CruiseMirrorRewardNotices.acknowledge(s,f,c,6000)
        assertNotNull(first)
        assertNull(CruiseMirrorRewardNotices.acknowledge(s,f,c,9000))
        for(at in listOf(9000L,12000L))
            assertNotNull(CruiseMirrorRewardNotices.acknowledge(s,frame(c,at=at),c,at))
        assertNull(CruiseMirrorRewardNotices.acknowledge(s,frame(c,at=15000),c,15000))
        assertEquals("paused",s.optString("status"))
    }

    @Test fun unchangedGeometryDoesNotBlockPopupRetryOrNextRun() {
        val s=state();val c=control(standard)
        val first=frame(c).copy(generation=10)
        assertNotNull(CruiseMirrorRewards.next(s,first,step,6000))
        assertNull(CruiseMirrorRewards.next(s,first,step,9000)) // Stale frame never authorizes a retry.
        assertNotNull(CruiseMirrorRewards.next(s,frame(c,at=9000).copy(generation=10),step,9000))
        assertNull(CruiseMirrorRewards.next(s,frame(at=9500).copy(generation=11),step,9500))
        assertNull(CruiseMirrorRewards.next(s,frame(at=13000).copy(generation=11),step,13000))
        assertFalse(s.has("mirrorRewardTx"))
        assertEquals(1,s.optInt("planStep"))
        assertEquals(5,s.optInt("modulesUsed"))
    }

    @Test fun rewardRowsAreReadFromTheOwnedModalAndOnlyCountOnce() {
        val s=JSONObject().put("status","running")
        val c=control(standard,3)
        val f=summary(c)
        val row=JSONObject().put("type","item").put("id",812345).put("amount",220)
            .put("inventoryItem",true).put("name","新活动奖励")
        val model=JSONObject().put("type","ElementListUIPopup").put("instance",56)
            .put("root",JSONArray(listOf("[Canvas]RatioMainUI","[Rect]PopupRoot","ElementListPopup(Clone)")))
            .put("items",JSONArray().put(row)).put("confirm",77)
        f.raw.getJSONArray("models").put(model)
        assertNotNull(CruiseMirrorSummary.next(s,f,step,6000))
        assertFalse(s.has("earningsReceipts"))
        model.put("confirm",3)
        val later=f.copy(generation=9001,elapsed=9001)
        assertNotNull(CruiseMirrorSummary.next(s,later,step,9001))
        assertEquals("+220",CruiseEarnings.summary(s).single { it.first=="到账 · 新活动奖励" }.second)
        val repeated=f.copy(generation=13001,elapsed=13001)
        assertNotNull(CruiseMirrorSummary.next(s,repeated,step,13001))
        assertEquals(1,s.getJSONObject("earningsReceipts").length())
        assertEquals("+220",CruiseEarnings.summary(s).single { it.first=="到账 · 新活动奖励" }.second)
        assertEquals(0,s.optInt("modulesUsed"))
    }
}
