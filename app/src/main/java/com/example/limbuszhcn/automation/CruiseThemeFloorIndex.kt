package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** Extracted MD8 stock rules use zero-based floors within four dungeon modes. */
internal object CruiseThemeFloorIndex {
    private data class Mode(val hard: Boolean, val slots: IntRange)
    private val modes = listOf(Mode(false, 1..5), Mode(true, 1..5), Mode(true, 6..10), Mode(true, 11..15))
    private val sprite = Regex("[A-Za-z0-9_-]{1,100}")

    fun gifts(row:JSONObject):Set<Int> {
        val values=row.optJSONArray("specificEgoGiftPool")?:return emptySet<Int>().also {
            require(row.isNull("specificEgoGiftPool"))
        }
        require(values.length()<=2000)
        return (0 until values.length()).mapTo(linkedSetOf()) { i->
            values.getInt(i).also{require(it in 1..1_000_000)}
        }
    }

    fun compile(tables: List<JSONObject>, labels: JSONObject, previous: List<CruiseTheme>): List<CruiseTheme> {
        require(tables.size == 7)
        val known = previous.associateBy(CruiseTheme::id)
        val names = labels.getJSONArray("dataList")
        require(names.length() in 1..2000)
        val english = (0 until names.length()).associate { i ->
            val row = names.getJSONObject(i)
            row.getInt("id") to clean(row.optString("name"))
        }
        val seen = mutableSetOf<Int>()
        val candidate = tables.flatMap { table ->
            val rows = table.getJSONArray("list")
            require(rows.length() in 1..500)
            (0 until rows.length()).map { i ->
                val row = rows.getJSONObject(i)
                val id = row.getInt("id")
                require(id in 1..1_000_000 && seen.add(id))
                val normal = linkedSetOf<Int>()
                val hard = linkedSetOf<Int>()
                val ranges = row.getJSONArray("exceptionConditions")
                require(ranges.length() in 0..modes.size)
                val routed = mutableSetOf<Int>()
                for (j in 0 until ranges.length()) {
                    val rule = ranges.getJSONObject(j)
                    val modeId = rule.getInt("dungeonIdx")
                    val mode = modes.getOrNull(modeId) ?: error("Unknown mirror dungeon mode")
                    require(routed.add(modeId))
                    val floors = rule.optJSONArray("selectableFloors")
                    require(floors != null || !rule.has("selectableFloors"))
                    val target = if (mode.hard) hard else normal
                    if (floors == null) {
                        target.addAll(mode.slots)
                    } else {
                        require(floors.length() <= mode.slots.count())
                        for (k in 0 until floors.length()) {
                            val index = floors.getInt(k)
                            require(index in mode.slots.first - 1 until mode.slots.last && target.add(index + 1))
                        }
                    }
                }
                val ui = row.getJSONObject("uiConfigs")
                val image = ui.getString("packSpriteId")
                require(sprite.matches(image))
                val base = known[id]
                val displayEnglish = english[id]?.takeIf(String::isNotBlank) ?: base?.english
                    ?: clean(row.optString("desc")).ifBlank { "卡包 $id" }
                val overlay = ui.optString("packSpriteOverlayId").takeIf(sprite::matches)
                    ?: base?.overlay.orEmpty()
                CruiseTheme(id, base?.name ?: displayEnglish, displayEnglish, image, overlay, normal, hard, gifts(row))
            }
        }
        require(candidate.size in 1..2000 && hasAllFloors(candidate))
        // A truncated or older upstream view cannot silently overwrite known released entries.
        require(candidate.mapTo(mutableSetOf(), CruiseTheme::id).containsAll(known.keys))
        return candidate.sortedBy(CruiseTheme::id)
    }

    fun hasAllFloors(themes: List<CruiseTheme>): Boolean =
        (1..CruiseFloorThemes.maximum(false)).all { f -> themes.any { f in it.normal } } &&
            (1..CruiseFloorThemes.maximum(true)).all { f -> themes.any { f in it.hard } }

    private fun clean(label: String): String =
        label.trim().takeIf { it.length in 1..200 && '\uFFFD' !in it && it.none(Char::isISOControl) }.orEmpty()

    fun serialize(themes: List<CruiseTheme>, revision: String): JSONObject = JSONObject()
        .put("schema", 2).put("revision", revision).put("hasGiftPools",true)
        .put("packs", JSONArray(themes.map { row -> JSONObject().put("id", row.id)
            .put("name", row.name).put("english", row.english).put("image", row.image).put("overlay", row.overlay)
            .put("specificEgoGiftPool", JSONArray(row.giftPool.sorted())).put("normal", JSONArray(row.normal.sorted())).put("hard", JSONArray(row.hard.sorted())) }))
}
