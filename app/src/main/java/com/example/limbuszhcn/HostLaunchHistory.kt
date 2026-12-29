package com.example.limbuszhcn

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Process
import androidx.annotation.RequiresApi
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/** Early, host-only crash breadcrumb. An unfinished startup flag by itself is
 * not evidence: updating, swiping away and force-stopping must stay silent. */
internal object HostLaunchHistory {
    private const val PREFS="startup_receipts"
    private const val HOST="host_alert_time"
    private const val GAME="game_alert_time"
    private const val SCHEMA=1501
    private fun marker(context:Context)=File(context.noBackupFilesDir,"launcher-before-frame.bin")

    fun recordCrash(context:Context,processName:String) {
        if(processName!=context.packageName || !SystemStartupDiagnostics.beforeHome())return
        runCatching {
            DataOutputStream(marker(context).outputStream()).use {
                it.writeInt(SCHEMA)
                it.writeLong(System.currentTimeMillis())
            }
        }
    }

    fun pending(context:Context):LaunchProblem? {
        val now=System.currentTimeMillis()
        val handled=context.getSharedPreferences(PREFS,0).getLong(HOST,0)
        val local=runCatching {
            DataInputStream(marker(context).inputStream()).use {
                if(it.readInt()==SCHEMA)it.readLong() else 0L
            }
        }.getOrDefault(0L)
        val history=if(Build.VERSION.SDK_INT>=30)runCatching{lastExit(context,now,handled)}.getOrNull() else null
        return history ?: local.takeIf{LaunchProblems.recent(it,now,handled)}?.let{LaunchProblems.host(it)}
    }

    @RequiresApi(30)
    private fun lastExit(context:Context,now:Long,handled:Long):LaunchProblem? {
        val am=context.getSystemService(ActivityManager::class.java)?:return null
        val record=am.getHistoricalProcessExitReasons(context.packageName,0,24)
            .firstOrNull{it.realUid==Process.myUid() && it.processName==context.packageName}?:return null
        val stage=SystemStartupDiagnostics.exitCheckpoint(record.processStateSummary).substringAfterLast(':')
        if(!LaunchProblems.recent(record.timestamp,now,handled) || stage!="MAIN_ENTRY" && stage!="ATTACH")return null
        return when(record.reason){
            ApplicationExitInfo.REASON_CRASH -> LaunchProblems.host(record.timestamp)
            ApplicationExitInfo.REASON_CRASH_NATIVE -> LaunchProblems.host(record.timestamp,native=true)
            ApplicationExitInfo.REASON_ANR -> LaunchProblems.host(record.timestamp,stalled=true)
            else -> null
        }
    }

    fun lastGame(context:Context)=context.getSharedPreferences(PREFS,0).getLong(GAME,0)
    fun acknowledge(context:Context,issue:LaunchProblem) {
        if(issue.historyTime<=0)return
        val host=issue.id<0
        val key=if(host)HOST else GAME
        val prefs=context.getSharedPreferences(PREFS,0)
        // A crash marker and Android's own receipt can be a few ms apart.
        val time=if(host)System.currentTimeMillis() else issue.historyTime
        prefs.edit().putLong(key,maxOf(prefs.getLong(key,0),time)).apply()
    }
}
