package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** Login exposes the formation slots before their codes have finished loading. */
internal object CruiseTeamSync {
    fun update(state:JSONObject,rows:JSONArray?,pid:Int,now:Long,save:(JSONArray)->Int):Boolean {
        if(!state.has("syncWaitSince"))state.put("syncWaitSince",now)
        var reason="等待游戏编队加载"
        if(rows!=null&&rows.length()>0) {
            try {
                val count=save(rows)
                state.put("status","done").put("label","已同步 $count 支游戏编队").put("completionPid",pid)
                state.remove("syncWaitSince")
                return true
            } catch(e:IllegalArgumentException) {reason=e.message?:reason}
        }
        if(CruiseWaitClock.elapsed(state,state.optLong("syncWaitSince"),now)>=60_000)
            state.put("status","paused").put("label",reason)
        else state.put("label","等待游戏编队加载")
        return false
    }
}
