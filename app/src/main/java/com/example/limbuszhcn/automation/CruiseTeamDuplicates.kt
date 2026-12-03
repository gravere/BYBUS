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
    fun request(state:JSONObject,profile:AutomationProfile,rows:List<JSONObject>) {
        state.put("teamDuplicate",JSONObject().put("profile",profile.id).put("name",profile.displayName)
            .put("request",java.util.UUID.randomUUID().toString())
            .put("matches",JSONArray(rows.map {row->JSONObject().put("id",row.getInt("id"))
                .put("name",row.optString("name")).put("code",row.getString("code"))})))
        state.put("status","paused").put("label","游戏已有相同编队，请选择沿用或新建")
    }
    fun choose(state:JSONObject,profile:String,slot:Int?) {
        require(state.optString("status")=="paused") {"任务状态已变化"}
        val question=requireNotNull(state.optJSONObject("teamDuplicate")){"编队确认已失效"}
        require(question.optString("profile")==profile){"编队确认已变化"}
        val tx=requireNotNull(state.optJSONObject("teamTransfer"))
        require(tx.optString("profile")==profile&&!tx.has("slot")){"编队已进入同步，请重新核对"}
        if(slot==null)tx.put("duplicateChoice","new") else {
            val a=question.getJSONArray("matches")
            val selected=(0 until a.length()).map{a.getJSONObject(it)}.single{it.optInt("id",-1)==slot}
            tx.put("duplicateChoice","reuse").put("reuseSlot",slot).put("reuseCode",selected.getString("code"))
        }
        state.remove("teamDuplicate");state.remove("duplicatePromptShown")
        state.remove("planNavigation");state.remove("planWait")
        state.put("status","waiting").put("label","等待返回游戏核对编队")
    }
}
