package com.example.limbuszhcn.automation

import android.app.ActivityManager
import android.content.*
import android.net.Uri
import android.os.*
import com.lody.virtual.client.stub.CruiseServiceLease
import com.lody.virtual.client.stub.StubManifest
import org.json.JSONObject

/** A foreground notification protects its owner, not a separate cached game process. */
internal class CruiseProcessBinding(private val context:Context,private val write:(JSONObject)->Unit) {
    private var connection:ServiceConnection?=null
    private var binder:IBinder?=null
    private var pid=0
    private var nextCheck=0L
    private var state="idle"
    private var importance=-1
    private var boundAt=0L
    private var errorClass=""
    private val drain=CruiseBindingDrain()
    private val pauseWindow=CruiseBackgroundPauseWindow()

    @Synchronized fun onAutomaticPause(task:String,frame:JSONObject?,now:Long) {
        if(state=="bound" && connection!=null && binder?.isBinderAlive==true)
            pauseWindow.arm(task,pid,frame,now)
    }

    @Synchronized fun update(active:Boolean,frame:JSONObject?,now:Long,window:JSONObject?=null,pausedTask:String="") {
        if(!active){
            if(drain.holdExisting(connection!=null,pid,frame,now)) {
                if(state!="parking"){state="parking";publish(now)}
            } else if(connection!=null && binder?.isBinderAlive==true &&
                pauseWindow.keep(pausedTask,pid,frame,window,now)) {
                // Keep only this already connected service while the player responds.
                // No wake lock, render lease, input or rebind while awaiting a decision.
                if(state!="awaiting_user"){state="awaiting_user";publish(now)}
            } else close()
            return
        }
        pauseWindow.reset()
        if(drain.reset()) {
            if(binder!=null)state="bound" else if(connection!=null)state="binding"
            nextCheck=0
        }
        if(now<nextCheck)return
        nextCheck=now+5000
        val processes=context.getSystemService(ActivityManager::class.java).runningAppProcesses.orEmpty()
        val candidate=CruiseProcessTarget.candidate(frame,window,now,pid)
        val existing=processes.singleOrNull{it.pid==pid&&it.uid==Process.myUid()}
        val target=processes.singleOrNull{it.pid==candidate&&it.uid==Process.myUid()}
        val slot=target?.processName?.let{CruiseProcessTarget.slot(context.packageName,it)}
        // Some ROMs temporarily omit a background process from this list. The
        // existing same-UID lease can still prove the exact PID; never bind by guess.
        val missingFromList=processes.none{it.pid==candidate}
        if(missingFromList && candidate==pid && pid>0 && binder!=null && probe(pid)) {
            state="bound";publish(now);return
        }
        // bindService() is asynchronous. A temporarily incomplete process list
        // must not cancel the exact pending bind before its original deadline.
        // No extra bind, deadline renewal or assumption of a successful lease.
        if(CruiseBindingHandshake.awaitAlreadyRequested(missingFromList,candidate,pid,
            connection!=null,binder!=null,boundAt,now)){
            state="binding";publish(now);return
        }
        if(target==null||slot==null){release();state="game_missing";publish(now);return}
        if(pid!=target.pid||existing==null)release()
        if(connection!=null&&binder==null&&!CruiseBindingHandshake.inWindow(boundAt,now))release()
        pid=target.pid;importance=target.importance
        if(connection==null) {
            val expected=pid
            val callback=object:ServiceConnection {
                override fun onServiceConnected(name:ComponentName,service:IBinder)=synchronized(this@CruiseProcessBinding) {
                    if(connection!==this)return@synchronized
                    binder=service
                    if(!probe(expected)){release();state="identity_rejected"}else if(state!="parking")state="bound"
                    publish(SystemClock.elapsedRealtime())
                }
                override fun onServiceDisconnected(name:ComponentName)=lost("disconnected")
                override fun onNullBinding(name:ComponentName)=lost("identity_rejected")
                override fun onBindingDied(name:ComponentName)=lost("binding_died")
                private fun lost(reason:String)=synchronized(this@CruiseProcessBinding) {
                    if(connection===this){release();state=reason;publish(SystemClock.elapsedRealtime())}
                }
            }
            val intent=Intent(CruiseServiceLease.ACTION).setComponent(ComponentName(context.packageName,StubManifest.getStubServiceName(slot)))
                .setData(Uri.parse("bybus-cruise://process/$pid")).putExtra(CruiseServiceLease.PID,pid)
            connection=callback;boundAt=now;state="binding";errorClass=""
            try {
                if(!context.bindService(intent,callback,Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)) {
                    connection=null;state="bind_rejected"
                }
            } catch(error:RuntimeException){release();state="bind_failed";errorClass=error.javaClass.simpleName}
        } else if(binder!=null&&!probe(pid)) {release();state="probe_failed"}
        publish(now)
    }
    @Synchronized fun parking():Boolean = connection!=null&&state=="parking"

    private fun probe(expected:Int):Boolean {
        val input=Parcel.obtain();val output=Parcel.obtain()
        return try {
            input.writeInterfaceToken(CruiseServiceLease.DESCRIPTOR)
            if(binder?.transact(IBinder.FIRST_CALL_TRANSACTION,input,output,0)!=true)false else {
                output.readException();val actual=output.readInt();importance=output.readInt();actual==expected
            }
        } catch(_:Exception){false} finally {input.recycle();output.recycle()}
    }
    private fun publish(now:Long) {
        write(JSONObject().put("schema",1).put("pid",pid).put("hostPid",Process.myPid())
            .put("at",now).put("boundAt",boundAt).put("state",state).put("importance",importance).put("errorClass",errorClass))
    }
    private fun release() {
        pauseWindow.reset()
        val previous=connection;connection=null;binder=null;pid=0;importance=-1
        if(previous!=null)runCatching{context.unbindService(previous)}
    }
    @Synchronized fun close() {
        drain.reset()
        if(state=="idle"&&connection==null)return
        release();state="idle";nextCheck=0;publish(SystemClock.elapsedRealtime())
    }
}

