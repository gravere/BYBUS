package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Binding is metadata, not permission to replace the task's frozen executable formation. */
internal object CruiseTeamSession {
    fun bound(state: JSONObject, profile: AutomationProfile) {
        if (state.optString("profileId") != profile.id) return
        val frozen = state.optJSONObject("teamSnapshot") ?: CruiseTeams.resolve(profile).also {
            state.put("teamSnapshot", it)
            state.remove("executionSession")
        }
        for (key in listOf("_gameFormationId", "_gameCode", "_gameNameParts", "_gameName"))
            if (profile.configuration.has(key)) frozen.put(key, profile.configuration.get(key))
        if (!profile.configuration.optBoolean("_gameCreatePending")) {
            frozen.remove("_gameCreatePending"); frozen.remove("_gameTargetId"); frozen.remove("_gameTargetBeforeCode")
        }
    }
}
