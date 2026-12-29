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
        fun find(action:Int)=if(action==0||reserved(action))null else rows.singleOrNull{it.optInt("action")==action}
        return find(original)?:SmartEncounter.incoming(slot).sortedByDescending{it.optInt("speed")}
            .firstNotNullOfOrNull{find(it.optInt("action"))}?:rows.singleOrNull()?.let{find(it.optInt("action"))}
    }

    /** A focused hand can have more friendly slots than targets. A target
     * already shared by this slot in the complete pre-edit board is still its
     * own target. Never infer permission to borrow some other occupied slot. */
    fun sharedTarget(battle:JSONObject,slots:Collection<JSONObject>,owner:JSONObject):Int {
        val action=owner.optInt("targetAction")
        if(action==0 || !battle.optBoolean("focused") || !battle.optBoolean("selectedAll") ||
            battle.optBoolean("guardDrawing") || !battle.optBoolean("defenseComplete") ||
            slots.size!=battle.optInt("slotCount") || owner.optInt("unit")==0 ||
            owner.optInt("action")==0 || owner.optInt("identity")==0 || owner.optInt("picked")==0 ||
            owner.optBoolean("selectedDefense") || !owner.optBoolean("playable"))return 0
        if(SmartPlanner.rows(owner.optJSONArray("hand")).singleOrNull{
                it.optInt("id")==owner.optInt("picked") && it.optInt("skill")>0}==null)return 0
        val enemies=SmartPlanner.rows(battle.optJSONArray("defenseTargets"))
        if(enemies.count{it.optInt("action")==action}!=1)return 0
        return action.takeIf{slots.any{other->
            other.optInt("action")!=owner.optInt("action") && other.optInt("action")!=0 &&
                other.optInt("targetAction")==action && other.optInt("picked")!=0
        }}?:0
    }

    fun mayReuseTarget(step:JSONObject,slot:JSONObject):Boolean =
        step.optInt("sharedGuardTarget")!=0 && step.optInt("original")==step.optInt("sharedGuardTarget") &&
            step.optInt("unit")!=0 && slot.optInt("unit")==step.optInt("unit") &&
            slot.optInt("identity")==step.optInt("identity") && slot.optInt("action")==step.optInt("action")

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
    /** Never open another picker while an earlier attack is still empty. The
     * single-gap proof cannot be reconstructed once a second edit clears a card. */
    fun holdEdit(hand:JSONObject,move:JSONObject,live:JSONObject?,now:Long) {
        if(hand.optInt("at")+1 >= (hand.optJSONArray("moves")?.length()?:0) ||
            hand.optBoolean("partial") || move.optBoolean("guard") || move.optBoolean("ordered") ||
            move.optBoolean("repair") || move.optInt("skill")<=0 || move.optInt("unit")==0 ||
            live==null || live.optInt("unit")!=move.optInt("unit") ||
            live.optInt("identity")!=move.optInt("identity") || !live.optBoolean("playable") ||
            live.opt("equipped")!=false || live.optInt("picked",-1)!=0 || live.optInt("targetAction",-1)!=0)return
        hand.put("closingEdit",JSONObject().put("cursor",hand.getInt("at")).put("since",now)
            .put("cutoff",hand.optLong("since",now)))
    }

    fun finishEdit(s:JSONObject,f:CruiseFrame,b:JSONObject,hand:JSONObject,
                   slots:List<JSONObject>,targets:List<JSONObject>,now:Long):CruiseDefense.Decision? {
        val closing=hand.optJSONObject("closingEdit")?:return null
        fun waiting():CruiseDefense.Decision {
            val expired=CruiseWaitClock.elapsed(s,closing.getLong("since"),now)>6800
            if(expired)s.put("status","paused")
            s.put("label",if(expired)"上一格未连好，已保留其他选招" else "核对上一格连线")
            return CruiseDefense.Decision(true)
        }
        val index=closing.optInt("cursor",-1)
        val step=hand.optJSONArray("moves")?.optJSONObject(index)?:return waiting()
        val action=step.optInt("action")
        val row=slots.singleOrNull{it.optInt("action")==action && it.optInt("unit")==step.optInt("unit") &&
            it.optInt("identity")==step.optInt("identity")}?:return waiting()
        if(hand.optInt("at")!=index+1 || s.has("pending") ||
            f.generation<=hand.optLong("generation") || f.raw.optBoolean("touchActive") ||
            f.raw.optBoolean("truncated") || f.raw.optBoolean("displayTransition"))return waiting()
        val picked=row.optInt("picked")
        val target=row.optInt("targetAction")
        val original=step.optInt("original")
        val intended=if(step.optBoolean("cover"))original else
            step.optInt("tapAim",step.optInt("preferred")).takeIf{it!=0}?:original
        val manual=(f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0L)>=closing.getLong("cutoff")
        if(picked!=0 && target!=0 && b.optBoolean("selectedAll") && b.opt("guardDrawing")==false) {
            // A manual completion is not another automated input. Keep the user's
            // selection, and let the normal final check verify the rest of the board.
            val exact=target==intended && LimbusSmartInput.orderedSkill(row,step)
            if(!exact && !manual)return waiting()
            if(exact)hand.put("verified",hand.optInt("verified")+1)
                .put("skipped",(hand.optInt("skipped")-1).coerceAtLeast(0))
            for(key in listOf("closingEdit","stage","skip","retry","vacantSince","vacantRead","vacantTarget"))
                hand.remove(key)
            s.remove("smartInput")
            return null
        }
        if(b.optBoolean("selectedAll") || manual ||
            CruiseWaitClock.elapsed(s,closing.getLong("since"),now)>6800)return waiting()
        return relink(s,f,b,hand,slots,targets,now,action)?:waiting()
    }

    fun relink(s: JSONObject, f: CruiseFrame, b: JSONObject, hand: JSONObject,
               slots: List<JSONObject>, targets: List<JSONObject>, now: Long,
               onlyAction:Int=0): CruiseDefense.Decision? {
        if (s.has("pending") || !hand.optBoolean("focused") ||
            !hand.has("since") || f.raw.optJSONObject("lastUserInput")?.optLong("at")
                ?.let { it >= hand.optLong("since") } == true) return null
        val prior = s.optJSONObject("smartInput")?.takeIf { it.optBoolean("repairLink") }
        if(hand.optBoolean("vacantTarget"))return null
        if(prior?.optBoolean("vacantAttack")==true && b.opt("guardDrawing")==true) {
            // A drag may only have opened the picker. Wait for two settled
            // native target observations before finishing this exact pair.
            val age=CruiseWaitClock.elapsed(s,hand.getLong("since"),now)
            if(age>3300 || f.raw.optBoolean("touchActive") || f.raw.optBoolean("displayTransition") ||
                f.raw.optBoolean("truncated") || b.optBoolean("selectedAll") ||
                b.optInt("egoAnimation")!=0 || s.has("egoIntent"))return null
            val row=slots.singleOrNull{it.optInt("action")==prior.optInt("action")}?:return null
            if(!row.optBoolean("playable") || row.optBoolean("selectedDefense") ||
                row.optInt("targetAction",-1)!=0 || row.optInt("picked",-1) !in setOf(0,prior.optInt("control")) ||
                row.optInt("identity")!=prior.optInt("identity") || row.optInt("unit")!=prior.optInt("unit") ||
                SmartPlanner.rows(row.optJSONArray("hand")).singleOrNull{it.optInt("id")==prior.optInt("control")}
                    ?.optInt("skill")!=prior.optInt("skill"))return null
            val enemy=targets.singleOrNull{it.optInt("action")==prior.optInt("target")}?:return null
            val control=f.controls.singleOrNull{it.id==enemy.optInt("control")&&it.role=="battle_defense_target"}?:return null
            val evidence=hand.optJSONObject("vacantRead")?:return null
            if(f.generation<=hand.optLong("generation") || settling(evidence,f,control) || age<225)
                return CruiseDefense.Decision(true)
            val target=JSONObject().put("stage","target").put("vacantPicker",true)
                .put("unit",row.getInt("unit")).put("action",row.getInt("action")).put("identity",row.getInt("identity"))
                .put("picked",row.getInt("picked")).put("control",control.id).put("target",prior.getInt("target"))
                .put("sourceControl",prior.getInt("control")).put("skill",prior.getInt("skill"))
            hand.put("generation",f.generation).put("since",now).put("vacantTarget",true)
            s.put("smartInput",target).put("label","确认当前技能目标").put("phaseSince",now)
            return CruiseDefense.Decision(true,CruiseBattle.Action(control,SmartBattle.PURPOSE))
        }
        if(b.opt("guardDrawing")!=false)return null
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
            if(onlyAction!=0 && (onlyAction!=action || row.optBoolean("equipped")))continue
            val key = action.toString()
            if (attempts.optInt(key)>0) continue
            val picked = row.optInt("picked",-1)
            val guard = picked==0 && row.optBoolean("equipped")
            // The pre-edit chain deliberately excludes any planned attack.
            // If its target tap cleared the card, the move is the only owner
            // of both the intended skill and the target.
            val edited=if(guard)null else moves.singleOrNull{
                it.optInt("action")==action && it.optInt("identity")==row.optInt("identity") &&
                    it.optInt("unit")!=0 && it.optInt("unit")==row.optInt("unit") &&
                    !it.optBoolean("guard") && !it.optBoolean("ordered") && !it.optBoolean("repair") &&
                    it.optInt("skill")>0
            }
            val saved = (if (guard) moves else links).singleOrNull {
                it.optInt("action")==action && it.optInt("identity")==row.optInt("identity") &&
                    it.optBoolean("guard")==guard
            }
            // A cover edit added after planning can still have an older backup
            // in links. Only the specific edit owns this in-flight gap.
            val origin = (if(onlyAction!=0)edited else saved?:edited) ?: continue
            val vacancy=origin===edited&&picked==0
            if(vacancy&&(s.has("egoIntent") || b.optInt("egoAnimation")!=0 ||
                    b.optJSONObject("ego")?.optBoolean("open")==true || hand.has("stage") ||
                    !row.has("equipped") || row.optBoolean("equipped") || slots.any{other->
                        other!==row&&other.optBoolean("playable")&&
                            (other.optInt("picked")==0||other.optInt("targetAction")==0)
                    }))continue
            val ordered=origin.optBoolean("ordered")
            if (ordered && (guard || !LimbusSmartInput.orderedSkill(row,origin))) continue
            val id = when {
                guard -> origin.optInt("guardControl")
                ordered -> picked
                origin===edited -> {
                    val cards=SmartPlanner.rows(row.optJSONArray("hand")).filter{card->
                        card.optInt("skill")==origin.optInt("skill") && card.optInt("id")!=0 &&
                            !CruiseSmartClash.forbidden(card)}
                    val exact=if(picked!=0)picked else origin.optInt("control")
                    (cards.singleOrNull{it.optInt("id")==exact}?:cards.singleOrNull())?.optInt("id")?:continue
                }
                else -> origin.optInt("control")
            }
            val preferred=when {
                guard -> SmartBattle.guardTarget(origin)
                ordered -> origin.optInt("preferred")
                origin===edited && !origin.optBoolean("cover")->origin.optInt("tapAim",origin.optInt("preferred"))
                else -> 0
            }
            val enemy = preferred.takeIf{it!=0}?:origin.optInt("original")
            val target = targets.singleOrNull { it.optInt("action")==enemy } ?: continue
            val control = f.controls.singleOrNull { it.id==id } ?: continue
            val input = JSONObject().put("stage","card").put("repairLink",true).put("action",action)
                .put("identity",row.optInt("identity")).put("control",id).put("picked",picked)
                .put("skill",if (guard) 0 else origin.optInt("skill")).put("target",enemy)
                .put("slotEnd",target.optInt("control"))
            if(vacancy) {
                input.put("vacantAttack",true).put("unit",row.optInt("unit"))
                if(!LimbusSmartInput.canLink(f.raw,input))continue
                if(!hand.has("vacantSince"))hand.put("vacantSince",now)
                if(CruiseWaitClock.elapsed(s,hand.optLong("vacantSince"),now)>3000)continue
                val observed=hand.optJSONObject("vacantRead")
                if(observed==null||listOf("unit","target","action","control","skill").any{observed.optInt(it)!=input.optInt(it)}) {
                    hand.put("vacantRead",JSONObject(input.toString()).put("generation",f.generation))
                    return CruiseDefense.Decision(true)
                }
                if(f.generation<=observed.optLong("generation"))return CruiseDefense.Decision(true)
            }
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
