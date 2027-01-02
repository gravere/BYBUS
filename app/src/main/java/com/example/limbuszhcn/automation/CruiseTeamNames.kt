package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

internal data class FormationNamePart(val key:Int,val value:Int) {
    fun json()=JSONObject().put("k",key).put("v",value)
}
internal data class FormationNameChoice(val part:FormationNamePart,val text:String)
internal data class FormationNameGroup(val key:Int,val title:String,val choices:List<FormationNameChoice>)
internal object FormationNames {
    const val UNAVAILABLE = "_gameNameUnavailable"
    private val missing = Regex("^(?:(?:Unknown|未知|不明|알 수 없음)(?:\\s*[·・/|]\\s*)?)+$", RegexOption.IGNORE_CASE)
    fun usable(value:String) = value.isNotBlank() && value.length <= 160 && !missing.matches(value.trim())
    fun needsRecovery(row:JSONObject,previous:AutomationProfile?):Boolean {
        if(row.optBoolean("namesReady",true)&&usable(row.optString("name")))return false
        return previous==null||previous.configuration.optBoolean(UNAVAILABLE)||!usable(previous.name)||
            previous.configuration.optJSONArray("_gameNameParts")?.toString()!=row.optJSONArray("nameParts")?.toString()
    }
    fun recover(profile:AutomationProfile,catalog:FormationNameCatalog?):AutomationProfile {
        val config=profile.configuration
        if(profile.kind==AalcImportKind.ThemeWeights||
            (usable(profile.name)&&!config.optBoolean(UNAVAILABLE)))return profile
        val slot=config.optInt("_gameFormationId",-1)
        val restored=runCatching {
            val parts=FormationNameCatalog.parts(config.optJSONArray("_gameNameParts"))
            if(parts.isNotEmpty())catalog?.display(parts)?.takeIf(::usable) else null
        }.getOrNull() ?: config.optString("_gameName").takeIf{!config.optBoolean(UNAVAILABLE)&&usable(it)}
        val name=restored ?: if(slot in 0..39)"编队 ${slot+1}" else "导入的队伍"
        val unavailable=restored==null
        if(profile.name==name&&config.optBoolean(UNAVAILABLE)==unavailable)return profile
        val copy=JSONObject(config.toString()).put("_gameName",name).put("remark_name",name).put(UNAVAILABLE,unavailable)
        return profile.copy(name=name,configuration=copy)
    }
    fun resolve(row:JSONObject, previous:AutomationProfile?):String {
        val received=row.optString("name").trim()
        if(row.optBoolean("namesReady",true)&&usable(received))return received
        val oldParts=previous?.configuration?.optJSONArray("_gameNameParts")?.toString()
        if(oldParts==row.optJSONArray("nameParts")?.toString() && previous!=null && usable(previous.name))return previous.name
        return "编队 ${row.getInt("id")+1}"
    }
}

