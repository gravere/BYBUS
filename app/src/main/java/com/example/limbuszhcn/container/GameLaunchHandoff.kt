package com.example.limbuszhcn.container

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Per-Intent acknowledgment; returning from startActivity alone does not finish startup. */
internal class GameLaunchHandoff(private val packageName: String, private val userId: Int = 0) {
    private val completed = CountDownLatch(1)
    @Volatile private var opened = false

    @Synchronized private fun complete(success: Boolean) {
        if (completed.count == 0L) return
        opened = success
        completed.countDown()
    }

    fun onProviderClassMissing(actualPackage: String?, actualUser: Int) {
        if (actualPackage == packageName && actualUser == userId) complete(false)
    }

    fun onAppOpened(actualPackage: String?, actualUser: Int) {
        if (actualPackage == packageName && actualUser == userId) complete(true)
    }

    fun isOpened(actualPackage: String?, actualUser: Int): Boolean =
        actualPackage == packageName && actualUser == userId && opened

    fun await(timeoutMillis: Long = 30_000): Boolean {
        if (!completed.await(timeoutMillis, TimeUnit.MILLISECONDS)) {
            throw ContainerRuntimeUnavailableException("游戏未及时打开，请查看运行状态后重试；已有数据保留")
        }
        return opened
    }
}

/** Only a pre-Unity provider failure is retriable. Timeouts, denials and unrelated errors propagate. */
internal fun launchWithProviderRecovery(stopIncomplete: () -> Unit, attempt: () -> Boolean) {
    if (attempt()) return
    stopIncomplete()
    if (attempt()) return
    stopIncomplete()
    throw ContainerRuntimeUnavailableException("游戏启动组件未能初始化，请重新启动游戏。已保留原数据")
}

/**
 * The activity callback can beat binder death and Android exit history. Sample once
 * more on the launch worker only while the game is still starting. Never stop a
 * process or start another one from an exit observation.
 */
internal fun confirmGameHandoff(
    readStatus: () -> RuntimeLaunchStatus,
    running: () -> Boolean,
    waitForExitHistory: () -> Unit
): Pair<Boolean, RuntimeLaunchStatus> {
    val initial = readStatus()
    val status = if (initial.awaitingGame && !initial.launchInterrupted) {
        waitForExitHistory()
        readStatus()
    } else initial
    return (!status.earlyGameExit && running()) to status
}
