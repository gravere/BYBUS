package com.example.limbuszhcn.container

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Process
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.lody.virtual.client.core.VirtualCore
import com.lody.virtual.client.ipc.VPackageManager
import com.lody.virtual.os.VEnvironment
import com.lody.virtual.remote.InstallOptions
import com.example.limbuszhcn.measureStartup
import com.lody.virtual.client.ipc.VActivityManager
import java.io.File
import java.security.MessageDigest

/**
 * 使用 VirtualApp 承载官方 Limbus Company，并将容器能力接入汉化器业务层。
 *
 * @param context 宿主应用上下文。
 * @param fallback 保存导入元数据和本地工作区的基础实现。
 */
class VirtualAppContainerRuntime(
    private val context: Context,
    private val fallback: LocalContainerRuntime
) : ContainerRuntime {
    private val bridge = VirtualAppBridge(context)
    private val gameBuild = GameLaunchCompatibility(context)

    // A status refresh must not start a dormant server or wait through Android's
    // provider timeout. Launch and all mutations still use the full status().
    internal fun displayStatus():ContainerStatus = fallback.status().let { local ->
        if(bridge.available)local
        else local.copy(available=false,message=bridge.unavailableReason)
    }

    /**
     * 读取容器、游戏导入记录以及当前 APK 来源的综合状态。
     *
     * @return 供启动页决定是否需要重新同步的容器状态。
     */
    override fun status(): ContainerStatus {
        val local = fallback.status()
        return if (bridge.available) {
            // 版本号相同并不代表运行时来源一致。应用更新或旧安装可能让 VirtualApp
            // 继续引用私有 base-1.apk，AppSealing 随后会在 PlayDone 后阻断标题页。
            val requiresSourceResync = try {
                !local.gameImported || bridge.requiresInstalledSourceResync(LocalContainerRuntime.GAME_PACKAGE,
                    local.importSource == com.lody.virtual.helper.compat.PrivateGameSource.SOURCE)
            } catch (failure: RuntimeException) {
                if (generateSequence<Throwable>(failure) { it.cause }.take(8).none { it is android.os.RemoteException }) throw failure
                // Preserve both version readings. IPC failure is not a package removal
                // and must not start an import, reset an account or touch the desktop.
                Log.w(TAG, "Game registration service unavailable", failure)
                return local.copy(available = false, message = "已保留游戏和数据，运行服务尚未就绪，请重新检测。")
            }
            local.copy(
                available = true,
                message = local.message + if (requiresSourceResync) {
                    "; VirtualApp APK 来源需要重新同步"
                } else {
                    "; 容器初始化完成，游戏运行待验证"
                },
                requiresInstalledGameResync = requiresSourceResync || local.requiresInstalledGameResync
            )
        } else {
            local.copy(
                available = false,
                message = local.message + "; VirtualApp 引擎不可用: ${bridge.unavailableReason}"
            )
        }
    }

    /**
     * 记录导入元数据，并把官方游戏及所需的原生库同步到 VirtualApp。
     *
     * @param request 官方 APK/split 路径、版本和来源信息。
     * @return 实际导入的包名、split 数量与版本信息。
     */
    override fun importGame(request: GameImportRequest): GameImportResult {
        bridge.requireAvailable()
        val independent = request.source == com.lody.virtual.helper.compat.PrivateGameSource.SOURCE
        require(request.source == "installed" || independent || request.splitApkPaths.size == 1) { "手动导入不支持 split APK" }
        val installed = if (request.source == "installed") {
            gameBuild.installedBuild().also { it.requireImportSource(request) }
        } else null
        stopGame()
        return fallback.importGame(request, bridge::referencedGameApkPaths) { prepared ->
            if (independent) IndependentGame(context).validateArchive(prepared.splitApkPaths)
            val result = bridge.installBaseApk(prepared.splitApkPaths.first(), prepared.source == "installed")
            require(result.success && result.packageName == LocalContainerRuntime.GAME_PACKAGE) {
                "游戏同步未完成，请在设置中运行修复：${result.error.orEmpty()}"
            }
            bridge.ensureGoogleAppsInstalled()
            val count = bridge.installNativeLibraries(LocalContainerRuntime.GAME_PACKAGE, prepared.splitApkPaths)
            require(count > 0) { "游戏启动文件缺失，请在设置中运行修复" }
            if (installed != null) {
                gameBuild.requireUnchanged(installed, desktop = true)
                require(!bridge.requiresInstalledSourceResync(LocalContainerRuntime.GAME_PACKAGE)) { "容器 APK 来源校验失败" }
            }
        }
    }

    override fun stopGame() = bridge.stopExistingGameProcess(LocalContainerRuntime.GAME_PACKAGE)

    override fun hasRunningGame(): Boolean = if (!bridge.available) false else runCatching {
        VirtualAppSession(context).canResume()
    }.onFailure { Log.w(TAG, "Unable to inspect existing game session", it) }.getOrDefault(false)

    override fun resumeGameIfRunning(allowMove: () -> Boolean): Boolean {
        bridge.requireAvailable()
        return VirtualAppSession(context).resume(allowMove).also { resumed ->
            if (resumed) Log.i(TAG, "Resumed existing game task; retained process and active translation")
        }
    }

    fun openGoogleSettings() {
        bridge.ensureGoogleAppsInstalled()
        bridge.openGoogleSettings()
    }

    fun googlePaymentState(waitForRegistration: Boolean = false): GooglePaymentState {
        bridge.ensureGoogleAppsInstalled()
        val setup = GooglePaymentSetup(context)
        return if (waitForRegistration) setup.awaitRegistration(retry = true) else setup.read()
    }

    /**
     * 获取指向 VirtualApp 游戏数据目录的汉化资源存储。
     *
     * @return 引擎可用时返回容器存储，否则返回基础实现以便显示诊断信息。
     */
    override fun storage() =
        if (bridge.available) {
            ContainerWorkspaceStorage(bridge.localizeRoot(LocalContainerRuntime.GAME_PACKAGE).toPath(),
                bridge.resourceMigrationRoots(LocalContainerRuntime.GAME_PACKAGE),
                language = { GameLanguageStore(context.filesDir.toPath().resolve("translation-cache")).read() },
                indexFallbackRoot = bridge.internalGuestLocalizeRoot(LocalContainerRuntime.GAME_PACKAGE).toPath())
        } else {
            fallback.storage()
        }

    /**
     * 准备容器存储和 Google 服务后，通过 VirtualApp 入口启动游戏。
     */
    override fun launchGame() {
        Log.i(TAG, "launchGame requested pid=${Process.myPid()}")
        bridge.requireAvailable()
        val imported = fallback.status()
        require(!imported.requiresInstalledGameResync) { "上次游戏同步未完成，请在设置中运行修复后启动" }
        val installed = if (imported.importSource == "installed" ||
            imported.importSource == com.lody.virtual.helper.compat.PrivateGameSource.SOURCE) gameBuild.requireApproved() else null
        require(installed == null || installed.version == imported.importedVersionCode) { "游戏已更新，请重新启动以同步安装文件" }
        // Redirects must not survive into the next resource-validation pass.
        TranslationRedirectGate(context).close()
        ensureGameInstalledInVirtualApp()
        val googlePackages = measureStartup("google_components") { bridge.ensureGoogleAppsInstalled() }
        measureStartup("google_registration") { GooglePaymentSetup(context).awaitRegistration() }
        Log.i(TAG, "launchGame ensured Google packages=$googlePackages")
        bridge.logGamePackageDiagnostics(LocalContainerRuntime.GAME_PACKAGE)
        bridge.ensureGameLocalizeRoot(LocalContainerRuntime.GAME_PACKAGE)
        bridge.logGameLocalizeDiagnostics(LocalContainerRuntime.GAME_PACKAGE)
        // This method is invoked by the host launch worker, before the guest main thread exists.
        measureStartup("font_validation") { com.lody.virtual.helper.compat.LimbusTranslationAssets.prepare(context) }
        // A cold launch can reuse the APK import while its extracted libraries are missing or stale.
        bridge.stopExistingGameProcess(LocalContainerRuntime.GAME_PACKAGE)
        if (com.example.limbuszhcn.BuildConfig.MODS_AVAILABLE) measureStartup("mod_activation") {
            val root = context.filesDir.toPath().resolve("mods")
            val fontDir=context.filesDir.toPath().resolve("translation-cache/runtime-font")
            if (!com.example.limbuszhcn.mods.ExtensionGate.MODS.enabled(context.filesDir.toPath())) {
                // Native fonts are resolved before the managed resource reader.
                com.example.limbuszhcn.mods.GameFonts.clearOverride(fontDir)
                return@measureStartup
            }
            if (!com.example.limbuszhcn.mods.ModLaunchGate.prepareRequired(root,fontDir)) return@measureStartup
            val store=com.example.limbuszhcn.mods.ModStore(root)
            if(!runCatching { com.example.limbuszhcn.mods.GameFonts.prepare(store,fontDir) }.getOrDefault(false))
                Log.w(TAG,"Could not stage all selected fonts. Missing roles use the bundled font.")
            val mods=com.example.limbuszhcn.mods.ModActivation(store)
            if (mods.prepareForLaunch(bridge.resourceMigrationRoots(LocalContainerRuntime.GAME_PACKAGE), imported.importedVersionCode.toString())) {
                mods.pruneStoppedGenerations()
            } else {
                Log.w(TAG, "Mod validation failed; launching with original game resources")
            }
        }
        measureStartup("game_launch_libraries") {
            val apks = installed?.apks?.map { it.path } ?: fallback.importedSplitApkPaths()
            bridge.ensureGameLaunchLibraries(apks)
            if (installed != null) gameBuild.requireUnchanged(installed)
        }
        // The guest now binds the engine from its own process. Retire the old optional
        // foreground service without touching the separate AI task service or its notification.
        context.stopService(Intent(context, com.lody.virtual.client.stub.KeepAliveService::class.java))
        // Optional team preparation must never prevent ordinary game startup.
        runCatching {
            if (com.example.limbuszhcn.BuildConfig.CRUISE_AVAILABLE &&
                com.example.limbuszhcn.automation.CruiseSettings(context).enabled)
                com.example.limbuszhcn.automation.CruiseService.prepareTeamsOnLaunch(context)
        }
            .onFailure { android.util.Log.w("BybusCruise", "Team preparation unavailable: ${it.javaClass.simpleName}") }
        if (com.example.limbuszhcn.BuildConfig.LOCAL_BUNDLE_WATCH) {
            runCatching {
                com.example.limbuszhcn.mods.BundleFileObservation.start(
                    bridge.resourceMigrationRoots(LocalContainerRuntime.GAME_PACKAGE), context.cacheDir.toPath())
            }.onFailure { Log.w("BybusBundleWatch", "probe unavailable: ${it.javaClass.simpleName}") }
        }
        try { measureStartup("activity_handoff") { bridge.launch(LocalContainerRuntime.GAME_PACKAGE) } }
        catch (error: Exception) {
            context.stopService(Intent(context, com.lody.virtual.client.stub.KeepAliveService::class.java))
            throw error
        }
    }

    private fun ensureGameInstalledInVirtualApp() {
        // Normal launch prepares the installed game through the single transactional import path.
        // A missing registration must not trigger a second, unmarked source-changing installer here.
        require(bridge.isVirtualAppInstalled(LocalContainerRuntime.GAME_PACKAGE)) {
            "游戏记录缺失，请在设置中运行修复后启动"
        }
    }

    companion object {
        private const val TAG = "LimbusContainer"

        /**
         * 判断当前 APK 是否已包含 VirtualApp 运行时。
         *
         * @return 能加载 VirtualCore 时返回 `true`。
         */
        fun isEnginePackaged(): Boolean =
            runCatching { Class.forName("com.lody.virtual.client.core.VirtualCore") }.isSuccess
    }
}

