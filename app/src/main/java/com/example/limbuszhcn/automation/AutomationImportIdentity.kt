package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** Import identity ignores local slot bindings and display names, but retains every strategy setting. */
internal object AutomationImportIdentity {
    private val local = setOf(CruiseTeams.IMPORT_HELM, "remark_name", "profileId", "profileName", "team_number", "_importTitle",
        "_importTemplateCode", "_importFingerprint", "_requestedCode", CruiseTeamLabels.KEY)

    fun fingerprint(kind: AalcImportKind, value: JSONObject): String {
        fun canonical(value: Any?, key: String = "", depth: Int = 0): String {
            require(depth <= 40) { "配置层级过多" }
            return when (value) {
                is JSONObject -> (if(key=="_bybus_plan")CruisePlanSettings.parse(value).json() else value).let { obj -> obj.keys().asSequence().filter {
                    it !in local && !it.startsWith("_game") && !it.startsWith("_pending")
                }.sorted().joinToString(",", "{", "}") { JSONObject.quote(it) + ":" + canonical(obj.get(it), it, depth + 1) } }
                is JSONArray -> (0 until value.length()).joinToString(",", "[", "]") { canonical(value.get(it), depth = depth + 1) }
                is String -> JSONObject.quote(if (key == "team_code") {
                    (FormationCode.read(value) as? FormationRead.Known)?.formation?.let(FormationCode::write) ?: value
                } else value)
                null, JSONObject.NULL -> "null"
                is Number -> java.math.BigDecimal(value.toString()).stripTrailingZeros().toPlainString()
                else -> value.toString()
            }
        }
        val family = if (kind == AalcImportKind.TeamCode) AalcImportKind.Team else kind
        return MessageDigest.getInstance("SHA-256").digest((family.name + ":" + canonical(value)).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    fun matches(profile: AutomationProfile, digest: String): Boolean =
        fingerprint(profile.kind, profile.configuration) == digest

    fun duplicate(profiles: List<AutomationProfile>, value: AalcImportResult): AutomationProfile? {
        val digest=fingerprint(value.kind,value.data)
        profiles.firstOrNull { matches(it,digest) }?.let{return it}
        if(value.kind in setOf(AalcImportKind.ThemeWeights,AalcImportKind.Configuration))return null
        val incoming=runCatching{CruiseTeams.displayCode(CruiseTeams.resolve(
            AutomationProfile("incoming",value.title,value.kind,0,value.data,emptyList())))}.getOrNull()?:return null
        return profiles.firstOrNull { profile->profile.kind !in setOf(AalcImportKind.ThemeWeights,AalcImportKind.Configuration) && runCatching {
            CruiseTeamBinding.sameCode(incoming,CruiseTeams.displayCode(CruiseTeams.resolve(profile)))
        }.getOrDefault(false) }
    }
}
