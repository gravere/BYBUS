package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

internal data class AutomationProfile(val id: String, val name: String, val kind: AalcImportKind,
    val addedAt: Long, val configuration: JSONObject, val warnings: List<String>) {
    val remark: String get() = configuration.optString(CruiseTeamLabels.KEY).trim()
    val displayName: String get() = remark.ifEmpty { name }
}

internal class AutomationStore(private val directory: File) {
    /** A precomposed launcher neighbour must not repair files or modify the active account. */
    fun previewProfiles():List<AutomationProfile> = synchronized(lock) {
        decodeProfiles(read("profiles.json")?.optJSONArray("profiles") ?: JSONArray())
    }

    fun profiles(): List<AutomationProfile> = synchronized(lock) {
        val saved = decodeProfiles(read("profiles.json")?.optJSONArray("profiles") ?: JSONArray())
        // Older builds persisted loading placeholders as names.
        val repaired = saved.map { FormationNames.recover(it, null) }
        if (repaired != saved) saveProfiles(repaired)
        repaired
    }
    internal fun decodeProfiles(array:JSONArray) = (0 until array.length()).map { i ->
            val obj = array.getJSONObject(i)
            AutomationProfile(obj.getString("id"), obj.getString("name"), AalcImportKind.valueOf(obj.getString("kind")),
                obj.getLong("addedAt"), obj.getJSONObject("configuration"), obj.getJSONArray("warnings").let { a -> (0 until a.length()).map(a::getString) })
        }

    internal fun <T> libraryLock(action:()->T):T = synchronized(lock,action)

    // Commit only after the whole library has been verified. Concurrent readers
    // use this same lock. Recover both files if the settings commit fails.
    internal fun replaceLibrary(profiles:JSONObject,presets:JSONObject,commit:()->Unit) = synchronized(lock) {
        val oldProfiles=read("profiles.json")
        val oldPresets=read("presets.json")
        fun revert(file:String,previous:JSONObject?) {
            if(previous!=null)write(file,previous)else Files.deleteIfExists(File(directory,file).toPath())
        }
        write("profiles.json",profiles)
        try {
            write("presets.json",presets)
            try { commit() } catch(e:Exception) {
                revert("presets.json",oldPresets)
                throw e
            }
        } catch(e:Exception) {
            revert("profiles.json",oldProfiles)
            throw e
        }
    }
    fun recoverNames(catalog: FormationNameCatalog?) = synchronized(lock) {
        val saved = profiles()
        val repaired = saved.map { FormationNames.recover(it, catalog) }
        if (repaired != saved) saveProfiles(repaired)
    }
    fun saveTask(id:String,draft:CruisePresetSelection.Draft):AutomationProfile = synchronized(lock) {
        val saved=profiles()
        val profile=requireNotNull(saved.singleOrNull{it.id==id}){"队伍已被删除"}
        CruiseTeams.withTask(profile,draft).also { updated ->
            saveProfiles(saved.map{if(it.id==id)updated else it})
        }
    }

    fun acceptSharedTask(target:AutomationProfile,draft:CruisePresetSelection.Draft,imported:JSONObject?) = synchronized(lock) {
        val saved=profiles()
        val current=requireNotNull(saved.singleOrNull { it.id==target.id }){"队伍已被删除"}
        require(current.configuration.toString()==target.configuration.toString()){"队伍已变动，请重新导入"}
        CruiseTeams.acceptSharedTask(current,draft,imported).also { updated ->
            saveProfiles(saved.map{if(it.id==updated.id)updated else it})
        }
    }

    fun applyTemplate(target:AutomationProfile,template:AalcTeamTemplate,draft:CruisePresetSelection.Draft)
        :AutomationProfile = synchronized(lock) {
        val saved=profiles()
        val current=requireNotNull(saved.firstOrNull{it.id==target.id}){"队伍已被删除"}
        require(CruiseTeams.rosterPreview(current)==CruiseTeams.rosterPreview(target) &&
            current.configuration.optInt("_gameFormationId",-1)==target.configuration.optInt("_gameFormationId",-1)) {
            "队伍已变动，请重新选择"
        }
        template.applyTo(current,draft).also { updated ->
            saveProfiles(saved.map{if(it.id==target.id)updated else it})
        }
    }

