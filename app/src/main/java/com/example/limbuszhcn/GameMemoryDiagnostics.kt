package com.example.limbuszhcn

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.Debug
import android.os.Process
import android.os.SystemClock
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Suppress redundant expensive work while a game process is in the background.
 * Preserve the startup samples and the numeric heartbeat under load. */
internal object GameDiagnosticCadence {
    fun lightMemory(cause: String, age: Long, interval: Long, importance: Int): Boolean {
        if (cause == "periodic" && age < 5_000) return true
        if (age < 90_000 || importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) return false
        // OEMs can dispatch several consecutive trims in the same pressure event.
        // Each still gets an RSS/pressure record, without walking the entire heap again.
        return if (cause.startsWith("trim_")) interval in 0 until 30_000L
            else cause == "periodic" && interval in 0 until 120_000L
    }

    fun heavyInterval(cpuMs:Long,wallMs:Long)=wallMs in 4000L..120000L && cpuMs>=wallMs*2

    fun deferFullSample(age:Long,interval:Long,pressure:Boolean,trim:Boolean)=
        pressure && age>=60_000 && interval in 0L until (if(trim)15_000L else 90_000L)

    fun faultIntervalSeconds(age:Long,importance:Int,pressure:Boolean=false)=when {
        age>=90_000 && importance>=ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED -> 30
        age>=60_000 && pressure -> 15
        else -> 5
    }
}

/** Numeric, own-process observations only. No foreground service or wake lock. */
internal object GameMemoryDiagnostics {
    private var started = false

