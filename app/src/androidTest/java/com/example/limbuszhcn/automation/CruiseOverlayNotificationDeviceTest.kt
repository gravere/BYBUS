package com.example.limbuszhcn.automation

import android.app.Notification
import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseOverlayNotificationDeviceTest {
    @Test fun hiddenIdleAndRunningNotificationsRestoreOverlayWithoutReplacingTaskControls() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val prefs=CruiseSettings(context).preferences
        val previous=prefs.all["overlay_enabled"] as? Boolean
        try {
            prefs.edit().putBoolean("overlay_enabled",false).commit()
            val restore=CruiseOverlayNotice.restoreAction(context)
            val intent=CruiseOverlayNotice.restoreIntent(context)
            assertEquals(CruiseOverlayNotice.RESTORE,intent.action)
            assertEquals(CruiseService::class.java.name,intent.component?.className)
            if(Build.VERSION.SDK_INT>=31)assertTrue(restore.isForegroundService)

            val idle=CruiseService.notice(context,JSONObject().put("status","idle"))
            assertEquals(CruiseOverlayNotice.OPEN,idle.extras.getCharSequence(Notification.EXTRA_TEXT))
            assertEquals(restore,idle.contentIntent)
            assertEquals(restore,idle.actions.single().actionIntent)

            for((status,control) in listOf("running" to "暂停","paused" to "继续")) {
                val state=JSONObject().put("status",status).put("id","existing-task")
                val before=state.toString()
                val active=CruiseService.notice(context,state)
                assertEquals(restore,active.contentIntent)
                assertEquals(listOf(CruiseOverlayNotice.OPEN,control,"结束"),active.actions.map{it.title.toString()})
                assertEquals(before,state.toString())
            }

            prefs.edit().putBoolean("overlay_enabled",true).commit()
            val visible=CruiseService.notice(context,JSONObject().put("status","idle"))
            assertNotEquals(restore,visible.contentIntent)
        } finally {
            val editor=prefs.edit()
            if(previous==null)editor.remove("overlay_enabled") else editor.putBoolean("overlay_enabled",previous)
            editor.commit()
        }
    }
}
