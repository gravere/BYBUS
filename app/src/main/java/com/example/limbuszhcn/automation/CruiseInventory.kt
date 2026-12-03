package com.example.limbuszhcn.automation

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Missing observations are unknown, never an empty collection. */
internal object CruiseInventory {
    data class Training(val level:Int,val sync:Int) {
        val stage:String get()=listOf("", "I", "II", "III", "IV", "V", "VI").getOrElse(sync){sync.toString()}
    }
    fun training(inventory:JSONObject?,id:Int):Training? {
        if(owned(inventory,id)!=true)return null
        val rows=inventory?.optJSONArray("identityTraining")?:return null
        if(rows.length()>4096)return null
        val found=(0 until rows.length()).mapNotNull(rows::optJSONObject).filter{it.optInt("id")==id}
        val row=found.singleOrNull()?:return null
        val level=row.optInt("level",-1);val sync=row.optInt("sync",-1)
        return if(level in 1..1000&&sync in 1..20)Training(level,sync) else null
    }
    fun load(context:Context):JSONObject?=runCatching {
        AutomationStore(File(context.filesDir,"automation-runtime")).read("inventory.json")?.let{doc->
            doc.optJSONObject("inventory")?.put("savedAt",doc.optLong("capturedAt"))}
    }.getOrNull()?.takeIf{it.optBoolean("ready")&&it.optBoolean("complete")}
    private fun ids(inventory:JSONObject?,key:String):Set<Int>? {
        if(inventory?.optBoolean("ready")!=true||!inventory.optBoolean("complete"))return null
        val list=inventory.optJSONArray(key)?:return null
        if(list.length()>4096)return null
        return (0 until list.length()).map{list.optInt(it)}.takeIf{it.all{n->n>0}}?.toSet()
    }
    fun owned(inventory:JSONObject?,id:Int):Boolean?=ids(inventory,"identities")?.contains(id)
    fun missing(team:JSONObject,inventory:JSONObject?):List<FormationMember> {
        val own=ids(inventory,"identities")?:return emptyList()
        val formation=(FormationCode.read(team.optString("_requestedCode",team.optString("team_code"))) as? FormationRead.Known)?.formation?:return emptyList()
        return formation.members.filter{it.identity>0&&it.identity !in own}
    }
    fun execution(team:JSONObject,inventory:JSONObject?,rows:JSONArray?):JSONObject {
        val copy=JSONObject(team.toString())
        val identities=ids(inventory,"identities")?:return copy
        val egos=ids(inventory,"egos")?:return copy
        val requested=copy.optString("_requestedCode",copy.optString("team_code"))
        val original=(FormationCode.read(requested) as? FormationRead.Known)?.formation?:return copy
        val default=(0 until (rows?.length()?:0)).firstNotNullOfOrNull {i->
            (FormationCode.read(rows!!.optJSONObject(i)?.optString("defaultCode").orEmpty()) as? FormationRead.Known)?.formation
        }?:return copy
        val members=original.members.map {member->
            val base=default.members.single{it.sinner==member.sinner}
            val identity=if(member.identity>0&&member.identity !in identities)base.identity else member.identity
            require(identity==0||identity in identities){"尚未读到初始人格，未应用替代编队"}
            member.copy(identity=identity,egos=member.egos.mapIndexed {i,id->
                if(id==0||id in egos)id else base.egos[i].takeIf{it==0||it in egos}?:0
            })
        }
        return copy.put("_requestedCode",requested).put("team_code",FormationCode.write(original.copy(members=members)))
    }
    /** Three-way merge: retain requested members where the game's fallback is unchanged. */
    fun merge(desired:String,previous:String,current:String):String {
        fun decode(code:String)=(FormationCode.read(code) as? FormationRead.Known)?.formation
        val target=decode(desired)?:return current
        val before=decode(previous)?:return desired
        val after=decode(current)?:return desired
        return FormationCode.write(target.copy(members=target.members.mapIndexed {i,m->
            val p=before.members[i];val n=after.members[i]
            m.copy(identity=if(n.identity==p.identity)m.identity else n.identity,
                order=if(n.order==p.order)m.order else n.order,
                egos=m.egos.mapIndexed{j,id->if(n.egos[j]==p.egos[j])id else n.egos[j]})
        }))
    }
    fun syncLocal(context:Context) {
        if(!com.example.limbuszhcn.BuildConfig.CRUISE_AVAILABLE||!CruiseSettings(context).enabled)return
        val runtime=AutomationStore(File(context.filesDir,"automation-runtime"))
        val store=AutomationStore(File(context.filesDir,"automation"))
        val names=FormationNameCatalog.parse(runtime.read("formation-names.json")?.optJSONObject("catalog"))
        store.recoverNames(names)
        val document=runtime.read("formations.json")?:return
        val rows=document.optJSONArray("formations")?:return
        val settings=CruiseSettings(context).preferences
        val stamp=document.optLong("capturedAt")
        if(stamp<=0||stamp==settings.getLong("formations_synced_at",0)&&
            settings.getInt("formations_sync_schema",0)==2)return
        store.syncGameTeams(rows)
        store.recoverNames(names)
        settings.edit().putLong("formations_synced_at",stamp).putInt("formations_sync_schema",2).apply()
    }
}

internal object CruiseEarnings {
    private val keys=listOf("passLevel","passExp","experienceTickets","thread")
    fun settling(state:JSONObject,inventory:JSONObject?,now:Long):Boolean {
        if(!state.has("earningsStart")||!state.has("plan")||state.optBoolean("earningsSettled"))return false
        val began=state.optLong("earningsSettleAt",-1)
        if(began<0||now<began)state.put("earningsSettleAt",now)
        observe(state,inventory)
        // The guest's bounded inventory cache refreshes every 2.5 seconds. Read after
        // the last reward animation before stopping observation; never invent a gain.
        if(now-state.optLong("earningsSettleAt")<3000)return true
        state.put("earningsSettled",true)
        return false
    }
    fun observe(state:JSONObject,inventory:JSONObject?) {
        if(inventory?.optBoolean("ready")!=true||inventory.optString("session").isEmpty())return
        val current=JSONObject().put("session",inventory.getString("session"))
        keys.forEach{key->if(inventory.has(key)&&inventory.optLong(key,-1)>=0)current.put(key,inventory.getLong(key))}
        if(!state.has("earningsStart"))state.put("earningsStart",current)
        if(state.optJSONObject("earningsStart")?.optString("session")!=current.optString("session")) {
            state.put("earningsInterrupted",true);return
        }
        state.put("earningsNow",current)
    }
    fun summary(state:JSONObject):List<Pair<String,String>> {
        val start=state.optJSONObject("earningsStart");val end=state.optJSONObject("earningsNow")
        fun gain(key:String,unit:String):String {
            if(state.optBoolean("earningsInterrupted")||start?.has(key)!=true||end?.has(key)!=true)return "未读取"
            val n=end.optLong(key)-start.optLong(key)
            return if(n>=0)"+$n $unit" else "$n $unit"
        }
        return listOf("通行证" to gain("passLevel","级"),"经验卡" to gain("experienceTickets","张"),"纺锤" to gain("thread","个"))
    }
}
