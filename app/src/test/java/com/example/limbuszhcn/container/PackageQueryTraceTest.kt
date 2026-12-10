package com.example.limbuszhcn.container

import com.lody.virtual.helper.compat.PackageQueryTrace
import org.junit.Assert.*
import org.junit.Test

class PackageQueryTraceTest {
    @Test fun missingUidSideRecordUsesOnlyFixedCategoriesAndIsBounded() {
        val trace = PackageQueryTrace()
        val b = PackageQueryTrace.UidBranch.DEFAULT
        val host = "private.launcher.package"
        assertNull(trace.missingUid("unknown.private.pkg", host, b, 10091))
        assertNull(trace.missingUid("unknown.private.pkg", host, b, "-1"))
        val samples = listOf(
            "com.ProjectMoon.LimbusCompany" to "game", host to "launcher",
            "com.google.android.gms" to "gms", "com.android.vending" to "play_store",
            "com.google.android.gsf" to "gsf", "android" to "platform",
            "unknown.private.pkg" to "other", null to "other"
        )
        for ((pkg, role) in samples) {
            assertEquals("uid_lookup outcome=absent role=$role branch=default",
                trace.missingUid(pkg, host, b, -1))
        }
        assertNull(trace.missingUid("com.google.android.gms", host, b, -1))
        assertEquals("calls=0 totals= recent=", trace.snapshot())
    }
    @Test fun launcherUidOriginIsAFixedBoundedStorageCategory() {
        val exact = StackTraceElement("android.os.storage.StorageManager", "getVolumeList", "file", 1)
        val other = StackTraceElement("android.os.storage.StorageManager", "other", "private/path", 42)
        val spoofed = StackTraceElement("example.android.os.storage.StorageManager", "getVolumeList", null, -1)
        assertEquals("framework_volume_list", PackageQueryTrace.classifyLauncherUidCaller(arrayOf(other, exact)))
        assertEquals("unclassified", PackageQueryTrace.classifyLauncherUidCaller(arrayOf(other, spoofed)))
        assertEquals("unclassified", PackageQueryTrace.classifyLauncherUidCaller(Array(25) { if (it == 24) exact else other }))
        assertEquals("unclassified", PackageQueryTrace.classifyLauncherUidCaller(null))
    }

    @Test fun volumeDirectoryPathRequiresAnOrderedMatchingFrameworkRoute() {
        fun frame(owner: String, method: String) = StackTraceElement(owner, method, "private/path", 1)
        val volume = frame("android.os.storage.StorageManager", "getVolumeList")
        val unrelated = frame("developer.private.Name", "doSomething")
        val routes = listOf(
            Triple("Files", "getExternalFilesDirs", "files"),
            Triple("Cache", "getExternalCacheDirs", "cache"),
            Triple("Obb", "getObbDirs", "obb"),
            Triple("Media", "getExternalMediaDirs", "media")
        )
        for ((name, contextMethod, expected) in routes) {
            val env = frame("android.os.Environment", "buildExternalStorageApp${name}Dirs")
            val userEnv = frame("android.os.Environment\$UserEnvironment", "buildExternalStorageApp${name}Dirs")
            val context = frame("android.app.ContextImpl", contextMethod)
            assertEquals("context_$expected", PackageQueryTrace.classifyVolumeDirectoryPath(arrayOf(unrelated, volume, userEnv, env, context)))
            assertEquals("environment_no_context_frame", PackageQueryTrace.classifyVolumeDirectoryPath(arrayOf(volume, env, unrelated)))
            assertEquals("unknown", PackageQueryTrace.classifyVolumeDirectoryPath(arrayOf(env, volume, context)))
            assertEquals("unknown", PackageQueryTrace.classifyVolumeDirectoryPath(arrayOf(volume, context, env)))
            assertEquals("unknown", PackageQueryTrace.classifyVolumeDirectoryPath(arrayOf(
                volume, frame("developer.private.Environment", "buildExternalStorageApp${name}Dirs"), context
            )))
            assertEquals("unknown", PackageQueryTrace.classifyVolumeDirectoryPath(Array(25) {
                when (it) { 0 -> volume; 1 -> env; 24 -> context; else -> unrelated }
            }))
        }
        assertEquals("unknown", PackageQueryTrace.classifyVolumeDirectoryPath(null))
        assertEquals("unknown", PackageQueryTrace.classifyVolumeDirectoryPath(arrayOf(volume, null)))
        assertEquals("unknown", PackageQueryTrace.classifyVolumeDirectoryPath(arrayOf(
            volume, frame("android.os.Environment", "buildExternalStorageAppObbDirs"),
            frame("android.app.ContextImpl", "getExternalFilesDirs")
        )))
    }

