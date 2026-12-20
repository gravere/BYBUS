package com.example.limbuszhcn.container

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import kotlin.io.path.readText
import kotlin.io.path.writeText

class Issue152ReceiptRaceTest {
    @get:Rule val temporary = TemporaryFolder()
    private val root get() = temporary.root.toPath()
    private val receipt get() = RuntimeReceipt(root)

    private fun record(pid: Int, state: String, font: String = "ready") {
        val request = root.resolve("launch.request").readText().trim()
        root.resolve("runtime-state.properties").writeText(
            "request="+request+"\npid="+pid+"\nstate="+state+"\nfontState="+font+"\n")
    }

    @Test fun aNullAndroidExitLookupDoesNotPublishThePreviousAttempt() {
        receipt.beginLaunch(371)
        record(101, "hooks_installed")
        val newAt = System.currentTimeMillis() + 2_000
        val status = receipt.status(findExit = {
            receipt.beginLaunch(371)
            Files.setLastModifiedTime(root.resolve("launch.request"), FileTime.fromMillis(newAt))
            null
        })
        assertEquals(newAt, status.startedAtMillis)
        assertEquals("尚未收到游戏响应", status.result)
        assertFalse(status.launchInterrupted)
    }

    @Test fun aNullAndroidExitLookupDoesNotPublishAStaleSameRequestPid() {
        receipt.beginLaunch(371)
        record(101, "hooks_installed")
        val status = receipt.status(findExit = {
            record(102, "index_loaded", "pending")
            null
        })
        assertEquals("已收到游戏响应", status.result)
        assertEquals("等待游戏加载", status.font)
        assertFalse(status.launchInterrupted)
    }

    @Test fun temporarilyUnavailableExitHistoryDoesNotFailTheLauncherRefresh() {
        receipt.beginLaunch(371)
        record(101, "index_loaded", "pending")
        val status = receipt.status(findExit = { throw SecurityException("test Android provider failure") })
        assertEquals("已收到游戏响应", status.result)
        assertNull(status.issue)
        assertFalse(status.launchInterrupted)
    }

    @Test fun unavailableOwnLogKeepsThePositivelyCorrelatedExitAndDoesNotInventACause() {
        receipt.beginLaunch(371)
        record(101, "index_loaded", "pending")
        val start = System.currentTimeMillis() - 6_000
        Files.setLastModifiedTime(root.resolve("launch.request"), FileTime.fromMillis(start))
        val status = receipt.status(
            readGameExitCodes={ _,_,_ -> throw IllegalStateException("test truncated log reader") },
            findExit={ GameProcessExit(101,start+5_600,"Android 记录到游戏进程收到了信号 9。",true,371,2,9) },
        )
        assertEquals("游戏在启动后不久退出", status.result)
        assertEquals("Android 记录到游戏进程收到了信号 9。", status.issue)
        assertTrue(status.launchInterrupted)
    }
}