private class VirtualAppBridge(
    private val context: Context
) {
    val available: Boolean get() = VirtualCore.get().isStartup && ContainerEngineHealth.initialized
    val unavailableReason: String get() = ContainerEngineHealth.failure ?: "容器尚未完成初始化"

    fun requireAvailable() {
        if (!available) throw ContainerRuntimeUnavailableException(unavailableReason)
    }

    fun installBaseApk(apkPath: String, useSourceLocationApk: Boolean): VirtualInstallResult {
        requireAvailable()
        val options = InstallOptions.makeOptions(useSourceLocationApk, false, InstallOptions.UpdateStrategy.FORCE_UPDATE)
        val result = VirtualCore.get().installPackageSync(apkPath, options)
        return VirtualInstallResult(result.isSuccess, result.packageName, result.error)
    }

    fun launch(packageName: String) {
        requireAvailable()
        if (com.example.limbuszhcn.BuildConfig.CRUISE_AVAILABLE) {
            val cruise = com.example.limbuszhcn.automation.CruiseSettings(context)
            com.example.limbuszhcn.automation.CruiseRuntimeGate.write(context, cruise.enabled)
        }
        launchWithProviderRecovery(stopIncomplete = {
            Log.w(TAG, "Closing incomplete game process before Unity startup")
            stopExistingGameProcess(packageName)
        }) { launchOnce(packageName) }
    }

    private fun launchOnce(packageName: String): Boolean {
        removePreviousGameTasks(packageName)
        val intent = VirtualCore.get().getLaunchIntent(packageName, 0)
            ?: throw ContainerRuntimeUnavailableException("VirtualApp 未找到启动入口: $packageName")
        Log.i(TAG, "VirtualApp launch intent=${intent.describeForLog()}")
        requireGameLaunchIntent(intent, packageName)
        val handoff = GameLaunchHandoff(packageName)
        VirtualCore.get().setUiCallback(intent, object : VirtualCore.UiCallback() {
            override fun onAppOpened(actualPackage: String?, userId: Int) = handoff.onAppOpened(actualPackage, userId)
            override fun isLaunched(actualPackage: String?, userId: Int): Boolean = handoff.isOpened(actualPackage, userId)
            override fun onGameProviderClassMissing(actualPackage: String?, userId: Int) =
                handoff.onProviderClassMissing(actualPackage, userId)
        })
        startVirtualActivity(intent, packageName)
        return handoff.await()
    }

    fun stopExistingGameProcess(packageName: String) {
        val manager = VActivityManager.get()
        fun isRunning(): Boolean = manager.getRunningAppProcesses(packageName, 0)
            .any { it.pid > 0 && it.packageName == packageName }
        if (!isRunning()) return
        manager.killAppByPkg(packageName, 0)
        val deadline = SystemClock.elapsedRealtime() + 5_000
        while (isRunning()) {
            if (SystemClock.elapsedRealtime() >= deadline) {
                throw ContainerRuntimeUnavailableException("旧游戏进程仍在退出，请稍后再次启动")
            }
            Thread.sleep(100)
        }
        Log.i(TAG, "Previous virtual game process stopped for fresh translation index")
    }

    /**
     * 删除已停止的游戏 ShadowActivity 任务，保留启动器与 Google 服务任务。
     *
     * @param packageName 容器内的目标游戏包名。
     */
    private fun removePreviousGameTasks(packageName: String) {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return
        runCatching {
            activityManager.appTasks.filter { appTask ->
                val taskInfo = appTask.taskInfo
                isVirtualGameTask(
                    packageName = packageName,
                    baseIntentType = taskInfo.baseIntent?.type,
                    baseActivityClassName = taskInfo.baseActivity?.className,
                    topActivityClassName = taskInfo.topActivity?.className
                )
            }.forEach { it.finishAndRemoveTask() }
        }.onFailure { error ->
            // 厂商 ROM 若限制任务查询，仍可继续使用标准 VAMS 启动路径。
            Log.w(TAG, "Unable to remove previous VirtualApp game task package=$packageName", error)
        }
    }

    fun ensureGoogleAppsInstalled(): List<String> {
        requireAvailable()
        val microgConfig = MicrogContainerConfig(context)
        val microgApks = measureStartup("google_bundled_files") { microgConfig.microgApks() }
        if (microgApks.isEmpty()) {
            throw ContainerRuntimeUnavailableException(
                "内置 microG 组件不可用，请重新安装完整的汉化器 APK"
            )
        }
        // Validate the whole set before stopping any process or replacing a package. Reading the
        // installed APK avoids PackageManager's intentional guest-facing signature compatibility.
        val components = measureStartup("google_bundled_identity") { microgApks.map { apk -> apk to readMicrogIdentity(apk) } }
            .sortedBy { MicrogUpgradePolicy.packages.indexOf(it.second.packageName) }
        require(components.map { it.second.packageName } == MicrogUpgradePolicy.packages) {
            "Google 组件不完整，未更改已有数据"
        }
        val previous = components.associate { (_, target) ->
            target.packageName to VirtualCore.get().getInstalledAppInfo(target.packageName, 0)
                ?.let { File(it.apkPath) }
        }
        val changes = measureStartup("google_installed_identity") { components.filter { (_, target) ->
            MicrogUpgradePolicy.needsInstall(target, previous[target.packageName]?.let(::readMicrogIdentity))
        } }
        val nativeRepairs = measureStartup("google_native_validation") { components.filter { (apk, identity) ->
            identity.packageName !in changes.map { it.second.packageName } &&
                !nativeDeployment(identity.packageName).isComplete(listOf(apk.toPath()))
        } }
        if (changes.isNotEmpty() || nativeRepairs.isNotEmpty()) {
            stopExistingGameProcess(LocalContainerRuntime.GAME_PACKAGE)
            MicrogUpgradePolicy.packages.forEach(::stopExistingGameProcess)
            val rollback = File(context.filesDir, "microg-upgrade-rollback")
            check(rollback.isDirectory || rollback.mkdirs()) { "无法准备 Google 组件升级" }
            // Fixed paths; only APKs are copied, never account databases or game resources.
            val backups = changes.associate { (_, target) ->
                target.packageName to previous[target.packageName]?.let { original ->
                    File(rollback, "${target.packageName}.apk").also { backup ->
                        original.copyTo(backup, overwrite = true)
                        require(readMicrogIdentity(backup) == readMicrogIdentity(original)) {
                            "无法校验 Google 组件回退文件"
                        }
                    }
                }
            }
            val attempted = mutableListOf<String>()
            try {
                changes.forEach { (apk, target) ->
                    attempted += target.packageName
                    installMicrogComponent(apk, target.packageName)
                    val installed = VirtualCore.get().getInstalledAppInfo(target.packageName, 0)
                        ?: error("Google 组件升级后未找到安装记录")
                    check(readMicrogIdentity(File(installed.apkPath)) == target) { "Google 组件升级校验失败" }
                }
                nativeRepairs.forEach { (apk, target) -> installNativeLibraries(target.packageName, listOf(apk.absolutePath)) }
            } catch (error: Exception) {
                // VirtualApp can replace an APK before reporting a failure. Restore every attempted
                // existing component, including the one that failed; never uninstall or clear data.
                attempted.asReversed().forEach { packageName ->
                    backups[packageName]?.let { backup ->
                        runCatching { installMicrogComponent(backup, packageName) }
                            .onFailure { error.addSuppressed(it) }
                    }
                }
                throw error
            }
            backups.values.filterNotNull().forEach { it.delete() }
            rollback.delete() // Succeeds only if empty; no recursive deletion.
        }
        val installedApks = components.map { (_, target) ->
            val info = requireNotNull(VirtualCore.get().getInstalledAppInfo(target.packageName, 0)) {
                "Google 组件安装记录缺失"
            }
            File(info.apkPath)
        }
        microgConfig.markMigrationCompleted(installedApks)
        // New installs and existing disabled defaults share the same verified provider path.
        // Start registration now; the launch worker separately waits with a fixed deadline.
        measureStartup("google_services_ready") { GooglePaymentSetup(context).ensureEnabled() }
        return components.map { it.second.packageName }
    }

    @Suppress("DEPRECATION")
    private fun readMicrogIdentity(apk: File): MicrogPackageIdentity {
        val info = context.packageManager.getPackageArchiveInfo(apk.absolutePath,
            com.lody.virtual.helper.compat.ApkSignatureCompat.queryFlags(Build.VERSION.SDK_INT))
            ?: throw ContainerRuntimeUnavailableException("无法识别 Google 组件安装文件")
        val signers = com.lody.virtual.helper.compat.ApkSignatureCompat.currentSigners(info)
        require(signers.isNotEmpty()) { "无法读取 Google 组件签名，已保留现有数据" }
        return MicrogPackageIdentity(info.packageName,
            if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong(),
            signers.orEmpty().map { signer ->
                MessageDigest.getInstance("SHA-256").digest(signer.toByteArray())
                    .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            }.toSet())
    }

    private fun installMicrogComponent(apk: File, packageName: String) {
        val result = installBaseApk(apk.absolutePath, useSourceLocationApk = false)
        check(result.success && result.packageName == packageName) { "Google 组件安装失败：${result.error.orEmpty()}" }
        installNativeLibraries(packageName, listOf(apk.absolutePath))
        Log.i(TAG, "Installed container Google component package=$packageName")
    }

    fun openGoogleSettings() {
        requireAvailable()
        val packageName = "com.google.android.gms"
        val intent = Intent().setComponent(android.content.ComponentName(packageName,
            "org.microg.gms.ui.MainSettingsActivity")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        require(VirtualCore.get().resolveActivityInfo(intent, 0) != null) { "容器 Google 设置入口不可用" }
        startVirtualActivity(intent, packageName)
    }

    fun localizeRoot(packageName: String): File {
        requireAvailable()
        val appData = VEnvironment.getExternalStorageAppDataDir(0, packageName)
        return appData.resolve("files/Assets/Resources_moved/Localize")
    }

    fun internalGuestLocalizeRoot(packageName: String): File {
        requireAvailable()
        return VEnvironment.getDataUserPackageDirectory(0, packageName)
            .resolve("files/Assets/Resources_moved/Localize")
    }

    fun resourceMigrationRoots(packageName: String): Map<String, java.nio.file.Path> {
        requireAvailable()
        val external = VEnvironment.getExternalStorageAppDataDir(0, packageName)
        val internal = VEnvironment.getDataUserPackageDirectory(0, packageName)
        return mapOf(
            "assets" to external.resolve("files/Assets").toPath(),
            "external-unity-cache" to external.resolve("cache/UnityCache/Shared").toPath(),
            "external-files-unity-cache" to external.resolve("files/UnityCache/Shared").toPath(),
            "internal-unity-cache" to internal.resolve("cache/UnityCache/Shared").toPath(),
            "internal-files-unity-cache" to internal.resolve("files/UnityCache/Shared").toPath()
        )
    }

    fun ensureGameLocalizeRoot(packageName: String) {
        val root = localizeRoot(packageName)
        if (root.isDirectory) {
            return
        }
        val created = root.mkdirs()
        Log.i(TAG, "ensureGameLocalizeRoot root=${root.absolutePath} created=$created exists=${root.isDirectory}")
    }

    fun logGamePackageDiagnostics(packageName: String) {
        requireAvailable()
        val installed = runCatching { isVirtualAppInstalled(packageName) }.getOrElse {
            Log.w(TAG, "diagnostics isVirtualAppInstalled failed package=$packageName", it)
            false
        }
        val component = android.content.ComponentName(packageName, "com.unity3d.player.UnityPlayerActivity")
        val activityInfo = runCatching {
            VPackageManager.get().getActivityInfo(component, 0, 0)
        }.onFailure {
            Log.w(TAG, "diagnostics getActivityInfo failed component=$component", it)
        }.getOrNull()
        val launcherCount = runCatching {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(packageName)
            VPackageManager.get().queryIntentActivities(intent, intent.resolveType(context), 0, 0).size
        }.onFailure {
            Log.w(TAG, "diagnostics query launcher failed package=$packageName", it)
        }.getOrDefault(-1)
        Log.i(TAG, "diagnostics package=$packageName installed=$installed activityInfo=${activityInfo != null} launcherCount=$launcherCount")
    }

    fun logGameLocalizeDiagnostics(packageName: String) {
        runCatching {
            com.example.limbuszhcn.PersistentDiagnosticLog.info(TAG,
                "localize launch sources "+containerLocalizeEvidence(localizeRoot(packageName)))
        }
    }

    fun installNativeLibraries(packageName: String, apkPaths: List<String>): Int {
        requireAvailable()
        return nativeDeployment(packageName).install(apkPaths.map { File(it).toPath() })
    }

    fun ensureGameLaunchLibraries(apkPaths: List<String>) {
        nativeDeployment(LocalContainerRuntime.GAME_PACKAGE).ensureForLaunch(apkPaths.map { File(it).toPath() })
    }

    private fun nativeDeployment(packageName: String) = NativeLibraryDeployment(
        VEnvironment.getAppLibDirectory(packageName).toPath(),
        runtimeLibraryAbis(Build.SUPPORTED_64_BIT_ABIS.toList()),
        if (packageName == LocalContainerRuntime.GAME_PACKAGE) "libil2cpp.so" else null)

    fun isVirtualAppInstalled(packageName: String): Boolean = VirtualCore.get().isAppInstalled(packageName)

    fun referencedGameApkPaths(): List<String> {
        requireAvailable()
        val installed = VirtualCore.get().getInstalledAppInfo(LocalContainerRuntime.GAME_PACKAGE, 0) ?: return emptyList()
        val info = requireNotNull(VPackageManager.get().getApplicationInfo(LocalContainerRuntime.GAME_PACKAGE, 0, 0)) {
            "无法确认容器安装包引用，已保留现有快照"
        }
        return (listOf(installed.apkPath, requireNotNull(info.sourceDir)) + info.splitSourceDirs.orEmpty()).distinct()
    }

    // Read the registration itself. The source path can stay current while the
    // virtual package still holds the previous manifest after an in-place update.
    fun requiresInstalledSourceResync(packageName: String, independent: Boolean = false): Boolean {
        val installed = runCatching {
            if (independent) {
                val source = requireNotNull(IndependentGame(context).selected())
                GameRegistration(packageName, packageName, source.version.toInt(), source.base, source.paths.toList())
            } else context.packageManager.getPackageInfo(packageName, 0).asRegistration()
        }.getOrNull() ?: return true
        if (!isVirtualAppInstalled(packageName)) return true
        val virtual = runCatching {
            VPackageManager.get().getPackageInfo(packageName, 0, 0)?.asRegistration()
        }.getOrNull() ?: return true
        val mismatch = installed.difference(packageName, virtual)
        if (mismatch != null) Log.w(TAG, "Game registration requires sync reason=$mismatch")
        return mismatch != null
    }

    @Suppress("DEPRECATION")
    private fun android.content.pm.PackageInfo.asRegistration(): GameRegistration? {
        val app = applicationInfo ?: return null
        return GameRegistration(packageName, app.packageName, versionCode, app.sourceDir,
            app.splitSourceDirs.orEmpty().toList())
    }

    private fun startVirtualActivity(intent: Intent, packageName: String) {
        Log.i(TAG, "VActivityManager.startActivity call package=$packageName intent=${intent.describeForLog()}")
        val result = VActivityManager.get().startActivity(intent, 0)
        Log.i(TAG, "VActivityManager.startActivity result=$result package=$packageName intent=${intent.describeForLog()}")
        if (result < 0) {
            throw ContainerRuntimeUnavailableException("VirtualApp 启动失败: result=$result, package=$packageName, intent=$intent")
        }
    }

    private fun requireGameLaunchIntent(intent: Intent, packageName: String) {
        val componentPackage = intent.component?.packageName
        val intentPackage = intent.`package`
        val resolvedPackage = componentPackage ?: intentPackage
        Log.i(TAG, "requireGameLaunchIntent expected=$packageName componentPackage=$componentPackage intentPackage=$intentPackage intent=${intent.describeForLog()}")
        if (resolvedPackage != packageName) {
            throw ContainerRuntimeUnavailableException(
                "拒绝启动非游戏入口: expected=$packageName, actual=${resolvedPackage ?: "null"}, intent=$intent"
            )
        }
    }


}

// The virtual parser stores the manifest's integer versionCode. Compare that
// field on both sides; full system build identity is checked before launch too.
internal data class GameRegistration(
    val owner: String?, val appOwner: String?, val version: Int,
    val base: String?, val splits: List<String>
) {
    fun difference(game: String, actual: GameRegistration): String? = when {
        owner != game || appOwner != game || actual.owner != game || actual.appOwner != game -> "owner"
        version != actual.version -> "version"
        base.isNullOrBlank() || actual.base.isNullOrBlank() -> "missing_base"
        installedSourceNeedsResync(base, actual.base) -> "base"
        splits.sorted() != actual.splits.sorted() -> "splits"
        else -> null
    }
}

private data class VirtualInstallResult(
    val success: Boolean,
    val packageName: String?,
    val error: String?
)

private const val TAG = "LimbusContainer"

/**
 * 比较系统安装源与 VirtualApp 记录的 base APK 路径。
 *
 * @param installedSourceDir Google Play 当前安装的 base APK 路径。
 * @param virtualSourceDir VirtualApp 包记录中的 base APK 路径。
 * @return 两者均可判断且路径不一致时返回 `true`。
 */
internal fun installedSourceNeedsResync(installedSourceDir: String?, virtualSourceDir: String?): Boolean =
    !installedSourceDir.isNullOrBlank() &&
        !virtualSourceDir.isNullOrBlank() &&
        File(installedSourceDir).absolutePath != File(virtualSourceDir).absolutePath

/**
 * 判断宿主任务是否是指定虚拟包的 VirtualApp 游戏任务。
 *
 * VirtualApp 把真实目标组件写入 ShadowActivity 基础 Intent 的 MIME type。同时校验
 * ShadowActivity 类名可避免把同宿主的启动器任务误认为游戏。
 *
 * @param packageName 目标虚拟包名。
 * @param baseIntentType 任务基础 Intent 的 MIME type。
 * @param baseActivityClassName 任务根 Activity 类名。
 * @param topActivityClassName 任务顶部 Activity 类名。
 * @return MIME type 指向目标包且任务由 ShadowActivity 承载时返回 `true`。
 */
internal fun isVirtualGameTask(
    packageName: String,
    baseIntentType: String?,
    baseActivityClassName: String?,
    topActivityClassName: String?
): Boolean {
    val targetsPackage = baseIntentType?.startsWith("$packageName/") == true
    val usesShadowActivity = sequenceOf(baseActivityClassName, topActivityClassName)
        .filterNotNull()
        .any { className -> className.startsWith("com.lody.virtual.client.stub.ShadowActivity") }
    if (targetsPackage && usesShadowActivity) return true
    // Only the game root can use a non-occluding host for the ticket handoff.
    // A dialog above another app, account chooser or billing task cannot qualify.
    if (packageName != "com.ProjectMoon.LimbusCompany" ||
        baseIntentType != "$packageName/$packageName.LimbusCompanyActivity" &&
        baseIntentType != "$packageName/com.unity3d.player.UnityPlayerActivity") return false
    val prefix = "com.lody.virtual.client.stub.ShadowDialogActivity\$P"
    val slot = baseActivityClassName?.takeIf { it.startsWith(prefix) }?.removePrefix(prefix) ?: return false
    return slot.length in 1..2 && slot.all { it in '0'..'9' } && slot.toInt().toString() == slot
}

private fun Intent.describeForLog(): String =
    "action=$action component=$component package=$`package` flags=0x${flags.toString(16)} data=$data type=$type categories=$categories extras=${extras?.keySet()}"