    @Test fun classifiesDirectExternalRootAndStateOnlyForCompleteOrderedAospStacks() {
        fun frame(owner: String, method: String) = StackTraceElement(owner, method, "private/path", 1)
        val volume = frame("android.os.storage.StorageManager", "getVolumeList")
        val roots = frame("android.os.Environment\$UserEnvironment", "getExternalDirs")
        val directory = frame("android.os.Environment", "getExternalStorageDirectory")
        val state = frame("android.os.Environment", "getExternalStorageState")
        val unrelated = frame("private.Environment", "getExternalStorageState")
        assertEquals("environment_storage_directory", PackageQueryTrace.classifyVolumeDirectoryPath(arrayOf(volume, roots, directory)))
        assertEquals("environment_storage_state", PackageQueryTrace.classifyVolumeDirectoryPath(arrayOf(volume, roots, state)))
        assertEquals("unknown", PackageQueryTrace.classifyVolumeDirectoryPath(arrayOf(volume, state)))
        assertEquals("unknown", PackageQueryTrace.classifyVolumeDirectoryPath(arrayOf(volume, state, roots)))
        assertEquals("unknown", PackageQueryTrace.classifyVolumeDirectoryPath(arrayOf(volume, roots, unrelated)))
        assertEquals("unknown", PackageQueryTrace.classifyVolumeDirectoryPath(arrayOf(volume, roots, state, directory)))
        assertEquals("unknown", PackageQueryTrace.classifyVolumeDirectoryPath(Array(25) {
            when (it) { 0 -> volume; 1 -> roots; 2 -> state; else -> unrelated }
        }))
    }

