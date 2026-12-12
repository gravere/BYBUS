package com.example.limbuszhcn.container

import com.lody.virtual.helper.compat.LimbusSafetyAlert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import kotlin.io.path.readText
import kotlin.io.path.writeText

/** Replays the host's reporting decisions, not the game's termination or its security checks. */
class Issue116123StartupReceiptTest {
    @get:Rule val temporary = TemporaryFolder()
    private val root get() = temporary.root.toPath().resolve("translation-index")

    private fun start(): RuntimeReceipt = RuntimeReceipt(root).also { receipt ->
        receipt.beginLaunch(296)
        val request = root.resolve("launch.request").readText().trim()
        root.resolve("runtime-state.properties").writeText(
            "request=$request\npid=101\nstate=hooks_installed\nfontState=ready"
        )
    }

    private fun exit(pid: Int = 101, version: Long = 296L): GameProcessExit =
        GameProcessExit(pid, Files.getLastModifiedTime(root.resolve("launch.request")).toMillis() + 5_000L,
            "Android 记录到游戏进程收到了信号 9。", gameCheckpoint = true, versionCode = version)

    @Test fun official50048TakesPriorityOverGenericProcessExitForTheSameLaunch() {
        val receipt = start()
        assertTrue(receipt.recordSafetyAlert(101, LimbusSafetyAlert.summarize(2, "Error code: 50048")))
        val status = receipt.status(findExit = { exit() })
        assertTrue(status.launchInterrupted)
        assertEquals("游戏发出了安全提示", status.result)
        assertTrue(status.issue.orEmpty().contains("50048"))
        assertFalse(status.issue.orEmpty().contains("信号 9"))
    }

    @Test fun missingActivityOrUnfinishedTranslationDoesNotEstablishAProcessExit() {
        val receipt = start()
        assertFalse(receipt.status().launchInterrupted)
        val request = root.resolve("launch.request").readText().trim()
        root.resolve("runtime-state.properties").writeText(
            "request=$request\npid=101\nstate=hooks_failed\nfontState=pending")
        assertFalse(receipt.status().launchInterrupted)
        assertFalse(receipt.status(findExit = { exit().copy(timestamp = 1L) }).launchInterrupted)
        assertTrue(receipt.status(findExit = { exit() }).launchInterrupted)
        root.resolve("runtime-state.properties").writeText(
            "request=$request\npid=102\nstate=index_loaded\nfontState=pending")
        assertFalse(receipt.status(findExit = { exit() }).launchInterrupted)
    }

    @Test fun signalNineIsReportedAsSignalNotAsMemoryPressure() {
        val receipt = start()
        val status = receipt.status(findExit = { exit() })
        assertTrue(status.launchInterrupted)
        assertFalse(receipt.status(findExit = { exit(pid = 102) }).launchInterrupted)
        assertFalse(receipt.status(findExit = { exit(version = 295L) }).launchInterrupted)
        assertEquals("游戏在启动后不久退出", status.result)
        assertTrue(status.issue.orEmpty().contains("信号 9"))
        assertFalse(status.issue.orEmpty().contains("内存"))
        assertNull(receipt.status(findExit = { exit(pid = 102) }).issue)
        assertNull(receipt.status(findExit = { exit(version = 295L) }).issue)
    }
}
