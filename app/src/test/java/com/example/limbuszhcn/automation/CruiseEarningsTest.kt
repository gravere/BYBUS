package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseEarningsTest {
    @Test fun mirrorCapResetAndRetriesUseAcquiredAmountsWithoutDoubleCounting() {
        val state=JSONObject()
        val tx=JSONObject().put("pid",7).put("claimGeneration",3).put("at",4000).put("phase","sent")
        val panel=JSONObject().put("projectionGain",0).put("passGain",45).put("accountGain",4)
        CruiseMirrorEarnings.capture(tx,panel)
        CruiseMirrorEarnings.settle(state,tx,null)
        assertTrue(CruiseEarnings.summary(state).isEmpty())
        val entrance=JSONObject().put("running",false).put("weeklyProjection","1000 / 1000")
        repeat(2){CruiseMirrorEarnings.settle(state,tx.put("observed",true),entrance)}
        assertEquals("+0 点",CruiseEarnings.summary(state).toMap()["镜像投影度"])
        assertEquals("+45 点",CruiseEarnings.summary(state).toMap()["迷宫通行证经验"])
        CruiseMirrorEarnings.capture(tx.put("at",5000),panel.put("projectionGain",25))
        CruiseMirrorEarnings.settle(state,tx,entrance.put("weeklyProjection","25/1000"))
        val rows=CruiseEarnings.summary(CruiseProgress.uiSnapshot(state)).toMap()
        assertEquals("+25 点",rows["镜像投影度"])
        assertEquals("25 / 1000",rows["本周投影进度"])
        assertEquals("+90 点",rows["迷宫通行证经验"])
        assertEquals("+8 点",rows["迷宫账号经验"])
    }
    @Test fun missingOrMalformedMirrorValuesDoNotFabricateGainsOrCarryOldWeeklyBalance() {
        val state=JSONObject()
        val tx=JSONObject().put("phase","sent").put("observed",true)
        val panel=JSONObject().put("projectionGain",23)
        CruiseMirrorEarnings.capture(tx,panel)
        CruiseMirrorEarnings.settle(state,tx.put("at",1),null)
        CruiseMirrorEarnings.entrance(state,JSONObject().put("weeklyProjection","135 / 1000"))
        CruiseMirrorEarnings.capture(tx,panel.put("projectionGain",-1).put("passGain","100").put("accountGain",3.3))
        CruiseMirrorEarnings.settle(state,tx.put("at",2),null)
        listOf("1001/1000","0/0","x","3 / 3 / 3","-1/70").forEach {
            CruiseMirrorEarnings.entrance(state,JSONObject().put("weeklyProjection",it))
        }
        assertEquals(listOf("镜像投影度（已核对）" to "+23 点"),CruiseEarnings.summary(state))
    }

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
