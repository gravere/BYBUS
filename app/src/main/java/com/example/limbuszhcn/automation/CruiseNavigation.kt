package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

internal data class CruiseControl(val id: Int, val path: String, val labels: List<String>, val x: Double, val y: Double,
    val role: String = "")
internal data class CruiseFrame(val pid: Int, val generation: Long, val elapsed: Long, val width: Int, val height: Int,
    val controls: List<CruiseControl>, val scene: String, val raw: JSONObject) {
    // Rows may bind in place (e.g. a second confirmation). Match live
    // objects in one pass without materialising all models on every lookup.
    fun models(type:String):List<JSONObject> {
        val source=raw.optJSONArray("models")?:return emptyList()
        var matches:ArrayList<JSONObject>?=null
        for(i in 0 until source.length()) {
            val row=source.optJSONObject(i)?:continue
            if(row.optString("type")!=type)continue
            if(matches==null)matches=ArrayList(1)
            matches.add(row)
        }
        return matches?:emptyList()
    }
    fun checkpoint() = checkpoint(null)
    fun checkpoint(previous:JSONObject?) = JSONObject().put("scene", scene).put("pid", pid)
        .put("paths", JSONArray(controls.map { it.path })).put("capturedAt", elapsed)
        .put("battleDescriptions",JSONArray(controls.filter{it.role=="battle_description"}.map{it.path}))
        .put("battle", raw.optJSONObject("battle")?.optInt("controllerId") ?: 0)
        .put("battleActive", raw.optJSONObject("battle")?.let {
            it.opt("active") == true || it.optInt("egoAnimation") != 0
        } == true)
        .put("battleRound", raw.optJSONObject("battle")?.takeIf { it.opt("turnKnown")==true }?.optInt("round"))
        .put("mirrorRun", CruiseNavigation.mirrorRun(this))
        .put("mirrorDungeon", models("Cruise.MirrorSave").singleOrNull()?.optInt("dungeon")?.takeIf{it>0})
        .put("lastInputAt", raw.optJSONObject("lastUserInput")?.optLong("at") ?: 0L)
        .also { if(it.optBoolean("battleActive"))CruiseBattleRejoin.record(it,raw.optJSONObject("battle"),previous) }
    companion object {
        fun current(json:JSONObject?,now:Long):Boolean = json!=null&&json.optString("status")=="observing"&&
            !json.optBoolean("truncated")&&now-json.optLong("receivedElapsed",-1) in 0..2500&&
            (!json.has("capturedElapsed") || json.optLong("capturedElapsed")>0 &&
                now-json.optLong("capturedElapsed") in 0..2500) &&
            json.optInt("pid")>0&&json.optLong("generation")>0
        fun read(json: JSONObject?, now: Long): CruiseFrame? {
            if (!current(json,now)) return null
            requireNotNull(json)
            val width = json.optInt("width"); val height = json.optInt("height")
            if (width <= 0 || height <= 0) return null
            val source = json.optJSONArray("controls") ?: return null
            EquippedRoster.check(json.optJSONArray("formations"))
            val paths = HashSet<String>()
            val controls = (0 until source.length()).mapNotNull { i ->
                val value = source.optJSONObject(i) ?: return@mapNotNull null
                // Disabled/unlocated controls are still part of the scene key.
                val path = value.optJSONArray("path")?.let { p ->
                    (0 until p.length()).joinToString("/") { p.optString(it) }.also(paths::add)
                }.orEmpty()
                if (!value.optBoolean("enabled") || !value.optBoolean("located") || !value.optBoolean("centered")) return@mapNotNull null
                if(value.has("navigationReachable")&&!value.getBoolean("navigationReachable"))return@mapNotNull null
                val x = value.optDouble("x"); val y = value.optDouble("y")
                if (path.isBlank() || path.length > 2048 || !x.isFinite() || !y.isFinite() || x !in 0.0..<width.toDouble() || y !in 0.0..<height.toDouble()) return@mapNotNull null
                val labels = value.optJSONArray("labels")?.let { p -> (0 until p.length()).map { p.optString(it).trim() } }.orEmpty()
                CruiseControl(value.optInt("id"), path, labels, x, y, value.optString("role"))
            }
            // IDs and labels can change with pooling/localization. The actual visible control paths own the scene.
            val bytes = MessageDigest.getInstance("SHA-256").digest(paths.sorted().joinToString("\n").toByteArray())
            val digest=buildString(24) {
                val hex="0123456789abcdef"
                for(i in 0 until 12) {
                    val octet=bytes[i].toInt() and 255
                    append(hex[octet ushr 4]);append(hex[octet and 15])
                }
            }
            return CruiseFrame(json.getInt("pid"), json.getLong("generation"), json.getLong("receivedElapsed"),
                width, height, controls, digest, json)
        }
    }
}