/** A queued user decision can outlive the short renderer shutdown. This is
 * in-memory only and can never create or resurrect a guest process. */
internal class CruiseBackgroundPauseWindow {
    // A system may evict a paused game almost immediately after unbind.
    // Preserve only the verified existing Binder during an automatic pause.
    // The display is parked and no observing, wake lock or input is renewed.
    // Ownership, not elapsed time, limits this connection. Releasing it on a
    // timer can evict the guest even though its task is still waiting for help.
    private var task=""
    private var pid=0
    private var start=0L

    // A foreground stall followed by Home used to release the guest immediately.
    // The foreground evidence that armed the lease is not a user return.
    private var beganInForeground=false
    private var backgroundSince=0L
    fun reset(){task="";pid=0;start=0L;beganInForeground=false;backgroundSince=0L}
    fun arm(id:String,boundPid:Int,frame:JSONObject?,now:Long) {
        if(pid!=0 || id.isBlank() || boundPid<=0 || frame==null || frame.optInt("pid")!=boundPid ||
            frame.optBoolean("displayTransition") ||
            !frame.has("receivedElapsed") || now-frame.optLong("receivedElapsed") !in 0..5_000L)return
        val foreground = frame.opt("privateDisplay")==false && frame.opt("focused")==true
        if (!foreground && frame.opt("privateDisplay")!=true) return
        beganInForeground=foreground
        task=id;pid=boundPid;start=now
    }
    fun keep(id:String,boundPid:Int,frame:JSONObject?,window:JSONObject?,now:Long):Boolean {
        if(pid==0 || boundPid!=pid || id!=task || now<start)return false
        val scene=frame?.takeIf { it.optLong("receivedElapsed",-1)>=start }
        val activity=window?.takeIf { it.optLong("observedElapsed",-1)>=start }
        if (scene!=null && scene.optInt("pid")!=pid || activity!=null && activity.optInt("pid")!=pid)
            return false
        // Snapshot and window reports stop updating independently when the game
        // parks. An old focused frame must not override a newer background report.
        if (beganInForeground) {
            val sceneTime=scene?.optLong("receivedElapsed") ?: -1L
            val windowTime=activity?.optLong("observedElapsed") ?: -1L
            if (scene?.opt("focused")==false && !scene.optBoolean("displayTransition"))
                backgroundSince=maxOf(backgroundSince,sceneTime)
            if (activity?.opt("foreground")==false)
                backgroundSince=maxOf(backgroundSince,windowTime)
            return backgroundSince==0L || !((scene?.opt("focused")==true && sceneTime>backgroundSince) ||
                (activity?.opt("foreground")==true && windowTime>backgroundSince))
        }
        return scene?.optBoolean("focused")!=true && activity?.optBoolean("foreground")!=true
    }
}

internal class CruiseBindingDrain {
    private var startedAt:Long?=null
    fun reset():Boolean = (startedAt!=null).also{startedAt=null}
    fun holdExisting(bound:Boolean,pid:Int,frame:JSONObject?,now:Long):Boolean {
        if(!bound||pid<=0)return false
        val started=startedAt?:now.also{startedAt=it}
        if(now-started !in 0 until 4_000L)return false
        // Only a new receipt from this exact guest can shorten the bounded handoff.
        val parked=frame?.optInt("pid")==pid&&frame.optLong("receivedElapsed",-1) in started..now&&
            frame.optString("displayState")=="parked"&&!frame.optBoolean("privateDisplay")&&
            !frame.optBoolean("displayTransition")
        return !parked
    }
}

/** Reuse only the outstanding bind raised for a verified same-UID game process. */
internal object CruiseBindingHandshake {
    private const val TIMEOUT_MS=15_000L
    fun inWindow(requestedAt:Long,now:Long):Boolean =
        requestedAt>=0 && now>=requestedAt && now-requestedAt<TIMEOUT_MS
    fun awaitAlreadyRequested(missingFromList:Boolean,candidate:Int,expected:Int,requested:Boolean,
                              connected:Boolean,requestedAt:Long,now:Long):Boolean =
        missingFromList && expected>0 && candidate==expected && requested && !connected &&
            inWindow(requestedAt,now)
}

internal object CruiseProcessTarget {
    fun candidate(frame:JSONObject?,window:JSONObject?,now:Long,existing:Int):Int {
        // A verified game window is published before Unity's first model capture.
        // The actual package and PID are still checked by the Binder lease below.
        val sources=listOf(frame to "receivedElapsed",window to "observedElapsed")
            .filter{(value,key)->value!=null&&value.optInt("pid")>0&&now-value.optLong(key,-30_000) in 0..15_000}
        return sources.maxByOrNull{(value,key)->value!!.optLong(key)}?.first?.optInt("pid")?:existing
    }
    fun slot(host:String,process:String):Int? {
        val suffix=process.removePrefix("$host:p")
        if(suffix==process||!suffix.matches(Regex("0|[1-9][0-9]?")))return null
        return suffix.toInt().takeIf{it in 0 until 100}
    }
}
