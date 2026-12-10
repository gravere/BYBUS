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
}
