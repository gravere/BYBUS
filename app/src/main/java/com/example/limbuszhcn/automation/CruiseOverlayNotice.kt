package com.example.limbuszhcn.automation

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast

/** Notification control changes overlay visibility, never the cruise task. */
internal object CruiseOverlayNotice {
    const val RESTORE="io.github.gravere.bybus.CRUISE_RESTORE_OVERLAY"
    const val OPEN="点击打开悬浮窗"
    private const val REQUEST=4114
    private const val ENABLED="overlay_enabled"

    fun visiblePreference(context:Context)=CruiseSettings(context).preferences.getBoolean(ENABLED,true)

    fun restoreIntent(context:Context)=Intent(context,CruiseService::class.java).setAction(RESTORE)

    fun restoreAction(context:Context)=PendingIntent.getForegroundService(
        context,REQUEST,restoreIntent(context),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    fun restorePreference(context:Context):Boolean {
        if(!Settings.canDrawOverlays(context))return false
        CruiseSettings(context).preferences.edit().putBoolean(ENABLED,true).apply()
        return true
    }

    fun hiddenHint(notificationAvailable:Boolean)=if(notificationAvailable)
        "悬浮窗已关闭，可在系统通知中点击「打开悬浮窗」恢复"
        else "悬浮窗已关闭；系统通知未开启，请在 BYBUS 巡航显示设置中重新打开"

    fun hintHidden(context:Context,channel:String) {
        val available=runCatching {
            val manager=context.getSystemService(NotificationManager::class.java)
            manager.areNotificationsEnabled()&&manager.getNotificationChannel(channel)?.importance?.let{
                it!=NotificationManager.IMPORTANCE_NONE
            }==true
        }.getOrDefault(false)
        toast(context,hiddenHint(available))
    }

    fun hintPermission(context:Context)=toast(context,"请在系统设置允许 BYBUS 显示在其他应用上层")
    fun hintReturnToGame(context:Context)=toast(context,"悬浮窗已开启，返回游戏即可看到")

    private fun toast(context:Context,message:String) {
        Toast.makeText(context.applicationContext,message,Toast.LENGTH_LONG).show()
    }
}
