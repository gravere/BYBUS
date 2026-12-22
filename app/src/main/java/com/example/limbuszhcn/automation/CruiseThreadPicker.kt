package com.example.limbuszhcn.automation

import org.json.JSONObject
import kotlin.math.abs

/** The vertical Thread picker clips enabled buttons without deactivating them.
 * A decision to scroll must not also authorize an entry or a skip quote. */
internal object CruiseThreadPicker {
    private const val PANEL = "MainUI.ThreadDungeonCheckPopup"
    private const val ROW = "MainUI.ThreadDungeonSelectStageButton"
    private const val PURPOSE = "plan_scroll_thread"
    private const val STATE = "dailyScrollState"

    data class Decision(val stage: JSONObject? = null, val action: CruiseBattle.Action? = null)

    // null means the picker is absent, so normal navigation may open it.
    fun locate(s: JSONObject, f: CruiseFrame, number: Int, skip: Boolean, now: Long): Decision? {
        val panels = f.models(PANEL)
        val rows = f.models(ROW)
        if (panels.isEmpty() && rows.isEmpty()) return null
        fun waitFor(label: String = "等待纺锤关卡列表就绪") =
            Decision(action = CruisePlanRunner.waitOrPause(s, now, label))
        fun stop(label: String) = Decision(action = CruisePlanRunner.stop(s, label))

        val panel = panels.singleOrNull()
        if (panels.size > 1 || rows.isEmpty()) return waitFor()
        val ids = panel?.optJSONArray("stages")
        if (panel != null) {
            if (ids == null || ids.length() !in 1..50 || panel.optInt("instance") == 0) return waitFor()
            val owned = (0 until ids.length()).map { ids.optInt(it) }.toSet()
            if (0 in owned || owned.size != ids.length() || rows.any { it.optInt("instance") !in owned }) return waitFor()
        }
        // A locked placeholder may not have dungeon data yet. Only bound rows
        // participate in scrolling; the selected row itself must be complete.
        val byNumber = mutableMapOf<Int, JSONObject>()
        for (candidate in rows) {
            val n = CruiseDaily.number(candidate, false)
            if (candidate.optInt("stage") <= 0 && n != number) continue
            if (n == null || byNumber.put(n, candidate) != null) return waitFor()
            if (candidate.optInt("stage") > 0 && candidate.optBoolean("skip") != skip) return waitFor()
        }
        val row = byNumber[number]
        if (row?.opt("unlocked") == false) return stop("所选采光关卡尚未解锁")
        if (row != null && (row.opt("unlocked") != true || row.optInt("stage") <= 0)) return waitFor()
        if (row == null && ids != null && byNumber.size == ids.length())
            return stop("游戏中没有所选纺锤关卡，请调整后重新开始")
        val button = CruisePlanRunner.button(f, row, "enter")
        // Non-scrolling layouts still require the exact button and its live hit test.
        if (panel == null || panel.optInt("scroll") == 0) {
            if (s.has(STATE) || button == null || row == null ||
                (panel != null && !row.optBoolean("enterReachable"))) return waitFor()
            return Decision(stage = row)
        }
        val scroll = CruisePlanRunner.button(f, panel, "scroll")?.takeIf { it.role == "thread_scroll" }
            ?: return waitFor()
        val left = panel.optDouble("scrollLeft")
        val right = panel.optDouble("scrollRight")
        val top = panel.optDouble("scrollTop")
        val bottom = panel.optDouble("scrollBottom")
        val position = panel.optDouble("scrollPosition")
        if (!position.isFinite() || left !in 0.0..scroll.x || right !in scroll.x..f.width.toDouble() ||
            top !in 0.0..scroll.y || bottom !in scroll.y..f.height.toDouble() ||
            right - left < 20 || bottom - top < 20) return waitFor()

        val previous = s.optJSONObject(STATE)?.takeIf {
            it.optInt("pid") == f.pid && it.optInt("panel") == panel.optInt("instance") &&
                it.optInt("scroll") == scroll.id && it.optInt("target") == number && it.optBoolean("skip") == skip
        }
        val margin = (bottom - top) * .06
        fun visible(c: CruiseControl) = c.x in left..right && c.y in top + margin..bottom - margin
        if (previous != null) {
            val receipt = s.optJSONObject("lastInput")
            if (receipt?.optString("purpose") != PURPOSE || !receipt.optBoolean("delivered") ||
                receipt.optInt("pid") != f.pid || receipt.optLong("generation") != previous.optLong("generation") ||
                f.generation <= previous.optLong("generation") || f.elapsed <= receipt.optLong("at") ||
                receipt.optLong("at") < previous.optLong("sentAt")) return waitFor("等待纺锤列表滑动确认")
            // ScrollRect keeps moving after pointer-up. Require two matching samples.
            if (abs(previous.optDouble("settling", -10.0) - position) > .003) {
                previous.put("settling", position).put("sample", f.generation)
                return waitFor("等待纺锤列表停稳")
            }
            if (f.generation <= previous.optLong("sample")) return waitFor("等待纺锤列表停稳")
            if (abs(previous.optDouble("position") - position) < .002 && now - receipt.optLong("at") < 900)
                return waitFor("等待纺锤列表移动")
        }
        if (button != null && visible(button)) {
            s.remove(STATE)
            return Decision(stage = row)
        }
        val visibleRows = byNumber.mapNotNull { (n, model) ->
            CruisePlanRunner.button(f, model, "enter")?.takeIf(::visible)?.let { n to it.y }
        }.sortedBy { it.first }
        val direction = when {
            button != null && button.x !in left..right -> return waitFor()
            button != null && button.y > bottom - margin -> -1
            button != null && button.y < top + margin -> 1
            visibleRows.isEmpty() || visibleRows.zipWithNext().any { (a, b) -> b.second <= a.second } -> return waitFor()
            number > visibleRows.last().first -> -1
            number < visibleRows.first().first -> 1
            else -> return waitFor()
        }
        val attempts = previous?.optInt("attempts") ?: 0
        if (attempts >= 5 || direction < 0 && position <= .002 || direction > 0 && position >= .998)
            return stop("未能定位第 ${number} 关，请检查纺锤关卡列表")
        val travel = minOf((bottom - top) * .34, f.height * .35,
            if (direction < 0) scroll.y - top - margin else bottom - margin - scroll.y)
        if (travel < 4) return waitFor()
        s.remove("planNavigation")
        val action = CruisePlanRunner.send(s, f, scroll, "滑动查找纺锤第 ${number} 关", now, PURPOSE)
            ?.copy(dragY = direction * travel / f.height) ?: return waitFor()
        s.put(STATE, JSONObject().put("pid", f.pid).put("panel", panel.optInt("instance"))
            .put("scroll", scroll.id).put("target", number).put("skip", skip).put("position", position)
            .put("attempts", attempts + 1).put("generation", f.generation).put("sentAt", now))
        return Decision(action = action)
    }
}
