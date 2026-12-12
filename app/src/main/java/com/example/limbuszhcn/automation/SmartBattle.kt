package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** Reconcile each replace with the next rendered hand, not with the touch receipt.
 * One command at a time. Repeated input can toggle a selected card off. */
internal object SmartBattle {
    const val PURPOSE="battle_smart"
    private const val KEY="smartHand"

    private fun rows(o:JSONObject,key:String)=SmartPlanner.rows(o.optJSONArray(key))
    private fun scope(f:CruiseFrame,b:JSONObject)=listOf(f.pid,b.optInt("controllerId"),b.optInt("round")).joinToString("/")
    // Serialize live changes behind in-flight controls. Never replace an E.G.O
    // intent or replay commands from an already submitted turn.
    fun applyChange(s:JSONObject) {
        val change=s.optJSONObject("smartNext")?:return
        if(s.has("pending")||s.has("egoIntent")||s.has(CruiseBattleReceipt.KEY)||s.has("smartInput"))return
        finished(s)
        s.put("battleOptions",explicit(s).copy(smart=SmartPolicy.parse(change)).json())
        s.remove("smartNext")
    }
    fun finished(s:JSONObject) {
        clear(s)
        if(s.has("smartGenerated")) {
            s.put("battleOptions",explicit(s).json())
            s.remove("smartGenerated")
        }
    }
    fun enabled(s:JSONObject)=s.optJSONObject("battleOptions")?.optJSONObject("smart")?.optBoolean("enabled")==true
    fun clear(s:JSONObject) {
        s.remove(KEY);s.remove("smartInput")
    }
    fun rejected(s:JSONObject,p:JSONObject,r:JSONObject):Boolean {
        if(p.optString("purpose")!=PURPOSE||p.optString("id")!=r.optString("id")||r.optBoolean("delivered")||
            !r.has("attempted")||r.optBoolean("attempted"))return false
        s.optJSONObject(KEY)?.put("skip",true)
        return true
    }

    private fun queue(s:JSONObject,f:CruiseFrame,b:JSONObject,p:SmartPolicy):JSONObject {
        val moves=SmartPlanner.plan(b,p)
        val slots=rows(b,"defenseSlots").associateBy{it.optInt("action")}
        val plan=JSONArray()
        for(m in moves) {
            val row=slots[m.action]?:continue
            plan.put(JSONObject().put("action",m.action).put("identity",m.identity).put("skill",m.skill)
                .put("control",m.control).put("guard",m.guard).put("source",m.source)
                .put("preferred",m.target).put("original",row.optInt("targetAction")))
        }
        return JSONObject().put("scope",scope(f,b)).put("moves",plan).put("at",0)
            .also{s.put(KEY,it)}
    }

    // Rules inferred from the actual field are limited to a deliberately selected
    // Rabbit strategy. They never enable friendly fire, overclock or bypass sanity.
    fun prepareEgos(s:JSONObject,b:JSONObject,opts:CruiseBattleOptions):Boolean {
        if(!opts.smart.enabled||opts.smart.style!=SmartStyle.Rabbit||s.has("egoIntent"))return false
        val ids=rows(b,"defenseSlots").map{it.optInt("identity")}.toSet()
        if(10212 !in ids)return false
        val extras=mutableListOf<CruiseEgoRule>()
        for(id in ids.sorted()) {
            if(opts.egoRules.any{it.identity==id})continue
            val ego=when {
                id==10212->20211
                id/100==105->20510
                id/100==101->20107
                else->continue
            }
            extras+=CruiseEgoRule(id,ego,toTurn=if(id==10212)2 else 1,maxUses=if(id==10212)2 else 1,
                shortage=CruiseEgoShortage.Retry)
        }
        val add=extras.take(24-opts.egoRules.size)
        if(add.isEmpty())return false
        s.put("battleOptions",opts.copy(egoRules=opts.egoRules+add).json()).put("smartGenerated",s.optInt("smartGenerated")+add.size)
        return true
    }
    fun explicit(s:JSONObject):CruiseBattleOptions {
        val opts=CruiseBattleOptions.parse(s.optJSONObject("battleOptions"))
        return opts.copy(egoRules=opts.egoRules.dropLast(s.optInt("smartGenerated").coerceIn(0,opts.egoRules.size)))
    }

