package com.example.limbuszhcn.automation

import android.content.Context
import android.os.SystemClock
import com.example.limbuszhcn.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Short-lived opt-in for this private development build. No account, key, or raw control labels. */
internal object CruiseLocalObservation {
    private var last=0L
    fun record(context:Context,state:JSONObject,frame:JSONObject?) {
        if(!BuildConfig.CRUISE_AVAILABLE)return
        val now=SystemClock.elapsedRealtime()
        val lease=CruiseSettings(context).preferences.getLong("local_observation_until",0)
        if(lease-now !in 1..900_000 || (now-last<1500&&state.optString("status")!="done"))return
        last=now
        val out=JSONObject().put("task",CruiseProgress.uiSnapshot(state)).put("at",System.currentTimeMillis())
        state.optJSONObject("lastInput")?.let{out.put("lastInput",it)}
        val snapshot=JSONObject()
        listOf("pid","status","receivedElapsed","generation","focused","privateDisplay").forEach{k->if(frame?.has(k)==true)snapshot.put(k,frame.get(k))}
        val allowed=setOf("MainUI.ExpDungeonItem","MainUI.ThreadDungeonItem","MainUI.ThreadDungeonSelectStageButton",
            "MainUI.ThreadDungeonCheckPopup","MainUI.ContMineCounterUI","MainUI.ChargeEnkephalinByLunacyPanel","Cruise.UserResources")
        val models=frame?.optJSONArray("models");val safe=JSONArray()
        if(models!=null)for(i in 0 until minOf(models.length(),180))models.optJSONObject(i)?.takeIf{it.optString("type") in allowed}?.let{safe.put(it)}
        snapshot.put("models",safe);out.put("frame",snapshot)
        val navigation=JSONArray();val controls=frame?.optJSONArray("controls")
        if(controls!=null)for(i in 0 until minOf(controls.length(),400)) {
            val c=controls.optJSONObject(i)?:continue
            val path=c.optJSONArray("path")?.toString().orEmpty()
            if(listOf("RewardDungeon","ExpDungeon","ThreadDungeon","LowerMenu","Enkephalin","ContMine").none{path.contains(it)})continue
            val row=JSONObject();listOf("id","path","enabled","located","centered","x","y","role").forEach{k->if(c.has(k))row.put(k,c.get(k))};navigation.put(row)
        }
        snapshot.put("navigation",navigation)
        val bytes=out.toString().toByteArray(Charsets.UTF_8)
        if(bytes.size>96*1024)return
        val folder=context.getExternalFilesDir("automation")?:return
        folder.mkdirs();android.util.AtomicFile(File(folder,"cruise-observation.json")).let{file->
            var stream:java.io.FileOutputStream?=null
            try{stream=file.startWrite();stream.write(bytes);file.finishWrite(stream)}catch(e:Exception){file.failWrite(stream)}
        }
    }
}
