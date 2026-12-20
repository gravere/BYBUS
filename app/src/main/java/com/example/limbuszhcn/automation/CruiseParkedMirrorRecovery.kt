package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusGestureFrames
import org.json.JSONObject
import org.json.JSONArray
import java.security.MessageDigest

/**
 * Explicit Continue can look for the existing expedition without handing control
 * to a new process or blessing a different run. This route owns only outer UI
 * navigation: it cannot confirm re-entry, run the task, or change its checkpoint.
 */
internal object CruiseParkedMirrorRecovery {
    internal const val ATTEMPT = "parkedMirrorRoute"
    private const val DIRECTORY = "MainUI.MirrorDungeonEntranceScrollUIPanel"
    private const val SAVE = "Cruise.MirrorSave"
    private const val MAP = "Dungeon.Mirror.MirrorDungeonUIManager"
    private const val ROUTE = "recover"
    private const val WINDOW_MS = 40_000L
    private const val MAX_HOPS = 5
    private val protected = setOf("MainUI.FormationUIPanel", "MirrorDungeonBattleRewardPopup",
        "MirrorDungeonBattleRewardCardUI", CruiseObservation.PANEL, "MirrorDungeonStartBuffCardUIPanel",
        "MainUI.SelectEgoGiftCategorySetUIPanel", "MainUI.MirrorDungeonFinishedPanel")

    private data class Origin(val key: String, val pid: Int, val dungeon: Int, val run: String)
    private data class Frame(val at: Long, val manual: Long, val display: Long, val draws: Long, val drawAt: Long)

    private fun number(o: JSONObject, k: String): Long? = when (val n = o.opt(k)) {
        is Int -> n.toLong()
        is Long -> n
        else -> null
    }