    fun next(s:JSONObject,f:CruiseFrame,now:Long):CruiseDefense.Decision {
        val pass=CruiseDefense.Decision(false)
        val opts=s.optJSONObject("battleOptions")
        if(opts?.optJSONObject("smart")?.optBoolean("enabled")!=true)return pass
        val b=f.raw.optJSONObject("battle")?:return pass
        if(!b.optBoolean("active")||!b.optBoolean("turnKnown")||b.optInt("controllerId")==0||
            b.optJSONObject("ego")?.optBoolean("open")==true||s.has("egoIntent"))return pass
        fun wait(message:String):CruiseDefense.Decision {
            s.put("label",message)
            return CruiseDefense.Decision(true)
        }
        var hand=s.optJSONObject(KEY)?.takeIf{it.optString("scope")==scope(f,b)}
        if(hand==null) {
            if(!b.optBoolean("selectedAll"))return pass
            if(!b.optBoolean("tactics")&&now-s.optLong("phaseSince")<1500)return wait("读取本回合手牌")
            val options=CruiseBattleOptions.parse(opts)
            if(prepareEgos(s,b,options))return wait("核对空洞与凶弹")
            hand=queue(s,f,b,options.smart)
        }
        val moves=hand.getJSONArray("moves")
        val slots=rows(b,"defenseSlots")
        val targets=rows(b,"defenseTargets")
        fun advance(ok:Boolean) {
            val field=if(ok)"verified" else "skipped"
            hand.put(field,hand.optInt(field)+1).put("at",hand.optInt("at")+1)
            hand.remove("stage");hand.remove("skip");s.remove("smartInput")
            s.put("phaseSince",now)
        }
        while(hand.optInt("at")<moves.length()) {
            val m=moves.getJSONObject(hand.getInt("at"))
            val row=slots.singleOrNull{it.optInt("action")==m.getInt("action")&&it.optInt("identity")==m.getInt("identity")}
            if(row==null||!row.optBoolean("playable")||hand.optBoolean("skip")){advance(false);continue}
            val stage=hand.optString("stage")
            val elapsed=now-hand.optLong("since")
            val guard=m.optBoolean("guard")
            val selected=if(guard)row.optBoolean("selectedDefense") else row.optInt("picked")==m.getInt("control")
            val preferred=m.optInt("preferred")
            val targetOk=preferred==0||row.optInt("targetAction")==preferred||!b.optBoolean("focused")
            val wanted=targets.singleOrNull{it.optInt("action")==preferred}
                ?:targets.singleOrNull{it.optInt("action")==m.optInt("original")}
            if(stage.isNotEmpty()&&f.generation<=hand.optLong("generation")&&elapsed<1800)return wait("核对选招")
            if(selected&&b.optBoolean("selectedAll")&&(targetOk||stage.isNotEmpty())) {
                advance(targetOk);continue
            }
            fun send(kind:String,id:Int,role:String):CruiseDefense.Decision? {
                val control=f.controls.singleOrNull{it.id==id&&it.role==role}?:return null
                hand.put("stage",kind).put("since",now).put("generation",f.generation)
                s.put("smartInput",JSONObject().put("stage",kind).put("action",m.getInt("action"))
                    .put("identity",m.getInt("identity")).put("picked",row.optInt("picked"))
                    .put("skill",m.optInt("skill")).put("control",id).put("target",wanted?.optInt("action")?:0))
                s.put("label","智能 P · "+m.getString("source")).put("phaseSince",now)
                return CruiseDefense.Decision(true,CruiseBattle.Action(control,PURPOSE))
            }
            if(stage=="card"||stage=="target") {
                if(stage=="card"&&b.optBoolean("focused")&&!b.optBoolean("selectedAll")&&wanted!=null&&elapsed>=260)
                    send("target",wanted.optInt("control"),"battle_defense_target")?.let{return it}
                if(elapsed<1500)return wait("核对选招和目标")
                advance(false);continue
            }
            if(guard&&!row.optBoolean("equipped")) {
                if(stage.isEmpty())send("open",row.optInt("portrait"),"battle_defense_portrait")?.let{return it}
                if(stage=="open"&&elapsed<1600)return wait("等待守备技能")
                advance(false);continue
            }
            if(guard) {
                send("card",row.optInt("defense"),"battle_defense_skill")?.let{return it}
                if(stage=="open"&&elapsed<1600)return wait("读取守备技能")
            } else if(rows(row,"hand").any{it.optInt("id")==m.optInt("control")&&it.optInt("skill")==m.optInt("skill")}) {
                send("card",m.getInt("control"),"battle_smart_skill")?.let{return it}
            }
            advance(false)
        }
        // Repair an incomplete chain once. Retain the done cursor so that selecting
        // again cannot repeat optional gestures, or undo an E.G.O already equipped.
        if(!b.optBoolean("selectedAll")&&!hand.optBoolean("repaired")&&!s.has("egoIntent")&&moves.length()>0) {
            val select=CruiseNavigation.battleControl(f,s.optString("policy","winrate"),false)?:return pass
            hand.put("repaired",true)
            s.put("label","自动补齐未选行动")
            return CruiseDefense.Decision(true,CruiseBattle.Action(select,"select"))
        }
        if(!hand.optBoolean("logged")) {
            hand.put("logged",true)
            val verified=hand.optInt("verified")
            val note="turn="+b.optInt("round")+" slots="+slots.size+" planned="+moves.length()+
                " confirmed="+verified+" skipped="+hand.optInt("skipped")+" repaired="+hand.optBoolean("repaired")
            s.put("smartEvidence",note)
            runCatching{android.util.Log.i("BybusCruise","SmartP "+note)}
        }
        return pass
    }
}