    fun updateRemark(id: String, value: String): AutomationProfile = synchronized(lock) {
        val saved = profiles()
        val current = requireNotNull(saved.firstOrNull { it.id == id }) { "队伍已被删除" }
        val copy = JSONObject(current.configuration.toString())
        CruiseTeamLabels.set(copy, value)
        current.copy(configuration = copy).also { updated ->
            saveProfiles(saved.map { if (it.id == id) updated else it })
        }
    }
    /** Discovery saves the *entire* post. A formation-only match may have another attached task. */
    fun importDiscovered(value:AalcImportResult):Pair<AutomationProfile,Boolean> = synchronized(lock) {
        require(value.kind==AalcImportKind.Team || value.kind==AalcImportKind.TeamCode)
        AalcTeamTemplate.validatePreview(value)
        val digest=AutomationImportIdentity.fingerprint(value.kind,value.data)
        profiles().firstOrNull{AutomationImportIdentity.matches(it,digest)}?.let{return@synchronized it to true}
        import(value,forceNew=true) to false
    }
    fun import(value: AalcImportResult, now: Long = System.currentTimeMillis(), forceNew:Boolean=false): AutomationProfile = synchronized(lock) {
        require(AalcTeamTemplate.find(value)==null) { "此配置未启用编队码，请先选择目标队伍" }
        val existing = profiles()
        val fingerprint = AutomationImportIdentity.fingerprint(value.kind, value.data)
        if(!forceNew)AutomationImportIdentity.duplicate(existing,value)?.let { return@synchronized it }
        require(existing.size < 100) { "最多保存 100 份配置" }
        val names = existing.map { it.name }.toSet()
        var name = value.title; var index = 2
        while(name in names) name = "${value.title} ${index++}"
        val config=JSONObject(value.data.toString()).put("_importFingerprint",fingerprint)
        // External files cannot claim a binding to this device's game slots.
        fun unbind(value:JSONObject) {
            value.keys().asSequence().toList().filter{it.startsWith("_game")||it.startsWith("_pending")}.forEach(value::remove)
        }
        unbind(config)
        CruiseTeams.rememberImport(config)
        config.optJSONObject("teams")?.let {teams->teams.keys().forEach {key->teams.optJSONObject(key)?.let(::unbind)}}
        // Portable requested names are distinct from another device's slot binding.
        // The live game catalog is checked again before the normal rename UI is used.
        config.optJSONArray("_bybus_name_parts")?.let {
            config.put("_pendingGameNameParts",CruiseConfigExport.nameParts(it)).put("_pendingNameDisplay",name)
        }
        if(value.kind!=AalcImportKind.ThemeWeights)config.put("_gameCreatePending",true).put("_importTitle",name)
        val profile = AutomationProfile(UUID.randomUUID().toString(), name, value.kind, now,config,value.warnings)
        if(value.kind!=AalcImportKind.ThemeWeights)config.put("_importTemplateCode",CruiseTeams.resolve(profile).optString("team_code"))
        saveProfiles(existing + profile); profile
    }
    fun delete(id: String) = synchronized(lock) { saveProfiles(profiles().filterNot { it.id == id }) }
    // Formation content is durable data, not an input observation. Uptime/15-minute leases
    // only apply to touch dispatch; applying a saved team is verified again inside the game.
    fun savedGameTeams(): JSONArray? = synchronized(lock) {
        read("formations.json")?.optJSONArray("formations")?.takeIf { it.length() in 1..40 }
            ?: read("snapshot.json")?.optJSONArray("formations")?.takeIf { it.length() in 1..40 }
    }
    fun clearTeams() = synchronized(lock) {saveProfiles(profiles().filter{it.kind==AalcImportKind.ThemeWeights})}
    fun forgetTeams() = synchronized(lock) {
        for(name in listOf("formations.json","formation-names.json")) {
            val file=File(directory,name)
            check(!file.exists()||file.delete()){ "无法清除已保存的编队记录" }
        }
        read("snapshot.json")?.let {it.remove("formations");it.remove("formationNames");write("snapshot.json",it)}
    }
    private fun retireUnusedCopies(all:MutableList<AutomationProfile>,unused:Map<Int,String>):Boolean {
        if(unused.isNotEmpty()) {
            val stale=all.filter{CruiseTeamBinding.unmodifiedCopy(it,unused)}
            if(stale.isNotEmpty()) {
                val references=listOf("plan.json","presets.json","task.json","cruise.json").mapNotNull{read(it)?.toString()}
                val removable=stale.filterNot{p->references.any{p.id in it}}
                if(removable.isNotEmpty()){
                    write("unused-defaults.json",profileDocument(removable))
                    return all.removeAll(removable.toSet())
                }
            }
        }
        return false
    }

