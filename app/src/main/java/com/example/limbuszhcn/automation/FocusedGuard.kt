package com.example.limbuszhcn.automation

import org.json.JSONObject
import kotlin.math.abs

/** A defensive portrait, a defensive card and a target are three distinct states.
 * The current enemy slot, not its position in an earlier screenshot, owns a link. */
internal object FocusedGuard {
    // Some frames contain the model before its portrait/skill becomes tappable.
    // Never accept a role from a different recycled control sharing the same id.
    fun control(f:CruiseFrame,row:JSONObject):CruiseControl? {
        val equipped=row.optBoolean("equipped")
        val id=row.optInt(if(equipped)"defense" else "portrait")
        if(id==0)return null
        val role=if(equipped)"battle_defense_skill" else "battle_defense_portrait"
        return f.controls.singleOrNull{it.id==id&&it.role==role}
    }

    fun targets(f:CruiseFrame,b:JSONObject):List<JSONObject> {
        val rows=SmartPlanner.rows(b.optJSONArray("defenseTargets"))
        return rows.filter { t ->
            val action=t.optInt("action")
            val id=t.optInt("control")
            action!=0&&id!=0&&rows.count{it.optInt("action")==action}==1&&
                rows.count{it.optInt("control")==id}==1&&
                f.controls.count{it.id==id&&it.role=="battle_defense_target"}==1
        }
    }

    // Don't relink another unit or steal a teammate's clash. A live incoming
    // attack on this action remains valid even when the defender is slower.
    fun target(rows:List<JSONObject>,original:Int,slot:JSONObject):JSONObject? {
        fun find(action:Int)=rows.singleOrNull{it.optInt("action")==action}
        return find(original)?:SmartEncounter.incoming(slot).sortedByDescending{it.optInt("speed")}
            .firstNotNullOfOrNull{find(it.optInt("action"))}?:rows.singleOrNull()
    }

    fun missing(rows:List<JSONObject>):JSONObject? = rows.singleOrNull { row ->
        row.optBoolean("playable")&&row.optInt("action")!=0&&row.optInt("picked",-1)==0&&
            row.optInt("targetAction",-1)==0&&!row.optBoolean("selectedDefense")
    }?.takeIf{it.optBoolean("equipped")&&rows.all{other->other===it||!other.optBoolean("playable")||
        other.optBoolean("selectedDefense")||other.optInt("picked")!=0}}

    // The camera can pan after opening a card. A moving enemy icon is still
    // raycastable at its *old* location while the input crosses processes.
    fun moving(m:JSONObject,f:CruiseFrame,control:CruiseControl):Boolean {
        val moved=m.optInt("aimId")==control.id &&
            (abs(m.optDouble("aimX")-control.x)>f.width*.005||
             abs(m.optDouble("aimY")-control.y)>f.height*.005)
        m.put("aimId",control.id).put("aimX",control.x).put("aimY",control.y)
        return moved
    }
}