    private fun origin(s: JSONObject): Origin? {
        val scope = s.optJSONObject(CruiseMirrorMapRecovery.SCOPE) ?: return null
        val cp = s.optJSONObject("checkpoint") ?: return null
        val team = s.optJSONObject("teamSnapshot") ?: return null
        val plan = s.optJSONObject("plan") ?: return null
        val task = s.optString("id")
        val profile = s.optString("profileId")
        val pid = scope.optInt("pid")
        val dungeon = scope.optInt("dungeon")
        val run = cp.optString("mirrorRun")
        val floor = run.substringBefore(':').toIntOrNull()?.takeIf { it in 0..14 } ?: return null
        val scopedAt = number(scope, "capturedElapsed") ?: return null
        val slot = team.optInt("_gameFormationId", -1)
        if (task.isBlank() || scope.optString("task") != task || profile.isBlank() || plan.optString("profileId") != profile ||
            team.optString("profileId") != profile || slot !in 0..39 || team.optBoolean("_gameCreatePending") ||
            CruiseTeamChanges.known(team.optString("team_code")) == null || pid <= 0 || cp.optInt("pid") != pid ||
            dungeon <= 0 || cp.optInt("mirrorDungeon") != dungeon ||
            floor < scope.optInt("floor",15) || run != scope.optString("run") && floor == scope.optInt("floor",-1) ||
            cp.opt("battleActive") != false || number(cp, "battle") != 0L ||
            scopedAt <= 0 || number(cp, "capturedAt")?.let { it >= scopedAt } != true ||
            !CruiseMirrorMapRecovery.parkedBrowseAllowed(s,scope)) return null
        val fields = JSONArray(listOf(task, profile, pid, dungeon, run, scopedAt, slot, team.optString("team_code"),
            s.optInt("planStep"),s.optInt("completedInStep"),plan.toString()))
        val binding = MessageDigest.getInstance("SHA-256").digest(fields.toString().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 255) }
        return Origin(binding,pid,dungeon,run)
    }

    private fun read(f: CruiseFrame, now: Long): Frame? {
        val raw = f.raw
        if (!CruiseFrame.current(raw,now) || raw.optInt("pid") != f.pid ||
            raw.optLong("generation") != f.generation || !CruiseEntranceTargets.hasTypedTabs(f) ||
            raw.opt("touchActive") != false || raw.opt("displayTransition") != false ||
            raw.opt("privateDisplay") !is Boolean || !(raw.opt("focused") == true || raw.opt("privateDisplay") == true)) return null
        val at = number(raw, "capturedElapsed")?.takeIf { it > 0 && now-it in 0L..2000 } ?: return null
        val display = number(raw, "displayEpoch")?.takeIf { it >= 0 } ?: return null
        val manual = if (!raw.has("lastUserInput")) 0L else
            raw.optJSONObject("lastUserInput")?.let { number(it,"at") }?.takeIf { it in 0..at } ?: return null
        val draws = number(raw,"displayFrames") ?: 0L
        val drawAt = number(raw,"displayLastFrameElapsed") ?: 0L
        if (raw.opt("privateDisplay") == true && (draws <= 0 || now-drawAt !in 0L..1500)) return null
        return Frame(at,manual,display,draws,drawAt)
    }

    /** Arm only on explicit Continue. An automatic frame recovery or a parked
     * observer must not start navigation. Do not alter the gameplay cutoff. */
    fun arm(s: JSONObject,f: CruiseFrame,now: Long) {
        s.remove(ATTEMPT)
        val o = origin(s) ?: return
        val p = read(f,now) ?: return
        if (s.optString("status")!="recovering" || s.optLong("resumeStartedAt")!=now ||
            s.optLong("inputEpochStartedAt")!=now || p.manual!=s.optLong("resumeTouchAt")) return
        if (f.pid==o.pid && CruiseMirrorMapRecovery.manualCutoff(s,f)!=null &&
            (f.models(MAP).isNotEmpty() || CruiseEntranceSafety.activeBattle(f))) return
        s.put(ATTEMPT,JSONObject().put("origin",o.key)
            .put("task",s.optString("id")).put("host",s.optString("hostSession")).put("pid",f.pid)
            .put("display",p.display).put("width",f.width).put("height",f.height)
            .put("private",f.raw.opt("privateDisplay")).put("epoch",now).put("manual",p.manual)
            .put("visited",JSONObject()))
    }

    fun inProgress(s: JSONObject): Boolean = s.optString("status")=="recovering" && s.has(ATTEMPT)

    fun holdsFrozenTeam(s:JSONObject,f:CruiseFrame):Boolean = inProgress(s) || CruiseInactiveMirrorMigration.ownsTeam(s) ||
        s.optJSONObject(CruiseMirrorMapRecovery.SCOPE)?.let {
            it.optInt("pid")!=f.pid || it.has("consentedSession")
        }==true

    fun continuity(s: JSONObject,f: CruiseFrame?,now: Long) {
        val t=s.optJSONObject(ATTEMPT) ?: return
        if (!inProgress(s)) { s.remove(ATTEMPT); return }
        if (now-t.optLong("epoch") !in 0L..WINDOW_MS) {
            stop(s,"未找到入口，请重试")
            return
        }
        val p=f?.let { read(it,now) }
        if (p!=null && !sameSession(s,t,f,p,now)) {
            stop(s,"画面已变化，请重试")
            return
        }
        val key=t.optJSONObject("sample")?.optString("key")
        if (p==null || key!=null && key!=observedKey(s,t,f)) t.remove("sample")
        if (p==null) t.remove("dispatch")
    }

    private fun sameSession(s: JSONObject,t: JSONObject,f: CruiseFrame,p: Frame,now: Long): Boolean =
        inProgress(s) && t.optString("task")==s.optString("id") && t.optString("host")==s.optString("hostSession") &&
            s.optLong("inputEpochStartedAt")==t.optLong("epoch") && now-t.optLong("epoch") in 0L..WINDOW_MS &&
            f.pid==t.optInt("pid") && p.display==t.optLong("display",-1) && f.width==t.optInt("width") &&
            f.height==t.optInt("height") && f.raw.opt("privateDisplay")==t.opt("private") && p.manual==t.optLong("manual",-1)

    private fun bound(s: JSONObject,t: JSONObject): Origin? =
        origin(s)?.takeIf { it.key==t.optString("origin") }

    /** Only this still-live, unused explicit browsing authority can precede a late login. */
    fun coldTitleOrigin(s: JSONObject,f:CruiseFrame,now:Long):String? {
        val t=s.optJSONObject(ATTEMPT) ?: return null
        val p=read(f,now) ?: return null
        if(!sameSession(s,t,f,p,now)||t.optJSONObject("visited")?.length()!=0||
            t.has("dispatch")||s.has("pending")||s.has("resumeNavigation")||s.optInt("recoverySteps")!=0)
            return null
        return bound(s,t)?.key
    }

    private fun navKey(c:CruiseControl) = "nav:${c.id}:${c.path}:${c.x}:${c.y}"

    private fun directoryState(f:CruiseFrame,o:Origin):Pair<String,Boolean>? {
        // A read on a different popup/owner can never bridge two directory samples.
        if(CruiseEntranceSafety.protectedSurface(f) || CruisePopups.present(f) || CruiseMirrorScenes.eventPresent(f))return null
        val d=f.models(DIRECTORY).singleOrNull() ?: return null
        val proof=d.optJSONObject("existingDirectory")
        val same=proof!=null && f.models(SAVE).singleOrNull()?.let { sameRun(o,it) }==true &&
            sameRun(o,d) && sameRun(o,proof) && d.optInt("instance")!=0 &&
            proof.opt("schema")==1 && proof.optInt("panel")==d.optInt("instance") &&
            proof.optInt("item")!=0 && d.optInt("entryConfirm")==0 && d.optInt("entryCancel")==0
        val identity=if(same) "old:${d.optInt("instance")}:${proof?.optInt("item")}" else "directory:${d.optInt("instance")}"
        return identity to same
    }

    private fun observedKey(s:JSONObject,t:JSONObject,f:CruiseFrame):String? =
        bound(s,t)?.let { o->directoryState(f,o)?.first ?: browse(f)?.let(::navKey) }

    private fun stable(t: JSONObject,key: String,f: CruiseFrame,p: Frame): Boolean {
        val sample=t.optJSONObject("sample")
        val delta=p.at-(sample?.optLong("at")?:0)
        if (sample?.optString("key")!=key || delta !in 0..2000 || f.generation<sample.optLong("generation")) {
            t.put("sample",JSONObject().put("key",key).put("at",p.at)
                .put("generation",f.generation).put("draws",p.draws))
            return false
        }
        return delta>=300 && f.generation>sample.optLong("generation") &&
            (f.raw.opt("privateDisplay")!=true || p.draws>sample.optLong("draws") && p.drawAt>sample.optLong("at"))
    }

    private fun sameRun(o: Origin, m: JSONObject) =
        number(m,"dungeon")==o.dungeon.toLong() && CruiseNavigation.mirrorRun(m)==o.run

    /** No unknown Back, confirmation, new run, payout, or shop control. */
    private fun browse(f: CruiseFrame): CruiseControl? {
        val b=f.raw.optJSONObject("battle") ?: return null
        if (b.opt("active")!=false || number(b,"controllerId")!=0L || b.optInt("egoAnimation")!=0 ||
            b.optBoolean("outroPlaying") || b.optBoolean("outroTouch") ||
            CruiseEntranceSafety.protectedSurface(f) || CruisePopups.present(f) || CruiseMirrorScenes.eventPresent(f) ||
            CruiseShop.present(f) || protected.any { f.models(it).isNotEmpty() } ||
            f.models(DIRECTORY).isNotEmpty() || f.models(MAP).isNotEmpty()) return null
        val c = if (CruiseEntranceSafety.knownInspection(f)) CruiseEntranceSafety.verifiedClose(f)
            else CruiseEntranceTargets.stageEntry(f,true) ?: CruiseEntranceTargets.stageMapBack(f)
                ?: CruiseEntranceTargets.bottomTab(f,"Stage") ?: CruiseEntranceTargets.bottomTab(f,"Lobby")
        return c?.takeIf { CruiseEntranceTargets.qaAllows(f,it) &&
            CruiseEntranceTargets.reachableControl(f,it.id)==it && CruiseNavigation.rejoinControl(f,it) }
    }

    fun next(s: JSONObject,f: CruiseFrame,now: Long): CruiseBattle.Action? {
        val t=s.optJSONObject(ATTEMPT) ?: return null
        if (!inProgress(s)) return null
        val o=bound(s,t) ?: return stop(s,"任务或队伍已变化")
        val p=read(f,now) ?: return wait(s,t,"等待游戏加载")
        if (!sameSession(s,t,f,p,now)) return stop(s,"画面已变化，请重试")
        if (p.at<=t.optLong("epoch") || p.at<=t.optLong("lastAt") || f.generation<=t.optLong("lastGen") ||
            t.has("sent") || t.has("dispatch")) return wait(s,t,"等待游戏加载")
        if (CruiseEntranceSafety.activeBattle(f))
            return stop(s,"未能确认原战斗")
        val visible=f.models(SAVE)
        if (visible.size>1 || visible.any { it.opt("running")==true && !sameRun(o,it) })
            return stop(s,"探索进度不一致")
        if (f.models(MAP).isNotEmpty())
            return stop(s,"请确认当前探索")
        if (f.models(DIRECTORY).isNotEmpty()) {
            val (identity,same)=directoryState(f,o) ?: return stop(s,"请先处理当前弹窗")
            if (!stable(t,identity,f,p)) { s.put("label","正在读取镜像迷宫"); return null }
            if(same&&CruiseInactiveMirrorMigration.offer(s,f,now,o.dungeon,o.run))return null
            return stop(s,if(same) "已找到现有探索"
                else "未找到原探索")
        }
        val c=browse(f) ?:return wait(s,t,"正在查找任务入口")
        val visited=t.getJSONObject("visited")
        if (visited.has(c.path)) return wait(s,t,"等待游戏响应")
        if (visited.length()>=MAX_HOPS) return stop(s,"未找到探索入口")
        if (!fitsGuestWindow(t,now)) return stop(s,"查找入口超时")
        if (!stable(t,navKey(c),f,p)) { s.put("label","正在查找探索入口"); return null }
        // Reserve the exact second-frame target; the dispatcher consumes this once.
        visited.put(c.path,true)
        t.put("dispatch",JSONObject().put("path",c.path).put("id",c.id).put("at",p.at).put("generation",f.generation))
        t.remove("sample")
        s.put("label","正在查找原探索")
        return CruiseBattle.Action(c,ROUTE)
    }

    /** A distinct, temporary cutoff for the exact navigation action only. */
    fun dispatchCutoff(s: JSONObject,f: CruiseFrame,c: CruiseControl,purpose: String,now: Long,request: String): Long? {
        if (purpose!=ROUTE || request.isBlank()) return null
        val t=s.optJSONObject(ATTEMPT) ?: return null
        if (bound(s,t)==null || t.has("sent")) return null
        val p=read(f,now) ?:return null
        val d=t.optJSONObject("dispatch") ?:return null
        if (!sameSession(s,t,f,p,now) || !fitsGuestWindow(t,now) || p.at<=t.optLong("epoch") || browse(f)!=c ||
            d.optInt("id")!=c.id || d.optString("path")!=c.path || d.optLong("generation")!=f.generation ||
            d.optLong("at")!=p.at) return null
        t.remove("dispatch")
        t.put("sent",d.put("request",request).put("created",now))
        return p.manual+1
    }

    private fun fitsGuestWindow(t:JSONObject,now:Long):Boolean =
        now-t.optLong("epoch") in 0L..(WINDOW_MS-LimbusGestureFrames.START_WINDOW_MS)

    /** A new page alone cannot settle a missing, old, or rejected hop. */
    fun receipt(s: JSONObject,pending: JSONObject,result: JSONObject,now: Long): Boolean {
        val t=s.optJSONObject(ATTEMPT) ?: return false
        val d=t.optJSONObject("sent") ?: return false
        val id=d.optString("request")
        if (id.isBlank() || pending.optString("id")!=id || result.optString("id")!=id) return false
        val at=number(result,"at")
        if (pending.optString("task")!=t.optString("task") || pending.optInt("pid")!=t.optInt("pid") ||
            pending.optString("purpose")!=ROUTE || pending.optString("path")!=d.optString("path") ||
            pending.optInt("control")!=d.optInt("id") || pending.optLong("generation")!=d.optLong("generation") ||
            pending.optLong("displayEpoch",-1)!=t.optLong("display",-2) ||
            pending.optLong("createdAt")!=d.optLong("created") || at==null || at !in d.optLong("created")..now ||
            result.opt("attempted")!=true || result.opt("delivered")!=true) {
            stop(s,"进入失败，请重试")
        } else {
            t.remove("sent")
            t.put("lastAt",at).put("lastGen",d.getLong("generation"))
        }
        return true
    }

    fun stop(s: JSONObject,label: String): CruiseBattle.Action? {
        s.remove(ATTEMPT)
        s.put("status","paused").put("label",label)
        return null
    }

    private fun wait(s: JSONObject,t: JSONObject,label: String): CruiseBattle.Action? {
        t.remove("sample");s.put("label",label)
        return null
    }
}
