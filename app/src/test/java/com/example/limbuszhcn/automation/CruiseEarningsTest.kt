package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseEarningsTest {
    private fun item(id: Int, count: Int, name: String? = null) =
        JSONObject().put("id", id).put("count", count).apply { name?.let { put("name", it) } }

    private fun inventory(at: Int, vararg items: JSONObject) = JSONObject()
        .put("ready", true).put("session", "4-1").put("sampledAt", at)
        .put("passLevel", 1).put("experienceTickets", 12).put("thread", 29)
        .put("rewardItems", JSONArray(items.toList()))

    private fun receipt(id: Int, amount: Int, name: String?, type: String = "ITEM", inventory: Boolean = true) =
        JSONArray(listOf(JSONObject().put("id", id).put("amount", amount)
            .put("type", type).put("inventoryItem", inventory).apply { name?.let { put("name", it) } }))

    @Test fun visibleBattleSlotsAreCountedOncePerBatchAndNoEmptyRowsAreInvented() {
        val state=JSONObject()
        val before=inventory(10,item(97,5))
        CruiseEarnings.observe(state,before)
        assertTrue(CruiseEarnings.summary(state).isEmpty())
        val panel=JSONObject().put("instance",5).put("items",receipt(97,9,"限时凭证"))
        assertFalse(CruiseEarnings.recordBattleResult(state,panel))
        assertTrue(CruiseEarnings.recordBattleResult(state,panel.put("victory",true)))
        assertFalse(CruiseEarnings.recordBattleResult(state,panel.put("instance",6)))
        state.put("completedInStep",1)
        assertTrue(CruiseEarnings.recordBattleResult(state,panel,skip=true))
        CruiseEarnings.observe(state,inventory(11,item(97,23)))
        assertEquals(listOf("到账 · 限时凭证" to "+18"),CruiseEarnings.summary(CruiseProgress.uiSnapshot(state)))
        state.put("planStep",1)
        assertFalse(CruiseEarnings.recordBattleResult(state,panel.put("defeat",true)))
    }

    @Test fun reportsNewGameOwnedItemsByObservedIdsAndNamesNotAStaticRewardList() {
        val state = JSONObject()
        CruiseEarnings.observe(state, inventory(10, item(5001, 22), item(5002, 2)))
        CruiseEarnings.observe(state, inventory(11, item(5001, 19), item(5002, 2),
            item(982736, 220, "新活动代币"), item(982737, 3)))
        val rows = CruiseEarnings.summary(state).toMap()
        assertEquals("+220", rows["库存净增 · 新活动代币"])
        assertEquals("+3", rows["库存净增 · 道具 #982737"])
        assertFalse(rows.containsKey("库存净增 · 道具 #5001"))
        assertFalse(rows.containsKey("库存净增 · 道具 #5002"))
        assertFalse(rows.containsKey("经验卡"))
    }

    @Test fun neverTreatsMalformedOrMissingCollectionAsAnEmptyInventory() {
        for (before in listOf(
            inventory(10, item(1, 2), item(1, 3)),
            inventory(10).apply { remove("rewardItems") },
            inventory(10, item(1, 2).put("count", "2"))
        )) {
            val state = JSONObject()
            CruiseEarnings.observe(state, before)
            CruiseEarnings.observe(state, inventory(11, item(2, 220, "活动代币")))
            assertTrue(CruiseEarnings.summary(state).none { it.first.startsWith("库存净增") })
        }
        val state = JSONObject()
        CruiseEarnings.observe(state, inventory(10, item(1, 22)))
        CruiseEarnings.observe(state, inventory(11, item(2, 220, "活动代币")))
        CruiseEarnings.observe(state, inventory(10, item(2, 400, "过期数据")))
        CruiseEarnings.observe(state, inventory(11, item(2, 444, "重复时间戳")))
        assertTrue("库存净增 · 活动代币" to "+220" in CruiseEarnings.summary(state))
        CruiseEarnings.observe(state, inventory(12, item(2, 999, "别的账号")).put("session", "5-1"))
        assertTrue(CruiseEarnings.summary(state).none { it.first.startsWith("库存净增") })
    }

    @Test fun receiptsUseActualAmountsExactlyOnceAndDoNotDoubleCountInventory() {
        val state = JSONObject()
        CruiseEarnings.observe(state, inventory(10, item(123, 99)))
        run {
            assertTrue(CruiseEarnings.recordReceipt(state, "mirror:4:popup:1", receipt(123, 220, "新活动代币")))
            assertFalse(CruiseEarnings.recordReceipt(state, "mirror:4:popup:1", receipt(123, 220, "新活动代币")))
            assertTrue(CruiseEarnings.recordReceipt(state, "mirror:5:popup:1", receipt(123, 120, "新活动代币")))
            assertTrue(CruiseEarnings.recordReceipt(state, "mirror:5:popup:2",
                receipt(123, 1, "未见过的奖励", "NEW_KIND", false)))
        }
        CruiseEarnings.observe(state, inventory(12, item(123, 416, "新活动代币")))
        val ui = CruiseProgress.uiSnapshot(JSONObject(state.toString()))
        val rows = CruiseEarnings.summary(ui).toMap()
        assertEquals("+340", rows["到账 · 新活动代币"])
        assertEquals("+1", rows["到账 · 未见过的奖励"])
        assertFalse(rows.containsKey("库存净增 · 新活动代币"))
    }

    @Test fun malformedReceiptCannotSuppressObservedInventoryOrConsumeTheKey() {
        val state = JSONObject()
        CruiseEarnings.observe(state, inventory(10, item(123, 99)))
        assertFalse(CruiseEarnings.recordReceipt(state, "mirror:1", receipt(123, -1, "活动代币")))
        CruiseEarnings.observe(state, inventory(11, item(123, 319, "活动代币")))
        assertEquals("+220", CruiseEarnings.summary(state).toMap()["库存净增 · 活动代币"])
        assertTrue(CruiseEarnings.recordReceipt(state, "mirror:1", receipt(123, 220, null)))
        assertEquals("+220", CruiseEarnings.summary(state).toMap()["到账 · 活动代币"])
    }
}
