package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal data class CruisePreset(val id:String,val name:String,val profile:String?,val policy:String,
    val plan:CruisePlanSettings,val updatedAt:Long) {
    fun json()=JSONObject().put("id",id).put("name",name).put("profile",profile?:JSONObject.NULL)
        .put("policy",policy).put("plan",plan.json()).put("updatedAt",updatedAt)
}

/** Atomic storage separate from the currently executing plan and from team definitions. */
internal class CruisePresets(private val store:AutomationStore) {
    fun list():List<CruisePreset> = store.read("presets.json")?.optJSONArray("items")?.let { a ->
        (0 until a.length().coerceAtMost(100)).mapNotNull { i -> runCatching {
            val o=a.getJSONObject(i)
            CruisePreset(o.getString("id"),o.getString("name"),if(o.isNull("profile"))null else o.getString("profile"),
                o.getString("policy").also{require(it in setOf("winrate","damage"))},
                CruisePlanSettings.parse(o.getJSONObject("plan")),o.getLong("updatedAt"))
        }.getOrNull() }
    }.orEmpty()
    fun save(name:String,profile:String?,policy:String,plan:CruisePlanSettings,now:Long,id:String?=null):CruisePreset {
        val label=name.trim().take(40);require(label.isNotEmpty()){ "请输入配置名称" }
        require(policy in setOf("winrate","damage"))
        plan.plan(profile)
        val existing=list();require(id!=null||existing.size<100){"最多保存 100 份配置"}
        val value=CruisePreset(id?:UUID.randomUUID().toString(),label,profile,policy,plan,now)
        write(listOf(value)+existing.filterNot{it.id==value.id});return value
    }
    fun delete(id:String)=write(list().filterNot{it.id==id})
    private fun write(items:List<CruisePreset>)=store.write("presets.json",JSONObject().put("schema",1).put("items",JSONArray(items.map{it.json()})))
}
