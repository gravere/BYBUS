package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseShopWatchdogTest {
    private val shop = "Dungeon.Shop.MirrorDungeonShopUIController"
    private fun frame(t: Long, confirm: Boolean = false): CruiseFrame {
        val row = JSONObject().put("type", shop).put("shopMode", true)
            .put("instance", (t / 50).toInt()).put("cost", 2064)
        if (confirm) row.put("confirm", (t / 10).toInt())
        return CruiseFrame(7, t, t, 500, 320, emptyList(), "scene-$t",
            JSONObject().put("models", JSONArray().put(row)))
    }
    private fun task() = JSONObject().put("id", "mirror").put("status", "running")
        .put("shopVisit", "4:5:1:0").put("planStep", 0)

    @Test fun freshFramesAndAlternatingPopupStillPauseAndAlertOnce() {
        val s = task()
        val journal = JSONObject().put("kind", "sell").put("phase", "select").put("before", 2064)
        s.put("shopTransaction", journal)
        fun tick(t: Long, dialog: Boolean = false) = CruiseShopWatchdog.observe(s, frame(t, dialog), true, false, t)
        assertFalse(tick(1_000))
        assertFalse(tick(2_000, true))
        assertFalse(tick(62_000))
        assertFalse(tick(121_999, true))
        assertTrue(tick(122_000))
        assertSame(journal, s.getJSONObject("shopTransaction"))
        assertEquals("paused", s.optString("status"))
        assertEquals("商店超时：等待出售（2 分钟）", s.optString("label"))
        assertEquals(CruiseAlertPolicy.Kind.Paused, CruiseAlertPolicy.observe("running", s, false, 122_000)?.kind)
        assertNull(CruiseAlertPolicy.observe("paused", s, false, 123_000))
    }

    @Test fun receiptExtendsClockAndLeavingShopClearsIt() {
        val s = task()
        s.put("shopProgress", JSONObject().put("bought", 0))
        assertFalse(CruiseShopWatchdog.observe(s, frame(1_000), true, false, 1_000))
        s.getJSONObject("shopProgress").put("bought", 1)
        assertFalse(CruiseShopWatchdog.observe(s, frame(119_000), true, false, 119_000))
        assertFalse(CruiseShopWatchdog.observe(s, frame(120_000), false, false, 120_000))
        assertFalse(s.has(CruiseShopWatchdog.KEY))
    }

    @Test fun reconnectAndOutstandingInputDoNotCauseExtraDispatchOrPrematurePause() {
        val s = task()
        assertFalse(CruiseShopWatchdog.observe(s, frame(1_000), true, false, 1_000))
        CruiseWaitClock.observe(s, true, 20_000)
        assertFalse(CruiseShopWatchdog.observe(s, frame(150_000), true, true, 150_000))
        CruiseWaitClock.observe(s, false, 150_000)
        assertFalse(CruiseShopWatchdog.observe(s, frame(230_000), true, false, 230_000))
        s.put("pending", JSONObject().put("id", "one-touch"))
        assertFalse(CruiseShopWatchdog.observe(s, frame(260_000), true, false, 260_000))
        s.remove("pending")
        assertTrue(CruiseShopWatchdog.observe(s, frame(261_000), true, false, 261_000))
    }
    @Test fun staleShopJournalDoesNotPauseARealBattle() {
        val s = task()
        val tx = JSONObject().put("kind", "sell").put("phase", "select")
        s.put("shopTransaction", tx)
        CruiseShopWatchdog.observe(s, frame(1_000), true, false, 1_000)
        val combat = frame(140_000)
        combat.raw.put("battle", JSONObject().put("active", true))
        assertFalse(CruiseShopWatchdog.observe(s, combat, false, false, 140_000))
        assertFalse(s.has(CruiseShopWatchdog.KEY))
        assertSame(tx, s.optJSONObject("shopTransaction"))
    }
}
