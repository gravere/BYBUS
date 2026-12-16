package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** Re-enter the saved job from live controls. Navigation is not evidence of a purchase/result. */
internal object CruiseResume {
    private val navigationPurposes = setOf("recover", "plan_navigate", "plan_team_select", "plan_scroll_formation", "plan_notice", "plan_login", "plan_counter", "plan_level_notice", "plan_scroll_fusion", "plan_scroll_observation", "plan_scroll_shop", "plan_scroll_theme", "plan_scroll_opening_category", "plan_scroll_daily", CruisePopups.ACK, CruisePopups.RECONNECT)
    private val transient = listOf("planNavigation", "navigationRetry", "recoveryFrom", "resumeNavigation",
        "resumeScene", "jobScene", "jobSceneSince", "jobGeneration", "jobFrameAt", "eventState", "eventSince",
        "eventGeneration", "dailyCounterState", "dailyScrollState", "teamReveal", "teamCodeInput",
        "priceWaitAt", "descriptionSignature", "descriptionSent", "manualScene", "manualSince",
        "levelNotice", "levelNoticeAt", "planWait", "unknownBattlePopup", "unknownBattlePopupAt", "openingCategoryScroll")

    fun begin(s: JSONObject, f: CruiseFrame, receipt: JSONObject?, now: Long, automatic:Boolean=false): Boolean {
        // A surface handoff can reach recovery before the normal pending-input
        // branch. Preserve this exact result before settle removes the request.
        val inFlight=s.optJSONObject("pending")
        if(receipt!=null&&inFlight!=null&&receipt.optString("id").isNotBlank()&&
            inFlight.optString("id")==receipt.optString("id")&&inFlight.optInt("pid")==f.pid) {
            CruiseThemes.receipt(s,inFlight,receipt)
            CruiseEgo.receipt(s,receipt)
        }
        if (!CruiseReceipts.settle(s, receipt)) {
            val pending = s.getJSONObject("pending")
            val purpose = pending.optString("purpose")
            val expired = pending.optInt("pid") != f.pid || com.lody.virtual.client.automation.LimbusGestureFrames.receiptExpired(
                pending.optLong("createdAt"),pending.optLong("expires",pending.optLong("createdAt")+2500),now,pending.has("dragY")||pending.has("dragX"),pending.optString("purpose"))
            // Resource operations have their own before/after journal. Hand them back to
            // its reconciler, never fabricate an input receipt or remove that journal.
            val journal = when (purpose) {
                "plan_daily_skip" -> s.has("dailySkipTx")
                "plan_supply_module","plan_supply_box","plan_supply_lunacy" -> s.optJSONObject("supplyTransaction")?.optString("kind")==purpose.removePrefix("plan_supply_")
                "plan_refill" -> s.optJSONObject("planTransaction")?.optString("kind") == "refill"
                "plan_module" -> s.optJSONObject("planTransaction")?.optString("kind") == "module"
                "plan_daily_entry" -> s.optJSONObject("planTransaction")?.optString("kind") == "daily_entry"
                "plan_battle_entry" -> s.has("expectedBattleEntry")
                "plan_shop_buy", "plan_shop_fuse", "plan_shop_service" -> s.has("shopTransaction")
                "plan_observation_review", "plan_observation_confirm" -> s.has("observationTx")
                "plan_start_buffs_review", "plan_start_buffs_confirm" -> s.has("startBuffConfirm")
                "plan_team_confirm" -> s.optString("appliedTeamCode").isNotBlank()&&
                    (s.has("teamTransfer")||s.optJSONObject("teamSnapshot")?.has("_gameFormationId")==true)
                else -> false
            }
            // An explicit Continue can race the parked observer's cancellation receipt.
            // Retain the original request until it replies, without extending its input deadline.
            if (!automatic && s.optString("status")=="paused" && purpose=="plan_module" && journal &&
                pending.optInt("pid")==f.pid && pending.optString("task")==s.optString("id") &&
                pending.optString("id").isNotBlank() && !pending.has("cancelRequestedAt")) {
                pending.put("cancelRequestedAt",now)
            } else if (!expired || purpose !in navigationPurposes && !journal) {
                s.put("label", "上次操作仍待确认，任务进度已保留")
                return false
            } else {
                s.put("unconfirmedInput", JSONObject(pending.toString()))
                s.remove("pending")
            }
        }
        if(!s.has(CruiseTeamRestoration.KEY))CruiseModuleRecovery.begin(s,f,receipt,now,automatic)
        val previousPid = s.optJSONObject("checkpoint")?.optInt("pid") ?: f.pid
        transient.forEach(s::remove)
        if(!automatic){CruisePopups.resumed(s,now);CruiseMirrorEntry.resume(s,f,now)}
        // Keep the import confirmation journal. Its result is reconciled against the
        // same saved slot; resuming is not permission to submit a second import.
        s.optJSONObject("teamApplyWait")?.let {
            if(it.optString("phase")=="select")s.remove("teamApplyWait")
            else it.put("at",now).put("observedAt",f.elapsed)
        }
        s.put("status", "recovering").put("label", "正在返回任务位置")
            .put("resumeStartedAt", now).put("inputEpochStartedAt", now).put("recoverySteps", 0).put("nextActionAt", now)
            .put("resumeTouchAt", f.raw.optJSONObject("lastUserInput")?.optLong("at") ?: 0L)
            .put("phaseSince", now)
        s.remove("roundUnreadSince")
        s.optJSONObject("smartHand")?.remove("waitingSince")
        if (previousPid != f.pid) {
            CruiseMirrorRewards.restartUnsubmittedReview(s,f.pid)
            for (key in listOf(CruiseBattleWait.KEY, "battlePhase", "selected", "descriptionBattle", "descriptionCount",
                "defenseRound", "defenseWaiting", "defenseStarted", "defenseTargets", "defenseReadySince")) s.remove(key)
            // A restarted game must report its floor afresh, rather than keeping a stale
            // PID veto forever. Keep the run's start floor and budget/accounting.
            s.remove("mirrorProgressPid"); s.put("mirrorProgressStale", true)
        }
        // Explicit Continue takes over from the currently observed battle. Preserve
        // the cancelled receipt but never count an unproven old start as a turn.
        if(s.has(CruiseBattleReceipt.KEY)) {s.remove(CruiseBattleReceipt.KEY);s.put("battlePhase","ready")}
        if (s.has("syncWaitSince")) s.put("syncWaitSince", now)
        s.optJSONObject("teamTransfer")?.let {
            it.put("at",now);it.remove("unlocatedSince");it.remove("scrollWaitAt")
        }
        CruiseDefense.resumed(s, now, f.generation)
        CruiseEgo.resumed(s, now, f.generation)
        for (key in listOf("planTransaction", "shopTransaction", "themeRefreshTx","observationTx","startBuffConfirm","mirrorRewardTx","supplyTransaction")) {
            val tx=s.optJSONObject(key) ?: continue
            // A legacy unresolved module must still reconcile against the fresh balances.
            // Reopening the panel is not a new purchase and must not restart a spent timeout.
            if(key=="planTransaction" && tx.optString("kind")=="module" && tx.has("at") &&
                CruiseWaitClock.expired(s,tx.optLong("at"),now))continue
            tx.put("at",now)
        }
        if (CruiseLogin.present(f)) s.remove("loginSentAt")
        return true
    }

