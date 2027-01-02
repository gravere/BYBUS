package com.example.limbuszhcn.automation

import org.json.JSONObject
import java.security.MessageDigest

/** Only the chooser may transfer a local claim. Never take a live game formation. */
internal object CruiseSlotClaims {
    const val CONSENT="releaseClaim"

    fun owners(profiles:List<AutomationProfile>,slot:Int)=profiles.filter {
        it.configuration.optInt("_gameFormationId",-1)==slot ||
            it.configuration.optInt("_gameTargetId",-1)==slot
    }

    // Consent covers the displayed drafts and their exact revision, not a transferable slot number.
    fun proof(profiles:List<AutomationProfile>,row:JSONObject):String? {
        val slot=row.optInt("id",-1)
        if(!CruiseTeamBinding.writableDefault(row) || !CruiseTeamBinding.unused(row))return null
        val held=owners(profiles,slot)
        if(held.isEmpty() || held.any { p->
            val c=p.configuration
            c.has(CruiseTeamChanges.RESTORE) || c.has(CruiseTeamChanges.SAVED) ||
                c.has("_gameFormationId") && (c.has("_pendingGameNameParts") || c.has("_gameTargetId")) ||
                c.has("_gameTargetId") && (!c.optBoolean("_gameCreatePending") ||
                    !CruiseTeamBinding.sameCode(c.optString("_gameTargetBeforeCode"),row.optString("code"))) ||
                runCatching { CruiseTeamChanges.known(CruiseTeams.gameCode(p)) }.getOrNull()==null
        })return null
        val digest=MessageDigest.getInstance("SHA-256")
        held.sortedBy{it.id}.forEach {
            digest.update(it.id.toByteArray())
            digest.update(it.configuration.toString().toByteArray())
        }
        return digest.digest().joinToString(""){(it.toInt() and 255).toString(16).padStart(2,'0')}
    }

    fun keepLocal(p:AutomationProfile):AutomationProfile {
        val copy=JSONObject(p.configuration.toString())
        if(copy.has("_gameFormationId")) {
            val source=CruiseTeams.source(copy,p.kind)
            source.put("team_code",CruiseTeams.gameCode(p)).put("use_team_code",true)
            copy.optJSONArray("_gameNameParts")?.takeIf{it.length()>0}?.let {
                copy.put("_bybus_name_parts",it).put("_pendingGameNameParts",it)
            }
            listOf("_gameFormationId","_gameCode","_gameName","_gameNameParts","_gameSyncedAt",
                FormationNames.UNAVAILABLE).forEach(copy::remove)
            copy.put("_gameCreatePending",true)
        }
        copy.remove("_gameTargetId")
        copy.remove("_gameTargetBeforeCode")
        copy.put(CruiseLibraryBackup.HINT,-1)
        return p.copy(configuration=copy)
    }
}
