package com.example.limbuszhcn.container

import com.lody.virtual.helper.compat.LimbusSafetyAlert
import java.nio.file.Files
import java.nio.file.Path
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.io.path.readText
import kotlin.io.path.writeText

class RuntimeLateAlertTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun record(root: Path, pid: Int) {
        val request = root.resolve("launch.request").readText().trim()
        root.resolve("runtime-state.properties").writeText(
            "request=$request\npid=$pid\nstate=hooks_installed\n")
    }

    @Test fun sameAttemptFormalAlertRecordedDuringExitLookupHasPriority() {
        val root = temporary.newFolder("receipt").toPath()
        val receipt = RuntimeReceipt(root)
        receipt.beginLaunch()
        record(root, 101)
        val started = requireNotNull(receipt.status().startedAtMillis)
        val status = receipt.status(
            readGameExitCodes = { _, _, _ -> error("Exact alert already available") },
            findExit = {
                assertEquals(101, it)
                assertTrue(receipt.recordSafetyAlert(101, LimbusSafetyAlert.summarize(2, "Error code: 50048")))
                GameProcessExit(101, started, "Android reported signal 9")
            }
        )
        assertEquals("游戏发出了安全提示", status.result)
        assertTrue(status.issue.orEmpty().contains("50048"))
        assertFalse(Files.exists(root.resolve("game-exit.properties")))
    }

    @Test fun formalAlertRecordedDuringLogReadHasPriorityOverExtractedCode() {
        val root = temporary.newFolder("log").toPath()
        val receipt = RuntimeReceipt(root)
        receipt.beginLaunch()
        record(root, 101)
        val started = requireNotNull(receipt.status().startedAtMillis)
        val status = receipt.status(readGameExitCodes = { _, _, _ ->
            assertTrue(receipt.recordSafetyAlert(101, LimbusSafetyAlert.summarize(2, "Error code: 50048")))
            listOf("70034")
        }) { GameProcessExit(101, started, "Android reported signal 9") }
        assertEquals("游戏发出了安全提示", status.result)
        assertTrue(status.issue.orEmpty().contains("50048"))
        assertFalse(status.issue.orEmpty().contains("70034"))
    }

    @Test fun oldAttemptDoesNotBorrowNewAttemptsAlertWhenExitLookupReturnsAbsent() {
        val root = temporary.newFolder("superseded").toPath()
        val receipt = RuntimeReceipt(root)
        receipt.beginLaunch()
        record(root, 101)
        val status = receipt.status(findExit = {
            assertEquals(101, it)
            receipt.beginLaunch()
            record(root, 202)
            assertTrue(receipt.recordSafetyAlert(202, LimbusSafetyAlert.summarize(2, "Error code: 50048")))
            null
        })
        assertNull(status.issue)
        assertTrue(receipt.status().issue.orEmpty().contains("50048"))
    }

    @Test fun replacementPidAlertIsNotBorrowedDuringOldPidLogRead() {
        val root = temporary.newFolder("replaced-pid").toPath()
        val receipt = RuntimeReceipt(root)
        receipt.beginLaunch()
        record(root, 101)
        val started = requireNotNull(receipt.status().startedAtMillis)
        val status = receipt.status(readGameExitCodes = { _, _, _ ->
            record(root, 202)
            assertTrue(receipt.recordSafetyAlert(202, LimbusSafetyAlert.summarize(2, "Error code: 50048")))
            listOf("70034")
        }) { GameProcessExit(101, started, "Android reported signal 9") }
        assertNull(status.issue)
        assertFalse(status.launchInterrupted)
        assertFalse(Files.exists(root.resolve("game-exit.properties")))
        assertTrue(receipt.status().issue.orEmpty().contains("50048"))
    }

    @Test fun diagnosticExitLookupDoesNotExportReplacementRequestAlert() {
        val root = temporary.newFolder("export-new-request").toPath()
        val receipt = RuntimeReceipt(root)
        receipt.beginLaunch(371)
        record(root, 101)
        val summary = receipt.diagnosticSummary(installedVersionCode = 371, findExit = {
            assertEquals(101, it)
            receipt.beginLaunch(372)
            record(root, 202)
            assertTrue(receipt.recordSafetyAlert(202, LimbusSafetyAlert.summarize(2, "Error code: 50048")))
            null
        })
        assertTrue(summary.contains("runtime_pid=101\n"))
        assertTrue(summary.contains("runtimeLifecycle=changed_during_export\n"))
        assertTrue(summary.contains("safetyAlertObserved=false\n"))
        assertFalse(summary.contains("50048"))
        assertTrue(receipt.diagnosticSummary().contains("safetyAlertCodes=50048\n"))
    }

    @Test fun diagnosticCodeLookupDoesNotExportReplacementPidAlert() {
        val root = temporary.newFolder("export-replaced-pid").toPath()
        val receipt = RuntimeReceipt(root)
        receipt.beginLaunch(371)
        record(root, 101)
        val summary = receipt.diagnosticSummary(readGameExitCodes = { pid, _ ->
            assertEquals(101, pid)
            record(root, 202)
            assertTrue(receipt.recordSafetyAlert(202, LimbusSafetyAlert.summarize(2, "Error code: 50048")))
            listOf("70034")
        })
        assertTrue(summary.contains("runtimeLifecycle=changed_during_export\n"))
        assertTrue(summary.contains("safetyAlertObserved=false\n"))
        assertFalse(summary.contains("50048"))
        assertFalse(summary.contains("70034"))
        assertTrue(receipt.diagnosticSummary().contains("safetyAlertCodes=50048\n"))
    }

    @Test fun diagnosticAlertObservedWithinSameAttemptKeepsVerifiedSignal() {
        val root = temporary.newFolder("export-retained").toPath()
        val receipt = RuntimeReceipt(root)
        receipt.beginLaunch(371)
        record(root, 101)
        val start = requireNotNull(receipt.status().startedAtMillis)
        val summary = receipt.diagnosticSummary(findExit = {
            assertTrue(receipt.recordSafetyAlert(101, LimbusSafetyAlert.summarize(2, "Error code: 50048")))
            GameProcessExit(101, start, "Android reported signal 9", true, 371, 2, 9)
        })
        assertTrue(summary.contains("runtimeExitStatus=9\n"))
        assertTrue(summary.contains("safetyAlertCodes=50048\n"))
    }

    @Test fun diagnosticFirstPartyAlertBeforeRuntimeReceiptIsStillAvailable() {
        val root = temporary.newFolder("export-before-runtime").toPath()
        val receipt = RuntimeReceipt(root)
        receipt.beginLaunch(371)
        assertTrue(receipt.recordSafetyAlert(101, LimbusSafetyAlert.summarize(2, "Error code: 50048")))
        val summary = receipt.diagnosticSummary()
        assertTrue(summary.contains("runtimeReceiptCurrent=false\n"))
        assertTrue(summary.contains("safetyAlertCodes=50048\n"))
    }
}
