package com.example.limbuszhcn.automation

import com.example.limbuszhcn.container.LiveTranslationStore
import com.example.limbuszhcn.update.toLowerHex
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import org.json.JSONObject

/** Display data only. Rules, shares and live snapshots always use the game's localizeID. */
internal object SmartStatusIndex {
    data class Entry(val key: String, val name: String, val detail: String = "", val duplicate: Boolean = false)
    val identifier = Regex("[A-Za-z0-9_]{1,72}")
    private val table = Regex("""Bufs(?:[-_][A-Za-z0-9_-]+)?\.json""", RegexOption.IGNORE_CASE)
    private val tags = Regex("""<[^<>]{1,120}>|\[TabExplain]""")
    private val spaces = Regex("""\s+""")
    val common = linkedMapOf(
        "Charge" to "充能", "Breath" to "呼吸法", "Burst" to "破裂", "Sinking" to "沉沦",
        "Combustion" to "烧伤", "Laceration" to "流血", "Vibration" to "震颤",
        "Enhancement" to "强壮", "Agility" to "迅捷", "Protection" to "守护", "Paralysis" to "麻痹",
        "PlusCoinValueUp" to "加算硬币强化", "ChargeForceField" to "充能力场"
    ).mapValues { Entry(it.key, it.value) }
    private fun clean(text: String) = text.take(600).replace(tags, "").replace(spaces, " ").trim().removePrefix("- ")

    fun read(cache: Path): Map<String, Entry> = runCatching {
        val index = cache.resolve("translation-index/live-resources.json")
        val modified = Files.getLastModifiedTime(index)
        val root = cache.resolve("patch-cache").toRealPath()
        val tables = requireNotNull(LiveTranslationStore(cache).read()).entries.filter {
            table.matches(it.key.substringAfterLast('/').removePrefix("JP_"))
        }
        require(tables.size in 1..160 && tables.sumOf { it.size } <= 8L * 1024 * 1024)
        val rows = LinkedHashMap(common)
        for (info in tables) {
            val file = cache.resolve(info.path).toRealPath()
            require(file.startsWith(root) && Files.isRegularFile(file) && info.size in 1..2097152L && Files.size(file) == info.size)
            val bytes = Files.readAllBytes(file)
            require(MessageDigest.getInstance("SHA-256").digest(bytes).toLowerHex() == info.hash)
            val data = JSONObject(bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")).getJSONArray("dataList")
            require(data.length() <= 8192)
            for (i in 0 until data.length()) {
                val item = data.optJSONObject(i) ?: continue
                val key = item.optString("id")
                val title = clean(item.optString("name")).take(96)
                if (!identifier.matches(key) || title.isBlank()) continue
                val detail = clean(item.optString("summary").ifBlank { item.optString("desc") }).take(120)
                rows[key] = Entry(key, title, detail)
            }
            require(rows.size <= 16384)
        }
        require(Files.getLastModifiedTime(index) == modified)
        val counts = rows.values.groupingBy { it.name }.eachCount()
        rows.mapValues { (_, entry) -> if (counts.getValue(entry.name) > 1) entry.copy(duplicate = true) else entry }
    }.getOrDefault(common)

    fun search(rows: Map<String, Entry>, query: String): List<Entry> {
        val q = query.trim().replace("灼烧", "烧伤")
        if (q.isEmpty()) return rows.values.toList()
        return rows.values.filter { it.name.contains(q, true) || it.key.contains(q, true) }
            .sortedBy { when {
                it.name.equals(q, true) || it.key.equals(q, true) -> 0
                it.name.startsWith(q, true) -> 1
                else -> 2
            } }
    }

    fun select(rule: SmartRule, key: String): SmartRule {
        require(key.isEmpty() || identifier.matches(key))
        return if (key == rule.effect && key.isNotEmpty()) rule else rule.copy(effect = key, minStacks = 0, minCount = 0)
    }
    fun label(rule: SmartRule, rows: Map<String, Entry>): String {
        if (rule.effect.isEmpty()) return "不限状态"
        val title = rows[rule.effect]?.name ?: "未收录状态（${rule.effect}）"
        return buildList {
            add("自身带有$title")
            if (rule.minStacks > 0) add("强度至少 ${rule.minStacks}")
            if (rule.minCount > 0) add("至少 ${rule.minCount} 层")
        }.joinToString("，")
    }
}
