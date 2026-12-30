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
    data class Portraits(val owned:Set<Int>?,val training:Map<Int,Training>)
    fun portraits(inventory:JSONObject?):Portraits {
        val own=ids(inventory,"identities")?:return Portraits(null,emptyMap())
        val rows=inventory?.optJSONArray("identityTraining")?:return Portraits(own,emptyMap())
        if(rows.length()>4096)return Portraits(own,emptyMap())
        val seen=HashSet<Int>()
        val data=mutableMapOf<Int,Training>()
        for(i in 0 until rows.length()) {
            val row=rows.optJSONObject(i)?:continue
            val id=row.optInt("id")
            if(id !in own)continue
            if(!seen.add(id)){data.remove(id);continue}
            val level=row.optInt("level",-1);val sync=row.optInt("sync",-1)
            if(level in 1..1000&&sync in 1..20)data[id]=Training(level,sync)
        }
        return Portraits(own,data)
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
    fun ownedItems(inventory:JSONObject?,key:String)=ids(inventory,key)
    fun owned(inventory:JSONObject?,id:Int):Boolean?=ids(inventory,"identities")?.contains(id)
    fun missing(team:JSONObject,inventory:JSONObject?):List<FormationMember> {
        val own=ids(inventory,"identities")?.takeIf { it.isNotEmpty() } ?:return emptyList()
        val formation=(FormationCode.read(team.optString("_requestedCode",team.optString("team_code"))) as? FormationRead.Known)?.formation?:return emptyList()
        return formation.members.filter{it.identity>0&&it.identity !in own}
    }
    fun execution(team:JSONObject,inventory:JSONObject?,rows:JSONArray?):JSONObject {
        val copy=JSONObject(team.toString())
        val identities=ids(inventory,"identities")?.takeIf { it.isNotEmpty() } ?:return copy
        val egos=ids(inventory,"egos")?.takeIf { it.isNotEmpty() } ?:return copy
        val requested=copy.optString("_requestedCode",copy.optString("team_code"))
        val original=(FormationCode.read(requested) as? FormationRead.Known)?.formation?:return copy
        val candidates=SmartPlanner.rows(rows).filterNot { it.optString("rosterCheck")=="conflict" }
        val default=candidates.firstNotNullOfOrNull { row->
            (FormationCode.read(row.optString("defaultCode")) as? FormationRead.Known)?.formation
        } ?: candidates.firstOrNull { CruiseTeamBinding.stockWithoutTemplate(it,allowSelected=true) }
            ?.let { CruiseTeamChanges.known(it.optString("code")) }
            ?: return copy
        val members=original.members.map {member->
            val base=default.members.single{it.sinner==member.sinner}
            // A default deck can encode the starter as zero. A ranked member
            // needs its explicit, owned identity to remain a usable formation.
            val identity=if(member.identity>0 && member.identity !in identities) {
                val starter=10001+member.sinner*100
                require((base.identity==0 || base.identity==starter) && starter in identities) {
                    "尚未读到初始人格，未应用替代编队"
                }
                starter
            } else member.identity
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
        val names=FormationNameCatalog.parse(runtime.read("formation-names.json")?.optJSONObject("catalog"))
        syncWithNames(context,names)
    }
    internal fun syncWithNames(context:Context,names:FormationNameCatalog?) {
        if(!com.example.limbuszhcn.BuildConfig.CRUISE_AVAILABLE||!CruiseSettings(context).enabled)return
        val runtime=AutomationStore(File(context.filesDir,"automation-runtime"))
        val store=AutomationStore(File(context.filesDir,"automation"))
        store.recoverNames(names)
        val document=runtime.read("formations.json")?:return
        val rows=document.optJSONArray("formations")?:return
        val settings=CruiseSettings(context).preferences
        val stamp=document.optLong("capturedAt")
        if(stamp<=0||stamp==settings.getLong("formations_synced_at",0)&&
            settings.getInt("formations_sync_schema",0)==4)return
        store.syncGameTeams(rows)
        store.recoverNames(names)
        settings.edit().putLong("formations_synced_at",stamp).putInt("formations_sync_schema",4).apply()
    }
}
