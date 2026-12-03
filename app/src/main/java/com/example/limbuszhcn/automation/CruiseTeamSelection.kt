package com.example.limbuszhcn.automation

import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.min

/** Formation IDs identify saved teams; UI indices only describe their current scroll order. */
internal object CruiseTeamSelection {
    private const val TOGGLE = "MainUI.FormationUIDeckToggle"
    fun id(slot: JSONObject) = slot.optInt("formationId", slot.optInt("index", -1))
    fun selected(f: CruiseFrame): Int? =
        CruisePlanRunner.data(f, "MainUI.FormationUIPanel").singleOrNull()
            ?.optInt("formationId", -1)?.takeIf { it in 0..39 }
            ?: CruisePlanRunner.data(f, TOGGLE).singleOrNull { it.optBoolean("selected") }
                ?.let(::id)?.takeIf { it in 0..39 }

    private fun viewport(f: CruiseFrame) = CruisePlanRunner.data(f, "MainUI.FormationUIDeckPanel")
        .singleOrNull()?.takeIf { p ->
            listOf("scrollLeft", "scrollRight", "scrollTop", "scrollBottom").all { p.optDouble(it).isFinite() } &&
                p.optDouble("scrollLeft") < p.optDouble("scrollRight") && p.optDouble("scrollTop") < p.optDouble("scrollBottom")
        }
    private fun inside(p: JSONObject?, c: CruiseControl): Boolean = p == null ||
        c.x > p.getDouble("scrollLeft") + 2 && c.x < p.getDouble("scrollRight") - 2 &&
        c.y > p.getDouble("scrollTop") + 2 && c.y < p.getDouble("scrollBottom") - 2

    fun control(f: CruiseFrame, target: Int): CruiseControl? {
        val slot = CruisePlanRunner.data(f, TOGGLE).singleOrNull { id(it) == target } ?: return null
        return CruisePlanRunner.button(f, slot, "select")?.takeIf { inside(viewport(f), it) }
    }

    fun reveal(s: JSONObject, f: CruiseFrame, target: Int, now: Long): CruiseBattle.Action? {
        val scroll = f.controls.singleOrNull { it.role == "formation_team_scroll" }
            ?: return CruisePlanRunner.waitOrPause(s, now, "等待编队列表展开")
        val view = viewport(f)
        val slots = CruisePlanRunner.data(f, TOGGLE)
        val slot = slots.singleOrNull { id(it) == target }
        val visible = slots.mapNotNull { row -> CruisePlanRunner.button(f, row, "select")
            ?.takeIf { inside(view, it) }?.let { row to it } }.sortedBy { it.second.y }
        if (visible.isEmpty()) return CruisePlanRunner.waitOrPause(s, now, "等待队伍选项")
        val y = slot?.optDouble("centerY") ?: Double.NaN
        // The target can be present in Unity's active object list but clipped by ScrollRect.
        // Prefer its actual geometry. Reordered slots must not be sorted by formation ID.
        val direction = when {
            view != null && y.isFinite() && y <= view.getDouble("scrollTop") + 2 -> 1
            view != null && y.isFinite() && y >= view.getDouble("scrollBottom") - 2 -> -1
            slot != null && slot.has("index") && visible.all { it.first.has("index") } -> when {
                slot.getInt("index") < visible.first().first.getInt("index") -> 1
                slot.getInt("index") > visible.last().first.getInt("index") -> -1
                else -> 0
            }
            else -> 0
        }
        if (direction == 0) return CruisePlanRunner.waitOrPause(s, now, "等待所选队伍显示")
        val key = "${f.pid}:$target"
        val tx = s.optJSONObject("teamReveal")?.takeIf { it.optString("key") == key }
            ?: JSONObject().put("key", key).also { s.put("teamReveal", it) }
        if (f.elapsed <= tx.optLong("capture") || now - tx.optLong("at", -1000) < 500) return null
        val signature = visible.joinToString { "${id(it.first)}:${it.second.y.toInt()}" }
        val stalled = if (tx.optString("visible") == signature) tx.optInt("stalled") + 1 else 0
        if (tx.optInt("attempts") >= 16 || stalled >= 3)
            return CruisePlanRunner.stop(s, "编队列表未移动，进度已保留")
        val distance = if (view == null) .25 else {
            val room = min(scroll.y - view.getDouble("scrollTop"), view.getDouble("scrollBottom") - scroll.y) - 6
            if (room <= 0) return CruisePlanRunner.waitOrPause(s, now, "等待编队列表展开")
            val desired = if (y.isFinite()) abs(y - scroll.y) else room
            min(.3, min(room, desired) / f.height)
        }
        tx.put("attempts", tx.optInt("attempts") + 1).put("at", now).put("capture", f.elapsed)
            .put("visible", signature).put("stalled", stalled)
        s.remove("planNavigation")
        return CruisePlanRunner.send(s, f, scroll, "定位游戏编队 ${target + 1}", now, "plan_scroll_formation")
            ?.copy(dragY = direction * distance)
    }
}