    /** Imported drafts can reach the game before the first full sync. Retire
     * only untouched auto-copies that still match a verified stock roster.
     * Every user edit, reference or pending reservation keeps the slot. */
    fun transferProfiles(rows:JSONArray?):List<AutomationProfile> = synchronized(lock) {
        val profiles=profiles()
        if(rows==null || rows.length() !in 1..40 || profiles.none{it.configuration.optBoolean("_gameCreatePending") &&
                !it.configuration.has("_gameTargetId")})return@synchronized profiles
        val candidates=mutableMapOf<Int,String>()
        val seen=mutableSetOf<Int>()
        for(i in 0 until rows.length()){
            val row=rows.optJSONObject(i)?:return@synchronized profiles
            val slot=row.optInt("id",-1)
            if(slot !in 0..39 || !seen.add(slot))return@synchronized profiles
            if(CruiseTeamBinding.writableDefault(row)&&CruiseTeamBinding.unused(row))
                candidates[slot]=row.getString("code")
        }
        val retained=profiles.toMutableList()
        if(retireUnusedCopies(retained,candidates))saveProfiles(retained)
        retained
    }
    fun syncGameTeams(rows:org.json.JSONArray,now:Long=System.currentTimeMillis(),
                      incomplete:(List<Int>)->Unit={}):Int = syncOrderedTeams(rows,null,now,incomplete)

    fun applyGameOrder(request:JSONObject,order:List<Int>) = synchronized(lock) {
        val all=profiles()
        CruiseDeckOrder.checkLocal(request,all)
        val ranked=CruiseDeckOrder.sorted(all,order)
        saveProfiles(CruiseDeckOrder.layout(request)?.let{CruiseDeckOrder.arrange(ranked,it)}?:ranked)
    }

    fun saveLocalOrder(ids:List<String>) = synchronized(lock) {
        saveProfiles(CruiseDeckOrder.arrange(profiles(),ids))
    }