    fun awaitingCancellation(pending:JSONObject,now:Long):Boolean =
        pending.has("cancelRequestedAt") && now-pending.optLong("cancelRequestedAt") in 0L..2000L

    fun manualInput(s: JSONObject, at: Long, seen: Long): Boolean =
        at > maxOf(seen, s.optLong("resumeTouchAt")) && at >= s.optLong("inputEpochStartedAt", s.optLong("startedElapsed"))

    /** A never-attempted recovery tap may be recalculated; it cannot settle any job transaction. */
    fun retry(s: JSONObject, receipt: JSONObject, now: Long): Boolean {
        val pending = s.optJSONObject("pending") ?: return false
        if (s.optString("status") != "recovering" || pending.optString("purpose") != "recover" ||
            receipt.optString("id") != pending.optString("id") || receipt.optBoolean("delivered") ||
            !receipt.has("attempted") || receipt.optBoolean("attempted") ||
            now-s.optLong("resumeStartedAt")>CruiseWaitClock.RESPONSE_LIMIT || s.optInt("recoverySteps") >= 18) return false
        s.remove("resumeNavigation"); s.put("nextActionAt", now + 1400)
        return true
    }

    fun next(s: JSONObject, f: CruiseFrame, now: Long, routes: JSONArray = JSONArray()): CruiseBattle.Action? {
        if (now-s.optLong("resumeStartedAt",now)>CruiseWaitClock.RESPONSE_LIMIT || s.optInt("recoverySteps") >= 18)
            return stop(s, "暂未找到任务入口，进度已保留，可再次继续")
        if (CruiseLogin.present(f)) return CruiseLogin.next(s, f, now)
        // Generation is a UI epoch, not a frame sequence. An unchanged page is still
        // observable in distinct captures; don't wait forever for its controls to change.
        if (s.optString("resumeScene") != f.scene) {
            s.put("resumeScene", f.scene).put("resumeSceneAt", now).put("resumeFrameAt", f.elapsed)
            s.remove("resumeNavigation")
            return null
        }
        if (now - s.optLong("resumeSceneAt") < 1000 || f.elapsed <= s.optLong("resumeFrameAt")) return null
        val sent = s.optJSONObject("resumeNavigation")
        if (sent != null && sent.optString("scene") == f.scene) {
            if (CruiseWaitClock.elapsed(s,sent.optLong("at"),now) < 8000) { s.put("label", "正在返回任务位置"); return null }
            if (sent.optInt("attempts") >= 2) return stop(s, "页面暂未响应，进度已保留，可再次继续")
        }
        CruisePlanRunner.informationalClose(f)?.let { return navigate(s, f, it, now) }
        f.controls.singleOrNull { CruiseNavigation.battleMenuResume(it.path) }?.let { return navigate(s, f, it, now) }
        // Settings and inventory can leave their underlying task controls alive. Close
        // their explicit navigation layer before handing the page back to that task.
        close(f, overlaysOnly = true)?.let { return navigate(s, f, it, now) }
        // A rejected hit on an underlying task is evidence of an intervening
        // layer, even when its old task models and lower menu remain active.
        val step = step(s)
        if(s.optJSONObject("blockedNavigation")?.optInt("pid")==f.pid&&
            s.getJSONObject("blockedNavigation").optString("scene")==f.scene)
            close(f)?.let{
                // A stale rejected tap does not justify closing the current mail job's own page.
                // Explicit exit controls for a different foreground layer still unwind normally.
                if(step?.job!=AutomationJob.ClaimMail||!CruiseRewards.ownsMailClose(f,it))
                    return navigate(s,f,it,now)
            }
        else s.remove("blockedNavigation")
        val battle = f.raw.optJSONObject("battle")?.optBoolean("active") == true
        if (battle) {
            if (step != null && step.job !in setOf(AutomationJob.Experience, AutomationJob.Thread, AutomationJob.Mirror, AutomationJob.Battle))
                return stop(s, "当前战斗尚未结束，任务进度已保留")
            return ready(s, f)
        }
        val daily = step?.job in setOf(AutomationJob.Experience, AutomationJob.Thread)
        val entry = s.optJSONObject("expectedBattleEntry")
        if (entry != null && entry.optInt("pid") != f.pid) s.remove("expectedBattleEntry")
        val formationModel = CruisePlanRunner.data(f, "MainUI.FormationUIPanel").singleOrNull()
        val formation = formationModel?.optBoolean("battle") == true
        // Stay on the live formation when its stage/count/cost can be reverified.
        // Mirror setup and team synchronization also own this page; returning Home
        // discards the player's valid position and may re-enter the wrong task.
        if(formationModel!=null && !daily &&
            (step?.job==AutomationJob.Mirror && formationModel.optBoolean("mirrorFormation") ||
                !formation && (s.optBoolean("syncOnly")||s.optBoolean("prepareTeams")||s.optBoolean("teamSyncOnly"))))
            return ready(s,f)
        if(daily && formation && CruiseDaily.resumeEntry(s,f,formationModel!!,step!!,now))return ready(s,f)
        if (daily && formation && !s.has("planTransaction") && !s.has("expectedBattleEntry")) {
            // Manual navigation may have changed stage/batch/team. Return through the
            // live back control and let daily() select and verify the requested settings.
            // The daily list remains alive behind formation. Its nested Back controls
            // must not compete with this panel's own Back when choosing the deepest path.
            f.controls.singleOrNull { it.path.endsWith("/[UIPanel]PersonalityFormationUIPanel(Clone)/[Button]Back") }
                ?.let { return navigate(s, f, it, now) }
            close(f)?.let { return navigate(s, f, it, now) }
            return wait(s, "等待关卡返回按钮")
        }
        val readOnly = s.optBoolean("syncOnly") || s.optBoolean("catalogOnly") || s.optBoolean("prepareTeams")
        val taskPage = taskPage(f, step?.job)
        // A different foreground page can retain the lower navigation bar and
        // old task models underneath it. Unwind its explicit exit first.
        if(!taskPage&&!formation)close(f)?.let{return navigate(s,f,it,now)}
        val mainNavigation = f.controls.any { it.path.contains("LowerMenuButtonSlot") ||
            it.path.contains("EnterMirrorDungeon") || it.path.contains("EnterRewardDungeon") }
        if (taskPage || mainNavigation || readOnly && f.controls.size > 2) {
            if (daily && !formation && !s.has("planTransaction") && !s.has("expectedBattleEntry")) {
                val result = CruisePlanRunner.data(f, "MainUI.BattleResultUIPanel").isNotEmpty()
                if (!result && s.optString("jobState") != "result_seen") {
                    // No result was observed: don't invent a completed run. Already-used
                    // modules stay charged to the task's budget before a new attempt.
                    s.remove("seenBattle")
                    for (key in listOf("selectedCost", "selectedStage", "selectedPid", "selectedAt", "selectedBatch")) s.remove(key)
                }
            }
            return ready(s, f)
        }
        val checkpoint = s.optJSONObject("checkpoint")
        close(f)?.let { return navigate(s, f, it, now) }
        if (checkpoint != null && CruiseNavigation.sameCheckpoint(checkpoint, f)) return ready(s, f)
        val path = checkpoint?.let{CruiseNavigation.route(it, f, routes)?.firstOrNull()}
        f.controls.singleOrNull { it.path == path }?.let { return navigate(s, f, it, now) }
        return wait(s, "正在识别任务入口")
    }

