package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** Receipt amounts and observed inventory changes are separate evidence. */
internal object CruiseEarnings {
    private val legacy = listOf("passLevel", "passExp", "experienceTickets", "thread")
    private const val ITEM_LIMIT = 512
    private const val RECEIPT_LIMIT = 256
    private const val ROW_LIMIT = 64
    private data class Item(val count: Long, val name: String?)
    private data class Grant(val type: String, val id: Int, val amount: Long, val name: String?, val inventoryItem: Boolean)

    fun settling(state: JSONObject, inventory: JSONObject?, now: Long): Boolean {
        if (!state.has("earningsStart") || !state.has("plan") || state.optBoolean("earningsSettled")) return false
        val began = state.optLong("earningsSettleAt", -1)
        if (began < 0 || now < began) state.put("earningsSettleAt", now)
        observe(state, inventory)
        // Give the bounded native inventory a refresh after the last reward.
        if (now - state.optLong("earningsSettleAt") < 3000) return true
        state.put("earningsSettled", true)
        return false
    }

    fun observe(state: JSONObject, inventory: JSONObject?) {
        if (inventory?.optBoolean("ready") != true) return
        val session = inventory.optString("session").takeIf(String::isNotBlank) ?: return
        if (state.has("earningsStart") && state.optJSONObject("earningsStart")?.optString("session") != session) {
            state.put("earningsInterrupted", true)
            return
        }
        if (state.optBoolean("earningsInterrupted")) return
        val stamp = integer(inventory.opt("sampledAt"))?.takeIf { it >= 0 }
        val previous = state.optJSONObject("earningsNow")
        val previousStamp = integer(previous?.opt("sampledAt"))
        if (previousStamp != null && (stamp == null || stamp <= previousStamp)) return
        val current = JSONObject().put("session", session)
        if (stamp != null) current.put("sampledAt", stamp)
        legacy.forEach { key -> integer(inventory.opt(key))?.takeIf { it >= 0 }?.let { current.put(key, it) } }
        val items = if (stamp != null) inventoryItems(inventory.optJSONArray("rewardItems")) else null
        if (items != null) current.put("rewardItems", JSONArray(items.map { (id, item) ->
            JSONObject().put("id", id).put("count", item.count).apply { item.name?.let { put("name", it) } }
        }))
        if (!state.has("earningsStart")) state.put("earningsStart", current)
        state.put("earningsNow", current)
    }

    private fun integer(value: Any?): Long? = when (value) {
        is Int -> value.toLong()
        is Long -> value
        else -> null
    }

    private fun name(value: Any?): String? = (value as? String)?.filterNot {
        it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt()
    }?.trim()?.take(80)?.takeIf(String::isNotBlank)

