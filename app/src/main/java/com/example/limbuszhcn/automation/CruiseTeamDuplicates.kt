package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** Ask before binding to an existing game slot. Compare the requested code, never a fallback roster. */
internal object CruiseTeamDuplicates {
    fun matches(profile:AutomationProfile, rows:List<JSONObject>):List<JSONObject> {
        val wanted=CruiseTeams.displayCode(CruiseTeams.resolve(profile))
        return rows.filter { it.optInt("id",-1) in 0..39 &&
            CruiseTeamBinding.sameCode(wanted,it.optString("code")) }.sortedBy{it.getInt("id")}
    }
    // Daily missions can persist only the leading six deployed members.
    // Never treat a bench rotation or a different E.G.O loadout as equivalent.
    internal fun deploymentMatches(team:JSONObject,rows:List<JSONObject>):List<JSONObject> {
        val original=CruiseTeamChanges.known(CruiseTeamChanges.savedCode(team))?:return emptyList()
        return rows.filter { row->
            val code=row.optString("code")
            val live=CruiseTeamChanges.known(code)?:return@filter false
            row.optInt("id",-1) in 0..39 && live.members.size==original.members.size &&
                live.members.zip(original.members).all{(a,b)->a.copy(order=b.order)==b} &&
                CruiseTeamChanges.deploymentOnly(team,code)
        }.sortedBy{it.getInt("id")}
    }
    const val RELEASE="release"
    const val NAME="name"
    const val TAKEN="taken"
    const val FULL="full"
    const val SUBSTITUTE="substitute"
    fun nameClashes(profile:AutomationProfile, rows:List<JSONObject>):List<JSONObject> {
        if(!profile.configuration.optBoolean("_gameCreatedHere"))return emptyList()
        val target=FormationNameCatalog.parts(profile.configuration.optJSONArray("_pendingGameNameParts"))
        val local=profile.remark.trim()
        if(target.isEmpty() && local.isEmpty())return emptyList()
        return rows.filter { row ->
            row.optInt("id",-1) in 0..39 && row.optString("code").isNotBlank() &&
                ((target.isNotEmpty() && row.optJSONArray("nameParts")?.let{FormationNameCatalog.parts(it)==target}==true) ||
                 (local.isNotEmpty() && row.optString("name").trim().equals(local,ignoreCase=true)))
        }
    }
    fun request(state:JSONObject,profile:AutomationProfile,rows:List<JSONObject>,full:Boolean=false,deployment:Boolean=false,
                conflict:String?=null) {
        state.put("teamDuplicate",JSONObject().put("profile",profile.id).put("name",profile.displayName)
            .put("full",full).put("deployment",deployment).put("conflict",conflict)
            .put("request",java.util.UUID.randomUUID().toString())
            .put("matches",JSONArray(rows.map {row->JSONObject().put("id",row.getInt("id"))
                .put("name",row.optString("name")).put("code",row.getString("code"))})))
        state.remove("duplicatePromptShown")
        state.put("status","paused").put("label",when(conflict){
            NAME->"游戏里有同名队伍，未改动原编队"
            TAKEN->"预留位置有变化，未覆盖原编队，请选择其他空位"
            FULL->"游戏中没有可用空位，队伍已保存在本机"
            RELEASE->"游戏空栏仍有本机关联，请核对"
            SUBSTITUTE->"请确认导入时的替代阵容"
            else->if(full)"游戏编队已满，请确认是否沿用已有编队" else "游戏已有相同编队，请选择沿用或新建"
        })
    }
    fun choose(state:JSONObject,profile:String,slot:Int?) {
        require(state.optString("status")=="paused") {"任务状态已变化"}
        val question=requireNotNull(state.optJSONObject("teamDuplicate")){"编队确认已失效"}
        require(question.optString("profile")==profile){"编队确认已变化"}
        val tx=requireNotNull(state.optJSONObject("teamTransfer"))
        val conflict=question.optString("conflict")
        require(tx.optString("profile")==profile && (!tx.has("slot") || conflict==TAKEN || conflict==SUBSTITUTE)){"编队已进入同步，请重新核对"}
        if(conflict.isNotBlank()) {
            require(slot==null && conflict in setOf(NAME,TAKEN,FULL,SUBSTITUTE,RELEASE)){"不能覆盖冲突的游戏编队"}
            if(conflict==RELEASE) {
                val claim=question.getJSONObject(CruiseSlotClaims.CONSENT)
                require(claim.getInt("slot") in 0..39 && claim.getString("proof").isNotBlank())
                tx.put(CruiseSlotClaims.CONSENT,claim)
            }
            if(conflict==SUBSTITUTE) {
                val team=requireNotNull(tx.optJSONObject("teamSnapshot")){"请重新核对阵容"}
                require(tx.optInt("slot",-1)==question.optInt("slot",-2) &&
                    team.optInt("_gameFormationId",-1)==tx.optInt("slot",-2) &&
                    tx.has("fallbackSession") && CruiseTeamSubstitution.changes(team)!=null){"替代阵容已变化"}
                tx.put("fallbackApproved",team.getString("team_code"))
            }
            if(conflict==TAKEN) {
                val unavailable=tx.getInt("slot")
                tx.keys().asSequence().toList().filterNot{it=="profile"||it=="at"}.forEach(tx::remove)
                tx.put("findAnother",unavailable)
                listOf("transferTeamSnapshot","teamTransferCheck","teamApplyWait","appliedTeamCode",
                    "verifiedGameSlot","teamCodeInput","teamReveal").forEach(state::remove)
            }
            if(conflict==NAME)tx.put("confirmedNameCollision",true)
        } else require(slot!=null||!question.optBoolean("full"))
        if(slot==null) {
            if(conflict.isBlank())tx.put("duplicateChoice","new")
        } else {
            val a=question.getJSONArray("matches")
            val selected=(0 until a.length()).map{a.getJSONObject(it)}.single{it.optInt("id",-1)==slot}
            tx.put("duplicateChoice","reuse").put("reuseSlot",slot).put("reuseCode",selected.getString("code"))
        }
        state.remove("teamDuplicate");state.remove("duplicatePromptShown")
        state.remove("planNavigation");state.remove("planWait")
        state.put("status","waiting").put("label","等待返回游戏核对编队")
    }
}
