package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusGestureFrames
import org.json.JSONObject
import java.security.MessageDigest
import kotlin.math.abs

/** The launch intent is not a title permit. It can acquire exactly one only
 * after a clean, foreground cold-load stream produces the same typed title twice. */
internal object CruiseLateColdSavedTitle {
    private const val KEY = "lateColdSavedTitle"
    private const val PURPOSE = "plan_login"
    private const val WAIT_MS = 40_000L
    private const val READY_MS = 8_000L
    private const val OPEN_MS = 60_000L
    private const val FRESH_MS = 2_000L
    private val bootstrapModels = setOf("Cruise.Localization", "LoginSceneManager")
    private val foregroundDisplay = setOf("idle","parked","ready")
    private val passiveTitlePaths = setOf(
        "[Script]LoginSceneManager/[Canvas]/Button_AllCacheClear",
        "[Script]LoginSceneManager/[Canvas]/Button_SwitchAccount"
    )

    fun owns(s: JSONObject): Boolean = s.has(KEY)
    fun resetForExplicitContinue(s: JSONObject) { s.remove(KEY) }

    private fun number(o: JSONObject, name: String): Long? = when (val v = o.opt(name)) {
        is Int -> v.toLong()
        is Long -> v
        else -> null
    }

    private fun original(s: JSONObject): String? {
        val words = listOf("checkpoint", CruiseMirrorMapRecovery.SCOPE, "teamSnapshot", "plan")
            .map { s.optJSONObject(it)?.toString() ?: return null }
        return MessageDigest.getInstance("SHA-256")
            .digest(org.json.JSONArray(words).toString().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    private fun complete(s: JSONObject, f: CruiseFrame, now: Long): Long? {
        val r = f.raw
        val at = number(r, "capturedElapsed") ?: return null
        val w = number(r, "displayEpoch") ?: return null
        if (at <= 0L || now - at !in 0L..FRESH_MS || w < 0L || f.pid <= 0 ||
            f.generation <= 0L || f.width <= 0 || f.height <= 0 ||
            !CruiseFrame.current(r, now) || r.optInt("pid") != f.pid || r.optLong("generation") != f.generation ||
            !CruiseEntranceTargets.hasTypedTabs(f) || r.opt("status") != "observing" ||
            r.opt("displayState") !in foregroundDisplay || r.opt("focused") != true || r.opt("privateDisplay") != false ||
            r.opt("truncated") != false || r.opt("touchActive") != false || r.opt("displayTransition") != false ||
            r.opt("teamCodeEditor") != false || r.has("lastUserInput") ||
            CruiseEntranceSafety.activeBattle(f) ||
            CruisePopups.present(f) || s.optLong("resumeTouchAt", -1) != 0L) return null
        return at
    }

    private fun window(w: JSONObject?, f: CruiseFrame, since: Long, now: Long): Boolean {
        if (w == null || w.opt("foreground") != true || w.opt("focused") != true || w.optInt("pid") != f.pid) return false
        val at = number(w, "observedElapsed") ?: return false
        return at in since..now && now - at <= FRESH_MS
    }

    /** The native snapshot only emits LoginSceneManager if a raw control
     * path points at it. Its exact cache/account buttons are passive witnesses
     * only; the unready owner must have no start trigger or other surface. */
    private fun bootstrapOwner(f: CruiseFrame): Int? {
        val r = f.raw
        val rows = r.optJSONArray("controls") ?: return null
        val mods = r.optJSONArray("models") ?: return null
        if (rows.length() !in 1..passiveTitlePaths.size ||
            number(r,"totalControls")?.let { it >= rows.length() } != true ||
            mods.length() !in 1..2 || r.optJSONObject("inventory")?.opt("ready") == true) return null
        val paths = HashSet<String>()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: return null
            val parts = row.optJSONArray("path") ?: return null
            val path = (0 until parts.length()).joinToString("/") { parts.optString(it) }
            if (row.opt("role") != "" || path !in passiveTitlePaths || !paths.add(path)) return null
        }
        val models = (0 until mods.length()).map { mods.optJSONObject(it) ?: return null }
        if (models.map { it.optString("type") }.toSet().size != models.size ||
            models.any { it.optString("type") !in bootstrapModels }) return null
        return models.singleOrNull { it.optString("type") == "LoginSceneManager" }
            ?.takeIf { it.opt("inputReady") == false }?.optInt("instance")?.takeIf { it != 0 }
    }

    /** Only a consumed host Continue/notification READY ticket can start this path.
     * An explicit overlay tap at an arbitrary page cannot acquire it later. */
    fun arm(s: JSONObject, f: CruiseFrame, launch: CruiseNotificationResume.Launch, now: Long) {
        if (s.has(KEY) || s.optString("status") != "recovering" || s.optString("hostSession").isBlank() ||
            s.optLong("resumeStartedAt") != now ||
            s.optLong("inputEpochStartedAt") != now || now - launch.openedAt !in 0L until OPEN_MS) return
        val at = complete(s, f, now)?.takeIf { it in launch.openedAt until now } ?: return
        if (!window(launch.window, f, launch.openedAt, now)) return
        val owner = bootstrapOwner(f) ?: return
        val route = CruiseParkedMirrorRecovery.coldTitleOrigin(s,f,now) ?: return
        val identity = CruiseMirrorMapRecovery.coldTitleScopeKey(s,f) ?: return
        val invariant = original(s) ?: return
        s.put(KEY, JSONObject().put("state","waiting").put("origin",route).put("scope",identity)
            .put("invariant",invariant).put("pid",f.pid).put("display",f.raw.getLong("displayEpoch"))
            .put("width",f.width).put("height",f.height).put("epoch",now).put("opened",launch.openedAt)
            .put("cutoff",at).put("deadline",minOf(now+WAIT_MS,launch.openedAt+OPEN_MS))
            .put("bootOwner",owner).put("lastAt",at).put("lastGeneration",f.generation))
    }

    private fun retire(y: JSONObject) { y.put("state","retired") }

    private fun context(s: JSONObject, f: CruiseFrame, y: JSONObject, now: Long): Long? {
        val at = complete(s, f, now) ?: return null
        if (now >= y.getLong("deadline") || at < y.getLong("cutoff") ||
            s.optLong("resumeStartedAt") != y.getLong("epoch") || s.optLong("inputEpochStartedAt") != y.getLong("epoch") ||
            f.pid != y.getInt("pid") || f.width != y.getInt("width") || f.height != y.getInt("height") ||
            f.raw.optLong("displayEpoch",-1) != y.getLong("display") ||
            original(s) != y.getString("invariant") ||
            CruiseMirrorMapRecovery.coldTitleScopeKey(s,f) != y.getString("scope") ||
            CruiseParkedMirrorRecovery.coldTitleOrigin(s,f,now) != y.getString("origin")) return null
        return at
    }

    private fun sameTitle(y: JSONObject, t: CruiseColdSavedTitle.Title): Boolean =
        t.owner == y.optInt("owner") && t.c.id == y.optInt("control") &&
            abs(t.c.x-y.optDouble("x")) <= 1.0 && abs(t.c.y-y.optDouble("y")) <= 1.0

    /** Run even when the planner cannot execute: an obscured, unknown,
     * handoff, partial, or intervening manually touched frame retires the ticket. */
    fun observe(s: JSONObject, f: CruiseFrame?, w: JSONObject?, now: Long) {
        val y = s.optJSONObject(KEY) ?: return
        val status = y.optString("state")
        if (status == "used" || status == "retired") return
        if (status == "proposed" || f == null || !window(w,f,y.getLong("opened"),now)) { retire(y); return }
        val at = context(s,f,y,now)
        if (at == null || at < y.getLong("lastAt") || f.generation < y.getLong("lastGeneration")) {
            retire(y); return
        }
        val title = CruiseColdSavedTitle.exactTitle(f,now)
        if (title == null || f.raw.opt("displayState") != "ready") {
            // Native prepare can lag the first true title capture while still
            // foreground. Keep the intent only, never count it as a ready sample.
            if (status != "waiting" || (title?.owner ?: bootstrapOwner(f)) != y.getInt("bootOwner")) {
                retire(y); return
            }
            y.put("lastAt",at).put("lastGeneration",f.generation)
            return
        }
        if (status == "waiting") {
            if (title.owner != y.getInt("bootOwner") || at <= y.getLong("epoch") ||
                at <= y.getLong("lastAt") || f.generation <= y.getLong("lastGeneration")) { retire(y); return }
            y.put("state","sampled").put("firstAt",at).put("firstGeneration",f.generation)
                .put("owner",title.owner).put("control",title.c.id).put("x",title.c.x).put("y",title.c.y)
                .put("deadline",minOf(y.getLong("deadline"),at+READY_MS))
        } else if (!sameTitle(y,title)) { retire(y); return }
        val advanced = at > y.getLong("lastAt") && f.generation > y.getLong("lastGeneration")
        y.put("lastAt",at).put("lastGeneration",f.generation)
        y.remove("approvedAt"); y.remove("approvedGeneration")
        if (advanced && at-y.getLong("firstAt") >= 120L && f.generation > y.getLong("firstGeneration") &&
            remaining(y,now)) {
            y.put("approvedAt",at).put("approvedGeneration",f.generation)
                .put("windowAt",w!!.getLong("observedElapsed"))
        }
    }

    private fun remaining(y: JSONObject, now: Long) =
        y.getLong("deadline")-now >= LimbusGestureFrames.START_WINDOW_MS

    private fun currentTitle(s: JSONObject,f:CruiseFrame,y:JSONObject,now:Long): CruiseColdSavedTitle.Title? {
        val at=context(s,f,y,now) ?: return null
        if (f.raw.opt("displayState") != "ready" || !remaining(y,now) ||
            now-y.optLong("windowAt",0) !in 0L..FRESH_MS ||
            y.optLong("approvedAt") != at || y.optLong("approvedGeneration") != f.generation) return null
        return CruiseColdSavedTitle.exactTitle(f,now)?.takeIf { sameTitle(y,it) }
    }

    fun next(s: JSONObject, f:CruiseFrame, now:Long): CruiseBattle.Action? {
        val y = s.optJSONObject(KEY) ?: return null
        if (y.optString("state") != "sampled") return null
        val title = currentTitle(s,f,y,now) ?: return null
        y.put("state","proposed")
        return CruiseBattle.Action(title.c,PURPOSE)
    }

    /** Consumes even if the request is rejected/cancelled later. No receipt or
     * return to the title makes this same launch eligible a second time. */
    fun dispatch(s:JSONObject,f:CruiseFrame,c:CruiseControl,purpose:String,now:Long):Long? {
        val y=s.optJSONObject(KEY) ?: return null
        if (purpose != PURPOSE || y.optString("state")!="proposed") return null
        val title=currentTitle(s,f,y,now)
        if (title?.c != c) { retire(y); return null }
        y.put("state","used")
        return y.getLong("cutoff")
    }
}
