package com.example.limbuszhcn.automation

import android.content.Context
import org.json.JSONObject

internal enum class HelmMode(val label:String) { Legacy("旧版"), Follow("跟随全局"), Tune("本队微调"), Local("独立配置") }

internal object HelmDefaults {
    const val KEY="global_helm.v1"
    fun read(context:Context):SmartPolicy?=CruiseSettings(context).preferences.getString(KEY,null)?.let {
        runCatching { SmartPolicy.parse(JSONObject(it)) }.getOrNull()
    }
    fun save(context:Context,value:SmartPolicy) {
        CruiseSettings(context).preferences.edit().putString(KEY,value.json().toString()).apply()
    }

    // Three-way merge. A changed personal list, built-in family, schedule or floor
    // is a separate override. An untouched section always follows its live parent.
    fun merge(base:SmartPolicy,team:SmartPolicy,global:SmartPolicy):SmartPolicy {
        if(team==base)return global
        if(global==base)return team
        val schedule=if(team.copy(enabled=base.enabled,rules=base.rules,floors=base.floors,scenes=base.scenes,boughs=base.boughs)==base)global else team
        val scenes=HelmScene.choices.mapNotNull{venue->
            val source=if(team.scenes[venue]==base.scenes[venue])global else team
            source.scenes[venue]?.let{venue to it}
        }.toMap()
        val floors=(1..15).mapNotNull{n->
            (if(base.floors[n]==team.floors[n])global.floors[n] else team.floors[n])?.let{n to it}
        }.toMap()
        val rules=when(team.rules){
            base.rules->global.rules
            else->mergeRules(base.rules,team.rules,global.rules)
        }
        return schedule.copy(enabled=if(team.enabled==base.enabled)global.enabled else team.enabled,rules=rules,
            floors=floors,scenes=scenes,boughs=if(team.boughs==base.boughs)global.boughs else team.boughs)
    }

    private fun mergeRules(base:List<SmartRule>,team:List<SmartRule>,global:List<SmartRule>):List<SmartRule> {
        fun families(rows:List<SmartRule>)=rows.groupBy{it.family}
        val older=families(base)
        val tuned=families(team)
        val live=families(global)
        val local=(older.keys+tuned.keys).filter{older[it]!=tuned[it]}.toSet()
        // Preserve user ordering if priority changed. Do not duplicate a moved rule.
        val template=if(team.map{it.family}==base.map{it.family})global else team
        val used=mutableMapOf<SmartFamily,Int>()
        val result=mutableListOf<SmartRule>()
        fun add(family:SmartFamily) {
            val rows=(if(family in local)tuned else live)[family]?:return
            val i=used[family]?:0
            if(i<rows.size){result.add(rows[i]);used[family]=i+1}
        }
        template.forEach{add(it.family)}
        (team+global).forEach{add(it.family)}
        return if(result.size<=64)result else team
    }

    fun resolve(context:Context,profile:AutomationProfile?,task:CruiseBattleOptions):CruiseBattleOptions {
        return forTask(profile,task,read(context))
    }

    // Keep the team's own policy even while Follow resolves to the live global one.
    fun chooseSource(options:CruiseBattleOptions,follow:Boolean)=
        options.copy(helmMode=if(follow)HelmMode.Follow else HelmMode.Local,adjustedFrom=null)

    fun forTask(profile:AutomationProfile?,task:CruiseBattleOptions,global:SmartPolicy?)=
        (CruiseTeams.teamHelm(profile)?:task).inherit(global).freeze()

    // Explicitly starting the floating Helm enables it for this session only.
    // Fixed defense, E.G.O and floor settings from the last team do not travel with it.
    fun standalone(global:SmartPolicy?)=CruiseBattleOptions(smart=(global?:SmartPolicy()).copy(enabled=true))
}
