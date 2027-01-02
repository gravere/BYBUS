package com.example.limbuszhcn.automation

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.os.*
import com.example.limbuszhcn.BuildConfig
import com.example.limbuszhcn.MainActivity
import com.example.limbuszhcn.R
import com.lody.virtual.client.automation.LimbusCruiseLifecycle
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal enum class HelmTrigger { EmbeddedSwitch, FloatingControl }

/** Host owns the durable task and notification. The guest separately validates each input. */
class CruiseService : Service() {
    // Resolve IDs only on the two choice panels. Never parse the localisation archive per frame.
    private var giftMetadata:Map<Int,Pair<String,Int>>?=null
    private fun attachGiftTypes(frame:CruiseFrame) {
        for(type in listOf("MainUI.SelectEgoGiftScrollViewItem","MainUI.SelectEgoGiftWithEnemyBuffScrollViewItem")) {
            for(item in CruisePlanRunner.data(frame,type)) {
                if(item.has("keyword")&&item.has("tier")||item.optInt("gift")<=0)continue
                val index=giftMetadata?:runCatching {
                    val gifts=CruiseGiftIndex.load(this)
                    (gifts.crafting+gifts.observed).associate{it.id to (it.keyword to it.tier)}
                }.getOrDefault(emptyMap()).also{giftMetadata=it}
                index[item.optInt("gift")]?.let{(keyword,tier)->
                    if(!item.has("keyword"))item.put("keyword",keyword)
                    if(!item.has("tier")&&tier in 1..5)item.put("tier",tier)
                }
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loop: Job? = null
    private var lastFrame: CruiseFrame? = null
    private var nextSkillRefresh=0L
    private var lastWindow: JSONObject? = null
    private var userInputAt = 0L
    @Volatile private var lastNotice = ""
    private var leaseAt = 0L
    private var returning=false
    private var exitingId=""
    private var completedId=""
    private var tickInterval=650L
    private val readWindow=CruiseReadWindow()
    private var stage="task"
    private val observationsReady=kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    private var filesObserver: FileObserver? = null
    @Volatile private var awaitingFrame=false

    @Suppress("DEPRECATION")
    private fun watchInputs() {
        if(filesObserver!=null)return
        val dir=File(filesDir,"automation-runtime").also { it.mkdirs() }
        filesObserver=runCatching {
            object:FileObserver(dir.absolutePath,FileObserver.MOVED_TO or FileObserver.CLOSE_WRITE) {
                override fun onEvent(event:Int,path:String?) {
                    if(awaitingFrame&&(path=="input-result.json"||path=="snapshot.json"))observationsReady.trySend(Unit)
                }
            }.also { it.startWatching() }
        }.getOrNull()
    }
    private val data by lazy { storage(this) }
    private val observations by lazy {CruiseObservationReader(File(filesDir,"automation-runtime/snapshot.json").toPath())}
    private val main=Handler(Looper.getMainLooper())
    private val overlay by lazy {CruiseOverlay(this)}
    private val gameBinding by lazy {CruiseProcessBinding(this){data.write("process-binding.json",it)}}
    private var awake:PowerManager.WakeLock?=null
    private var wakeRenewed=0L
    private fun overlayWindow(state:JSONObject,window:JSONObject?,now:Long):Pair<JSONObject,Boolean> {
        val visible=CruiseProgress.showOverlay(window,now)
        if(visible && window!=null) {
            state.put("windowPid",window.optInt("pid"))
            state.put("systemMultiWindow",window.optBoolean("multiWindow"))
        }
        return state to visible
    }

    @Volatile private var overlayUpdate:Pair<JSONObject,Boolean>?=null
    private val renderOverlay=Runnable {
        overlayUpdate?.takeIf{loop?.isActive==true}?.let{overlay.update(it.first,it.second)}
    }

    internal fun onOverlayHiddenByUser() {
        val state=runCatching{data.read("cruise.json")}.getOrNull()?:idleState()
        runCatching {
            channel(this)
            getSystemService(NotificationManager::class.java).notify(ID,notice(this,state))
            lastNotice=noticeKey(this,state)
        }
        CruiseOverlayNotice.hintHidden(this,CHANNEL)
    }

    private fun keepAwake(active:Boolean,now:Long) {
        if(!active){awake?.let{if(it.isHeld)it.release()};wakeRenewed=0;return}
        if(awake==null)awake=getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"BYBUS:cruise").apply{setReferenceCounted(false)}
        if(awake?.isHeld!=true||now-wakeRenewed>=60_000){awake?.acquire(120_000);wakeRenewed=now}
    }

    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!BuildConfig.CRUISE_AVAILABLE) { stopSelf(); return START_NOT_STICKY }
        if (!CruiseSettings(this).enabled) { stopSelf(); return START_NOT_STICKY }
        var restoredAlert:CruiseAlertPolicy.Alert?=null
        val state = synchronized(lock) {
            val saved=data.read("cruise.json") ?: idleState()
            val before=saved.optString("status")
            if(CruiseRecovery.restoreSession(saved,processSession,systemRestart=intent==null)) {
                restoredAlert=CruiseAlertPolicy.observe(before,saved,null,SystemClock.elapsedRealtime())
                data.write("cruise.json",saved);invalidate(this)
            }
            saved
        }
        // Android may restart an active foreground service with a null Intent.
        // Explicit pause/end/disable never become an automatic Continue.
        if(intent==null&&!CruiseRecovery.unfinished(state)) {stopSelf();return START_NOT_STICKY}
        val restoringOverlay=intent?.action==CruiseOverlayNotice.RESTORE
        val restoredOverlay=restoringOverlay&&CruiseOverlayNotice.restorePreference(this)
        channel(this)
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID, notice(this, state), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(ID, notice(this, state))
        lastNotice=noticeKey(this,state)
        if(restoringOverlay) {
            if(restoredOverlay) {
                val visible=CruiseProgress.showOverlay(data.overlayHeartbeat(),SystemClock.elapsedRealtime())
                overlay.update(CruiseProgress.uiSnapshot(state),visible)
                if(!visible)CruiseOverlayNotice.hintReturnToGame(this)
            } else CruiseOverlayNotice.hintPermission(this)
        }
        restoredAlert?.let{CruiseAlertNotice.post(this,it)}
        watchInputs()
        // A direct start inside the game reuses the idle service and has no Activity transition.
        if (loop != null && state.optString("status")=="waiting") observationsReady.trySend(Unit)
        if (loop == null) loop = scope.launch { while (isActive) {
            runCatching { stage="task";tick() }.onFailure {
                CruiseDiagnostics.recordFault(stage,it,false)
                android.util.Log.w("BybusCruise","Cruise tick failed: "+it.javaClass.simpleName+" "+
                    it.stackTrace.take(8).joinToString(" <- "){f->"${f.className}.${f.methodName}:${f.lineNumber}"})
                pause(this@CruiseService, "运行状态读取中断，进度已保留", serviceError=true)
            }
            // A file notification is only a wake-up. tick() reopens the atomic
            // files, checks the request ID and still requires a post-touch frame.
            withTimeoutOrNull(tickInterval){ observationsReady.receive() }
        } }
        return START_STICKY
    }

