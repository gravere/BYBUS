package com.example.limbuszhcn.container

import com.example.limbuszhcn.storage.AtomicFiles
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.Properties
import com.lody.virtual.helper.compat.LimbusSafetyAlert
import kotlin.io.path.readText
import kotlin.io.path.writeText

internal data class RuntimeLaunchStatus(
    val startedAtMillis: Long? = null,
    val result: String = "尚无启动记录",
    val translation: String = "尚未加载",
    val font: String = "尚未加载",
    val issue: String? = null,
    val launchInterrupted: Boolean = false,
    val awaitingGame: Boolean = false,
    val earlyGameExit: Boolean = false,
    val googleReturnExit: Boolean = false
)

internal data class GameProcessExit(
    val pid: Int, val timestamp: Long, val detail: String,
    val gameCheckpoint: Boolean = false, val versionCode: Long? = null,
    val reason: Int? = null, val status: Int? = null
)

/** A request token prevents a prior process's response from being mistaken for the new launch. */
internal class RuntimeReceipt(private val indexRoot: Path) {
    fun beginLaunch(versionCode: Long? = null) {
        Files.createDirectories(indexRoot)
        val indexMode = TranslationIndexStore(indexRoot).selectRuntimeIndex()
        val mode = if (LiveTranslationStore(indexRoot.parent).read() != null) "live" else indexMode
        indexRoot.resolve("launch-mode.txt").writeText(mode + "\n", Charsets.UTF_8)
        val temp = indexRoot.resolve("launch.request.tmp")
        val request = UUID.randomUUID().toString()
        temp.writeText(request + "\n")
        AtomicFiles.move(temp, indexRoot.resolve("launch.request"), true)
        AtomicFiles.properties(indexRoot.resolve("launch-context.properties"), Properties().apply {
            setProperty("request", request)
            versionCode?.takeIf { it > 0 }?.let { setProperty("appVersionCode", it.toString()) }
        })
        Files.deleteIfExists(indexRoot.resolve("runtime-state.properties"))
        for (name in listOf("font-state.log", "font-hooks.log", "ego-passive-heading.log", "integrity-state.log", "billing-state.log", "google-auth-state.log", "network-state.log", "safety-alert.properties")) {
            Files.deleteIfExists(indexRoot.resolve(name))
        }
        runCatching { Files.deleteIfExists(indexRoot.resolve("game-exit.properties")) }
    }

    /** Called in the container server before forwarding the game's own safety dialog. */
    fun recordSafetyAlert(callerPid: Int, summary: LimbusSafetyAlert.Summary): Boolean {
        require(callerPid > 0)
        val request = currentRequest() ?: return false
        val runtime = readReceipt("runtime-state.properties")
        if (runtime.getProperty("request") == request &&
            runtime.getProperty("pid")?.toIntOrNull()?.let { it != callerPid } == true) return false
        val values = Properties().apply {
            setProperty("request", request)
            setProperty("pid", callerPid.toString())
            setProperty("timeMillis", System.currentTimeMillis().toString())
            setProperty("type", summary.type.toString())
            setProperty("codes", summary.codes)
            setProperty("category", summary.category)
            setProperty("messagePresent", summary.messagePresent.toString())
            setProperty("messageTruncated", summary.messageTruncated.toString())
        }
        AtomicFiles.properties(indexRoot.resolve("safety-alert.properties"), values)
        return true
    }

