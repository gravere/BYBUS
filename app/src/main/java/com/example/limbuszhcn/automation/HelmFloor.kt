package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Resolve a band only from this battle. Keep the original schedule across scene transitions. */
internal object HelmFloor {
    fun select(state:JSONObject,battle:JSONObject):Boolean {
        val opts=state.optJSONObject("battleOptions")?:return true
        val root=state.optJSONObject("helmBase")?:opts.optJSONObject("smart")?:return true
        if (!root.optBoolean("enabled") || !root.has("floors")) return true
        val stage=battle.optString("stageType")
        val number=if(stage=="MIRROR_DUNGEON") battle.optInt("guardFloorIndex",-1)+1 else 0
        if(stage.isBlank() || stage=="MIRROR_DUNGEON" && number !in 1..15) return false
        if(state.optInt("helmFloor",-1)==number)return true
        if(state.has("pending")||state.has("egoIntent")||state.has("smartInput")||state.has(CruiseBattleReceipt.KEY))return false
        val chosen=SmartPolicy.parse(root).onFloor(number).plain()
        SmartBattle.finished(state)
        state.put("helmBase",root).put("helmFloor",number)
        state.getJSONObject("battleOptions").put("smart",chosen.json())
        return true
    }

    fun deployment(s:JSONObject):CruiseBattleOptions {
        val opts=SmartBattle.explicit(s)
        val base=s.optJSONObject("helmBase")?.let(SmartPolicy::parse)?:opts.smart
        if(base.floors.isEmpty())return opts
        val n=s.optInt("mirrorFloor",-1)+1
        return opts.copy(smart=if(n in 1..15&&!s.optBoolean("mirrorProgressStale")) base.onFloor(n)
            else SmartPolicy())
    }
}
