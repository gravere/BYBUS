package com.example.limbuszhcn.automation

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal data class GearCatalogue(
    val identities:Map<Int,String>,val egoNames:Map<Int,String>,val ranks:Map<Int,Int>,
    val ownedIds:Set<Int>?,val ownedEgos:Set<Int>?
) {
    fun title(id:Int)=identities[id]?:"人格 #$id"
    fun ego(id:Int)=if(id==0)"未装备" else egoNames[id]?:"E.G.O #$id"

    companion object {
        fun load(context:Context):GearCatalogue {
            val data=context.assets.open("automation/roster-options.json").bufferedReader().use{JSONObject(it.readText())}
            val identities=data.getJSONObject("identities")
            val names=identities.keys().asSequence().associate {it.toInt() to identities.getString(it)}.toMutableMap()
            val egos=data.getJSONObject("egos")
            val titles=mutableMapOf<Int,String>()
            val tiers=mutableMapOf<Int,Int>()
            egos.keys().forEach {id->
                val pair=egos.getJSONArray(id)
                tiers[id.toInt()]=pair.getInt(0)
                titles[id.toInt()]=pair.getString(1)
            }
            runCatching {CruiseIdentityIndex.read(context,false)}.getOrNull()?.titles?.forEach { (id,label)->
                if(label.isNotBlank())names[id]=label
            }
            titles.putAll(CruiseEgoNames.load(context))
            val inventory=CruiseInventory.load(context)
            val ids=CruiseInventory.ownedItems(inventory,"identities")
            val weapons=CruiseInventory.ownedItems(inventory,"egos")
            ids?.forEach { names.putIfAbsent(it,"新人格 #$it") }
            val observed=AutomationStore(File(context.filesDir,"automation-runtime")).read("formations.json")?.optJSONArray("formations")
            // Learn new ranks only from unambiguous, game-observed loadouts. Never
            // infer a risk level from ID order or from a downloaded team code.
            val slots=mutableMapOf<Int,MutableSet<Int>>()
            for(i in 0 until minOf(40,observed?.length()?:0)) {
                val row=observed?.optJSONObject(i)?:continue
                if(row.optString("rosterCheck")=="conflict")continue
                val form=CruiseTeamChanges.known(row.optString("code"))?:continue
                form.members.forEach { member->member.egos.forEachIndexed { rank,id->
                    if(id>0)slots.getOrPut(id){mutableSetOf()}.add(rank)
                }}
            }
            slots.forEach { (id,values)->values.singleOrNull()?.let {tiers[id]=it} }
            return GearCatalogue(names,titles,tiers,ids,weapons)
        }
    }
}

internal object CruiseLoadouts {
    val levels=listOf("ZAYIN","TETH","HE","WAW","ALEPH")
    const val NEW="new-local-"
    fun base():Formation=Formation("bitset-553",(1..12).map { n->
        FormationMember(n,10001+n*100,0,listOf(20001+n*100,0,0,0,0))
    })
    fun move(order:List<Int>,from:Int,to:Int):List<Int> {
        if(from !in order.indices || to !in order.indices || from==to)return order
        return order.toMutableList().apply {add(to,removeAt(from))}
    }
    fun fresh():AutomationProfile {
        val team=JSONObject().put("team_code",FormationCode.write(base())).put("use_team_code",true)
            .put("team_number",1).put("_gameCreatePending",true)
        return AutomationProfile(NEW+UUID.randomUUID(),"新编队",AalcImportKind.Team,System.currentTimeMillis(),team,emptyList())
    }
    fun member(team:JSONObject,sinner:Int):FormationMember =
        requireNotNull(CruiseTeamChanges.known(CruiseTeams.displayCode(team))){"请先同步完整编队"}.members[sinner-1]

    fun equip(team:JSONObject,selection:FormationMember,catalogue:GearCatalogue):JSONObject {
        val formation=requireNotNull(CruiseTeamChanges.known(CruiseTeams.displayCode(team))){"请先同步完整编队"}
        require(selection.sinner in 1..12 && selection.egos.size==5)
        val old=formation.members[selection.sinner-1]
        val id=selection.identity
        if(id!=old.identity) {
            require(id/100==100+old.sinner && id%100>0 && id in catalogue.identities){"人格与罪人不匹配"}
            require(catalogue.ownedIds?.contains(id)!=false){"未持有该人格"}
        }
        selection.egos.forEachIndexed { rank,ego ->
            if(ego!=old.egos[rank]) {
                require(ego!=0 || rank!=0){"请保留 ZAYIN 装备"}
                if(ego!=0) {
                    require(ego/100==200+old.sinner && ego%100>0 && catalogue.ranks[ego]==rank){"E.G.O 的罪人或等级不匹配"}
                    require(catalogue.ownedEgos?.contains(ego)!=false){"未持有该 E.G.O"}
                }
            }
        }
        if(old.identity==id && old.egos==selection.egos)return team
        val revised=formation.copy(members=formation.members.map {if(it.sinner==old.sinner)selection.copy(order=old.order) else it})
        check(revised.usable)
        return JSONObject(team.toString()).apply {
            remove("_requestedCode")
            put("team_code",FormationCode.write(revised));put("use_team_code",true)
        }
    }

    fun protectBinding(current:AutomationProfile,proposed:JSONObject,copy:JSONObject) {
        val old=CruiseTeams.resolve(current)
        val next=proposed.optString("team_code")
        if(next.isBlank() || CruiseTeamBinding.sameCode(next,CruiseTeams.displayCode(old)))return
        require(!current.configuration.has(CruiseTeamChanges.SAVED)){"游戏编队已变化，请先处理同步提醒"}
        require(CruiseTeamChanges.known(next)!=null)
        if(current.configuration.has("_importTemplateCode"))copy.put("_importTemplateCode",next)
        if(current.configuration.has("_gameFormationId") && !current.configuration.optBoolean("_gameCreatePending")) {
            val previous=current.configuration.optString("_gameCode")
            require(CruiseTeamChanges.known(previous)!=null){"请刷新游戏编队后重试"}
            if(!CruiseTeamBinding.sameCode(previous,next))copy.put(CruiseTeamChanges.RESTORE,previous)
            else copy.remove(CruiseTeamChanges.RESTORE)
        }
    }
}
