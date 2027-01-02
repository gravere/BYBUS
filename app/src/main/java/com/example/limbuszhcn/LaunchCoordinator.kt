package com.example.limbuszhcn

import com.example.limbuszhcn.update.GameOffer
import com.example.limbuszhcn.update.SplitGameSource

import android.app.Application
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.limbuszhcn.container.AndroidContainerRuntimeFactory
import com.example.limbuszhcn.container.AndroidInstalledGameImporter
import com.example.limbuszhcn.container.DesktopAvailability
import com.example.limbuszhcn.container.ContainerPatchInstaller
import com.example.limbuszhcn.container.ContainerStatus
import com.example.limbuszhcn.container.GameImportRequest
import com.example.limbuszhcn.gamefs.PatchInstallSummary
import java.io.File
import java.util.concurrent.Executors
import com.example.limbuszhcn.update.sha256
import com.example.limbuszhcn.update.GameUpdateSource
import com.example.limbuszhcn.update.GameUpdateCatalog
import com.example.limbuszhcn.update.GameStores
import com.example.limbuszhcn.update.GameInstallSource
import com.example.limbuszhcn.update.GamePackageInstaller
import com.example.limbuszhcn.update.GameChannelCheck
import com.example.limbuszhcn.update.IndependentTarget
import com.example.limbuszhcn.update.IndependentChannel
import com.example.limbuszhcn.update.GameInstallReview
import com.example.limbuszhcn.update.PreparedGameUpdate
import android.content.Intent
import android.content.pm.PackageInstaller
import com.example.limbuszhcn.translation.*

internal data class LauncherUiState(
    val sources: SourceState = SourceState(),
    val ai: AiUiState = AiUiState(),
    val coverage: CoverageState = CoverageState(),
    val importReview: ImportCoverageReview? = null,
    val aiUpstreamOffer: AiUpstreamOffer? = null,
    val aiPreparingLaunch: Boolean = false,
    val rootImportOffer: Boolean = false,
    val container: ContainerStatus? = null,
    val installedVersion: Long? = null,
    val installedVersionName: String? = null,
    val desktopVersion: Long? = null,
    val desktopName: String? = null,
    val desktopAvailability: DesktopAvailability = DesktopAvailability.Missing,
    val independent: Boolean = false,
    val accounts: com.example.limbuszhcn.container.GameProfiles? = null,
    val canResumeGame: Boolean = false,
    val nativeCompatibilityIssue: String? = null,
    val gameUpdate: GameUpdateCatalog = GameUpdateCatalog(),
    val installSource: GameInstallSource = GameInstallSource(),
    val preferredGameSource: GameUpdateSource? = null,
    val updatesRequest: Long = 0,
    val gameRequestedCheck: Long = 0,
    val aiTaskRequest: Long = 0,
    val aiCancelPrompt: AiCancelPrompt? = null,
    val gameInstallReview: GameInstallReview? = null,
    val onlineGame: GameChannelCheck? = null,
    val alternateGame: com.example.limbuszhcn.update.IndependentArchive? = null,
    val onlineIssue: String? = null,
    val onlineDownloading: Boolean = false,
    val gameInstallPending: Boolean = false,
    val gameInstallConfirmation: Intent? = null,
    val translation: PatchInstallSummary? = null,
    val resourcePreparation: PatchInstallSummary? = null,
    val resourcePreparationRequest: Long = 0,
    val googlePayment: com.example.limbuszhcn.container.GooglePaymentState? = null,
    val googlePaymentIssue: String? = null,
    val compatibility: DeviceCompatibilityReport? = null,
    val runtimeStatus: com.example.limbuszhcn.container.RuntimeLaunchStatus = com.example.limbuszhcn.container.RuntimeLaunchStatus(),
    val repair: RepairState = RepairState(),
    val clearing: DataClearState = DataClearState(),
    val busy: Boolean = false,
    val taskPage: String? = null,
    val stage: String = "正在读取状态",
    val launchStep: Int = -1,
    val workProgress: WorkProgress = WorkProgress(),
    val message: String = "正在检测手机上的边狱巴士",
    val failed: Boolean = false,
    val exportRequest: File? = null,
    val launchProblem:LaunchProblem?=null,
    val networkFailure:Boolean=false
) {
    val desktopArchived get() = desktopAvailability==DesktopAvailability.Archived
    val desktopDisabled get() = desktopAvailability==DesktopAvailability.Disabled
    val desktopCopyOnly get() = desktopAvailability==DesktopAvailability.CopyOnly
    val desktopUnavailable get() = desktopAvailability==DesktopAvailability.Unavailable
    val canInspectCoverage: Boolean get() = !busy && !coverage.loading && coverage.language != null && container?.gameImported == true
    val canEditAiTranslations: Boolean get() = !busy && !ai.hasPendingTask && !gameInstallPending && gameInstallReview == null
    val translationLabel: String? get() = translation?.let {
        if (sources.selected.isOfficial) it.version else sources.selected.name
    }
}

/** Application-owned operations survive Activity replacement; one shared state and file lock. */
internal class LaunchCoordinator private constructor(application: Application) {
    var state by mutableStateOf(LauncherUiState())
        private set
    private val app = application

    fun acknowledgeProblem(problem:LaunchProblem) {
        if(state.launchProblem?.id!=problem.id)return
        HostLaunchHistory.acknowledge(app,problem)
        state=state.copy(launchProblem=null)
    }

