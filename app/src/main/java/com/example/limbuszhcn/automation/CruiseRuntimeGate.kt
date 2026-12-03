package com.example.limbuszhcn.automation

import android.content.Context
import com.example.limbuszhcn.BuildConfig
import org.json.JSONObject
import java.io.File

/** Atomic, uncached process boundary. SharedPreferences caches are not shared by VA processes. */
internal object CruiseRuntimeGate {
    private fun store(context: Context) = AutomationStore(File(context.filesDir, "automation-runtime"))
    fun write(context: Context, enabled: Boolean) {
        val storage=store(context)
        storage.write("enabled.json", JSONObject().put("schema", 1).put("enabled", enabled))
        if(!enabled) {
            storage.write("observe.json",JSONObject().put("schema",1).put("untilElapsed",0))
            storage.write("snapshot.json",JSONObject().put("schema",1).put("status","disabled"))
        }
    }
    fun directory(context: Context): String? {
        if (!BuildConfig.CRUISE_AVAILABLE) return null
        val enabled = runCatching { store(context).read("enabled.json")?.let {
            it.optInt("schema") == 1 && it.optBoolean("enabled", false)
        } == true }.getOrDefault(false)
        return if (enabled) File(context.filesDir, "automation-runtime").absolutePath else null
    }
}
