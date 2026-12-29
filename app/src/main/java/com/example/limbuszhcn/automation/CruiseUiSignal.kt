package com.example.limbuszhcn.automation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** A committed control transition wakes readers in the host process.
 * The clock holds no user data. Per-frame battle labels still use throttled reads. */
internal object CruiseUiSignal {
    private val serial=MutableStateFlow(0L)
    private val writes=java.util.concurrent.atomic.AtomicLong()
    val contentVersion get()=writes.get()
    val revision get()=serial.value

    fun teamsChanged(){serial.value=serial.value+1}

    // Called under the AutomationStore lock after the atomic move.
    fun committed(old:JSONObject?,next:JSONObject) {
        writes.incrementAndGet()
        if(old==null || old.optString("id")!=next.optString("id") || old.optString("status")!=next.optString("status") ||
            old.optInt("planStep")!=next.optInt("planStep") || old.optInt("completedInStep")!=next.optInt("completedInStep") ||
            old.optBoolean("smartOnly")!=next.optBoolean("smartOnly") ||
            old.optString(CruiseShelf.PAUSE)!=next.optString(CruiseShelf.PAUSE) ||
            old.has(CruiseNotificationResume.KEY)!=next.has(CruiseNotificationResume.KEY) ||
            old.optJSONObject(CruiseTeamChanges.TASK)?.optString("current")!=next.optJSONObject(CruiseTeamChanges.TASK)?.optString("current") ||
            old.optJSONObject("teamDuplicate")?.optString("request")!=next.optJSONObject("teamDuplicate")?.optString("request") ||
            old.has("teamDuplicate")!=next.has("teamDuplicate") ||
            old.optBoolean(CruiseCompletion.EXIT)!=next.optBoolean(CruiseCompletion.EXIT))
            serial.value=serial.value+1
    }

    suspend fun awaitChange(since:Long,heartbeat:Long=0L) {
        if(heartbeat>0L)withTimeoutOrNull(heartbeat){serial.first{it!=since}}
        else serial.first{it!=since}
    }
}

/** Owned by one visible UI collector only. No action or engine reads from this cache.
 * Track both atomic renames and in-process commits. Reread if a stamp is unavailable. */
internal class CruiseUiReader(private val file:java.nio.file.Path,private val trackTask:Boolean=true) {
    private data class Stamp(val version:Long,val key:Any,val size:Long,val modified:java.nio.file.attribute.FileTime)
    private var last:Stamp?=null
    private var lastValue:JSONObject?=null
    private fun stamp():Stamp?=runCatching {
        val version=if(trackTask)CruiseUiSignal.contentVersion else 0L
        val attrs=java.nio.file.Files.readAttributes(file,java.nio.file.attribute.BasicFileAttributes::class.java)
        // Some providers (including the Windows JVM) don't expose a file key.
        // Creation time identifies the replacement there. Never reuse a stamp
        // across a host commit even when size and all timestamps coincide.
        val key=attrs.fileKey()?:attrs.creationTime().takeIf{it.toMillis()>0}
        key?.let{ Stamp(version,it,attrs.size(),attrs.lastModifiedTime()) }
    }.getOrNull()

    fun current(load:()->JSONObject?):JSONObject?=current(lastValue,load)

    fun current(previous:JSONObject?,load:()->JSONObject?):JSONObject? {
        val before=stamp()
        if(before!=null && before==last && previous===lastValue)return previous
        val value=load()
        last=before?.takeIf{value!=null && it==stamp()}
        lastValue=value
        return value
    }
}
