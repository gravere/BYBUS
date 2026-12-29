package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusBattleSlots
import com.lody.virtual.client.automation.LimbusSmartInput
import org.json.JSONObject

/** Finish a slot-to-slot attack which the game interpreted as opening
 * its picker. Keep the original target until the final board is known. */
internal object FocusedPicker {
    private const val KEY="openPair"

    // For an optional attack swap preserve the game's selected target. One
    // live slot-to-slot gesture avoids clearing a linked card with a first tap.
    fun replacement(f:CruiseFrame,b:JSONObject,row:JSONObject,input:JSONObject,target:JSONObject):JSONObject? {
        if(!b.optBoolean("selectedAll") || !b.optBoolean("focused") || b.opt("guardDrawing")!=false ||
            row.optInt("targetAction")==0 || row.optInt("targetAction")!=target.optInt("action") ||
            row.optInt("picked")==0 || row.optInt("picked")==input.optInt("control"))return null
        val peers=LimbusBattleSlots.focusedPeers(b,row.optInt("action"))?:return null
        val pair=JSONObject(input.toString()).put("focusSwap",true).put("unit",row.optInt("unit"))
            .put("previousSkill",LimbusSmartInput.pickedOrdinarySkill(row)).put("peerLinks",peers)
            .put("slotEnd",target.optInt("control"))
        return pair.takeIf { LimbusSmartInput.canLink(f.raw,it) }
    }

    fun delivered(hand:JSONObject,input:JSONObject,pending:JSONObject,at:Long) {
        if(input.optBoolean("pairPicker")){
            val pair=hand.optJSONObject(KEY)?:return
            val sent=pending.optJSONObject("smartInput")
            if(sent==null || !sent.optBoolean("pairPicker") ||
                pending.optInt("pid")!=pair.optInt("pid") ||
                pending.optInt("battleController")!=pair.optInt("controller") ||
                pending.optInt("battleRound")!=pair.optInt("round") ||
                pending.optLong("displayEpoch",-1)!=pair.optLong("epoch") ||
                pending.optInt("control")!=pair.optInt("aimId") ||
                pair.optInt("source")!=input.optInt("sourceControl") ||
                listOf("action","unit","identity","skill","target").any {
                    sent.optInt(it)!=pair.optInt(it)||input.optInt(it)!=pair.optInt(it)
                }) {
                hand.remove(KEY)
                return
            }
            pair.put("targetDelivered",at).put("targetGeneration",pending.optLong("generation"))
            // All movement evidence for a correction must be sampled after UP.
            pair.remove("aimId")
            return
        }
        hand.remove(KEY)
        if(!hand.optBoolean("focused") || input.optString("stage")!="card" ||
            input.optInt("slotEnd")==0||input.optInt("slotEnd")!=pending.optInt("slotEnd")||
            input.optInt("target")==0||input.optInt("control")==0||input.optInt("skill")<=0||
            input.optInt("unit")==0||input.optInt("identity")<=0||input.optInt("action")==0||
            pending.optInt("battleController")==0||pending.optInt("battleRound")<=0||
            pending.optInt("pid")<=0||pending.optLong("generation")<=0||!pending.has("displayEpoch")||
            pending.optLong("createdAt")<=0||at<pending.getLong("createdAt"))return
        val proof=JSONObject().put("at",at).put("created",pending.getLong("createdAt"))
            .put("generation",pending.getLong("generation")).put("epoch",pending.getLong("displayEpoch"))
            .put("pid",pending.getInt("pid")).put("controller",pending.getInt("battleController"))
            .put("round",pending.getInt("battleRound")).put("source",input.getInt("control"))
            .put("previouslyLinked",input.optInt("picked")==input.optInt("control"))
        // The same gesture can start with an *empty* attack slot after a failed
        // retarget. The normal "previously linked" proof is impossible in that case.
        // Require the earlier vacant-slot observation and the exact delivered pair.
        // Acknowledging the gesture transfers ownership even if its proof is
        // incomplete. Never allow the old pending card to reissue a target.
        val first=if(input.optBoolean("vacantAttack"))hand.remove("vacantRead") as? JSONObject else null
        val sent=pending.optJSONObject("smartInput")
        if(input.optBoolean("focusSwap") && sent?.optBoolean("focusSwap")==true &&
            input.optInt("picked")!=0 && input.optInt("picked")!=input.optInt("control") &&
            input.optString("peerLinks").isNotEmpty() && sent.optString("peerLinks")==input.optString("peerLinks") &&
            listOf("unit","identity","action","skill","target","control","slotEnd","picked","previousSkill")
                .all { input.optInt(it)==sent.optInt(it) })
            proof.put("focusSwap",true).put("peerLinks",input.getString("peerLinks"))
        if(input.optBoolean("vacantAttack") && input.optBoolean("repairLink") && input.optInt("picked",-1)==0 &&
            first!=null && sent!=null && first.optLong("generation") in 1L until pending.getLong("generation") &&
            pending.optInt("control")==input.getInt("control") &&
            listOf("action","unit","identity","skill","control","slotEnd","target").all { key ->
                first.optInt(key)==input.getInt(key) && sent.optInt(key)==input.getInt(key)
            } && sent.optBoolean("vacantAttack") && sent.optBoolean("repairLink") &&
            sent.optInt("picked",-1)==0 && sent.optString("stage")=="card") {
            proof.put("reopenedVacancy",true)
        }
        for(k in listOf("unit","identity","action","skill","target"))proof.put(k,input.getInt(k))
        hand.put(KEY,proof)
    }

