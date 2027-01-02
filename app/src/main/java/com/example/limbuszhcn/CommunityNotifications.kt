package com.example.limbuszhcn

import android.Manifest
import android.app.*
import android.app.job.*
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicBoolean

/** System-scheduled summary only. No background service, message text or account names. */
internal object CommunityNotifications {
    const val OPEN="io.github.gravere.bybus.OPEN_COMMUNITY"
    private const val CHANNEL="community.inbox.v1"
    private const val JOB=482153
    private const val CARD=482154
    val foreground=AtomicBoolean(false)
    private var windows=0
    // Main-thread lifecycle callbacks may overlap for a frame during navigation.
    fun enter(){ windows++;foreground.set(true) }
    fun leave():Boolean {
        windows=(windows-1).coerceAtLeast(0)
        foreground.set(windows>0)
        return windows==0
    }
    private fun prefs(context:Context)=context.getSharedPreferences("community_alerts",Context.MODE_PRIVATE)
    private fun scheduler(context:Context)=requireNotNull(context.getSystemService(JobScheduler::class.java))
    private fun manager(context:Context)=requireNotNull(context.getSystemService(NotificationManager::class.java))
    fun granted(context:Context):Boolean =
        (Build.VERSION.SDK_INT<33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED) &&
            manager(context).areNotificationsEnabled() && manager(context).getNotificationChannel(CHANNEL)?.importance!=NotificationManager.IMPORTANCE_NONE
    fun owner(context:Context):String?=prefs(context).getString("owner",null)
    fun enabled(context:Context,id:String)=owner(context)==id && granted(context)
    fun clear(context:Context) {
        prefs(context).edit().clear().apply()
        runCatching { scheduler(context).cancel(JOB) }
        runCatching { manager(context).cancel(CARD) }
    }
    fun enable(context:Context,id:String):Boolean {
        if(!granted(context))return false
        if(owner(context)!=id)clear(context)
        return runCatching {
            manager(context).createNotificationChannel(NotificationChannel(CHANNEL,"社区消息",NotificationManager.IMPORTANCE_DEFAULT).apply {
                description="私信、好友申请、互动和反馈进展"
                lockscreenVisibility=Notification.VISIBILITY_PRIVATE
                setShowBadge(true)
            })
            val jobs=scheduler(context)
            val task=JobInfo.Builder(JOB,ComponentName(context,CommunityInboxJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(20*60_000L).build()
            if(jobs.getPendingJob(JOB)==null && jobs.schedule(task)!=JobScheduler.RESULT_SUCCESS)return false
            prefs(context).edit().putString("owner",id).apply()
            true
        }.getOrDefault(false)
    }
    fun seen(context:Context,id:String,value:InboxSummary) {
        if(owner(context)!=id)return
        prefs(context).edit().putString("seen",value.mark).apply()
        if(value.total==0 || foreground.get())manager(context).cancel(CARD)
    }
    fun present(context:Context,id:String,value:InboxSummary) {
        if(!enabled(context,id))return
        if(value.total==0||foreground.get()) {seen(context,id,value);return}
        if(prefs(context).getString("seen",null)==value.mark)return
        val open=Intent(context,MainActivity::class.java).setAction(OPEN)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pi=PendingIntent.getActivity(context,CARD,open,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        manager(context).notify(CARD,Notification.Builder(context,CHANNEL)
            .setSmallIcon(R.drawable.ic_notification_bus).setContentTitle("BYBUS 社区")
            .setContentText(value.overview).setNumber(value.total)
            .setCategory(Notification.CATEGORY_SOCIAL).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(pi).setAutoCancel(true).build())
        prefs(context).edit().putString("seen",value.mark).apply()
    }
}

class CommunityInboxJob:JobService() {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var request:Job?=null
    override fun onStartJob(params:JobParameters):Boolean {
        val id=CommunityNotifications.owner(this)?:return false
        if(CommunityNotifications.foreground.get() || !CommunityNotifications.granted(this))return false
        request=scope.launch {
            try {
                val update=withContext(Dispatchers.IO) {
                    val storage=PortalStorage(this@CommunityInboxJob)
                    val credential=storage.read()?:return@withContext null
                    val snapshot=CommunityApi().summary(credential,id)
                    snapshot.takeIf{storage.read()==credential}
                }
                if(isActive && update!=null)CommunityNotifications.present(this@CommunityInboxJob,id,update)
            } catch(e:CancellationException){throw e}
            catch(e:PortalError) {
                if(e.status==401 && CommunityNotifications.owner(this@CommunityInboxJob)==id)
                    CommunityNotifications.clear(this@CommunityInboxJob)
            } catch(_:Exception) { /* Offline or waiting for the device to unlock. */ }
            finally { if(isActive)jobFinished(params,false) }
        }
        return true
    }
    override fun onStopJob(params:JobParameters):Boolean {request?.cancel();return false}
    override fun onDestroy(){scope.cancel();super.onDestroy()}
}