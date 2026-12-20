package com.example.limbuszhcn.container

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import kotlin.io.path.readText
import kotlin.io.path.writeText

/** Diagnostic regression only. This does not reproduce or change the game's termination. */
class Issue152RuntimeEvidenceTest {
    @get:Rule val temporary = TemporaryFolder()
    private val root get() = temporary.root.toPath().resolve("translation-index")
    private val started = 1_797_521_892_000L

    private fun start(pid: Int = 37567): RuntimeReceipt = RuntimeReceipt(root).also { receipt ->
        receipt.beginLaunch(371)
        Files.setLastModifiedTime(root.resolve("launch.request"), FileTime.fromMillis(started))
        runtime(pid)
    }

    private fun runtime(pid: Int) {
        val request = root.resolve("launch.request").readText().trim()
        root.resolve("runtime-state.properties").writeText(
            "request=$request\npid=$pid\nstate=index_loaded\nfontState=pending\nentries=332"
        )
    }

    private fun exit() = GameProcessExit(37567, 1_797_521_908_189L,
        "untrusted description with private payload", true, 371, reason = 2, status = 9)

    @Test fun currentIndexReceiptDoesNotMasqueradeAsLiveGameAfterRecordedExit() {
        val receipt = start()
        val summary = receipt.diagnosticSummary(371, findExit = { exit() })
        assertTrue(summary.contains("runtimeReceiptCurrent=true\n"))
        assertTrue(summary.contains("runtimeState=index_loaded\n"))
        assertTrue(summary.contains("runtimeFontState=pending\n"))
        assertTrue(summary.contains("runtimeLifecycle=process_exit_observed\n"))
        assertTrue(summary.contains("runtimeExitPid=37567\n"))
        assertTrue(summary.contains("runtimeExitAtMillis=1797521908189\n"))
        assertTrue(summary.contains("runtimeExitGameCheckpoint=true\n"))
        assertTrue(summary.contains("runtimeExitVersionCode=371\n"))
        assertTrue(summary.contains("runtimeExitReason=2\n"))
        assertTrue(summary.contains("runtimeExitStatus=9\n"))
        assertFalse(summary.contains("private payload"))
        assertFalse(summary.contains("low_memory", ignoreCase = true))
        assertFalse(summary.contains("security", ignoreCase = true))
        assertTrue(receipt.status(findExit = { exit() }).launchInterrupted)
    }

    @Test fun staleOtherPidOtherBuildAndUnidentifiedLateSlotDoNotJoin() {
        val receipt = start()
        for (record in listOf(
            exit().copy(timestamp = started - 1),
            exit().copy(pid = 37484),
            exit().copy(versionCode = 320),
            exit().copy(timestamp = started + 30_001, gameCheckpoint = false)
        )) {
            val summary = receipt.diagnosticSummary(371, findExit = { record })
            assertTrue(summary.contains("runtimeLifecycle=not_established\n"))
            assertFalse(summary.contains("runtimeExitPid="))
            assertFalse(receipt.status(findExit = { record }).launchInterrupted)
        }
    }

    @Test fun unknownExitIsNotPresentedAsAliveAndCollectionFailureDoesNotBreakExport() {
        val receipt = start()
        for (summary in listOf(
            receipt.diagnosticSummary(371),
            receipt.diagnosticSummary(371, findExit = { null }),
            receipt.diagnosticSummary(371, findExit = { error("diagnostic API unavailable") })
        )) {
            assertTrue(summary.contains("runtimeLifecycle=not_established\n"))
            assertFalse(summary.contains("runtimeExitPid="))
        }
    }

    @Test fun anotherLaunchDuringAndroidQueryDoesNotBorrowPreviousExit() {
        val receipt = start()
        val summary = receipt.diagnosticSummary(371, findExit = {
            receipt.beginLaunch(371)
            runtime(40000)
            exit()
        })
        assertTrue(summary.contains("runtimeLifecycle=changed_during_export\n"))
        assertFalse(summary.contains("runtimeExitPid="))
    }

    @Test fun replacementGameWithinSameLaunchIsAlsoFenced() {
        val receipt = start()
        val summary = receipt.diagnosticSummary(371, findExit = {
            runtime(40000)
            exit()
        })
        assertTrue(summary.contains("runtimeLifecycle=changed_during_export\n"))
        assertFalse(summary.contains("runtimeExitPid="))
    }

    @Test fun failedOptionalLogCollectionDoesNotRemoveTheProvenExit() {
        val receipt = start()
        val summary = receipt.diagnosticSummary(371, findExit = { exit() },
            readGameExitCodes = { _, _ -> error("log source not available") })
        assertTrue(summary.contains("runtimeLifecycle=process_exit_observed\n"))
        assertTrue(summary.contains("runtimeExitStatus=9\n"))
        assertFalse(summary.contains("gameReportedExitCodes="))
    }

    @Test fun pidChangeWhileReadingOptionalLogDoesNotPublishThePreviousExitOrCodes() {
        val receipt = start()
        val summary = receipt.diagnosticSummary(371, findExit = { exit() },
            readGameExitCodes = { _, _ -> runtime(40000); listOf("12345") })
        assertTrue(summary.contains("runtimeLifecycle=changed_during_export\n"))
        assertFalse(summary.contains("runtimeExitPid="))
        assertFalse(summary.contains("gameReportedExitCodes="))
    }

    @Test fun lateGameBoundExitUsesSameRuleAsVisibleStatusAndBoundsNumericMetadata() {
        val receipt = start()
        val record = exit().copy(timestamp = started + 60_000, reason = 10000, status = -20)
        val summary = receipt.diagnosticSummary(371, findExit = { record })
        assertTrue(summary.contains("runtimeLifecycle=process_exit_observed\n"))
        assertTrue(summary.contains("runtimeExitReason=-1\n"))
        assertTrue(summary.contains("runtimeExitStatus=-1\n"))
        assertTrue(receipt.status(findExit = { record }).launchInterrupted)
    }
}
