package com.example.limbuszhcn.selfupdate

import org.junit.Assert.*
import org.junit.Test

class AppUpdateHistoryTest {
    private val latest = AppRelease("v1.0.134-build.190", "v1.0.134", 190, 26, "a".repeat(64),
        ReleaseAsset(0, AppReleases.APK, 1), "- 修复：最新说明")
    @Test fun spansInstalledToPublishedVersionAndExcludesUnpublished() {
        val history = listOf(191L,190L,189L,188L,187L).map { AppVersionNotes(it, "v1.0.1", "旧说明") }
        val selected = AppUpdateHistory.between(history,187,latest)
        assertEquals(listOf(190L,189L,188L),selected.map { it.versionCode })
        assertEquals(latest.notes,selected.first().notes)
        assertEquals(listOf(190L),AppUpdateHistory.between(history,190,latest).map { it.versionCode })
        assertTrue(AppUpdateHistory.between(history,200,latest).isEmpty())
    }
    @Test fun validatesDuplicatesAndLimits() {
        val entry = """{"versionCode":189,"versionName":"v1.0.133","notes":"- 修复：旧版说明"}"""
        assertEquals(189L,AppUpdateHistory.parse("""{"schema":1,"versions":[$entry]}""").single().versionCode)
        assertThrows(IllegalArgumentException::class.java) { AppUpdateHistory.parse("""{"schema":1,"versions":[$entry,$entry]}""") }
        assertThrows(IllegalArgumentException::class.java) { AppUpdateHistory.parse("""{"schema":2,"versions":[]}""") }
    }
}