    @Synchronized
    fun start(context: Context, guest: Application) {
        if (started) return
        val since = SystemClock.elapsedRealtime()
        val executor = Executors.newSingleThreadScheduledExecutor { task ->
            Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                task.run()
            }, "bybus-memory").apply { isDaemon = true }
        }
        val pendingTrim = AtomicBoolean()
        val trimLevel = AtomicInteger()
        var lastNetwork = ""
        var lastFullSample = since
        // Never change a player's frame limit or pause the guest to run diagnostics.
        val underLoad=AtomicBoolean()
        var lastCpu = Process.getElapsedCpuTime()
        var lastWall = since
        fun sample(cause: String) {
            runCatching {
                val now=SystemClock.elapsedRealtime()
                // A full PSS walk of a large Unity process can consume a sizeable
                // fraction of a background CPU interval. Retain startup and trim
                // evidence, plus RSS and system pressure at the normal cadence.
                val importance=ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState).importance
                // Do not walk all of Unity's memory maps while its first Activity is binding.
                // Keep immediate RSS/pressure, then full PSS from the five-second sample or trim.
                val cpu = Process.getElapsedCpuTime()
                if(now-lastWall>=4000)underLoad.set(GameDiagnosticCadence.heavyInterval(cpu-lastCpu,now-lastWall))
                val light = GameDiagnosticCadence.lightMemory(cause,now-since,now-lastFullSample,importance) ||
                    GameDiagnosticCadence.deferFullSample(now-since,now-lastFullSample,underLoad.get(),cause.startsWith("trim_"))
                val cost = "cpuDeltaMs=${cpu - lastCpu} wallDeltaMs=${now - lastWall}"
                lastCpu = cpu
                lastWall = now
                val memory=if(light) "pid=${Process.myPid()} importance=$importance rssKb=${rssKb()} pssDeferred=true ${systemSnapshot(context)}"
                    else snapshot(context,importance).also{lastFullSample=now}
                PersistentDiagnosticLog.info("GameMemory",
                    "cause=$cause ageMs=${now-since} $memory $cost")
                val network = gameNetworkSnapshot(context)
                if (network != lastNetwork) {
                    lastNetwork = network
                    PersistentDiagnosticLog.info("GameNetwork", network)
                }
            } // Diagnostic failures must not end the task or affect the game.
        }
        val callbacks = object : ComponentCallbacks2 {
            override fun onConfigurationChanged(newConfig: Configuration) = Unit
            override fun onLowMemory() = queueMemorySample(-1)
            override fun onTrimMemory(level: Int) = queueMemorySample(level)

            private fun queueMemorySample(level: Int) {
                trimLevel.set(level)
                if (!pendingTrim.compareAndSet(false, true)) return
                runCatching {
                    executor.execute {
                        try { sample("trim_${trimLevel.get()}") }
                        finally { pendingTrim.set(false) }
                    }
                }.onFailure { pendingTrim.set(false) }
            }
        }
        try {
            guest.registerComponentCallbacks(callbacks)
            executor.scheduleWithFixedDelay({ sample("periodic") }, 0, 30, TimeUnit.SECONDS)
            // A repeatable ~19-second exit used to fall between the first two samples.
            // Add only ten startup samples; retain the original long-running cadence.
            for (seconds in listOf(5L, 10L, 15L, 20L, 25L, 35L, 40L, 45L, 50L, 55L)) {
                executor.schedule({ sample("startup") }, seconds, TimeUnit.SECONDS)
            }
            started = true
        } catch (_: RuntimeException) {
            guest.unregisterComponentCallbacks(callbacks)
            executor.shutdownNow()
        }
        if (!started) return
        // Log-service or file-pruning failures must not stop numeric memory samples.
        val faultExecutor = Executors.newSingleThreadScheduledExecutor { task ->
            Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                task.run()
            }, "bybus-fault").apply { isDaemon = true }
        }
        runCatching {
            val faults = GameFaultDiagnostics(context)
            val startup = GameStartupThreads()
            var lastFaultAt = 0L
            faultExecutor.scheduleWithFixedDelay({
                runCatching { startup.sample() }
                runCatching {
                    val now = SystemClock.elapsedRealtime()
                    val importance = ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState).importance
                    val interval = GameDiagnosticCadence.faultIntervalSeconds(now - since, importance,underLoad.get())
                    if (interval == 5 || now - lastFaultAt >= interval * 1000L) {
                        lastFaultAt = now
                        faults.sample(interval)
                    }
                }
            }, 0, 5, TimeUnit.SECONDS)
        }.onFailure { faultExecutor.shutdownNow() }
    }

    internal fun snapshot(context: Context, importance:Int=ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState).importance): String {
        val memory = Debug.MemoryInfo()
        Debug.getMemoryInfo(memory)
        val runtime = Runtime.getRuntime()
        return "pid=${Process.myPid()} importance=$importance pssKb=${memory.totalPss} " +
            "privateDirtyKb=${memory.totalPrivateDirty} rssKb=${rssKb()} " +
            "${breakdown(memory)} " +
            "nativeAllocatedBytes=${Debug.getNativeHeapAllocatedSize()} " +
            "javaUsedBytes=${runtime.totalMemory() - runtime.freeMemory()} javaLimitBytes=${runtime.maxMemory()} " +
            systemSnapshot(context)
    }

    // Reuse the same Debug snapshot: no extra /proc scan or faster polling.
    // These are Android's summary buckets, not allocator live-byte counters.
    private fun breakdown(memory: Debug.MemoryInfo): String = listOf(
        "java-heap" to "memoryJavaKb", "native-heap" to "memoryNativeKb",
        "code" to "memoryCodeKb", "stack" to "memoryStackKb",
        "graphics" to "memoryGraphicsKb", "private-other" to "memoryPrivateOtherKb",
        "system" to "memorySystemKb", "total-swap" to "memorySwapKb"
    ).joinToString(" ") { (stat, field) ->
        val value = runCatching { memory.getMemoryStat("summary.$stat")?.toLongOrNull() }
            .getOrNull()?.takeIf { it >= 0 } ?: -1L
        "$field=$value"
    }

    internal fun systemSnapshot(context: Context): String = runCatching {
        val manager = context.getSystemService(ActivityManager::class.java)
        val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        val reports = if (Build.VERSION.SDK_INT >= 30) ActivityManager.isLowMemoryKillReportSupported().toString()
            else "unavailable"
        "systemTotalBytes=${memory.totalMem} systemAvailableBytes=${memory.availMem} " +
            "systemThresholdBytes=${memory.threshold} systemLowMemory=${memory.lowMemory} lowMemoryKillReportSupported=$reports"
    }.getOrDefault("systemMemory=unavailable")

    private fun rssKb(): Long = runCatching {
        File("/proc/self/status").bufferedReader().use { reader ->
            repeat(128) {
                val line = reader.readLine() ?: return@use -1L
                if (line.startsWith("VmRSS:")) {
                    return@use line.removePrefix("VmRSS:").trim().substringBefore(' ')
                        .toLongOrNull()?.takeIf { it >= 0 } ?: -1L
                }
            }
            -1L
        }
    }.getOrDefault(-1L)
}