    @Test fun failedComponentWritesAreRetainedWithoutArguments() {
        val trace = PackageQueryTrace()
        val event = trace.begin("setComponentEnabledSetting", true, 0)!!
        val error = IllegalArgumentException("private.package/private.component")
        assertTrue(event.finished(null, error, 2).endsWith("result=argument_error"))
        trace.record("setComponentEnabledSetting", true, null, error)
        assertTrue(trace.snapshot().contains("setComponentEnabledSetting:container:argument_error"))
        assertFalse(trace.snapshot().contains("private"))
    }
    @Test fun startupTimelineCapturesBeginEndAndStopsAtItsBudget() {
        val trace = PackageQueryTrace()
        assertNull(trace.begin("private_method", true, 0))
        repeat(64) { number ->
            val ticket = trace.begin("getComponentEnabledSetting", true, 10L + number)!!
            assertTrue(ticket.beginning().contains("seq=${number + 1} "))
            assertTrue(ticket.beginning().endsWith("phase=begin"))
            val line = ticket.finished(null, IllegalArgumentException("private@example.test"), 20L + number)
            assertTrue(line.endsWith("durationMs=10 result=argument_error"))
            assertFalse(line.contains("private"))
        }
        assertNull(trace.begin("getPackageInfo", true, 80))
        val timed = PackageQueryTrace()
        assertNotNull(timed.begin("getPackageInfo", true, 0))
        assertNull(timed.begin("getPackageInfo", true, 90_001))
    }
    @Test fun componentStateErrorsAndDefaultsAreDistinctWithoutKeepingNames() {
        val trace = PackageQueryTrace()
        trace.record("getComponentEnabledSetting", true, 0, null)
        trace.record("getComponentEnabledSetting", true, null, IllegalArgumentException("private.package/Class"))
        val summary = trace.snapshot()
        assertTrue(summary.contains("getComponentEnabledSetting:container:code_0"))
        assertTrue(summary.contains("getComponentEnabledSetting:container:argument_error"))
        assertFalse(summary.contains("private"))
    }
    @Test fun installerAndMissingPackageEvidenceDoesNotContainTheSource() {
        val trace = PackageQueryTrace()
        trace.record("getInstallerPackageName", true, "private.store", null)
        trace.record("getInstallerPackageName", true, null, IllegalArgumentException("private.package"))
        trace.record("getApplicationEnabledSetting", true, null, SecurityException("private.profile"))
        val summary = trace.snapshot()
        assertTrue(summary.contains("getInstallerPackageName:container:present"))
        assertTrue(summary.contains("getInstallerPackageName:container:argument_error"))
        assertTrue(summary.contains("getApplicationEnabledSetting:container:security_error"))
        assertFalse(summary.contains("private"))
    }
    @Test fun installedListShapeIsRecordedWithoutReadingItsElements() {
        val trace = PackageQueryTrace()
        trace.record("getInstalledPackages", true, emptyList<Any>(), null)
        trace.record("getInstalledApplications", true, listOf("private.package"), null)
        val inaccessibleContents = object : AbstractList<Any>() {
            override val size = 243
            override fun get(index: Int): Any = error("Do not read application identities")
        }
        trace.record("getInstalledPackages", true, inaccessibleContents, null)
        val summary = trace.snapshot()
        assertTrue(summary.contains("getInstalledPackages:container:list_empty"))
        assertTrue(summary.contains("getInstalledApplications:container:list_single"))
        assertTrue(summary.contains("getInstalledPackages:container:list_multiple"))
        assertFalse(summary.contains("private"))
        assertFalse(summary.contains("243"))
    }
    @Test fun metadataNeverContainsIdentityOrExceptionMessages() {
        val trace = PackageQueryTrace()
        trace.record("getPackagesForUid", true, arrayOf("private.package"), null)
        trace.record("getNameForUid", true, "private.package", null)
        trace.record("getPackageUid", true, 18493, null)
        trace.record("getPackageInfo", false, null, SecurityException("secret@example.test"))
        val summary = trace.snapshot()
        assertTrue(summary.contains("getPackagesForUid:container:packages"))
        assertTrue(summary.contains("getPackageInfo:platform:security_error"))
        listOf("private", "18493", "secret", "example").forEach { assertFalse(summary.contains(it)) }
    }

    @Test fun onlyRecentSupportedOperationsAreRetained() {
        val trace = PackageQueryTrace()
        trace.record("getPackageInfo", true, null, null)
        repeat(40) { trace.record("checkSignatures", true, -4, null) }
        trace.record("unrecognized.private.method", true, "sensitive", null)
        val summary = trace.snapshot()
        assertTrue(summary.startsWith("calls=41 totals="))
        assertEquals(32, summary.substringAfter("recent=").split(',').size)
        assertFalse(summary.substringAfter("recent=").contains("getPackageInfo"))
        assertFalse(summary.contains("private"))
        assertTrue(summary.contains("code_-4"))
    }

    @Test fun earlyPermissionCallsSurviveLaterPackageQueriesWithoutArguments() {
        val trace = PackageQueryTrace()
        trace.record("checkPermission", true, -1, null)
        trace.record("checkPermission", false, 0, null)
        repeat(60) { trace.record("getPackageInfo", true, null, null) }
        val summary = trace.snapshot()
        assertTrue(summary.contains("checkPermission:container:1"))
        assertTrue(summary.contains("checkPermission:platform:1"))
        assertTrue(summary.contains("getPackageInfo:container:60"))
        assertFalse(summary.substringAfter("recent=").contains("checkPermission"))
        assertTrue(summary.length < 4000)
    }

    @Test fun emptyUnknownAndExceptionalResultsRemainDistinct() {
        val trace = PackageQueryTrace()
        trace.record("getPackagesForUid", true, null, null)
        trace.record("getPackagesForUid", true, emptyArray<String>(), null)
        trace.record("getPackageInfoVersioned", false, null, IllegalStateException("do not retain"))
        val summary = trace.snapshot()
        assertTrue(summary.contains(":null"))
        assertTrue(summary.contains(":empty"))
        assertTrue(summary.contains("getPackageInfoVersioned:platform:exception"))
        assertFalse(summary.contains("retain"))
    }
}
