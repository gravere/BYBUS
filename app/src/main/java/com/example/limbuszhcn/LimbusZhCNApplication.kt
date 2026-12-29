package com.example.limbuszhcn

import com.example.limbuszhcn.mods.LocalModQaFlags

import com.example.limbuszhcn.container.ContainerEngineHealth
import android.app.Notification
import android.app.Application
import com.example.limbuszhcn.mods.ModLaunchGate
import com.example.limbuszhcn.mods.ExtensionGate
import com.example.limbuszhcn.mods.GameMusicSlot
import android.content.Context
import android.os.Build
import android.os.Process
import com.lody.virtual.client.core.SettingConfig
import com.lody.virtual.client.core.VirtualCore
import com.lody.virtual.helper.compat.NotificationChannelCompat
import java.io.File

/**
 * 初始化汉化器宿主进程及 VirtualApp 容器运行时。
 *
 * 主进程、容器服务进程和虚拟应用进程都会创建该 Application，因此初始化逻辑必须可重复执行。
 */
class LimbusZhCNApplication : Application() {
    /**
     * 在各进程创建早期启动 VirtualApp，使后续组件能够安全访问虚拟包管理服务。
     *
     * @param base Android 为当前进程提供的基础上下文
     */
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        RunningBuild.code(base)
        // 在 VirtualApp 初始化前安装持久日志，才能保留 vivo 等系统在启动早期杀进程时的现场。
        PersistentDiagnosticLog.install(base)
        SystemStartupDiagnostics.checkpoint(base, SystemStartupDiagnostics.Phase.ATTACH)
        PersistentDiagnosticLog.info(
            TAG,
            "attachBaseContext pid=${Process.myPid()} process=${base.getProcessNameForLog()} package=$packageName"
        )
        invalidateStaleGmsChimeraConfig(base)
        runCatching {
            VirtualCore.get().startup(this, LimbusVirtualConfig(packageName))
            PersistentDiagnosticLog.info(TAG, "VirtualCore.startup success pid=${Process.myPid()}")
        }.onFailure { error ->
            ContainerEngineHealth.failure = "容器启动失败: ${error.javaClass.simpleName}"
            PersistentDiagnosticLog.error(TAG, "VirtualApp startup failed", error)
        }
    }

    private fun invalidateStaleGmsChimeraConfig(context: Context) {
        runCatching {
            val hostApk = File(context.applicationInfo.sourceDir)
            val config = File(
                context.applicationInfo.dataDir,
                "virtual/data/user_de/0/com.google.android.gms/app_chimera/current_config.fb"
            )
            if (config.isFile && config.lastModified() < hostApk.lastModified()) {
                val deleted = config.delete()
                PersistentDiagnosticLog.info(
                    TAG,
                    "Invalidated stale virtual GMS Chimera config deleted=$deleted " +
                        "configMtime=${config.lastModified()} hostApkMtime=${hostApk.lastModified()}"
                )
            }
        }.onFailure { error ->
            PersistentDiagnosticLog.warn(TAG, "Unable to invalidate stale virtual GMS Chimera config", error)
        }
    }

    /**
     * 完成 VirtualApp 的进程级初始化，并记录当前进程便于真机诊断。
     */
    override fun onCreate() {
        super.onCreate()
        PersistentDiagnosticLog.info(
            TAG,
            "Application.onCreate pid=${Process.myPid()} process=${getProcessNameForLog()} package=$packageName"
        )
        runCatching {
            VirtualCore.get().initialize(object : VirtualCore.VirtualInitializer() {})
            check(VirtualCore.get().isStartup) { "VirtualCore startup incomplete" }
            ContainerEngineHealth.initialized = true
            ContainerEngineHealth.failure = null
            PersistentDiagnosticLog.info(TAG, "VirtualCore.initialize success pid=${Process.myPid()}")
        }.onFailure { error ->
            ContainerEngineHealth.initialized = false
            ContainerEngineHealth.failure = "容器初始化失败: ${error.javaClass.simpleName}"
            PersistentDiagnosticLog.error(TAG, "VirtualApp initialize failed", error)
        }
    }

    private class LimbusVirtualConfig(
        private val hostPackageName: String
    ) : SettingConfig() {
        private var notices: com.example.limbuszhcn.translation.NoticeRuntime? = null
        private var liveTranslation: com.example.limbuszhcn.container.LiveResourceTranslator? = null
        @Volatile private var mods: com.example.limbuszhcn.mods.ModLiveGuest? = null
        private val titleMusic by lazy {
            com.example.limbuszhcn.mods.LobbyMusicStore(
                VirtualCore.get().context.filesDir.toPath().resolve(com.example.limbuszhcn.mods.GameMusicSlot.TITLE.directory))
        }
        private val lobbyMusic by lazy {
            com.example.limbuszhcn.mods.LobbyMusicStore(
                VirtualCore.get().context.filesDir.toPath().resolve(com.example.limbuszhcn.mods.GameMusicSlot.LOBBY.directory))
        }

        @Volatile private var titleEnabled = false
        @Volatile private var lobbyEnabled = false
        private fun musicOn() = ExtensionGate.MUSIC.enabled(VirtualCore.get().context.filesDir.toPath())
        override fun hasLimbusAppearances(): Boolean = mods?.hasAppearances==true
        override fun hasLimbusModResources(): Boolean = mods != null || titleEnabled || lobbyEnabled
        override fun resolveLimbusModResource(path: String, kind: String): String? =
            when(kind) {
                "appearance-cache" -> mods?.resolveAppearance(path)
                "cache-read" -> if (BuildConfig.LOCAL_CACHE_OVERLAY) mods?.resolveCacheRead(path) else null
                "bank" -> mods?.resolveVoiceBank(path)
                "voice-qa-selection-v2" -> if (LocalModQaFlags.voice) mods?.voiceQaSelection() else null
                "voice-qa-report-v2" -> null.also { if (LocalModQaFlags.voice) mods?.reportVoiceQa(path) }
                "title-music-next" -> if(titleEnabled && musicOn())titleMusic.nextAfter(path)?.toString() else null
                "lobby-music-next" -> if(lobbyEnabled && musicOn())lobbyMusic.nextAfter(path)?.toString() else null
                "title-music-qa-path" -> if (titleEnabled && musicOn())
                    titleMusic.activeFile()?.toString() else null
                "lobby-music-qa-path" -> if (lobbyEnabled && musicOn())
                    lobbyMusic.activeFile()?.toString() else null
                "battle-sidecar-selection-v2" -> if (LocalModQaFlags.battleSidecar) mods?.battleSidecarSelection() else null
                "battle-sidecar-report-v2" -> null.also { if (LocalModQaFlags.battleSidecar) mods?.reportBattleSidecarQa(path) }
                "bundle" -> mods?.resolveBundle(path)
                "detail-portrait" -> mods?.detailPortrait()
                "skin-fx-report" -> null.also { mods?.reportEffects(path) }
                "skin-frame-stats" -> null.also { mods?.reportFrames(path) }
                "skin-generation","skin-visual-content","skin-audio-content","skin-voices","skin-voice","skin-units","skin-poses","skin-clips","skin-motion","skin-ahead","skin-frame","skin-dialogue","skin-raw","skin-pixels","skin-fx-index","skin-fx-spec","skin-effect","skin-texture","skin-spine" ->
                    mods?.current?.skins?.request(kind,path)
                "portrait-generation" -> mods?.portraitKey
                "portrait-receipt-token" -> mods?.portraitReceiptToken()
                "portrait-targets" -> mods?.portraitTargets()
                "portrait-report" -> null.also { mods?.reportPortrait(path) }
                "portrait-reload","portrait-raw","portrait-cached" -> path.split(':').takeIf{it.size==3}?.let {
                    mods?.portrait(it[0],it[1].toIntOrNull()?:0,it[2].toIntOrNull()?:0,raw=kind!="portrait-reload",cachedOnly=kind=="portrait-cached")
                }
                else -> mods?.current?.resolve(path, kind)
            }

        private val gameOrientation by lazy {
            com.example.limbuszhcn.container.GameOrientationStore(VirtualCore.get().context.filesDir.toPath()).read().androidValue
        }

        override fun getLimbusGameOrientation(): Int = gameOrientation

        override fun getLimbusGameFrameLimit(): Int =
            com.example.limbuszhcn.container.GameFrameRateStore.read(VirtualCore.get().context)

        override fun setLimbusGameFrameLimit(fps: Int) {
            com.example.limbuszhcn.container.GameFrameRateStore(VirtualCore.get().context.filesDir.toPath()).write(fps)
        }

        override fun openLimbusViewer(owner: android.app.Activity, endpoint: android.os.ResultReceiver, width: Int, height: Int) {
            val system=com.lody.virtual.client.automation.LimbusEmbedded.isSystemWindow(endpoint)
            val remote=HomeDisplay.transport(endpoint)
            val extras=android.os.Bundle().apply {
                putParcelable(com.lody.virtual.client.automation.LimbusEmbedded.EXTRA,remote)
                putBoolean(HomeDisplay.SPLIT,com.lody.virtual.client.automation.LimbusEmbedded.isSplit(endpoint))
                putInt("width",width)
                putInt("height",height)
            }
            val request=android.os.Bundle(extras)
            val still=com.lody.virtual.client.automation.LimbusEmbedded.transitionImage(endpoint)
            if(still!=null)runCatching {
                val image=if(android.os.Build.VERSION.SDK_INT>=31)still.asShared() else still
                request.putParcelable(com.lody.virtual.client.automation.LimbusEmbedded.STILL,image)
            }
            val accepted=runCatching {
                VirtualCore.get().context.contentResolver.call(
                    android.net.Uri.parse("content://$hostPackageName.game-preview"),if(system)"system" else "attach",null,request)
                    ?.getBoolean("accepted")==true
            }.getOrDefault(false)
            if (!accepted) {
                check(!system) { "System viewer unavailable" }
                owner.startActivity(HomeDisplay.intent(hostPackageName,extras))
            }
        }

        override fun getLimbusGameDisplayDirectory(): String =
            com.example.limbuszhcn.container.GameResolutionStore(VirtualCore.get().context.filesDir.toPath()).directory.toString()

        override fun getLimbusAutomationDirectory(): String? =
            com.example.limbuszhcn.automation.CruiseRuntimeGate.directory(VirtualCore.get().context)

        override fun onContainerRuntimeEvent(event: com.lody.virtual.helper.compat.ContainerRuntimeEvent, value: Int) {
            PersistentDiagnosticLog.info("ContainerLifecycle", "stage=${event.name} value=$value")
        }

        override fun onLimbusApplicationCreated(application: Application) {
            SystemStartupDiagnostics.checkpoint(VirtualCore.get().context, SystemStartupDiagnostics.Phase.GAME_BOUND)
            GameMemoryDiagnostics.start(VirtualCore.get().context, application)
        }

        override fun collectLimbusFaultMarkers(callerPid: Int, sinceMillis: Long): android.os.Bundle =
            collectGameFaultMarkers(callerPid, sinceMillis)

        @Volatile private var preparedExtensions=false
        @Synchronized override fun refreshLimbusExtensions() {
            if(!BuildConfig.MODS_AVAILABLE)return
            val files=VirtualCore.get().context.filesDir.toPath()
            val root=files.resolve("mods")
            val music=ExtensionGate.MUSIC.enabled(files)
            titleEnabled=music && BuildConfig.LOCAL_TITLE_MUSIC_QA && ModLaunchGate.hasMusic(files,GameMusicSlot.TITLE) && titleMusic.enabled()
            lobbyEnabled=music && BuildConfig.LOCAL_LOBBY_MUSIC_QA && ModLaunchGate.hasMusic(files,GameMusicSlot.LOBBY) && lobbyMusic.enabled()
            val old=mods
            if(!ExtensionGate.MODS.enabled(files) || !ModLaunchGate.hasPackages(root)) {
                mods=null
                old?.close()
                return
            }
            if(old!=null && !old.isClosed) {
                old.invalidate()
                return
            }
            // A cold launch stages fonts in the host. On a later opt-in the
            // display observer runs here on its I/O worker, never on the Canvas.
            if(preparedExtensions)runCatching {
                com.example.limbuszhcn.mods.GameFonts.prepare(com.example.limbuszhcn.mods.ModStore(root),
                    files.resolve("translation-cache/runtime-font"),live=true)
            }
            val guest=com.example.limbuszhcn.mods.ModLiveGuest(root,Process.myPid())
            mods=guest
            guest.start(onChanged={
                if(mods===guest) com.lody.virtual.client.NativeEngine.refreshLimbusResourceFlags()
            }) {
                synchronized(this) {
                    if(mods===guest) {
                        mods=null
                        com.lody.virtual.client.NativeEngine.refreshLimbusResourceFlags()
                    }
                }
            }
        }

        override fun prepareLimbusTranslationResources(): Boolean {
            // Run before the guest Application too: repeatedly failing early
            // launches must not accumulate native trace files indefinitely.
            runCatching { pruneNativeTerminationTraces(VirtualCore.get().context) }
            val host = VirtualCore.get().context
            val sourceStorage = runCatching {
                com.example.limbuszhcn.container.AndroidContainerRuntimeFactory.create(
                    host, host.filesDir.toPath().resolve("container-workspace")).storage()
            }.getOrNull()
            val cache = host.filesDir.toPath().resolve("translation-cache")
            val session = com.example.limbuszhcn.container.LiveTranslationStore(cache)
                .openSession(sourceStorage) { table, stage, fields ->
                    PersistentDiagnosticLog.info("KeywordLinks", "table=$table stage=$stage enrichedFields=$fields")
                }
            liveTranslation = session.translator
            if (BuildConfig.MODS_AVAILABLE) { refreshLimbusExtensions();preparedExtensions=true }
            notices = com.example.limbuszhcn.translation.NoticeRuntime(cache, session.notices)
            return liveTranslation != null || hasLimbusModResources()
        }

        override fun translateLimbusResource(resource: String, original: String): String? {
            val base = liveTranslation?.translate(resource, original)
            return runCatching { mods?.current?.translate(resource,base ?: original) }.getOrNull() ?: base
        }

        override fun proveLimbusSkillOriginal(scope: String, original: String, released: String, field: String): String? =
            liveTranslation?.let {
                com.example.limbuszhcn.container.LegacySkillKeywordProof.proveLiveOriginal(scope, original, released, field)
            }

        override fun isFreshLimbusSkillMerge(scope: String, merged: String, released: String, field: String): Boolean =
            liveTranslation?.isFreshSkillMerge(scope, merged, released, field) == true

        override fun translateLimbusNotice(language: String, original: String): String? = notices?.translate(language, original)

        override fun onLimbusTextLanguage(language: String) {
            com.example.limbuszhcn.container.GameLanguageStore(
                VirtualCore.get().context.filesDir.toPath().resolve("translation-cache")).observe(language)
        }

        override fun getHostPackageName(): String = hostPackageName

        override fun getPluginEnginePackageName(): String? = null

        override fun isAllowCreateShortcut(): Boolean = false

        override fun isHideForegroundNotification(): Boolean = true

        override fun getForegroundServiceGuestPackage(): String = "com.ProjectMoon.LimbusCompany"

        override fun onLimbusPackageQueries(summary: String) {
            PersistentDiagnosticLog.warn("PackageQueries", summary)
        }

        override fun onLimbusClassLookup(summary: String) {
            PersistentDiagnosticLog.info("LimbusJNI", summary)
        }

        override fun onLimbusSafetyAlert(callerPid: Int, summary: com.lody.virtual.helper.compat.LimbusSafetyAlert.Summary) {
            val root = VirtualCore.get().context.filesDir.toPath().resolve("translation-cache/translation-index")
            val recorded = runCatching {
                com.example.limbuszhcn.container.RuntimeReceipt(root).recordSafetyAlert(callerPid, summary)
            }.getOrDefault(false)
            PersistentDiagnosticLog.warn("LimbusSafety", "gamePid=$callerPid recorded=$recorded $summary")
        }

        /**
         * 构建可被 Android 识别的容器前台通知。
         *
         * Android 要求前台通知必须带有效的小图标；若沿用 VirtualApp 的空通知，
         * ColorOS 会把通知判定为损坏，容器服务也更容易在内存整理时被回收。
         *
         * @return 带小图标、说明文字和常驻标记的前台服务通知
         */
        override fun getForegroundNotification(): Notification {
            val context = VirtualCore.get().context
            return NotificationChannelCompat.createBuilder(
                context,
                NotificationChannelCompat.DAEMON_ID
            ).apply {
                setSmallIcon(R.drawable.ic_notification_bus)
                setContentTitle(context.getString(R.string.app_name))
                setContentText("正在维护汉化游戏运行环境")
                setOngoing(true)
                setCategory(Notification.CATEGORY_SERVICE)
                setSound(null)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    setVisibility(Notification.VISIBILITY_SECRET)
                }
            }.build()
        }
    }

    companion object {
        private const val TAG = "LimbusZhCNApp"
    }
}

private fun Context.getProcessNameForLog(): String =
    runCatching {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            Application.getProcessName()
        } else {
            val manager = getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            val pid = Process.myPid()
            manager.runningAppProcesses?.firstOrNull { it.pid == pid }?.processName ?: "unknown"
        }
    }.getOrDefault("unknown")