    private fun inventoryItems(rows: JSONArray?): Map<Int, Item>? {
        if (rows == null || rows.length() !in 1..ITEM_LIMIT) return null
        val items = linkedMapOf<Int, Item>()
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: return null
            val id = positiveInt(row.opt("id"))?.toInt() ?: return null
            val count = integer(row.opt("count"))?.takeIf { it in 0..Int.MAX_VALUE.toLong() } ?: return null
            if (items.put(id, Item(count, name(row.opt("name")))) != null) return null
        }
        return items
    }

    private fun positiveInt(value: Any?) = integer(value)?.takeIf { it in 1..Int.MAX_VALUE.toLong() }

    private fun grants(rows: JSONArray?): List<Grant>? {
        if (rows == null || rows.length() !in 1..ROW_LIMIT) return null
        return (0 until rows.length()).map { index ->
            val row = rows.optJSONObject(index) ?: return null
            val type = when (val raw = row.opt("type")) {
                is String -> raw.takeIf { it.matches(Regex("[A-Za-z0-9_]{1,32}")) }
                else -> positiveInt(raw)?.toString()
            } ?: return null
            val id = integer(row.opt("id"))?.takeIf { it in 0..Int.MAX_VALUE.toLong() }?.toInt() ?: return null
            val amount = positiveInt(row.opt("amount")) ?: return null
            Grant(type, id, amount, name(row.opt("name")), row.opt("inventoryItem") == true && id > 0)
        }
    }

    /** Only for a verified, owned receipt. Key must remain stable across capture frames. */
    fun recordReceipt(state: JSONObject, receiptKey: String, rows: JSONArray): Boolean {
        if (state.optBoolean("earningsInterrupted") ||
            !receiptKey.matches(Regex("[A-Za-z0-9_:/.-]{1,120}"))) return false
        val decoded = grants(rows) ?: return false
        val receipts = state.optJSONObject("earningsReceipts") ?: JSONObject()
        if (receipts.has(receiptKey) || receipts.length() >= RECEIPT_LIMIT) return false
        receipts.put(receiptKey, JSONArray(decoded.map { row ->
            JSONObject().put("type", row.type).put("id", row.id).put("amount", row.amount)
                .put("inventoryItem", row.inventoryItem).apply { row.name?.let { put("name", it) } }
        }))
        state.put("earningsReceipts", receipts)
        return true
    }

    /** Caller already verified the result belongs to this batch. Retries, including
     * a recreated panel, must keep the same key until the job advances. */
    fun recordBattleResult(state: JSONObject, result: JSONObject, skip: Boolean = false): Boolean {
        if(result.optInt("instance")==0 || result.optBoolean("defeat") ||
            (!skip&&!result.optBoolean("victory")))return false
        val rows=result.optJSONArray("items")?:return false
        val key="daily:"+state.optInt("planStep")+":"+state.optInt("completedInStep")
        return recordReceipt(state,key,rows)
    }

    private fun actualGrants(state: JSONObject): List<Grant> {
        val receipts = state.optJSONObject("earningsReceipts") ?: return emptyList()
        if (receipts.length() > RECEIPT_LIMIT) return emptyList()
        return receipts.keys().asSequence().flatMap { grants(receipts.optJSONArray(it)).orEmpty() }
            .groupBy { (if (it.inventoryItem) "inventory" else it.type) to it.id }
            .values.map { group ->
                group.first().copy(amount = group.sumOf { it.amount }, name = group.firstNotNullOfOrNull { it.name })
            }.sortedWith(compareBy<Grant> { it.type }.thenBy { it.id })
    }

    fun summary(state: JSONObject): List<Pair<String, String>> {
        val start = state.optJSONObject("earningsStart")
        val end = state.optJSONObject("earningsNow")
        val interrupted = state.optBoolean("earningsInterrupted")
        val before = if (interrupted) null else inventoryItems(start?.optJSONArray("rewardItems"))
        val after = if (interrupted) null else inventoryItems(end?.optJSONArray("rewardItems"))
        fun delta(key: String, unit: String): String {
            val initial = integer(start?.opt(key))
            val current = integer(end?.opt(key))
            if (interrupted || initial == null || current == null) return "未读取"
            val gain = current - initial
            return if (gain >= 0) "+$gain $unit" else "$gain $unit"
        }
        val rows = mutableListOf<Pair<String,String>>()
        fun increase(key:String,unit:String,title:String) {
            if(interrupted)return
            val base=integer(start?.opt(key))?:return
            val current=integer(end?.opt(key))?:return
            if(current>base)rows+=title to delta(key,unit)
        }
        rows += CruiseMirrorEarnings.summary(state)
        increase("passLevel","级","通行证等级变化")
        val reported = actualGrants(state)
        val exactItems = reported.filter { it.inventoryItem }.map { it.id }.toSet()
        reported.forEach { grant ->
            val label = grant.name ?: after?.get(grant.id)?.name?.takeIf { grant.inventoryItem }
                ?: if (grant.inventoryItem) "道具 #" + grant.id else "奖励 " + grant.type + " #" + grant.id
            rows += "到账 · $label" to ("+" + grant.amount)
        }
        if (before != null && after != null) {
            for ((id, item) in after.toSortedMap()) {
                val initial = before[id]
                val change = item.count - (initial?.count ?: 0)
                if (change > 0 && id !in exactItems)
                    rows += ("库存净增 · " + (item.name ?: initial?.name ?: "道具 #$id")) to "+$change"
            }
        } else if (reported.isEmpty()) {
            increase("experienceTickets","张","经验卡")
            increase("thread","个","纺锤")
        }
        return rows
    }
}