/** A local label never enters the game's keyword-based rename request. */
internal object CruiseTeamLabels {
    const val KEY="_bybusRemark"
    const val MAX_LENGTH=40
    fun normalize(value:String):String = value.replace(Regex("[\\s\\p{Cc}]+")," ").trim().also {
        require(it.codePointCount(0,it.length)<=MAX_LENGTH){"备注最多 40 个字"}
    }
    fun set(config:JSONObject,value:String) {
        val text=normalize(value)
        if(text.isEmpty())config.remove(KEY) else config.put(KEY,text)
    }
    fun matches(profile:AutomationProfile,query:String):Boolean =
        profile.displayName.contains(query.trim(),true)||profile.name.contains(query.trim(),true)
}
internal data class FormationNameCatalog(val maximum:Int,val delimiter:String,val groups:List<FormationNameGroup>) {
    fun validate(parts:List<FormationNamePart>) {
        require(parts.size<=maximum&&parts.distinct().size==parts.size) {"名称词条数量不符合游戏规则"}
        require(parts.all {p->groups.any{g->g.choices.any{it.part==p}}}) {"游戏名称词条已变化，请重新同步编队"}
    }
    fun display(parts:List<FormationNamePart>):String {
        validate(parts)
        return parts.joinToString(delimiter){p->groups.flatMap{it.choices}.first{it.part==p}.text}
    }
    companion object {
        fun parse(root:JSONObject?):FormationNameCatalog?=runCatching {
            requireNotNull(root)
            val maximum=root.getInt("maximum").also{require(it in 1..12)}
            val groups=root.getJSONArray("groups").let {a->(0 until a.length()).map {i->
                val g=a.getJSONObject(i);val key=g.getInt("key")
                FormationNameGroup(key,g.getString("title"),g.getJSONArray("choices").let{c->(0 until c.length()).map{j->
                    val row=c.getJSONObject(j);FormationNameChoice(FormationNamePart(key,row.getInt("id")),row.getString("text"))
                }})
            }}
            require(groups.size in 1..12&&groups.map{it.key}.distinct().size==groups.size)
            require(groups.all{FormationNames.usable(it.title)&&it.choices.isNotEmpty()&&it.choices.size<=300&&it.choices.all{c->FormationNames.usable(c.text)}})
            require(groups.all{it.choices.map{c->c.part}.distinct().size==it.choices.size})
            FormationNameCatalog(maximum,root.optString("delimiter"," · ").take(12),groups)
        }.getOrNull()
        /** Validate the full request before clearing or changing even one selected term. */
        fun liveChoices(popup:JSONObject,want:List<FormationNamePart>):Map<FormationNamePart,JSONObject>? {
            val max=popup.optInt("maximum",-1)
            if(max !in 1..12 || want.size>max || want.distinct().size!=want.size)return null
            if(want.isEmpty())return emptyMap()
            val choices=popup.optJSONArray("choices")?:return null
            if(choices.length() !in 1..3600)return null
            val result=mutableMapOf<FormationNamePart,JSONObject>()
            val controls=mutableSetOf<Int>()
            for(i in 0 until choices.length()) {
                val row=choices.optJSONObject(i)?:return null
                val key=FormationNamePart(row.optInt("k",-1),row.optInt("v",-1))
                if(key !in want)continue
                val id=row.optInt("select")
                if(id==0 || !controls.add(id) || result.put(key,row)!=null)return null
            }
            return result.takeIf{it.size==want.size}
        }
        fun singleSelection(popup:JSONObject,want:List<FormationNamePart>,sent:Int):Boolean {
            if(sent==0 || want.size!=1)return false
            val expected=liveChoices(popup,want)?.get(want.single())?:return false
            if(expected.optInt("select")!=sent || expected.opt("selected")!=true)return false
            val all=popup.getJSONArray("choices")
            return (0 until all.length()).all { i->
                val row=all.optJSONObject(i)?:return false
                row===expected || row.opt("selected")==false && row.optInt("select")!=sent
            }
        }
        fun parts(array:JSONArray?):List<FormationNamePart> = if(array==null)emptyList() else
            (0 until array.length()).map{array.getJSONObject(it).let{p->FormationNamePart(p.getInt("k"),p.getInt("v"))}}
        fun json(parts:List<FormationNamePart>)=JSONArray(parts.map{it.json()})
    }
}

