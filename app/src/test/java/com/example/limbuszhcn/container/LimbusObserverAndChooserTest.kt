package com.example.limbuszhcn.container

import com.lody.virtual.client.automation.LimbusAutomationActivity
import com.lody.virtual.helper.compat.LimbusActivityCompat
import org.junit.Assert.*
import org.junit.Test

class LimbusObserverAndChooserTest {
    @Test fun duplicateResumeDoesNotRestartInputButReturningFromBackgroundRestoresTheWindow() {
        val lifecycle=LimbusAutomationActivity.ResumeState<Any>()
        val game=Any();val replaced=Any()
        assertTrue(lifecycle.enter(game,false))
        assertFalse(lifecycle.enter(game,true)) // Application + Instrumentation.
        lifecycle.leave(game)
        assertTrue(lifecycle.enter(game,true)) // Private-display polling remained alive.
        assertFalse(lifecycle.enter(game,true))
        assertTrue(lifecycle.enter(replaced,true))
        lifecycle.leave(game) // Old activity's late pause cannot clear the new window.
        assertFalse(lifecycle.enter(replaced,true))
        assertTrue(lifecycle.enter(replaced,false)) // Restart a failed observer.
        lifecycle.clear()
        assertTrue(lifecycle.enter(replaced,true)) // Disable/re-enable.
    }
    @Test fun unityEntryVariantsAreRecognizedWithoutAcceptingAuthOrHostActivities() {
        for(name in listOf("com.ProjectMoon.LimbusCompany.LimbusCompanyActivity",
            "com.unity3d.player.UnityPlayerActivity","com.unity3d.player.UnityPlayerGameActivity",
            "com.google.firebase.MessagingUnityPlayerActivity","com.google.firebase.MessagingUnityPlayerGameActivity"))
            assertTrue(LimbusAutomationActivity.isPlayerClass(name))
        for(name in listOf("com.example.limbuszhcn.MainActivity","android.app.Activity",
            "com.google.android.gms.auth.login.LoginActivity","example.UnityPlayerActivity"))
            assertFalse(LimbusAutomationActivity.isPlayerClass(name))
        assertFalse(LimbusAutomationActivity.isPlayerClass(null))
    }
    @Test fun huaweiAndStandardChoosersAllowOnlyTheGamesPlainTextShare() {
        val game="com.ProjectMoon.LimbusCompany"
        for(action in listOf("android.intent.action.CHOOSER","com.huawei.intent.action.hwCHOOSER")) {
            assertTrue(LimbusActivityCompat.isTextShareChooser(game,action,"com.huawei.android.internal.app",null,"android.intent.action.SEND","text/plain",false))
            assertFalse(LimbusActivityCompat.isTextShareChooser(game,action,null,null,"android.intent.action.SEND","text/plain",true))
            assertFalse(LimbusActivityCompat.isTextShareChooser(game,action,null,null,"android.intent.action.SEND","image/png",false))
            assertFalse(LimbusActivityCompat.isTextShareChooser(game,action,"example.app",null,"android.intent.action.SEND","text/plain",false))
            assertFalse(LimbusActivityCompat.isTextShareChooser("example.app",action,null,null,"android.intent.action.SEND","text/plain",false))
            assertFalse(LimbusActivityCompat.isTextShareChooser(game,action,null,"example.app","android.intent.action.SEND","text/plain",false))
        }
        assertFalse(LimbusActivityCompat.isTextShareChooser(game,"android.intent.action.VIEW",null,null,"android.intent.action.SEND","text/plain",false))
    }
}
