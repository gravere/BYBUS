package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusMirrorDirectoryEvidence
import org.json.JSONArray
import org.json.JSONObject

/** Re-enter the saved job from live controls. Navigation is not evidence of a purchase/result. */
internal object CruiseResume {
    private const val BATTLE_REJOIN = "battleRejoin"
    private const val NETWORK_BATTLE = "battleNetworkInterrupted"
    private val battleInputs = setOf("select", "start", "battle_defense", SmartBattle.PURPOSE, "battle_description", "battle_outro")
    private val battleJobs = setOf(AutomationJob.Mirror, AutomationJob.Experience, AutomationJob.Thread, AutomationJob.Battle)
    private val navigationPurposes = setOf("recover", LimbusMirrorDirectoryEvidence.PURPOSE, LimbusMirrorDirectoryEvidence.REFRESH, "plan_navigate", "plan_team_select", "plan_scroll_formation", "plan_notice", "plan_login", "plan_counter", "plan_level_notice", "plan_scroll_fusion", "plan_scroll_observation", "plan_scroll_shop", "plan_scroll_theme", "plan_scroll_opening_category", "plan_scroll_daily", "plan_scroll_thread", CruisePopups.ACK, CruisePopups.RECONNECT)
    private val transient = listOf("planNavigation", "navigationRetry", "recoveryFrom", "resumeNavigation",
        "resumeScene", "resumeLocation", "driveDirectoryRead", "jobScene", "jobSceneSince", "jobGeneration", "jobFrameAt", "eventState", "eventSince",
        "eventGeneration", "dailyCounterState", "dailyScrollState", "teamReveal", "teamCodeInput",
        "priceWaitAt", "descriptionSignature", "descriptionSent", "manualScene", "manualSince",
        "levelNotice", "levelNoticeAt", "planWait", "unknownBattlePopup", "unknownBattlePopupAt", "openingCategoryScroll")

    private fun battleCheckpoint(s:JSONObject):JSONObject? {
        if(step(s)?.job?.let{it !in battleJobs}==true)return null
        return s.optJSONObject("checkpoint")?.takeIf {
            it.opt("battleActive")==true && it.optInt("pid")>0 && it.optInt("battle")!=0
        }
    }

    private fun anchor(s:JSONObject)=battleCheckpoint(s)?.let {
        JSONObject(it.toString()).put("step",s.optInt("planStep")).put("completed",s.optInt("completedInStep"))
    }
    private fun battleInput(p:JSONObject)=p.optString("purpose") in battleInputs || p.optString("purpose").startsWith("battle_ego_")
    // This hold only controls playback. Selection, overclock and Start still
    // require their own receipts. Match CruiseEgo.receipt during a handoff too.
    private fun uncertainReceipt(p:JSONObject,r:JSONObject)=p.optString("purpose")!="battle_ego_speed" &&
        r.opt("delivered")!=true&&
        (r.opt("attempted")!=false||p.optBoolean("guardStartRetry")||p.has("selectionUnchangedSince"))

    fun battleRecoveryPending(s:JSONObject)=s.has(BATTLE_REJOIN)||s.has(NETWORK_BATTLE)

    /** A new guest may publish before a frame-loss timeout requests takeover. */
    fun oldBattleInput(s:JSONObject,f:CruiseFrame):Boolean {
        val p=s.optJSONObject("pending")?:return false
        val pid=p.optInt("pid")
        return pid>0&&pid!=f.pid&&battleInput(p)&&(battleRecoveryPending(s)||battleCheckpoint(s)!=null)
    }

    /** Called only for a positively typed network modal, including while an
     * unrelated pending operation prevents the usual popup scheduler branch. */
    fun networkInterrupted(s:JSONObject) {
        val prior=s.optJSONObject(BATTLE_REJOIN)?:s.optJSONObject(NETWORK_BATTLE)?:anchor(s)
            ?.also{s.put(NETWORK_BATTLE,it)}?:return
        prior.remove("sample")
    }

    fun networkReceipt(s:JSONObject,p:JSONObject,r:JSONObject) {
        val prior=s.optJSONObject(BATTLE_REJOIN)?:s.optJSONObject(NETWORK_BATTLE)?:return
        if(!battleInput(p)||p.optString("id").isBlank()||p.optString("id")!=r.optString("id")||
            p.optInt("pid")!=prior.optInt("pid")||p.optInt("battleController")!=prior.optInt("battle"))return
        if(uncertainReceipt(p,r))prior.put("uncertain",JSONObject(p.toString()))
    }

    /** Call on the first live frame after the network owner cleared its modal,
     * before the regular planner can overwrite the pre-disconnect checkpoint. */
    fun networkRecovered(s:JSONObject,f:CruiseFrame,now:Long):Boolean {
        val n=s.optJSONObject("popupNetwork")
        if(s.optString("status")!="running"||s.has("pending")||CruisePopups.present(f)||
            n?.optBoolean("halted")==true)return false
        if(!s.has(NETWORK_BATTLE) && (n==null||!n.has("clearAt")||n.optBoolean("rejoinHandled")||battleCheckpoint(s)==null))return false
        if(!begin(s,f,null,now,automatic=true))return false
        n?.put("rejoinHandled",true)
        return true
    }

    fun begin(s: JSONObject, f: CruiseFrame, receipt: JSONObject?, now: Long, automatic:Boolean=false): Boolean =
        beginInternal(s,f,receipt,now,automatic,null)

    fun beginFromLaunch(s:JSONObject,f:CruiseFrame,receipt:JSONObject?,now:Long,
        launch:CruiseNotificationResume.Launch):Boolean =
        launch.consumeFor(s)&&beginInternal(s,f,receipt,now,false,launch)

