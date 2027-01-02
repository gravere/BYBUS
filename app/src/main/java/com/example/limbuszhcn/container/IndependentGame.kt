package com.example.limbuszhcn.container

import android.content.Context
import com.example.limbuszhcn.update.GameApk
import com.example.limbuszhcn.update.GameApkSet
import com.lody.virtual.helper.compat.LimbusNativeProfile
import com.lody.virtual.helper.compat.PrivateGameSource
import java.io.File
import java.nio.file.Path
import java.util.Properties

/** All files are host-owned at this point. Never chmod a PackageManager or SAF path. */
internal fun sealGameSnapshot(files: List<Path>, metadata: Properties, sdk: Int): List<String> {
    val verified = files.map { GameApkSet.read(it, sdk) }
    val base = GameApkSet.validate(verified, null, sdk)
    require(base.version == metadata.getProperty("versionCode")?.toLongOrNull()) { "独立游戏版本发生变化" }
    val ordered = orderGameFiles(verified)
    metadata.setProperty("versionName", base.versionName)
    ordered.forEachIndexed { i, part ->
        val file = part.path.toFile()
        require(file.setReadOnly() && !file.canWrite()) { "无法保护独立游戏文件" }
        metadata.setProperty("entry.$i", file.name)
        metadata.setProperty("split.$i", part.split)
        metadata.setProperty("size.$i", file.length().toString())
    }
    return ordered.map { it.path.toString() }
}

internal fun orderGameFiles(parts: List<GameApk>): List<GameApk> =
    parts.sortedBy { it.split } // empty manifest split is the sole base, then Android split name order

internal class IndependentGame(private val context: Context) {
    fun selected(): PrivateGameSource? = PrivateGameSource.read(context)
    fun desktop() = AndroidInstalledGameImporter(context.packageManager, File(context.filesDir, "container-imports"))
        .copyInstalledGame()

    fun copySource()=AndroidInstalledGameImporter.copySource(context)

    fun activePaths(): List<String> = selected()?.let { listOf(it.base) + it.paths } ?: desktop().splitApkPaths

    fun validateArchive(paths: List<String>) {
        val base = requireNotNull(context.packageManager.getPackageArchiveInfo(paths.first(), LimbusNativeProfile.SIGNATURE_FLAGS)) {
            "无法读取游戏主程序"
        }
        val match = LimbusNativeProfile.inspectArchive(context, base, paths.first(), paths.drop(1).toTypedArray())
        require(match.approved()) { match.failureReason.ifBlank { "游戏签名或启动组件不兼容" } }
    }

    fun import(runtime: ContainerRuntime, files: List<String>, version: Long, fromDesktop: Boolean = false) {
        val prior = runtime.status()
        require(version >= (prior.importedVersionCode ?: 0L)) { "不能用较旧的版本覆盖已有游戏" }
        if (fromDesktop) {
            val current = copySource()
            require(current.versionCode == version && current.splitApkPaths == files) { "本机游戏已更新，请重新同步" }
        }
        runtime.importGame(GameImportRequest(files, version, PrivateGameSource.SOURCE))
    }

    fun switchToDesktop(runtime: ContainerRuntime) {
        val current = desktop()
        require(current.versionCode >= (runtime.status().importedVersionCode ?: 0L)) { "桌面原版较旧，请先更新原版" }
        GameLaunchCompatibility(context).requireApproved(desktop = true)
        runtime.importGame(GameImportRequest(current.splitApkPaths, current.versionCode, "installed"))
    }
}
