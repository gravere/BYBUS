package com.example.limbuszhcn.automation

import android.content.Context
import android.content.SharedPreferences
import com.example.limbuszhcn.update.toLowerHex
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.security.MessageDigest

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
    fun save(name:String,profile:String?,policy:String,plan:CruisePlanSettings,now:Long,id:String?=null):CruisePreset = synchronized(writeLock) {
        val label=name.trim().take(40);require(label.isNotEmpty()){ "请输入配置名称" }
        require(policy in setOf("winrate","damage"))
        plan.plan(profile)
        val existing=list();require(id!=null||existing.size<100){"最多保存 100 份配置"}
        val value=CruisePreset(id?:UUID.randomUUID().toString(),label,profile,policy,plan,now)
        write(listOf(value)+existing.filterNot{it.id==value.id});value
    }
    fun delete(id:String)=synchronized(writeLock){write(list().filterNot{it.id==id})}
    companion object { private val writeLock = Any() }
    private fun write(items:List<CruisePreset>)=store.write("presets.json",JSONObject().put("schema",1).put("items",JSONArray(items.map{it.json()})))
}

/** Stores only the editable next run. The current frozen CruiseService task is never opened here. */
internal object CruisePresetSelection {
    private const val PROFILE = "selected_profile"
    private const val POLICY = "battle_policy"
    private const val PLAN = "next_plan"
    private const val PRESET = "selected_preset"
    private const val PRESET_CONTEXT = "selected_preset_context"
    private val policies = setOf("winrate", "damage")

    data class Draft(
        val profile: String?,
        val policy: String,
        val plan: CruisePlanSettings,
        val presetId: String? = null
    )

    fun affectsDraft(key: String?) = key in setOf(PROFILE, POLICY, PLAN, PRESET, PRESET_CONTEXT)

    fun hasSaved(context:Context)=CruiseSettings(context).preferences.contains(PLAN)
    fun load(context: Context): Draft = read(CruiseSettings(context).preferences.all)

    internal fun read(values: Map<String, *>): Draft {
        val profile = (values[PROFILE] as? String)?.takeIf(String::isNotBlank)
        val storedPolicy = (values[POLICY] as? String)?.takeIf { it in policies }
        val policy = storedPolicy ?: "winrate"
        val rawPlan = values[PLAN] as? String ?: "{}"
        val plan = runCatching { CruisePlanSettings.parse(JSONObject(rawPlan)) }.getOrNull()
        val presetId = (values[PRESET] as? String)?.takeIf {
            plan != null && storedPolicy != null && values[PRESET_CONTEXT] == binding(profile, policy, rawPlan)
        }
        return Draft(profile, policy, plan ?: CruisePlanSettings(), presetId)
    }

    fun apply(context: Context, preset: CruisePreset, profiles: List<AutomationProfile>): Draft =
        write(CruiseSettings(context).preferences, fromPreset(preset, profiles))

    internal fun fromPreset(preset: CruisePreset, profiles: List<AutomationProfile>): Draft {
        val profile = profiles.firstOrNull { it.id == preset.profile && CruiseTeamBinding.real(it) }
        requireNotNull(profile) { "该任务配置未绑定可用队伍，请先重新绑定" }
        CruiseTeams.resolve(profile)
        require(preset.policy in policies)
        preset.plan.plan(profile.id)
        return Draft(profile.id, preset.policy, CruiseTeams.effective(profile,preset.plan), preset.id)
    }

    fun isApplied(draft: Draft, preset: CruisePreset, team: AutomationProfile?=null): Boolean =
        draft.presetId == preset.id && draft.profile == preset.profile &&
            draft.policy == preset.policy && draft.plan == CruiseTeams.effective(team,preset.plan)

    fun withTeam(draft: Draft, team: AutomationProfile): Draft {
        require(CruiseTeamBinding.real(team)) { "请选择可用队伍" }
        if (draft.profile == team.id) { CruiseTeams.resolve(team); return draft.copy(plan=CruiseTeams.effective(team,draft.plan)) }
        return draft.copy(profile = team.id, plan = CruiseTeams.selectPlan(team, draft.plan), presetId = null)
    }

    fun saveDraft(context: Context, draft: Draft): Draft =
        write(CruiseSettings(context).preferences, draft.copy(presetId = null))

    // Deleting a template must not undo the settings the user just loaded,
    // or detach a different template selected while the dialog was open.
    internal fun forgetDeleted(preferences: SharedPreferences, id: String) {
        if (preferences.getString(PRESET, null) == id)
            preferences.edit().remove(PRESET).remove(PRESET_CONTEXT).apply()
    }

    internal fun write(preferences: SharedPreferences, draft: Draft): Draft {
        stage(preferences,draft).apply()
        return draft
    }

    internal fun stage(preferences:SharedPreferences,draft:Draft):SharedPreferences.Editor {
        require(draft.policy in policies)
        val encoded = draft.plan.json().toString()
        val edit = preferences.edit()
            .putString(PROFILE, draft.profile)
            .putString(POLICY, draft.policy)
            .putString(PLAN, encoded)
        if (draft.presetId == null) edit.remove(PRESET).remove(PRESET_CONTEXT)
        else edit.putString(PRESET, draft.presetId)
            .putString(PRESET_CONTEXT, binding(draft.profile, draft.policy, encoded))
        return edit
    }

    private fun binding(profile: String?, policy: String, encoded: String): String =
        MessageDigest.getInstance("SHA-256").digest(
            JSONArray().put(profile ?: JSONObject.NULL).put(policy).put(encoded).toString().toByteArray(Charsets.UTF_8)
        ).toLowerHex()
}
