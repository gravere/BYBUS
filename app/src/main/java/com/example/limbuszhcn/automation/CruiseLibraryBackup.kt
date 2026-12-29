package com.example.limbuszhcn.automation

import com.example.limbuszhcn.update.toLowerHex
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest

/** A local library is distinct from a public team code. Runtime and device
 * state, permissions, logins and issued input are never part of the archive. */
internal object CruiseLibraryBackup {
    const val HINT="_backupSlotHint"
    private const val MAX=10*AalcImport.MAX_BYTES
    private const val HEADER="BYBUS-TEAMS-1\n"
    data class Snapshot(val library:JSONObject,val presets:JSONObject,val draft:CruisePresetSelection.Draft,
                        val helm:SmartPolicy?) {
        val teams:Int get()=library.getJSONArray("profiles").let { list->
            (0 until list.length()).count { list.getJSONObject(it).getString("kind")!=AalcImportKind.ThemeWeights.name }
        }
        val tasks:Int get()=presets.getJSONArray("items").length()
    }

    fun matches(profile:AutomationProfile,slot:Int,code:String):Boolean {
        val c=profile.configuration
        return slot in 0..39 && c.optInt(HINT,-1)==slot && c.optBoolean("_gameCreatePending") &&
            !c.has("_gameTargetId") && !c.has("_gameFormationId") &&
            CruiseTeamBinding.sameCode(CruiseTeams.displayCode(CruiseTeams.resolve(profile)),code)
    }

    private fun stripBinding(o:JSONObject) {
        o.keys().asSequence().toList().filter { it.startsWith("_game") || it.startsWith("_pending") ||
            it==HINT || it=="_requestedCode" }.forEach(o::remove)
    }

    private fun portable(row:JSONObject) {
        val c=row.getJSONObject("configuration")
        val kind=AalcImportKind.valueOf(row.getString("kind"))
        if(kind==AalcImportKind.ThemeWeights)return
        val team=CruiseTeams.source(c,kind)
        val slot=c.optInt("_gameFormationId",c.optInt(HINT,-1))
        val saved=c.optJSONObject(CruiseTeamChanges.SAVED)?.optJSONObject("savedTeam")
        if(saved!=null)CruiseTeamChanges.restoreTeam(team,saved)
        val code=team.optString("team_code").ifBlank { c.optString("_gameCode") }
        require(CruiseTeamChanges.known(code)!=null){"有队伍尚未读到完整编队码，请先同步游戏队伍"}
        stripBinding(c)
        c.optJSONObject("teams")?.let { teams->teams.keys().forEach { key->teams.optJSONObject(key)?.let(::stripBinding) } }
        team.put("team_code",code).put("use_team_code",true)
        // Reuse a slot only on a fresh code match. No account is modified by restore.
        c.put(HINT,slot.takeIf { it in 0..39 }?:-1).put("_gameCreatePending",true)
    }

    private fun empty(key:String)=JSONObject().put("schema",1).put(key,JSONArray())

    fun capture(store:AutomationStore,draft:CruisePresetSelection.Draft,helm:SmartPolicy?):Snapshot=store.libraryLock {
        val library=store.read("profiles.json")?:empty("profiles")
        val profiles=library.getJSONArray("profiles")
        for(i in 0 until profiles.length())portable(profiles.getJSONObject(i))
        val presets=store.read("presets.json")?:empty("items")
        val rows=presets.getJSONArray("items")
        val active=draft.presetId?.takeIf { id ->
            (0 until rows.length()).any { rows.optJSONObject(it)?.optString("id")==id }
        }
        Snapshot(library,presets,draft.copy(presetId=active),helm)
    }

    private fun digest(raw:ByteArray)=MessageDigest.getInstance("SHA-256").digest(raw).toLowerHex()

    fun encode(snapshot:Snapshot):ByteArray {
        val draft=snapshot.draft
        val root=JSONObject().put("library",snapshot.library).put("presets",snapshot.presets)
            .put("next",JSONObject().put("profile",draft.profile).put("policy",draft.policy)
                .put("plan",draft.plan.json()).put("preset",draft.presetId))
            .put("globalHelm",snapshot.helm?.json())
        val body=root.toString().toByteArray()
        require(body.size<=MAX){"队伍备份过大"}
        return (HEADER+digest(body)+"\n").toByteArray()+body
    }

    fun read(input:InputStream):ByteArray {
        val output=ByteArrayOutputStream()
        val b=ByteArray(16384)
        while(true) {
            val n=input.read(b)
            if(n<0)break
            require(n>0 && output.size()+n<=MAX+HEADER.length+65){"队伍备份过大或无法读取"}
            output.write(b,0,n)
        }
        return output.toByteArray()
    }

    fun decode(store:AutomationStore,bytes:ByteArray):Snapshot {
        val offset=HEADER.length+65
        require(bytes.size in offset+1..MAX+offset && String(bytes,0,HEADER.length,Charsets.UTF_8)==HEADER){
            "请选择由 BYBUS「本地备份」导出的 .bybus 文件"
        }
        val body=bytes.copyOfRange(offset,bytes.size)
        require(String(bytes,HEADER.length,65,Charsets.UTF_8)==digest(body)+"\n"){"备份文件不完整或已经损坏"}
        val text=body.toString(Charsets.UTF_8)
        // Bound nesting and reject duplicate fields before platform JSON parsing.
        CruiseJsonImport(text,library=true).read()
        val root=JSONObject(text)
        val library=root.getJSONObject("library")
        val presets=root.getJSONObject("presets")
        val list=library.getJSONArray("profiles")
        val items=presets.getJSONArray("items")
        require(library.getInt("schema")==1 && presets.getInt("schema")==1 &&
            list.length() in 1..100 && items.length()<=100){"队伍或任务数量无效"}
        for(i in 0 until list.length())portable(list.getJSONObject(i))
        val ids=mutableSetOf<String>()
        for(p in store.decodeProfiles(list)) {
            require(p.id.length in 1..160 && ids.add(p.id) && p.name.length<=320){"队伍编号重复或名称过长"}
            if(p.kind!=AalcImportKind.ThemeWeights) {
                val team=CruiseTeams.resolve(p)
                if(team.has(CruiseBench.KEY))CruiseBench.validate(team)
                p.configuration.optJSONObject("_bybus_plan")?.let(CruisePlanSettings::parse)
                CruiseTeams.teamHelm(p)
            }
        }
        val keys=mutableSetOf<String>()
        fun policy(item:JSONObject)=item.getString("policy").also{ require(it in setOf("winrate","damage")) }
        for(i in 0 until items.length()) {
            val item=items.getJSONObject(i)
            require(item.getString("id").length in 1..160 && keys.add(item.getString("id")) &&
                item.getString("name").length in 1..160){"任务配置无效或重复"}
            policy(item)
            item.getLong("updatedAt")
            CruisePlanSettings.parse(item.getJSONObject("plan"))
            if(item.optString("profile") !in ids)item.put("profile",JSONObject.NULL)
        }
        require(listOf(library,presets).all{it.toString().toByteArray().size<=4*AalcImport.MAX_BYTES}){"还原后的配置超出本机上限"}
        val next=root.getJSONObject("next")
        val draft=CruisePresetSelection.Draft(next.optString("profile").takeIf{it in ids},policy(next),
            CruisePlanSettings.parse(next.getJSONObject("plan")),next.optString("preset").takeIf{it in keys})
        return Snapshot(library,presets,draft,root.optJSONObject("globalHelm")?.let(SmartPolicy::parse))
    }
}
