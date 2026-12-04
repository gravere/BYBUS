package com.example.limbuszhcn

import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/** Three startup-only observations. Never exports thread names, values or exception messages. */
internal class GameStartupThreads {
    private val started = SystemClock.elapsedRealtime()
    private var next = 0
    private val points = longArrayOf(10_000, 30_000, 60_000)

    fun sample() {
        val age = SystemClock.elapsedRealtime() - started
        if (next >= points.size || age < points[next]) return
        next++
        val requested = SystemClock.elapsedRealtime()
        Handler(Looper.getMainLooper()).post {
            PersistentDiagnosticLog.info("GameStartup", "mainHeartbeat ageMs=$age delayMs=${SystemClock.elapsedRealtime() - requested}")
        }
        runCatching {
            val snapshot = Thread.getAllStackTraces()
            val threads = selectStartupThreadSummaries(snapshot.mapNotNull { (thread, frames) ->
                startupThreadSummary(thread.name, thread.state, frames)
            })
            PersistentDiagnosticLog.info("GameStartup", "ageMs=$age enumerated=${snapshot.size} summarized=${threads.size}")
            threads.forEach { PersistentDiagnosticLog.info("GameStartup", "ageMs=$age $it") }
            if (snapshot.any { (thread, frames) -> thread.name == "UnityMain" && frames.any {
                    it.className == "java.lang.UNIXProcess" && it.methodName == "forkAndExec"
                } }) {
                val pid = android.os.Process.myPid()
                val tids = java.io.File("/proc/$pid/task").list().orEmpty().mapNotNull(String::toIntOrNull)
                var children = emptyList<Int>()
                runCatching { com.lody.virtual.client.NativeEngine.nativeReadExecLaunchTrace() }
                    .onSuccess { values ->
                        children = values.asList().chunked(3).take(16).mapNotNull { row ->
                            row.firstOrNull()?.takeIf { it in 1..Int.MAX_VALUE.toLong() }?.toInt()
                        }
                        val phases = execPhaseSnapshot(values)
                        PersistentDiagnosticLog.info("GameStartup", "ageMs=$age observedExecChildren=${phases.size}")
                        phases.forEach { PersistentDiagnosticLog.info("GameStartup", "ageMs=$age $it") }
                    }.onFailure {
                        PersistentDiagnosticLog.info("GameStartup", "ageMs=$age execPhases=unavailable")
                    }
                forkExecKernelSnapshot(pid, tids, children).forEach {
                    PersistentDiagnosticLog.info("GameStartup", "ageMs=$age $it")
                }
            }
        }.onFailure {
            PersistentDiagnosticLog.warn("GameStartup", "ageMs=$age enumeration=unavailable")
        }
    }
}

internal fun selectStartupThreadSummaries(summaries: List<String>): List<String> {
    fun priority(value: String) = when (value.substringBefore(' ')) {
        "thread=unity" -> 0
        "thread=main" -> 1
        "thread=cruise_observer", "thread=cruise_window" -> 2
        "thread=firebase" -> 3
        else -> 4
    }
    return summaries.distinct().sortedWith(compareBy(::priority).thenBy { it }).take(8)
}

internal fun startupThreadSummary(name: String, state: Thread.State, frames: Array<StackTraceElement>): String? {
    val role = when {
        name == "main" -> "main"
        name == "UnityMain" -> "unity"
        name == "bybus-game-observer" -> "cruise_observer"
        name == "bybus-window-observer" -> "cruise_window"
        name == "bybus-log-read" -> "diagnostic_reader"
        name == "bybus-log-cleanup" -> "diagnostic_cleanup"
        name == "bybus-fault" -> "diagnostic_sampler"
        frames.any { it.className.startsWith("com.google.firebase.") } -> "firebase"
        else -> return null
    }
    val stack = frames.take(12).map { frame ->
        val allowed = listOf("java.", "javax.", "android.", "com.android.internal.", "dalvik.",
            "com.unity3d.", "com.google.firebase.", "com.google.android.gms.", "com.lody.virtual.",
            "com.example.limbuszhcn.")
        if (allowed.none(frame.className::startsWith) ||
            !frame.className.matches(Regex("[A-Za-z0-9_.$]{1,200}")) ||
            !frame.methodName.matches(Regex("[A-Za-z0-9_$<>-]{1,120}"))) "external"
        else "${frame.className}.${frame.methodName}:${if (frame.isNativeMethod) "native" else frame.lineNumber.coerceAtLeast(0)}"
    }.joinToString(",")
    return "thread=$role state=${state.name} frames=$stack"
}
