package com.example.limbuszhcn.automation

import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.min

/** Formation IDs and toggle indices identify teams; only live geometry gives their display order. */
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

    fun reveal(s: JSONObject, f: CruiseFrame, target: Int, now: Long, margin:Double=2.0): CruiseBattle.Action? {
        val view = viewport(f) ?: return CruisePlanRunner.waitOrPause(s, now, "等待编队列表展开")
        val scroll = f.controls.singleOrNull {
            it.role == "formation_team_scroll" && (!view.has("scroll") || it.id == view.optInt("scroll")) &&
                it.x > view.getDouble("scrollLeft") && it.x < view.getDouble("scrollRight") &&
                it.y > view.getDouble("scrollTop") && it.y < view.getDouble("scrollBottom")
        } ?: return CruisePlanRunner.waitOrPause(s, now, "核对编队列表滑动位置")
        val slots = CruisePlanRunner.data(f, TOGGLE)
        val slot = slots.singleOrNull { id(it) == target }
        val visible = slots.mapNotNull { row -> CruisePlanRunner.button(f, row, "select")
            ?.takeIf { inside(view, it) }?.let { row to it } }.sortedBy { it.second.y }
        if (visible.isEmpty()) return CruisePlanRunner.waitOrPause(s, now, "等待队伍选项")
        val y = slot?.optDouble("centerY") ?: Double.NaN
        // The target can be present in Unity's active object list but clipped by ScrollRect.
        // Prefer its actual geometry. Reordered slots must not be sorted by formation ID.
        val direction = when {
            y.isFinite() && y <= view.getDouble("scrollTop") + margin -> 1
            y.isFinite() && y >= view.getDouble("scrollBottom") - margin -> -1
            else -> 0
        }
        if (direction == 0) return CruisePlanRunner.waitOrPause(s, now, "等待所选队伍显示")
        val key = "${f.pid}:$target"
        val tx = s.optJSONObject("teamReveal")?.takeIf { it.optString("key") == key }
            ?: JSONObject().put("key", key).also { s.put("teamReveal", it) }
        if (f.elapsed <= tx.optLong("capture") || now - tx.optLong("at", -1000) < 500) return null
        val signature = visible.joinToString { "${id(it.first)}:${it.second.y.toInt()}" }
        val stalled = if (tx.optString("visible") == signature) tx.optInt("stalled") + 1 else 0
        // Small viewports can expose only a few of the forty teams per gesture.
        // Bound progress by the actual list size; stalled gestures still stop early.
        if (tx.optInt("attempts") >= slots.size.coerceIn(16, 40) || stalled >= 3)
            return CruisePlanRunner.stop(s, "编队列表未移动，进度已保留")
        val room = (if (direction > 0) min(f.height.toDouble(),view.getDouble("scrollBottom")) - scroll.y
            else scroll.y - maxOf(0.0,view.getDouble("scrollTop"))) - 4
        if (room <= 0) return CruisePlanRunner.waitOrPause(s, now, "等待编队列表展开")
        val distance = min(.3, min(room, abs(y - scroll.y)) / f.height)
        tx.put("attempts", tx.optInt("attempts") + 1).put("at", now).put("capture", f.elapsed)
            .put("visible", signature).put("stalled", stalled)
        s.remove("planNavigation")
        return CruisePlanRunner.send(s, f, scroll, "定位游戏编队 ${target + 1}", now, "plan_scroll_formation")
            ?.copy(dragY = direction * distance)
    }
}
