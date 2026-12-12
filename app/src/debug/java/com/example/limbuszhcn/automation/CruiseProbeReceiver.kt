package com.example.limbuszhcn.automation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.json.JSONObject
import java.io.File

/** Shell-only debug inspection, absent from release; no raw input or game navigation commands. */
class CruiseProbeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val work = goAsync()
        Thread {
            try {
                val result = JSONObject()
                when (intent.getStringExtra("operation")) {
                    "binding-check" -> {
                        // Bounded, read-only process test. Does not start a task or send game input.
                        val store=AutomationStore(File(context.filesDir,"automation-runtime"))
                        val samples=org.json.JSONArray()
                        val binding=CruiseProcessBinding(context.applicationContext){value->synchronized(samples){samples.put(value)}}
                        try {
                            binding.update(true,store.read("snapshot.json"),android.os.SystemClock.elapsedRealtime(),store.read("window.json"))
                            android.os.SystemClock.sleep(6000)
                            binding.update(true,store.read("snapshot.json"),android.os.SystemClock.elapsedRealtime(),store.read("window.json"))
                            android.os.SystemClock.sleep(500)
                        } finally { binding.close() }
                        result.put("bindingCheck",samples)
                    }
                    "resolution" -> {
                        val store=com.example.limbuszhcn.container.GameResolutionStore(context.filesDir.toPath())
                        if(intent.hasExtra("percent"))store.write(com.example.limbuszhcn.container.GameResolution(
                            intent.getIntExtra("percent",100),intent.getIntExtra("background",0)))
                    }
                    "fonts" -> {
                        val root=File(context.filesDir,"translation-cache/translation-index")
                        if(root.isDirectory) {
                            File(root,"font-observe.until").writeText((android.os.SystemClock.elapsedRealtime()+180_000).toString())
                            for ((name, limit) in listOf("font-observe.log" to 131072L, "ego-passive-heading.log" to 32768L,
                                "font-state.log" to 1048576L, "story-acquisition.log" to 65536L)) {
                                val log = File(root, name)
                                val destination = File(context.getExternalFilesDir("automation"), name)
                                if (log.isFile && log.length() <= limit) log.copyTo(destination, overwrite = true)
                                else destination.delete()
                            }
                        }
                    }
                    "observe" -> if (CruiseSettings(context).enabled) {
                        AutomationStore(File(context.filesDir,"automation-runtime")).write("observe.json",
                            JSONObject().put("schema",1).put("untilElapsed",android.os.SystemClock.elapsedRealtime()+15*60_000))
                    }
                    "pause" -> CruiseService.pause(context, "已暂停")
                    "existing-check" -> {
                        // Preview production decisions against a live frame. No input,
                        // task write, resource action or altered game model is permitted.
                        val storage=AutomationStore(File(context.filesDir,"automation-runtime"))
                        val now=android.os.SystemClock.elapsedRealtime()
                        val frame=CruiseFrame.read(storage.read("snapshot.json"),now)
                        val saved=CruiseService.snapshot(context)
                        if(frame!=null&&saved!=null) {
                            val copy=JSONObject(saved.toString()).put("status","running")
                            val action=CruiseExistingMirror.next(copy,frame,now)
                            result.put("existingCheck",JSONObject().put("checked",copy.optBoolean("existingMirrorChecked"))
                                .put("label",copy.optString("label")).put("status",copy.optString("status"))
                                .put("pid",frame.pid).put("frameAt",frame.elapsed)
                                .put("action",action?.let{JSONObject().put("path",it.control.path)
                                    .put("x",it.control.x).put("y",it.control.y).put("purpose",it.purpose)}))
                        }
                    }
                    "resume" -> result.put("accepted", CruiseService.resume(context))
                    "end" -> CruiseService.end(context)
                    "reset-consent" -> if (CruiseService.snapshot(context)?.optString("status") !in setOf("waiting", "running", "paused", "recovering")) {
                        CruiseSettings(context).apply { enabled = false; acknowledged = false }
                    }
                }
                val storage = AutomationStore(File(context.filesDir, "automation-runtime"))
                if(intent.getStringExtra("operation")=="configuration") {
                    // Shell-only readback of cruise settings, no account or network credentials.
                    result.put("selectedProfile",CruiseSettings(context).selected)
                        .put("nextPlan",CruisePlanSettings.load(context).json())
                        .put("profiles",AutomationStore(File(context.filesDir,"automation")).read("profiles.json"))
                }
                result.put("task", CruiseService.snapshot(context))
                    .put("enabled",storage.read("enabled.json"))
                    .put("frame", storage.read("snapshot.json"))
                    .put("receipt", storage.read("input-result.json"))
                    .put("routes", storage.read("routes.json"))
                    .put("processBinding", storage.read("process-binding.json"))
                for (name in listOf("storage-state", "input-state")) {
                    val file = File(context.filesDir, "game-display/$name.json")
                    if (file.isFile && file.length() <= 16384)
                        runCatching { result.put(name, JSONObject(file.readText())) }
                }
                val display=File(context.filesDir,"game-display/status.json")
                if(display.isFile)runCatching{result.put("resolution",JSONObject(display.readText()))}
                File(context.getExternalFilesDir("automation"), "cruise-probe.json").writeText(result.toString())
            } catch (error: Exception) {
                android.util.Log.e("BybusProbe", "Readback failed: " + error.javaClass.simpleName)
            } finally { work.finish() }
        }.start()
    }
}
