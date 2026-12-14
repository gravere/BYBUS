package com.example.limbuszhcn.automation

import android.content.Context
import android.content.Intent
import com.example.limbuszhcn.BuildConfig
import com.example.limbuszhcn.MainActivity
import java.io.File

/** Only an existing task can request the ordinary launcher pipeline. Re-delivery is inert. */
internal object CruiseLaunch {
    const val ACTION = "io.github.gravere.bybus.CRUISE_START"
    const val TASK = "cruise_task"
    const val OPEN_GAME = "io.github.gravere.bybus.CRUISE_GAME"
    const val REQUEST = "cruise_game_request"
    fun gameIntent(context:Context,id:String)=Intent(context,MainActivity::class.java)
        .setAction(OPEN_GAME).putExtra(TASK,id).putExtra(REQUEST,java.util.UUID.randomUUID().toString())
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    fun continueIntent(context:Context,id:String)=Intent(context,AutomationActivity::class.java)
        .setAction(CruiseNotificationResume.ACTION)
        .setData(android.net.Uri.Builder().scheme("bybus-cruise").authority("continue").appendPath(id).build())
        .putExtra("tab",2).putExtra("task",id).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)

    fun syncIntent(context:Context):Intent {
        val id=CruiseService.beginSync(context)
        CruiseSettings(context).preferences.edit().putBoolean("sync_pending",true).commit()
        return intent(context,id)
    }
    fun catalogIntent(context:Context)=intent(context,CruiseService.beginSync(context,true))
    fun inventoryIntent(context:Context)=intent(context,CruiseService.beginSync(context,inventory=true))
    fun intent(context: Context, id: String) = Intent(context, MainActivity::class.java)
        .setAction(ACTION).putExtra(TASK, id)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    /** Reading a task on IO or waiting for the home sheet must never consume its one-shot request. */
    data class Entry(val key:String,val token:String) {
        fun dispatch(previous:String?,start:()->Boolean,record:(String)->Unit) {
            if(previous!=token&&start())record(token)
        }
    }

    fun pending(context:Context,intent:Intent?):Entry? {
        if(!BuildConfig.CRUISE_AVAILABLE||intent?.action !in setOf(ACTION,OPEN_GAME))return null
        requireNotNull(intent)
        val id=intent.getStringExtra(TASK)?:return null
        val settings=CruiseSettings(context)
        if(!settings.enabled)return null
        val task=AutomationStore(File(context.filesDir,"automation-runtime")).read("cruise.json")?:return null
        if(task.optString("id")!=id)return null
        val entry=if(intent.action==OPEN_GAME) {
            val request=intent.getStringExtra(REQUEST)?.takeIf{it.length in 1..80}?:return null
            if(!CruiseRecovery.unfinished(task))return null
            Entry("game_entry_claim",request)
        } else {
            if(task.optString("status")!="waiting")return null
            Entry("launch_claim",id)
        }
        return entry.takeUnless{settings.preferences.getString(it.key,null)==it.token}
    }

    // Called on the main thread without a suspension between accepting the launch
    // and marking it delivered. apply() publishes the value in memory immediately.
    fun dispatch(context:Context,entry:Entry,start:()->Boolean) {
        val settings=CruiseSettings(context)
        if(!settings.enabled)return
        val prefs=settings.preferences
        entry.dispatch(prefs.getString(entry.key,null),start){prefs.edit().putString(entry.key,it).apply()}
    }
}
