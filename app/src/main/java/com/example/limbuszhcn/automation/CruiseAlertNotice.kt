package com.example.limbuszhcn.automation

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.example.limbuszhcn.R

/** Leave the quiet ongoing service notification intact. This is a separate channel. */
internal object CruiseAlertNotice {
    private const val ID=4113
    private const val CHANNEL="bybus_cruise_alerts"

    fun post(context:Context,alert:CruiseAlertPolicy.Alert) {
        // Denied notifications or a vendor notification error may never interrupt cruise.
        runCatching {
            val manager=context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL,"巡航异常提醒",NotificationManager.IMPORTANCE_HIGH)
                .apply{description="巡航自动暂停、运行出错或游戏连接异常时提醒"})
            if(!manager.areNotificationsEnabled()||manager.getNotificationChannel(CHANNEL)?.importance==NotificationManager.IMPORTANCE_NONE)
                return
            val open=PendingIntent.getActivity(context,ID,Intent(context,AutomationActivity::class.java)
                .putExtra("tab",2).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val title=if(alert.kind==CruiseAlertPolicy.Kind.Paused)"BYBUS 巡航已自动暂停" else "BYBUS 巡航异常"
            manager.notify(ID,Notification.Builder(context,CHANNEL)
                .setSmallIcon(R.drawable.ic_notification_bus).setContentTitle(title).setContentText(alert.reason)
                .setStyle(Notification.BigTextStyle().bigText(alert.reason)).setContentIntent(open)
                .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).build())
        }
    }

    fun cancel(context:Context) {
        runCatching { context.getSystemService(NotificationManager::class.java).cancel(ID) }
    }
}