    val github = com.example.limbuszhcn.tracking.GitHubProjectRepository(
        app.filesDir.toPath().resolve("project-tracker/github.json"))
    private val gameCompatibility = com.example.limbuszhcn.container.GameLaunchCompatibility(app)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "limbus-launcher") }
    private val versionWorker = Executors.newFixedThreadPool(2) { task -> Thread(task, "limbus-game-version") }
    private val releaseCheck = com.example.limbuszhcn.tracking.LaunchReleaseCheck(
        Executors.newSingleThreadExecutor { task -> Thread(task, "limbus-release-check") },
        { measureStartup("release_metadata") { github.releaseForLaunch() } })
    private val updatePreferences = app.getSharedPreferences("game-updates", 0)
    private val preparationPreferences = app.getSharedPreferences("resource-preparation", 0)
    private val aiUpdatePreferences = app.getSharedPreferences("ai-upstream-update", 0)
    private val translationCache get() = app.filesDir.toPath().resolve("translation-cache")
    private val translationSources by lazy { TranslationSources(translationCache) }
    private val aiSettings by lazy { AiSettingsStore(app) }
    private val aiCancelled = java.util.concurrent.atomic.AtomicBoolean()
    private val aiDiscarded = java.util.concurrent.atomic.AtomicBoolean()
    private val aiControl = Any()
    private var aiRequestControl: AiRequestControl? = null
    private var aiCommitting = false
    private val aiTaskStore by lazy { AiTaskStore(translationCache) }
    private val modelsWorker = Executors.newSingleThreadExecutor { task -> Thread(task, "bybus-models") }
    private val aiSettingsWorker = Executors.newSingleThreadExecutor { task -> Thread(task, "bybus-ai-settings") }
    private val coverageRequest = java.util.concurrent.atomic.AtomicLong()
    private val coverageStore by lazy { CoverageStore(translationCache) }
    private var modelsTask: java.util.concurrent.Future<*>? = null
    private val modelsRequest = java.util.concurrent.atomic.AtomicLong()
    private val gameUpdates = GameUpdateSource.entries.associateWith { source ->
        com.example.limbuszhcn.update.GameUpdateRepository(app.filesDir.toPath().resolve("game-update-${source.key}.properties"), source = source)
    }
    private val diagnosticExport = DiagnosticExportState(app.filesDir.toPath().resolve("diagnostics"))
    private var exportSaveQueued = false
    private val packageUpdates = GamePackageInstaller(app)
    private val independentRemoval by lazy { com.example.limbuszhcn.container.IndependentRemoval(
        app.filesDir.toPath().resolve("container-workspace")) }
    private val privateGame = com.example.limbuszhcn.container.IndependentGame(app)
    private var preparedUpdate: PreparedGameUpdate? = null
    private var checkedTarget: IndependentTarget? = null
    private val cancelDownload = java.util.concurrent.atomic.AtomicBoolean()
    private val runtime by lazy {
        AndroidContainerRuntimeFactory.create(app, app.filesDir.toPath().resolve("container-workspace"))
    }
    private fun translationStorage() = NoticeGameStorage(runtime.storage(), translationCache)
    private fun installer(metadata: () -> String = github::releaseForLaunch, onProgress: (String) -> Unit = {}) = ContainerPatchInstaller(
        app.filesDir.toPath().resolve("translation-cache"), runtime.storage(),
        installedApkPaths = privateGame::activePaths,
        releaseMetadata = metadata,
        onProgress = onProgress, onCount = ::workProgress
    )

    init {
        worker.execute {
            runCatching {HostLaunchHistory.pending(app)}.getOrNull()?.let {prior->
                publish { if(it.launchProblem==null)it.copy(launchProblem=prior) else it }
            }
            runCatching { aiTaskStore.recover(translationSources.read()) }
                .onSuccess { task ->
                    AiTaskService.restorePaused(app, task)
                    if (task != null) publish { it.copy(ai = it.ai.copy(task = task,
                        progress = task.progress, message = task.error ?: "翻译任务已暂停，可继续或取消")) }
                    else { val usage = AiUsageStore(translationCache).read(); publish { it.copy(ai = it.ai.copy(progress = usage)) } }
                }
                .onFailure { error ->
                    AiTaskService.restorePaused(app, null)
                    val pending = aiTaskStore.exists()
                    publish { it.copy(ai = it.ai.copy(failed = true, recoveryIssue = pending,
                        message = "翻译任务读取失败，可取消后重新生成：${error.userMessage()}")) }
                }
            runCatching { translationSources.read() }.getOrNull()?.let { sources ->
                val saved = restoreCoverage(sources)
                publish { it.copy(sources = sources, coverage = saved) }
            }
            runCatching { com.example.limbuszhcn.storage.OperationLock.run(app.filesDir.toPath()) { packageUpdates.recover() } }
                .onSuccess { pending -> publish { it.copy(gameInstallPending = pending) } }
                .onFailure { PersistentDiagnosticLog.error(TAG, "Recover package update", it) }
        }
        refresh(automatic=true,opening=true)
        queueDiagnosticSave(recovering = true)
    }

    private fun publish(change: (LauncherUiState) -> LauncherUiState) {
        main.post { state = change(state); deliverPendingAiTaskAction() }
    }

    private fun stage(label: String, step: Int = -1) {
        AiTaskService.update(label)
        publish { it.copy(stage = label, launchStep = step, workProgress = it.workProgress.copy(done = 0, total = 0)) }
    }
    private var lastProgressAt = 0L
    private var lastProgressLabel = ""
    private fun workProgress(label: String, done: Int, total: Int) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (label == lastProgressLabel && done != 0 && done != total && now - lastProgressAt < 80) return
        lastProgressAt = now; lastProgressLabel = label
        AiTaskService.update(label, done, total)
        publish { it.copy(stage = label, workProgress = it.workProgress.copy(done = done.coerceAtLeast(0), total = total.coerceAtLeast(0))) }
    }

    private fun perform(label: String, allowPackageUpdate: Boolean = false,
        preserveFailure: Boolean = false, page: String = "status", foregroundAi: Boolean = false,
        launchAction:StartAction?=null, task: () -> String) {
        if (state.busy || exportSaveQueued || com.example.limbuszhcn.migration.MigrationModel.currentState()?.busy == true) return
        if (!allowPackageUpdate && (state.gameInstallPending || state.gameInstallReview != null)) {
            state = state.copy(updatesRequest = nextUpdatesRequest(state))
            return
        }
        state = state.beginOperation(label, preserveFailure, android.os.SystemClock.elapsedRealtime()).copy(taskPage = page)
        val attempt=android.os.SystemClock.elapsedRealtimeNanos().coerceAtLeast(1)
        fun notice(current:LauncherUiState,error:Throwable?):LaunchProblem? {
            if(launchAction==null || error==null || error is java.util.concurrent.CancellationException)return current.launchProblem
            if(launchAction==StartAction.Check)return current.launchProblem ?: LaunchProblem(attempt,"启动检查未完成",
                "BYBUS 没能读取游戏或汉化状态。","先重新检测。若仍然失败，请检查安装来源或反馈。",
                StartAction.Check, networkHelp=NetworkPartner.connectionFailed(error))
            val match=LaunchProblems.interrupted(current.runtimeStatus,current.canResumeGame,
                System.currentTimeMillis(),HostLaunchHistory.lastGame(app))
            if(match!=null && current.launchStep==2)return match
            return LaunchProblems.failed(attempt,current.launchStep,error,launchAction==StartAction.OriginalText)
        }
        val foreground = if (foregroundAi) {
            synchronized(aiControl) { aiCancelled.set(false); aiDiscarded.set(false); aiCommitting = false; aiRequestControl = AiRequestControl() }
            try { AiTaskService.start(app) {
                synchronized(aiControl) {
                    if (!aiCommitting) {
                        aiCancelled.set(true)
                        aiRequestControl?.stop()
                        state = state.copy(ai = state.ai.copy(stopping = true, message = "正在停止，保留已完成进度"))
                    }
                }
            } } catch (error: Exception) {
                AiTaskService.restorePaused(app, state.ai.task)
                state = state.finishOperation(error.userMessage(), failed = !preserveFailure, preserveFailure = preserveFailure)
                    .copy(launchProblem=notice(state,error),ai = state.ai.copy(running = false, stopping = false, failed = true, message = error.userMessage()))
                return
            }
        } else null
        if (foregroundAi) state = state.copy(ai = state.ai.copy(running = true, stopping = false, failed = false, message = "等待后台任务开始"))
        val operation = Runnable {
            val start = System.nanoTime()
            val result = runCatching { try {
                foreground?.awaitStarted()
                com.example.limbuszhcn.storage.OperationLock.run(app.filesDir.toPath()) {
                check(!com.example.limbuszhcn.migration.MigrationAccess.preferences(app).getBoolean("pending", false)) {
                    "旧数据迁移尚未完成，请先继续导入"
                }
                if(com.example.limbuszhcn.container.GameProfilesStore.needsRecovery(app) || independentRemoval.pending()) {
                    check(!runtime.hasRunningGame()){"请先结束游戏，再恢复未完成的操作"}
                    runtime.stopGame()
                    if(com.example.limbuszhcn.container.GameProfilesStore.needsRecovery(app))
                        com.example.limbuszhcn.container.GameProfilesStore.open(app).recover()
                    independentRemoval.resume()
                }
                task()
            } } catch (error: Exception) {
                // A queued job may stop before runAiTask has even entered its own catch block.
                val reason = foreground?.backgroundStopReason
                if (reason != null && !aiDiscarded.get()) runCatching {
                    (aiTaskStore.latest() ?: aiTaskStore.read())?.let {
                        aiTaskStore.write(it.copy(phase = AiTaskPhase.Paused,
                            progress = it.progress.freezeAt(android.os.SystemClock.elapsedRealtime()),
                            error = foreground.failure, backgroundStopReason = reason))
                    }
                }.onFailure { PersistentDiagnosticLog.warn(TAG, "Cannot save interrupted task", it) }
                throw error
            } finally {
                try { if (foregroundAi && aiDiscarded.get()) aiTaskStore.discard() }
                finally {
                    foreground?.finish(runCatching { aiTaskStore.latest() ?: aiTaskStore.read() }.getOrNull())
                    if (foregroundAi) synchronized(aiControl) { aiRequestControl = null }
                }
            } }
            result.exceptionOrNull()?.let { PersistentDiagnosticLog.error(TAG, label, it) }
            refreshCoverageFreshness()
            PersistentDiagnosticLog.info(TAG, "Task finished stage=$label elapsedMs=${(System.nanoTime() - start) / 1_000_000} success=${result.isSuccess}")
            publish {
                val error = result.exceptionOrNull()
                val cancelled = error is java.util.concurrent.CancellationException
                val finished = it.finishOperation(result.getOrElse { failure -> failure.userMessage() },
                    failed = result.isFailure && !cancelled && !(foregroundAi && preserveFailure), preserveFailure = preserveFailure)
                    .copy(launchProblem=notice(it,error), networkFailure=if(preserveFailure && it.failed) it.networkFailure
                        else error!=null && !cancelled && NetworkPartner.connectionFailed(error))
                if (foregroundAi && error != null) finished.copy(ai = it.ai.copy(running = false, stopping = false,
                    failed = !cancelled && foreground?.backgroundStopReason == null,
                    task = if (aiDiscarded.get()) null else aiTaskStore.latest() ?: it.ai.task,
                    message = if (aiDiscarded.get()) "任务已取消，本次未完成的译文已删除"
                    else foreground?.failure ?: if (cancelled) "翻译已停止，已保存的进度保留" else error.userMessage())) else finished
            }
        }
        if (foreground != null) foreground.execute(worker, operation) else worker.execute(operation)
    }

    private fun readGameStatus(displayOnly:Boolean=false): Pair<ContainerStatus, Long?> {
        val device = AndroidInstalledGameImporter.desktop(app)
        val desktop = device.code
        val desktopName = device.name
        val accounts=com.example.limbuszhcn.container.GameProfilesStore.snapshot(app)
        val engine = runtime
        val local = if(displayOnly && engine is com.example.limbuszhcn.container.VirtualAppContainerRuntime)
            engine.displayStatus() else engine.status()
        val independent = local.importSource == com.lody.virtual.helper.compat.PrivateGameSource.SOURCE
        val installed = if (independent) local.importedVersionCode else device.followCode
        val container = when {
            !local.available || independent -> local.withInstalledVersion(installed)
            device.availability==DesktopAvailability.Disabled -> local.copy(available=false,message="桌面原版已停用，请在系统设置中启用边狱巴士。")
            device.availability==DesktopAvailability.Unavailable -> local.copy(available=false,message="系统暂时无法读取原版安装信息，请重新检测。")
            device.availability==DesktopAvailability.CopyOnly -> local.copy(message="已找到桌面原版，请在「游戏更新」从桌面创建副本。")
            device.availability==DesktopAvailability.Archived -> local.copy(message="桌面原版已由系统归档。请点桌面图标恢复，或创建独立副本。")
            else -> local.withInstalledVersion(installed)
        }
        val name = if (independent) runCatching { privateGame.selected()?.versionName }.getOrNull() else desktopName
        val source = if (desktop != null) GameStores.installedSource(app) else GameInstallSource()
        val preferred = GameUpdateSource.fromKey(updatePreferences.getString("preferred", null)) ?: GameStores.sourceFor(source)
        val canResume = runtime.hasRunningGame()
        publish { it.copy(container = container, installedVersion = installed, installedVersionName = name,
            desktopVersion = desktop, desktopName = desktopName, desktopAvailability = device.availability,
            independent = independent, accounts=accounts,
            onlineGame = it.onlineGame.takeIf { _ -> it.independent == independent && it.installedVersion == installed },
            alternateGame = it.alternateGame.takeIf { _ -> it.independent == independent && it.installedVersion == installed },
            onlineIssue = it.onlineIssue.takeIf { _ -> it.independent == independent && it.installedVersion == installed },
            installSource = source, preferredGameSource = preferred, canResumeGame = canResume) }
        return container to installed
    }

    private fun publishSources(message: String? = null) {
        val sources = translationSources.read().copy(message = message)
        if (!aiTaskStore.exists()) runCatching { AiBaseSnapshots(translationCache).prune(sources, state.ai.baseUpdate.report?.latest) }
        if (sources.selected.id != state.sources.selected.id || sources.selected.revision != state.sources.selected.revision)
            coverageRequest.incrementAndGet()
        publish {
            val changed = sources.selected.id != it.sources.selected.id || sources.selected.revision != it.sources.selected.revision
            val report = it.ai.library.report
            val stale = report?.sourceId?.let { id -> sources.sources.find { s -> s.id == id }?.revision != report.revision } == true
            it.copy(sources = sources, coverage = if (changed) CoverageState() else it.coverage,
                importReview = it.importReview?.takeIf { review -> sources.selected.id == review.sourceId && sources.selected.revision == review.revision },
                ai = it.ai.copy(library = it.ai.library.copy(stale = it.ai.library.stale || stale)))
        }
        runCatching { publishAiSettings() }.onFailure {
            publish { current -> current.copy(ai = current.ai.copy(hasKey = false, failed = true, keys = emptyList(),
                activeKeyId = null, message = "无法读取本机密钥列表")) }
        }
    }

    private fun publishAiSettings(keySaved: Boolean = false) {
        val config = aiSettings.config()
        val (activeKey, keys) = aiSettings.choices()
        publish { it.copy(ai = it.ai.copy(config = config, hasKey = activeKey != null, activeKeyId = activeKey, keys = keys,
            savedKeyRevision = it.ai.savedKeyRevision + if (keySaved) 1 else 0)) }
    }

    private fun prepareTranslation(patch: ContainerPatchInstaller, repair: Boolean = false, allowCached: Boolean = true): PatchInstallSummary {
        coverageRequest.incrementAndGet()
        publish { it.copy(coverage = it.coverage.copy(loading = false)) }
        val source = translationSources.read().selected
        val result = SourceActivation(translationCache).run(source.id, source.revision.takeUnless { source.isOfficial }) {
            if (!source.isOfficial) {
                val prepared = translationSources.prepare(source)
                patch.activateImported(prepared.directory, prepared.manifest, repair)
            } else if (repair) runCatching { patch.verifyCachedForLaunch(forceRebuild = true) }.getOrElse {
                if (it is java.util.concurrent.CancellationException || Thread.currentThread().isInterrupted) throw it
                patch.installFromGitHub(RELEASE_URL, forceRebuild = true)
            } else runCatching { patch.installFromGitHub(RELEASE_URL) }.getOrElse { error ->
                if (error is java.util.concurrent.CancellationException || Thread.currentThread().isInterrupted) throw error
                if (!allowCached) throw IllegalStateException("${error.updateFailureLabel()}，本地汉化未更新", error)
                val cached = runCatching { patch.verifyCachedForLaunch() }
                cached.getOrNull()?.also { PersistentDiagnosticLog.warn(TAG, "Update unavailable; verified cached translation", error) }
                    ?: throw IllegalStateException("${error.updateFailureLabel()}；本地汉化未通过完整校验", cached.exceptionOrNull() ?: error)
            }
        }
        runCatching { translationSources.pruneUnused() }.onFailure {
            PersistentDiagnosticLog.warn(TAG, "Unable to clean obsolete custom translations", it)
        }
        if (source.isOfficial) {
            val times = com.example.limbuszhcn.update.TranslationRepository(translationCache).downloadTimes()
            publish { it.copy(sources = it.sources.copy(officialDownloadTimes = times)) }
        }
        return result
    }

    fun selectTranslationSource(id: String) = perform("切换汉化源", page = "translation") {
        stopGame()
        translationSources.select(id)
        preparationPreferences.edit().remove("pending").apply()
        publish { it.copy(translation = null, resourcePreparation = null) }
        publishSources("已切换，下次启动使用此汉化源")
        "汉化源已切换，游戏资源与账号保留"
    }

    fun importTranslation(uri: Uri, replaceId: String?) = perform("导入汉化包", page = "translation") {
        stopGame()
        val name = app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0)?.take(80) else null
        } ?: "本地汉化.zip"
        val source = app.contentResolver.openInputStream(uri).use { input ->
            translationSources.import(requireNotNull(input) { "无法读取汉化包" }, name.take(64), replaceId)
        }
        publish { it.copy(translation = null, resourcePreparation = null) }
        publishSources("已导入，下次启动使用此汉化包")
        inspectImported(source, offer = true)
        "汉化包已导入"
    }

    private fun inspectImported(source: TranslationSource, offer: Boolean) {
        coverageRequest.incrementAndGet()
        val result = runCatching {
            require(translationSources.read().selected.let { it.id == source.id && it.revision == source.revision }) { "汉化包已变化，请重新检查" }
            val storage = translationStorage()
            val language = requireNotNull(storage.textLanguage()) { "还未读取游戏语言。进入游戏下载资源后，可在此包的管理菜单中补齐。" }.language
            require(storage.textResources(language).isNotEmpty()) { "游戏文本尚未下载，暂时无法判断覆盖。下载后可在此包的管理菜单中补齐。" }
            stage("检查导入包覆盖")
            val base = translationSources.prepare(source)
            val input = coverageInputs(source, storage, verifyContents = true, verified = base)
            coverageStore.read(input)?.takeUnless { it.needsCheck } ?: run {
                val ticket = coverageStore.verified(coverageStore.beginCheck(source, language), input)
                saveCoverage(storage, source, base, input, ticket)
            }
        }
        val saved = result.getOrNull()
        val issue = result.exceptionOrNull()?.let { error ->
            if (error is java.util.concurrent.CancellationException) throw error
            if (error is IllegalArgumentException || error is IllegalStateException) error.message
            else "覆盖检查未完成，原包已保留，可稍后重新检查。"
        }
        publish { current -> current.copy(
            coverage = saved?.let { CoverageState(report = it.report, fingerprint = it.fingerprint, language = it.report.language) }
                ?: current.coverage.copy(loading = false, stale = true, error = issue),
            importReview = if (offer) ImportCoverageReview(source.id, source.revision, source.name, saved?.report, issue) else null) }
    }

    fun inspectImportedTranslation(id: String) = perform("检查导入包覆盖", page = "translation") {
        val source = translationSources.read().selected
        require(source.id == id && source.kind == "local") { "请重新选择导入包" }
        inspectImported(source, offer = true)
        "导入包已保留，请选择补齐方式"
    }

    private fun officialForSupplement(): PreparedTranslation {
        stage("准备零协汉化包")
        val repository = com.example.limbuszhcn.update.TranslationRepository(translationCache,
            releaseMetadata = github::releaseForLaunch, onProgress = { stage(it) })
        val extracted = try { repository.checkLatest(RELEASE_URL, null) }
        catch (error: Exception) {
            if (error is java.util.concurrent.CancellationException) throw error
            repository.verifiedForLaunch(null)
        }
        return PreparedTranslation(extracted.outputDirectory, extracted.manifest)
    }

    fun chooseImportFill(choice: ImportFillChoice) {
        if (state.busy) return
        val review = state.importReview ?: return
        state = state.copy(importReview = null)
        if (choice != ImportFillChoice.Official) return // AI selection only opens its existing review screen.
        perform("零协补齐空缺", page = "translation") {
            val source = translationSources.read().selected
            require(source.id == review.sourceId && source.revision == review.revision) { "汉化包已变化，请重新检查" }
            require(review.report != null) { "请先完成覆盖检查" }
            stopGame()
            val next = LocalSourceUpdates(translationSources).supplemented(source, officialForSupplement(), translationStorage(), ::workProgress)
            translationSources.commitLocal(next, source)
            publish { it.copy(translation = null, resourcePreparation = null) }
            publishSources("零协补齐 ${next.supplement?.added ?: 0} 条，导入原包已保留")
            inspectImported(next, offer = false)
            "零协补齐完成，导入原包已保留"
        }
    }

    fun saveSourceUpdateLink(id: String, url: String, automatic: Boolean) = perform("保存更新链接", page = "translation") {
        val source = requireNotNull(translationSources.read().sources.find { it.id == id && it.kind == "local" })
        val link = if (url.isBlank()) null else {
            val valid = SourceUpdateLink.downloadUrl(url)
            source.updateLink?.takeIf { it.url == valid }?.copy(automatic = automatic) ?: SourceUpdateLink(valid, automatic)
        }
        translationSources.updateLink(id, link)
        publishSources(if (link == null) "更新链接已移除，汉化包保留" else "更新链接已保存")
        if (link == null) "更新链接已移除" else "更新链接已保存，可检查更新"
    }

    fun restoreImportedTranslation(id: String) = perform("恢复导入原包", page = "translation") {
        val source = translationSources.read().selected
        require(source.id == id && source.supplement != null) { "当前包未使用零协补齐" }
        stopGame()
        val original = source.original
        val next = original.copy(textFileCount = translationSources.prepare(original).manifest.entries.size)
        translationSources.commitLocal(next, source)
        publish { it.copy(translation = null, resourcePreparation = null) }
        publishSources("已恢复导入原包，不再使用零协补齐内容")
        "已恢复导入原包"
    }

    private fun checkLocalUpdate(source: TranslationSource): String {
        stage("检查汉化包更新")
        val updates = LocalSourceUpdates(translationSources)
        val result = updates.update(source, supplement = { raw ->
            updates.supplemented(raw, officialForSupplement(), translationStorage(), ::workProgress)
        }, progress = { done, total -> workProgress("下载汉化包更新", done, total) })
        val message = if (result.changed) "汉化包已更新" else "已是链接中的最新汉化包"
        if (result.changed) publish { it.copy(translation = null, resourcePreparation = null, importReview = null) }
        publishSources(message)
        stage("校验与更新汉化资源")
        return message
    }

    fun renameTranslation(id: String, name: String) = perform("修改汉化名称", page = "translation") {
        require(id != "zero") { "默认来源名称保持不变" }
        translationSources.rename(id, name); publishSources(); "名称已保存"
    }

    fun setTranslationIcon(id: String, uri: Uri?) = perform("设置汉化图标", page = "translation") {
        val png = uri?.let {
            val bytes = java.io.ByteArrayOutputStream()
            app.contentResolver.openInputStream(it).use { input ->
                TranslationSources.copyBounded(requireNotNull(input), bytes, 16L * 1024 * 1024)
            }
            TranslationIcon.normalize(bytes.toByteArray())
        }
        translationSources.setIcon(id, png); publishSources(); "图标已保存"
    }

    fun removeTranslation(id: String) = perform("卸载汉化文件", page = "translation") {
        removeSelectedTranslation(id)
    }

    fun removeAiTranslation(id: String) = perform("删除 AI 汉化", page = "ai-translation") {
        val sources = translationSources.read()
        require(sources.sources.any { it.id == id && it.kind == "ai" }) { "此 AI 汉化已不存在" }
        if (sources.selectedId == id) removeSelectedTranslation(id)
        else {
            translationSources.remove(id)
            translationSources.pruneUnused()
            publishSources("AI 汉化已删除，当前汉化保留")
        }
        publish { it.copy(ai = it.ai.copy(progress = AiProgress(), message = "AI 汉化已删除", failed = false)) }
        "AI 汉化已删除"
    }

    private fun removeSelectedTranslation(id: String): String {
        val source = translationSources.read().selected
        require(source.id == id) { "当前汉化源已改变，请重新选择" }
        stopGame()
        SourceActivation(translationCache).recover()
        installer().uninstallLatest()
        try {
            SourceActivation(translationCache).discardDerived()
            if (source.isOfficial) com.example.limbuszhcn.update.TranslationRepository(translationCache).prune(emptySet())
            else translationSources.remove(id)
            translationSources.pruneUnused()
        } finally {
            preparationPreferences.edit().remove("pending").apply()
            publish { it.copy(translation = null, resourcePreparation = null) }
            publishSources()
        }
        val message = if (source.isOfficial) "汉化文件已卸载，下次使用此来源时会重新下载"
            else "汉化源已删除，已切回都市零协会"
        publishSources(message)
        return message
    }

    fun exportTranslation(id: String, destination: Uri) = perform("导出汉化包", allowPackageUpdate = true, page = "translation") {
        try {
            val source = requireNotNull(translationSources.read().sources.find { it.id == id }) { "汉化源已不存在" }
            val prepared = if (source.isOfficial) {
                val cached = com.example.limbuszhcn.update.TranslationRepository(translationCache).verifiedForLaunch(null)
                PreparedTranslation(cached.outputDirectory, cached.manifest)
            } else translationSources.prepare(source)
            app.contentResolver.openOutputStream(destination, "wt").use { output ->
                TranslationBackup.write(prepared, requireNotNull(output) { "无法写入所选位置" })
            }
        } catch (error: Exception) {
            runCatching { android.provider.DocumentsContract.deleteDocument(app.contentResolver, destination) }
            throw error
        }
        publishSources("汉化包已导出，可用于备份或在其他设备导入")
        "汉化包已导出"
    }

    fun loadAiModels(endpoint: String, key: String) {
        if (state.ai.models.loading) return
        val request = modelsRequest.incrementAndGet()
        state = state.copy(ai = state.ai.copy(models = AiModelsState(request, endpoint, loading = true)))
        modelsTask = modelsWorker.submit {
            val result = runCatching {
                val credential = aiSettings.requestKey(endpoint, key)
                AiModelsClient().list(endpoint, credential)
            }
            publish {
                if (modelsRequest.get() != request) it else it.copy(ai = it.ai.copy(models =
                    AiModelsState(request, endpoint, values = result.getOrDefault(emptyList()),
                        error = result.exceptionOrNull()?.let { error ->
                            if (error is IllegalArgumentException || error is IllegalStateException)
                                error.message ?: "获取模型失败，请稍后重试或手动填写"
                            else "获取模型失败，请稍后重试或手动填写"
                        })))
            }
        }
    }

    fun inspectCoverage() {
        if (state.busy || state.coverage.loading) return
        val request = coverageRequest.incrementAndGet()
        perform("检查汉化覆盖", preserveFailure = true, page = "coverage") {
            publish { it.copy(coverage = it.coverage.copy(loading = true, error = null)) }
            var ticket: CoverageCheck? = null
            var reused = false
            val result = runCatching {
                check(coverageRequest.get() == request) { "已有新的覆盖检查" }
                val storage = translationStorage()
                val language = requireNotNull(storage.textLanguage()) { "请先从 BYBUS 启动一次游戏，以读取当前游戏语言。" }.language
                // A package/language/content-identical report is already a completed inspection.
                // Only changed resources need another scan; paid requests verify their inputs separately.
                val selected = translationSources.read().selected
                coverageStore.read(coverageInputs(selected, storage))?.takeIf {
                    !it.needsCheck && it.report.unreadable == 0
                }?.let { reused = true; return@runCatching it }
                val checkId = coverageStore.beginCheck(translationSources.read().selected, language)
                ticket = checkId
                publish { current -> current.copy(coverage = current.coverage.copy(language = language,
                    report = current.coverage.report?.takeIf { it.language == language })) }
                require(storage.textResources(language).isNotEmpty()) { "还没有${language.displayName}游戏文本。请先进入游戏完成资源下载，再回来检查。" }
                val pair = run {
                    val source = translationSources.read().selected
                    val base = if (source.isOfficial) {
                        val extracted = com.example.limbuszhcn.update.TranslationRepository(translationCache).verifiedForLaunch(null)
                        PreparedTranslation(extracted.outputDirectory, extracted.manifest)
                    } else translationSources.prepare(source)
                    Triple(source, base, coverageInputs(source, storage, verifyContents = true, verified = base))
                }
                val verified = coverageStore.verified(checkId, pair.third)
                ticket = verified
                saveCoverage(storage, pair.first, pair.second, pair.third, verified) { coverageRequest.get() == request }
            }
            if (result.isFailure && coverageRequest.get() != request) ticket?.let {
                coverageStore.abandon(it)
                if (state.sources.selectedId == it.sourceId) refreshCoverageFreshness()
            }
            publish {
                if (coverageRequest.get() != request) it else it.copy(coverage = it.coverage.copy(loading = false,
                    report = result.getOrNull()?.report ?: it.coverage.report,
                    fingerprint = result.getOrNull()?.fingerprint ?: it.coverage.fingerprint,
                    language = result.getOrNull()?.report?.language ?: it.coverage.language,
                    stale = result.isFailure, independentReady = result.getOrNull()?.independentReady ?: it.coverage.independentReady,
                    error = result.exceptionOrNull()?.let { error ->
                        if (error is IllegalArgumentException || error is IllegalStateException) error.message
                        else "本地文本读取失败，请在资源下载完成后重新检查"
                    }))
            }
            result.fold({ if (reused) "文本未变化，沿用上次检查结果" else "已检查 ${it.report.total} 条文本" }, { it.userMessage() })
        }
    }

    private fun independentInput() = translationSources.read().independentInput(aiSettings.config())

    private fun coverageInputs(source: TranslationSource, storage: com.example.limbuszhcn.gamefs.GameStorage,
        verifyContents: Boolean = false, verified: PreparedTranslation? = null) =
        coverageStore.inputs(source, storage, verifyContents, independentInput(), verified?.manifest?.archiveSha256)

    fun coverageEntries(ref: CoverageIndexRef, filter: CoverageFilter, page: Int, cancel: android.os.CancellationSignal) =
        coverageStore.entries(ref, filter, page, cancel)

    fun coverageCount(ref: CoverageIndexRef, filter: CoverageFilter, numbers: Set<Int>?, cancel: android.os.CancellationSignal) =
        CoverageEntryIndex.count(ref.file(translationCache), filter, numbers, cancel)

    private fun saveCoverage(storage: com.example.limbuszhcn.gamefs.GameStorage, source: TranslationSource, base: PreparedTranslation,
        input: CoverageInputs, ticket: CoverageCheck, stillSelected: () -> Boolean = { true }) = coverageStore.indexedCheck(input, ticket) { add ->
        val prior = independentInput()
        val proof = prior?.let { AiTranslationReuse.collect(translationCache, it,
            if (it.id == source.id) base else translationSources.prepare(it), storage).keys }.orEmpty()
        val report = TranslationCoverage.scan(storage, base, source.name, proof, add, ::workProgress)
        check(stillSelected() && coverageInputs(translationSources.read().selected, storage).fingerprint == input.fingerprint) {
            "检查期间资源发生变化，请重新检查"
        }
        PersistentDiagnosticLog.info(TAG, "Coverage files=${report.files} total=${report.total} covered=${report.covered} " +
            "missing=${report.missing} review=${report.review} shared=${report.shared} excluded=${report.excluded} unreadable=${report.unreadable}")
        report
    }

    private fun restoreCoverage(sources: SourceState): CoverageState = try {
        val source = sources.selected
        val storage = translationStorage()
        val language = storage.textLanguage()?.language
        if (language == null) CoverageState()
        else if (!coverageStore.hasHistory(source)) CoverageState(language = language) else {
            val prior = sources.independentInput(aiSettings.config())
            val input = runCatching { coverageStore.inputs(source, storage, independentInput = prior) }.getOrElse {
                CoverageInputs(source, coverageStore.sourceRevision(source), "unavailable", prior, language)
            }
            val saved = coverageStore.read(input) {
                try {
                    val committed = prior?.let { AiTranslationReuse.collect(translationCache, it, translationSources.prepare(it), storage).keys }.orEmpty()
                    TranslationCoverage.independentRemaining(storage, committed)
                } catch (cancel: java.util.concurrent.CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    PersistentDiagnosticLog.warn(TAG, "Could not restore independent translation count", error)
                    -1
                }
            }
            if (saved == null) CoverageState(stale = true, language = language) else CoverageState(report = saved.report, fingerprint = saved.fingerprint,
                stale = saved.needsCheck, independentReady = saved.independentReady, language = language)
        }
    } catch (cancel: java.util.concurrent.CancellationException) {
        throw cancel
    } catch (error: Exception) {
        PersistentDiagnosticLog.warn(TAG, "Could not restore selected package coverage", error)
        CoverageState(error = "上次结果暂时无法读取，可重新检查")
    }

    private fun refreshCoverageFreshness() {
        val request = coverageRequest.get()
        val sources = runCatching { translationSources.read() }.getOrNull() ?: return
        val restored = restoreCoverage(sources)
        publish {
            if (coverageRequest.get() != request || it.coverage.loading || it.sources.selectedId != sources.selectedId ||
                it.sources.selected.revision != sources.selected.revision) it
            else it.copy(coverage = if (it.coverage.error != null && (restored.stale || restored.report == null))
                restored.copy(error = it.coverage.error) else restored)
        }
    }

    fun inspectAiBaseUpdate(id: String) {
        if (state.busy || state.ai.hasPendingTask) return
        state = state.copy(ai = state.ai.copy(baseUpdate = AiBaseState(sourceId = id, loading = true)))
        perform("检查底包译文", preserveFailure = true, page = "ai-base-update") {
            val result = runCatching {
                val source = requireNotNull(translationSources.read().sources.find { it.id == id && it.kind == "ai" })
                val base = if (source.baseId == null || source.baseId == "zero") {
                    val extracted = com.example.limbuszhcn.update.TranslationRepository(translationCache,
                        releaseMetadata = { releaseCheck.start(15_000).await() }, onProgress = { stage(it) }).checkLatest(RELEASE_URL, null)
                    PreparedTranslation(extracted.outputDirectory, extracted.manifest)
                } else translationSources.prepare(requireNotNull(translationSources.read().sources.find { it.id == source.baseId }) { "原始汉化包已删除，请先重新导入" })
                stage("对照底包与 AI 译文")
                AiBaseUpdate(translationCache).inspect(translationSources, source, base, translationStorage(), ::workProgress)
            }
            publish { it.copy(ai = it.ai.copy(baseUpdate = AiBaseState(id, result.getOrNull(), error = result.exceptionOrNull()?.userMessage()))) }
            result.fold({ "发现 ${it.total} 条底包变动" }, { it.userMessage() })
        }
    }
    fun aiBaseChanges(report: AiBaseReport, kind: AiBaseChangeKind?, page: Int, signal: android.os.CancellationSignal) =
        AiBaseUpdate(translationCache).page(report, kind, page, signal)
    fun applyAiBaseUpdate(request: AiBaseRequest) {
        if (state.ai.hasPendingTask) return
        perform("更新底包译文", preserveFailure = true, page = "ai-base-update") {
            stopGame()
            AiBaseUpdate(translationCache).apply(translationSources, translationStorage(), request, ::workProgress)
            publishSources("底包译文已更新")
            publish { it.copy(translation = null, ai = it.ai.copy(baseUpdate = AiBaseState(sourceId = request.report.sourceId,
                message = "所选译文已更新"), library = it.ai.library.copy(stale = true))) }
            "底包译文已更新，其他 AI 译文保留"
        }
    }

    private val priceWorker = Executors.newSingleThreadExecutor { task -> Thread(task, "bybus-prices") }
    private val pricing by lazy { AiPricing(translationCache) }
    private val priceRequest = java.util.concurrent.atomic.AtomicLong()
    fun loadAiPrice(endpoint: String, model: String, refresh: Boolean = false) {
        val request = priceRequest.incrementAndGet()
        state = state.copy(ai = state.ai.copy(pricing = (state.ai.pricing.takeIf { it.endpoint == endpoint && it.model == model }
            ?: AiPricingState(endpoint, model)).copy(loading = true, message = null)))
        priceWorker.execute {
            val result = runCatching { pricing.lookup(endpoint, model, refresh) }
            publish { current -> if (request != priceRequest.get()) current else current.copy(ai = current.ai.copy(pricing = result.getOrElse {
                current.ai.pricing.copy(loading = false, message = "价格读取失败，可重试或手动填写")
            })) }
        }
    }
    fun saveAiPrice(endpoint: String, model: String, price: AiPrice?) = aiSettingsOperation("正在保存价格") {
        val request = priceRequest.incrementAndGet()
        pricing.save(endpoint, model, price)
        val current = pricing.lookup(endpoint, model)
        publish { if (request != priceRequest.get()) it else it.copy(ai = it.ai.copy(pricing = current)) }
        if (price == null) "已恢复自动价格" else "参考价格已保存"
    }

    fun clearAiModels() {
        modelsRequest.incrementAndGet(); modelsTask?.cancel(true); modelsTask = null
        state = state.copy(ai = state.ai.copy(models = AiModelsState()))
    }

    private fun aiSettingsOperation(label: String, task: () -> String) {
        if (state.busy || state.ai.settingsBusy || state.ai.running) return
        state = state.beginAiSettings(label)
        aiSettingsWorker.execute {
            val result = runCatching(task)
            result.exceptionOrNull()?.let { PersistentDiagnosticLog.error(TAG, label, it) }
            publish { it.finishAiSettings(result) }
        }
    }

    fun saveAi(config: AiConfig, key: String, test: Boolean = false) = aiSettingsOperation(if (test) "正在测试翻译" else "正在保存设置") {
        val settings = config.validated()
        if (test) {
            val started = android.os.SystemClock.elapsedRealtime()
            val result = aiSettings.test(settings, key)
            val report = AiTestResult(AiTestResult.fingerprint(settings, key), settings.model,
                result.translations.getValue("connection"), android.os.SystemClock.elapsedRealtime() - started)
            publish { it.copy(ai = it.ai.copy(testResult = report)) }
            "测试通过"
        } else {
            aiSettings.save(settings, key); publishAiSettings(keySaved = key.isNotBlank()); "API 设置已保存"
        }
    }

    fun saveAiKey(endpoint: String, model: String, key: String, name: String) = aiSettingsOperation("正在保存密钥") {
        aiSettings.saveKey(endpoint, model, key, name)
        publishAiSettings(keySaved = true)
        "密钥已保存到本机"
    }
    fun selectAiKey(id: String) = aiSettingsOperation("正在切换密钥") {
        aiSettings.selectKey(id)
        publishAiSettings()
        "已切换密钥"
    }
    fun clearAiKey(id: String) = aiSettingsOperation("正在移除密钥") {
        aiSettings.clearKey(id); publishAiSettings(); "所选密钥已移除"
    }
    fun renameAiKey(id: String, name: String) = aiSettingsOperation("正在修改密钥名称") {
        aiSettings.renameKey(id, name); publishAiSettings(); "名称已保存"
    }
    fun reorderAiKeys(ids: List<String>) = aiSettingsOperation("正在保存密钥顺序") {
        aiSettings.reorderKeys(ids); publishAiSettings(); "顺序已保存"
    }
    fun saveAiPrompt(prompt: String) = aiSettingsOperation("正在保存提示词") {
        aiSettings.savePrompt(prompt); publishSources(); "全局提示词已保存，仅影响之后的翻译请求"
    }

    fun pauseAi() = synchronized(aiControl) {
        if (!state.ai.running || aiCommitting) return@synchronized
        aiCancelled.set(true)
        aiRequestControl?.stop()
        state = state.copy(ai = state.ai.copy(stopping = true, message = "正在停止，保留已完成进度"))
        AiTaskService.pause()
        AiTaskService.update("正在停止，保留已完成进度")
    }

    fun cancelAi() = synchronized(aiControl) {
        if (aiCommitting) return@synchronized
        if (state.ai.running) {
            aiDiscarded.set(true); aiCancelled.set(true)
            aiRequestControl?.stop()
            runCatching { aiTaskStore.requestDiscard() }.onFailure { PersistentDiagnosticLog.error(TAG, "Save AI cancellation", it) }
            AiTaskService.pause()
            state = state.copy(ai = state.ai.copy(stopping = true, message = "正在取消并删除本次译文"))
        } else perform("取消翻译任务", preserveFailure = true, page = "ai-translation") {
            aiTaskStore.discard()
            AiTaskService.restorePaused(app, null)
            publish { it.copy(ai = it.ai.copy(task = null, recoveryIssue = false, progress = AiProgress(), failed = false,
                stopping = false, message = "任务已取消，本次未完成的译文已删除")) }
            "翻译任务已取消"
        }
    }

    fun generateAi(config: AiConfig, key: String, selection: CoverageRequest? = null) {
        if (state.busy || state.ai.hasPendingTask) return
        if (!config.missingOnly) { inspectAiEntries(null, false); return }
        if (!state.coverage.canGenerate(config)) {
            state = state.copy(ai = state.ai.copy(message = if (state.coverage.current) "所选范围没有可补译条目" else "请先检查汉化覆盖，再选择翻译范围"))
            return
        }
        val checkedFingerprint = state.coverage.fingerprint
        if (selection != null && (selection.fingerprint != checkedFingerprint || selection.report.entryIndex != state.coverage.report?.entryIndex)) {
            state = state.copy(ai = state.ai.copy(message = "检查结果已变化，请重新选择翻译条目"))
            return
        }
        synchronized(aiControl) { aiCancelled.set(false); aiDiscarded.set(false); aiCommitting = false }
        perform("生成 AI 汉化", preserveFailure = true, page = "ai-translation", foregroundAi = true) {
            runAiTask {
                check(!aiTaskStore.exists()) { "请先继续或取消已有翻译任务" }
                val source = translationSources.read().selected
                val independent = if (config.missingOnly) null else independentInput()
                val repository = com.example.limbuszhcn.update.TranslationRepository(translationCache)
                val reference = (if (source.isOfficial) repository.verifiedForLaunch(null)
                    else runCatching { repository.verifiedForLaunch(null) }.getOrNull())
                    ?.let { PreparedTranslation(it.outputDirectory, it.manifest) }
                val prepared = if (!config.missingOnly) null else if (source.isOfficial) reference else translationSources.prepare(source)
                val input = coverageInputs(source, translationStorage(), verifyContents = true, verified = reference)
                val recorded = coverageStore.read(input)
                check(recorded != null && !recorded.needsCheck && recorded.fingerprint == checkedFingerprint &&
                    input.fingerprint == checkedFingerprint && (config.missingOnly || recorded.independentReady)) {
                    "汉化或游戏文本已变化，请重新检查后再翻译"
                }
                val plan = selection?.let {
                    require(it.report.entryIndex == recorded.report.entryIndex && it.fingerprint == recorded.fingerprint) { "检查结果已变化，请重新选择" }
                    CoverageEntryIndex.plan(requireNotNull(it.report.entryIndex).file(translationCache), it, translationStorage(), config.validated().limit)
                }
                aiSettings.save(config, key); publishAiSettings(keySaved = key.isNotBlank()); stopGame()
                aiTaskStore.createForSelection(config, translationSources, prepared, reference, independent, translationStorage(), aiCancelled::get, plan)
            }.message
        }
    }

    fun inspectAiEntries(sourceId: String?, force: Boolean = false) {
        if (state.busy) {
            if (state.ai.library.sourceId != sourceId) state = state.copy(ai = state.ai.copy(library = AiLibraryState(
                sourceId = sourceId, error = "当前任务结束后，可读取此包的翻译条目")))
            return
        }
        perform("读取 AI 翻译条目", preserveFailure = true, page = "ai-entries") {
            publish { it.copy(ai = it.ai.copy(library = AiLibraryState(
                report = it.ai.library.report?.takeIf { report -> report.sourceId == sourceId }, loading = true, sourceId = sourceId))) }
            refreshAiLibrary(sourceId, force)
        }
    }
    private fun refreshAiLibrary(sourceId: String?, force: Boolean = false): String {
        val result = runCatching { AiEntryStore(translationCache).inspect(translationSources, translationStorage(), sourceId, force, progress = ::workProgress) }
        publish { it.copy(ai = it.ai.copy(library = it.ai.library.copy(loading = false, sourceId = sourceId,
            report = result.getOrNull() ?: it.ai.library.report?.takeIf { r -> r.sourceId == sourceId }, stale = result.isFailure,
            error = result.exceptionOrNull()?.userMessage()))) }
        if (result.isSuccess) publishSources()
        return result.fold({ "已读取 ${it.total} 条${it.language.displayName}文本" }, { it.userMessage() })
    }
    fun aiEntries(report: AiEntryReport, filter: AiEntryFilter, page: Int, cancel: android.os.CancellationSignal) =
        AiEntryStore(translationCache).entries(report, filter, page, cancel)

    fun launchForAiResources() {
        if (state.ai.hasPendingTask) return
        perform("下载游戏原文", page = "ai-entries",launchAction=StartAction.OriginalText) {
            val approved = gameCompatibility.requireApproved()
            prepareGame(); stopGame()
            installer().uninstallLatest()
            preparationPreferences.edit().remove("pending").apply()
            publish { it.copy(translation = null, resourcePreparation = null) }
            gameCompatibility.requireUnchanged(approved)
            stage("启动游戏下载原文", 2)
            receipt().beginLaunch(RunningBuild.code(app))
            runtime.launchGame()
            publishGameHandoff()
            "下载结束后返回 AI 翻译页，读取原文即可开始"
        }
    }

    fun generateAiEntries(config: AiConfig, key: String, request: AiEntryRequest) {
        if (state.busy || state.ai.settingsBusy || state.ai.hasPendingTask) return
        synchronized(aiControl) { aiCancelled.set(false); aiDiscarded.set(false); aiCommitting = false }
        perform("生成 AI 汉化", preserveFailure = true, page = "ai-translation", foregroundAi = true) {
            runAiTask {
                check(!aiTaskStore.exists()) { "请先继续或取消已有翻译任务" }
                val storage = translationStorage(); val library = AiEntryStore(translationCache)
                library.validate(request.report, translationSources, storage, true)
                val plan = library.plan(request, config.validated().limit)
                val existing = request.report.sourceId?.let { id -> requireNotNull(translationSources.read().sources.find { it.id == id && it.kind == "ai" }) }
                val source = existing ?: TranslationSource("global", "全局 AI 翻译", independent = true)
                val prepared = existing?.let(translationSources::prepare)
                val settings = config.copy(missingOnly = existing?.independent == false, includeMissing = true, includeReview = false).validated()
                val proof = if (existing == null) emptyMap() else AiTranslationReuse.collect(translationCache, existing,
                    requireNotNull(prepared), storage, aiCancelled::get, request.report.language)
                val identity = existing?.id?.removePrefix("ai-") ?: java.util.UUID.randomUUID().toString().replace("-", "")
                translationSources.read().requireSlot(existing)
                aiSettings.save(settings, key); publishAiSettings(keySaved = key.isNotBlank()); stopGame()
                aiTaskStore.create(settings, source, prepared, prepared, identityOverride = identity, committed = proof,
                    language = request.report.language.code, explicitPlan = plan)
            }.message
        }
    }
    fun deleteAiEntries(request: AiEntryRequest) {
        if (state.busy || state.ai.hasPendingTask) return
        perform("删除所选 AI 译文", preserveFailure = true, page = "ai-entries") {
            stopGame()
            val removed = AiEntryRemoval.remove(translationCache, translationSources, translationStorage(), request)
            publish { it.copy(translation = null, resourcePreparation = null) }
            publishSources("已删除 ${request.count} 条 AI 译文")
            if (removed) publish { it.copy(ai = it.ai.copy(library = AiLibraryState(error = "译文已全部删除，此汉化包已移除"))) }
            else refreshAiLibrary(request.report.sourceId)
            "已删除 ${request.count} 条 AI 译文"
        }
    }

    fun resumeAi() {
        if (state.busy || state.ai.settingsBusy || state.ai.running || state.ai.task == null) return
        synchronized(aiControl) { aiCancelled.set(false); aiDiscarded.set(false); aiCommitting = false }
        perform("继续 AI 翻译", preserveFailure = true, page = "ai-translation", foregroundAi = true) {
            runAiTask { stopGame(); aiTaskStore.forResume(translationSources, translationStorage(), aiCancelled::get) }.message
        }
    }

    private data class AiRunResult(val completed: Boolean, val message: String)
    private fun runAiTask(prepare: () -> AiTaskSnapshot): AiRunResult {
        val backgroundSession = AiTaskService.currentSession()
        val clock = android.os.SystemClock::elapsedRealtime
        val started = clock()
        var lastProgress = (aiTaskStore.latest()?.progress ?: AiProgress()).copy(sampledAt = started)
        AiTaskService.elapsed(lastProgress.elapsedMillis)
        publish { it.copy(ai = it.ai.copy(running = true, stopping = false, failed = false,
            progress = lastProgress, message = "正在读取已保存的任务")) }
        val control = synchronized(aiControl) { requireNotNull(aiRequestControl) }
        val network = AiNetworkGuard(app)
        try {
            if (aiCancelled.get()) throw java.util.concurrent.CancellationException()
            val preparedTask = prepare()
            val connection = aiSettings.connection()
            val nextPrice = runCatching { pricing.find(connection.config.endpoint, connection.config.model) }.getOrNull()
            var task = preparedTask.withConnection(connection.config, nextPrice).copy(phase = AiTaskPhase.Running, error = null, backgroundStopReason = null)
            task = aiTaskStore.write(task.copy(progress = task.progress.copy(
                elapsedMillis = lastProgress.elapsedAt(clock()), sampledAt = clock())))
            PersistentDiagnosticLog.info(TAG, "AI task scope=${task.scopeLabel} limit=${task.config.limit} resumed=${task.plan != null}")
            publish { it.copy(ai = it.ai.copy(task = task, progress = task.progress)) }
            var lastInputProgress = 0L
            val (prepared, reference) = aiTaskStore.inputs(task, { done, total ->
                val now = clock()
                if (done == 0 || done == total || now - lastInputProgress >= 200) {
                    lastInputProgress = now
                    val message = "读取已保存的汉化 $done/$total"
                    workProgress("读取已保存的汉化", done, total)
                    publish { it.copy(ai = it.ai.copy(message = if (it.ai.stopping) it.ai.message else message)) }
                }
            }, aiCancelled::get)
            val reusable = aiTaskStore.committed()
            task = aiTaskStore.write(task.copy(progress = task.progress.freezeAt(clock())))
            val client = AiTranslationClient(task.config, connection.key, AiHttpTransport { url, key, body ->
                network.post(url, key, body, control) { waiting ->
                    val message = waiting ?: "等待翻译结果"
                    val total = task.plan?.total ?: lastProgress.limit
                    workProgress(message, lastProgress.completed + lastProgress.reused, total)
                    publish { it.copy(ai = it.ai.copy(message = if (it.ai.stopping) it.ai.message else message)) }
                }
            })
            val result = AiTranslationJob(translationCache, translationStorage(), task.config,
                client, aiCancelled::get, clock) { progress ->
                lastProgress = progress
                val saved = aiTaskStore.latest()
                val plan = saved?.plan
                AiTaskService.elapsed(progress.elapsedMillis)
                if (plan != null) workProgress(progress.message, (progress.completed + progress.reused).coerceAtMost(plan.total), plan.total)
                else if (progress.totalFiles > 0) workProgress("核对翻译范围", progress.scannedFiles, progress.totalFiles)
                publish { it.copy(ai = it.ai.copy(task = saved, progress = progress,
                    message = if (it.ai.stopping) it.ai.message else progress.message)) }
            }.run(task.baseId, prepared, task.outputIdentity, reuse = reusable, reference = reference, session = aiTaskStore,
                price = nextPrice)
            synchronized(aiControl) {
                if (aiCancelled.get()) throw java.util.concurrent.CancellationException()
                aiCommitting = true
            }
            val applying = requireNotNull(aiTaskStore.read()).copy(phase = AiTaskPhase.Applying)
            publish { it.copy(ai = it.ai.copy(task = applying, stopping = true, message = "正在保存汉化包")) }
            val published = publishAiResult(translationSources, aiTaskStore, applying, result)
            runCatching { AiUsageStore(translationCache).save(result.progress) }
            aiTaskStore.discard()
            publish { it.copy(translation = null, resourcePreparation = null,
                ai = it.ai.copy(task = null, recoveryIssue = false, running = false, stopping = false, message = result.progress.message, progress = result.progress)) }
            val status = when (published) {
                AiPublication.Official -> "已使用新版零协，不需要 AI 补译"
                AiPublication.SeparateCopy -> "当前汉化已变更，任务结果已另存，未切换汉化"
                AiPublication.Unchanged -> "没有需要补译的文本，当前汉化已保留"
                AiPublication.Generated -> if (task.upstream) "已使用新版零协，沿用 ${result.carried} 条 AI 译文" else "AI 汉化已保存"
            }
            publishSources(status)
            if (task.explicitEntries && published == AiPublication.Generated) refreshAiLibrary("ai-${task.outputIdentity}")
            val report = refreshCoverageAfterTranslation(published == AiPublication.Generated || published == AiPublication.Official)
            val message = if (published == AiPublication.SeparateCopy) status else report?.let {
                "$status · 未覆盖 ${it.missing} · 待核对 ${it.review}"
            } ?: "$status；覆盖检查未完成，可稍后重查"
            PersistentDiagnosticLog.info(TAG, "AI completed selected=${task.plan?.total ?: result.progress.limit} translated=${result.progress.completed} reused=${result.progress.reused} remaining=${result.remaining} missing=${report?.missing} review=${report?.review}")
            publish { it.copy(ai = it.ai.copy(message = message)) }
            return AiRunResult(true, message)
        } catch (e: Exception) {
            val paused = e is java.util.concurrent.CancellationException
            val backgroundStop = backgroundSession?.backgroundStopReason
            val pauseMessage = backgroundSession?.failure?.takeIf { backgroundStop != null }
            if (!paused) PersistentDiagnosticLog.error(TAG, "AI task paused", e)
            val discarded = aiDiscarded.get()
            val saved = if (discarded) { aiTaskStore.discard(); null } else runCatching { (aiTaskStore.latest() ?: aiTaskStore.read())?.let {
                val progress = it.progress.takeIf { p -> p.sampledAt > 0 } ?: lastProgress
                aiTaskStore.write(it.copy(phase = AiTaskPhase.Paused, progress = progress.freezeAt(clock()),
                    error = pauseMessage ?: if (paused) null else e.userMessage(), backgroundStopReason = backgroundStop))
            } }.getOrNull()
            val message = if (discarded) "任务已取消，本次未完成的译文已删除" else pauseMessage ?: if (paused) "已暂停，可随时继续" else "翻译已暂停：${e.userMessage()}"
            publish { it.copy(ai = it.ai.copy(running = false,
                stopping = false, task = saved, recoveryIssue = saved == null && aiTaskStore.exists(),
                progress = saved?.progress ?: AiProgress(), failed = !paused && backgroundStop == null && !discarded, message = message)) }
            return AiRunResult(false, message)
        } finally {
            network.close()
            synchronized(aiControl) { aiCommitting = false }
            publish { it.copy(ai = it.ai.copy(running = false, stopping = false)) }
        }
    }

    private fun refreshCoverageAfterTranslation(activePackChanged: Boolean): CoverageReport? {
        coverageRequest.incrementAndGet()
        val previous = restoreCoverage(translationSources.read())
        if (!activePackChanged || previous.current) {
            publish { it.copy(coverage = previous) }
            return previous.report.takeIf { previous.current }
        }
        publish { it.copy(coverage = it.coverage.copy(loading = true, stale = true, error = null), stage = "正在核对翻译结果") }
        val result = runCatching {
            val source = translationSources.read().selected
            val storage = translationStorage()
            val checkId = coverageStore.beginCheck(source, requireNotNull(storage.textLanguage()).language)
            val base = if (source.isOfficial) {
                val extracted = com.example.limbuszhcn.update.TranslationRepository(translationCache).verifiedForLaunch(null)
                PreparedTranslation(extracted.outputDirectory, extracted.manifest)
            } else translationSources.prepare(source)
            val input = coverageInputs(source, storage, verifyContents = true, verified = base)
            val verified = coverageStore.verified(checkId, input)
            saveCoverage(storage, source, base, input, verified)
        }
        publish { current -> result.fold(
            { saved -> current.copy(coverage = CoverageState(report = saved.report, fingerprint = saved.fingerprint, language = saved.report.language)) },
            { current.copy(coverage = current.coverage.copy(loading = false, stale = true, error = "汉化已保存，覆盖检查未完成。请重新检查。")) }) }
        return result.getOrNull()?.report
    }

    fun undoAi(point: AiUndoPoint) = perform("撤回 AI 翻译", page = "ai-translation") {
        require(!state.ai.running) { "请先暂停翻译" }
        require(translationSources.read().undo == point) { "可撤回的改动已变化，请重新查看后确认" }
        stopGame()
        translationSources.undoGenerated(point)
        preparationPreferences.edit().remove("pending").apply()
        publish { it.copy(translation = null, resourcePreparation = null,
            ai = it.ai.copy(progress = AiProgress(), failed = false, message = "已撤回上次译文改动，下次启动使用恢复的汉化")) }
        publishSources("已恢复上次改动前的汉化")
        "已撤回上次译文改动"
    }

    private fun offerAiUpdate(source: TranslationSource, metadata: String, launchAfter: Boolean, force: Boolean = false): Boolean {
        val version = com.example.limbuszhcn.update.GitHubTranslationReleaseClient(RELEASE_URL).parseRelease(metadata).version
        if (!AiUpstreamUpdate.shouldOffer(source, version, aiUpdatePreferences.getLong("offeredVersion", 0), force)) return false
        val offer = AiUpstreamOffer(source.id, source.revision, version, source.officialVersion, metadata,
            aiSettings.config(), launchAfter)
        publish { it.copy(aiUpstreamOffer = offer) }
        return true
    }

    fun chooseAiUpdate(choice: AiUpdateChoice?) {
        if (state.busy || state.ai.settingsBusy) return
        val offer = state.aiUpstreamOffer ?: return
        state = state.copy(aiUpstreamOffer = null)
        aiUpdatePreferences.edit().putLong("offeredVersion",
            maxOf(offer.version, aiUpdatePreferences.getLong("offeredVersion", 0))).apply()
        if (choice == null) return
        val decision = AiUpstreamDecision(offer, choice)
        if (offer.launchAfter) launch(update = decision)
        else if (choice != AiUpdateChoice.Current) perform("更新汉化资源", page = "translation", foregroundAi = choice == AiUpdateChoice.Supplement) {
            stopGame()
            val message = applyAiUpdate(decision)
            val summary = prepareTranslation(installer({ offer.metadata }))
            if (translationSources.read().selected.isOfficial) check(summary.version == offer.version.toString()) { "零协新版未激活，请重新检查" }
            publish { it.copy(translation = if (summary.indexActivated) summary else null, resourcePreparation = summary.takeUnless { summary.indexActivated }) }
            message
        }
    }

    /** Download and validate first; no source is replaced until the chosen operation succeeds. */
    private fun applyAiUpdate(decision: AiUpstreamDecision): String {
        val offer = decision.offer
        val source = translationSources.read().selected
        AiUpstreamUpdate.requireCurrent(offer, source)
        if (decision.choice == AiUpdateChoice.Current) return "继续使用当前汉化"
        if (decision.choice == AiUpdateChoice.Supplement) {
            check(!aiTaskStore.exists()) { "请先继续或取消当前 AI 翻译任务" }
            require(aiSettings.hasKey()) { "请先在 AI 翻译中保存 API 设置" }
            AiUpstreamUpdate.supplementConfig(offer.config)
        }
        stage("更新都市零协会汉化", 1)
        val extracted = com.example.limbuszhcn.update.TranslationRepository(translationCache,
            releaseMetadata = { offer.metadata }, onProgress = { stage(it, 1) }).checkLatest(RELEASE_URL, null)
        check(extracted.manifest.requestedVersion == offer.version.toString()) { "汉化版本发生变化，请重新检查" }
        val base = PreparedTranslation(extracted.outputDirectory, extracted.manifest)
        if (decision.choice == AiUpdateChoice.Official) {
            translationSources.select("zero")
            publishSources("已更新都市零协会，旧 AI 包保留")
            return "已更新都市零协会"
        }
        val supplement = decision.choice == AiUpdateChoice.Supplement
        if (!supplement) synchronized(aiControl) { aiCancelled.set(false); aiDiscarded.set(false); aiCommitting = false }
        if (aiCancelled.get()) throw java.util.concurrent.CancellationException()
        val config = if (supplement) AiUpstreamUpdate.supplementConfig(offer.config) else AiConfig()
        publish { it.copy(aiPreparingLaunch = supplement,
            ai = it.ai.copy(running = true, failed = false, progress = AiProgress(), message = "正在核对已有 AI 译文")) }
        try {
            stage("复用已有 AI 译文", 1)
            val previous = translationSources.prepare(source)
            val reusable = AiTranslationReuse.collect(translationCache, source, previous, translationStorage(), aiCancelled::get)
            val identity = TranslationSources.availableAiIdentity(AiUpstreamUpdate.identity(source, offer.version, config), translationSources.read())
            if (supplement) {
                val outcome = runAiTask {
                    aiTaskStore.create(config, TranslationSources.OFFICIAL, base, base, identity, offer.version,
                        committed = reusable, upstream = true, language = requireNotNull(translationStorage().textLanguage()).language.code)
                }
                if (!outcome.completed) throw java.util.concurrent.CancellationException(outcome.message)
                return outcome.message
            }
            val result = AiTranslationJob(translationCache, translationStorage(), config,
                AiTranslationClient(config, if (supplement) aiSettings.key(config.endpoint) else ""), aiCancelled::get,
                android.os.SystemClock::elapsedRealtime) { progress ->
                publish { it.copy(ai = it.ai.copy(progress = progress, message = progress.message)) }
            }.run("zero", base, identity, reusable, reuseOnly = !supplement)
            if (aiCancelled.get()) throw java.util.concurrent.CancellationException("已取消本次启动")
            if (result.progress.completed + result.progress.reused > 0) {
                AiBaseSnapshots(translationCache).remember("ai-$identity", result.archive.sha256(), base)
                translationSources.addGenerated(result.archive, "zero", identity, "都市零协会 · AI 补全", offer.version,
                    language = requireNotNull(translationStorage().textLanguage()).language.code, aiEntryCount = result.aiEntryCount,
                    summary = result.changes?.copy(kind = AiChangeKind.Upstream))
            } else translationSources.select("zero")
            val message = "零协已更新 · 复用 ${result.progress.reused} 条 · 新译 ${result.progress.completed} 条 · 未覆盖 ${result.remaining} 条"
            publish { it.copy(translation = null, resourcePreparation = null,
                ai = it.ai.copy(progress = result.progress, message = message)) }
            publishSources(message)
            return message
        } catch (error: Exception) {
            val cancelled = error is java.util.concurrent.CancellationException
            publish { it.copy(ai = it.ai.copy(failed = !cancelled,
                message = if (cancelled) "已取消本次启动，已有汉化保留" else "更新未完成：${error.userMessage()}")) }
            throw error
        } finally {
            publish { it.copy(aiPreparingLaunch = false, ai = it.ai.copy(running = false)) }
        }
    }

    fun checkGameUpdate(force: Boolean = false) {
        if (state.gameUpdate.loading) return
        state = state.copy(gameUpdate = GameUpdateCatalog(state.gameUpdate.channels.mapValues { it.value.copy(loading = true) }))
        gameUpdates.forEach { (source, repository) -> versionWorker.execute {
            val result = runCatching { repository.refresh(force) }.getOrElse {
                repository.cached().copy(loading = false, issue = "此渠道暂未刷新")
            }
            publish { it.copy(gameUpdate = GameUpdateCatalog(it.gameUpdate.channels + (source to result))) }
        } }
    }

    fun selectGameSource(source: GameUpdateSource) {
        updatePreferences.edit().putString("preferred", source.key).apply()
        state = state.copy(preferredGameSource = source)
    }

    fun requestGameUpdates() {
        // A restored Compose screen may retain the previous process's handled request id.
        val request = nextUpdatesRequest(state)
        state = state.copy(updatesRequest = request, gameRequestedCheck = request)
        // The independent check already obtains a fresh Play signal on this route.
        if(!state.independent)checkGameUpdate(force = true)
    }

    fun openGoogleSettings() = perform("准备 Google 账号与付款", page = "google") {
        val virtualRuntime = runtime as? com.example.limbuszhcn.container.VirtualAppContainerRuntime
            ?: error("当前容器不支持 Google 账号设置")
        virtualRuntime.openGoogleSettings()
        "商店服务已启用，请在容器 Google 设置中登录账号"
    }

    fun checkGooglePayment(enable: Boolean = false) = perform(if (enable) "启用付款服务" else "检查付款设置", page = "google") {
        val result = runCatching {
            val virtual = runtime as? com.example.limbuszhcn.container.VirtualAppContainerRuntime
                ?: error("当前容器不支持 Google 账号设置")
            virtual.googlePaymentState(waitForRegistration = true)
        }
        publish { it.copy(googlePayment = result.getOrNull(), googlePaymentIssue = result.exceptionOrNull()?.userMessage()) }
        val payment = result.getOrThrow()
        if (!payment.registered) "Google 设备注册尚未完成，请检查网络后重试"
        else if (enable) "付款服务已启用"
        else "付款设置已检查"
    }

    private fun nextUpdatesRequest(value: LauncherUiState) =
        nextUiRequestId(value.updatesRequest, android.os.SystemClock.elapsedRealtimeNanos())

    fun refresh(preserveFailure: Boolean = false, automatic:Boolean=preserveFailure,opening:Boolean=false) = perform("正在检测游戏", allowPackageUpdate = true,
        page=if(automatic)"auto-check" else "status",preserveFailure = preserveFailure,
        launchAction=if(opening)StartAction.Check else null) {
        SourceActivation(translationCache).recover()
        publishSources()
        val (container, installed) = readGameStatus(displayOnly=true)
        val nativeIssue = if (installed != null) runCatching { gameCompatibility.requireApproved() }
            .exceptionOrNull()?.message ?: "" else ""
        val patch = installer()
        val selectedSource = translationSources.read().selected
        var active = if (SourceActivation(translationCache).owner() == selectedSource.id)
            runCatching { patch.activeInstallSummary() }.getOrNull()?.takeIf {
                selectedSource.isOfficial || it.version == "local-${selectedSource.revision}"
            } else null
        // A return from the explicit download mode prepares the cached translation without
        // terminating a potentially still-running resource download or starting another game.
        val preparation = if (preparationPreferences.getBoolean("pending", false) && container.gameImported &&
            translationSources.read().selected.isOfficial) {
            runCatching { prepareTranslation(patch, repair = true) }.getOrNull().also {
                active = patch.activeInstallSummary()
                if (active != null) preparationPreferences.edit().remove("pending").apply()
            }
        } else null
        val compatibility = DeviceCompatibility(app).report()
        val runtimeStatus = currentLaunchStatus()
        if (state.googlePayment != null) {
            val payment = runCatching { (runtime as? com.example.limbuszhcn.container.VirtualAppContainerRuntime)?.googlePaymentState() }
            publish { it.copy(googlePayment = payment.getOrNull(), googlePaymentIssue = payment.exceptionOrNull()?.userMessage()) }
        }
        val saved = runCatching {
            com.example.limbuszhcn.container.LocalContainerRuntime(app.filesDir.toPath().resolve("container-workspace")).compactSnapshots()
        }.getOrElse { error -> PersistentDiagnosticLog.warn(TAG, "Snapshot reuse skipped", error); 0L }
        if (saved > 0) PersistentDiagnosticLog.info(TAG, "Deduplicated committed APK snapshots savedBytes=$saved")
        publish {
            val detected=if(opening && !container.available)LaunchProblems.installation(
                android.os.SystemClock.elapsedRealtimeNanos(),it.desktopAvailability,it.independent) else null
            it.copy(translation = active, resourcePreparation = if (active != null) null else preparation ?: it.resourcePreparation,
            compatibility = compatibility, runtimeStatus = runtimeStatus,
            launchProblem=it.launchProblem ?: detected ?: LaunchProblems.interrupted(runtimeStatus,it.canResumeGame,
                System.currentTimeMillis(),HostLaunchHistory.lastGame(app)),
            canResumeGame = it.canResumeGame && !runtimeStatus.earlyGameExit,
            nativeCompatibilityIssue = nativeIssue.takeIf(String::isNotEmpty)) }
        container.message
    }

    private fun requireIdleGame() {
        check(!runtime.hasRunningGame()) { "请先结束游戏，收起画面不会退出游戏" }
        check(!com.example.limbuszhcn.automation.CruiseRecovery.unfinished(
            com.example.limbuszhcn.automation.CruiseService.snapshot(app))) { "请先结束当前巡航，再更改账号或游戏副本" }
        check(!state.onlineDownloading){"请等待游戏下载完成"}
        runtime.stopGame()
    }
    fun switchAccount(request:com.example.limbuszhcn.container.ProfileAction)=perform(if(request.remove!=null)"正在删除本机档案" else "正在切换账号",page="game-accounts") {
        requireIdleGame()
        val profiles=com.example.limbuszhcn.container.GameProfilesStore.open(app).change(request)
        publish { it.copy(accounts=profiles,canResumeGame=false) }
        if(request.remove!=null)"已删除本机档案" else "已保存账号档案"
    }

    fun deleteIndependent(version:Long)=perform("正在删除独立安装包",page="updates") {
        requireIdleGame()
        val current=runtime.status()
        check(current.importSource==com.lody.virtual.helper.compat.PrivateGameSource.SOURCE && current.importedVersionCode==version) {
            "运行方式已变化，未删除文件"
        }
        independentRemoval.remove(version)
        readGameStatus()
        publish {it.copy(nativeCompatibilityIssue=null,canResumeGame=false)}
        "已删除独立安装包，游戏资源和账号均已保留"
    }

    fun switchGameSource(independent: Boolean) = perform(
        if (independent) "同步独立游戏" else "切换为跟随系统", page = "updates") {
        check(!runtime.hasRunningGame()) { "请先退出游戏，避免中断当前进度" }
        if (independent) {
            stage("正在校验本机游戏与资源分包")
            val desktop = privateGame.copySource()
            privateGame.import(runtime, desktop.splitApkPaths, desktop.versionCode, fromDesktop = true)
        } else privateGame.switchToDesktop(runtime)
        finishSourceChange()
    }

    private fun finishSourceChange(): String {
        val (container, _) = readGameStatus()
        check(container.gameImported && !container.requiresInstalledGameResync) { "游戏注册未完成，已保留数据，请重新同步" }
        gameCompatibility.requireApproved()
        publish { it.copy(nativeCompatibilityIssue = null) }
        return if (container.importSource == "installed") "已切换为跟随系统" else "独立游戏已就绪，桌面原版未改动"
    }

    private fun independentTarget(): IndependentTarget {
        val (current, _) = readGameStatus()
        val desktop = if (current.importSource == com.lody.virtual.helper.compat.PrivateGameSource.SOURCE) null
            else try {
                AndroidInstalledGameImporter.installedVersionCode(app.packageManager)
            } catch (_: android.content.pm.PackageManager.NameNotFoundException) { null }
        return checkNotNull(IndependentTarget.resolve(current,desktop)) { "游戏运行方式已变化，请重新检测" }
    }

    fun checkIndependentGame() = perform("检查独立游戏版本", page = "updates") {
        val target = independentTarget()
        checkedTarget = null
        val refresh = state.onlineGame != null || state.onlineIssue != null
        publish { it.copy(onlineGame = null, alternateGame = null, onlineIssue = null) }
        val bundled = runCatching { app.assets.open(SplitGameSource.ASSET).bufferedReader().use { it.readText() } }.getOrNull()
        val result = try {
            val code = target.current
            val report = IndependentChannel.check(code, refresh, bundled)
            if(target.creating && report.latest.code < (target.installed ?: 0L))
                throw com.example.limbuszhcn.update.GameSourcesUnavailable(
                    "可用安装包低于原有版本，已保留游戏数据。请稍后重查或导入同版及以上的原版。",report.archive)
            val source = if(target.creating) null else privateGame.selected()?.takeIf { it.version == code }
            if (target.creating) report.copy(offers=report.offers.filter(target::accepts))
            else if (source == null) report else report.withLocalCopies(code,
                (listOf(source.base) + source.paths).map { java.io.File(it).toPath() })
        } catch (error: IllegalStateException) {
            val fallback=(error as? com.example.limbuszhcn.update.GameSourcesUnavailable)?.archive
            publish { it.copy(onlineIssue = error.message, alternateGame = fallback) }
            return@perform "暂时无法检查独立副本，请稍后重试"
        }
        checkedTarget = target
        publish { it.copy(onlineGame = result) }
        if(result.behindPublication) "已核对商店和下载源" else "独立游戏版本检查完成"
    }

    fun downloadIndependentGame(selected: GameOffer) {
        val target = checkedTarget ?: return
        val offer = state.onlineGame?.updateFor(target.current, selected)?.takeIf(target::accepts) ?: return
        if (state.busy || target!=IndependentTarget.resolve(state.container,state.desktopVersion)) return
        cancelDownload.set(false)
        perform("下载独立游戏", page = "updates") {
            check(target == independentTarget()) { "游戏版本或运行方式已变化，请重新检查" }
            publish { it.copy(onlineDownloading = true) }
            try {
                val prepared = packageUpdates.prepareOnline(offer, target.current,
                    cancelDownload::get, { done, total ->
                        workProgress(if (offer.incremental) "增量下载 · MiB" else "下载游戏本体 · MiB", done, total)
                    }, { stage(it) })
                preparedUpdate = prepared.copy(onlineTarget=target)
                publish { it.copy(gameInstallReview = prepared.review) }
                "已验证原版签名与分包，请确认更新独立副本"
            } finally {
                publish { it.copy(onlineDownloading = false) }
            }
        }
    }

    fun cancelIndependentDownload() { if (state.onlineDownloading) cancelDownload.set(true) }

    fun preparePackageUpdate(uris: List<Uri>, independent: Boolean = false) {
        if (uris.isEmpty()) return
        state = state.copy(updatesRequest = nextUpdatesRequest(state))
        perform("读取安装包", page = "updates") {
            val prepared = packageUpdates.prepare(uris, independent, runtime.status().importedVersionCode) { stage(it) }
            preparedUpdate = prepared
            publish { it.copy(gameInstallReview = prepared.review) }
            if (independent) "安装包已校验，请确认导入独立副本" else "安装包已校验，请确认后交给系统安装"
        }
    }

    fun installPackageUpdate() {
        // Capture only what the confirmation button disclosed at click time.
        val confirmedExit = state.canResumeGame && state.gameInstallReview?.independent == true
        perform("准备游戏文件", allowPackageUpdate = true, page = "updates") {
            val local = preparedUpdate?.takeIf { it.review.independent }
            if (local != null) {
                check(!packageUpdates.hasSession()) { "请先完成待处理的系统安装" }
                if(local.onlineTarget!=null && local.onlineTarget!=independentTarget()) {
                    preparedUpdate=null
                    publish { it.copy(gameInstallReview=null,onlineGame=null) }
                    packageUpdates.clearStaging()
                    error("当前游戏已变化，请重新检查本体更新")
                }
                if (runtime.hasRunningGame()) {
                    check(confirmedExit) { "游戏刚刚启动，请重新确认后再更新" }
                    stopGame()
                    check(!runtime.hasRunningGame()) { "游戏正在退出，请稍后重试" }
                }
                preparedUpdate = null
                publish { it.copy(gameInstallReview = null) }
                try {
                    stage("正在导入并校验独立副本")
                    privateGame.import(runtime, local.apks.map { it.toString() }, local.review.code)
                    return@perform finishSourceChange()
                } finally { packageUpdates.clearStaging() }
            }
            require(app.packageManager.canRequestPackageInstalls()) { "请在系统设置中允许 BYBUS 安装应用" }
            stopGame()
            if (packageUpdates.hasSession()) packageUpdates.resume()
            else {
                val prepared = requireNotNull(preparedUpdate) { "请重新选择安装包" }
                // From this point a failure requires reselecting; no stale review may reference deleted staging files.
                preparedUpdate = null
                publish { it.copy(gameInstallReview = null) }
                try { packageUpdates.commit(prepared) }
                catch (error: Exception) { packageUpdates.clearStaging(); throw error }
            }
            publish { it.copy(gameInstallPending = true) }
            "请完成系统安装确认，游戏资源会保留"
        }
    }

    fun cancelPackageUpdate() = perform("取消安装", allowPackageUpdate = true, page = "updates") {
        packageUpdates.cancel()
        preparedUpdate = null
        publish { it.copy(gameInstallReview = null, gameInstallPending = false, gameInstallConfirmation = null) }
        "已取消，原游戏和资源未删除"
    }

    fun installationResult(intent: Intent) {
        if (!packageUpdates.accepts(intent)) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val confirmation = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            state = state.copy(gameInstallPending = true, gameInstallConfirmation = confirmation,
                updatesRequest = nextUpdatesRequest(state))
            return
        }
        worker.execute {
            val result = runCatching {
                com.example.limbuszhcn.storage.OperationLock.run(app.filesDir.toPath()) {
                    packageUpdates.finish()
                    readGameStatus()
                }
            }
            preparedUpdate = null
            publish { it.copy(gameInstallPending = false, gameInstallReview = null, gameInstallConfirmation = null,
                failed = status !in setOf(PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED) || result.isFailure,
                message = if (status == PackageInstaller.STATUS_SUCCESS && result.isSuccess)
                    "系统安装完成，下次启动会同步游戏并保留已有资源"
                else when (status) {
                    PackageInstaller.STATUS_FAILURE_ABORTED -> "已取消安装，已有资源保留"
                    PackageInstaller.STATUS_FAILURE_STORAGE -> "可用空间不足，请释放空间后重新选择安装包"
                    PackageInstaller.STATUS_FAILURE_CONFLICT -> "与已安装的游戏冲突，请核对安装包签名和版本"
                    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "此安装包与当前设备不兼容"
                    PackageInstaller.STATUS_FAILURE_BLOCKED -> "系统阻止了安装，请检查安装权限"
                    PackageInstaller.STATUS_FAILURE_INVALID -> "安装包未通过系统校验，请重新获取完整包"
                    else -> "系统安装未完成，请重新选择文件；已有资源保留"
                },
                updatesRequest = nextUpdatesRequest(it)) }
        }
    }

    fun installConfirmationOpened() { state = state.copy(gameInstallConfirmation = null) }

    private fun prepareGame(force: Boolean = false) {
        stage("检查已安装游戏", 0)
        val (current, installed) = readGameStatus()
        check(current.available) { current.message }
        if (current.importSource == com.lody.virtual.helper.compat.PrivateGameSource.SOURCE) {
            if (!force && current.gameImported && !current.requiresInstalledGameResync) return
            val files = requireNotNull(privateGame.selected()) { "请重新导入游戏" }
            privateGame.import(runtime, listOf(files.base) + files.paths, files.version)
            readGameStatus()
            return
        }
        requireNotNull(installed) { current.message }
        if (!force && current.gameImported && current.importedVersionCode == installed &&
            !current.requiresInstalledGameResync) return
        stage("同步游戏，保留已有数据", 0)
        val imported = AndroidInstalledGameImporter(app.packageManager, File(app.filesDir, "container-imports")).copyInstalledGame()
        runtime.importGame(GameImportRequest(imported.splitApkPaths, imported.versionCode, "installed"))
        readGameStatus()
    }

    private fun receipt() = com.example.limbuszhcn.container.RuntimeReceipt(app.filesDir.toPath().resolve("translation-cache/translation-index"))

    private fun currentLaunchStatus() = receipt().status(readGameExitCodes = { pid, start, end ->
        readGameExitCodes(app, pid, start, end)
    }) { pid ->
        SystemStartupDiagnostics.gameProcessExit(app, pid)
    }

    // Activity.onResume acknowledges delivery only. A rapidly exiting process can
    // report that callback and leave the launcher in the foreground before we return.
    private fun publishGameHandoff() {
        val (canResume, status) = com.example.limbuszhcn.container.confirmGameHandoff(
            ::currentLaunchStatus, runtime::hasRunningGame, { Thread.sleep(350) }
        )
        publish { it.copy(canResumeGame = canResume, runtimeStatus = status) }
        if (!canResume && status.launchInterrupted) {
            throw IllegalStateException(status.issue ?: status.result)
        }
    }

    private fun stopGame() {
        runtime.stopGame()
        publish { it.copy(canResumeGame = false) }
    }

    fun dismissRootImportOffer() {
        val reminder = com.example.limbuszhcn.migration.RootImportReminder
        app.getSharedPreferences(reminder.PREFS, 0).edit().putBoolean(reminder.HANDLED, true).apply()
        state = state.copy(rootImportOffer = false)
    }

    fun continueRootLaunch() {
        if (state.busy || !state.rootImportOffer) return
        dismissRootImportOffer()
        launch()
    }

    fun launch(prepareResources: Boolean = false, update: AiUpstreamDecision? = null) {
        if (state.rootImportOffer) return
        // A Play/DNS outage must not stall the existing translation/launch path.
        checkGameUpdate(force = true)
        perform("准备启动", foregroundAi = update?.choice == AiUpdateChoice.Supplement,launchAction=StartAction.Retry) {
            stage("检查游戏进程", 0)
            if ((update == null || update.choice == AiUpdateChoice.Current) && runtime.resumeGameIfRunning()) {
                publish { it.copy(canResumeGame = true) }
                return@perform "已返回游戏"
            }
            publish { it.copy(canResumeGame = false) }
            val rootReminder = com.example.limbuszhcn.migration.RootImportReminder
            if (update == null && rootReminder.shouldOffer(
                    app.getSharedPreferences(rootReminder.PREFS, 0).getBoolean(rootReminder.HANDLED, false),
                    com.example.limbuszhcn.migration.RootResourcePaths.findSu() != null, false)) {
                publish { it.copy(rootImportOffer = true) }
                return@perform "可先导入原版已下载的资源"
            }
            stage("检查游戏兼容性", 0)
            val localCandidate = com.example.limbuszhcn.update.TranslationRepository(
                app.filesDir.toPath().resolve("translation-cache")).hasLaunchCandidate()
            val selectedSource = translationSources.read().selected
            if (update != null) AiUpstreamUpdate.requireCurrent(update.offer, selectedSource)
            val followsOfficial = selectedSource.kind == "ai" && !selectedSource.independent && (selectedSource.baseId == null || selectedSource.baseId == "zero")
            val metadata = if (update == null && (selectedSource.isOfficial || followsOfficial))
                releaseCheck.start(when {
                    selectedSource.kind=="ai" -> 4_000
                    !localCandidate -> 15_000
                    state.translation?.indexActivated==true && !prepareResources -> 500
                    else -> 4_000
                }) else null
            if (update == null && followsOfficial) {
                val latest = runCatching { requireNotNull(metadata).await() }.getOrElse { error ->
                    if (error is java.util.concurrent.CancellationException) throw error
                    PersistentDiagnosticLog.warn(TAG, "AI upstream notice unavailable; verify selected local pack", error)
                    null
                }
                val offered = latest != null && runCatching { offerAiUpdate(selectedSource, latest, launchAfter = true) }.getOrElse { error ->
                    PersistentDiagnosticLog.warn(TAG, "Invalid AI upstream notice; verify selected local pack", error); false
                }
                if (offered)
                    return@perform "发现零协更新，请选择本次使用的汉化"
            }
            val approvedBuild = measureStartup("compatibility") { gameCompatibility.requireApproved(onProgress = ::workProgress) }
            measureStartup("game_sync") { prepareGame() }
            measureStartup("stop_previous_game") { stopGame() }
            if (selectedSource.kind == "local" && selectedSource.updateLink?.due(System.currentTimeMillis()) == true) {
                try { checkLocalUpdate(selectedSource) }
                catch (error: Exception) {
                    if (error is java.util.concurrent.CancellationException) throw error
                    publishSources("本次更新检查未完成，继续使用已保存的汉化包")
                }
            }
            val updateMessage = update?.let(::applyAiUpdate)
            val patch = installer({ update?.offer?.metadata ?: metadata?.await() ?: error("本地汉化不请求零协更新") }) { stage(it, 1) }
            stage("校验汉化文件", 1)
            val summary = prepareTranslation(patch)
            if (update != null && update.choice != AiUpdateChoice.Current && translationSources.read().selected.isOfficial)
                check(summary.version == update.offer.version.toString()) { "零协新版未激活，请重新检查" }
            val active = if (summary.indexActivated) summary else patch.activeInstallSummary()
            val mode = translationLaunchMode(active, prepareResources)
            publish { it.copy(translation = active, resourcePreparation = summary.takeIf { active == null }) }
            if (mode == TranslationLaunchMode.NeedsResources) {
                preparationPreferences.edit().putBoolean("pending", true).apply()
                publish { it.copy(resourcePreparationRequest = nextUiRequestId(it.resourcePreparationRequest,
                    android.os.SystemClock.elapsedRealtimeNanos())) }
                return@perform "汉化资源未通过校验，请重新检查"
            }
            if (mode == TranslationLaunchMode.Localized) preparationPreferences.edit().remove("pending").apply()
            else preparationPreferences.edit().putBoolean("pending", true).apply()
            stage("启动容器内游戏", 2)
            gameCompatibility.requireUnchanged(approvedBuild)
            receipt().beginLaunch(RunningBuild.code(app))
            val runtimeStatus = receipt().status()
            publish { it.copy(runtimeStatus = runtimeStatus) }
            measureStartup("container_launch") { runtime.launchGame() }
            publishGameHandoff()
            "${updateMessage ?: summary.description()}，已交给游戏启动"
        }
    }

    fun updateTranslation() = perform("校验与更新汉化资源", page = "translation") {
        val source = translationSources.read().selected
        if (source.kind == "local" && source.updateLink != null) {
            stopGame()
            return@perform checkLocalUpdate(source)
        }
        if (source.kind == "ai") {
            if (source.independent || source.baseId != null && source.baseId != "zero") return@perform "此包保存在本地，可在 AI 翻译中管理条目和继续翻译"
            if (offerAiUpdate(source, github.releaseForManualCheck(), launchAfter = false, force = true))
                return@perform "请选择更新后的汉化方式"
            return@perform "零协暂无更新，可在 AI 翻译中继续补译"
        }
        require(readGameStatus().first.gameImported) { "请先启动一次游戏以准备容器" }
        stopGame()
        val patch = installer(metadata = github::releaseForManualCheck) { stage(it) }
        val summary = prepareTranslation(patch, allowCached = false)
        val active = if (summary.indexActivated) summary else patch.activeInstallSummary()
        publish { it.copy(translation = active) }
        check(active?.version == summary.version) { "汉化尚未生效，仍在使用 ${active?.version ?: "本地版本"}" }
        "当前汉化 · ${summary.version}"
    }

    fun repair() = perform("正在修复", page = "repair") {
        fun progress(step: Int, text: String) {
            stage(text)
            publish { it.copy(repair = RepairState(RepairPhase.Running, step, text)) }
        }
        val result = runCatching {
            progress(0, "正在重新同步游戏")
            stopGame()
            prepareGame(force = true)
            progress(1, "正在校验中文字体")
            com.lody.virtual.helper.compat.LimbusTranslationAssets.prepare(app)
            progress(2, "正在重建汉化文件")
            val patch = installer(onProgress = { progress(2, it) })
            val summary = prepareTranslation(patch, repair = true)
            check(summary.liveResourcesReady) { "汉化文件尚未准备完成，请联网后重试" }
            preparationPreferences.edit().remove("pending").apply()
            val active = patch.activeInstallSummary()
            publish { it.copy(translation = active, resourcePreparation = null) }
            "文件修复完成，回到首页启动游戏即可检查效果。"
        }
        publish { it.copy(repair = RepairState(
            if (result.isSuccess) RepairPhase.Complete else RepairPhase.Failed,
            if (result.isSuccess) 3 else it.repair.step,
            result.getOrElse { error -> error.userMessage() })) }
        result.getOrThrow()
    }

    fun clearGameResources() = perform("正在清除游戏资源", page = "clear-data") {
        val result = runCatching {
            publish { it.copy(clearing = DataClearState(running = true)) }
            check(readGameStatus().first.available) { "容器暂不可用，请稍后重试" }
            stopGame()
            installer().uninstallLatest()
            preparationPreferences.edit().remove("pending").apply()
            publish { it.copy(translation = null, resourcePreparation = null, repair = RepairState()) }
            val cleared = runtime.storage().clearDownloadedResources()
            coverageStore.resourcesReplaced()
            if (cleared.files == 0L) "没有需要清除的游戏资源。"
            else "游戏资源已清除，释放 ${formatResourceBytes(cleared.bytes)}。下次进入游戏需要重新下载。"
        }
        publish { it.copy(clearing = DataClearState(failed = result.isFailure,
            message = result.getOrElse { error -> "清理未完成：${error.userMessage()}。可以重试，账号未清除。" })) }
        result.getOrThrow()
    }

    fun exportDiagnostics() = perform("正在生成诊断包", allowPackageUpdate = true) {
        // An explicit new export must describe the latest failure, not a stale picker retry.
        runCatching { diagnosticExport.complete() }.onFailure { diagnosticExport.discardMarker() }
        val archive = DebugLogExporter(app).export(readGameStatus().first, installer().activeInstallSummary())
            .also { diagnosticExport.begin(it.toPath()) }
        publish { it.copy(exportRequest = archive) }
        "诊断包已生成，请选择保存位置"
    }

    fun exportPickerOpened() { state = state.copy(exportRequest = null) }

    fun saveDiagnostics(destination: Uri?) {
        if (exportSaveQueued) return
        val selected = runCatching {
            destination?.let {
                runCatching { app.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            }
            // Persist the result before queuing: startup recovery must not swallow it.
            diagnosticExport.selected(destination?.toString())
        }
        if (selected.isFailure) {
            destination?.let { releaseDiagnosticGrant(it) }
            runCatching { diagnosticExport.discardMarker() }
            showError(requireNotNull(selected.exceptionOrNull()))
            return
        }
        queueDiagnosticSave()
    }

    fun exportPickerFailed(error: Throwable) {
        state = state.copy(exportRequest = null)
        // Keep the archive so a later tap can retry the picker.
        showError(error)
    }

    private fun queueDiagnosticSave(recovering: Boolean = false) {
        if (!recovering) {
            exportSaveQueued = true
            state = state.copy(busy = true, stage = "正在保存诊断包", failed = false)
        }
        worker.execute {
            val result = runCatching {
                com.example.limbuszhcn.storage.OperationLock.run(app.filesDir.toPath()) {
                    val pending = diagnosticExport.read() ?: return@run null
                    if (!pending.cancelled && pending.destination == null) return@run null
                    publish { it.copy(busy = true, stage = diagnosticExportStage(pending.cancelled)) }
                    if (pending.cancelled) {
                        diagnosticExport.complete()
                        "已取消导出诊断包"
                    } else {
                        val uri = Uri.parse(requireNotNull(pending.destination))
                        try {
                            app.contentResolver.openOutputStream(uri, "wt").use { output ->
                                requireNotNull(output) { "无法打开所选保存位置，请重新导出" }
                                pending.archive.toFile().inputStream().use { it.copyTo(output) }
                            }
                            diagnosticExport.complete()
                            "诊断包已保存"
                        } finally {
                            // A failed save returns to the picker too; do not retain
                            // write access to a destination that is no longer recorded.
                            releaseDiagnosticGrant(uri)
                        }
                    }
                }
            }
            result.exceptionOrNull()?.let {
                PersistentDiagnosticLog.error(TAG, "Save diagnostics", it)
                runCatching { diagnosticExport.retry() }.onFailure { diagnosticExport.discardMarker() }
            }
            publish {
                exportSaveQueued = false
                if (result.isSuccess && result.getOrNull() == null) it
                else it.copy(busy = false, failed = result.isFailure,
                    message = result.getOrElse { error -> error.userMessage() }.orEmpty())
            }
        }
    }

    private fun releaseDiagnosticGrant(uri: Uri) {
        runCatching { app.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
    }

    fun showError(error: Throwable) { state = state.copy(failed = true, message = error.userMessage(),
        networkFailure = NetworkPartner.connectionFailed(error)) }

    private class PendingAiTaskAction(val id: String, val resume: Boolean) {
        var loaded = false
        var saved: AiTaskSnapshot? = null
    }
    private var pendingAiTaskAction: PendingAiTaskAction? = null

    fun requestAiTask(cancelSession: String? = null, resumeTaskId: String? = null, cancelTaskId: String? = null) {
        val prompt = cancelSession?.takeIf { it == AiTaskService.activeSessionId() && !aiCommitting }
            ?.let { AiCancelPrompt(it, state.ai.task?.id) }
        state = state.copy(aiTaskRequest = nextUiRequestId(state.aiTaskRequest, android.os.SystemClock.elapsedRealtimeNanos()),
            aiCancelPrompt = prompt)
        val savedId = resumeTaskId ?: cancelTaskId ?: return
        if (state.ai.running || AiTaskService.hasActiveTask()) return
        val action = PendingAiTaskAction(savedId, resumeTaskId != null)
        pendingAiTaskAction = action
        // Runs after startup recovery; a cold Activity must not race the durable task read.
        worker.execute {
            val saved = runCatching { aiTaskStore.latest() ?: aiTaskStore.read() }.getOrNull()
            main.post {
                if (pendingAiTaskAction !== action) return@post
                action.saved = saved; action.loaded = true
                deliverPendingAiTaskAction()
            }
        }
    }

    private fun deliverPendingAiTaskAction() {
        val action = pendingAiTaskAction ?: return
        if (!action.loaded || state.busy || state.ai.settingsBusy) return
        pendingAiTaskAction = null
        val busy = state.ai.running || AiTaskService.hasActiveTask()
        if (!canActOnPausedTask(action.id, action.saved, busy) || !canActOnPausedTask(action.id, state.ai.task, busy)) return
        if (action.resume) resumeAi()
        else state = state.copy(aiCancelPrompt = AiCancelPrompt("", action.id))
    }

    fun dismissAiCancellation() { state = state.copy(aiCancelPrompt = null) }
    fun confirmAiCancellation() = synchronized(aiControl) {
        val prompt = state.aiCancelPrompt ?: return@synchronized
        dismissAiCancellation()
        if (prompt.matches(AiTaskService.activeSessionId(), state.ai.task?.id)) cancelAi()
    }

    companion object {
        @Volatile private var instance: LaunchCoordinator? = null
        fun get(application: Application): LaunchCoordinator = instance ?: synchronized(this) {
            instance ?: LaunchCoordinator(application).also { instance = it }
        }
        private const val TAG = "LimbusLauncher"
        private const val RELEASE_URL = "https://api.github.com/repos/LocalizeLimbusCompany/LocalizeLimbusCompany/releases/latest"
    }
}

private fun PatchInstallSummary.description(): String = when {
    liveResourcesReady -> "汉化文件已准备，游戏加载文本时自动应用"
    indexActivated && reusedIndex -> "汉化 $version 已校验，复用现有索引"
    indexActivated -> "汉化 $version 索引已保存，有效资源 $availableSourceFiles/$candidateSourceFiles"
    previousIndexPreserved -> "${pendingReason ?: "资源尚未完整"}；继续使用现有汉化"
    startupIndexAvailable -> "启动页索引可用，完整汉化包仍需校验"
    else -> "汉化包尚未准备完成，请重新检查"
}

private fun Throwable.updateFailureLabel(): String = when (this) {
    is com.example.limbuszhcn.tracking.ProjectFetchException -> when (issue) {
        com.example.limbuszhcn.tracking.ProjectIssue.RateLimited -> "GitHub 限流等待中"
        com.example.limbuszhcn.tracking.ProjectIssue.InvalidData -> "汉化发布信息格式异常"
        else -> "更新连接失败"
    }
    is java.io.InterruptedIOException -> "更新检查超时"
    is com.example.limbuszhcn.update.TranslationProtocolException -> "汉化发布信息格式异常"
    is com.example.limbuszhcn.update.DownloadValidationException -> "汉化包校验失败"
    is com.example.limbuszhcn.update.ArchiveValidationException -> "汉化包内容无效"
    is java.nio.file.FileSystemException -> "汉化文件读写失败"
    is java.io.IOException -> "更新连接失败"
    else -> "汉化更新未完成"
}
