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

    @Synchronized fun claim(context: Context, intent: Intent?): Boolean {
        if (!BuildConfig.CRUISE_AVAILABLE || intent?.action !in setOf(ACTION,OPEN_GAME)) return false
        requireNotNull(intent)
        val id = intent.getStringExtra(TASK) ?: return false
        val prefs=CruiseSettings(context).preferences
        val store = AutomationStore(File(context.filesDir, "automation-runtime"))
        val task = store.read("cruise.json") ?: return false
        if(intent.action==OPEN_GAME) {
            val request=intent.getStringExtra(REQUEST)?.takeIf{it.length in 1..80}?:return false
            if(!CruiseSettings(context).enabled||task.optString("id")!=id||!CruiseRecovery.unfinished(task)||
                prefs.getString("game_entry_claim",null)==request)return false
            return prefs.edit().putString("game_entry_claim",request).commit()
        }
        if (!CruiseSettings(context).enabled || task.optString("id") != id ||
            task.optString("status") != "waiting" || prefs.getString("launch_claim",null)==id) return false
        if(!prefs.edit().putString("launch_claim",id).commit())return false
        return true
    }
}