internal object CruiseTeamBinding {
    fun code(team:JSONObject)=team.optString("team_code").trim()
    fun sameCode(a:String,b:String):Boolean {
        val first=(FormationCode.read(a) as? FormationRead.Known)?.formation?:return false
        val second=(FormationCode.read(b) as? FormationRead.Known)?.formation?:return false
        return first.members==second.members
    }
    // A reserved slot may serialize starter equipment as either an implicit
    // zero or a full ID. This is a receipt only, never permission to write.
    fun importedReceipt(wanted:JSONObject,row:JSONObject):Boolean {
        if(row.optString("rosterCheck") !in setOf("confirmed","filled") ||
            row.optInt("id",-1)!=wanted.optInt("_gameFormationId",-2))return false
        val requested=CruiseTeamChanges.known(code(wanted))?:return false
        val observed=(FormationCode.read(row.optString("code")) as? FormationRead.Known)?.formation?:return false
        val equipped=row.optJSONArray("equippedIds")?:return false
        if(equipped.length()!=12)return false
        fun normalize(m:FormationMember)=m.copy(
            identity=if(m.identity==0)10001+m.sinner*100 else m.identity,
            egos=m.egos.mapIndexed { index,id->if(index==0 && id==0)20001+m.sinner*100 else id })
        val expected=requested.members.map(::normalize)
        val actual=observed.members.map(::normalize)
        if(expected.zip(actual).any{(x,y)->x.copy(order=y.order)!=y ||
                equipped.optInt(y.sinner-1)!=y.identity})return false
        if(!observed.copy(members=actual).usable)return false
        if(expected==actual)return true
        // Game can keep just a stage-limited prefix. A changed order or a
        // bench variant is never evidence of this transfer.
        val team=JSONObject(wanted.toString()).put("team_code",FormationCode.write(requested.copy(members=expected)))
        return CruiseTeamChanges.deploymentOnly(team,FormationCode.write(observed.copy(members=actual)))
    }
    // Read-only sync policy. Never infer that a game slot is safe to overwrite.
    private val generatedName=Regex("""(?:编队|編隊|队伍|隊伍|预设|編成|Team|Formation|팀)\s*#?\s*0*(\d+)""",RegexOption.IGNORE_CASE)
    private fun generic(name:String,slot:Int)=name.isBlank() || name.trim()=="编队" ||
        generatedName.matchEntire(name.trim())?.groupValues?.get(1)?.toIntOrNull()==slot+1
    private fun initial(code:String):List<Int>? {
        val team=(FormationCode.read(code) as? FormationRead.Known)?.formation?:return null
        if(team.members.size!=12 || team.members.any { m ->
                m.identity!=0 && m.identity!=10001+100*m.sinner ||
                    m.egos.first()!=0 && m.egos.first()!=20001+100*m.sinner ||
                    m.egos.drop(1).any{it!=0}
            })return null
        return team.members.map{it.order}
    }
    // The game may encode starter identities/E.G.O as zero and return their
    // explicit ids from equippedIds. Compare the actual per-slot template,
    // preserving all deployment ranks. Do not relax matching for custom teams.
    private fun matchesDefault(row:JSONObject,allowImplicit:Boolean=true):Boolean {
        val code=row.optString("code")
        val stock=row.optString("defaultCode")
        if(stock.isBlank())return false
        if(sameCode(code,stock))return true
        if(!allowImplicit)return false
        val order=initial(code)?:return false
        return order==initial(stock)
    }

    // Some builds have no callable default-formation factory. An entirely
    // undeployed team with an explicitly empty name, all 12 stock identities
    // confirmed via the separate equipment list, and no custom E.G.O is the
    // only fallback. The transfer also requires two independent samples.
    internal fun stockWithoutTemplate(row:JSONObject,allowSelected:Boolean=false):Boolean {
        val slot=row.optInt("id",-1)
        val title=(row.opt("name") as? String)?.trim()?:return false
        if(slot !in 0..39 || !(row.opt("current")==false || allowSelected && row.opt("current")==true) || row.opt("namesReady")!=true ||
            row.optJSONArray("nameParts")?.length()!=0 || !generic(title,slot) ||
            !row.isNull("defaultCode") || row.optString("rosterCheck") !in setOf("confirmed","filled"))return false
        val equipped=row.optJSONArray("equippedIds")?:return false
        if(equipped.length()!=12 || (0 until 12).any{equipped.optInt(it)!=10101+100*it})return false
        return initial(row.optString("code"))?.all{it==0}==true
    }