    /** Only a matching pre-DOWN refusal re-arms a missing target receipt. */
    fun rejected(hand:JSONObject,input:JSONObject,pending:JSONObject):Boolean {
        val pair=hand.optJSONObject(KEY)?:return false
        if(pair.optInt("attempts")!=1 || pair.has("targetDelivered") ||
            input.optInt("control")!=pending.optInt("control") ||
            input.optInt("sourceControl")!=pair.optInt("source") ||
            pending.optLong("generation")!=hand.optLong("generation") ||
            pending.optInt("pid")!=pair.optInt("pid") ||
            pending.optInt("battleController")!=pair.optInt("controller") ||
            pending.optInt("battleRound")!=pair.optInt("round") ||
            listOf("action","identity","unit","skill","target").any { input.optInt(it)!=pair.optInt(it) })return false
        pair.remove("aimId")
        pair.put("rebind",true)
        return true
    }

    fun next(s:JSONObject,hand:JSONObject,f:CruiseFrame,b:JSONObject,now:Long):CruiseDefense.Decision? {
        val pair=hand.optJSONObject(KEY)?:return null
        fun release():CruiseDefense.Decision?{hand.remove(KEY);return null}
        fun wait():CruiseDefense.Decision{
            s.put("label","核对技能与目标")
            return CruiseDefense.Decision(true)
        }
        if(b.optBoolean("selectedAll") || s.has("egoIntent") ||
            b.optInt("controllerId")!=pair.optInt("controller") || b.optInt("round")!=pair.optInt("round") ||
            f.pid!=pair.optInt("pid") || f.raw.optLong("displayEpoch",-1)!=pair.optLong("epoch")||
            (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0L)>=pair.optLong("created")||
            f.raw.optBoolean("touchActive")||f.raw.optBoolean("displayTransition"))return release()
        val sent=pair.optLong("targetDelivered",pair.optLong("at"))
        val elapsed=CruiseWaitClock.elapsed(s,sent,now)
        if(elapsed>3500)return release()
        if(s.has("pending"))return wait()
        if(!b.optBoolean("guardDrawing")) {
            // The first post-UP frame can still be the old, empty board. Wait
            // for the picker without sending another card or restarting the plan.
            pair.remove("aimId")
            pair.remove("pickerWitness")
            val opening=(pair.optBoolean("reopenedVacancy")||pair.optBoolean("focusSwap")) && !pair.has("targetDelivered")
            return if(elapsed < (if(opening)1500L else 300L))wait() else release()
        }
        fun lostTarget():CruiseDefense.Decision {
            pair.remove("aimId")
            pair.remove("pickerWitness")
            return wait()
        }
        val ctl=FocusedGuard.targets(f,b).singleOrNull{it.optInt("action")==pair.optInt("target")}?.optInt("control")
            ?:return lostTarget()
        val control=f.controls.singleOrNull{it.id==ctl&&it.role=="battle_defense_target"}?:return lostTarget()
        if(!LimbusSmartInput.openPair(f.raw,pair,ctl))return lostTarget()
        val issued=pair.optInt("attempts")
        if(issued>=2 || f.raw.optLong("capturedElapsed")<=sent ||
            f.generation<=pair.optLong("targetGeneration"))return wait()
        val follow=issued==1 && !pair.optBoolean("rebind")
        val witness=LimbusSmartInput.pickerWitness(f.raw,pair,ctl)
        // A delivered target can be ignored while Unity moves the reticle.
        // Never replay the skill. If the native line is absent, a second tap
        // needs the same proven vacancy, enemy control and every peer link.
        if(follow && witness!=pair.optString("pickerWitness"))pair.remove("pickerWitness")
        if(FocusedGuard.settling(pair,f,control)||elapsed<220)return wait()
        val viaVacancy=follow && !b.has("drawingFrom")
        if(follow && (!pair.has("targetDelivered") || elapsed<950 ||
            viaVacancy && !pair.has("pickerWitness")))return wait()
        if(issued==0 && witness!=null)pair.put("pickerWitness",witness)
        val actor=SmartPlanner.rows(b.optJSONArray("defenseSlots")).singleOrNull{
            it.optInt("action")==pair.optInt("action")}?:return wait()
        val input=JSONObject().put("pairPicker",true).put("stage","target")
            .put("control",ctl).put("sourceControl",pair.getInt("source")).put("picked",actor.optInt("picked"))
        for(k in listOf("unit","identity","action","skill","target"))input.put(k,pair.getInt(k))
        if(viaVacancy){
            input.put("witnessRetry",true)
            hand.put("pickerRetried",true)
        }
        pair.remove("rebind")
        pair.put("attempts",issued+1)
        hand.put("stage","target").put("generation",f.generation).put("since",now)
        s.put("smartInput",input).put("phaseSince",now).put("label","完成当前技能连线")
        return CruiseDefense.Decision(true,CruiseBattle.Action(control,SmartBattle.PURPOSE))
    }
}