    private fun beginInternal(s:JSONObject,f:CruiseFrame,receipt:JSONObject?,now:Long,automatic:Boolean,
        launch:CruiseNotificationResume.Launch?):Boolean {
        val explicitParkedResume = !automatic && s.optString("status")=="paused"
        if(CruiseConsentedMirrorTrial.owns(s)) {
            if(explicitParkedResume) {
                val old=CruiseMirrorMapRecovery.unstartedCheckpoint(s,f.pid)?:return false
                // Try on a copy. Failure to arm the bounded directory path
                // cannot drop a checkpoint or fall through to an ordinary job.
                if(!beginInternal(old,f,receipt,now,false,launch)||!CruiseParkedMirrorRecovery.inProgress(old))return false
                s.keys().asSequence().toList().forEach{s.remove(it)}
                old.keys().forEach{k->s.put(k,old.get(k))}
                return true
            }
            if(automatic)CruiseConsentedMirrorTrial.interrupt(s)
            s.remove("takeoverRequested")
            return false
        }
        if(CruiseInactiveMirrorMigration.offered(s))return false
        if(automatic&&CruiseInactiveMirrorMigration.inProgress(s)) {
            s.remove("takeoverRequested")
            CruiseInactiveMirrorMigration.stop(s,"探索确认中断，未重试；原断点已保留")
            return false
        }
        if (automatic && CruiseParkedMirrorRecovery.inProgress(s)) {
            s.remove("takeoverRequested")
            CruiseParkedMirrorRecovery.stop(s,"查找中断，请重试")
            return false
        }
        val continuing=automatic&&s.optJSONObject(BATTLE_REJOIN)!=null&&s.optLong("resumeStartedAt") in 1..now
        val rejoin=s.optJSONObject(BATTLE_REJOIN) ?: (s.optJSONObject(NETWORK_BATTLE) ?: anchor(s))
            ?.also{s.put(BATTLE_REJOIN,it);s.remove(NETWORK_BATTLE)}
        // A surface handoff can reach recovery before the normal pending-input
        // branch. Preserve the exact result before settle removes the request.
        val inFlight=s.optJSONObject("pending")
        fun uncertain(p:JSONObject) {
            val saved=JSONObject(p.toString())
            s.put("unconfirmedInput",saved)
            rejoin?.put("uncertain",saved)
        }
        if(inFlight!=null&&receipt!=null&&receipt.optString("id").isNotBlank()&&receipt.optString("id")==inFlight.optString("id")) {
            val sameProcess=inFlight.optInt("pid")==f.pid
            if(rejoin!=null&&battleInput(inFlight)&&!sameProcess) {
                // A restart cannot turn an old receipt into a new session's turn.
                uncertain(inFlight);s.remove("pending")
            } else if(sameProcess) {
                CruiseThemes.receipt(s,inFlight,receipt)
                if(rejoin!=null) {
                    CruiseBattleReceipt.begin(s,f,receipt,now)
                    SmartBattle.rejected(s,inFlight,receipt)
                }
                CruiseEgo.receipt(s,receipt)
                if(rejoin!=null&&battleInput(inFlight)&&uncertainReceipt(inFlight,receipt))uncertain(inFlight)
            }
        }
        if (!CruiseReceipts.settle(s, receipt)) {
            val pending = s.getJSONObject("pending")
            val purpose = pending.optString("purpose")
            val expired = pending.optInt("pid") != f.pid || com.lody.virtual.client.automation.LimbusGestureFrames.receiptExpired(
                pending.optLong("createdAt"),pending.optLong("expires",pending.optLong("createdAt")+2500),now,CruiseReceipts.dragging(pending),pending.optString("purpose"))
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
            } else if (expired && rejoin!=null && battleInput(pending)) {
                // Allow read-only re-entry after the old queue expired, but never
                // retry the old card, turn Start, or infer a successful receipt.
                if(purpose!="battle_ego_speed" || pending.optInt("pid")!=f.pid ||
                    pending.optString("task")!=s.optString("id") || pending.optString("id").isBlank())
                    uncertain(pending)
                s.remove("pending")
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
        if(!automatic){
            CruisePopups.resumed(s,now)
            if(rejoin==null)CruiseMirrorEntry.resume(s,f,now)
        }
        rejoin?.remove("sample")
        if(rejoin!=null) {
            val direct=explicitParkedResume && launch==null
            CruiseReopenedHand.arm(s,rejoin,f,direct)
            CruiseBattleRejoin.arm(s,rejoin,f,direct,now)
        }
        // Keep the import confirmation journal. Its result is reconciled against the
        // same saved slot; resuming is not permission to submit a second import.
        s.optJSONObject("teamApplyWait")?.let {
            if(it.optString("phase")=="select")s.remove("teamApplyWait")
            else it.put("at",now).put("observedAt",f.elapsed)
        }
        s.put("status", "recovering").put("label", "正在返回任务位置")
            .put("inputEpochStartedAt", now).put("nextActionAt", now)
        if(!continuing)s.put("resumeStartedAt",now).put("recoverySteps",0)
            .put("resumeTouchAt",if(automatic && rejoin!=null) {
                // Never absorb a touch at reconnect without a service readback.
                val readback = s.optLong("resumeTouchAt").takeIf {
                    s.optInt("touchPid")==f.pid && rejoin.optInt("pid")==f.pid &&
                        f.raw.optJSONObject("lastUserInput")?.optLong("at")==it
                } ?: 0L
                maxOf(rejoin.optLong("lastInputAt"),readback)
            } else f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0L)
        // Recovering the same battle is a readback, not a fresh card/E.G.O retry budget.
        if(!automatic||rejoin==null) {
            s.put("phaseSince",now);s.remove("roundUnreadSince")
            SmartBattle.resumed(s,now)
            if (explicitParkedResume) OrdinaryLink.armGuardReview(s,f,now)
        }
        if (previousPid != f.pid) {
            CruiseMirrorRewards.restartUnsubmittedReview(s,f.pid)
            if(rejoin==null)for (key in listOf(CruiseBattleWait.KEY, "battlePhase", "selected", "descriptionBattle", "descriptionCount",
                "defenseRound", "defenseWaiting", "defenseStarted", "defenseTargets", "defenseReadySince")) s.remove(key)
            // A restarted game must report its floor afresh, rather than keeping a stale
            // PID veto forever. Keep the run's start floor and budget/accounting.
            s.remove("mirrorProgressPid"); s.put("mirrorProgressStale", true)
        }
        s.optJSONObject(CruiseBattleReceipt.KEY)?.let { check ->
            if(rejoin!=null)rejoin.put("startCheck",JSONObject(check.toString()).apply {
                // The same original receipt can still reconcile. Its partial
                // pre-interruption observations cannot form post-reconnect proof.
                for(k in listOf("readyFrame","transitionGeneration","transitionAt","transitionEpoch","transitionDraws"))remove(k)
            }) else s.put("battlePhase","ready")
            s.remove(CruiseBattleReceipt.KEY)
        }
        if (s.has("syncWaitSince")) s.put("syncWaitSince", now)
        s.optJSONObject("teamTransfer")?.let {
            it.put("at",now);it.remove("unlocatedSince");it.remove("scrollWaitAt")
        }
        if(rejoin==null) {
            CruiseDefense.resumed(s, now, f.generation)
            CruiseEgo.resumed(s, now, f.generation)
        }
        for (key in listOf("planTransaction", "shopTransaction", "themeRefreshTx","observationTx","startBuffConfirm","mirrorRewardTx","supplyTransaction")) {
            val tx=s.optJSONObject(key) ?: continue
            // A legacy unresolved module must still reconcile against the fresh balances.
            // Reopening the panel is not a new purchase and must not restart a spent timeout.
            if(key=="planTransaction" && tx.optString("kind")=="module" && tx.has("at") &&
                CruiseWaitClock.expired(s,tx.optLong("at"),now))continue
            // Continue is not a new shop payment. Keep a submitted operation's
            // original reconciliation deadline; otherwise repeated recovery can
            // postpone the same unresolved receipt forever. Receipt inspection
            // still runs before timeout. A device reboot resets monotonic time.
            if(key=="shopTransaction" && tx.optString("phase")=="sent" && tx.has("at") &&
                tx.optLong("at") in 0L..now)continue
            tx.put("at",now)
        }
        if (CruiseLogin.present(f)) {
            s.remove("loginSentAt")
            s.remove("titleConnectingSince")
            s.remove("titleNetworkFrame")
            s.remove("titleConnectBudget")
        }
        if(!automatic) {
            CruiseLateColdSavedTitle.resetForExplicitContinue(s)
            CruiseColdSavedTitle.arm(s,f,now)
            if(explicitParkedResume) {
                CruiseParkedMirrorRecovery.arm(s,f,now)
                if(launch!=null)CruiseLateColdSavedTitle.arm(s,f,launch,now)
            } else s.remove(CruiseParkedMirrorRecovery.ATTEMPT)
        }
        return true
    }

    fun awaitingCancellation(pending:JSONObject,now:Long):Boolean =
        pending.has("cancelRequestedAt") && now-pending.optLong("cancelRequestedAt") in 0L..2000L

    fun manualInput(s: JSONObject, at: Long, seen: Long): Boolean =
        at > maxOf(seen, s.optLong("resumeTouchAt")) && at >= s.optLong("inputEpochStartedAt", s.optLong("startedElapsed"))

    /** A never-attempted recovery tap may be recalculated; it cannot settle any job transaction. */
    fun retry(s: JSONObject, receipt: JSONObject, now: Long): Boolean {
        val pending = s.optJSONObject("pending") ?: return false
        if (s.optString("status") != "recovering" ||
            pending.optString("purpose") !in setOf("recover",LimbusMirrorDirectoryEvidence.PURPOSE) ||
            receipt.optString("id") != pending.optString("id") || receipt.optBoolean("delivered") ||
            !receipt.has("attempted") || receipt.optBoolean("attempted") ||
            now-s.optLong("resumeStartedAt")>CruiseWaitClock.RESPONSE_LIMIT || s.optInt("recoverySteps") >= 18) return false
        val anchor=s.optJSONObject(BATTLE_REJOIN)
        if(anchor!=null) {
            // A dispatched recovery action is never repeated. A fresh hit-test
            // rejection before DOWN may release only this exact navigation attempt.
            val visits=anchor.optJSONObject("visited")
            val key="${pending.optInt("pid")}:${pending.optString("path")}"
            if(visits?.optLong(key)!=pending.optLong("generation",-1)||
                anchor.optJSONObject("retryUsed")?.has(key)==true)return false
            val used=anchor.optJSONObject("retryUsed")?:JSONObject().also{anchor.put("retryUsed",it)}
            used.put(key,true);visits?.remove(key);anchor.remove("sample")
        }
        s.remove("resumeNavigation"); s.put("nextActionAt", now + 1400)
        return true
    }

    private fun mismatchedMapProcess(s:JSONObject,f:CruiseFrame):Boolean =
        s.optJSONObject(CruiseMirrorMapRecovery.SCOPE)?.let{it.optInt("pid")!=f.pid}==true

    /** No unverified new process can become the provenance for a later Continue. */
    fun rememberCheckpoint(s:JSONObject,f:CruiseFrame) {
        if(!mismatchedMapProcess(s,f)&&!CruiseParkedMirrorRecovery.inProgress(s)&&
            !CruiseInactiveMirrorMigration.inProgress(s) && !CruisePlanRunner.entryHandoff(s,f))
            s.put("checkpoint",f.checkpoint(s.optJSONObject("checkpoint")))
    }

    fun next(s: JSONObject, f: CruiseFrame, now: Long, routes: JSONArray = JSONArray()): CruiseBattle.Action? {
        if(CruiseInactiveMirrorMigration.inProgress(s))return CruiseInactiveMirrorMigration.next(s,f,now)
        if (StandaloneHelm.hold(s, f, now)) return null
        if (now-s.optLong("resumeStartedAt",now)>CruiseWaitClock.RESPONSE_LIMIT || s.optInt("recoverySteps") >= 18)
            return stop(s, "暂未找到任务入口，进度已保留，可再次继续")
        CruiseColdSavedTitle.interruptUnlessCurrentTitle(s,f,f.raw,now)
        if (CruiseLogin.present(f)) {
            if(CruiseParkedMirrorRecovery.inProgress(s) && CruiseLogin.choosingAccount(f))
                return CruiseParkedMirrorRecovery.stop(s,"请先登录原账号")
            if(CruiseLateColdSavedTitle.owns(s))return CruiseLateColdSavedTitle.next(s,f,now)
            if(CruiseColdSavedTitle.needed(s,f)&&!CruiseColdSavedTitle.observe(s,f,now))return null
            return CruiseLogin.next(s,f,now)
        }
        if(CruiseMirrorLink.ownsRetry(s,f)) {
            CruiseMirrorLink.adoptRetry(s,f)
            return ready(s,f)
        }
        s.optJSONObject(BATTLE_REJOIN)?.let{return rejoinBattle(s,it,f,now)}
        if(CruiseParkedMirrorRecovery.inProgress(s))return CruiseParkedMirrorRecovery.next(s,f,now)
        // A familiar lobby or map in a new process is not an inactive run rebind.
        // Stop before ready() can overwrite the original checkpoint or authorize navigation.
        if(mismatchedMapProcess(s,f))return if(CruiseColdSavedTitle.awaiting(s,now))
            wait(s,"等待游戏登录")
        else stop(s,"未能确认原探索")
        // Generation is a UI epoch, not a frame sequence. An unchanged page is still
        // observable in distinct captures; don't wait forever for its controls to change.
        // Tabs and game panels are pooled. An unchanged transform path does
        // not make a newly selected tab the page that received the last tap.
        val location=CruiseLocation.stamp(f)
        if (s.optString("resumeScene") != f.scene || (s.has("resumeLocation")&&s.optString("resumeLocation")!=location)) {
            s.put("resumeLocation",location).put("resumeScene", f.scene).put("resumeSceneAt", now).put("resumeFrameAt", f.elapsed)
            s.remove("resumeNavigation")
            return null
        }
        if(!s.has("resumeLocation"))s.put("resumeLocation",location)
        if (now - s.optLong("resumeSceneAt") < 1000 || f.elapsed <= s.optLong("resumeFrameAt")) return null
        val sent = s.optJSONObject("resumeNavigation")
        if (sent != null && sent.optString("scene") == f.scene) {
            if (CruiseWaitClock.elapsed(s,sent.optLong("at"),now) < 8000) { s.put("label", "正在返回任务位置"); return null }
            if (sent.optInt("attempts") >= 2) return stop(s, "页面暂未响应，进度已保留，可再次继续")
        }
        val typed = CruiseEntranceTargets.hasTypedTabs(f)
        val step = step(s)
        val battle = if (typed) CruiseEntranceSafety.activeBattle(f) else f.raw.optJSONObject("battle")?.optBoolean("active") == true
        val preflight = typed && !CruiseSupply.pending(s) && CruiseExistingMirror.pending(s)
        val job = if (preflight) AutomationJob.Mirror else step?.job
        val ownedBattle = !typed || job==null || job==AutomationJob.Battle ||
            CruisePlanRunner.ownsNavigationBattle(s,f)
        if (battle && !ownedBattle) return stop(s, "当前不是这项任务的战斗，已保留现有进度")
        val activeShop = job==AutomationJob.Mirror && (CruiseShop.present(f) || s.has("shopTransaction"))
        val ownResolution = job==AutomationJob.Mirror && CruiseMirrorRewards.present(s,f)
        if (!typed) {
            CruisePlanRunner.informationalClose(f)?.let { return navigate(s, f, it, now) }
        }
        if (ownedBattle)
            f.controls.singleOrNull { CruiseNavigation.battleMenuResume(it.path) }?.let { return navigate(s, f, it, now) }
        // The task owner must reconcile protected windows. A generic interface
        // search must neither close those windows nor reach through them.
        if (typed) {
            // A pass remains visible behind its item receipt. Navigating Back
            // here would discard the only proof and reopen it in a loop.
            if(!battle && job==AutomationJob.ClaimMail && s.optBoolean("claimSent") &&
                f.models("MainUI.MailUIPopup").size==1 && f.models("ElementListUIPopup").size==1)
                return ready(s,f)
            if (!battle && (job==AutomationJob.ClaimPass || job==AutomationJob.ClaimMissions) &&
                f.models("MainUI.BattlePassUIPopup").size==1 &&
                (!CruiseEntranceSafety.protectedSurface(f) ||
                    s.optBoolean("claimSent") && f.models("ElementListUIPopup").size==1))
                return ready(s,f)
            if ((job==AutomationJob.Mirror || CruiseRewards.needsLobby(job) && !s.optBoolean("claimSent")) &&
                !activeShop && !ownResolution)
                CruiseEntranceSafety.dailyExitForMirror(s,f,now)?.let { return navigate(s,f,it,now) }
            if (!CruiseEntranceSafety.protectedSurface(f)) {
                val exit = CruiseEntranceSafety.verifiedClose(f)
                if (exit!=null && (job!=AutomationJob.ClaimMail || !CruiseRewards.ownsMailClose(f,exit)))
                    return navigate(s,f,exit,now)
            }
            if (ownResolution || activeShop) return ready(s,f)
            if(!preflight && !battle && step!=null && CruiseEnergy.completedPanel(s,f)!=null)
                return ready(s,f,"上一步已完成，正在返回任务")
            if (CruiseEntranceSafety.protectedSurface(f) && !battle &&
                !taskPage(f,job) && !CruiseSupply.pending(s) && !s.has("existingMirrorTx"))
                return wait(s,"当前窗口需要保留，等待可确认的巡航入口")
        } else {
            close(f, overlaysOnly = true)?.let { return navigate(s, f, it, now) }
            if (ownResolution) return ready(s,f)
            if(s.optJSONObject("blockedNavigation")?.optInt("pid")==f.pid&&
                s.getJSONObject("blockedNavigation").optString("scene")==f.scene)
                close(f)?.let{
                    if(step?.job!=AutomationJob.ClaimMail||!CruiseRewards.ownsMailClose(f,it))
                        return navigate(s,f,it,now)
                }
        }
        val blocked=s.optJSONObject("blockedNavigation")
        if(blocked?.optInt("pid")!=f.pid || blocked?.optString("scene")!=f.scene) s.remove("blockedNavigation")
        if (battle) {
            if (job != null && job !in setOf(AutomationJob.Experience, AutomationJob.Thread, AutomationJob.Mirror, AutomationJob.Battle))
                return stop(s, "当前战斗不属于计划任务，已保留进度")
            return ready(s, f)
        }
        val daily = job in setOf(AutomationJob.Experience, AutomationJob.Thread)
        val entry = s.optJSONObject("expectedBattleEntry")
        if (entry != null && entry.optInt("pid") != f.pid) s.remove("expectedBattleEntry")
        val formationModel = CruisePlanRunner.data(f, "MainUI.FormationUIPanel").singleOrNull()
        val formation = formationModel?.optBoolean("battle") == true
        // Stay on the live formation when its stage/count/cost can be reverified.
        // Mirror setup and team synchronization also own this page; returning Home
        // discards the player's valid position and may re-enter the wrong task.
        if(formationModel!=null && !daily &&
            (job==AutomationJob.Mirror && formationModel.optBoolean("mirrorFormation") ||
                !formation && (s.optBoolean("syncOnly")||s.optBoolean("prepareTeams")||s.optBoolean("teamSyncOnly"))))
            return ready(s,f)
        if(daily && formation && CruiseDaily.resumeEntry(s,f,formationModel!!,step!!,now))return ready(s,f)
        if (daily && formation && !s.has("planTransaction") && !s.has("expectedBattleEntry")) {
            // Manual navigation may have changed stage/batch/team. Return through the
            // live back control and let daily() select and verify the requested settings.
            // The daily list remains alive behind formation. Its nested Back controls
            // must not compete with this panel's own Back when choosing the deepest path.
            f.controls.singleOrNull { it.path.endsWith("/[UIPanel]PersonalityFormationUIPanel(Clone)/[Button]Back") &&
                (!typed || CruiseEntranceTargets.reachableControl(f,it.id)!=null) }
                ?.let { return navigate(s, f, it, now) }
            if (!typed) close(f)?.let { return navigate(s, f, it, now) }
            return wait(s, "等待关卡返回按钮")
        }
        val readOnly = s.optBoolean("syncOnly") || s.optBoolean("catalogOnly") || s.optBoolean("prepareTeams")
        val taskPage = taskPage(f, job)
        // Fresh startup and resume must agree on the same reachable entry.
        if(!typed&&!taskPage&&!formation)close(f)?.let{return navigate(s,f,it,now)}
        val driving = job in setOf(AutomationJob.Mirror,AutomationJob.Experience,AutomationJob.Thread)
        val mainNavigation = if (typed) !CruiseEntranceSafety.protectedSurface(f) &&
            (CruiseRewards.atLobby(f,job) || CruiseEnergy.atEntry(s,f,job) ||
                CruiseEntranceTargets.bottomTab(f,"Lobby")!=null || driving &&
                (CruiseEntranceTargets.bottomTab(f,"Stage")!=null ||
                    CruiseEntranceTargets.stageMapBack(f)!=null ||
                    CruiseEntranceTargets.stageEntry(f,job==AutomationJob.Mirror)!=null))
        else f.controls.any {
            it.path.contains("LowerMenuButtonSlot") || it.path.contains("EnterMirrorDungeon") ||
                it.path.contains("EnterRewardDungeon")
        }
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
        if (!typed) close(f)?.let { return navigate(s, f, it, now) }
        if (checkpoint != null && CruiseNavigation.sameCheckpoint(checkpoint, f)) return ready(s, f)
        // Legacy routes record a transition, not what the button did. Do not
        // replay them as permission to touch unknown controls in typed frames.
        if (!typed) {
            val path = checkpoint?.let { CruiseNavigation.route(it, f, routes)?.firstOrNull() }
            f.controls.singleOrNull { it.path == path }?.let { return navigate(s, f, it, now) }
        }
        return wait(s, "正在识别任务入口")
    }

    private fun rejoinBattle(s:JSONObject,anchor:JSONObject,f:CruiseFrame,now:Long):CruiseBattle.Action? {
        if(anchor.optInt("step")!=s.optInt("planStep")||anchor.optInt("completed")!=s.optInt("completedInStep"))
            return stop(s,"巡航任务已变化，原战斗未重开")
        val captured=f.raw.optLong("capturedElapsed",f.elapsed)
        val manual=f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0L
        if(s.has("pending")||captured<=s.optLong("resumeStartedAt")||now-captured !in 0..2000||
            f.raw.optBoolean("truncated")||f.raw.optBoolean("displayTransition")||f.raw.optBoolean("touchActive")||
            !CruiseFrameLoss.playable(f.raw)||CruisePopups.present(f)) {
            anchor.remove("sample")
            return wait(s,"等待重连后的实时画面")
        }
        if(manual>maxOf(anchor.optLong("lastInputAt"),s.optLong("resumeTouchAt"))) {
            anchor.remove("sample")
            // UP may arrive inside the network interruption, before begin()
            // establishes its new epoch. Never treat that as manual Pause.
            if (f.pid != anchor.optInt("pid"))
                return stop(s,"游戏进程已变化，未重放原战斗操作")
            if (manual >= captured) return wait(s,"等待新的操作画面")
            if (!s.has(CruiseTouch.KEY)) s.put(CruiseTouch.KEY,
                JSONObject().put("pid",f.pid).put("at",manual))
            CruiseTouch.waiting(s,f,now)
            return wait(s,"正在读取当前画面")
        }
        fun stable(key:String):Boolean {
            val epoch=f.raw.optLong("displayEpoch",-1)
            val draws=f.raw.optLong("displayFrames")
            val drawAt=f.raw.optLong("displayLastFrameElapsed")
            if(f.raw.optBoolean("privateDisplay")&&(draws<=0||now-drawAt !in 0..2000)) {
                anchor.remove("sample");return false
            }
            val signature="${f.pid}:$epoch:${f.width}x${f.height}:$manual:$key"
            val old=anchor.optJSONObject("sample")
            if(old==null||old.optString("key")!=signature||captured-old.optLong("at")>2000) {
                anchor.put("sample",JSONObject().put("key",signature).put("at",captured)
                    .put("generation",f.generation).put("draws",draws))
                return false
            }
            return f.generation>old.optLong("generation")&&captured-old.optLong("at")>=400&&
                (!f.raw.optBoolean("privateDisplay")||draws>old.optLong("draws")&&drawAt>old.optLong("at"))
        }
        fun navigateOnce(c:CruiseControl,purpose:String="recover"):CruiseBattle.Action? {
            if(!CruiseNavigation.rejoinControl(f,c)) {
                anchor.remove("sample");return wait(s,"等待原战斗入口可操作")
            }
            if(!stable("nav:${c.id}:${c.path}"))return wait(s,"正在核对原战斗入口")
            val visits=anchor.optJSONObject("visited")?:JSONObject().also{anchor.put("visited",it)}
            val key=if(purpose==LimbusMirrorDirectoryEvidence.REFRESH) "refresh:${f.pid}:${c.path}" else "${f.pid}:${c.path}"
            if(visits.has(key))return wait(s,"等待原战斗入口响应，未重复点击")
            if(visits.length()>=8)return stop(s,"未确认原战斗入口，进度已保留")
            visits.put(key,f.generation)
            return navigate(s,f,c,now).copy(purpose=purpose)
        }
        fun done(advance:Boolean):CruiseBattle.Action? {
            if(advance) {
                SmartBattle.clear(s)
                val recorded=s.optJSONObject(CruiseBattleWait.KEY)
                val deliveredStart=recorded?.opt("start")==true&&
                    recorded.optInt("pid")==f.pid&&f.pid==anchor.optInt("pid")&&
                    recorded.optInt("controller")==anchor.optInt("battle")&&
                    recorded.optInt("round",-1)>=0&&recorded.optInt("round",-1)==anchor.optInt("battleRound",-2)&&
                    recorded.optLong("after") in 1 until captured&&manual<=anchor.optLong("lastInputAt")
                if(deliveredStart&&!anchor.has("uncertain")&&!anchor.has("startCheck")) {
                    CruiseDefense.transitioned(s);CruiseEgo.transitioned(s)
                } else for(k in listOf("defenseStarted","defenseWaiting","defenseInput","defenseAimedTargets",
                        "defenseTargetSince","egoIntent"))s.remove(k)
                for(k in listOf(CruiseBattleWait.KEY,"battlePhase","selected"))s.remove(k)
            }
            s.remove(BATTLE_REJOIN)
            return ready(s,f)
        }
        val sameProcess=f.pid==anchor.optInt("pid")
        val b=f.raw.optJSONObject("battle")
        if(CruiseEntranceSafety.activeBattle(f)) {
            val active=b?:return wait(s,"正在识别原战斗")
            val controller=active.optInt("controllerId")
            if(controller==0){anchor.remove("sample");return wait(s,"正在识别原战斗")}
            if(CruiseBattleRejoin.conflicts(s,anchor,f))return stop(s,"关卡与原任务不符，进度已保留")
            if(!sameProcess||controller!=anchor.optInt("battle")) {
                if(CruiseBattleRejoin.armed(s,anchor,f,now)) {
                    val hand=CruiseBattleRejoin.match(s,anchor,active)
                    if(hand==null) {
                        anchor.remove("sample")
                        if(now-s.optLong("resumeStartedAt")>8_000)return stop(s,"请核对出战队伍和选招，未操作")
                        return wait(s,"核对关卡和出战队伍")
                    }
                    if(!stable("rejoin:$controller:$hand"))return wait(s,"核对当前回合")
                    CruiseBattleRejoin.adopt(s,anchor,f)
                    return ready(s,f,"已接回战斗，继续原任务")
                }
                if(anchor.has("battleStage")||!CruiseReopenedHand.armed(s,anchor,f))
                    return stop(s,"当前不是原战斗，未操作")
                val order=CruiseReopenedHand.freshRoster(s,active)
                if(order==null) {
                    anchor.remove("sample")
                    if(now-s.optLong("resumeStartedAt")>8_000)return stop(s,"未确认原出战队伍和空手牌，已保留进度")
                    return wait(s,"正在核对出战队伍与当前手牌")
                }
                if(!stable("fresh:$controller:$order"))return wait(s,"正在确认新回合的行动顺序")
                CruiseReopenedHand.forgetOldHand(s)
                ready(s,f)
                s.put("label","已核对出战队伍，按当前手牌重新选招")
                return null
            }
            val menu=f.controls.filter{CruiseNavigation.battleMenuResume(it.path)}
            if(menu.isNotEmpty())return menu.singleOrNull()?.let{navigateOnce(it)}?:wait(s,"等待原战斗继续按钮")
            if(f.controls.any{it.path.contains("OptionPopUp",true)}){anchor.remove("sample");return wait(s,"等待战斗菜单恢复")}
            if(b.opt("turnKnown")!=true){anchor.remove("sample");return wait(s,"正在核对原战斗回合")}
            val round=b.optInt("round",-1)
            val check=anchor.optJSONObject("startCheck")
            val uncertain=anchor.optJSONObject("uncertain")
            val original=(uncertain?:check)?.optInt("battleRound",-1)?.takeIf{it>=0}?:anchor.optInt("battleRound",-1)
            if(round<0||original>=0&&round<original){anchor.remove("sample");return wait(s,"正在核对原战斗回合")}
            val advanced=original>=0&&round>original
            if(!stable("battle:$controller:$round"))return wait(s,"正在核对重连后的原战斗")
            if(!advanced&&(uncertain!=null||check!=null)) {
                val cutoff=check?.optLong("selectionUnchangedSince",check.optLong("createdAt"))?:0L
                if(check==null||uncertain!=null&&uncertain.optString("id")!=check.optString("id")||
                    check.optInt("pid")!=f.pid||check.optInt("battleController")!=controller||check.optInt("battleRound",-1)!=round||
                    check.optLong("displayEpoch",-1)!=f.raw.optLong("displayEpoch",-2)||manual>=cutoff)
                    return wait(s,"等待原指令结果，未重复选招或启动")
                // Re-enter the existing bounded receipt logic with its original
                // cutoff, counts and deadline, not a new Start request.
                s.put(CruiseBattleReceipt.KEY,check)
            }
            return done(advanced)
        }
        // Merely seeing a lobby or an untyped map must not reset a paid daily or
        // restart the interrupted fight. Only let its task handle a proven result.
        val result=f.models("MainUI.BattleResultUIPanel").singleOrNull()
        val stage=s.optInt("selectedStage")
        if(sameProcess&&stage>0&&manual<=anchor.optLong("lastInputAt")&&result!=null&&
            result.optInt("stage")==stage&&result.opt("victory") is Boolean&&result.opt("defeat") is Boolean&&
            result.optBoolean("victory")!=result.optBoolean("defeat")&&CruisePlanRunner.button(f,result,"confirm")!=null) {
            return if(stable("result:$stage:${result.optBoolean("victory")}"))done(true) else wait(s,"正在核对原战斗结果")
        }
        if(!sameProcess && result==null && CruiseBattleRejoin.atLobby(s,f)) {
            if(!stable("daily-lobby"))return wait(s,"正在确认原采光是否恢复")
            return stop(s,"原采光已中断，请手动进入同一关，首回合点继续")
        }
        if(step(s)?.job!=AutomationJob.Mirror||anchor.optString("mirrorRun").isBlank()) {
            anchor.remove("sample");return wait(s,"等待原战斗恢复，未开始新战斗")
        }
        if(!s.has("existingMirrorTx") && !s.has("mirrorRewardTx") &&
            (step(s)?.options?.opt("saveRewards")==true || sameProcess && s.optBoolean("seenBattle"))) {
            CruiseMirrorSummary.clearedReturn(f,anchor)?.let { key ->
                // Return to the normal result reader. No retry, claim or
                // new exploration is issued by the rejoin path.
                return if(stable(key))done(true) else wait(s,"正在核对原探索通关结果")
            }
        }
        val mirror=anchor.getString("mirrorRun")
        // A post-combat choice can own the screen before the map is constructed.
        // Return it to the existing job only; never synthesize a claim or an entry.
        val save=f.models("Cruise.MirrorSave").singleOrNull()
        val run=CruiseNavigation.mirrorRun(save)
        val rewardPage=CruiseMirrorScenes.floorRewardPresent(f) || CruiseMirrorScenes.rewardPresent(f)
        val released=manual<=anchor.optLong("lastInputAt") || manual>0 && manual==s.optLong("resumeTouchAt") &&
            s.optInt("touchPid")==f.pid && !s.has(CruiseTouch.KEY) && manual<captured
        if(rewardPage && sameProcess && released) {
            CruiseMirrorMapRecovery.postBattleChoice(s,anchor,f)?.let { key ->
                if(!stable(key))return wait(s,"正在核对战后奖励页面")
                s.remove("unconfirmedInput")
                CruiseReopenedHand.forgetOldHand(s)
                s.remove("defenseStarted")
                s.remove("egoIntent")
                s.remove("outroSent")
                return ready(s,f,"已接回战后奖励选择")
            }
        }
        // The boss can advance clearedFloor before the reward overlay is gone.
        // Only the immediately preceding state of the very same floor qualifies.
        val justCleared=if(rewardPage && save!=null && run!=null && save.optInt("clearedFloor")==save.optInt("floor")) {
            val floor=save.getInt("floor")
            mirror==listOf(floor,floor-1,save.getInt("theme"),save.getBoolean("hard"),save.getBoolean("infinity")).joinToString(":")
        } else false
        if(sameProcess && s.optBoolean("seenBattle") && save!=null && (mirror==run || justCleared) &&
            (!rewardPage || released) &&
            anchor.optInt("mirrorDungeon")>0 && anchor.optInt("mirrorDungeon")==save.optInt("dungeon") &&
            anchor.optInt("step",-1)==s.optInt("planStep") && anchor.optInt("completed",-1)==s.optInt("completedInStep") &&
            !anchor.has("uncertain") && !anchor.has("startCheck") && !anchor.has("directoryRefresh") &&
            !anchor.has("visited") && !s.has("expectedBattleEntry") && !s.has("planTransaction") &&
            !s.has("existingMirrorTx") && !s.has("mirrorRewardTx") && !s.has("shopTransaction") &&
            !s.has(CruiseBattleReceipt.KEY) && !s.has("unconfirmedInput") &&
            b?.optInt("controllerId")==0 && !b.optBoolean("outroPlaying") && !b.optBoolean("outroTouch") &&
            f.models("MainUI.MirrorDungeonEntranceScrollUIPanel").isEmpty() && !CruiseMirrorSummary.present(f) &&
            !CruiseMirrorRewards.present(s,f) && !CruiseLogin.present(f)) {
            val owner=when {
                result?.opt("victory")==true && result.opt("defeat")==false &&
                    CruisePlanRunner.button(f,result,"confirm")?.path?.startsWith("[Canvas]MirrorDungeonPanels/BattleResultPanel_renewal/")==true -> "victory"
                result!=null -> null
                rewardPage -> CruiseMirrorScenes.rewardChoiceKey(f)?.let{"reward:$it"}
                CruiseMirrorScenes.giftNoticePresent(f) -> "notice"
                f.models(PossibilityGifts.PANEL).singleOrNull()?.optInt("maximum")==1 &&
                    f.models(PossibilityGifts.ITEM).singleOrNull()?.optInt("gift",0)?.let{it>0}==true -> "gift"
                else -> null
            }
            if(owner!=null)return if(stable("post:$run:$owner:"+f.scene))done(true) else wait(s,"正在核对战后奖励页面")
            if(rewardPage) {
                anchor.remove("sample")
                return wait(s,"等待战后奖励选项加载")
            }
        }
        val map=f.models("Dungeon.Mirror.MirrorDungeonUIManager").singleOrNull()
        if(sameProcess && s.optBoolean("seenBattle") && map!=null && CruiseNavigation.mirrorRun(map)==mirror) {
            // A live post-combat return never opened a directory. Reacquire
            // its owner without booking a victory, reward, turn or new entry.
            CruiseMirrorMapRecovery.liveReturn(s,anchor,f,map)?.let { key ->
                if (!stable(key)) return wait(s,"正在核对战后地图")
                // liveReturn verified only an expired hand input, never an
                // economic action. Do not synthesize a receipt or replay it.
                s.remove("unconfirmedInput")
                CruiseReopenedHand.forgetOldHand(s)
                s.remove("defenseStarted")
                s.remove("egoIntent")
                s.remove("outroSent")
                return ready(s,f)
            }
            if(!anchor.has("directoryRefresh") && !anchor.has("visited")) {
                anchor.remove("sample")
                return wait(s,"等候战后页面就绪")
            }
        }
        if(map!=null&&CruiseNavigation.mirrorRun(map)==mirror&&f.controls.any { it.path.contains("/MirrorDungeonNodeUI") }) {
            val proven=CruiseMirrorMapRecovery.key(s,anchor,f,map)
            if(proven!=null) {
                if(!stable(proven))return wait(s,"正在核对原探索存档地图")
                CruiseMirrorMapRecovery.adopt(s,anchor,f)
                s.remove(BATTLE_REJOIN)
                ready(s,f)
                s.put("label","已恢复原探索地图，未计入原战斗结果")
                return null
            }
            return if(stable("map:$mirror"))stop(s,"已返回原探索，无法确认原战斗结果，未开始新战斗")
                else wait(s,"正在核对原探索地图")
        }
        val entrance=f.models("MainUI.MirrorDungeonEntranceScrollUIPanel").singleOrNull()
        if(entrance!=null&&result==null&&f.models("MainUI.MirrorDungeonRewardPopup_Season4").isEmpty()&&
            !CruiseMirrorSummary.present(f)&&!CruiseMirrorScenes.eventPresent(f)) {
            if(entrance.has("existingDirectory")) {
                val target=f.controls.singleOrNull{
                    LimbusMirrorDirectoryEvidence.matches(s,f.raw,it.id,it.path)
                }
                if(target!=null) {
                    val action=navigateOnce(target,LimbusMirrorDirectoryEvidence.PURPOSE)?:return null
                    CruiseMirrorMapRecovery.note(s,anchor,f,target)
                    return action
                }
                anchor.remove("sample");return wait(s,"等待原探索与入口状态一致，未确认新开局")
            }
            // A refresh was necessary because both saves were empty. The old client
            // fallback must not turn a later one-sided read into permission to start.
            if(anchor.has("directoryRefresh")) {
                anchor.remove("sample");return wait(s,"等待原探索目录完整回读，未确认新开局")
            }
            if(CruiseNavigation.mirrorRun(entrance)==mirror) {
                val global=f.models("Cruise.MirrorSave")
                if(global.isNotEmpty() && CruiseNavigation.mirrorRun(global.singleOrNull())!=mirror) {
                    anchor.remove("sample");return wait(s,"等待原探索的两处存档一致")
                }
                CruiseNavigation.existingMirrorContinuation(f,entrance)?.let{return navigateOnce(it)}
                anchor.remove("sample");return wait(s,"等待原探索继续按钮，未确认新开局")
            }
        }
        if(!CruiseEntranceSafety.protectedSurface(f)&&!CruiseMirrorScenes.eventPresent(f)) {
            val browse=f.controls.singleOrNull{LimbusMirrorDirectoryEvidence.refresh(s,f.raw,it.id,it.path,false)}
            if(browse!=null) {
                val action=navigateOnce(browse,LimbusMirrorDirectoryEvidence.REFRESH)?:return null
                val journal=anchor.optJSONObject("directoryRefresh")
                val toStage=browse.path==LimbusMirrorDirectoryEvidence.STAGE_TAB
                if(journal==null||toStage) anchor.put("directoryRefresh",JSONObject().put("task",s.getString("id"))
                    .put("run",mirror).put("pid",f.pid).put("epoch",s.getLong("inputEpochStartedAt"))
                    .put("display",f.raw.optLong("displayEpoch",-1)).put("generation",f.generation)
                    .put(if(toStage)"stage" else "back",browse.id))
                else journal.put("opened",browse.id).put("openGeneration",f.generation)
                s.put("label",when {
                    toStage -> "从玻璃窗前往驾驶席查找原探索"
                    journal==null -> "返回舞台刷新探索目录"
                    else -> "重新读取原探索目录"
                })
                return action
            }
        }
        if(anchor.has("directoryRefresh")) {
            anchor.remove("sample")
            return wait(s,"等待原探索目录回读，未进入新探索")
        }
        if(!CruiseEntranceSafety.protectedSurface(f)&&!CruiseMirrorScenes.eventPresent(f)&&
            CruiseNavigation.mirrorRun(f)==mirror) {
            val c=CruiseEntranceSafety.verifiedClose(f)?:CruiseEntranceTargets.stageEntry(f,true)
                ?:CruiseEntranceTargets.stageMapBack(f)?:CruiseEntranceTargets.bottomTab(f,"Stage")
                ?:CruiseEntranceTargets.bottomTab(f,"Lobby")
            if(c!=null)return navigateOnce(c)
        }
        anchor.remove("sample")
        return wait(s,"等待可核对的原探索入口，未开始新探索")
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
        // A settings Back retained behind a reward-owned dialog is not a safe
        // escape either. Explicit task handlers still own legitimate actions.
        if(CruiseEntranceSafety.protectedSurface(f))return null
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
    private fun ready(s: JSONObject, f: CruiseFrame, label: String = "继续当前任务"): CruiseBattle.Action? {
        if (f.raw.optJSONObject("battle")?.optBoolean("active") != true) {
            s.remove("battlePhase"); s.remove("selected")
        }
        s.put("status", "running").put("label", label)
        rememberCheckpoint(s,f)
        s.remove("jobScene"); s.remove("jobSceneSince"); s.remove("planNavigation"); s.remove("resumeNavigation")
        return null
    }
    private fun wait(s: JSONObject, label: String): CruiseBattle.Action? { s.put("label", label); return null }
    private fun stop(s: JSONObject, label: String): CruiseBattle.Action? { s.put("status", "paused").put("label", label); return null }
}
