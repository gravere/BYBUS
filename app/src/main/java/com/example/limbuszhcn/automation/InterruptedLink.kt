package com.example.limbuszhcn.automation

import org.json.JSONObject

/** A cancelled MOVE may have opened a picker, selected the card, or done
 * nothing. It never justifies another P or a second portrait toggle. */
internal object InterruptedLink {
    private const val KEY="interruptedPair"
    fun record(s:JSONObject,p:JSONObject,r:JSONObject):Boolean {
        if(p.optString("purpose")!=SmartBattle.PURPOSE||p.optInt("slotEnd")==0||
            p.optString("id").isBlank()||r.optString("id")!=p.optString("id")||
            r.opt("attempted")!=true||r.opt("delivered")!=false||r.optString("reason")!="skill_slot_changed"||
            p.optLong("createdAt")<=0||r.optLong("at")<p.optLong("createdAt")||p.optLong("generation")<=0||
            p.optInt("pid")<=0||p.optInt("battleController")==0||p.optInt("battleRound")<=0||!p.has("displayEpoch"))return false
        val hand=s.optJSONObject("smartHand")?:return false
        val input=s.optJSONObject("smartInput")?:return false
        if(hand.optString("scope")!="${p.optInt("pid")}/${p.optInt("battleController")}/${p.optInt("battleRound")}"||
            input.optInt("control")==0||p.optInt("control")!=input.optInt("control")||
            input.optInt("action")==0||input.optInt("target")==0||input.optInt("identity")<=0||
            input.optInt("slotEnd")!=p.optInt("slotEnd")||input.optString("stage")!="card"||s.has("egoIntent"))return false
        val asked=p.optJSONObject("smartInput")?:return false
        for(k in listOf("control","action","identity","skill","target","slotEnd"))
            if(input.optInt(k)!=asked.optInt(k))return false
        hand.put(KEY,JSONObject().put("action",input.getInt("action")).put("identity",input.getInt("identity"))
            .put("created",p.getLong("createdAt")).put("at",r.getLong("at")).put("generation",p.getLong("generation"))
            .put("epoch",p.getLong("displayEpoch")))
        return true
    }

    fun waiting(s:JSONObject,hand:JSONObject,f:CruiseFrame,b:JSONObject,now:Long):Boolean {
        val prior=hand.optJSONObject(KEY)?:return false
        val at=prior.getLong("at")
        if(hand.optString("scope")!="${f.pid}/${b.optInt("controllerId")}/${b.optInt("round")}"||
            f.raw.optLong("displayEpoch",-1)!=prior.optLong("epoch")||
            (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0)>=prior.optLong("created")||
            CruiseWaitClock.elapsed(s,at,now)>5500L){
            hand.remove(KEY)
            CruiseTakeover.request(s,"正在重新核对当前回合")
            return true
        }
        s.put("label","已停止拖动，核对技能槽")
        val captured=f.raw.optLong("capturedElapsed",f.elapsed)
        val rows=SmartPlanner.rows(b.optJSONArray("defenseSlots"))
        val row=rows.singleOrNull{it.optInt("action")==prior.optInt("action")&&it.optInt("identity")==prior.optInt("identity")}
        if(row==null||row.optInt("unit")==0||!row.has("picked")||!row.has("targetAction")||rows.size!=b.optInt("slotCount")||
            !b.optBoolean("active")||!b.optBoolean("turnKnown")||!b.optBoolean("focused")||!b.optBoolean("defenseComplete")||
            f.generation<=prior.optLong("generation")||captured<=at||now-captured !in 0..2000||
            f.raw.optBoolean("truncated")||f.raw.optBoolean("displayTransition")||f.raw.optBoolean("touchActive")){
            prior.remove("proof");return true
        }
        val proof=listOf(row.getInt("unit"),row.optInt("picked"),row.optInt("targetAction"),
            row.optBoolean("equipped"),row.optBoolean("selectedDefense"),b.optBoolean("selectedAll")).joinToString("/")
        if(prior.optString("proof")!=proof){
            prior.put("proof",proof).put("time",captured).put("frame",f.generation)
            return true
        }
        if(f.generation<=prior.optLong("frame")||captured<=prior.optLong("time"))return true
        hand.remove(KEY)
        val move=hand.optJSONArray("moves")?.optJSONObject(hand.optInt("at"))
        // A still-detached ordered card can take the normal, bounded
        // card-then-target path. Already attached orders just get verified.
        if(move!=null&&move.optInt("action")==row.optInt("action")&&move.optBoolean("ordered")&&
            !row.optBoolean("selectedDefense")&&row.optInt("targetAction")==0&&
            !b.optBoolean("selectedAll")&&!row.optBoolean("equipped")&&row.optBoolean("playable")&&
            !move.optBoolean("interruptionChecked")) {
            move.put("interruptionChecked",true)
            if(row.optInt("picked")==0){
                hand.remove("stage");hand.remove("retry");s.remove("smartInput")
                move.put("splitOnly",true)
            }
        }
        hand.put("since",now).put("generation",f.generation)
        return true
    }
}