internal object CruiseNavigation {
    private val prohibited = Regex("purchase|payment|gacha|extract|claim|refill|cacheclear|switchaccount|logout|delete|abandon|stopdungeon", RegexOption.IGNORE_CASE)
    private val navigation = Regex("(^|[/_])(tab|back|close|home|menu|navigation|setting|lobby)([/_]|$)|Button_(Back|Close)|BackButton|CloseButton", RegexOption.IGNORE_CASE)
    private fun normalized(path: String) = path.replace(Regex("\\[[^]/]+]"), "")
    internal fun closePath(path:String)=normalized(path).substringAfterLast('/').lowercase() in
        setOf("back","close","cancel","button_back","button_close","backbutton","closebutton","btn_cancel","btn_close","btn_back")
    internal fun battleMenuResume(path: String) = path == "[Script]BattleUIRoot/[Canvas]BattleFrontUI/[Script]BattlePopupController/[Canvas]OptionPopUp/Prefab_OptionPopUp(Clone)/[Rect]Active/[Rect]ButtonField/[Button]Resumption"
    private const val MIRROR_ENTRANCE = "[Canvas]RatioMainUI/[Rect]PanelRoot/[UIPanel]MirrorDungeonEntranceScrollUIPanel(Clone)/"
    private const val MIRROR_CHECK = MIRROR_ENTRANCE + "[Rect]CheckPopup/"
    private const val MIRROR_REENTER = MIRROR_CHECK + "PanelGroup/PopupBase/Container/[Script]ReEntryPanel/[Button]ConfirmReEnter"

    // An account can have one existing mirror run. These typed save fields may
    // corroborate its directory entry; they do not identify a Unity battle.
    internal fun mirrorRun(f:CruiseFrame):String? = mirrorRun(f.models("Cruise.MirrorSave").singleOrNull())
    internal fun mirrorRun(save:JSONObject?):String? {
        if(save==null || save.opt("running")!=true || save.opt("ended")!=false || save.opt("cleared")!=false ||
            save.opt("hard") !is Boolean || save.opt("infinity") !is Boolean ||
            listOf("floor","clearedFloor","theme").any{save.opt(it) !is Number})return null
        val floor=save.optInt("floor",-1)
        val cleared=save.optInt("clearedFloor",-2)
        val theme=save.optInt("theme",0)
        if(floor !in 0..14 || cleared !in -1..floor || theme<=0)return null
        return listOf(floor,cleared,theme,save.getBoolean("hard"),save.getBoolean("infinity")).joinToString(":")
    }

    /** Re-check the exact live control and native reachability, when emitted.
     * Untagged exact menu buttons still receive the Guest's same-frame hit test. */
    internal fun rejoinControl(f:CruiseFrame,c:CruiseControl):Boolean {
        val controls=f.raw.optJSONArray("controls")?:return false
        val raw=(0 until controls.length()).mapNotNull(controls::optJSONObject)
            .filter{it.optInt("id")==c.id}.singleOrNull()?:return false
        val path=raw.optJSONArray("path")?:return false
        return c.id!=0&&raw.opt("enabled")==true&&raw.opt("located")==true&&raw.opt("centered")==true&&
            (!raw.has("navigationReachable")||raw.opt("navigationReachable")==true)&&
            (0 until path.length()).joinToString("/"){path.optString(it)}==c.path
    }

