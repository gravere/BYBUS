package com.example.limbuszhcn

import org.junit.Assert.*
import org.junit.Test

class LauncherEntryPolicyTest {
    @Test fun fallbackCannotReopenAnotherEntryOrReplaceTheVisibleHome() {
        assertTrue(shouldRecoverDesktopHome(3,3,false,false,true))
        assertFalse(shouldRecoverDesktopHome(3,4,false,false,true))
        assertFalse(shouldRecoverDesktopHome(3,3,true,false,true))
        assertFalse(shouldRecoverDesktopHome(3,3,false,true,true))
        assertFalse(shouldRecoverDesktopHome(3,3,false,false,false))
    }
    @Test fun desktopTapRoutesToExistingSession() {
        assertTrue(shouldResumeLauncherEntry("android.intent.action.MAIN", true, false, false))
        assertTrue(shouldResumeLauncherEntry(CUSTOM_DESKTOP_ACTION, false, false, false))
    }
    @Test fun historyAndRecreationDoNotCauseReturnLoop() {
        assertFalse(shouldResumeLauncherEntry("android.intent.action.MAIN", true, true, false))
        assertFalse(shouldResumeLauncherEntry("android.intent.action.MAIN", true, false, true))
        assertFalse(shouldResumeLauncherEntry(CUSTOM_DESKTOP_ACTION, false, true, false))
        assertFalse(shouldResumeLauncherEntry(CUSTOM_DESKTOP_ACTION, false, false, true))
    }
    @Test fun managementAndOtherEntriesStayInHost() {
        for (action in listOf(null, MANAGE_BYBUS_ACTION, "io.github.gravere.bybus.UPDATE", "android.intent.action.VIEW"))
            assertFalse(shouldResumeLauncherEntry(action, true, false, false))
        assertFalse(shouldResumeLauncherEntry("android.intent.action.MAIN", false, false, false))
    }
}
