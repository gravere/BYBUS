package com.example.limbuszhcn.container

import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File

class AndroidInstalledGameImporter(
    private val packageManager: PackageManager,
    private val importDirectory: File,
    private val packageName: String = LocalContainerRuntime.GAME_PACKAGE
) {
    // The name is retained for callers; snapshot copying is owned by the import transaction.
    fun copyInstalledGame(): InstalledGameImport {
        val packageInfo = packageInfo(packageManager, packageName)
        val appInfo = requireNotNull(packageInfo.applicationInfo) { "未找到已安装游戏的信息" }
        val base = requireNotNull(appInfo.sourceDir?.takeIf { it.isNotBlank() }) { "未找到已安装游戏的基础 APK" }
        val sourcePaths = listOf(base) + appInfo.splitSourceDirs.orEmpty()

        require(sourcePaths.all { File(it).isFile }) { "无法读取已安装游戏的完整 APK 集合" }
        return InstalledGameImport(
            packageName = packageName,
            versionCode = packageInfo.versionCodeCompat(),
            splitApkPaths = sourcePaths
        )
    }

    companion object {
        data class Desktop(val code:Long?=null,val name:String?=null,val archived:Boolean=false,val unavailable:Boolean=false)

        // Read version name and code from the same package snapshot. An unavailable
        // package manager and an archived icon are both distinct from an installed APK.
        fun desktop(pm:PackageManager):Desktop {
            val pkg=LocalContainerRuntime.GAME_PACKAGE
            return try {
                val info=packageInfo(pm,pkg)
                if(Build.VERSION.SDK_INT>=35 && info.applicationInfo?.isArchived==true)Desktop(archived=true)
                else Desktop(info.versionCodeCompat(),info.versionName)
            } catch (_:PackageManager.NameNotFoundException) {
                val archived=Build.VERSION.SDK_INT>=35 && runCatching {
                    pm.getApplicationInfo(pkg,PackageManager.ApplicationInfoFlags.of(PackageManager.MATCH_ARCHIVED_PACKAGES)).isArchived
                }.getOrDefault(false)
                Desktop(archived=archived)
            } catch (_:RuntimeException) { Desktop(unavailable=true) }
        }

        fun installedVersionName(packageManager: PackageManager): String? =
            packageInfo(packageManager, LocalContainerRuntime.GAME_PACKAGE).versionName

        fun installedVersionCode(
            packageManager: PackageManager,
            packageName: String = LocalContainerRuntime.GAME_PACKAGE
        ): Long = packageInfo(packageManager, packageName).versionCodeCompat()

        private fun packageInfo(packageManager: PackageManager, packageName: String): PackageInfo =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(packageName, 0)
            }

        private fun PackageInfo.versionCodeCompat(): Long =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                longVersionCode
            } else {
                @Suppress("DEPRECATION")
                versionCode.toLong()
            }
    }
}

data class InstalledGameImport(
    val packageName: String,
    val versionCode: Long,
    val splitApkPaths: List<String>
)