    /** A typed running entrance can only open its review or the exact existing
     * run confirmation, never a new run, mode switch, or reward dialog. */
    internal fun existingMirrorContinuation(f:CruiseFrame,entrance:JSONObject):CruiseControl? {
        if(!CruiseEntranceTargets.hasTypedTabs(f) || mirrorRun(entrance)==null ||
            entrance.optInt("entryConfirm")!=0 || entrance.optInt("entryCancel")!=0)return null
        val confirm=entrance.optInt("resumeConfirm")
        if(confirm!=0) {
            // The entrance's own typed re-entry modal is allowed. Unrelated
            // protected panels still own input, even if a button survives behind them.
            if(listOf("MirrorDungeonExitPopup","MirrorDungeonProgressPopup","InfinityFloorCheckModal",
                    "InfinityExtremeFloorCheckModal","MainUI.TextOkUIPopup","MainUI.MinimalTextOkUIPopup",
                    "MainUI.PurchaseEnkephalinModulePanel","MainUI.ChargeEnkephalinByLunacyPanel",
                    "MainUI.ChargeEnkephalinByEnkephalinBoxPanel").any{f.models(it).isNotEmpty()})return null
            return CruisePlanRunner.button(f,entrance,"resumeConfirm")?.takeIf{it.path==MIRROR_REENTER}
        }
        if(entrance.optInt("resumeCancel")!=0 || CruiseEntranceSafety.protectedSurface(f) ||
            f.controls.any { it.path.startsWith(MIRROR_CHECK) })return null
        return CruisePlanRunner.button(f,entrance,"enter")?.takeIf {
            it.path.startsWith(MIRROR_ENTRANCE) && it.path.endsWith("/button_enter")
        }
    }

    fun reversible(path: String): Boolean = !CruiseEntranceSafety.protectedNavigationPath(path) &&
        (closePath(path) || !prohibited.containsMatchIn(path) &&
            (battleMenuResume(path) || navigation.containsMatchIn(normalized(path))))

    /** Prefer explicit foreground dismissal controls. A shop/gacha ancestor does
     * not make its Close button a purchase. Native raycasts filter covered exits. */
    fun close(frame:CruiseFrame):CruiseControl? {
        // Generic navigation owns no reward/exit/confirmation action. This must
        // also hold for legacy frames, missing typed tabs and absent models:
        // a reward's Cancel opens discard, it is not a harmless Back button.
        if(CruiseEntranceSafety.protectedSurface(frame))return null
        val candidates=frame.controls.filter{closePath(it.path)&&!it.path.contains("BattleUI",true)}
        val source=frame.raw.optJSONArray("controls")
        val foreground=(0 until (source?.length()?:0)).mapNotNull{source?.optJSONObject(it)}
            .filter{it.optBoolean("navigationReachable")}.map{it.optInt("id")}.toSet()
        val visible=candidates.filter{it.id in foreground}.ifEmpty{candidates}
        val depth=visible.maxOfOrNull{it.path.count{c->c=='/'}}?:return null
        return visible.filter{it.path.count{c->c=='/'}==depth}.singleOrNull()
    }
    fun sameCheckpoint(checkpoint: JSONObject, frame: CruiseFrame): Boolean {
        if (checkpoint.optInt("pid") != frame.pid) return false
        val savedBattle = checkpoint.optInt("battle")
        val battle = frame.raw.optJSONObject("battle")
        if (savedBattle != 0 && battle?.optBoolean("active") == true && battle.optInt("controllerId") != savedBattle) return false
        if (checkpoint.optString("scene") == frame.scene) return true
        if(savedBattle!=0&&battle?.optBoolean("active")==true&&battle.optInt("controllerId")==savedBattle) {
            val touch=frame.raw.optJSONObject("lastUserInput")
            val touched=touch?.optString("path").orEmpty()
            if(battleMenuResume(touched)&&(touch?.optLong("at")?:0L)>checkpoint.optLong("lastInputAt")) {
                val before=checkpoint.optJSONArray("paths")
                val paths=(0 until (before?.length()?:0)).map{before!!.optString(it)}.toSet()
                val menu=touched.substringBeforeLast('/')+"/"
                val descriptions=checkpoint.optJSONArray("battleDescriptions")
                val transient=(0 until (descriptions?.length()?:0)).map{descriptions!!.optString(it)}.toSet()
                val remaining=paths.filterNot{it.startsWith(menu)||it in transient}.toSet()
                val current=frame.controls.filter{it.role!="battle_description"}.map{it.path}.toSet()
                if(touched in paths&&remaining.isNotEmpty()&&remaining==current)return true
            }
        }
        // A paused task does not stop the game's animation. Its next turn is the same position
        // only within the same live battle and without intervening manual game navigation.
        return savedBattle != 0 && battle?.optBoolean("active") == true &&
            battle.optInt("controllerId") == savedBattle &&
            (frame.raw.optJSONObject("lastUserInput")?.optLong("at") ?: 0L) <= checkpoint.optLong("lastInputAt")
    }