    private fun tick() = synchronized(lock) {
        val state = data.read("cruise.json") ?: idleState()
        if(exitingId.isNotEmpty() && state.optString("id")==exitingId && state.optString("status")=="done")return@synchronized
        if(BuildConfig.LOCAL_ENTRANCE_ONLY_QA && entranceTrial != null) {
            tickEntranceTrial(state)
            return@synchronized
        }
        awaitingFrame=state.optString("status") in setOf("waiting","running","recovering")
        val previousState = state.toString()
        if(awaitingFrame)MirrorGuide.update(state,SystemClock.elapsedRealtime())
        if (!CruiseSettings(this).enabled) {
            end(this); stopSelf(); return@synchronized
        }
        var now = SystemClock.elapsedRealtime()
        val helm=state.optJSONObject("battleOptions")?.optJSONObject("smart")
        if(awaitingFrame && now>=nextSkillRefresh && helm!=null && helm.optInt("guardTurns")==0 &&
            com.lody.virtual.client.automation.LimbusHelmCapture.needsHand(helm)){
            nextSkillRefresh=now+30_000L
            scope.launch { SmartSkillBook.refresh(filesDir.toPath().resolve("translation-cache")) }
        }
        if (!CruiseRecovery.unfinished(state)) {
            val snapshot=observations.read()
            gameBinding.update(false,snapshot,now)
            if (state.optString("status") == "done" && completedId!=state.optString("id")) finishTask(state,snapshot)
            if(exitingId.isNotEmpty() && state.optString("id")==exitingId)return@synchronized
            keepAwake(gameBinding.parking(),now)
            tickInterval=1000
            lastWindow=data.overlayHeartbeat()
            // Use the same read-only view as the live path. A completed run may
            // retain a large history that does not belong in each idle redraw.
            overlayUpdate=overlayWindow(CruiseProgress.uiSnapshot(state),lastWindow,now)
            main.removeCallbacks(renderOverlay);main.post(renderOverlay)
            val summary=noticeKey(this,state)
            if(lastNotice!=summary) {getSystemService(NotificationManager::class.java).notify(ID,notice(this,state));lastNotice=summary}
            return@synchronized
        }
        returning=false
        stage="frame"
        val raw:JSONObject?
        val parsed:CruiseFrame?
        val id=state.optString("id")
        try {
            raw=observations.read()
            lastWindow=data.read("window.json")
            now=SystemClock.elapsedRealtime()
            parsed=if(raw!=null&&lastFrame?.raw===raw)lastFrame?.takeIf{CruiseFrame.current(raw,now)}
                else CruiseFrame.read(raw,now)
            if(readWindow.waiting(id,now,raw)) {
                tickInterval=160
                return@synchronized
            }
        } catch(error:Exception) {
            if(!readWindow.retry(id,SystemClock.elapsedRealtime(),error))throw error
            CruiseDiagnostics.recordFault(stage,error,true)
            tickInterval=160
            return@synchronized
        }
        stage="decision"
        val previousUsableAt=lastFrame?.takeIf(::recoveryFrame)?.elapsed?:0L
        val frame=parsed?.takeIf{CruiseFrameLoss.rendering(it.raw,now)}
        val actionable=frame!=null&&recoveryFrame(frame)
        val boundedWasRunning=CruiseParkedMirrorRecovery.inProgress(state)||CruiseInactiveMirrorMigration.inProgress(state)||
            CruiseConsentedMirrorTrial.owns(state)&&state.optString("status")=="running"
        CruiseColdSavedTitle.interruptUnlessCurrentTitle(state,frame.takeIf{actionable},raw,now)
        CruiseParkedMirrorRecovery.continuity(state,frame.takeIf{actionable},now)
        CruiseInactiveMirrorMigration.continuity(state,frame.takeIf{actionable},now)
        CruiseConsentedMirrorTrial.continuity(state,frame.takeIf{actionable},now)
        if(boundedWasRunning&&state.optString("status")=="paused")invalidate(this)
        CruiseLateColdSavedTitle.observe(state,frame.takeIf{actionable},lastWindow,now)
        if(state.optJSONObject("planTransaction")?.has(CruiseModuleRecovery.CHECK)==true)
            CruiseModuleRecovery.lateReceipt(state,data.read("input-result.json"))
        val resumeDecision=CruiseNotificationResume.decision(state,frame,lastWindow,now)
        if(resumeDecision==CruiseNotificationResume.Decision.EXPIRED) {
            state.remove(CruiseNotificationResume.KEY)
            state.put("label","等待游戏超时，请重试")
        } else if(resumeDecision==CruiseNotificationResume.Decision.READY && frame!=null) {
            val launch=CruiseNotificationResume.Launch.take(state,frame,lastWindow,now)
            if(launch!=null&&resumeFromFrame(this,state,frame,data.read("input-result.json"),now,launch))
                CruiseAlertNotice.cancel(this)
        }
        val status = state.optString("status")
        val active=LimbusCruiseLifecycle.active(status)
        // There is no actionable frame while Unity changes surfaces. The next
        // live CruisePopups observation closes this span unless a reconnect
        // overlay still owns the screen. Keep real input expiry independent.
        if(active&&raw?.optBoolean("displayTransition")==true)CruiseWaitClock.observe(state,true,now)
        // Explicit UI observation is independent; don't renew the service lease while paused.
        if (active && (now - leaseAt > 30_000 || leaseAt == 0L)) {
            data.write("observe.json", JSONObject().put("schema", 1).put("untilElapsed", now + 120_000)); leaseAt = now
        }
        if(!active)leaseAt=0
        gameBinding.update(active,raw,now,lastWindow,if(status=="paused")state.optString("id") else "")
        keepAwake(active||gameBinding.parking(),now)
        val lastTouch = raw?.optJSONObject("lastUserInput")
        val touchAt = lastTouch?.optLong("at", 0) ?: 0
        if (touchAt > userInputAt) {
            if (CruiseTouch.released(state,raw,userInputAt,now) && state.has("pending")) invalidate(this)
            if (touchAt <= now) userInputAt = touchAt
        }
        if(active&&frame!=null&&executable(frame))CruisePopups.observeNetworkBlock(state,frame,now)
        if (frame != null) {
            CruiseEarnings.observe(state,frame.raw.optJSONObject("inventory"))
            val inventory=frame.raw.optJSONObject("inventory")
            if(!state.has(CruiseBench.ROUND) && !CruiseParkedMirrorRecovery.holdsFrozenTeam(state,frame) && inventory?.optBoolean("complete")==true &&
                (state.optString("executionSession")!=inventory.optString("session")||
                    state.optJSONObject("teamSnapshot")?.optString("_requestedCode").isNullOrBlank())) {
                state.optJSONObject("teamSnapshot")?.let { team ->
                    runCatching{CruiseInventory.execution(team,inventory,frame.raw.optJSONArray("formations"))}
                        .onSuccess{
                            state.put("teamSnapshot",it)
                            if(it.has("_requestedCode"))state.put("executionSession",inventory.getString("session"))
                        }
                        .onFailure{state.put("status","paused").put("label",it.message?:"未读到已拥有的人格")}
                }
            }
            if(lastFrame?.raw!==frame.raw) {
                attachGiftTypes(frame)
                if(CruiseDaily.hasStages(frame))
                    CruiseDailyCatalog.capture(data.read("daily-catalog.json"),frame,System.currentTimeMillis())?.let{data.write("daily-catalog.json",it)}
                if(frame.models(CruiseObservation.PANEL).singleOrNull()?.optBoolean("catalogComplete")==true)
                    CruiseGiftCatalog.capture(data.read(CruiseGiftCatalog.FILE),frame,System.currentTimeMillis())?.let{data.write(CruiseGiftCatalog.FILE,it)}
            }
            val previous = lastFrame
            if (previous != null && previous.pid == frame.pid && previous.scene != frame.scene &&
                lastTouch != null && now - touchAt in 0..6000 &&
                lastTouch.optLong("at") >= previous.elapsed - 1000) {
                recordRoute(previous, frame, lastTouch.optString("path"))
            }
            lastFrame = frame
        }
        val touching = CruiseTouch.waiting(state,frame,now)
        if (touching && active) CruiseWaitClock.observe(state,true,now)
        if(!touching && frame!=null && actionable && state.optBoolean("takeoverRequested") && !frame.raw.optBoolean("touchActive") &&
            state.optString("status")!="paused" && CruiseResume.begin(state,frame,data.read("input-result.json"),now,automatic=true))
            state.remove("takeoverRequested")
        val quotePreview=CruiseSettlementConsent.previewStep(state)
        if(quotePreview==null) {
            val frameLoss=CruiseFrameLoss.observe(state,actionable,now,previousUsableAt,
                CruisePlanRunner.loadingGrace(state),
                raw?.optString("status")=="game_not_foreground" || raw?.optBoolean("privateDisplay")==true)
            if(frameLoss==CruiseFrameLoss.Result.RECOVER||frameLoss==CruiseFrameLoss.Result.PAUSE)
                invalidate(this)
        }
        if(!touching && quotePreview==null && frame!=null && executable(frame) &&
            state.optString("status") in setOf("waiting","running","recovering"))
            CruiseMirrorContinuation.observe(state,frame,now)
        val teamChangeBlocked=!touching&&quotePreview==null&&frame!=null&&state.optString("status") in setOf("waiting","running","recovering")&&CruiseTeamChanges.checkTask(state,frame)
        if(teamChangeBlocked&&state.optString("status")=="paused")invalidate(this)
        val shopAlarm=!state.optBoolean("smartOnly")&&quotePreview==null&&!teamChangeBlocked&&frame!=null&&executable(frame)&&
            CruiseShopWatchdog.observe(state,frame,CruiseShop.present(frame),
                CruisePopups.networkErrorPresent(frame)||touching||frame.raw.optBoolean("displayTransition"),now)
        if(status=="waiting" && !state.has("pending") && !state.optBoolean("smartOnly") &&
            CruisePlanRunner.invalidPlan(state)) {
            state.put("status","paused").put("label","未能读取任务步骤，请重新选择任务")
            invalidate(this)
        } else if(shopAlarm) {
            invalidate(this)
        } else if(quotePreview!=null) {
            if(status in setOf("waiting","running","recovering")) {
                if(frame!=null&&executable(frame))CruiseMirrorRewards.preview(state,frame,quotePreview,now)
                else CruisePlanRunner.waitOrPause(state,now,"等待当前结算报价")
            }
        } else when (if(teamChangeBlocked)"team_changed" else state.optString("status")) {
            "waiting" -> if (touching) {
                state.put("label","正在读取当前画面")
            } else if (frame != null && executable(frame) && CruiseTeamRestoration.ready(state,frame) &&
                (if(state.optBoolean("smartOnly")) SmartBattle.canStart(frame)
                    else CruisePopups.present(frame) || CruiseLogin.present(frame) || if(state.optBoolean("inventoryOnly")||state.optBoolean("syncOnly")||state.optBoolean("catalogOnly")||state.optBoolean("teamSyncOnly")||state.optBoolean("prepareTeams"))CruisePlanRunner.ready(frame)
                    else if(CruisePlanRunner.hasPlan(state))CruisePlanRunner.readyForPlan(state,frame)
                    else CruiseBattle.readyToBegin(frame, state.optString("policy", "winrate")))) {
                state.remove("smartAbsent")
                state.remove("smartBetweenBattles")
                CruisePlanRunner.observeCheckpoint(state,frame)
                state.put("status", "running").put("label",when {
                        state.has(CruiseTeamRestoration.KEY)->"正在核对目标编队"
                        state.optBoolean("teamSyncOnly")->"正在同步游戏队伍"
                        state.optBoolean("smartOnly")->"正在读取当前战斗"
                        CruisePlanRunner.hasPlan(state)->"准备执行任务"
                        else->"等待进入战斗"
                    })
            } else if(frame!=null && executable(frame) && CruisePlanRunner.battleOnly(state) &&
                !state.optBoolean("prepareTeams") && !state.has(CruiseTeamRestoration.KEY) &&
                !CruiseEntranceSafety.activeBattle(frame) && (CruiseEntranceTargets.hasTypedTabs(frame) ||
                    frame.models("MainUI.FormationUIPanel").isNotEmpty())) {
                state.put("label",CruiseBattle.standbyLabel(frame))
            } else if(frame!=null && executable(frame) && !CruisePlanRunner.navigationBattleReady(state,frame)) {
                CruisePlanRunner.waitOrPause(state,now,"当前战斗不属于这项巡航任务，已保留进度")
            } else if(frame!=null && executable(frame) && CruiseEntranceTargets.hasTypedTabs(frame) &&
                !state.optBoolean("smartOnly") && CruisePlanRunner.hasPlan(state) &&
                CruiseTeamRestoration.ready(state,frame)) {
                CruisePlanRunner.waitOrPause(state,now,
                    if(CruiseEntranceSafety.protectedSurface(frame))"当前窗口需要保留，未执行确认或返回"
                    else "正在寻找当前页面通往任务的可用入口")
            } else if (!state.optBoolean("smartOnly") && System.currentTimeMillis() - state.optLong("waitingAt",state.optLong("startedAt")) > 300_000) {
                state.put("status", "paused").put("label", "未进入游戏，任务已暂停")
            }
            "running", "recovering" -> if (frame == null) {
                // The bounded surface watchdog above owns recovery without a frame.
            } else if (state.optJSONObject("pending") != null) {
                val pending = state.getJSONObject("pending")
                val result = data.read("input-result.json")
                if(CruiseResume.oldBattleInput(state,frame)) {
                    // Never settle the old process receipt against a replacement session.
                    if(CruiseResume.begin(state,frame,result,now,automatic=true))state.remove("takeoverRequested")
                } else if (result!=null && result.optString("id")==pending.optString("id") &&
                    scopedRouteReceipt(state,frame,pending,result,SystemClock.elapsedRealtime())) {
                    if(state.optString("status")=="paused")invalidate(this)
                    else state.put("nextActionAt",SystemClock.elapsedRealtime())
                    observationsReady.trySend(Unit)
                } else if (result?.optString("id") == pending.optString("id")) {
                    CruiseResume.networkReceipt(state,pending,result)
                    com.lody.virtual.client.automation.LimbusMirrorDirectoryEvidence.recordBrowseReceipt(state,pending,result)
                    state.put("lastInput",JSONObject().put("purpose",pending.optString("purpose"))
                        .put("reason",result.optString("reason")).put("attempted",result.optBoolean("attempted"))
                        .put("delivered",result.optBoolean("delivered")).put("generation",pending.optLong("generation"))
                        .put("at",result.optLong("at",now)).put("pid",pending.optInt("pid",frame.pid))
                        .put("epoch",state.optLong("inputEpochStartedAt",state.optLong("startedElapsed"))).apply {
                            if(pending.optString("purpose")==com.lody.virtual.client.automation.LimbusMirrorDirectoryEvidence.PURPOSE) {
                                put("control",pending.optInt("control"));put("path",pending.optString("path"))
                            }
                        })
                    if(pending.optString("purpose")=="battle_ego_speed"&&result.has("touchMillis"))runCatching {
                        com.example.limbuszhcn.PersistentDiagnosticLog.info("BybusCruise",
                            "EgoSpeed ms=${result.optLong("touchMillis")} frames=${result.optLong("gameFrames",-1)} ended=${result.optString("reason")=="animation_ended"}")
                    }
                    if(pending.optString("purpose")==SmartBattle.PURPOSE && result.optString("reason")=="occluded" &&
                        result.opt("attempted")==false && result.opt("delivered")==false) {
                        com.lody.virtual.client.automation.LimbusSmartOcclusionEvidence
                            .sanitized(result.optJSONObject("occlusionEvidence"))?.let{state.put("battleCardOcclusion",it)}
                    }
                    val checkBattle=CruiseBattleReceipt.begin(state,frame,result,now)
                    val untouchedTopology=result.optString("reason")=="battle_slot_topology_changed"&&
                        result.opt("attempted")==false&&result.opt("delivered")==false
                    val retryNavigation=untouchedTopology||CruiseThemes.receipt(state,pending,result)||checkBattle||pending.optString("purpose")=="battle_outro"||SmartBattle.rejected(state,pending,result)||CruiseEgo.receipt(state,result)||CruisePopups.deferInterruptedInput(state,frame,result,now)||CruisePopups.retry(state,frame,result,now)||CruiseResume.retry(state,result,now)||CruiseReceipts.retryHandoff(state,frame,result,now)||
                        CruisePackEventChoices.recheckUntouched(state,frame,pending,result,now)||
                        CruiseReceipts.retryNavigation(state,frame,result,now)||CruiseReceipts.retryBattle(state,frame,result,now)
                    val shopOcclusionAlarm = CruiseShopOcclusion.rejected(state,frame,pending,result,now)
                    CruiseReceipts.settle(state, result)
                    val recheckMirror=state.optJSONObject("mirrorRejected")?.optString("id")==pending.optString("id")
                    // A frame and receipt can be committed in the same scheduler turn.
                    if(!state.has("pending"))observationsReady.trySend(Unit)
                    if(recheckMirror||retryNavigation && pending.optString("purpose") in setOf("plan_team_paste",CruisePackEventChoices.SELECT,CruisePackEventChoices.CONFIRM))state.remove("blockedNavigation")
                    else if(pending.optString("purpose")!=SmartBattle.PURPOSE&&result.optString("reason")=="occluded"&&
                        !result.optBoolean("attempted")&&!result.optBoolean("delivered"))
                        state.put("blockedNavigation",JSONObject().put("pid",frame.pid).put("scene",frame.scene).put("path",pending.optString("path")).put("at",now))
                    else if(result.optBoolean("delivered"))state.remove("blockedNavigation")
                    if(recheckMirror) {
                        if(state.optString("status")=="running")state.put("label","重新核对当前选项").put("nextActionAt",now+350)
                    } else if (shopOcclusionAlarm) {
                        // The current exact request was rejected before DOWN and already settled.
                        // No second dispatch; keep the journal and existing pause alert path.
                        invalidate(this)
                    } else if (CruiseTeamApply.editorFailure(state,pending,result,now)) {
                        if(state.optString("status")=="paused")invalidate(this)
                    } else if(pending.optString("purpose")==CruiseDeckOrder.PURPOSE) {
                        state.put("nextActionAt",now+260L)
                        if(result.opt("delivered")!=true && result.opt("attempted")==false) {
                            state.put("status","ended").put("orderInterrupted",true).put("label","栏位已移动或被遮挡，请重新读取游戏顺序")
                            state.remove(CruiseDeckOrder.KEY)
                        }
                    } else if (pending.optString("purpose")==com.lody.virtual.client.automation.LimbusBoughInput.PURPOSE) {
                        // Only the branch planner owns its typed popup. Never
                        // turn an unconfirmed daily charge into a navigation retry.
                        state.put("nextActionAt",now)
                    } else if (!result.optBoolean("delivered")) {
                        if(CruiseShopOcclusion.hasRecovery(state,pending))state.put("label","正在核对商店面板")
                        else if (touching && result.opt("attempted")==false && result.opt("delivered")==false &&
                            result.optString("reason") in setOf("user_input","cancelled") &&
                            pending.optString("purpose") in setOf(SmartBattle.PURPOSE,"select","start","plan_navigate"))
                            state.put("label","正在读取当前画面")
                        else if(retryNavigation)state.put("label",if(checkBattle)"正在核对回合状态" else "等待页面就绪")
                        else CruiseTakeover.request(state,"界面已变化，正在重新定位")
                    } else {
                        // Do not add a second animation timer after delivery. The planner
                        // still requires a post-touch frame and each transaction's receipt.
                        state.put("nextActionAt", now)
                    }
                } else if (!CruiseResume.awaitingCancellation(pending,now) &&
                    com.lody.virtual.client.automation.LimbusGestureFrames.receiptExpired(
                        pending.optLong("createdAt"),pending.optLong("expires"),now,CruiseReceipts.dragging(pending),pending.optString("purpose"))) {
                    invalidate(this)
                    if(pending.optString("purpose")==CruiseDeckOrder.PURPOSE) {
                        state.remove("pending")
                        state.put("label","移动回执超时，正在重新核对顺序")
                    } else CruiseTakeover.request(state,"正在核对上次操作并重新定位")
                }
            } else if (!touching && executable(frame) && !frame.raw.optBoolean("touchActive") && !frame.raw.optBoolean("displayTransition") && (now >= state.optLong("nextActionAt") ||
                    CruiseEventHandoffRetry.reobserve(state,frame,now)) && CruisePacing.fresh(state,frame)) {
                val parked=CruiseParkedMirrorRecovery.inProgress(state)||CruiseInactiveMirrorMigration.inProgress(state)
                if(!parked&&!CruiseConsentedMirrorTrial.owns(state)&&!CruiseResume.battleRecoveryPending(state))SmartBattle.applyChange(state)
                if(parked) {
                    // A parked-route ticket owns no popup, economy or planner action.
                    recover(state,frame)
                } else if(CruiseConsentedMirrorTrial.owns(state)) {
                    // No generic popup, result, economy, or next-node scheduler
                    // can act on a manually identified legacy trial.
                    CruiseConsentedMirrorTrial.next(state,frame,now)?.let {
                        send(state,frame,it.control,it.purpose,it.dragY,it.dragX,it.holdMs)
                    }
                } else if(CruiseMirrorMapRecovery.blockRewardSurface(state,frame,now)) {
                    // A possible terminal payout blocks every dispatch, including popup helpers.
                } else if(StandaloneHelm.hold(state, frame, now)) {
                    // A standalone session crosses battles without accepting a route or result.
                } else {
                    val popup=CruisePopups.next(state,frame,now)
                    CruisePopups.holdNavigationClock(state,popup.handled,now)
                    if(popup.handled) {
                        popup.action?.let{send(state,frame,it.control,it.purpose)}
                    } else if(CruiseResume.networkRecovered(state,frame,now)) {
                        // Hold the old checkpoint until post-reconnect frames prove it.
                    } else if(state.has(HelmBough.INTENT)) {
                        HelmBough.pending(state,frame,now)?.let{send(state,frame,it.control,it.purpose)}
                    } else if(state.has(CruiseTeamRestoration.KEY)) {
                        val action=if(CruiseLogin.present(frame))CruiseLogin.next(state,frame,now)
                            else CruiseTeamRestoration.next(state,frame,now,teamLibrary(filesDir))
                        action?.let{send(state,frame,it.control,it.purpose,it.dragY,it.dragX,it.holdMs)}
                    } else if(state.optString("status")=="recovering" && state.has(CruiseDeckOrder.KEY) &&
                        state.optJSONObject(CruiseDeckOrder.KEY)?.has("expected")==true) {
                        // A lost order gesture is reconciled from the next live list, never reissued.
                        state.put("status","running").remove("takeoverRequested")
                    } else if(state.optString("status")=="recovering") {
                        recover(state,frame)
                    } else if(CruiseMirrorEntry.loadingController(state,frame,now)) {
                        state.put("label","正在载入战斗")
                    } else if(CruiseMirrorMapRecovery.pauseIfUnsafe(state,frame)) {
                        // Preserve the verified existing exploration. This fence
                        // precedes every supply, directory, and reward handler.
                    } else if(state.has(CruiseBattleReceipt.KEY)) {
                        // A network modal owns input even while a turn start is
                        // being reconciled. Otherwise it times out without retrying.
                        CruiseBattleReceipt.next(state,frame,now)?.let { send(state,frame,it.control,it.purpose,battleStartReplan=true) }
                    } else {
                        // Keep the preceding controller witness until the planner proves an entry.
                        // Recording this active frame first would let a foreign battle certify itself.
                        CruisePlanRunner.observeCheckpoint(state,frame)
                        (if(state.optBoolean("smartOnly")){
                            HelmRecognition.prepare(state,frame){teamLibrary(filesDir).profiles()}
                            CruiseBattle.next(state,frame,now)
                        }
                            else if(CruiseLogin.present(frame))CruiseLogin.next(state,frame,now)
                            else if(state.optBoolean("inventoryOnly")) {
                                val i=frame.raw.optJSONObject("inventory")
                                if(i?.optBoolean("complete")==true&&CruiseStarlight.fresh(frame)&&CruiseStarlight.balance(i)!=null&&CruiseStarlight.cost(i,1)!=null)
                                    state.put("status","done").put("label","星芒与饰品观测价格已读取").put("completionPid",frame.pid)
                                else CruisePlanRunner.waitOrPause(state,now,"读取星芒与观测价格")
                                null
                            }
                            else if(state.optBoolean("catalogOnly"))CruiseDailyCatalog.next(state,frame,now)
                            else if(!CruisePlanRunner.navigationBattleReady(state,frame))
                                CruisePlanRunner.waitForBattleTransition(state,frame,now)
                            else if(CruiseSupply.pending(state))CruiseSupply.next(state,frame,now)
                            else if(CruiseExistingMirror.pending(state))CruiseExistingMirror.next(state,frame,now)
                            else if(state.optBoolean("prepareTeams")) {
                                val library=teamLibrary(filesDir)
                                val rows=CruiseTeamSync.freshRows(state,frame.raw)
                                val profiles=library.transferProfiles(rows?.takeUnless{frame.raw.optBoolean("truncated")})
                                val selectedProfileId=state.optString("profileId").ifBlank {
                                    state.optJSONObject("teamTransfer")?.optString("profile").orEmpty()
                                }
                                if(profiles.none{it.id==selectedProfileId}) {
                                    state.remove("prepareTeams")
                                    CruisePlanRunner.stop(state,"未找到要同步的队伍，请重新选择")
                                } else if(CruiseTeamTransfer.pending(profiles,selectedProfileId).none{it.id==selectedProfileId}) {
                                    state.remove("prepareTeams")
                                    profiles.firstOrNull{it.id==state.optString("profileId")}?.let {bound->
                                        CruiseTeamSession.bound(state,bound)
                                    }
                                    if(state.optBoolean("teamSyncOnly"))state.put("status","done").put("label",
                                        if(state.optBoolean("keptImportedName"))"编队已同步，未匹配的名称保留在 BYBUS 备注中" else "编队已同步到游戏")
                                    null
                                } else CruiseTeamTransfer.next(state,frame,now,profiles,library::reserve,library::bind,selectedProfileId,library::releaseAndReserve)
                            } else if(state.optBoolean("syncOnly") && state.has(CruiseDeckOrder.KEY)) {
                                CruiseDeckOrder.next(state,frame,now,teamLibrary(filesDir))
                            } else if(state.optBoolean("syncOnly")) {
                                if(CruiseTeamSync.update(state,CruiseTeamSync.freshRows(state,frame.raw),frame.pid,now) {
                                    teamLibrary(filesDir).syncGameTeams(it) { skipped ->
                                        state.put("incompleteTeams",JSONArray(skipped))
                                    }
                                }) {
                                    state.put("syncedSampleAt",frame.raw.optLong("formationsAt"))
                                }
                                if(state.optString("status")=="running"&&frame.raw.optJSONArray("formations")==null)CruiseTeamSync.navigate(state,frame,now) else null
                            } else if(CruisePlanRunner.hasPlan(state))CruisePlanRunner.next(state,frame,now)
                            else if(!CruisePlanRunner.battleOnly(state)&&CruisePlanRunner.invalidPlan(state))CruisePlanRunner.stop(state,"任务配置无法读取，请重新选择任务")
                            else CruiseBattle.next(state, frame, now))?.let { send(state, frame, it.control, it.purpose,it.dragY,it.dragX,it.holdMs) }
                    }
                }
            }
        }
        stage="persist"
        runCatching{CruiseDiagnostics.noteTransition(state,raw,now)}
        val alert=CruiseAlertPolicy.observe(status,state,frame?.let(CruisePopups::networkErrorPresent),now)
        if (previousState != state.toString()) {
            if(state.optString("status")=="paused"&&status!="paused"&&
                state.optString("label") !in setOf("已暂停","已暂停 · 你正在操作游戏",CruiseTeamRestoration.COMPLETED,
                    CruiseInactiveMirrorMigration.PROMPT)) {
                state.put("failureReason",state.optString("label"))
                if(active)gameBinding.onAutomaticPause(state.optString("id"),raw,now)
            }
            if(state.optString("status") in setOf("running","recovering"))state.remove("failureReason")
            state.put("updatedAt", System.currentTimeMillis()); data.write("cruise.json", state)
        }
        alert?.let{CruiseAlertNotice.post(this,it)}
        if(state.has("teamDuplicate")&&!state.optBoolean("duplicatePromptShown") || state.has(CruiseTeamChanges.TASK)&&!state.optBoolean("teamChangePromptShown")) {
            if(state.has("teamDuplicate"))state.put("duplicatePromptShown",true)
            if(state.has(CruiseTeamChanges.TASK))state.put("teamChangePromptShown",true)
            data.write("cruise.json",state)
            main.post {if(!CruiseOverlay.inPreview())runCatching{startActivity(Intent(this,AutomationActivity::class.java).putExtra("tab",2)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))}}
        }
        runCatching{CruiseLocalObservation.record(this,state,raw)}
        runCatching{CruiseDiagnostics.record(state,raw,lastWindow,now,data.read("process-binding.json"))}
        if (state.optString("status") == "done") {
            if(!state.has("completionPid"))state.put("completionPid",frame?.pid?:0)
            data.write("cruise.json",state)
            finishTask(state,raw)
            return@synchronized
        }
        tickInterval=CruisePacing.interval(state,now)
        val summary = noticeKey(this,state)
        val overlayState=CruiseProgress.uiSnapshot(state)
        // Rendering is not a second transaction. A disappearing heartbeat after
        // the commit can hide the overlay, never pause the task or replay input.
        val displayWindow=data.overlayHeartbeat()
        overlayUpdate=overlayWindow(overlayState,displayWindow,SystemClock.elapsedRealtime())
        main.removeCallbacks(renderOverlay);main.post(renderOverlay)
        keepAwake(state.optString("status") in setOf("waiting","running","recovering"),now)
        if (summary != lastNotice) { getSystemService(NotificationManager::class.java).notify(ID, notice(this, state)); lastNotice = summary }
        // Paused is still an active task: retain its controls and learn only reversible user navigation.
        // Background input requires the guest's verified private rendering surface.
    }

    private fun finishTask(state:JSONObject,snapshot:JSONObject?) {
        if(returning)return
        val now=SystemClock.elapsedRealtime()
        val finalFrame=CruiseFrame.read(snapshot,now)
        if(CruiseEarnings.settling(state,finalFrame?.raw?.optJSONObject("inventory"),now)) {
            invalidate(this)
            data.write("cruise.json",state)
            return
        }
        val close=CruiseCompletion.claimExit(state,processSession)
        data.write("cruise.json",state)
        if(close) {
            completedId=state.getString("id")
            finishObservation()
            exitCompletedRun(completedId,state.getInt("completionPid"))
            return
        }
        if(!CruiseCompletion.shouldReturn(state,processSession)) {completedId=state.optString("id");finishObservation();return}
        returning=true
        completedId=state.optString("id")
        invalidate(this)
        state.put("returnClaimed",true);data.write("cruise.json",state)
        main.post {
            // A read-only task owns an observation lease, never the game process.
            // The same PID may have been playing long before sync was requested.
            runCatching {startActivity(Intent(this,AutomationActivity::class.java)
                .putExtra("tab",CruiseCompletion.returnTab(state))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))}
            scope.launch { finishObservation() }
        }
    }

    // Called by the IO loop under the same lock as begin/end. Never touch the
    // installed desktop game. An old completion cannot close a new game session.
    private fun exitCompletedRun(id:String,pid:Int) {
        val closed=runCatching {
            val game=com.example.limbuszhcn.container.LocalContainerRuntime.GAME_PACKAGE
            val manager=com.lody.virtual.client.ipc.VActivityManager.get()
            val running=manager.getRunningAppProcesses(game,0).filter { it.packageName==game && it.pid>0 }
            if(running.isNotEmpty()) {
                if(running.none { it.pid==pid })return@runCatching false
                manager.killAppByPkg(game,0)
            }
            true
        }.getOrDefault(false)
        if(!closed)return
        exitingId=id
        main.post {
            synchronized(lock) {
                exitingId=""
                if(!CruiseCompletion.stillExiting(snapshot(this),id,pid))return@synchronized
                CruiseAlertNotice.cancel(this)
                main.removeCallbacks(renderOverlay)
                overlayUpdate=null
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                runCatching { getSystemService(ActivityManager::class.java).appTasks }.getOrNull()?.forEach { task->
                    runCatching {
                        val info=task.taskInfo
                        val root=info.baseIntent.component
                        val host=root?.packageName==packageName && root.className.startsWith("com.example.limbuszhcn.")
                        val guest=com.example.limbuszhcn.container.isVirtualGameTask(
                            com.example.limbuszhcn.container.LocalContainerRuntime.GAME_PACKAGE,
                            info.baseIntent.type,info.baseActivity?.className,info.topActivity?.className)
                        if(host||guest)task.finishAndRemoveTask()
                    }
                }
            }
        }
    }

    private fun finishObservation() {
        gameBinding.update(false,observations.read(),SystemClock.elapsedRealtime())
        invalidate(this)
        data.write("observe.json", JSONObject().put("schema", 1).put("untilElapsed", 0))
        keepAwake(gameBinding.parking(),SystemClock.elapsedRealtime())
    }

    private fun recover(state: JSONObject, frame: CruiseFrame) {
        val parked=CruiseParkedMirrorRecovery.inProgress(state)||CruiseInactiveMirrorMigration.inProgress(state)
        if (!parked&&!CruiseResume.battleRecoveryPending(state)&&CruiseBattle.finishedSingle(state,frame))return
        val routes = if(parked)JSONArray() else data.read("routes.json")?.optJSONArray("edges") ?: JSONArray()
        CruiseResume.next(state, frame, SystemClock.elapsedRealtime(), routes)?.let {
            send(state, frame, it.control, it.purpose, it.dragY, it.dragX,it.holdMs)
        }
    }

    private fun scopedRouteReceipt(s:JSONObject,f:CruiseFrame,p:JSONObject,r:JSONObject,at:Long):Boolean {
        if(CruiseInactiveMirrorMigration.receipt(s,p,r,at)||CruiseParkedMirrorRecovery.receipt(s,p,r,at)) {
            s.remove("pending")
            return true
        }
        return CruiseConsentedMirrorTrial.completeReceipt(s,f,p,r,at)
    }

    private fun tickEntranceTrial(saved: JSONObject) {
        val trial = entranceTrial ?: return
        val raw = observations.read()
        val now = SystemClock.elapsedRealtime()
        val frame = CruiseFrame.read(raw, now)
        lastWindow = data.read("window.json")
        val decision = if (CruiseSettings(this).enabled &&
            saved.optString("status") == "paused" && !saved.has("pending"))
            CruiseEntranceTrial.next(trial, frame, now, data.read("input-result.json"))
        else CruiseEntranceTrial.Decision.Stop("cruise_state_changed")
        when (decision) {
            is CruiseEntranceTrial.Decision.Navigate -> {
                requireNotNull(frame)
                trial.put("clicks", trial.optInt("clicks") + 1)
                send(trial, frame, decision.action.control, "plan_navigate", isolatedEntrance = true)
                android.util.Log.i("BybusEntranceTrial", "tap scene=${frame.scene} path=${decision.action.control.path}")
            }
            is CruiseEntranceTrial.Decision.Stop -> {
                stopEntranceTrial(data, decision.reason)
                android.util.Log.i("BybusEntranceTrial", "result=${decision.reason} clicks=${trial.optInt("clicks")}")
            }
            CruiseEntranceTrial.Decision.Wait -> Unit
        }
        val shown = JSONObject(saved.toString()).put("label", when {
            decision is CruiseEntranceTrial.Decision.Stop && decision.reason == "mirror_entrance" -> "已进入镜像迷宫"
            decision is CruiseEntranceTrial.Decision.Stop -> "未找到迷宫入口"
            else -> "正在查找镜像迷宫"
        })
        overlayUpdate = shown to CruiseProgress.showOverlay(lastWindow, now)
        main.removeCallbacks(renderOverlay)
        main.post(renderOverlay)
        tickInterval = 120
    }

    private fun send(state: JSONObject, frame: CruiseFrame, control: CruiseControl, purpose: String, dragY:Double=0.0,dragX:Double=0.0,holdMs:Int=0,battleStartReplan:Boolean=false, isolatedEntrance:Boolean=false) {
        stage="input"
        if(CruiseSettlementConsent.previewStep(state)!=null)return
        if(isolatedEntrance)require(BuildConfig.LOCAL_ENTRANCE_ONLY_QA && purpose=="plan_navigate")
        // Local navigation acceptance can exercise the production planner but
        // may not submit any gameplay, confirmation, or spending input.
        if(BuildConfig.LOCAL_ENTRANCE_ONLY_QA &&
            (dragY!=0.0 || dragX!=0.0 || holdMs!=0 || battleStartReplan ||
                !CruiseEntranceTargets.qaAllows(frame,control))) {
            state.put("status","paused").put("label","已暂停")
            return
        }
        val now = SystemClock.elapsedRealtime()
        val request = JSONObject().put("schema", 1).put("id", UUID.randomUUID().toString())
            .put("task", state.getString("id")).put("pid", frame.pid).put("generation", frame.generation)
            .put("width", frame.width).put("height", frame.height).put("control", control.id).put("path", control.path)
            .put("displayEpoch",frame.raw.optLong("displayEpoch"))
            .put("createdAt", now).put("expires", now + com.lody.virtual.client.automation.LimbusGestureFrames.START_WINDOW_MS).put("purpose", purpose)
        if(purpose=="plan_login"&&CruiseLateColdSavedTitle.owns(state)&&!state.has(CruiseMirrorMapRecovery.SCOPE))return
        if(state.has(CruiseMirrorMapRecovery.SCOPE)) {
            val parked=CruiseParkedMirrorRecovery.inProgress(state)
            val migrating=CruiseInactiveMirrorMigration.inProgress(state)
            val fence=if(migrating) {
                CruiseInactiveMirrorMigration.dispatch(state,frame,control,request,now)
            } else if(parked) {
                // This is a new cutoff for strictly reversible navigation only;
                // keep the existing exact cold-title guard for its own purpose.
                CruiseParkedMirrorRecovery.dispatchCutoff(state,frame,control,purpose,now,request.getString("id"))
                    ?: CruiseColdSavedTitle.dispatchCutoff(state,frame,control,purpose,now)
            } else CruiseMirrorMapRecovery.dispatchCutoff(state,frame,control,purpose,now)
            if(fence==null) {
                if(migrating)CruiseInactiveMirrorMigration.stop(state,"探索入口已变化")
                else if(parked)CruiseParkedMirrorRecovery.stop(state,"入口已变化，请重试")
                else CruisePlanRunner.stop(state,CruiseMirrorMapRecovery.dispatchHold(state,frame))
                return
            }
            request.put("sameMirrorManualCutoff",fence)
            if(purpose=="plan_battle_entry") {
                val proof=com.lody.virtual.client.automation.LimbusMirrorSavedBattleEntry.proof(
                    state,frame.raw,control.id,control.path)
                if(proof==null) {
                    CruisePlanRunner.stop(state,"请确认入场费用")
                    return
                }
                request.put(com.lody.virtual.client.automation.LimbusMirrorSavedBattleEntry.PROOF,proof)
            }
        }
        if (purpose=="battle_ego_slot") {
            state.optJSONObject("egoIntent")?.optInt("slotEnd")?.takeIf { it!=0 }?.let{request.put("slotEnd",it)}
        }
        if (purpose==SmartBattle.PURPOSE) {
            val input=state.getJSONObject("smartInput")
            request.put("smartInput",input)
            input.optInt("slotEnd").takeIf{it!=0}?.let{request.put("slotEnd",it)}
        }
        if (purpose=="battle_defense") request.put("defenseInput",state.getJSONObject("defenseInput"))
        if (purpose=="plan_shop_service"&&state.optJSONObject("shopTransaction")?.optString("kind")=="skillSearch")
            request.put("skillCostOnly",true)
        if (purpose in setOf("select", "start","battle_defense",SmartBattle.PURPOSE)||purpose.startsWith("battle_ego_")) frame.raw.optJSONObject("battle")?.let {
            request.put("battleController", it.optInt("controllerId"))
            if (it.optBoolean("turnKnown")) request.put("battleRound", it.optInt("round"))
            if (purpose in setOf("select","start","battle_defense",SmartBattle.PURPOSE,"battle_ego_open")) {
                val rebased=state.optJSONObject("smartHand")?.optBoolean("slotRebased")==true
                val layout=com.lody.virtual.client.automation.LimbusBattleSlots.layout(it)
                val selected=if(rebased&&purpose=="start")com.lody.virtual.client.automation.LimbusBattleSlots.selections(it) else null
                if(rebased&&(layout==null||purpose=="start"&&selected==null)) {
                    state.put("label","正在核对当前行动槽")
                    return
                }
                if(layout!=null) {
                    request.put("slotTopology",layout)
                    if(it.opt("waveIndex") is Number)request.put("battleWave",it.optInt("waveIndex"))
                }
                if(selected!=null)request.put("slotSelections",selected)
            }
        }
        if (purpose in setOf("plan_start_buffs_review","plan_start_buffs_confirm")) {
            state.optJSONObject("startBuffConfirm")?.takeIf{it.optLong("extra")>0}?.let {
                request.put("paidOpeningGrace",JSONObject().put("points",it.getInt("points")).put("spent",it.getInt("spent"))
                    .put("extra",it.getInt("extra")).put("selection",it.getString("selection")).apply {
                        if (purpose=="plan_start_buffs_confirm") put("convertRemainingPoints",it.getBoolean("convertRemainingPoints"))
                        else if(it.optBoolean("directReview")) put("directReview",true)
                    })
            }
        }
        if (purpose=="start") frame.raw.optJSONObject("battle")?.let { battle ->
            // Keep every defense accepted by the game, not merely a scheduled
            // all-guard row. The guest compares it on the actual DOWN frame.
            val guards=com.lody.virtual.client.automation.LimbusSmartInput.guardSnapshot(battle)
            if(guards.length()>0)request.put("guardSelections",guards)
        }
        if (battleStartReplan || purpose=="start" && SmartBattle.enabled(state) &&
            request.has("battleRound") && request.optInt("battleController")!=0) {
            require(purpose == "start" && request.has("battleRound") && request.optInt("battleController") != 0)
            request.put("battleStartReplan", true)
            val hand=state.optJSONObject("smartHand")
            if(hand!=null && hand.optInt("orders")>0 &&
                hand.optString("scope")=="${frame.pid}/${request.optInt("battleController")}/${request.optInt("battleRound")}")
                request.put("verifySkillOrders",true)
            val battle=frame.raw.getJSONObject("battle")
            val linked=OrdinaryGuard.startKey(state,battle,frame.pid)
            if(linked!=null)request.put("guardChain",linked)
            val mixed=if(SmartBattle.canSubmit(state,battle))
                com.lody.virtual.client.automation.LimbusBattleStartEvidence.mixedChain(battle) else null
            if(mixed!=null)request.put("selectionChain",mixed)
            if(state.optString("battlePhase")=="await_transition"&&(linked!=null||mixed!=null)) {
                request.put("guardStartRetry",true)
                if(state.optString("battleStartReplannedRound")==
                    "${frame.pid}:${request.optInt("battleController")}:${request.optInt("battleRound")}")
                    request.put("selectionUnchangedSince",state.optLong("battleStartReplanOriginalAt"))
            }
        }
        if(!com.lody.virtual.client.automation.LimbusBackgroundBattleStart.amend(state,frame.raw,request,now)) {
            state.put("label","后台恢复后的当前选招尚未确认")
            return
        }
        if(!com.lody.virtual.client.automation.LimbusSmartInput.attachRestoredCutoff(state,frame.raw,request)) {
            state.put("label","恢复后的选招或手动操作状态尚未确认")
            return
        }
        if(holdMs>0){require(holdMs in 200..1100&&dragX==0.0&&dragY==0.0&&purpose in setOf("battle_ego_open","battle_ego_select","battle_ego_speed"));request.put("holdMs",holdMs)}
        if(purpose==CruiseDeckOrder.PURPOSE) {
            val move=state.getJSONObject(CruiseDeckOrder.KEY).getJSONObject("move")
            require(move.getInt("origin")==control.id && move.optInt("target")!=0 && dragY!=0.0)
            request.put("teamOrderMove",JSONObject(move.toString()))
        }
        if(dragY!=0.0) {
            val limit=if(purpose=="plan_theme"&&control.role=="mirror_theme") .70 else .35
            require(dragY.isFinite()&&kotlin.math.abs(dragY)<=limit&&purpose in setOf(CruiseDeckOrder.PURPOSE,"plan_theme","plan_scroll_missions","plan_scroll_name","plan_scroll_formation","plan_scroll_fusion","plan_scroll_observation","plan_scroll_shop","plan_scroll_theme","plan_scroll_opening_category","plan_scroll_thread"))
            request.put("dragY",dragY)
        }
        if(dragX!=0.0) {
            require(dragX.isFinite()&&kotlin.math.abs(dragX)<=.35&&dragY==0.0&&purpose=="plan_scroll_daily"&&control.role=="daily_scroll")
            request.put("dragX",dragX)
        }
        if(purpose=="plan_module")state.optJSONObject("planTransaction")?.put("requestId",request.getString("id"))
        if(!CruiseConsentedMirrorTrial.dispatch(state,frame,control,request,now)) {
            CruisePlanRunner.stop(state,"未能确认战斗操作")
            return
        }
        state.put("pending", request)
        data.write(if(isolatedEntrance) CruiseEntranceTrial.FILE else "cruise.json", state)
        // A restart cannot replay an unacknowledged operation.
        data.write("input.json", request)
    }

    private fun recordRoute(from: CruiseFrame, to: CruiseFrame, control: String) {
        if (!CruiseNavigation.reversible(control) || from.controls.none { it.path == control }) return
        val edges = data.read("routes.json")?.optJSONArray("edges") ?: JSONArray()
        val all = (0 until edges.length()).map { edges.getJSONObject(it) }.filterNot {
            it.optInt("pid") != from.pid || it.optString("from") == from.scene && it.optString("control") == control
        }.takeLast(99) + JSONObject().put("pid", from.pid).put("from", from.scene).put("to", to.scene).put("control", control)
        data.write("routes.json", JSONObject().put("schema", 1).put("edges", JSONArray(all)))
    }

    override fun onDestroy() {
        if(BuildConfig.LOCAL_ENTRANCE_ONLY_QA) synchronized(lock) { stopEntranceTrial(data, "service_stopped") }
        filesObserver?.stopWatching()
        filesObserver=null
        gameBinding.close()
        main.removeCallbacks(renderOverlay);overlayUpdate=null
        keepAwake(false,SystemClock.elapsedRealtime())
        CruiseShade.stop()
        overlay.dispose()
        scope.cancel(); loop = null
        // Preserve the intent to run when Android destroys the service. A sticky restart
        // first reconciles the real screen and all pending receipts; it never replays them.
        synchronized(lock) {
            snapshot(this)?.takeIf { it.optString("status") in setOf("running", "recovering", "waiting") }?.let {
                it.put("status", "recovering").put("takeoverRequested",true).put("label", "运行服务已中断，等待恢复")
                data.write("cruise.json", it); invalidate(this)
                getSystemService(NotificationManager::class.java).notify(ID, notice(this, it))
            }
        }
        super.onDestroy()
    }

    class ControlReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!BuildConfig.CRUISE_AVAILABLE) return
            val state = snapshot(context) ?: return
            if (intent.getStringExtra("task") != state.optString("id")) return
            when (intent.action) { PAUSE -> pause(context, "已暂停"); END -> end(context) }
        }
    }

    companion object {
        private fun executable(frame:CruiseFrame)=CruiseFrameLoss.playable(frame.raw)||
            CruiseTeamApply.activeEditor(frame)!=null
        private fun recoveryFrame(frame:CruiseFrame)=CruiseFrameLoss.usableForRecovery(frame.raw,executable(frame))
        private val lock = Any()
        private var entranceTrial: JSONObject? = null
        private fun stopEntranceTrial(data: AutomationStore, reason: String) {
            val trial = entranceTrial ?: return
            entranceTrial = null
            // Clear host authorization even when the filesystem fails. The guest
            // additionally requires the unexpired, bounded lease on every tap.
            runCatching {
                data.write(CruiseEntranceTrial.FILE, JSONObject().put("schema", 1).put("status", "ended")
                    .put("id", trial.optString("id")).put("result", reason))
            }.onFailure { android.util.Log.w("BybusEntranceTrial", "terminal_write_failed") }
        }
        private const val ID = 4112
        private const val CHANNEL = "bybus_cruise"
        private const val PAUSE = "io.github.gravere.bybus.CRUISE_PAUSE"
        private const val END = "io.github.gravere.bybus.CRUISE_END"
        private val processSession = UUID.randomUUID().toString()
        private fun idleState()=JSONObject().put("schema",1).put("status","idle").put("label","选择配置，开始下一次巡航")
        internal fun keepEnabled(context:Context) {
            if(BuildConfig.CRUISE_AVAILABLE&&CruiseSettings(context).enabled)
                context.startForegroundService(Intent(context,CruiseService::class.java))
        }
        private fun storage(context: Context) = AutomationStore(File(context.filesDir, "automation-runtime"))
        // cruise.json belongs to the current run. Profiles and bindings belong to the
        // library, including when a sync is requested from the home quick page.
        internal fun teamLibrary(files:File) = AutomationStore(File(files,"automation"))
        fun snapshot(context: Context): JSONObject? = synchronized(lock) { runCatching {
            storage(context).read("cruise.json")?.also { state ->
                if (CruiseRecovery.restoreSession(state, processSession)) {
                    storage(context).write("cruise.json", state); invalidate(context)
                }
            }
        }.getOrNull() }
        internal fun switchSmart(context:Context,expected:String?,enable:Boolean,origin:HelmTrigger) = synchronized(lock) {
            val state=snapshot(context)
            if(!CruiseRecovery.unfinished(state)) {
                require(expected==null && enable){"本轮任务已结束"}
                val draft=CruisePresetSelection.load(context)
                begin(context,draft.policy,soloBattle=HelmDefaults.standalone(HelmDefaults.read(context)))
                android.util.Log.i("BybusCruise","standalone-start source=${origin.name}")
            } else {
                require(state!=null && expected==state.optString("id") && state.has("battleOptions") &&
                    CruiseSettlementConsent.previewStep(state)==null &&
                    (state.has("plan")||state.optBoolean("smartOnly"))){"当前任务无法切换战斗策略"}
                if(!enable&&state.optBoolean("smartOnly")) {
                    end(context)
                } else {
                    val old=state.optJSONObject("helmBase")?.let(SmartPolicy::parse)?:SmartBattle.explicit(state).smart

                    val next=old.copy(enabled=enable)
                    state.put("smartNext",next.json())
                    SmartBattle.applyChange(state)
                    storage(context).write("cruise.json",state)
                }
            }
        }
        internal fun restoreLibrary(context:Context,restore:()->Boolean) = synchronized(lock) {
            require(!CruiseRecovery.unfinished(snapshot(context))){"请先结束当前巡航，再还原队伍"}
            restore()
        }
        internal fun setExitAfter(context:Context,id:String,value:Boolean) = synchronized(lock) {
            val state=snapshot(context)?:return@synchronized false
            if(state.optString("id")!=id||!CruiseCompletion.editable(state))return@synchronized false
            storage(context).write("cruise.json",state.put(CruiseCompletion.EXIT,value))
            true
        }
        internal fun begin(context: Context, policy: String, plan: AutomationPlan? = null,
                           soloBattle:CruiseBattleOptions?=null, overlayStart:CruiseOverlayStart?=null, exitAfter:Boolean=false,
                           ticketStart:CruiseOverlayStart?=null,
                           overlayVisible:(()->Boolean)?=null) = synchronized(lock) {
            require(BuildConfig.CRUISE_AVAILABLE && CruiseSettings(context).enabled)
            require(policy in setOf("winrate", "damage"))
            val profileId = if(soloBattle!=null)null else plan?.profileId ?: CruiseSettings(context).selected
            val profile=teamLibrary(context.filesDir).profiles().firstOrNull{it.id==profileId}
            val quotePreview=soloBattle!=null||plan?.steps?.singleOrNull()?.options?.optBoolean(CruiseSettlementConsent.PREVIEW)==true
            require(quotePreview||profile?.configuration?.has(CruiseTeamChanges.SAVED)!=true){"请先确认游戏编队的变动"}
            val team = if(quotePreview)JSONObject() else CruiseTeams.resolve(profile)
            if(!quotePreview)plan?.steps?.firstOrNull{it.job==AutomationJob.Mirror}?.options
                ?.optJSONObject("strategy")?.takeIf{it.has("guide")}?.let{raw->
                    val guide=MirrorStrategy.parse(raw).guide?:return@let
                    val members=(FormationCode.read(CruiseTeams.displayCode(team)) as? FormationRead.Known)?.formation?.members
                    val warning=guide.warning(members.orEmpty())
                    require(warning==null){warning.orEmpty()}
                }
            val current = snapshot(context)
            require(CruiseOverlayStart.permits(current,overlayStart,ticketStart)) { "请先继续或结束当前巡航" }
            val review = overlayStart ?: ticketStart
            if(review!=null) {
                require(plan===review.plan && policy==review.policy && soloBattle==null)
                require(Build.VERSION.SDK_INT<33 || context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)==
                    android.content.pm.PackageManager.PERMISSION_GRANTED) { "请在系统设置允许 BYBUS 发送通知后再开始" }
                review.validate(CruisePresetSelection.load(context),profile,current)
            }
            if(overlayStart!=null) {
                val window=storage(context).overlayHeartbeat()
                require(overlayVisible?.invoke()==true && CruiseOverlayNotice.visiblePreference(context) &&
                    CruiseProgress.showOverlay(window,SystemClock.elapsedRealtime())) { "请回到游戏后重新核对" }
            }
            val state = JSONObject().put("schema", 1).put("id", UUID.randomUUID().toString()).put("status", "waiting")
                .put("hostSession", processSession)
                .put("startedElapsed", SystemClock.elapsedRealtime()).put("profileId", profileId)
                .put("teamSnapshot", if(quotePreview)null else team)
                .put("checkTeamChange",!quotePreview)
                .put("policy", policy).put("turns", 0).put("startedAt", System.currentTimeMillis()).put("label", "等待进入游戏")
            if(!quotePreview&&profile!=null&&CruiseTeamBinding.pending(profile))state.put("prepareTeams",true)
            val battle=soloBattle?:if(quotePreview)CruiseBattleOptions() else
                HelmDefaults.resolve(context,profile,plan?.battleOptions?:CruiseBattleOptions.fromAalc(team))
            if(plan!=null)state.put("plan",plan.copy(battleOptions=battle).json()).put("planStep",0).put("completedInStep",0)
                .put("modulesUsed",0).put("lunacyUsed",0).put("refillsUsed",0)
            if(exitAfter && !quotePreview && CruiseCompletion.editable(state))state.put(CruiseCompletion.EXIT,true)
            if(!quotePreview && !state.optBoolean("prepareTeams") && plan?.steps?.firstOrNull()?.let{
                    it.job==AutomationJob.Mirror && it.options.optString("existingMirror")==ExistingMirrorAction.Continue.name
                }==true)state.put(CruiseMirrorContinuation.VERIFY,true)
            if(soloBattle!=null){
                state.put("smartOnly",true).put("label","进入战斗后自动选招")
                if(HelmRecognition.enabled(context))state.put("autoHelmTeam",true).put("helmGlobal",battle.smart.json())
            }
            state.put("battleOptions",battle.json())
            if(overlayStart!=null)check(overlayVisible?.invoke()==true){"悬浮窗已收起，请重新核对"}
            if(plan!=null) {
                if(!quotePreview && CruiseTeams.teamHelm(profile)?.helmMode==HelmMode.Follow)
                    state.put("guideFollowGlobal",true)
                MirrorGuide.update(state,state.getLong("startedElapsed"))
            }
            storage(context).write("cruise.json", state); invalidate(context)
            context.startForegroundService(Intent(context, CruiseService::class.java))
        }
        internal fun syncBoundTeam(context:Context,id:String):String=synchronized(lock) {
            require(BuildConfig.CRUISE_AVAILABLE&&CruiseSettings(context).enabled){"请先启用巡航"}
            require(!CruiseRecovery.unfinished(snapshot(context))){"请先结束当前巡航"}
            val profile=requireNotNull(teamLibrary(context.filesDir).profiles().singleOrNull{it.id==id}){"队伍已变动"}
            require(CruiseTeamBinding.pending(profile) && !profile.configuration.has(CruiseTeamChanges.SAVED)){"请重新核对游戏编队"}
            launchTeamSync(context,profile)
        }

        internal fun beginSync(context:Context,catalog:Boolean=false,inventory:Boolean=false,order:JSONObject?=null):String=synchronized(lock) {
            require(BuildConfig.CRUISE_AVAILABLE&&CruiseSettings(context).enabled)
            require(snapshot(context)?.optString("status") !in setOf("waiting","running","paused","recovering")){"请先结束当前巡航"}
            val state=JSONObject().put("schema",1).put("id",UUID.randomUUID().toString()).put("status","waiting")
                .put("hostSession",processSession).put(if(inventory)"inventoryOnly" else if(catalog)"catalogOnly" else "syncOnly",true).put("startedAt",System.currentTimeMillis())
                .put("startedElapsed",SystemClock.elapsedRealtime()).put("label",if(inventory)"准备读取观测数据" else if(catalog)"准备读取采光关卡" else "准备同步游戏编队")
            if(!catalog && !inventory) {
                if(order!=null)CruiseDeckOrder.checkLocal(order,teamLibrary(context.filesDir).profiles())
                state.put(CruiseDeckOrder.KEY,order?:CruiseDeckOrder.read())
            }
            storage(context).write("cruise.json",state);invalidate(context)
            context.startForegroundService(Intent(context,CruiseService::class.java));state.getString("id")
        }
        internal fun prepareTeamsOnLaunch(context:Context)=synchronized(lock) {
            if(!BuildConfig.CRUISE_AVAILABLE||!CruiseSettings(context).enabled)return@synchronized
            val old=snapshot(context)
            if(CruiseRecovery.unfinished(old))return@synchronized
            val target=CruiseTeamTransfer.launchRename(old,teamLibrary(context.filesDir).profiles())?:return@synchronized
            launchTeamSync(context,target)
        }
        private fun launchTeamSync(context:Context,target:AutomationProfile):String {
            val state=JSONObject().put("schema",1).put("id",UUID.randomUUID().toString()).put("status","waiting")
                .put("hostSession",processSession).put("teamSyncOnly",true).put("prepareTeams",true)
                .put("startedAt",System.currentTimeMillis()).put("startedElapsed",SystemClock.elapsedRealtime()).put("label","准备同步导入队伍")
            state.put("profileId",target.id)
            if(target.configuration.has(CruiseTeamChanges.RESTORE))
                CruiseTeamRestoration.standalone(state,target,SystemClock.elapsedRealtime())
            storage(context).write("cruise.json",state);invalidate(context)
            context.startForegroundService(Intent(context,CruiseService::class.java))
            return state.getString("id")
        }
        fun pause(context: Context, reason: String, serviceError:Boolean=false,expectedId:String?=null) = synchronized(lock) {
            if(expectedId!=null&&snapshot(context)?.optString("id")!=expectedId)return@synchronized
            if(BuildConfig.LOCAL_ENTRANCE_ONLY_QA && entranceTrial != null) {
                stopEntranceTrial(storage(context), "stopped")
                return@synchronized
            }
            val state = snapshot(context) ?: return@synchronized
            if (state.optString("status") in setOf("ended", "done", "paused")) return@synchronized
            // A bad observation must not make the error handler rethrow it and
            // kill the entire service loop. Keep the last good checkpoint.
            val frame=runCatching { CruiseFrame.read(storage(context).read("snapshot.json"), SystemClock.elapsedRealtime()) }.getOrNull()
            if (frame != null) CruiseResume.rememberCheckpoint(state,frame)
            state.remove(CruiseTouch.KEY)
            state.put("status", "paused").put("label", reason)
            state.remove("takeoverRequested")
            storage(context).write("cruise.json", state); invalidate(context)
            channel(context); context.getSystemService(NotificationManager::class.java).notify(ID, notice(context, state))
            if(serviceError)CruiseAlertNotice.post(context,CruiseAlertPolicy.serviceError())
        }
        internal fun updateObservation(context:Context,id:String,value:MirrorStrategy)=synchronized(lock) {
            val state=requireNotNull(snapshot(context)){"任务已结束"}
            require(state.optString("id")==id&&state.optString("status")=="paused"){"请先暂停当前任务"}
            require(!state.has("pending")&&!state.has("observationTx")){"请先核对尚未完成的观测操作"}
            val plan=AutomationPlan.parse(state.getJSONObject("plan"));val current=state.optInt("planStep")
            require(plan.steps.getOrNull(current)?.job==AutomationJob.Mirror){"当前不是镜像迷宫任务"}
            val updated=plan.copy(steps=plan.steps.mapIndexed{index,step->
                if(index<current||step.job!=AutomationJob.Mirror)step else {
                    val options=JSONObject(step.options.toString());val old=MirrorStrategy.parse(options.optJSONObject("strategy"))
                    options.put("strategy",old.copy(skipGiftObservation=value.skipGiftObservation,observedGifts=value.observedGifts,
                        observationBudget=value.observationBudget).json());step.copy(options=options)
                }
            })
            state.put("plan",updated.json()).put("label","观测设置已更新，返回游戏后继续")
            for(k in listOf("planWait","planNavigation","observationFilterReset","observationSelection","observationScroll"))state.remove(k)
            storage(context).write("cruise.json",state);invalidate(context)
            channel(context);context.getSystemService(NotificationManager::class.java).notify(ID,notice(context,state))
        }
        internal fun canRequestNotificationResume(context:Context,taskId:String):Boolean=synchronized(lock) {
            BuildConfig.CRUISE_AVAILABLE&&CruiseSettings(context).enabled&&
                snapshot(context)?.let{!it.has(CruiseNotificationResume.KEY)&&CruiseNotificationResume.eligible(it,taskId)}==true
        }

        internal fun requestNotificationResume(context:Context,taskId:String,openedAt:Long)=synchronized(lock) {
            if(!BuildConfig.CRUISE_AVAILABLE||!CruiseSettings(context).enabled)return@synchronized
            val state=snapshot(context)?:return@synchronized
            if(SystemClock.elapsedRealtime()-openedAt !in 0..5_000 || !CruiseNotificationResume.request(state,taskId,openedAt))
                return@synchronized
            storage(context).write("cruise.json",state)
            invalidate(context)
        }

        private fun resumeFromFrame(context:Context,state:JSONObject,frame:CruiseFrame,receipt:JSONObject?,now:Long,
            launch:CruiseNotificationResume.Launch?=null):Boolean {
            if(!recoveryFrame(frame)||state.has("teamDuplicate")||state.has(CruiseTeamChanges.TASK)||
                CruiseInactiveMirrorMigration.offered(state))return false
            state.put("checkTeamChange",true)
            state.remove("teamChangeWaitAt")
            if(CruiseTeamChanges.checkTask(state,frame)&&state.has(CruiseTeamChanges.TASK))return false
            val accepted=if(launch==null)CruiseResume.begin(state,frame,receipt,now)
                else CruiseResume.beginFromLaunch(state,frame,receipt,now,launch)
            if(accepted && state.optJSONObject("pending")?.has("cancelRequestedAt")==true)
                storage(context).write("input.json",CruiseReceipts.cancellation(state))
            if(accepted){state.remove(CruiseShopWatchdog.KEY);state.remove(CruiseShopOcclusion.KEY)}
            return accepted
        }

        internal fun answerParkedMirror(context:Context,offer:CruiseInactiveMirrorMigration.Offer,accept:Boolean):Boolean=synchronized(lock) {
            if(!BuildConfig.CRUISE_AVAILABLE||BuildConfig.LOCAL_ENTRANCE_ONLY_QA||!CruiseSettings(context).enabled)
                return@synchronized false
            val state=snapshot(context)?:return@synchronized false
            val now=SystemClock.elapsedRealtime()
            val ok=if(!accept) CruiseInactiveMirrorMigration.dismiss(state,offer.task,offer.nonce) else {
                val frame=CruiseFrame.read(storage(context).read("snapshot.json"),now)?:return@synchronized false
                if(!CruiseFrameLoss.usableForExplicitResume(frame.raw,executable(frame),now))return@synchronized false
                CruiseInactiveMirrorMigration.accept(state,frame,offer.task,offer.nonce,now)
            }
            if(!ok)return@synchronized false
            state.remove(CruiseNotificationResume.KEY)
            storage(context).write("cruise.json",state)
            invalidate(context)
            if(accept)context.startForegroundService(Intent(context,CruiseService::class.java))
            else context.getSystemService(NotificationManager::class.java).notify(ID,notice(context,state))
            true
        }

        fun resume(context: Context,expectedId:String?=null): Boolean = synchronized(lock) {
            if(expectedId!=null&&snapshot(context)?.optString("id")!=expectedId)return@synchronized false
            if (!CruiseSettings(context).enabled) return@synchronized false
            if(BuildConfig.LOCAL_ENTRANCE_ONLY_QA) {
                val data = storage(context)
                val saved = data.read("cruise.json") ?: return@synchronized false
                if(saved.optString("status") != "paused" || saved.has("pending")) return@synchronized false
                if(entranceTrial != null) return@synchronized true
                val now = SystemClock.elapsedRealtime()
                val frame = CruiseFrame.read(data.read("snapshot.json"), now) ?: return@synchronized false
                if(frame.raw.opt("focused") != true || CruiseEntranceSafety.protectedSurface(frame))
                    return@synchronized false
                entranceTrial = CruiseEntranceTrial.start(UUID.randomUUID().toString(), frame, now)
                data.write("observe.json", JSONObject().put("schema",1).put("untilElapsed", now+CruiseEntranceTrial.WINDOW_MS))
                context.startForegroundService(Intent(context,CruiseService::class.java))
                return@synchronized true
            }
            val state = snapshot(context) ?: return@synchronized false
            if (state.optString("status") != "paused") return@synchronized false
            if(state.has("teamDuplicate")||state.has(CruiseTeamChanges.TASK))return@synchronized false
            val raw = storage(context).read("snapshot.json")
            val now = SystemClock.elapsedRealtime()
            val frame = CruiseFrame.read(raw,now) ?: return@synchronized false
            if(!CruiseFrameLoss.usableForExplicitResume(frame.raw,executable(frame),now))return@synchronized false
            state.remove(CruiseNotificationResume.KEY)
            val accepted=resumeFromFrame(context,state,frame,storage(context).read("input-result.json"),SystemClock.elapsedRealtime())
            storage(context).write("cruise.json",state)
            if(!accepted) {
                if(state.has(CruiseTeamChanges.TASK)) {
                    invalidate(context)
                    channel(context)
                    context.getSystemService(NotificationManager::class.java).notify(ID,notice(context,state))
                    context.startForegroundService(Intent(context,CruiseService::class.java))
                }
                return@synchronized false
            }
            CruiseAlertNotice.cancel(context)
            context.startForegroundService(Intent(context, CruiseService::class.java)); true
        }
        internal fun chooseTeamChange(context:Context,id:String,expected:String,restore:Boolean,task:Boolean):String?=synchronized(lock) {
            if(restore)require(BuildConfig.CRUISE_AVAILABLE&&CruiseSettings(context).enabled){"请先开启巡航，再恢复游戏编队"}
            val previous=snapshot(context)
            if(!task) {
                require(!CruiseRecovery.unfinished(previous)){"已有未结束的巡航，请先处理当前任务"}
                val profile=teamLibrary(context.filesDir).chooseGameChange(id,expected,restore)
                return@synchronized if(restore)launchTeamSync(context,profile) else null
            }
            val state=requireNotNull(previous){"任务已结束"}
            require(state.optString("id")==id){"任务已变化"}
            if(restore)CruiseTeamRestoration.request(state,expected,processSession,System.currentTimeMillis(),SystemClock.elapsedRealtime())
            else CruiseTeamChanges.chooseTask(state,expected,false)
            storage(context).write("cruise.json",state);invalidate(context)
            channel(context);context.getSystemService(NotificationManager::class.java).notify(ID,notice(context,state))
            if(restore)context.startForegroundService(Intent(context,CruiseService::class.java))
            id.takeIf{restore}
        }
        internal fun chooseDuplicate(context:Context,id:String,profile:String,slot:Int?,request:String?=null)=synchronized(lock) {
            val state=requireNotNull(snapshot(context)){"任务已结束"}
            require(state.optString("id")==id&&!state.has("pending")){"任务已变化"}
            if(request!=null)require(state.optJSONObject("teamDuplicate")?.optString("request",profile)==request){"编队确认已变化"}
            CruiseTeamDuplicates.choose(state,profile,slot)
            state.getJSONObject("teamTransfer").put("at",SystemClock.elapsedRealtime())
            state.put("waitingAt",System.currentTimeMillis())
            storage(context).write("cruise.json",state);invalidate(context)
            context.startForegroundService(Intent(context,CruiseService::class.java))
        }
        internal fun endFromShelf(context:Context,shown:JSONObject):Boolean=synchronized(lock) {
            val current=snapshot(context)?:return@synchronized false
            if(!CruiseRecovery.unfinished(current) || current.optString("id")!=shown.optString("id") ||
                current.optString("status")!=shown.optString("status") ||
                CruiseShelf.token(current)!=CruiseShelf.token(shown))return@synchronized false
            end(context)
            true
        }
        internal fun endDisplayed(context:Context,id:String?) = synchronized(lock) {
            val state=snapshot(context)
            if(!id.isNullOrBlank() && state?.optString("id")==id && CruiseRecovery.unfinished(state))end(context)
        }
        fun end(context: Context) = synchronized(lock) {
            if(BuildConfig.LOCAL_ENTRANCE_ONLY_QA && entranceTrial != null) {
                stopEntranceTrial(storage(context), "stopped")
                return@synchronized
            }
            CruiseAlertNotice.cancel(context)
            snapshot(context)?.let { it.put("status", "ended").put("label", "巡航已结束").remove("pending")
                it.remove(CruiseNotificationResume.KEY)
                it.remove(CruiseInactiveMirrorMigration.KEY)
                it.remove(CruiseParkedMirrorRecovery.ATTEMPT)
                it.remove("teamDuplicate");it.remove("duplicatePromptShown")
                it.remove(CruiseTeamChanges.TASK);it.remove("teamChangePromptShown")
                storage(context).write("cruise.json", it) }
            invalidate(context)
            storage(context).write("observe.json", JSONObject().put("schema", 1).put("untilElapsed", 0))
            if(CruiseSettings(context).enabled) keepEnabled(context) else {
                context.stopService(Intent(context, CruiseService::class.java))
                context.getSystemService(NotificationManager::class.java).cancel(ID)
            }
        }
        private fun invalidate(context: Context) {
            val data = storage(context)
            data.write("input.json", CruiseReceipts.cancellation(data.read("cruise.json")))
        }
        private fun channel(context: Context) { context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "巡航任务", NotificationManager.IMPORTANCE_LOW)) }
        private fun noticeKey(context:Context,state:JSONObject)=CruiseOverlayNotice.visiblePreference(context).toString()+":"+
            if(CruiseRecovery.unfinished(state))CruiseProgress.notificationKey(state) else "idle"

        internal fun notice(context: Context, state: JSONObject): Notification {
            val active=CruiseRecovery.unfinished(state)
            val paused = state.optString("status") == "paused"
            val overlayHidden=!CruiseOverlayNotice.visiblePreference(context)
            val restore=if(overlayHidden)CruiseOverlayNotice.restoreAction(context) else null
            val open = PendingIntent.getActivity(context, ID, Intent(context, AutomationActivity::class.java).putExtra("tab", if(active)2 else 0).putExtra("presets",!active)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            fun action(name: String) = PendingIntent.getBroadcast(context, name.hashCode(), Intent(context, ControlReceiver::class.java)
                .setAction(name).putExtra("task", state.optString("id")), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val continueAction=if(paused) PendingIntent.getActivity(context,ID+1,
                CruiseLaunch.continueIntent(context,state.optString("id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) else null
            val builder=Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notification_bus)
                .setContentTitle(if(active)CruiseProgress.notificationTitle(state) else "巡航待命")
                .setContentText(if(overlayHidden)CruiseOverlayNotice.OPEN else if(active)CruiseProgress.mainProgress(state) else "点按配置下一次任务")
                .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false).setContentIntent(restore?:open)
            if(restore!=null)builder.addAction(Notification.Action.Builder(null,CruiseOverlayNotice.OPEN,restore).build())
            if(active)builder.setStyle(Notification.BigTextStyle().bigText(
                (if(overlayHidden)CruiseOverlayNotice.OPEN+"\n" else "")+CruiseProgress.mainProgress(state)+"\n"+state.optString("label")))
                .apply { val (total,value)=CruiseProgress.notificationProgress(state);setProgress(total,value,false) }
                .addAction(Notification.Action.Builder(null, if (paused) "继续" else "暂停", continueAction?:action(PAUSE)).build())
                .addAction(Notification.Action.Builder(null, "结束", action(END)).build())
            return builder.build()
        }
    }
}
