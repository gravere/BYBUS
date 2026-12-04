package com.example.limbuszhcn.automation

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import com.example.limbuszhcn.BuildConfig
import com.example.limbuszhcn.PersistentDiagnosticLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Shared by home and cruise pages; file IO stays off the UI thread. */
internal object CruiseForeground {
    suspend fun read(activity: ComponentActivity): JSONObject? = withContext(Dispatchers.IO) {
        if (!BuildConfig.CRUISE_AVAILABLE || !CruiseSettings(activity).enabled) null
        else CruiseService.snapshot(activity)?.takeIf(CruiseRecovery::unfinished)
    }

    suspend fun restore(activity: ComponentActivity): JSONObject? {
        val task = read(activity)
        if (activity.isFinishing || !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
            !BuildConfig.CRUISE_AVAILABLE || !CruiseSettings(activity).enabled) return null
        // onStartCommand rechecks persisted state. A completed task cannot be restarted by
        // an older UI snapshot, and an existing service retains its single execution loop.
        runCatching { activity.startForegroundService(Intent(activity, CruiseService::class.java)) }
            .onFailure { PersistentDiagnosticLog.warn("BybusCruise", "Foreground task recovery unavailable", it) }
        PersistentDiagnosticLog.info("BybusCruise",
            "Foreground task checked page=${activity.javaClass.simpleName} status=${task?.optString("status")?:"idle"}")
        return task
    }
}
