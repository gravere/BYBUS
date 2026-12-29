package com.example.limbuszhcn

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class GameFaultDiagnosticsTest {
    @Test fun blockedSignalRequestDoesNotIdentifyExitSource() {
        fun event(target:Int,disposition:Int,ms:Long=5000)=
            "seq=3 unixMs=$ms monoMs=20 pid=42 tid=44 event=1 value=9 target=$target caller=0 disposition=$disposition"
        val trace=event(55,0)+"\n"+event(42,1)
        assertEquals("blocked",terminationObservation(trace,42,5008))
        assertEquals("unknown",terminationObservation(trace,55,5008))
        assertEquals("unknown",terminationObservation(trace,42,6001))
        assertEquals("unknown",terminationObservation(trace,42,4999))
        assertEquals("unknown",terminationObservation(trace.replace("event=1","event=8"),42,5008))
        assertEquals("forwarded",terminationObservation(event(42,0),42,5008))
        assertEquals("blocked_and_forwarded",terminationObservation(trace+"\n"+event(42,0),42,5008))
    }

    @Test fun splitLibcPagesCannotHideUnityAndContainerMappings() {
        val maps = (0 until 100).map { index ->
            val start = 0x10000 + index * 0x1000
            "${start.toString(16)}-${(start+0x1000).toString(16)} r-xp ${(index*0x1000).toString(16)} 00:00 1 /apex/private/libc.so"
        } + listOf("800000-810000 r-xp 1000 00:00 2 /private/libunity.so",
            "900000-910000 r-xp 2000 00:00 3 /private/libv++_64.so",
            "a00000-a10000 r-xp 0 00:00 4 /private/account@example.com",
            "b00000-b10000 rw-p 0 00:00 5 /private/libil2cpp.so")
        val result = nativeModuleSummary(maps.asSequence())
        assertEquals("libc.so@10000-74000+0,libunity.so@800000-810000+1000,libv++_64.so@900000-910000+2000", result)
        assertFalse(result.contains("private"))
        assertFalse(result.contains("account"))
    }

    @Test fun executableGuestApkRangesKeepOffsetsNotInstallationPaths() {
        val maps = sequenceOf(
            "1000-2000 r-xp 1000 00:00 1 /private/com.ProjectMoon.LimbusCompany-aB_4=/base.apk",
            "2000-3000 r-xp 3000 00:00 2 /private/com.ProjectMoon.LimbusCompany/split_config.arm64_v8a.apk (deleted)",
            "3000-4000 r--p 4000 00:00 2 /private/com.ProjectMoon.LimbusCompany/split_config.arm64_v8a.apk",
            "4000-5000 r-xp 0 00:00 3 /private/com.ProjectMoon.LimbusCompanyOther/base.apk",
            "5000-6000 r-xp 10 00:00 4 /private/libmain.so",
            "6000-7000 r-xp 0 00:00 0 [anon:private]")
        assertEquals("guest-base.apk@1000-2000+1000,guest-arm64.apk@2000-3000+3000,libmain.so@5000-6000+10",
            nativeModuleSummary(maps))
    }

    @Test fun olderNativeTraceKeepsNumericEventsButDiscardsFreeText() {
        val file=File.createTempFile("old-native", ".log")
        try {
            val event="seq=1 unixMs=1795512936987 pid=902 event=1 value=9 target=902 caller=123 disposition=0"
            file.writeText("ignored sample\n"+event+" sensitive-text\n"+event.replace("pid=902","pid=name"))
            assertEquals(event+"\n",nativeTerminationTrace(file))
        }finally{file.delete()}
    }

    @Test fun sparseNativeTraceRetainsFirstAndLastSlotsWithoutPaddingOrPayload() {
        val file = File.createTempFile("native-evidence", ".log")
        try {
            val bytes = ByteArray(96*384)
            val first = "seq=0 unixMs=10 monoMs=1 pid=2 tid=2 event=0 value=0 target=0 caller=0 disposition=0\n"
            val last = "seq=30 unixMs=20 monoMs=2 pid=2 tid=3 event=10 value=11 target=1 caller=1234 disposition=-1\n"
            first.toByteArray().copyInto(bytes)
            "private@example.com".toByteArray().copyInto(bytes,384)
            last.toByteArray().copyInto(bytes,95*384)
            file.writeBytes(bytes)
            assertEquals(first+last,nativeTerminationTrace(file))
        } finally { file.delete() }
    }

    @Test fun curlFailuresRetainCodeButNeverConnectionPayload() {
        val prefix = "1795742733.611 576 688 E Unity : "
        for ((code, reason) in mapOf(6 to "dns", 18 to "partial_transfer", 23 to "local_write",
                28 to "timeout", 35 to "tls_handshake", 60 to "certificate", 56 to "receive")) {
            assertEquals("time=1795742733.611 pid=576 event=network_request_failed curl=$code reason=$reason",
                safeGameFaultMarker(prefix + "Curl error $code: https://secret.example/download?token=PRIVATE"))
        }
        assertEquals(" reason=unspecified", safeCurlFailureDetails("Curl error PRIVATE"))
    }

    @Test fun googleAuthStagesExcludeAccountsAndTokens() {
        val prefix = "1795705125.432 14812 14812 D AuthorizationService : "
        assertEquals("time=1795705125.432 pid=14812 event=google_auth stage=authorize_requested component=AuthorizationService",
            safeGoogleAuthMarker(prefix + "authorize called, packageName=private request=secret@example.com"))
        assertTrue(safeGoogleAuthMarker(prefix + "authorize resolved: silent, grantedScopes=2")!!.contains("stage=authorize_completed"))
        assertTrue(safeGoogleAuthMarker(prefix + "authorize failed, falling back to PendingIntent")!!.contains("stage=authorize_retry_consent"))
        assertNull(safeGoogleAuthMarker(prefix + "token=SECRET"))
        assertNull(safeGoogleAuthMarker(prefix.replace("AuthorizationService", "OtherApp") + "authorize called"))
    }
    @Test fun identityUiStagesDoNotExportResultPayloadsOrBorrowOtherTags() {
        fun marker(tag: String, message: String) = safeGoogleAuthMarker("1795759354.000 1234 1234 I $tag : $message")
        for ((tag, message) in listOf(
            "AssistedSignInActivity" to "loginResult: googleSignInAccount: SECRET@example.com",
            "AssistedSignInActivity" to "errorResult: Status{message=SECRET}",
            "AuthSignInActivity" to "Result: Bundle{token=SECRET}",
            "AssistedSignInFragment" to "checkAccountAuthStatus: account:SECRET auth error",
            "LimbusVA" to "Relay Google Identity UI result resultCode=-1 dataPresent=true"
        )) {
            val result = marker(tag, message)
            assertNotNull(result)
            assertFalse(result!!.contains("SECRET"))
            assertFalse(result.contains("Bundle"))
        }
        assertTrue(marker("LimbusVA", "Relay Google Identity UI result resultCode=0 dataPresent=false")!!.contains("cancelled"))
        assertNull(marker("AuthSignInActivity", "authorize called SECRET"))
        assertNull(marker("LimbusVA", "account=SECRET"))
        assertNull(marker("Other", "Result: SECRET"))
    }
    @Test fun inputExceptionsKeepGameCallbacksAndExcludeMessages() {
        val prefix = "1795681302.441 32346 32520 W Unity : "
        for (type in listOf("ArgumentException", "InvalidCastException", "MissingMethodException",
                "NotSupportedException", "KeyNotFoundException")) {
            assertEquals("time=1795681302.441 pid=32346 event=managed_exception type=$type",
                safeGameFaultMarker(prefix + "$type: secret@example.com /private/path"))
        }
        assertEquals("time=1795681302.441 pid=32346 event=managed_frame method=SkillButton.OnPointerEnter",
            safeGameFaultMarker(prefix + "at SkillButton.OnPointerEnter (PointerEventData private-value)"))
        assertNull(safeGameFaultMarker(prefix + "secret@example.com (private-value)"))
        assertNull(safeGameFaultMarker(prefix + "https://example.com/key (private-value)"))
    }

    @Test fun reportSiteKeepsOnlyFixedCodeAndRelativeOffset() {
        val prefix = "1795681302.441 32346 32520 W LimbusIntegrity : "
        assertEquals("time=1795681302.441 pid=32346 event=game_report_site code=50025 callerOffset=75940 forwarded=1",
            safeGameFaultMarker(prefix + "report code=50025 callerOffset=75940 forwarded=1"))
        assertNull(safeGameFaultMarker(prefix + "report code=50025 callerOffset=/private/path forwarded=1"))
        assertNull(safeGameFaultMarker(prefix + "report code=50025 callerOffset=75940 forwarded=1 secret"))
        assertEquals("time=1795681302.441 pid=32346 event=game_report_context site=94e90 flags=00000020 probeCode=0 forwarded=1",
            safeGameFaultMarker(prefix + "report_context site=94e90 flags=00000020 probeCode=0 forwarded=1"))
        assertNull(safeGameFaultMarker(prefix + "report_context site=94e90 flags=00000020 probeCode=0 forwarded=1 private"))
        assertNull(safeGameFaultMarker(prefix + "report_context site=other flags=00000020 probeCode=0 forwarded=1"))
    }
    @Test fun errorsPreserveCategoryAndFrameWithoutPayload() {
        val prefix = "1795512900.987 4470 4587 E Unity : "
        assertEquals("time=1795512900.987 pid=4470 event=managed_exception type=NullReferenceException",
            safeGameFaultMarker(prefix + "NullReferenceException: private-account@example.com"))
        assertEquals("time=1795512900.987 pid=4470 event=managed_frame method=StageScript_Cromer.CheckTrigger",
            safeGameFaultMarker(prefix + "at StageScript_Cromer.CheckTrigger (System.String secret-token)"))
        assertNull(safeGameFaultMarker(prefix + "private-account@example.com receipt=SECRET"))
        assertNull(safeGameFaultMarker(prefix.replace("Unity", "Billing") + "NullReferenceException"))
        assertEquals("time=1795512900.987 pid=4470 event=graphics_device_lost",
            safeGameFaultMarker(prefix + "Vulkan error VK_ERROR_DEVICE_LOST at private-path"))
    }
    @Test fun fileLimitKeepsRecentCompleteRows() {
        val file = File.createTempFile("bounded-diagnostic", ".log")
        try {
            file.writeText("OLD-ROW\n" + "x".repeat(1000) + "\nLATEST-EXIT\n")
            val tail = diagnosticTail(file, 80)
            assertTrue(tail.startsWith("[truncated to recent data]"))
            assertTrue(tail.contains("LATEST-EXIT"))
            assertFalse(tail.contains("OLD-ROW"))
        } finally { file.delete() }
    }
}
