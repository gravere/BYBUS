package com.example.limbuszhcn.automation

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import org.json.JSONObject
import java.security.MessageDigest

/** Only bookmarks live in preferences. The plan and every decision stay with their owners. */
internal object CruiseShelf {
    const val PREF="deferred_cruise"
    const val EDGE="deferred_edge_left"
    const val Y="deferred_edge_offset"
    const val PAUSE="pauseReceipt"
    private const val REVISION="uiChangeReceipt"
    private val valid=Regex("[pstq][0-9a-f]{32}")
    private fun hash(kind:Char,value:String):String {
        val bytes=MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
        return buildString(33) {
            append(kind)
            for(i in 0..15) {
                val b=bytes[i].toInt() and 255
                append("0123456789abcdef"[b shr 4])
                append("0123456789abcdef"[b and 15])
            }
        }
    }

    // A subsequent pause of the same job is a new decision, even while the UI is away.
    fun markPause(previous:JSONObject?,next:JSONObject) {
        if(next.optString("status")!="paused")next.remove(PAUSE)
        else if(previous==null || previous.optString("status")!="paused" || previous.optString("id")!=next.optString("id"))
            next.put(PAUSE,java.util.UUID.randomUUID().toString())
        else if(previous.has(PAUSE))next.put(PAUSE,previous.getString(PAUSE))
    }

    fun token(prompt:CruiseTeamChangePrompt)=hash(if(prompt.task)'t' else 's',prompt.key)
    fun taskChange(run:JSONObject):CruiseTeamChangePrompt? = run.optJSONObject(CruiseTeamChanges.TASK)?.let {
        CruiseTeamChangePrompt(run.optString("id"),true,run.optJSONObject("teamSnapshot")?.optString("profileName").orEmpty(),it)
    }
    fun savedChange(row:AutomationProfile)=row.configuration.optJSONObject(CruiseTeamChanges.SAVED)?.let {
        CruiseTeamChangePrompt(row.id,false,row.displayName,it)
    }
    fun token(run:JSONObject):String? {
        val id=run.optString("id")
        if(id.isBlank() || run.optString("status")!="paused")return null
        run.optString(REVISION).takeIf{valid.matches(it)}?.let{return it}
        taskChange(run)?.let{return token(it)}
        run.optJSONObject("teamDuplicate")?.let{return hash('q',id+":"+it.optString("request",it.optString("profile")))}
        return hash('p',id+":"+run.optString(PAUSE))
    }
    fun project(run:JSONObject,ui:JSONObject) {
        run.optString(PAUSE).takeIf(String::isNotBlank)?.let{ui.put(PAUSE,it)}
        taskChange(run)?.let {ui.put(CruiseTeamChanges.TASK,true).put(REVISION,token(it))}
        if(run.has(CruiseNotificationResume.KEY))ui.put(CruiseNotificationResume.KEY,true)
        if(run.has(CruiseTeamRestoration.KEY))ui.put(CruiseTeamRestoration.KEY,true)
        if(run.optBoolean("popupPaused"))ui.put("popupPaused",true)
            .put("popupLast",JSONObject().put("description",run.optJSONObject("popupLast")?.optString("description").orEmpty()))
    }

    data class Item(val key:String,val run:JSONObject?=null,val change:CruiseTeamChangePrompt?=null,val subtitle:String="") {
        val title get()=when {
            change!=null->change.name.ifBlank{"游戏编队有变动"}
            run?.has("teamDuplicate")==true->run.getJSONObject("teamDuplicate").optString("name").ifBlank{"核对游戏编队"}
            else->run?.let(CruisePlanRunner::progress)?:if(run?.optBoolean("smartOnly")==true)"战斗领航" else "巡航已暂停"
        }
        val detail get()=when {
            change!=null->"编队有变动"
            run?.has("teamDuplicate")==true->"待选择编队"
            else->run?.optString("label").orEmpty().ifBlank{"已暂停"}
        }
    }

    fun resolve(keys:Set<String>,run:JSONObject?,profiles:List<AutomationProfile>):List<Item> = buildList {
        if(run!=null) token(run)?.takeIf(keys::contains)?.let{add(Item(it,run,taskChange(run)))}
        for(row in profiles) {
            val change=savedChange(row)?:continue
            val key=token(change)
            if(key in keys&&none{it.key==key}){
                val kind=if(row.configuration.has("_bybus_team_plan"))"本队打法" else "任务配置"
                add(Item(key,change=change,subtitle=kind))
            }
        }
    }
    fun decode(s:String?)=s.orEmpty().split(',').filter(valid::matches).toSet()
    fun read(prefs:SharedPreferences)=decode(prefs.getString(PREF,null))

    @Synchronized fun keep(context:Context,token:String?) {
        if(token==null||!valid.matches(token))return
        val prefs=CruiseSettings(context).preferences
        val before=read(prefs)
        if(token !in before)prefs.edit().putString(PREF,(before+token).joinToString(",")).apply()
    }

    /** Never let an older asynchronous read discard a later deferral or another profile. */
    @Synchronized fun reconcile(prefs:SharedPreferences,keys:Set<String>,revision:Long,items:List<Item>):Boolean {
        if(read(prefs)!=keys||revision!=CruiseUiSignal.revision)return false
        val live=items.mapTo(linkedSetOf()){it.key}
        if(keys!=live)prefs.edit().putString(PREF,live.joinToString(",")).apply()
        return true
    }
}

@Composable internal fun rememberDeferred():Set<String> {
    val context=LocalContext.current
    val prefs=remember(context){CruiseSettings(context).preferences}
    var keys by remember(prefs){mutableStateOf(CruiseShelf.read(prefs))}
    DisposableEffect(prefs) {
        val listener=SharedPreferences.OnSharedPreferenceChangeListener{_,key->
            if(key==null||key==CruiseShelf.PREF)keys=CruiseShelf.read(prefs)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        keys=CruiseShelf.read(prefs)
        onDispose{prefs.unregisterOnSharedPreferenceChangeListener(listener)}
    }
    return keys
}