    /** Returns only an already recorded reversible edge. Unknown paths never become blind back presses. */
    fun route(checkpoint: JSONObject, frame: CruiseFrame, routes: JSONArray): List<String>? {
        if (checkpoint.optInt("pid") != frame.pid) return null
        if (sameCheckpoint(checkpoint, frame)) return emptyList()
        // An old transition is not consent to dismiss today's protected owner.
        // Purpose-specific battle resume and settlement are handled separately.
        if(CruiseEntranceSafety.protectedSurface(frame))return null
        // A witnessed menu transition can be reversed only through a unique explicit back/close control.
        // Unknown modals and battles have no implicit global Back action.
        val close = frame.controls.filter { reversible(it.path) &&
            (battleMenuResume(it.path) || normalized(it.path).substringAfterLast('/').lowercase() in setOf("back", "close", "button_back", "button_close", "backbutton", "closebutton")) }
            .singleOrNull()
        if (close != null && (battleMenuResume(close.path) || !close.path.contains("Battle", true))) {
            val witnessed = (0 until routes.length()).mapNotNull { routes.optJSONObject(it) }.any {
                it.optInt("pid") == frame.pid && it.optString("from") == checkpoint.optString("scene") &&
                    it.optString("to") == frame.scene && reversible(it.optString("control"))
            }
            if (witnessed) return listOf(close.path)
        }
        data class Node(val scene: String, val path: List<String>)
        val queue = ArrayDeque<Node>(); queue.add(Node(frame.scene, emptyList()))
        val seen = mutableSetOf(frame.scene)
        while (queue.isNotEmpty() && seen.size <= 100) {
            val node = queue.removeFirst()
            if (node.path.size >= 6) continue
            for (i in 0 until routes.length()) {
                val edge = routes.optJSONObject(i) ?: continue
                if (edge.optInt("pid") != frame.pid || edge.optString("from") != node.scene) continue
                val control = edge.optString("control"); val target = edge.optString("to")
                if (!reversible(control) || target.isBlank()) continue
                val path = node.path + control
                if (target == checkpoint.optString("scene")) return path
                if (seen.add(target)) queue.add(Node(target, path))
            }
        }
        return null
    }

    fun battleControl(frame: CruiseFrame, policy: String, selected: Boolean): CruiseControl? {
        val battle = frame.raw.optJSONObject("battle") ?: return null
        if (!battle.optBoolean("supported") || !battle.optBoolean("active")) return null
        if (selected && (!battle.optBoolean("selectedAll") || !battle.optBoolean("endEnabled"))) return null
        val role = if (selected) "battle_start" else if (policy == "damage") "battle_damage" else "battle_winrate"
        return frame.controls.filter { it.role == role && !prohibited.containsMatchIn(it.path) }.singleOrNull()
    }
}
