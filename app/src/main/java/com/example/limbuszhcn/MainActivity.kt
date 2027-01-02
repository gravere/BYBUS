package com.example.limbuszhcn

import android.os.Bundle
import android.os.Process
import android.content.Intent
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.core.view.doOnPreDraw
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.example.limbuszhcn.automation.CruiseLaunch
import com.example.limbuszhcn.container.AndroidContainerRuntimeFactory
import com.example.limbuszhcn.container.AndroidInstalledGameImporter
import com.example.limbuszhcn.container.ContainerPatchInstaller
import com.example.limbuszhcn.container.ContainerRuntime
import com.example.limbuszhcn.container.ContainerStatus
import com.example.limbuszhcn.container.GameImportRequest
import com.example.limbuszhcn.container.LocalizeSnapshotExporter
import com.example.limbuszhcn.container.MicrogContainerConfig
import com.example.limbuszhcn.container.TranslationRedirectGate
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import java.io.File

/**
 * 汉化器主界面，负责准备容器、从 GitHub Releases 更新汉化并启动容器内游戏。
 */
class MainActivity : ComponentActivity() {
    private var homeCreated = false
    private var homeGame by androidx.compose.runtime.mutableStateOf<HomeGame?>(null)
    private var expandingGame=false
    // Each visible spell has its own stop. An earlier background trip must
    // never satisfy a subsequent split -> fullscreen handoff.
    private var homeStopped=kotlinx.coroutines.CompletableDeferred<Unit>()
    // Only the private ResultReceiver and its last ticket survive collapse. Never keep
    // the player View, Activity, Surface or a second rendering loop alive on the home page.
    private var parkedDisplay:Bundle?=null
    private fun forgetDisplay() {
        val old=parkedDisplay
        parkedDisplay=null
        HomeDisplay.release(old)
    }

    private suspend fun returnToPreview(portrait:Boolean):Boolean {
        val old=parkedDisplay ?:return false
        if(!portrait) {forgetDisplay();return false}
        val ready=HomeDisplay.canReopen(old)
        // A late reply must not surface a game after leaving the app or after a different handoff.
        if(old!==parkedDisplay || !entryVisible || isDestroyed || isFinishing || homeGame!=null)return true
        if(ready && acceptHomeGame(old))return true
        forgetDisplay()
        return false
    }
    // Keep the launcher's actual axis through the two configuration changes
    // caused by full screen -> split -> launcher. Never change device rotation.
    private var homeAxis=android.content.res.Configuration.ORIENTATION_UNDEFINED
    private val tablet get()=PassModel.tablet(resources.configuration.smallestScreenWidthDp)
    private fun returnOrientation():Int {
        if(tablet||isInMultiWindowMode)return normalOrientation
        val locked=android.provider.Settings.System.getInt(contentResolver,
            android.provider.Settings.System.ACCELEROMETER_ROTATION,1)==0
        if(!locked)return normalOrientation
        return when(homeAxis) {
            android.content.res.Configuration.ORIENTATION_PORTRAIT->android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
            android.content.res.Configuration.ORIENTATION_LANDSCAPE->android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
            else->normalOrientation
        }
    }
    private val normalOrientation get()=if(tablet)android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_USER

    // The existing home task can still be portrait-locked while the game is
    // landscape. Choose the destination axis before promoting that task.
    internal fun prepareSplitDirection():Int? {
        if(isFinishing || isDestroyed || isInMultiWindowMode || isChangingConfigurations ||
            homeGame!=null || entryVisible)return null
        val old=requestedOrientation
        if(old==previewOrientation(true))return null
        return runCatching {requestedOrientation=previewOrientation(true);old}.getOrNull()
    }
    internal fun restoreUnusedDirection(previous:Int) {
        if(!isFinishing && !isDestroyed && homeGame==null && requestedOrientation==previewOrientation(true))
            runCatching {requestedOrientation=previous}
    }

