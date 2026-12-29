package com.example.limbuszhcn.automation

import android.content.Context
import org.json.JSONObject

/** Floating Helm only. No team code is entered and no task or spending settings are loaded. */
internal object HelmRecognition {
    private const val KEY="helm.autoTeam"
    fun enabled(context:Context)=CruiseSettings(context).preferences.getBoolean(KEY,false)
    fun save(context:Context,enabled:Boolean){
        CruiseSettings(context).preferences.edit().putBoolean(KEY,enabled).apply()
    }

    private fun participants(b:JSONObject):Set<Int>? {
        if(!b.optBoolean("defenseComplete"))return null
        val slots=SmartPlanner.rows(b.optJSONArray("defenseSlots"))
        if(slots.isEmpty()||slots.size!=b.optInt("slotCount"))return null
        val units=mutableMapOf<Int,Int>()
        val actions=mutableSetOf<Int>()
        for(slot in slots){
            val unit=slot.optInt("unit")
            val id=slot.optInt("identity")
            val action=slot.optInt("action")
            if(unit==0||action==0||!actions.add(action)||CruiseSinners.index(id)==null||id%100==0)return null
            if(units.getOrPut(unit){id}!=id)return null
        }
        if(units.values.distinctBy{it/100}.size!=units.size)return null
        return units.values.toSet()
    }

    private fun deployed(profile:AutomationProfile):Set<Int>? {
        if(profile.configuration.has(CruiseTeamChanges.SAVED))return null
        val (code,order)=CruiseTeams.rosterPreview(profile)
        val team=(FormationCode.read(code) as? FormationRead.Known)?.formation?:return null
        val members=order?.map{sinner->team.members.single{it.sinner==sinner+1}}?:team.deployment
        if(members.isEmpty()||members.any{it.identity<=0})return null
        return members.map{it.identity}.toSet()
    }

    fun retire(s:JSONObject) {
        s.remove("helmMatchScope")
        s.remove("helmMatchName")
        val global=s.optJSONObject("helmGlobal")?:s.optJSONObject("helmBase")
        if(global!=null)s.optJSONObject("battleOptions")?.put("smart",global)
        HelmFloor.forget(s)
    }

    fun prepare(s:JSONObject,f:CruiseFrame,library:()->List<AutomationProfile>) {
        if(!s.optBoolean("autoHelmTeam")||!s.optBoolean("smartOnly")||s.has("plan")||f.pid<=0)return
        val battle=f.raw.optJSONObject("battle")?:return
        val controller=battle.optInt("controllerId")
        if(controller==0||!battle.optBoolean("active")||!battle.optBoolean("turnKnown")||
            battle.optInt("egoAnimation")!=0||f.raw.optBoolean("truncated")||f.raw.optBoolean("displayTransition"))return
        val scope="${f.pid}/$controller"
        if(s.optString("helmMatchScope")==scope||s.has("smartHand")||s.has("smartNext")||HelmFloor.inFlight(s))return
        val global=s.optJSONObject("helmGlobal")?:return
        val opts=s.optJSONObject("battleOptions")?:return
        if(s.has("helmMatchScope"))retire(s)
        val ids=participants(battle)?:return
        // Pin the decision, including ambiguous/no match, through deaths, extra slots and reinforcements.
        s.put("helmMatchScope",scope)
        val profiles=runCatching{library()}.getOrNull()?:return
        val match=profiles.singleOrNull{runCatching{deployed(it)==ids}.getOrDefault(false)}?:return
        val options=runCatching{CruiseTeams.teamHelm(match)?.inherit(SmartPolicy.parse(global))}.getOrNull()?:return
        if(options.scope==HelmMode.Follow||!options.smart.enabled)return
        HelmFloor.forget(s)
        opts.put("smart",options.smart.json())
        s.put("helmMatchName",match.displayName.take(24))
    }
}