    private fun step(s: JSONObject) = runCatching {
        AutomationPlan.parse(s.getJSONObject("plan")).steps.getOrNull(s.optInt("planStep"))
    }.getOrNull()

    private fun taskPage(f: CruiseFrame, job: AutomationJob?): Boolean {
        val types = when (job) {
            AutomationJob.Experience, AutomationJob.Thread -> setOf("MainUI.ExpDungeonItem", "MainUI.ThreadDungeonItem",
                "MainUI.ThreadDungeonSelectStageButton", "MainUI.BattleResultUIPanel")
            AutomationJob.RefillEnergy -> setOf("MainUI.ChargeEnkephalinByLunacyPanel")
            AutomationJob.MakeModules -> setOf("MainUI.PurchaseEnkephalinModulePanel")
            AutomationJob.ClaimMail -> setOf("MainUI.MailUIPopup")
            AutomationJob.ClaimMissions, AutomationJob.ClaimPass -> setOf("MainUI.BattlePassUIPopup")
            AutomationJob.Mirror -> setOf("MainUI.MirrorDungeonEntranceScrollUIPanel", "Dungeon.Mirror.MirrorDungeonUIManager",
                "MainUI.MirrorDungeonFinishedPanel", "MainUI.MirrorDungeonRewardPopup_Season4",CruiseObservation.PANEL,
                "MainUI.SelectEgoGiftCategorySetUIPanel","MirrorDungeonStartBuffCardUIPanel")
            else -> emptySet()
        }
        return types.any { CruisePlanRunner.data(f, it).isNotEmpty() }
    }

