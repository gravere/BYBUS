package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusSmartInput
import org.json.JSONArray
import org.json.JSONObject

/** Capture the few duels our own edits could break. No coordinates or Unity
 * references survive the frame. A new plan is never built from a broken hand. */
internal object FocusedCover {
    private const val KEY="assistWindow"
    private fun rows(o:JSONObject,key:String)=SmartPlanner.rows(o.optJSONArray(key))
    private fun ready(f:CruiseFrame,b:JSONObject)=b.optBoolean("selectedAll")&&b.optBoolean("tacticsDetail")&&
        b.optBoolean("focused")&&b.optBoolean("defenseComplete")&&!f.raw.optBoolean("touchActive")&&
        !f.raw.optBoolean("displayTransition")&&!f.raw.optBoolean("truncated")&&f.raw.optLong("displayEpoch",-1)>=0

    fun seed(hand:JSONObject,f:CruiseFrame,b:JSONObject,eligible:List<JSONObject>,threshold:Int,now:Long) {
        if(eligible.isEmpty()||!ready(f,b))return
        val moves=rows(hand,"moves")
        if(moves.isEmpty())return
        val slots=rows(b,"defenseSlots")
        val locked=moves.mapTo(mutableSetOf()){it.optInt("action")}
        rows(hand,"links").filter{it.optBoolean("ordered")}.mapTo(locked){it.optInt("action")}
        val incoming=slots.flatMap(SmartEncounter::incoming).mapTo(mutableSetOf()){it.optInt("action")}
        // A free attack cannot already be responsible for a teammate's duel.
        val free=JSONArray()
        for(row in eligible) {
            val id=row.optInt("action")
            val target=row.optInt("targetAction")
            if(id in locked||row.optInt("incoming",-1)!=0||target==0||target in incoming||row.optInt("unit")==0)continue
            val card=rows(row,"hand").singleOrNull{it.optInt("id")==row.optInt("picked")}?:continue
            free.put(JSONObject().put("action",id).put("unit",row.optInt("unit")).put("identity",row.optInt("identity"))
                .put("control",row.optInt("picked")).put("skill",card.optInt("skill")).put("original",target))
        }
        if(free.length()==0)return
        val duels=JSONArray()
        for(owner in slots) for(t in SmartEncounter.incoming(owner)) {
            val id=t.optInt("action")
            if(id==0||t.opt("clashing")!=true||t.optInt("actor")==0||t.optInt("skill")<=0||
                owner.optInt("unit")==0||SmartEncounter.area(t)||t.optBoolean("random"))continue
            val edited=slots.singleOrNull{it.optInt("targetAction")==id}?:continue
            val step=moves.singleOrNull{it.optInt("action")==edited.optInt("action")}?:continue
            if(step.optBoolean("cover")||edited.optBoolean("selectedDefense")||edited.optInt("unit")==0||
                step.optBoolean("guard")&&step.optInt("preferred")!=0)continue
            duels.put(JSONObject().put("owner",owner.optInt("action")).put("unit",owner.optInt("unit"))
                .put("identity",owner.optInt("identity")).put("target",id).put("actor",t.optInt("actor"))
                .put("skill",t.optInt("skill")).put("changed",edited.optInt("action"))
                .put("changedUnit",edited.optInt("unit")).put("changedIdentity",edited.optInt("identity"))
                .put("round",b.optInt("round")).put("controller",b.optInt("controllerId"))
                .put("epoch",f.raw.optLong("displayEpoch")).put("since",now))
        }
        if(duels.length()>0)hand.put(KEY,JSONObject().put("duels",duels).put("free",free)
            .put("threshold",threshold).put("generation",f.generation))
    }

    /** Called after guard and explicit-skill receipts, at most once per plan.
     * An optional improvement must never start another P or a retry loop. */
    fun append(s:JSONObject,hand:JSONObject,f:CruiseFrame,b:JSONObject,slots:List<JSONObject>,targets:List<JSONObject>):Boolean {
        val window=hand.remove(KEY) as? JSONObject?:return false
        if(!ready(f,b)||hand.optBoolean("partial")||hand.optBoolean("slotRebased")||hand.optInt("skipped")!=0||
            hand.has("stage")||s.has("pending")||s.has("egoIntent")||s.has("smartInput")||
            f.generation<=maxOf(window.optLong("generation"),hand.optLong("generation")))return false
        val touch=f.raw.optJSONObject("lastUserInput")?.optLong("at")?:-1
        val duels=rows(window,"duels").filter{proof->
            proof.optLong("epoch")==f.raw.optLong("displayEpoch")&&touch<proof.optLong("since")&&
                LimbusSmartInput.uncovered(b,proof)
        }.associateBy{it.optInt("target")}
        if(duels.isEmpty())return false
        val held=SmartBattle.reserved(s,f,b)
        val incoming=slots.flatMap(SmartEncounter::incoming).mapTo(mutableSetOf()){it.optInt("action")}
        val free=rows(window,"free").associateBy{it.optInt("action")}
        val helpers=slots.filter { row->
            val id=row.optInt("action")
            val saved=free[id]?:return@filter false
            id !in held&&row.optInt("unit")==saved.optInt("unit")&&row.optInt("identity")==saved.optInt("identity")&&
                row.optInt("targetAction")==saved.optInt("original")&&row.optInt("targetAction") !in incoming&&
                row.optInt("picked")==saved.optInt("control")&&
                rows(row,"hand").singleOrNull{it.optInt("id")==saved.optInt("control")}?.optInt("skill")==saved.optInt("skill")
        }
        val choices=CruiseSmartClash.decide {
            SmartEncounter.cover(slots,targets,helpers,window.getInt("threshold"),duels.keys)
        }
        if(choices.isEmpty())return false
        val moves=hand.getJSONArray("moves")
        for((id,choice) in choices) {
            val planned=free.getValue(id)
            moves.put(planned.put("preferred",choice.target).put("cover",true).put("source","补位接招")
                .put("assist",duels.getValue(choice.target)))
        }
        hand.put("assists",choices.size).remove("logged")
        return true
    }
}
