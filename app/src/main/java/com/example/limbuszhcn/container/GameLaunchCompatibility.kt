package com.example.limbuszhcn.container

import android.content.Context
import android.content.pm.PackageInfo
import android.os.Build
import com.lody.virtual.helper.compat.LimbusNativeProfile
import java.io.File

internal data class GameApkIdentity(val path: String, val size: Long, val modified: Long)
internal data class GameBuildIdentity(val version: Long, val updated: Long, val apks: List<GameApkIdentity>) {
    fun requireImportSource(request: GameImportRequest) {
        // The first path is installed as the base. Android can enumerate the splits in any order.
        val paths = request.splitApkPaths.take(1) + request.splitApkPaths.drop(1).sorted()
        require(version == request.versionCode && apks.map { it.path } == paths) {
            "游戏安装文件已变化，请重试同步。已有数据已保留。"
        }
    }
}

/** Host worker only. PackageManager is read again after expensive preparation. */
internal class GameLaunchCompatibility(private val context: Context) {
    fun requireApproved(desktop: Boolean = false, onProgress: (String, Int, Int) -> Unit = { _, _, _ -> }): GameBuildIdentity {
        onProgress("检查游戏兼容性", 0, 3)
        val device = com.example.limbuszhcn.DeviceCompatibility(context).report()
        require(device.isSupported) { requireNotNull(device.blockingReason) }
        onProgress("检查游戏兼容性", 1, 3)
        val info = if (desktop) installedInfo() else selectedInfo()
        val identity = identity(info)
        onProgress("核验游戏安装文件", 2, 3)
        val profile = LimbusNativeProfile.inspect(context, info, requireNotNull(info.applicationInfo))
        require(profile.approved()) {
            profile.failureReason.ifBlank {
                "游戏 ${info.versionName ?: identity.version} 的签名或安装文件未通过检查。请确认已完整安装官方游戏。"
            }
        }
        onProgress("游戏兼容检查完成", 3, 3)
        return identity
    }

    fun installedBuild(): GameBuildIdentity = identity(installedInfo())

    private fun selectedInfo() = IndependentGame(context).selected()?.inspect(context, null) ?: installedInfo()

    fun requireUnchanged(expected: GameBuildIdentity, desktop: Boolean = false) =
        requireSameGameBuild(expected, if (desktop) installedBuild() else identity(selectedInfo()))

    @Suppress("DEPRECATION")
    private fun installedInfo(): PackageInfo = context.packageManager.getPackageInfo(
        LocalContainerRuntime.GAME_PACKAGE, LimbusNativeProfile.SIGNATURE_FLAGS)

    private fun identity(info: PackageInfo): GameBuildIdentity {
        val app = requireNotNull(info.applicationInfo) { "无法读取游戏安装信息，请重试检测" }
        val paths = listOf(app.sourceDir) + app.splitSourceDirs.orEmpty().sorted()
        val apks = paths.map { path ->
            val file = File(path)
            require(file.isFile && file.length() > 0) { "游戏安装文件正在变化，请等待系统更新完成后重试" }
            GameApkIdentity(path, file.length(), file.lastModified())
        }
        @Suppress("DEPRECATION")
        val version = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        return GameBuildIdentity(version, info.lastUpdateTime, apks)
    }
}

internal fun requireSameGameBuild(expected: GameBuildIdentity, actual: GameBuildIdentity) {
    require(expected == actual) { "准备期间游戏已更新，请重新启动以同步最新游戏。已有数据已保留。" }
}