    private fun close(f: CruiseFrame, overlaysOnly: Boolean = false): CruiseControl? {
        if(!overlaysOnly)return CruiseNavigation.close(f)
        val candidates = f.controls.filter { c ->
            val path = c.path
            val last = path.substringAfterLast('/').replace(Regex("\\[[^]]+]"), "").lowercase()
            val overlay = path.contains("OptionPopUp", true) || path.contains("Settings", true) ||
                path.contains("SettingPopup", true) || path.contains("EgoGiftInventoryPanel")
            val energy = path.contains("PurchaseEnkephalinUIPopup") && last == "cancel"
            (energy && !overlaysOnly || CruiseNavigation.reversible(path)) &&
                last in setOf("back", "close", "button_back", "button_close", "backbutton", "closebutton", "cancel", "btn_cancel") &&
                (!overlaysOnly || overlay) && (!path.contains("BattleUI", true) || overlay)
        }
        val depth = candidates.maxOfOrNull { it.path.count { c -> c == '/' } } ?: return null
        return candidates.filter { it.path.count { c -> c == '/' } == depth }.singleOrNull()
    }

    private fun navigate(s: JSONObject, f: CruiseFrame, c: CruiseControl, now: Long): CruiseBattle.Action {
        val old = s.optJSONObject("resumeNavigation")
        val attempts = if (old?.optString("path") == c.path && old.optString("scene") == f.scene) old.optInt("attempts") else 0
        s.put("resumeNavigation", JSONObject().put("scene", f.scene).put("path", c.path).put("at", now).put("attempts", attempts + 1))
            .put("recoverySteps", s.optInt("recoverySteps") + 1).put("label", "正在返回任务位置")
        return CruiseBattle.Action(c, "recover")
    }
    private fun ready(s: JSONObject, f: CruiseFrame): CruiseBattle.Action? {
        if (f.raw.optJSONObject("battle")?.optBoolean("active") != true) {
            s.remove("battlePhase"); s.remove("selected")
        }
        s.put("status", "running").put("label", "继续当前任务").put("checkpoint", f.checkpoint())
        s.remove("jobScene"); s.remove("jobSceneSince"); s.remove("planNavigation"); s.remove("resumeNavigation")
        return null
    }
    private fun wait(s: JSONObject, label: String): CruiseBattle.Action? { s.put("label", label); return null }
    private fun stop(s: JSONObject, label: String): CruiseBattle.Action? { s.put("status", "paused").put("label", label); return null }
}