    fun syncOrderedTeams(rows:JSONArray,displayOrder:List<Int>?,now:Long=System.currentTimeMillis(),
                         incomplete:(List<Int>)->Unit={}):Int = synchronized(lock) {
        require(rows.length() in 1..40) {"尚未读到游戏内编队，请先进入游戏首页"}
        EquippedRoster.check(rows)
        val skipped=mutableListOf<Int>()
        val seen=HashSet<Int>()
        val unused=mutableMapOf<Int,String>()
        val incoming=(0 until rows.length()).mapNotNull {i->
            val row=rows.getJSONObject(i);val slot=row.optInt("id",-1);val code=row.optString("code")
            require(slot in 0..39 && seen.add(slot)){"游戏编队位置无效或重复"}
            if(CruiseTeamBinding.unused(row)){
                unused[slot]=code
                return@mapNotNull null
            }
            val formation=(FormationCode.read(code) as? FormationRead.Known)?.formation
            if(formation?.usable!=true) {
                skipped+=slot+1
                return@mapNotNull null
            }
            Triple(slot,code,
                row.optString("name").trim().take(160))
        }
        require(incoming.isNotEmpty() || unused.isNotEmpty() && skipped.isEmpty()) {
            if(skipped.isEmpty())"游戏内没有可用的参战编队"
            else "第 ${skipped.joinToString("、")} 队数据不完整，已保留原队伍"
        }
        val all=profiles().toMutableList()
        retireUnusedCopies(all,unused)
        for((slot,code) in incoming) {
            // A newly imported slot may be visible before its creator saves the binding.
            // Leave that reservation to the transfer reconciler instead of adding a second profile.
            if(all.any{it.configuration.optBoolean("_gameCreatePending")&&
                    it.configuration.optInt("_gameTargetId",-1)==slot})continue
            // Several task presets may deliberately reuse one game formation.
            // Merge the observed edit into each preset's own requested roster.
            val indices=all.indices.filter{all[it].configuration.optInt("_gameFormationId",-1)==slot ||
                CruiseLibraryBackup.matches(all[it],slot,code)}.ifEmpty{listOf(-1)}
            for(index in indices) {
            val old=all.getOrNull(index)
            val config=old?.configuration?.let{JSONObject(it.toString())}?:JSONObject()
            CruiseTeamChanges.capture(config,old,code,now)
            val row=(0 until rows.length()).map{rows.getJSONObject(it)}.first{it.optInt("id")==slot}
            val name=FormationNames.resolve(row,old)
            config.put(FormationNames.UNAVAILABLE,FormationNames.needsRecovery(row,old))
            row.optJSONArray("nameParts")?.let {config.put("_gameNameParts",it)}
            config.put("_gameName",name)
            config.remove("_gameCreatePending")
            config.remove(CruiseLibraryBackup.HINT)
            val retained=old?.let{teamObject(config,it.kind)}
            val displayed=if(retained!=null && (config.has(CruiseTeamChanges.RESTORE) ||
                    !config.has(CruiseTeamChanges.SAVED)&&CruiseTeamChanges.deploymentOnly(retained,code)))
                CruiseTeamChanges.savedCode(retained)
                else if(old!=null&&config.has("_importTemplateCode"))CruiseInventory.merge(
                CruiseTeams.resolve(old).optString("team_code"),config.optString("_gameCode"),code) else code
            config.put("_gameFormationId",slot).put("_gameSyncedAt",now).put("remark_name",name).put("_gameCode",code)
                .put("team_number",slot+1)
            setTeamCode(config,old?.kind?:AalcImportKind.Team,displayed)
            val profile=AutomationProfile(old?.id?:UUID.randomUUID().toString(),name,old?.kind?:AalcImportKind.Team,
                old?.addedAt?:now,config,old?.warnings?:emptyList())
            CruiseTeams.resolve(profile)
                if(index>=0)all[index]=profile else all.add(profile)
            }
        }
        require(all.size<=100){"队伍已满，请先删除不再使用的配置"}
        saveProfiles(if(displayOrder==null)all else CruiseDeckOrder.sorted(all,displayOrder))
        incomplete(skipped)
        incoming.size
    }
    /** Supersede only this slot's pending restore. Leave other presets and their choices alone. */
    internal fun supersedeRestore(id:String,slot:Int,expected:String,current:String)=synchronized(lock) {
        val all=profiles()
        val old=all.singleOrNull{it.id==id}?:return@synchronized
        val config=JSONObject(old.configuration.toString())
        if(config.optInt("_gameFormationId",-1)!=slot||
            !CruiseTeamBinding.sameCode(expected,config.optString(CruiseTeamChanges.RESTORE)))return@synchronized
        CruiseTeamChanges.capture(config,old,current,System.currentTimeMillis())
        if(!config.has(CruiseTeamChanges.SAVED))return@synchronized
        config.put("_gameCode",current)
        setTeamCode(config,old.kind,current)
        saveProfiles(all.map{if(it.id==id)old.copy(configuration=config) else it})
    }