    // Only the strong subset of read-only unused slots is writable. Never
    // assume that a blank label or an unselected team alone means "empty".
    fun writableDefault(row:JSONObject):Boolean {
        if(row.optInt("id",-1) !in 0..39 || row.optBoolean("current") ||
            row.optString("rosterCheck")=="conflict" || row.optString("code").isBlank() ||
            row.optJSONArray("nameParts")?.length()!=0)return false
        if(row.optBoolean("namesReady") && !generic(row.optString("name"),row.getInt("id")))return false
        if(row.optString("defaultCode").isBlank())return row.optBoolean("empty") || stockWithoutTemplate(row)
        return matchesDefault(row, generic(row.optString("name"),row.getInt("id")))
    }
    fun unused(row:JSONObject):Boolean {
        if(row.optBoolean("current") || row.optString("rosterCheck")=="conflict")return false
        if(!row.isNull("nameParts") && row.optJSONArray("nameParts")?.length()!=0)return false
        if(row.optBoolean("empty") && (row.optString("defaultCode").isBlank() || sameCode(row.optString("code"),row.optString("defaultCode"))))return true
        if(!generic(row.optString("name"),row.optInt("id",-1)))return false
        val code=row.optString("code")
        val stock=row.optString("defaultCode")
        if(stock.isNotBlank())return matchesDefault(row)
        // The native roster check may have filled implicit starter IDs. Preserve all
        // custom deployment orders, non-starter identities and additional E.G.O.
        val order=initial(code)?:return false
        return (row.has("nameParts") || row.optString("name").trim()=="编队") && order.all{it==0}
    }
    private val autoFields=setOf(CruiseDeckOrder.RANK,"_gameFormationId","_gameSyncedAt","_gameName","_gameNameParts",
        FormationNames.UNAVAILABLE,"remark_name","_gameCode","team_code","use_team_code","team_number")
    fun unmodifiedCopy(profile:AutomationProfile,unused:Map<Int,String>):Boolean {
        val c=profile.configuration
        val slot=c.optInt("_gameFormationId",-1)
        val code=unused[slot]?:return false
        return profile.kind==AalcImportKind.Team && profile.warnings.isEmpty() &&
            c.has("_gameSyncedAt") && c.keys().asSequence().all{it in autoFields} &&
            (c.isNull("_gameNameParts") || c.optJSONArray("_gameNameParts")?.length()==0) &&
            listOf(profile.name,c.optString("_gameName"),c.optString("remark_name")).all{generic(it,slot)} &&
            sameInitialOrCode(code,c.optString("_gameCode")) && sameInitialOrCode(code,c.optString("team_code"))
    }
    private fun sameInitialOrCode(a:String,b:String)=sameCode(a,b) ||
        initial(a)?.let{it==initial(b)}==true
    fun real(profile:AutomationProfile):Boolean = profile.kind!=AalcImportKind.ThemeWeights&&CruiseTeams.isRealTeam(profile)
    fun pending(profile:AutomationProfile):Boolean=real(profile)&&
        (profile.configuration.optBoolean("_gameCreatePending")||profile.configuration.has("_pendingGameNameParts")||profile.configuration.has(CruiseTeamChanges.RESTORE))
    fun status(profile:AutomationProfile):String=when {
        profile.configuration.has(CruiseTeamChanges.RESTORE)->"编队待同步"
        profile.configuration.has(CruiseLibraryBackup.HINT)->"待核对游戏编队"
        profile.configuration.optBoolean("_gameCreatePending")->"待建立到游戏"
        profile.configuration.has("_pendingGameNameParts")->"名称待同步"
        profile.configuration.has("_gameFormationId")->"游戏编队 ${(CruiseDeckOrder.rank(profile)?:profile.configuration.getInt("_gameFormationId"))+1}"
        else->"待同步"
    }
    fun freeSlot(rows:JSONArray,reserved:Set<Int>):JSONObject?=(0 until rows.length()).mapNotNull(rows::optJSONObject)
        .filter { row ->
            row.optBoolean("empty") && row.optInt("id",-1) !in reserved && writableDefault(row)
        }
        .minByOrNull{it.getInt("id")}
}