    private fun acceptHomeGame(extras:Bundle?):Boolean {
        val next=HomeDisplay.create(this,extras) ?:return false
        if(parkedDisplay===extras) {
            parkedDisplay=null
            Log.i("BybusPreview","reattaching parked player")
        } else forgetDisplay()
        homeGame?.dispose(true)
        homeGame=next
        if(next.split)SplitArrival.cover(this,next.arrivalId)
        requestedOrientation=previewOrientation(next.split)
        cruiseRecovery?.cancel()
        cruiseTask=null
        cruiseHomeRequest="display-${android.os.SystemClock.elapsedRealtimeNanos()}"
        if(lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED))next.show()
        android.util.Log.i("BybusPreview","home attached")
        return true
    }

    private fun previewOrientation(split:Boolean)=if(split||tablet)
        android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT

    internal fun switchPlayerLayout(current:HomeGame,split:Boolean) {
        if(homeGame!==current || expandingGame || current.returning || current.split==split)return
        expandingGame=true
        lifecycleScope.launch {
            try {
                fun valid()=homeGame===current && !isChangingConfigurations && !isFinishing && !isDestroyed &&
                    !current.returning && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
                if(tablet && TabletLayoutSwap.show(this@MainActivity,current,split,::valid))return@launch
                if(!valid())return@launch
                current.joinTicket(end=false)
                if(homeGame!==current || isChangingConfigurations || isFinishing)return@launch
                current.changeLayout(split)
                requestedOrientation=previewOrientation(split)
            } finally { expandingGame=false }
        }
    }

    internal fun closeHomeGame(current:HomeGame) {
        if(homeGame!==current || expandingGame || current.returning)return
        expandingGame=true
        lifecycleScope.launch {
            try {
                current.joinTicket(end=false)
                detachHomeGame(current,park=true)
            } finally { expandingGame=false }
        }
    }

    internal fun retirePreview(current:HomeGame,ticket:Long,reported:Long,leaving:Boolean,returned:Boolean) {
        val action=PreviewDelivery.retirement(ticket,reported,
            homeGame===current && !isChangingConfigurations && !isFinishing && !isDestroyed,
            leaving || expandingGame,!current.split && !tablet && !isInMultiWindowMode,returned)
        if(action==PreviewDelivery.Retirement.IGNORE)return
        if(action==PreviewDelivery.Retirement.RECONNECT)current.requestPortraitReturn()
        PersistentDiagnosticLog.info(TAG,"Home preview retired action=$action")
        detachHomeGame(current)
    }

    private fun detachHomeGame(current:HomeGame,park:Boolean=false) {
        if(homeGame!==current)return
        if(park)parkedDisplay=current.park() else current.dispose(true)
        homeGame=null
        requestedOrientation=returnOrientation()
        if(entryVisible)refreshHomeAfterResume()
    }

    internal suspend fun homeGameAlive():Boolean=withContext(Dispatchers.IO) {
        containerRuntime.hasRunningGame()
    }

    internal fun endHomeGame(current:HomeGame) {
        if(homeGame!==current || expandingGame)return
        expandingGame=true
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    com.example.limbuszhcn.storage.OperationLock.run(filesDir.toPath()) {
                        val service=com.example.limbuszhcn.automation.CruiseService
                        val app=applicationContext
                        if(com.example.limbuszhcn.automation.CruiseRecovery.unfinished(service.snapshot(app))) {
                            service.pause(app,"已结束游戏，任务已暂停")
                            check(service.snapshot(app)?.optString("status") in listOf("paused","done","ended")){"未能暂停巡航"}
                        }
                    }
                }
                if(homeGame!==current)return@launch
                current.joinTicket(end=true)
                if(homeGame!==current)return@launch
                withContext(Dispatchers.IO) {
                    com.example.limbuszhcn.storage.OperationLock.run(filesDir.toPath()) {
                        val run=com.example.limbuszhcn.automation.CruiseService.snapshot(applicationContext)
                        check(!com.example.limbuszhcn.automation.CruiseRecovery.unfinished(run) ||
                            run?.optString("status")=="paused"){"巡航已重新启动"}
                        containerRuntime.stopGame()
                    }
                }
                detachHomeGame(current)
            } catch(e:kotlinx.coroutines.CancellationException) { throw e }
              catch(e:Exception) {
                if(homeGame===current)current.cancelReturn()
                android.widget.Toast.makeText(this@MainActivity,"未能结束游戏，请先暂停任务再重试",android.widget.Toast.LENGTH_SHORT).show()
            } finally {expandingGame=false}
        }
    }

    internal fun moveToSystemWindow(current:HomeGame) {
        if(homeGame!==current||expandingGame||current.returning)return
        expandingGame=true
        lifecycleScope.launch {
            try {
                current.joinTicket(end=false)
                if(homeGame!==current||isFinishing||isChangingConfigurations)return@launch
                SystemGameActivity.open(applicationContext,current.save())
                // Transfer the same endpoint. Only the new owner can release
                // the game after its first monotonically newer ticket.
                current.dispose(false)
                homeGame=null
                requestedOrientation=returnOrientation()
            } catch(e:kotlinx.coroutines.CancellationException) {throw e}
            catch(e:RuntimeException) {
                current.cancelReturn()
                android.widget.Toast.makeText(this@MainActivity,"系统暂未允许打开小窗",android.widget.Toast.LENGTH_SHORT).show()
            } finally { expandingGame=false }
        }
    }
    internal fun expandHomeGame(current:HomeGame) {
        if(homeGame!==current || expandingGame)return
        expandingGame=true
        lifecycleScope.launch {
            try {
                val stopped=homeStopped
                if(current.split)current.joinTicket(end=false)
                val moved=withContext(Dispatchers.IO) {
                    runCatching { containerRuntime.resumeGameIfRunning {
                        homeGame===current && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
                    } }.getOrDefault(false)
                }
                if(homeGame!==current)return@launch
                // moveToFront returns as soon as the move is requested. Restoring
                // the ticket's portrait preference while it can still draw makes
                // Android rotate twice, even though both game views are landscape.
                val covered=if(moved && current.split) {
                    kotlinx.coroutines.withTimeoutOrNull(1600L){stopped.await()}!=null || !hasWindowFocus()
                } else moved
                if(homeGame!==current || isDestroyed || isFinishing)return@launch
                if(covered)detachHomeGame(current)
                else {
                    if(current.split)current.cancelReturn()
                    android.widget.Toast.makeText(this@MainActivity,"暂时无法恢复全屏，请稍后重试",android.widget.Toast.LENGTH_SHORT).show()
                }
            } finally { expandingGame=false }
        }
    }
    private var cruiseLaunchRevision by androidx.compose.runtime.mutableIntStateOf(0)
    private var cruiseHomeRequest by androidx.compose.runtime.mutableStateOf<String?>(null)
    private var communityRequest by androidx.compose.runtime.mutableLongStateOf(0L)
    private var cruiseTask by androidx.compose.runtime.mutableStateOf<org.json.JSONObject?>(null)
    private var cruiseGameRunning by androidx.compose.runtime.mutableStateOf<Boolean?>(null)
    private var cruiseOpening by androidx.compose.runtime.mutableIntStateOf(0)
    private var cruiseRecovery: Job? = null
    private var cruiseToolsOpened = false
    private var pendingLauncherRoute = false
    private var entryRoute: Job? = null
    private val foregroundOpening = com.example.limbuszhcn.selfupdate.AppForegroundOpening()
    @Volatile private var entryGeneration = 0
    @Volatile private var entryVisible = false
    private val containerRuntime: ContainerRuntime by lazy {
        AndroidContainerRuntimeFactory.create(applicationContext, filesDir.toPath().resolve("container-workspace"))
    }

    /**
     * 创建主界面并初始化容器运行时，同时迁移旧版本遗留的中转服务配置。
     *
     * @param savedInstanceState Android 保存的 Activity 状态；首次创建时为 `null`。
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if(savedInstanceState==null && intent.action==CommunityNotifications.OPEN)
            communityRequest=android.os.SystemClock.elapsedRealtimeNanos()
        homeAxis=savedInstanceState?.getInt("home_display_axis") ?: resources.configuration.orientation
        if(tablet)requestedOrientation=normalOrientation
        cruiseToolsOpened = savedInstanceState?.getBoolean("cruise_tools_opened",false) == true
        cruiseOpening = savedInstanceState?.getInt("cruise_opening") ?: 0
        if (openAutomation(intent)) return
        runCatching { DesktopIcons(this).repairEntry() }
        logEntry("create", restored = savedInstanceState != null)
        SystemStartupDiagnostics.checkpoint(this, SystemStartupDiagnostics.Phase.MAIN_ENTRY)
        val migration = com.example.limbuszhcn.migration.MigrationAccess
        if (migration.preferences(this).getBoolean("pending", false) ||
            !intent.getBooleanExtra("skip_legacy_migration", false) && migration.shouldOffer(this)) {
            startActivity(Intent(this, com.example.limbuszhcn.migration.MigrationActivity::class.java))
            finish()
            return
        }
        parkedDisplay=savedInstanceState?.getBundle(HomeDisplay.PARKED)
        val display=if(savedInstanceState==null)HomeDisplay.incoming(packageName,intent)
            else savedInstanceState.getBundle(HomeDisplay.SAVED)
        if(acceptHomeGame(display)) {
            showHome(savedInstanceState)
            return
        }
        if (isDesktopEntry(intent, savedInstanceState != null)) {
            pendingLauncherRoute = true
            return
        }
        showHome(savedInstanceState)
    }

    private fun showHome(savedInstanceState: Bundle?) {
        if (homeCreated) return
        homeCreated = true
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            splashScreen.setOnExitAnimationListener { it.remove() }
        }
        enableEdgeToEdge()
        // Compose lays the detail panel out against IME insets; never let the host pan its header offscreen.
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        if (android.os.Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        getSharedPreferences("limbus_zhcn", MODE_PRIVATE).edit()
            .remove(LEGACY_KEY_RELAY_BASE_URL).remove(LEGACY_KEY_TOKEN)
            .remove(LEGACY_KEY_TRANSLATION_CHANNEL).remove(KEY_GITHUB_RELEASE_URL).apply()
        val model = androidx.lifecycle.ViewModelProvider(this)[LauncherViewModel::class.java]
        // Saved Compose state already knows whether this request was handled or dismissed.
        if (savedInstanceState == null && intent?.action == com.example.limbuszhcn.update.GameStores.UPDATE_ACTION)
            model.requestGameUpdates()
        if (savedInstanceState == null && intent?.action == com.example.limbuszhcn.translation.AiTaskService.OPEN_TASK)
            model.requestAiTask(intent.getStringExtra(com.example.limbuszhcn.translation.AiTaskService.CANCEL_SESSION),
                intent.getStringExtra(com.example.limbuszhcn.translation.AiPausedTaskNotification.RESUME_TASK),
                intent.getStringExtra(com.example.limbuszhcn.translation.AiPausedTaskNotification.CANCEL_TASK))
        launchContainerGameFromDebugIntent(intent)
        setContent {
            val state = model.state
            val appUpdater = model.appUpdater
            val packagePicker = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenMultipleDocuments(), model::preparePackageUpdate)
            val privatePicker = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenMultipleDocuments(), model::prepareIndependent)
            val pendingPack = androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf<String?>(null) }
            val replacingPack = androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf<String?>(null) }
            val iconTarget = androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf<String?>(null) }
            val backgroundSettings = androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
            val exportSource = androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf<String?>(null) }
            val exportDestination = androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf<String?>(null) }
            val sourceExportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
                exportDestination.value = uri?.toString()
                if (uri == null) exportSource.value = null
            }
            val translationPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                pendingPack.value = uri?.toString()
            }
            val translationIconPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                val id = iconTarget.value; iconTarget.value = null
                if (id != null && uri != null) model.translationIcon(id, uri)
            }
            val resumed = rememberLifecycleAtLeast(lifecycle, androidx.lifecycle.Lifecycle.State.RESUMED)
            androidx.compose.runtime.LaunchedEffect(resumed.value, state.busy, cruiseLaunchRevision) {
                if(!resumed.value || state.busy)return@LaunchedEffect
                val incoming=intent
                val entry=withContext(Dispatchers.IO) {
                    CruiseLaunch.pending(this@MainActivity,incoming)
                }?:return@LaunchedEffect
                if(intent!==incoming)return@LaunchedEffect
                cruiseHomeRequest=entry.token
                // Dismiss sheets first. A pause, new intent or busy transition before
                // the next frame leaves the original request eligible for delivery.
                androidx.compose.runtime.withFrameNanos { }
                if(intent!==incoming||!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)||
                    model.state.busy)return@LaunchedEffect
                // The ticket can also launch with a reviewed cruise plan. Validate the
                // parked display before (never inside) the one-shot delivery transaction.
                val old=parkedDisplay
                val mode=com.example.limbuszhcn.container.GameWindowStore(filesDir.toPath())
                val embedded=getSharedPreferences("home_experience",MODE_PRIVATE).getBoolean("portrait",false)
                val ready=embedded && old!=null && HomeDisplay.canReopen(old)
                if(intent!==incoming || old!==parkedDisplay || model.state.busy ||
                    !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))return@LaunchedEffect
                CruiseLaunch.dispatch(this@MainActivity,entry) {
                    when {
                        embedded && homeGame?.returning==false -> true
                        ready && acceptHomeGame(old) -> true
                        else -> {
                            // An existing player may have consumed the last one-shot mode already.
                            // Renew it for Continue and Status too, before moving the game task.
                            forgetDisplay()
                            runCatching {
                                mode.prepareLaunch(embedded)
                                model.launch()
                                model.state.busy.also { accepted ->
                                    if(!accepted && embedded && mode.read()==3)mode.write(1)
                                }
                            }.onFailure(model::showError).getOrDefault(false)
                        }
                    }
                }
            }
            val visible = rememberLifecycleAtLeast(lifecycle, androidx.lifecycle.Lifecycle.State.STARTED)
            val unmeteredNetwork = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
            androidx.compose.runtime.DisposableEffect(appUpdater) {
                var observing = true
                val network = com.example.limbuszhcn.selfupdate.AutomaticUpdateNetwork(this@MainActivity) { allowed ->
                    runOnUiThread { if (observing) unmeteredNetwork.value = allowed }
                }
                onDispose { observing = false; network.close(); appUpdater.updateAutomaticContext(false) }
            }
            androidx.compose.runtime.LaunchedEffect(resumed.value, unmeteredNetwork.value, state.busy,
                state.ai.running, state.canResumeGame, state.container, state.gameInstallPending) {
                appUpdater.updateAutomaticContext(resumed.value && unmeteredNetwork.value && !state.busy &&
                    !state.ai.running && !state.canResumeGame && state.container != null && !state.gameInstallPending)
            }
            val askingNotification = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
            val taskNotificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { askingNotification.value = false }
            androidx.compose.runtime.LaunchedEffect(state.ai.running, resumed.value, askingNotification.value) {
                if (resumed.value && state.ai.running && !askingNotification.value &&
                    com.example.limbuszhcn.translation.AiTaskService.hasActiveTask()) {
                    val permission = android.Manifest.permission.POST_NOTIFICATIONS
                    val preferences = getSharedPreferences("ai-task-notification", MODE_PRIVATE)
                    if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(permission) != android.content.pm.PackageManager.PERMISSION_GRANTED &&
                        !preferences.getBoolean("asked", false)) {
                        preferences.edit().putBoolean("asked", true).apply()
                        askingNotification.value = true
                        taskNotificationPermission.launch(permission)
                    } else if (!com.example.limbuszhcn.translation.AiBackgroundAccess.allowed(this@MainActivity) &&
                        !preferences.getBoolean("backgroundAsked", false)) {
                        preferences.edit().putBoolean("backgroundAsked", true).apply()
                        com.example.limbuszhcn.translation.AiBackgroundAccess.open(this@MainActivity)
                    }
                }
            }
            androidx.compose.runtime.LaunchedEffect(resumed.value, appUpdater.openingGeneration) {
                if (resumed.value) model.refreshGitHubOnOpen(appUpdater.openingGeneration)
                if (resumed.value) while (true) {
                    appUpdater.checkForNotice()
                    kotlinx.coroutines.delay(appUpdater.nextNoticeDelay())
                }
            }
            // Returning from the picker also schedules a refresh. Wait for it instead of losing the export.
            androidx.compose.runtime.LaunchedEffect(exportDestination.value, resumed.value, state.busy) {
                val destination = exportDestination.value
                val id = exportSource.value
                if (resumed.value && !state.busy && destination != null && id != null) {
                    exportDestination.value = null; exportSource.value = null
                    model.exportTranslation(id, android.net.Uri.parse(destination))
                }
            }
            androidx.compose.runtime.LaunchedEffect(state.gameInstallConfirmation, resumed.value) {
                if (resumed.value) state.gameInstallConfirmation?.let { confirmation ->
                    model.installConfirmationOpened()
                    runCatching { startActivity(confirmation) }.onFailure(model::showError)
                }
            }
            androidx.compose.runtime.LaunchedEffect(appUpdater.installRequest, resumed.value) {
                if (resumed.value) appUpdater.installRequest?.let { file ->
                    appUpdater.installationOpened()
                    runCatching {
                        startActivity(appUpdater.installerIntent(file))
                    }.onFailure { appUpdater.installationError() }
                }
            }
            val exportPicker = rememberLauncherForActivityResult(
                ActivityResultContracts.CreateDocument("application/zip"), model::saveDiagnostics
            )
            androidx.compose.runtime.LaunchedEffect(state.exportRequest, resumed.value) {
                if (resumed.value) state.exportRequest?.let { archive ->
                    model.exportPickerOpened()
                    runCatching { exportPicker.launch(archive.name) }.onFailure(model::exportPickerFailed)
                }
            }
            LimbusZhCNTheme(firstVisits=true) {
              val pendingRail=androidx.compose.runtime.remember {com.example.limbuszhcn.automation.PendingCruise()}
              androidx.compose.runtime.CompositionLocalProvider(com.example.limbuszhcn.automation.LocalPendingCruise provides pendingRail) {
                if (backgroundSettings.value) BackgroundSettingsDialog { backgroundSettings.value = false }
                pendingPack.value?.let { selectedUri ->
                    BybusDialog(guide="local-source", onDismissRequest = { pendingPack.value = null },
                        title = { androidx.compose.material3.Text("导入并使用汉化包？") },
                        text = { androidx.compose.material3.Text("将关闭游戏并校验所选文本包。账号和游戏资源会保留。") },
                        confirmButton = { androidx.compose.material3.TextButton(onClick = {
                            pendingPack.value = null
                            model.importTranslation(android.net.Uri.parse(selectedUri), replacingPack.value)
                            replacingPack.value = null
                        }, enabled = !state.busy) { androidx.compose.material3.Text("导入") } },
                        dismissButton = { androidx.compose.material3.TextButton(onClick = { pendingPack.value = null }) { androidx.compose.material3.Text("取消") } })
                }
                LauncherScreen(
                    homeGame = homeGame,
                    dismissSheetsRequest = cruiseHomeRequest,
                    communityRequest = communityRequest,
                    state = state,
                    projectState = model.projectState,
                    appUpdateState = appUpdater.state,
                    visible = visible.value,
                    onCheckAppUpdate = { appUpdater.check(force = true) },
                    onDownloadAppUpdate = appUpdater::download,
                    onCancelAppUpdate = appUpdater::cancel,
                    onAutomaticAppUpdates = appUpdater::setAutomaticUpdates,
                    onInstallAppUpdate = {
                        if (!packageManager.canRequestPackageInstalls()) {
                            appUpdater.installationPermissionNeeded()
                            runCatching { startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                android.net.Uri.parse("package:$packageName"))) }.onFailure { appUpdater.installationError() }
                        } else appUpdater.install()
                    },
                    onOpenAppRelease = {
                        runCatching { openProjectPage(com.example.limbuszhcn.selfupdate.AppReleases.PAGE) }
                            .onFailure { appUpdater.releasePageError() }
                    },
                    onLaunch = model::launch,
                    onAcknowledgeProblem=model::acknowledgeProblem,
                    onTicketReturn = ::returnToPreview,
                    onDismissRootImport = model::dismissRootImportOffer,
                    onContinueRootLaunch = model::continueRootLaunch,
                    onRefresh = model::refresh,
                    onUpdate = model::updateTranslation,
                    onCheckGameUpdate = model::checkGameUpdate,
                    onSelectGameSource = model::selectGameSource,
                    onOpenGamePage = { url -> runCatching { com.example.limbuszhcn.update.GameStores.openPage(this, url) }.onFailure(model::showError) },
                    onOpenInstallSource = { runCatching { com.example.limbuszhcn.update.GameStores.openSource(this, state.installSource) }.onFailure(model::showError) },
                    onImportGame = { packagePicker.launch(arrayOf("*/*")) },
                    onImportPrivate = { privatePicker.launch(arrayOf("*/*")) },
                    onChangeGameMode = model::switchGameSource,
                    onSwitchAccount=model::switchAccount,onRemoveIndependent=model::deleteIndependent,
                    onCheckIndependent = model::checkIndependentGame,
                    onDownloadIndependent = model::downloadIndependentGame,
                    onCancelIndependent = model::cancelIndependentDownload,
                    onInstallGame = {
                        if (state.gameInstallReview?.independent != true && !packageManager.canRequestPackageInstalls()) {
                            runCatching { startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                android.net.Uri.parse("package:$packageName"))) }.onFailure(model::showError)
                        } else model.installPackageUpdate()
                    },
                    onCancelGameInstall = model::cancelPackageUpdate,
                    onDismissAiCancellation = model::dismissAiCancellation,
                    onConfirmAiCancellation = model::confirmAiCancellation,
                    onRepair = model::repair,
                    onClearGameResources = model::clearGameResources,
                    onMigration = { runCatching {
                        startActivity(Intent(this, com.example.limbuszhcn.migration.MigrationActivity::class.java))
                    }.onFailure(model::showError) },
                    onExport = model::exportDiagnostics,
                    onGoogleSettings = model::openGoogleSettings,
                    onCheckGooglePayment = model::checkGooglePayment,
                    onEnableGooglePayment = model::enableGooglePayment,
                    onRefreshProject = { model.refreshProject(force = true) },
                    onSelectProjectSource = model::selectProjectSource,
                    homeProjectSourceId = model.homeProjectSourceId,
                    onHomeProjectSource = model::selectHomeProjectSource,
                    onOpenLink = { url ->
                        if (communityWebLink(url) || url in setOf(NetworkPartner.URL, PortalHttp.SITE, PortalHttp.SITE+"/privacy",
                                com.example.limbuszhcn.tracking.ZeroProject.URL,
                                com.example.limbuszhcn.tracking.ZeroProject.SNAPSHOT_URL,
                                com.example.limbuszhcn.tracking.ZeroGitHub.RELEASES)) {
                            runCatching { openProjectPage(url) }
                                .onFailure {
                                    android.widget.Toast.makeText(this, "暂时无法打开浏览器", android.widget.Toast.LENGTH_SHORT).show()
                                }
                        }
                    },
                    onSettings = { backgroundSettings.value = true },
                    translationActions = TranslationActions(
                        inspectImport = model::inspectImportedTranslation, chooseImportFill = model::chooseImportFill,
                        saveUpdateLink = model::saveSourceUpdateLink, restoreImported = model::restoreImportedTranslation,
                        select = model::selectTranslation,
                        import = { id -> replacingPack.value = id
                            runCatching { translationPicker.launch(arrayOf("*/*")) }.onFailure(model::showError) },
                        icon = { id -> iconTarget.value = id
                            runCatching { translationIconPicker.launch(arrayOf("image/*")) }.onFailure(model::showError) },
                        resetIcon = { model.translationIcon(it, null) }, rename = model::renameTranslation,
                        remove = model::removeTranslation,
                        export = { source -> exportSource.value = source.id
                            runCatching { sourceExportPicker.launch(com.example.limbuszhcn.translation.TranslationBackup.fileName(source)) }
                                .onFailure { exportSource.value = null; model.showError(it) } },
                        saveAi = model::saveAi, generateAi = model::generateAi,
                        saveKey = model::saveAiKey, selectKey = model::selectAiKey,
                        cancelAi = model::cancelAi, pauseAi = model::pauseAi, resumeAi = model::resumeAi, clearKey = model::clearAiKey,
                        loadModels = model::loadAiModels, clearModels = model::clearAiModels,
                        inspectCoverage = model::inspectCoverage, coverageEntries = model::coverageEntries, undoAi = model::undoAi,
                        coverageCount = model::coverageCount, generateCoverage = model::generateCoverage,
                        removeAi = model::removeAiTranslation, chooseAiUpdate = model::chooseAiUpdate,
                        savePrompt = model::saveAiPrompt, renameKey = model::renameAiKey, reorderKeys = model::reorderAiKeys,
                        inspectAiEntries = model::inspectAiEntries, aiEntries = model::aiEntries, downloadAiOriginals = model::downloadAiOriginals,
                        generateEntries = model::generateAiEntries, deleteEntries = model::deleteAiEntries, loadPrice = model::loadAiPrice, savePrice = model::saveAiPrice, inspectBaseUpdate = model::inspectAiBaseUpdate, applyBaseUpdate = model::applyAiBaseUpdate, baseChanges = model::aiBaseChanges)
                )
                CruisePrompts(pendingRail,resumed.value && !state.busy && !pendingLauncherRoute,
                    intent?.takeIf { it.action == CruiseLaunch.ACTION }?.getStringExtra(CruiseLaunch.TASK))
                homeGame?.Shade()
              }
            }
        }
        recordFirstHomeFrame(model)
    }

    // A change to the automatic reminder gate must not rebuild the whole home
    // composition just as the ticket completes its transition.
    @androidx.compose.runtime.Composable
    private fun CruisePrompts(pendingRail:com.example.limbuszhcn.automation.PendingCruise,
                              available:Boolean,launching:String?) {
        val cruiseEnabled = homeGame==null && BuildConfig.CRUISE_AVAILABLE && com.example.limbuszhcn.automation.rememberCruiseEnabled()
        val canRemind=cruiseEnabled && available && pendingRail.ticketReady
        val teamChangeVisible = cruiseEnabled && com.example.limbuszhcn.automation.CruiseTeamChangeReminder(
            canRemind,cruiseOpening)
        val autoOpening=cruiseEnabled && com.example.limbuszhcn.automation.CruiseHomeReminder(
            cruiseTask, cruiseOpening,
            launching,
            canRemind && !teamChangeVisible,cruiseGameRunning)
        // Above the pager, player and detail sheets. The game pane clips its
        // own pages so an application-wide rail must never live inside it.
        // The split deck exposes the pending review and resume
        // controls itself. A second rail would cover its right pane.
        if(homeGame?.split!=true)com.example.limbuszhcn.automation.CruiseShelfHost(
            gameAttached=homeGame!=null,reservingDrawer=autoOpening)
    }

    private fun recordFirstHomeFrame(model: LauncherViewModel) {
        window.decorView.doOnPreDraw { view ->
            if (android.os.Build.VERSION.SDK_INT >= 29 && view.isHardwareAccelerated) {
                view.viewTreeObserver.registerFrameCommitCallback {
                    if (!isDestroyed && !isFinishing) {
                        PersistentDiagnosticLog.info(TAG, "MainActivity home_frame=committed")
                        SystemStartupDiagnostics.checkpoint(this, SystemStartupDiagnostics.Phase.HOME_FRAME)
                        model.appUpdater.homeFrameCommitted()
                    }
                }
            } else {
                // A pre-draw callback is not proof of a committed frame on older renderers.
                PersistentDiagnosticLog.info(TAG, "MainActivity home_frame=pre_draw_only")
                view.post { if(!isDestroyed && !isFinishing)
                    SystemStartupDiagnostics.checkpoint(this,SystemStartupDiagnostics.Phase.HOME_FRAME) }
            }
        }
    }

    private fun openProjectPage(url: String) {
        val page = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
        val resolved = packageManager.resolveActivity(page, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
        val target = resolved?.activityInfo
        if (resolved != null && resolved.match > 0 && target != null && target.exported && target.packageName != packageName) {
            page.component = android.content.ComponentName(target.packageName, target.name)
            if (runCatching { startActivity(page) }.isSuccess) return
        }
        startActivity(Intent.createChooser(Intent(page).setComponent(null), "打开项目页面"))
    }

    override fun onStart() {
        super.onStart()
        if(homeStopped.isCompleted)homeStopped=kotlinx.coroutines.CompletableDeferred()
        SplitArrival.register(this)
        homeGame?.show()
    }

    override fun onStop() {
        homeGame?.hide()
        if (com.example.limbuszhcn.translation.AiTaskService.hasActiveTask())
            PersistentDiagnosticLog.info(TAG, "MainActivity background with active translation configuration=$isChangingConfigurations")
        foregroundOpening.stopped(isChangingConfigurations)
        super.onStop()
        homeStopped.complete(Unit)
    }

    override fun startActivity(intent: Intent, options: Bundle?) {
        if (intent.component?.className == "com.example.limbuszhcn.automation.AutomationActivity") cruiseToolsOpened = true
        super.startActivity(intent, options)
        foregroundOpening.launchedActivity()
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        if (intent.component?.className == "com.example.limbuszhcn.automation.AutomationActivity") cruiseToolsOpened = true
        super.startActivityForResult(intent, requestCode, options)
        foregroundOpening.launchedActivity()
    }

    /** Returning from the guest refreshes its last launch receipt. */
    override fun onResume() {
        super.onResume()
        if(cruiseEnabledOnDevice())lifecycleScope.launch(Dispatchers.IO) {
            runCatching{com.example.limbuszhcn.automation.RetiredCruiseData.clear(filesDir)}
            runCatching{com.example.limbuszhcn.automation.CruiseInventory.syncLocal(this@MainActivity)}
        }
        // Also clear an outgoing flow that only paused us (for example a translucent picker).
        val opened = foregroundOpening.started()
        if (opened) cruiseOpening++
        if (opened && homeCreated)
            androidx.lifecycle.ViewModelProvider(this)[LauncherViewModel::class.java].appUpdater.onAppOpened()
        entryVisible = true
        logEntry("resume")
        if (isFinishing) return
        if (com.example.limbuszhcn.migration.MigrationAccess.preferences(this).getBoolean("pending", false)) {
            startActivity(Intent(this, com.example.limbuszhcn.migration.MigrationActivity::class.java))
            finish()
            return
        }
        if (homeCreated && !pendingLauncherRoute) refreshHomeAfterResume()
    }

    private fun refreshHomeAfterResume() {
        recoverCruiseOnHome()
        androidx.lifecycle.ViewModelProvider(this)[LauncherViewModel::class.java].apply {
            appUpdater.resumeInstallation()
            resumeRefresh()
        }
    }

    private fun cruiseEnabledOnDevice() = BuildConfig.CRUISE_AVAILABLE &&
        com.example.limbuszhcn.automation.CruiseSettings(this).enabled

    private fun recoverCruiseOnHome() {
        if (homeGame!=null || !entryVisible || isFinishing || !cruiseEnabledOnDevice()) return
        cruiseRecovery?.cancel()
        cruiseRecovery = lifecycleScope.launch {
            cruiseTask = com.example.limbuszhcn.automation.CruiseForeground.restore(this@MainActivity)
            if(cruiseTask!=null||cruiseToolsOpened)cruiseHomeRequest="foreground-$cruiseOpening-${android.os.SystemClock.elapsedRealtime()}"
            cruiseToolsOpened=false
            // Keep an open reminder current when the notification ends a task. This only reads
            // the small task file; it never scans teams, resources or the game snapshot.
            while (cruiseTask != null) {
                val revision=com.example.limbuszhcn.automation.CruiseUiSignal.revision
                cruiseGameRunning=withContext(Dispatchers.IO){containerRuntime.hasRunningGame()}
                com.example.limbuszhcn.automation.CruiseUiSignal.awaitChange(revision,1400L)
                val latest = com.example.limbuszhcn.automation.CruiseForeground.read(this@MainActivity)
                if (latest?.toString() != cruiseTask?.toString()) cruiseTask = latest
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        // An expanding player has handed the screen to the original game.
        // Do not resurrect that endpoint from the home task's saved state.
        homeGame?.takeUnless{it.returning && expandingGame && !isChangingConfigurations}
            ?.let { outState.putBundle(HomeDisplay.SAVED,it.save()) }
        parkedDisplay?.let { outState.putBundle(HomeDisplay.PARKED,it) }
        outState.putInt("home_display_axis",homeAxis)
        outState.putInt("cruise_opening", cruiseOpening)
        outState.putBoolean("cruise_tools_opened",cruiseToolsOpened)
        super.onSaveInstanceState(outState)
    }

    override fun onPostResume() {
        super.onPostResume()
        routeDesktopEntry()
    }

    override fun onPause() {
        // The desktop can pause us after a move to PiP, before the requested
        // home orientation has taken effect. Only an ordinary home window
        // defines the return direction, never an outgoing player.
        if(homeGame==null && !isChangingConfigurations && !expandingGame && !isInMultiWindowMode &&
            requestedOrientation==normalOrientation)
            homeAxis=resources.configuration.orientation
        entryVisible = false
        cruiseRecovery?.cancel()
        cruiseTask = null // Re-read before showing a reminder; notification actions may end it while away.
        cruiseGameRunning = null
        super.onPause()
    }

    private fun isDesktopEntry(value: Intent?, restored: Boolean = false) = shouldResumeLauncherEntry(
        value?.action, value?.hasCategory(Intent.CATEGORY_LAUNCHER) == true,
        (value?.flags ?: 0) and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0, restored)

    private fun routeDesktopEntry() {
        if (!pendingLauncherRoute || entryRoute?.isActive == true || !entryVisible) return
        pendingLauncherRoute = false
        val generation = entryGeneration
        // Do not hold the first home frame behind a potentially stalled task file
        // read. Session routing has its own deadline, but it used to start only
        // after that unbounded read finished. Fence late resume attempts as well.
        if (!homeCreated) lifecycleScope.launch {
            kotlinx.coroutines.delay(2500)
            if (!shouldRecoverDesktopHome(generation, entryGeneration, homeCreated,
                    isFinishing || isDestroyed,entryRoute?.isActive == true)) return@launch
            entryGeneration++
            entryRoute?.cancel()
            entryRoute = null
            PersistentDiagnosticLog.warn(TAG,"Launcher route timed out before the first home frame")
            if (entryVisible) {
                showHome(null)
                refreshHomeAfterResume()
            } else pendingLauncherRoute = true
        }
        entryRoute = lifecycleScope.launch {
            // Recover the task notification even when a desktop entry returns directly to
            // an already-running game instead of creating the launcher home.
            if (cruiseEnabledOnDevice()) {
                try {
                    com.example.limbuszhcn.automation.CruiseForeground.restore(this@MainActivity)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    PersistentDiagnosticLog.warn(TAG,"Could not restore the previous cruise notification",error)
                }
            }
            val started = android.os.SystemClock.elapsedRealtime()
            PersistentDiagnosticLog.info(TAG, "Launcher session lookup started generation=$generation")
            val portrait=!tablet && !isInMultiWindowMode && homeGame==null && parkedDisplay==null &&
                getSharedPreferences("home_experience",MODE_PRIVATE).getBoolean("portrait",false)
            val result = DesktopSessionQuery.shared.run { mayResume ->
                fun current()=mayResume() && entryGeneration==generation
                val moved=resumeDesktopSession(this@MainActivity, containerRuntime) { current() && entryVisible }
                // Android may already have stopped this launcher after the move.
                // Restore the ticket choice without depending on the cruise overlay.
                runCatching {
                    com.example.limbuszhcn.container.GameWindowStore(filesDir.toPath())
                        .restoreDesktopPortrait(moved,portrait,::current)
                }.onFailure { PersistentDiagnosticLog.warn(TAG,"Could not restore portrait on desktop return",it) }
                moved
            }
            PersistentDiagnosticLog.info(TAG, "Launcher session lookup finished elapsedMs=${android.os.SystemClock.elapsedRealtime() - started} resumed=${result.getOrDefault(false)}")
            if (isFinishing || isDestroyed || entryGeneration != generation) return@launch
            if (result.getOrDefault(false)) {
                PersistentDiagnosticLog.info(TAG, "Launcher entry restored existing guest task before home")
                finish()
            } else if (entryVisible) {
                showHome(null)
                result.exceptionOrNull()?.let { error ->
                    PersistentDiagnosticLog.warn(TAG, "Launcher session routing unavailable", error)
                }
                refreshHomeAfterResume()
            } else {
                pendingLauncherRoute = true
            }
        }
    }

    /** 处理复用现有 Activity 时收到的受限调试 Intent。 */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if(intent.action==CommunityNotifications.OPEN) {
            entryGeneration++
            entryRoute?.cancel()
            pendingLauncherRoute=false
            setIntent(intent)
            showHome(null)
            communityRequest=android.os.SystemClock.elapsedRealtimeNanos()
            return
        }
        if (openAutomation(intent)) return
        entryGeneration++
        entryRoute?.cancel()
        entryRoute = null
        pendingLauncherRoute = false
        setIntent(intent)
        cruiseTask = null
        cruiseLaunchRevision++
        logEntry("new_intent")
        if(acceptHomeGame(HomeDisplay.incoming(packageName,intent))) {
            showHome(null)
            return
        }
        if(homeGame!=null && isDesktopEntry(intent))return
        if (intent.action == io.github.gravere.bybus.migration.core.MigrationArchive.IMPORT_ACTION &&
            com.example.limbuszhcn.migration.MigrationAccess.shouldOffer(this)) {
            startActivity(Intent(this, com.example.limbuszhcn.migration.MigrationActivity::class.java))
            finish()
            return
        }
        if (isDesktopEntry(intent)) {
            if (homeCreated) androidx.lifecycle.ViewModelProvider(this)[LauncherViewModel::class.java]
                .appUpdater.onAppOpened()
            pendingLauncherRoute = true
            routeDesktopEntry()
            return
        }
        showHome(null)
        launchContainerGameFromDebugIntent(intent)
        if (intent.action == com.example.limbuszhcn.update.GameStores.UPDATE_ACTION)
            androidx.lifecycle.ViewModelProvider(this)[LauncherViewModel::class.java].requestGameUpdates()
        if (intent.action == com.example.limbuszhcn.translation.AiTaskService.OPEN_TASK)
            androidx.lifecycle.ViewModelProvider(this)[LauncherViewModel::class.java].requestAiTask(
                intent.getStringExtra(com.example.limbuszhcn.translation.AiTaskService.CANCEL_SESSION),
                intent.getStringExtra(com.example.limbuszhcn.translation.AiPausedTaskNotification.RESUME_TASK),
                intent.getStringExtra(com.example.limbuszhcn.translation.AiPausedTaskNotification.CANCEL_TASK))
        if (entryVisible) recoverCruiseOnHome()
    }

    /**
     * 销毁主界面并记录任务状态，便于定位宿主与虚拟游戏之间的生命周期切换。
     */
    override fun onDestroy() {
        SplitArrival.forget(this)
        homeGame?.dispose(!isChangingConfigurations)
        if(!isChangingConfigurations)forgetDisplay()
        logEntry("destroy")
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) logEntry("focus") else homeGame?.lostFocus()
    }

    private fun logEntry(stage: String, restored: Boolean = false) {
        PersistentDiagnosticLog.info(TAG, "MainActivity entry=$stage taskId=$taskId root=$isTaskRoot " +
            "restored=$restored finishing=$isFinishing changingConfigurations=$isChangingConfigurations " +
            "launcher=${intent?.action == Intent.ACTION_MAIN && intent?.hasCategory(Intent.CATEGORY_LAUNCHER) == true} " +
            "flags=0x${Integer.toHexString(intent?.flags ?: 0)}")
    }

    companion object {
        private const val EXTRA_LAUNCH_CONTAINER_GAME = "launch_container_game"
        private const val EXTRA_SYNC_INSTALLED_GAME = "sync_installed_game"
        private const val EXTRA_EXPORT_LOCALIZE_SNAPSHOT = "export_localize_snapshot"
        private const val EXTRA_REFRESH_TRANSLATION_REDIRECTS = "refresh_translation_redirects"
        private const val EXTRA_ENABLE_TRANSLATION_REDIRECTS = "enable_translation_redirects"
        private const val EXTRA_MICROG_APK_PATHS = "microg_apk_paths"
        private const val EXTRA_MICROG_APK_URLS = "microg_apk_urls"
        private const val KEY_GITHUB_RELEASE_URL = "github_release_url"
        private const val LEGACY_KEY_RELAY_BASE_URL = "relay_base_url"
        private const val LEGACY_KEY_TOKEN = "token"
        private const val LEGACY_KEY_TRANSLATION_CHANNEL = "translation_channel"
        private const val TAG = "LimbusZhCN"
    }

    private fun openAutomation(request: Intent?): Boolean {
        if (!BuildConfig.CRUISE_AVAILABLE || request?.action != com.example.limbuszhcn.automation.AutomationActivity.ACTION) return false
        startActivity(Intent(this, com.example.limbuszhcn.automation.AutomationActivity::class.java).apply {
            if (BuildConfig.BUILD_TYPE == "debug") {
                putExtra("observe_minutes", request.getIntExtra("observe_minutes", 0).coerceIn(0, 15))
                putExtra("export_observation", request.getBooleanExtra("export_observation", false))
            }
        })
        finish()
        return true
    }

    private fun launchContainerGameFromDebugIntent(intent: Intent?) {
        if (BuildConfig.BUILD_TYPE != "debug" || intent == null || !intent.hasDebugContainerAction()) {
            return
        }
        Thread {
            runCatching {
                com.example.limbuszhcn.storage.OperationLock.run(filesDir.toPath()) {
                if (intent.getBooleanExtra(EXTRA_SYNC_INSTALLED_GAME, false) || intent.getBooleanExtra(EXTRA_REFRESH_TRANSLATION_REDIRECTS, false)) containerRuntime.stopGame()
                configureMicrogFromDebugIntent(intent)
                if (intent.getBooleanExtra(EXTRA_SYNC_INSTALLED_GAME, false)) {
                    Log.i(TAG, "Debug intent syncing installed game before launch")
                    val installed = AndroidInstalledGameImporter(
                        packageManager = packageManager,
                        importDirectory = File(filesDir, "container-imports")
                    ).copyInstalledGame()
                    val result = containerRuntime.importGame(
                        GameImportRequest(
                            splitApkPaths = installed.splitApkPaths,
                            versionCode = installed.versionCode,
                            source = "installed"
                        )
                    )
                    Log.i(TAG, "Debug intent synced installed game version=${installed.versionCode} splits=${result.importedSplits}")
                }
                if (intent.getBooleanExtra(EXTRA_EXPORT_LOCALIZE_SNAPSHOT, false)) {
                    val storage = containerRuntime.storage()
                    require(storage is com.example.limbuszhcn.container.ContainerWorkspaceStorage) {
                        "Localize snapshot export requires container workspace storage"
                    }
                    val result = LocalizeSnapshotExporter(applicationContext, storage).exportSnapshot()
                    Log.i(
                        TAG,
                        "Debug intent exported Localize snapshot zip=${result.zipFile.absolutePath} " +
                            "summary=${result.summaryFile.absolutePath} json=${result.jsonFileCount} bytes=${result.totalBytes}"
                    )
                }
                if (intent.getBooleanExtra(EXTRA_REFRESH_TRANSLATION_REDIRECTS, false)) {
                    val summary = ContainerPatchInstaller(
                        cacheRoot = filesDir.toPath().resolve("translation-cache"),
                        storage = containerRuntime.storage(),
                        installedApkPaths = {
                            com.example.limbuszhcn.container.IndependentGame(applicationContext).activePaths()
                        }
                    ).refreshActiveRedirects()
                    Log.i(TAG, "Debug intent refreshed translation redirects version=${summary.version} files=${summary.writtenFiles}")
                }
                if (intent.getBooleanExtra(EXTRA_LAUNCH_CONTAINER_GAME, false)) {
                    Log.i(TAG, "Debug intent launching container game")
                    containerRuntime.launchGame()
                }
                if (intent.getBooleanExtra(EXTRA_ENABLE_TRANSLATION_REDIRECTS, false)) {
                    require(!intent.getBooleanExtra(EXTRA_LAUNCH_CONTAINER_GAME, false)) {
                        "Enable translation redirects only after the running game finishes resource validation"
                    }
                    val pid = TranslationRedirectGate(applicationContext).openForRunningGame()
                    Log.i(TAG, "Debug intent enabled translation redirects for pid=$pid")
                }
                }
            }.onSuccess {
                recordDebugIntentResult("SUCCESS")
            }.onFailure { error ->
                recordDebugIntentResult("FAILURE", error)
                Log.e(TAG, "Debug intent launch failed", error)
            }
        }.start()
    }

    private fun recordDebugIntentResult(status: String, error: Throwable? = null) {
        runCatching {
            // ColorOS 可能在高日志量时丢弃应用日志。额外写入一个仅调试包可读取的结果文件，
            // 让 ADB/Android Studio 即使遇到日志流控也能取得完整故障链。
            File(filesDir, "debug-intent-result.txt").writeText(
                buildString {
                    appendLine("status=$status")
                    appendLine("time=${System.currentTimeMillis()}")
                    if (error != null) {
                        appendLine("type=${error.javaClass.name}")
                        appendLine("message=${error.message.orEmpty()}")
                        append(error.stackTraceToString())
                    }
                }
            )
        }.onFailure { writeError ->
            Log.e(TAG, "Unable to persist debug intent result", writeError)
        }
    }

    private fun configureMicrogFromDebugIntent(intent: Intent) {
        val rawUrls = intent.getStringExtra(EXTRA_MICROG_APK_URLS)
        if (rawUrls != null) {
            val urls = rawUrls.split('|').map(String::trim).filter(String::isNotEmpty)
            MicrogContainerConfig(applicationContext).configureFromUrls(urls)
            Log.i(TAG, "Downloaded container microG apkCount=${urls.size}")
            return
        }
        val rawPaths = intent.getStringExtra(EXTRA_MICROG_APK_PATHS) ?: return
        val sourceApks = rawPaths
            .split(File.pathSeparatorChar)
            .map(String::trim)
            .filter(String::isNotEmpty)
            .map(::File)
        MicrogContainerConfig(applicationContext).configure(sourceApks)
        Log.i(TAG, "Configured container microG apkCount=${sourceApks.size}")
    }
}

