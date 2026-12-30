package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusSmartInput
import org.json.JSONObject

/** A focused tap can be delivered while the original attack stays selected.
 * Retry only that unchanged slot, never the whole hand or a blind toggle. */
internal object FocusedGuardCorrection {
    private const val KEY = "focusedGuardTap"

    fun remember(f: CruiseFrame, move: JSONObject, input: JSONObject, now: Long) {
        val target = input.optInt("target")
        if (!move.optBoolean("requireGuard") || move.has(KEY) || move.optBoolean("repair") ||
            move.optInt("original") != target || move.optInt("unit") == 0 ||
            f.raw.optLong("displayEpoch", -1) < 0 || f.raw.optLong("capturedElapsed") <= 0 ||
            input.optInt("slotEnd") != 0 || input.optInt("picked") == 0) return
        val board = LimbusSmartInput.focusedGuardBoard(f.raw, input.optInt("action"), target) ?: return
        move.put(KEY, JSONObject().put("board", board).put("started", now)
            .put("epoch", f.raw.getLong("displayEpoch")).put("pid", f.pid)
            .put("target", target).put("generation", f.generation)
            .put("control", input.getInt("control")).put("picked", input.getInt("picked")))
    }

    fun delivered(hand: JSONObject, input: JSONObject, pending: JSONObject, at: Long) {
        val move = hand.optJSONArray("moves")?.optJSONObject(hand.optInt("at")) ?: return
        val tx = move.optJSONObject(KEY) ?: return
        val sent = pending.optJSONObject("smartInput") ?: return
        val expected = if (tx.has("reopened")) "open" else "card"
        val scope = listOf("pid", "battleController", "battleRound").joinToString("/") { pending.optInt(it).toString() }
        if (hand.optString("scope") != scope || tx.optLong("generation") != pending.optLong("generation") ||
            tx.optLong("epoch") != pending.optLong("displayEpoch", -1) ||
            tx.optInt("pid") != pending.optInt("pid") || input.optInt("slotEnd") != 0 ||
            sent.optString("stage") != expected || input.optString("stage") != expected ||
            input.optInt("skill", -1) != 0 || input.optInt("action") != move.optInt("action") ||
            listOf("control", "picked", "target").any { input.optInt(it) != tx.optInt(it) } ||
            listOf("control", "action", "identity", "target", "picked").any {
                input.optInt(it) == 0 || input.optInt(it) != sent.optInt(it)
            }) return
        tx.put("delivered", at)
    }

    fun next(s: JSONObject, hand: JSONObject, move: JSONObject, row: JSONObject, f: CruiseFrame,
             target: JSONObject?, now: Long): CruiseDefense.Decision? {
        val tx = move.optJSONObject(KEY) ?: return null
        val raw = f.raw
        val b = raw.optJSONObject("battle") ?: return null
        val reopened = tx.has("reopened")
        val at = tx.optLong("delivered")
        val started = tx.getLong("started")
        val place = tx.getInt("target")
        fun hold(message: String): CruiseDefense.Decision {
            s.put("label", message)
            return CruiseDefense.Decision(true)
        }
        fun stop(): CruiseDefense.Decision {
            s.put("status", "paused")
            return hold("守备未确认，已保留原选招和目标")
        }
        // An actual picker belongs to the normal target-only path.
        if (!b.optBoolean("selectedAll") || b.optBoolean("guardDrawing") || row.optBoolean("selectedDefense")) {
            move.remove(KEY)
            return null
        }
        if (!reopened && at == 0L) return null
        if (s.has("pending")) return hold("等待守备操作回执")
        if (at <= 0L || now - at !in 0..4200 || now - started !in 0..7500 ||
            f.pid != tx.optInt("pid") || raw.optLong("displayEpoch", -1) != tx.optLong("epoch") ||
            raw.optBoolean("touchActive") || raw.optBoolean("displayTransition") ||
            (raw.optJSONObject("lastUserInput")?.optLong("at") ?: -1) >= started ||
            row.optInt("unit") != move.optInt("unit") || row.optInt("picked") != tx.optInt("picked") ||
            row.optInt("targetAction") != place) return stop()
        val time = raw.optLong("capturedElapsed")
        if (f.generation <= tx.optLong("generation") || time <= at || time > now ||
            raw.optBoolean("truncated") || target == null || target.optInt("action") != place) {
            tx.remove("read")
            return hold("等待守备目标就绪")
        }
        if (LimbusSmartInput.focusedGuardBoard(raw, row.optInt("action"), place) != tx.getString("board"))
            return stop()
        val equipped = row.optBoolean("equipped")
        if (reopened && !equipped) return hold("正在展开原守备栏")
        val control = FocusedGuard.control(f, row) ?: return hold("等待守备栏归位")
        val key = listOf(control.id, target.optInt("control"), equipped).joinToString("/")
        if (tx.optString("read") != key) {
            tx.put("read", key).put("readGeneration", f.generation).put("readTime", time)
            return hold("核对指定守备")
        }
        if (f.generation <= tx.optLong("readGeneration") || time <= tx.optLong("readTime") ||
            time - at < (if (reopened) 200 else 600) || time - tx.optLong("readTime") < 100)
            return hold("核对指定守备")
        val input = if (!equipped) {
            hand.put("guardTapReopens", hand.optInt("guardTapReopens") + 1)
            tx.put("reopened", true).put("control", control.id).put("generation", f.generation)
            tx.remove("delivered")
            tx.remove("read")
            JSONObject().put("stage", "open").put("skill", 0).put("control", control.id)
                .put("action", row.getInt("action")).put("identity", row.getInt("identity"))
                .put("picked", row.getInt("picked")).put("target", place)
        } else {
            val pair = FocusedGuard.pair(f, row, target) ?: return hold("等待守备连线就绪")
            move.remove(KEY)
            move.put("paired", true).put("splitOnly", true).put("aimedGuardTarget", place)
                .put("guardControl", control.id)
            hand.put("guardPairs", hand.optInt("guardPairs") + 1)
                .put("guardTapLinks", hand.optInt("guardTapLinks") + 1)
            pair
        }
        input.put("guardBoard", tx.getString("board")).put("guardAfter", started)
            .put("guardEpoch", tx.getLong("epoch")).put("unit", row.getInt("unit"))
        hand.put("stage", input.getString("stage")).put("since", now).put("generation", f.generation)
        s.put("smartInput", input).put("phaseSince", now)
            .put("label", if (equipped) "补连原守备目标" else "重新打开原守备栏")
        return CruiseDefense.Decision(true, CruiseBattle.Action(control, SmartBattle.PURPOSE))
    }
}