    fun chooseGameChange(id:String,expected:String,restore:Boolean):AutomationProfile=synchronized(lock) {
        val all=profiles();val old=requireNotNull(all.firstOrNull{it.id==id}){"队伍已删除"}
        val config=JSONObject(old.configuration.toString())
        val change=requireNotNull(config.optJSONObject(CruiseTeamChanges.SAVED)){"编队提醒已处理"}
        require(change.getString("current")==expected){"游戏编队又有变动，请重新查看"}
        if(restore) {
            CruiseTeamChanges.restoreTeam(teamObject(config,old.kind),change.getJSONObject("savedTeam"))
            config.put(CruiseTeamChanges.RESTORE,expected)
        } else {
            val team=teamObject(config,old.kind)
            CruiseTeamChanges.putCode(team,expected)
            team.remove("_requestedCode")
        }
        config.remove(CruiseTeamChanges.SAVED)
        val updated=old.copy(configuration=config)
        saveProfiles(all.map{if(it.id==id)updated else it});updated
    }
    internal fun createTeam(team:JSONObject,plan:CruisePlanSettings):AutomationProfile=synchronized(lock) {
        val profiles=profiles()
        require(profiles.size<100){"最多保存 100 份配置"}
        val unique=generateSequence(1){it+1}.map { "自建队伍 $it" }.first { name->profiles.none { it.name==name } }
        val config=JSONObject(team.toString())
        listOf("profileId","profileName","_gameFormationId","_gameCode","_requestedCode",
            "_gameTargetId","_gameTargetBeforeCode","_gameName","_gameNameParts","_gameSyncedAt",
            CruiseTeamChanges.SAVED,CruiseTeamChanges.RESTORE,CruiseLibraryBackup.HINT).forEach(config::remove)
        val localName=CruiseTeamLabels.normalize(config.optString(CruiseTeamLabels.KEY)).ifBlank {unique}
        config.put("remark_name",localName).put("_gameCreatePending",true).put("_gameCreatedHere",true)
            .put("_bybus_team_plan",JSONObject().put("strategy",plan.strategy.json()).put("battleOptions",plan.battleOptions.json()))
        val entry=AutomationProfile(UUID.randomUUID().toString(),localName,AalcImportKind.Team,System.currentTimeMillis(),config,emptyList())
        val validated=CruiseTeams.resolve(entry)
        require(CruiseTeamChanges.known(validated.optString("team_code"))!=null)
        CruiseBench.validate(validated)
        saveProfiles(profiles+entry)
        entry
    }
    fun update(id:String,name:String,team:JSONObject,plan:CruisePlanSettings,catalog:FormationNameCatalog?=null,
               rosterBase:String?=null):AutomationProfile = synchronized(lock) {
        val all=profiles();val current=requireNotNull(all.firstOrNull{it.id==id}) { "队伍已被删除" }
        require(name==current.name) { "队伍名称只能选择游戏内词条" }
        val pending=team.optJSONArray("_pendingGameNameParts")
        if(pending!=null&&pending.toString()!=current.configuration.optJSONArray("_pendingGameNameParts")?.toString())
            requireNotNull(catalog){"请先同步游戏名称词条"}.validate(FormationNameCatalog.parts(pending))
        val copy=JSONObject(current.configuration.toString())
        val replacement=JSONObject(team.toString()).apply { remove("profileId");remove("profileName");remove(CruiseTeamLabels.KEY);put("remark_name",name.trim()) }
        if(current.kind==AalcImportKind.Configuration) {
            val teams=copy.getJSONObject("teams")
            val key=copy.optJSONArray("teams_active_queue")?.opt(0)?.toString()?:teams.keys().next()
            teams.put(key,replacement)
        } else { copy.keys().asSequence().toList().forEach(copy::remove);replacement.keys().forEach {copy.put(it,replacement.get(it))} }
        // Editor snapshots omit some local-only bookkeeping. Editing task options must
        // not discard a reserved game slot or turn an in-flight import into a new import.
        current.configuration.keys().asSequence().filter{it.startsWith("_game")||it.startsWith("_import")||
            it=="_bybus_plan"||it=="_bybus_policy"}.forEach {
            copy.put(it,current.configuration.get(it))
        }
        copy.put("_bybus_team_plan",JSONObject().put("strategy",plan.strategy.json())
            .put("battleOptions",plan.battleOptions.json()))
        CruiseTeamLabels.set(copy,team.optString(CruiseTeamLabels.KEY,current.remark))
        if(pending!=null) {
            copy.put("_pendingGameNameParts",pending)
            catalog?.let{copy.put("_pendingNameDisplay",it.display(FormationNameCatalog.parts(pending)))}
        } else {copy.remove("_pendingGameNameParts");copy.remove("_pendingNameDisplay")}
        if(rosterBase!=null) {
            val base=CruiseTeams.displayCode(CruiseTeams.resolve(current))
            require(CruiseTeamBinding.sameCode(rosterBase,base)){"编队在编辑期间发生变化，请重新打开后再设置"}
            CruiseLoadouts.protectBinding(current,team,copy)
        }
        val updated=current.copy(name=name.trim(),configuration=copy)
        CruiseTeams.resolve(updated)
        saveProfiles(all.map{if(it.id==id)updated else it});updated
    }
    fun reserve(id:String,slot:Int,code:String)=synchronized(lock) {
        require(slot in 0..39)
        val all=profiles();val old=requireNotNull(all.firstOrNull{it.id==id})
        require(CruiseSlotClaims.owners(all,slot).all{it.id==id}){"本机编队关联已变化，请重新核对"}
        val copy=JSONObject(old.configuration.toString()).put("_gameTargetId",slot).put("_gameTargetBeforeCode",code)
        saveProfiles(all.map{if(it.id==id)old.copy(configuration=copy) else it})
    }
    /** Recheck the owners under the same lock as the single atomic profiles.json write. */
    internal fun releaseAndReserve(id:String,row:JSONObject,proof:String):Boolean=synchronized(lock) {
        val all=profiles()
        val slot=row.getInt("id")
        val target=all.singleOrNull{it.id==id}?:return@synchronized false
        if(!target.configuration.optBoolean("_gameCreatePending") || target.configuration.has("_gameFormationId") ||
            CruiseSlotClaims.proof(all,row)!=proof)return@synchronized false
        val held=CruiseSlotClaims.owners(all,slot)
        if(target in held)return@synchronized false
        saveProfiles(all.map{p->when {
            p.id==id->p.copy(configuration=JSONObject(p.configuration.toString())
                .put("_gameTargetId",slot).put("_gameTargetBeforeCode",row.getString("code")))
            p in held->CruiseSlotClaims.keepLocal(p)
            else->p
        }})
        true
    }
    fun bind(id:String,row:JSONObject):AutomationProfile=bind(id,row,null)
    internal fun bind(id:String,row:JSONObject,restoreExpected:String?):AutomationProfile=synchronized(lock) {
        val all=profiles();val old=requireNotNull(all.firstOrNull{it.id==id})
        val copy=JSONObject(old.configuration.toString());val slot=row.getInt("id");require(slot in 0..39)
        // Only a receipt for the exact pending edit can clear it, even if a late
        // callback passed the transfer check against an earlier file revision.
        if(copy.has(CruiseTeamChanges.RESTORE)) {
            require(slot==copy.optInt("_gameFormationId",-1) &&
                CruiseTeamBinding.sameCode(CruiseTeams.gameCode(old),row.optString("code"))) {
                "编队回读与新保存的阵容不一致，已保留本地配置"
            }
        }
        if(restoreExpected!=null) {
            require(copy.optInt("_gameFormationId",-1)==slot){"编队位置已变化"}
            val change=copy.optJSONObject(CruiseTeamChanges.SAVED)
            if(change!=null&&CruiseTeamBinding.sameCode(restoreExpected,change.optString("current"))&&
                CruiseTeamBinding.sameCode(change.optJSONObject("savedTeam")?.let(CruiseTeamChanges::savedCode).orEmpty(),row.getString("code")))
                copy.remove(CruiseTeamChanges.SAVED)
        }
        val name=FormationNames.resolve(row,old)
        copy.put(FormationNames.UNAVAILABLE,FormationNames.needsRecovery(row,old)).put("remark_name",name)
        copy.put("_gameFormationId",slot).put("_gameName",name).put("_gameCode",row.getString("code"))
            .put("_gameNameParts",row.optJSONArray("nameParts")?:JSONArray()).put("_gameSyncedAt",System.currentTimeMillis())
        copy.remove("_gameCreatePending");copy.remove("_gameCreatedHere")
        copy.remove(CruiseLibraryBackup.HINT)
        copy.remove(CruiseTeamChanges.RESTORE)
        copy.remove("_gameTargetId");copy.remove("_gameTargetBeforeCode")
        if(!copy.has("_importTemplateCode")&&!CruiseTeamChanges.deploymentOnly(CruiseTeams.resolve(old),row.getString("code")))
            setTeamCode(copy,old.kind,row.getString("code"))
        val requested=copy.optJSONArray("_pendingGameNameParts")
        val keptLocal=requested!=null && row.optBoolean("_keepImportedName") &&
            old.configuration.optBoolean("_gameCreatePending") && (row.optBoolean("_reused") ||
                copy.has("_bybus_name_parts") &&
                FormationNameCatalog.parts(requested)==FormationNameCatalog.parts(copy.optJSONArray("_bybus_name_parts")))
        if(keptLocal && old.remark.isBlank()) {
            val title=copy.optString("_importTitle",old.name)
            CruiseTeamLabels.set(copy,title.substring(0,title.offsetByCodePoints(0,
                minOf(CruiseTeamLabels.MAX_LENGTH,title.codePointCount(0,title.length)))))
        }
        if(keptLocal || requested!=null && row.optJSONArray("nameParts")?.let{
                FormationNameCatalog.parts(requested)==FormationNameCatalog.parts(it)}==true) {
            copy.remove("_pendingGameNameParts");copy.remove("_pendingNameDisplay")
        }
        val updated=old.copy(name=name,configuration=copy)
        saveProfiles(all.map{if(it.id==id)updated else it});updated
    }
    private fun saveProfiles(profiles: List<AutomationProfile>) = write("profiles.json", profileDocument(profiles))
    private fun profileDocument(profiles:List<AutomationProfile>)=JSONObject().put("schema", 1)
        .put("profiles", JSONArray(profiles.map { p -> JSONObject().put("id", p.id).put("name", p.name)
            .put("kind", p.kind.name).put("addedAt", p.addedAt).put("configuration", p.configuration).put("warnings", JSONArray(p.warnings)) }))
    private fun teamObject(config:JSONObject,kind:AalcImportKind)=CruiseTeams.source(config,kind)
    private fun setTeamCode(config:JSONObject,kind:AalcImportKind,code:String) {
        teamObject(config,kind).apply {
            // This is an execution-only copy, never a source of truth after a game edit.
            remove("_requestedCode")
            put("team_code",code).put("use_team_code",true)
        }
    }
    fun read(name: String): JSONObject? = synchronized(lock) {
        check(name in ALLOWED)
        val file = File(directory, name)
        if (!file.isFile) return@synchronized null
        require(file.length() <= 4L * AalcImport.MAX_BYTES) { "任务存档过大" }
        JSONObject(file.readText(Charsets.UTF_8)).also { require(it.optInt("schema") == 1) { "任务存档版本不支持" } }
    }
    fun write(name: String, value: JSONObject):Unit = synchronized(lock) {
        check(name in ALLOWED)
        require(value.optInt("schema") == 1)
        val previous=if(name=="cruise.json")read(name) else null
        if(name=="cruise.json") {
            CruiseShelf.markPause(previous,value)
            CruiseHistory.track(previous,value,System.currentTimeMillis(),runCatching { android.os.SystemClock.elapsedRealtime() }.getOrNull())
        }
        check(directory.isDirectory || directory.mkdirs()) { "无法保存自动化配置" }
        val target = File(directory, name).toPath()
        val temp = File(directory, "$name.pending")
        val bytes = value.toString().toByteArray(Charsets.UTF_8)
        require(bytes.size <= 4 * AalcImport.MAX_BYTES)
        java.io.FileOutputStream(temp).use { it.write(bytes); it.fd.sync() }
        Files.move(temp.toPath(), target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        if(name=="cruise.json" && value.optString("status")=="paused" &&
            (previous?.optString("status")!="paused" || previous.optString("id")!=value.optString("id")))runCatching{
            // An ended or replaced task must not erase the last interruption.
            // Only the bounded, allowlisted projection is persisted here.
            val trace=CruiseDecisionTrail.export(value.optJSONArray(CruiseDecisionTrail.KEY))
            if(trace.length()>0)write(CruiseDecisionTrail.FILE,JSONObject().put("schema",1).put(CruiseDecisionTrail.KEY,trace))
        }
        if(name=="cruise.json")CruiseUiSignal.committed(previous,value)
        if(name=="profiles.json")CruiseUiSignal.teamsChanged()
        if(name=="cruise.json")runCatching {
            var history=read(CruiseHistory.FILE)
            if(previous!=null&&previous.optString("id")!=value.optString("id"))
                CruiseHistory.update(history,previous,System.currentTimeMillis())?.let{history=it;write(CruiseHistory.FILE,it)}
            CruiseHistory.update(history,value,System.currentTimeMillis())?.let{write(CruiseHistory.FILE,it)}
        }.onFailure {android.util.Log.w("BybusCruise","Task history could not be saved: "+it.javaClass.simpleName)}
        Unit
    }
    companion object {
        private val lock = Any()
        private val ALLOWED = setOf(CruiseDecisionTrail.FILE,"unused-defaults.json","profiles.json", "presets.json", "task.json", "observe.json", "plan.json", "snapshot.json",
            "cruise.json", "task-history.json", "input.json", "input-result.json", "routes.json", "enabled.json", "display-command.json", "window.json", "formations.json", "formation-names.json", "daily-catalog.json", "inventory.json", "observation-catalog.json", "process-binding.json", CruiseEntranceTrial.FILE)
    }
}