private fun Intent.hasDebugContainerAction(): Boolean =
    getBooleanExtra("launch_container_game", false) ||
        getBooleanExtra("sync_installed_game", false) ||
        getBooleanExtra("export_localize_snapshot", false) ||
        getBooleanExtra("refresh_translation_redirects", false) ||
        getBooleanExtra("enable_translation_redirects", false)

private fun Intent?.describeForLog(): String =
    if (this == null) {
        "null"
    } else {
        "action=$action component=$component package=$`package` flags=0x${flags.toString(16)} data=$data type=$type categories=$categories extras=${extras?.keySet()}"
    }

private fun shortStack(): String =
    Throwable().stackTrace
        .drop(1)
        .take(6)
        .joinToString(" <- ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }

internal fun Throwable.userMessage(): String {
    if (this is com.example.limbuszhcn.translation.AiTranslationException) return message.orEmpty()
    val chain = generateSequence(this) { it.cause }.toList()
    return chain.joinToString(separator = "\n") { error ->
        val message = error.message?.takeIf { it.isNotBlank() }
        if (message == null) error.javaClass.simpleName else "${error.javaClass.simpleName}: $message"
    }.take(900)
}

internal fun ContainerStatus.withInstalledVersion(installedVersionCode: Long?): ContainerStatus {
    if (!available) return this
    if (installedVersionCode == null) {
        return copy(message = "当前系统空间未找到可用的原版。请在「游戏更新」创建独立副本，或确认原版已在同一空间安装。")
    }
    if (!gameImported || importedVersionCode == null) {
        return copy(message = "已检测到边狱巴士 v$installedVersionCode；点击启动后自动导入")
    }
    if (installedVersionCode == importedVersionCode) {
        return copy(message = "$message,已匹配当前安装版本")
    }
    return copy(
        message = "系统已安装版本 v$installedVersionCode,容器内版本 v$importedVersionCode,启动时同步并保留资源"
    )
}
