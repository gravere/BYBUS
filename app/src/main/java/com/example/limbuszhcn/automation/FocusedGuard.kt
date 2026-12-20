package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusSmartInput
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

    // The camera recentres as soon as a focused picker opens. Never aim
    // with the pre-open screen position on a live multi-target dashboard.
    fun tapTarget(f:CruiseFrame,b:JSONObject,targets:List<JSONObject>,target:JSONObject?):CruiseControl? {
        if(target==null || !b.optBoolean("focused") || targets.size<2 ||
            f.raw.optLong("capturedElapsed")<=0 || f.raw.optBoolean("displayTransition") ||
            f.raw.optBoolean("touchActive") || f.raw.optBoolean("truncated"))return null
        return f.controls.singleOrNull { it.id==target.optInt("control") && it.role=="battle_defense_target" }
    }

    // Don't relink another unit or steal a teammate's clash. A live incoming
    // attack on this action remains valid even when the defender is slower.
    fun target(rows:List<JSONObject>,original:Int,slot:JSONObject, reserved:(Int)->Boolean={false}):JSONObject? {
        fun find(action:Int)=rows.singleOrNull{it.optInt("action")==action}
        return find(original)?:SmartEncounter.incoming(slot).sortedByDescending{it.optInt("speed")}
            .firstNotNullOfOrNull{find(it.optInt("action"))}?:rows.singleOrNull()?.takeUnless{reserved(it.optInt("action"))}
    }

    fun missing(rows:List<JSONObject>):JSONObject? = rows.singleOrNull { row ->
        row.optBoolean("playable")&&row.optInt("action")!=0&&row.optInt("picked",-1)==0&&
            row.optInt("targetAction",-1)==0&&!row.optBoolean("selectedDefense")
    }?.takeIf{it.optBoolean("equipped")&&rows.all{other->other===it||!other.optBoolean("playable")||
        other.optBoolean("selectedDefense")||other.optInt("picked")!=0}}

    // Use the two live UI slots. A selected defense, a live picker or a
    // reused hand card must not be toggled. The guest verifies this again at DOWN.
    fun pair(f:CruiseFrame,row:JSONObject,enemy:JSONObject):JSONObject? {
        val picked=row.optInt("picked")
        val skill=if(picked==0)0 else SmartPlanner.rows(row.optJSONArray("hand"))
            .singleOrNull{it.optInt("id")==picked}?.optInt("skill") ?: return null
        val input=JSONObject().put("action",row.optInt("action")).put("identity",row.optInt("identity"))
            .put("control",row.optInt("defense")).put("picked",picked).put("stage","card")
            .put("guardPair",true).put("fromTarget",row.optInt("targetAction")).put("fromSkill",skill)
            .put("skill",0).put("target",enemy.optInt("action")).put("slotEnd",enemy.optInt("control"))
        return input.takeIf{LimbusSmartInput.canLink(f.raw,it)}
    }

    /** Restore a previously known pair, never infer a replacement from screen position.
     * Slots disconnected by a later guard may still have their original card selected. */
    fun relink(s: JSONObject, f: CruiseFrame, b: JSONObject, hand: JSONObject,
               slots: List<JSONObject>, targets: List<JSONObject>, now: Long): CruiseDefense.Decision? {
        if (s.has("pending") || !hand.optBoolean("focused") || b.opt("guardDrawing") != false ||
            !hand.has("since") || f.raw.optJSONObject("lastUserInput")?.optLong("at")
                ?.let { it >= hand.optLong("since") } == true) return null
        val prior = s.optJSONObject("smartInput")?.takeIf { it.optBoolean("repairLink") }
        if (prior != null) {
            val live = slots.singleOrNull { it.optInt("action") == prior.optInt("action") }
            val sameSelection=if (prior.optInt("skill")==0)
                live?.optBoolean("selectedDefense")==true && live.optInt("defense")==prior.optInt("control")
            else LimbusSmartInput.orderedSkill(live,prior)
            if (!sameSelection || live?.optInt("identity")!=prior.optInt("identity") ||
                live?.optInt("targetAction")!=prior.optInt("target")) {
                if (now - hand.optLong("since") < 1500) return CruiseDefense.Decision(true)
                return null
            }
            s.remove("smartInput")
        }
        if (targets.isEmpty() || f.generation <= hand.optLong("generation")) return null
        val attempts = hand.optJSONObject("pairAttempts") ?: JSONObject()
        val moves = SmartPlanner.rows(hand.optJSONArray("moves"))
        val links = SmartPlanner.rows(hand.optJSONArray("links"))
        for (row in slots) {
            if (!row.optBoolean("playable") || row.optBoolean("selectedDefense") || row.optInt("targetAction",-1)!=0) continue
            val action = row.optInt("action")
            val key = action.toString()
            if (attempts.optInt(key)>0) continue
            val picked = row.optInt("picked",-1)
            val guard = picked==0 && row.optBoolean("equipped")
            val origin = (if (guard) moves else links).singleOrNull {
                it.optInt("action")==action && it.optInt("identity")==row.optInt("identity") &&
                    it.optBoolean("guard")==guard
            } ?: continue
            val ordered=origin.optBoolean("ordered")
            if (ordered && (guard || !LimbusSmartInput.orderedSkill(row,origin))) continue
            val id = when {
                guard -> origin.optInt("guardControl")
                ordered -> picked
                else -> origin.optInt("control")
            }
            val preferred=when {
                guard -> SmartBattle.guardTarget(origin)
                ordered -> origin.optInt("preferred")
                else -> 0
            }
            val enemy = preferred.takeIf{it!=0}?:origin.optInt("original")
            val target = targets.singleOrNull { it.optInt("action")==enemy } ?: continue
            val control = f.controls.singleOrNull { it.id==id } ?: continue
            val input = JSONObject().put("stage","card").put("repairLink",true).put("action",action)
                .put("identity",row.optInt("identity")).put("control",id).put("picked",picked)
                .put("skill",if (guard) 0 else origin.optInt("skill")).put("target",enemy)
                .put("slotEnd",target.optInt("control"))
            if (!LimbusSmartInput.canLink(f.raw,input)) continue
            attempts.put(key,if (attempts.optInt(key)<0) 2 else 1)
            hand.put("pairAttempts",attempts).put("pairRepairs",hand.optInt("pairRepairs")+1)
                .put("generation",f.generation).put("since",now)
            hand.remove("logged");hand.remove("orderWait")
            s.put("smartInput",input).put("label","恢复原目标连线").put("phaseSince",now)
            return CruiseDefense.Decision(true,CruiseBattle.Action(control,SmartBattle.PURPOSE))
        }
        return null
    }

    // Replaying a sample while the planner polls is not a second observation.
    // Reacquire on a different control even if the game reused the action.
    fun settling(m:JSONObject,f:CruiseFrame,c:CruiseControl):Boolean {
        val captured=f.raw.optLong("capturedElapsed")
        if(f.generation<=m.optLong("aimGeneration") || captured<=m.optLong("aimCaptured"))return true
        val rebound=m.optInt("aimId")!=c.id
        m.put("aimGeneration",f.generation).put("aimCaptured",captured)
        return moving(m,f,c)||rebound
    }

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
