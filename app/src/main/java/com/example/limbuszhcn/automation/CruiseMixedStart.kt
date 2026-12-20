package com.example.limbuszhcn.automation

/** Both delivered and interrupted mixed Starts use the same game-state proof. */
internal object CruiseMixedStart {
    fun transition(frame:CruiseFrame,controller:Int,round:Int):String? {
        val b=frame.raw.optJSONObject("battle")?:return null
        if(!b.optBoolean("active")&&frame.controls.any {
            it.path.contains("[UIPanel]BattleResultUIPanel")||
                it.path.startsWith("Map Canvas/MirrorDungeonFloorUI_ScrollRect/")&&it.path.contains("MirrorDungeonNodeUI")
        })return "battle_ended"
        if(!b.optBoolean("active")||!b.optBoolean("supported")||!b.optBoolean("turnKnown")||
            controller==0||b.optInt("controllerId")!=controller||b.optInt("round",-1)!=round||
            (b.optInt("barRead") and 5)!=5||CruisePopups.present(frame))return null
        // A still-readable hand belongs to selection/relinking, not animation.
        if(b.optBoolean("defenseComplete")||b.optJSONArray("defenseSlots")?.length()!=0||
            b.optJSONObject("ego")?.optBoolean("open")==true)return null
        // Native emit reports visible controls even when disabled/unlocated;
        // CruiseFrame.controls filters those out, so it alone cannot prove hiding.
        val raw=frame.raw.optJSONArray("controls")?:return null
        val roles=setOf("battle_start","battle_winrate","battle_damage","battle_description","network_retry")
        if(frame.controls.any{it.role in roles||it.path.contains("popup",ignoreCase=true)})return null
        for(i in 0 until raw.length()) {
            val c=raw.optJSONObject(i)?:return null
            if(c.optString("role") in roles||c.optString("path").contains("popup",ignoreCase=true))return null
        }
        return "battle_animation"
    }
}
