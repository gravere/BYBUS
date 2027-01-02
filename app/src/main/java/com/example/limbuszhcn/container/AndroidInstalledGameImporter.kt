package com.example.limbuszhcn.container

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.VersionedPackage
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File

enum class DesktopAvailability { Missing, Installed, Archived, Disabled, Unavailable, CopyOnly }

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
        data class Desktop(val code:Long?=null,val name:String?=null,
            val availability:DesktopAvailability=if(code==null)DesktopAvailability.Missing else DesktopAvailability.Installed) {
            val followCode:Long? get()=code.takeIf { availability==DesktopAvailability.Installed }
        }

        private data class Probe(val desktop:Desktop,val files:List<String> = emptyList())

        fun desktop(context:Context):Desktop = probe(context).desktop

        // Only called after the user requests an independent copy. Re-read instead of
        // relying on UI state. The import transaction seals and verifies every split.
        internal fun copySource(context:Context):InstalledGameImport {
            val result=probe(context)
            val code=requireNotNull(result.desktop.code) { "无法读取桌面原版，请重新检测或导入完整安装包" }
            require(result.files.isNotEmpty() && result.files.all { File(it).isFile && File(it).canRead() }) {
                "无法读取已安装游戏的完整 APK 集合"
            }
            return InstalledGameImport(LocalContainerRuntime.GAME_PACKAGE,code,result.files)
        }

        private fun probe(context:Context):Probe {
            val pm=context.packageManager
            val pkg=LocalContainerRuntime.GAME_PACKAGE
            return try {
                val primary=try { packageInfo(pm,pkg) } catch (_:PackageManager.NameNotFoundException) { null }
                val info=primary ?: try {
                    // A separate exact-package query can recover a stale negative on app replacement.
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(VersionedPackage(pkg,PackageManager.VERSION_CODE_HIGHEST),0)
                } catch (_:PackageManager.NameNotFoundException) { null }
                val app=info?.applicationInfo ?: application(context,pkg) ?: return Probe(Desktop())
                if(Build.VERSION.SDK_INT>=35 && app.isArchived)return Probe(Desktop(availability=DesktopAvailability.Archived))
                val files=DesktopSource.paths(pkg,app.packageName,
                    app.flags and ApplicationInfo.FLAG_INSTALLED!=0,
                    android.os.UserHandle.getUserHandleForUid(app.uid)==android.os.Process.myUserHandle(),
                    app.sourceDir,app.splitSourceDirs.orEmpty().toList())
                    ?:return Probe(Desktop(availability=DesktopAvailability.Unavailable))
                if(!app.enabled)return Probe(Desktop(availability=DesktopAvailability.Disabled))
                if(!files.all { File(it).isFile && File(it).canRead() })
                    return Probe(Desktop(availability=DesktopAvailability.Unavailable))
                // A launcher entry alone does not establish a runnable installation.
                // Follow-system also requires the normal package lookup in the game process.
                @Suppress("DEPRECATION")
                val base=info ?: pm.getPackageArchiveInfo(files.first(),0)
                if(base?.packageName!=pkg||base.versionCodeCompat()<=0L)return Probe(Desktop(availability=DesktopAvailability.Unavailable))
                val mode=if(primary?.applicationInfo==null)DesktopAvailability.CopyOnly else DesktopAvailability.Installed
                Probe(Desktop(base.versionCodeCompat(),base.versionName,mode),files)
            } catch (_:RuntimeException) { Probe(Desktop(availability=DesktopAvailability.Unavailable)) }
        }

        @Suppress("DEPRECATION")
        private fun application(context:Context,pkg:String):ApplicationInfo? {
            val pm=context.packageManager
            return try {
                if(Build.VERSION.SDK_INT>=35)pm.getApplicationInfo(pkg,
                    PackageManager.ApplicationInfoFlags.of(PackageManager.MATCH_ARCHIVED_PACKAGES))
                else pm.getApplicationInfo(pkg,0)
            } catch (_:PackageManager.NameNotFoundException) {
                try {
                    context.getSystemService(LauncherApps::class.java)?.getApplicationInfo(pkg,0,android.os.Process.myUserHandle())
                } catch (_:PackageManager.NameNotFoundException) { null }
            }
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

/** Never copy from a different Android user, an archived entry or an ambiguous split list. */
internal object DesktopSource {
    fun paths(expected:String,actual:String?,installed:Boolean,ownUser:Boolean,base:String?,splits:List<String>):List<String>? {
        if(expected!=actual||!installed||!ownUser||base.isNullOrBlank())return null
        val paths=listOf(base)+splits
        if(paths.any { !it.startsWith("/") || !it.endsWith(".apk") || "/../" in it } ||
            paths.distinct().size!=paths.size)return null
        return paths
    }
}