    fun diagnosticSummary(
        installedVersionCode: Long? = null, lastUpdateTime: Long? = null,
        findExit: ((Int) -> GameProcessExit?)? = null,
        readGameExitCodes: ((Int, Long) -> List<String>)? = null
    ): String = buildString {
        val request = currentRequest()
        val receipt = readReceipt("runtime-state.properties")
        val current = request != null && receipt.getProperty("request") == request
        appendLine("translationLaunchMode=${launchMode()}")
        appendLine("runtimeReceiptCurrent=$current")
        val launchCode = launchVersion(request)
        appendLine("runtimeLaunchAppVersionCode=${launchCode ?: "unavailable"}")
        appendLine("runtimeLaunchRelation=" + when {
            launchCode != null && installedVersionCode != null ->
                if (launchCode == installedVersionCode) "same_build" else "different_build"
            request != null && lastUpdateTime != null && requestTimeMillis()?.let { it < lastUpdateTime } == true -> "before_app_update"
            else -> "unknown"
        })
        if (request != null && current) {
            val state = receipt.getProperty("state").takeIf {
                it in setOf("hooks_installed", "index_loaded", "no_index", "hooks_failed")
            } ?: "unknown"
            val font = receipt.getProperty("fontState").takeIf { it in setOf("pending", "ready", "failed") } ?: "unknown"
            appendLine("runtimeState=$state")
            appendLine("runtimeFontState=$font")
            for (key in listOf("pid", "entries", "terms", "fontAttempts", "liveResources", "liveResourceMerges")) {
                appendLine("runtime_$key=${receipt.getProperty(key)?.toLongOrNull()?.takeIf { it >= 0 } ?: -1}")
            }
            val started = requestTimeMillis()
            val pid = receipt.getProperty("pid")?.toIntOrNull()
            if (started != null && currentRequest() == request) {
                appendLine("runtimeLaunchAtMillis=$started")
                if (pid != null && pid > 0) {
                    // A current receipt is not a liveness proof: a killed game can leave
                    // index_loaded/font=pending behind. Join only this attempt's Android
                    // exit record, with the same identity fence as the launcher status.
                    val exit = runCatching { findExit?.invoke(pid) }.getOrNull()
                        ?.takeIf { matchesLaunchExit(it, pid, started, launchCode) }
                    val codes = if (matchesRuntime(request, pid)) savedExitCodes(request, pid).ifEmpty {
                        safeCodes(runCatching { readGameExitCodes?.invoke(pid, started).orEmpty() }
                            .getOrDefault(emptyList()))
                    } else ""
                    when {
                        !matchesRuntime(request, pid) -> appendLine("runtimeLifecycle=changed_during_export")
                        exit == null -> appendLine("runtimeLifecycle=not_established")
                        else -> {
                            appendLine("runtimeLifecycle=process_exit_observed")
                            appendLine("runtimeExitPid=${exit.pid}")
                            appendLine("runtimeExitAtMillis=${exit.timestamp}")
                            appendLine("runtimeExitGameCheckpoint=${exit.gameCheckpoint}")
                            appendLine("runtimeExitVersionCode=${exit.versionCode?.takeIf { it > 0 } ?: -1}")
                            appendLine("runtimeExitReason=${exit.reason?.takeIf { it in 0..255 } ?: -1}")
                            appendLine("runtimeExitStatus=${exit.status?.takeIf { it in 0..255 } ?: -1}")
                            // A signal status alone identifies neither its sender nor a
                            // memory/security cause. Do not promote it into a diagnosis.
                        }
                    }
                    if (codes.isNotEmpty() && matchesRuntime(request, pid)) {
                        appendLine("gameReportedExitCodes=$codes")
                    }
                }
            }
        }
        // Exit and own-log readers can outlive this export's launch/PID snapshot.
        // A new attempt's diagnostics must never be attached to this attempt's PID.
        val expectedPid = receipt.getProperty("pid")?.toIntOrNull()?.takeIf { current && it > 0 }
        val alert = request?.let { expectedRequest ->
            currentSafetyAlert()?.takeIf {
                it.getProperty("request") == expectedRequest &&
                    if (expectedPid == null) currentRequest() == expectedRequest
                    else it.getProperty("pid")?.toIntOrNull() == expectedPid &&
                        matchesRuntime(expectedRequest, expectedPid)
            }
        }
        appendLine("safetyAlertObserved=${alert != null}")
        if (alert != null) {
            appendLine("safetyAlertCodes=${safeCodes(alert).ifEmpty { "unknown" }}")
            appendLine("safetyAlertType=${alert.getProperty("type")?.toIntOrNull()?.takeIf { it in 0..255 } ?: -1}")
            appendLine("safetyAlertCategory=${alert.getProperty("category").takeIf {
                it in setOf("root", "emulator", "debugger", "integrity", "blacklist", "work_profile")
            } ?: "unknown"}")
        }
    }

    private fun readReceipt(name: String): Properties = runCatching {
        val file = indexRoot.resolve(name)
        require(Files.size(file) <= 4096)
        AtomicFiles.readProperties(file)
    }.getOrDefault(Properties())

    private fun currentRequest(): String? = runCatching {
        val file = indexRoot.resolve("launch.request")
        require(Files.size(file) <= 64)
        file.readText().trim().takeIf { UUID.fromString(it).toString() == it }
    }.getOrNull()

    private fun launchVersion(request: String?): Long? = readReceipt("launch-context.properties")
        .takeIf { request != null && it.getProperty("request") == request }
        ?.getProperty("appVersionCode")?.toLongOrNull()?.takeIf { it > 0 }

    private fun requestTimeMillis() = runCatching { Files.getLastModifiedTime(indexRoot.resolve("launch.request")).toMillis() }
        .getOrNull()?.takeIf { it > 0 }

    private fun launchMode(): String = runCatching {
        val file = indexRoot.resolve("launch-mode.txt")
        require(Files.size(file) <= 16)
        file.readText().trim().takeIf { it in setOf("none", "startup", "full", "live") } ?: "unknown"
    }.getOrDefault("unknown")

    private fun currentSafetyAlert(): Properties? {
        val request = currentRequest() ?: return null
        val alert = readReceipt("safety-alert.properties")
        if (alert.getProperty("request") != request) return null
        val runtime = readReceipt("runtime-state.properties")
        if (runtime.getProperty("request") == request && runtime.getProperty("pid") != null &&
            runtime.getProperty("pid") != alert.getProperty("pid")) return null
        return alert
    }

    private fun safeCodes(alert: Properties): String = safeCodes(alert.getProperty("codes", "").split(','))

    private fun safeCodes(codes: List<String>): String =
        codes.filter { it.matches(EXIT_CODE) }.distinct().take(8).joinToString(",")

    private fun matchesRuntime(request: String, pid: Int): Boolean {
        val runtime = readReceipt("runtime-state.properties")
        return runtime.getProperty("request") == request && runtime.getProperty("pid")?.toIntOrNull() == pid &&
            currentRequest() == request
    }

    private fun matchesLaunchExit(exit: GameProcessExit, pid: Int, started: Long, versionCode: Long?): Boolean =
        exit.pid == pid && exit.timestamp >= started &&
            (versionCode == null || exit.versionCode == null || versionCode == exit.versionCode) &&
            (exit.gameCheckpoint || exit.timestamp - started <= 30_000L)

    private fun savedExitCodes(request: String, pid: Int): String {
        val saved = readReceipt("game-exit.properties")
        return if (saved.getProperty("request") == request && saved.getProperty("pid")?.toIntOrNull() == pid)
            safeCodes(saved) else ""
    }

    // The host launch worker is the only writer. Exporters can still read while the file is replaced.
    private fun saveExitCodes(request: String, pid: Int, observed: List<String>): String {
        val codes = safeCodes(observed)
        if (codes.isEmpty() || !matchesRuntime(request, pid)) return ""
        val record = Properties().apply {
            setProperty("request", request)
            setProperty("pid", pid.toString())
            setProperty("codes", codes)
        }
        runCatching { AtomicFiles.properties(indexRoot.resolve("game-exit.properties"), record) }
        return codes
    }

    fun status(
        readGameExitCodes: ((Int, Long, Long) -> List<String>)? = null,
        findExit: ((Int) -> GameProcessExit?)? = null
    ): RuntimeLaunchStatus = readStatus(readGameExitCodes, findExit, includeFaults = true)

    private fun readStatus(
        readGameExitCodes: ((Int, Long, Long) -> List<String>)?,
        findExit: ((Int) -> GameProcessExit?)?,
        includeFaults: Boolean
    ): RuntimeLaunchStatus {
        val request = currentRequest() ?: return RuntimeLaunchStatus()
        val time = requestTimeMillis()
        val receipt = readReceipt("runtime-state.properties").takeIf { it.getProperty("request") == request }
        val state = receipt?.getProperty("state")
        val font = when (receipt?.getProperty("fontState")) {
            "ready" -> "已加载"
            "failed" -> "加载失败"
            "pending" -> "等待游戏加载"
            else -> "尚未收到确认"
        }
        val translation = when (state) {
            "hooks_installed" -> if ((receipt?.getProperty("liveResourceMerges")?.toLongOrNull() ?: 0) > 0)
                "已读取汉化文本" else "已加载汉化功能"
            "index_loaded" -> "等待游戏加载"
            "no_index" -> "缺少汉化文件"
            "hooks_failed" -> "加载失败"
            else -> "尚未收到确认"
        }
        val basicResult = when {
            state == "hooks_installed" && font == "已加载" -> "汉化与字体已加载"
            state != null -> "已收到游戏响应"
            else -> "尚未收到游戏响应"
        }
        if (!includeFaults) return RuntimeLaunchStatus(time, basicResult, translation, font)
        // A callback that outlives its original launch may refresh neutral progress,
        // but only a new independent read may report the replacement's diagnostics.
        fun refreshProgress() = readStatus(null, null, includeFaults = false)
        val pid = receipt?.getProperty("pid")?.toIntOrNull()
        fun sameAttemptAlert(): Properties? = currentSafetyAlert()
            ?.takeIf { it.getProperty("request") == request && currentRequest() == request &&
                (pid == null || it.getProperty("pid")?.toIntOrNull() == pid) }
        var alert = sameAttemptAlert()
        // Keep the legacy early-exit window for old, unidentified slot records.
        // New GAME_BOUND checkpoints identify an actual game process, including late battle exits.
        val launchCode = launchVersion(request)
        var checkedExit = false
        val exit = if (alert == null && time != null && pid != null && pid > 0 && findExit != null) {
            checkedExit = true
            runCatching { findExit(pid) }.getOrNull()?.takeIf { matchesLaunchExit(it, pid, time, launchCode) }
        } else null
        // The game can record its own alert while the host queries Android exit history.
        // Keep precedence within this display sample without borrowing another attempt's alert.
        // Even a null/failed lookup can have crossed a fresh launch or PID replacement.
        if (checkedExit && (pid == null || !matchesRuntime(request, pid))) return refreshProgress()
        if (checkedExit) alert = sameAttemptAlert()
        var checkedExitCodes = false
        val codes = if (alert == null && pid != null && pid > 0 && time != null) {
            savedExitCodes(request, pid).ifEmpty {
                if (exit != null && readGameExitCodes != null && System.currentTimeMillis() - exit.timestamp in 0..300_000L) {
                    checkedExitCodes = true
                    val observed = runCatching {
                        readGameExitCodes(pid, maxOf(time, exit.timestamp - 60_000L), exit.timestamp)
                    }.getOrDefault(emptyList())
                    saveExitCodes(request, pid, observed)
                } else ""
            }
        } else ""
        if (checkedExitCodes) alert = sameAttemptAlert()
        if (checkedExit && (pid == null || !matchesRuntime(request, pid))) return refreshProgress()
        // Only the matching process, build and launch may offer a desktop start.
        // Android's exit reason alone cannot identify who sent a signal.
        val waiting = state == "index_loaded" && receipt?.getProperty("fontState") == "pending"
        val earlyExit = waiting && alert == null && codes.isEmpty() && exit != null &&
            time != null && exit.timestamp - time in 0L..30_000L && exit.gameCheckpoint &&
            launchCode != null && launchCode == exit.versionCode &&
            exit.reason == android.app.ApplicationExitInfo.REASON_SIGNALED && exit.status == 9
        // A return receipt is not proof of successful game authentication.
        // Correlate only the matching build, launch, game process and OS exit.
        val googleExit = alert==null && codes.isEmpty() && exit!=null && time!=null &&
            exit.gameCheckpoint && launchCode!=null && launchCode==exit.versionCode &&
            exit.reason==android.app.ApplicationExitInfo.REASON_SIGNALED && exit.status==11 &&
            googleReturnedBeforeExit(request,time,exit)
        if(googleExit && exit!=null && !matchesRuntime(request,exit.pid))return refreshProgress()
        val issue = alert?.let(::safetyMessage)
            ?: codes.takeIf { it.isNotEmpty() }?.let { "游戏报告了退出错误码 ${it.replace(",", "、")}。" }
            ?: exit?.detail
            ?: when {
                state == "hooks_failed" -> "汉化功能未能加载，可尝试修复或导出诊断。"
                state == "no_index" -> "汉化文件未就绪，请使用修复功能。"
                receipt?.getProperty("fontState") == "failed" -> "中文字体加载失败，请使用修复功能。"
                else -> null
            }
        return RuntimeLaunchStatus(time, when {
            alert != null -> "游戏发出了安全提示"
            exit != null && time != null && exit.timestamp - time > 30_000L -> "游戏运行中已退出"
            codes.isNotEmpty() || exit != null -> "游戏在启动后不久退出"
            issue != null -> "启动时出现问题"
            else -> basicResult
        }, translation, font, issue, launchInterrupted = alert != null || exit != null || codes.isNotEmpty(),
            awaitingGame = waiting && issue == null, earlyGameExit = earlyExit, googleReturnExit = googleExit)
    }

    private fun googleReturnedBeforeExit(request:String,started:Long,exit:GameProcessExit):Boolean = runCatching {
        val path=indexRoot.resolve("google-auth-state.log")
        if(!Files.isRegularFile(path,java.nio.file.LinkOption.NOFOLLOW_LINKS) || Files.size(path) !in 1..32768L)
            return@runCatching false
        var chooser:Int?=null
        var returned:Long?=null
        var previous:Long?=null
        var player=false
        val record=Regex("""time=([0-9]{1,14}) pid=([0-9]{1,9}) request=$request event=([A-Z_]{1,36}) result=(-?[0-9]+) present=([01])""")
        Files.newBufferedReader(path).useLines { lines ->
            lines.forEach { line ->
                val m=record.matchEntire(line)?:return@forEach
                val at=m.groupValues[1].toLong()
                if(at !in started..exit.timestamp)return@forEach
                val sender=m.groupValues[2].toInt()
                when(m.groupValues[3]) {
                    "BRIDGE_START" -> {
                        previous=returned
                        returned=null
                        player=false
                        chooser=sender.takeIf { m.groupValues[5]=="1" }
                    }
                    "BRIDGE_FAILED" -> { chooser=null;returned=null;previous=null }
                    "BRIDGE_RESULT" -> {
                        if(sender!=chooser)return@forEach
                        chooser=null
                        returned=at.takeIf { m.groupValues[4]=="-1" && m.groupValues[5]=="1" }
                    }
                    "PLAYER_RESUMED","PLAYER_FOCUSED" -> if(sender==exit.pid && at>=(returned?:Long.MAX_VALUE))player=true
                }
            }
        }
        val last=returned?:return@runCatching false
        exit.timestamp-last in 0..15_000L && (player || previous?.let{last-it in 1..120_000L}==true)
    }.getOrDefault(false)

    private fun safetyMessage(alert: Properties): String {
        val codes = safeCodes(alert)
        val label = if (codes.isEmpty()) "游戏安全提示（未提供编号）" else "游戏安全提示（$codes）"
        return "$label。错误信息已保存在本次运行记录中。"
    }

    private companion object {
        val EXIT_CODE = Regex("[1-9][0-9]{4}")
    }

    fun description(): String = runCatching {
        currentSafetyAlert()?.let { alert ->
            return safetyMessage(alert)
        }
        val request = indexRoot.resolve("launch.request").readText().trim()
        val receipt = AtomicFiles.readProperties(indexRoot.resolve("runtime-state.properties"))
        if (receipt.getProperty("request") != request) return "尚未收到本次游戏进程的确认"
        receipt.getProperty("pid")?.toIntOrNull()?.takeIf { it > 0 }?.let { pid ->
            val codes = savedExitCodes(request, pid)
            if (codes.isNotEmpty()) return "游戏在启动后退出（错误码 ${codes.replace(",", "、")}）。"
        }
        val detail = when (receipt.getProperty("state")) {
            "hooks_installed" -> when (receipt.getProperty("fontState")) {
                "failed" -> "上次启动：中文字体初始化失败，可导出诊断包"
                "pending" -> "上次启动：文本接管已加载，等待中文字体初始化"
                "ready" -> if (launchMode() == "startup")
                    "上次启动：启动页索引和字体已加载，完整汉化等待游戏资源下载"
                    else "上次启动：索引、文本接管和中文字体已加载"
                else -> "上次启动：索引和文本接管已加载，尚无字体确认"
            }
            "index_loaded" -> "上次启动：索引已加载，等待文本接管初始化"
            "no_index" -> "上次启动：资源准备模式，尚无可用索引"
            else -> "上次启动：文本接管未完成，可导出诊断包"
        }
        val profile = receipt.getProperty("nativeProfile", "")
        when {
            profile.isBlank() -> "$detail；当前游戏构建的底层兼容性未验证"
            else -> detail
        }
    }.getOrDefault("尚未收到游戏运行时确认；当前游戏构建的底层兼容性未验证")
}
