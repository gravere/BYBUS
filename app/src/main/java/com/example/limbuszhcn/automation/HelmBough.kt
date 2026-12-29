package com.example.limbuszhcn.automation

import com.example.limbuszhcn.PersistentDiagnosticLog
import com.lody.virtual.client.automation.LimbusBoughInput as Gate
import org.json.JSONObject

/** Own just the popup opened for this exact turn. Spending is never retried.
 * If a power is unavailable, the normal hand planner runs in the same tick. */
internal object HelmBough {
    const val INTENT="boughIntent"
    private const val DONE="boughTurn"
    private fun rows(o:JSONObject,k:String)=SmartPlanner.rows(o.optJSONArray(k))
    private fun touch(f:CruiseFrame)=f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0L
    private fun scope(f:CruiseFrame,b:JSONObject)="${f.pid}/${b.optInt("controllerId")}/${b.optInt("round")}"
    fun resumeTurn(s:JSONObject,origin:JSONObject,f:CruiseFrame) {
        val prior="${origin.optInt("pid")}/${origin.optInt("battle")}/${origin.optInt("battleRound")}"
        if(s.optString(DONE)==prior)s.put(DONE,scope(f,f.raw.getJSONObject("battle")))
    }
    private fun trace(s:JSONObject,r:JSONObject,stage:String,u:JSONObject?) {
        if(r.opt("trace")==stage)return
        r.put("trace",stage)
        s.put("lastBough",JSONObject().put("key",r.optInt("key")).put("turn",r.optInt("round"))
            .put("stage",stage).put("remaining",u?.optInt("remaining",-1)))
        runCatching {
            val target=u?.optJSONObject("target")
            val slots=u?.let{rows(it,"slots")}.orEmpty()
            PersistentDiagnosticLog.info("BybusCruise",
                "Helm branch key="+r.optInt("key")+" t="+r.optInt("round")+" step="+stage+
                " buttons="+(u?.optInt("open")!=0)+"/"+(u?.has("confirm")==true)+
                " left="+u?.optInt("remaining",-1)+"/"+u?.optInt("total",-1)+"/"+u?.optInt("displayed",-1)+
                " can="+u?.opt("canUse")+" menu="+u?.opt("menu")+" picked="+u?.optInt("selected")+
                " slots="+slots.size+" icons="+slots.count{it.optInt("icon")!=0}+" usable="+slots.count(Gate::usable)+" target="+target?.optInt("key")+
                " candidates="+target?.optJSONArray("units")?.length()+" option="+target?.optBoolean("options")+
                " unitMatch="+target?.let{owner->rows(owner,"units").count{it.optInt("unit")==r.optInt("unit")}}+
                " retry="+r.optInt("pickRetries")+" receipt="+s.optJSONObject("lastInput")?.optString("reason")?.takeIf{
                    it in setOf("occluded","target_missing","target_disabled","delivered","hit_test_pending","sapling_selection_changed")})
        }
    }

    private fun canUseFree(s:JSONObject,b:JSONObject,team:List<JSONObject>):Boolean {
        val ego=b.optJSONObject("ego")?:return false
        if(ego.optBoolean("open")||!ego.optBoolean("encounterKnown"))return false
        val theme=ego.takeIf{it.has("theme")&&!SmartVenue.Outside.accepts(b)}?.optInt("theme")
        val casts=SmartBattle.explicit(s).egoRules
        return casts.withIndex().any { (index,rule)->
            rule.matches(b.optInt("round"),theme,ego.optBoolean("focused")) &&
            team.any{it.optInt("identity")==rule.identity&&it.optBoolean("playable")&&!it.optBoolean("selectedDefense")} &&
            (s.optJSONObject("egoLedger")?.optJSONObject("uses")?.optInt(index.toString())?:0)<rule.maxUses &&
            rows(ego,"slots").any { slot ->
                slot.optInt("identity")==rule.identity&&slot.optInt("selected")==0&&
                    !com.lody.virtual.client.automation.LimbusEgoInput.isForcedSlot(slot) &&
                    rows(slot,"candidates").any{it.optInt("id")==rule.ego && !it.optBoolean("equipped")}
            }
        }
    }
    fun begin(s:JSONObject,f:CruiseFrame,b:JSONObject,now:Long):CruiseBattle.Action? {
        if(!SmartBattle.enabled(s)||!b.optBoolean("turnKnown")||!b.optBoolean("active")||
            b.optBoolean("selectedAll")||s.optString("battlePhase","ready")!="ready"||
            s.has(INTENT)||s.has("pending")||s.has("egoIntent")||s.has("smartInput")||s.has("smartNext")||
            f.raw.optBoolean("touchActive")||f.raw.optBoolean("displayTransition")||f.raw.optBoolean("truncated")||
            b.optInt("egoAnimation")!=0||b.optInt("controllerId")==0||!b.optBoolean("defenseComplete")||
            f.controls.none{it.role=="battle_winrate"||it.role=="battle_damage"})return null
        val smart=s.optJSONObject("battleOptions")?.optJSONObject("smart")?:return null
        if(!smart.has("boughs")||scope(f,b)==s.optString(DONE))return null
        val round=b.optInt("round")
        val rule=runCatching{BoughRule.decode(smart)}.getOrNull()?.singleOrNull{it.turn==round}?:return null
        val power=rule.power
        val data=b.optJSONObject("sapling")?:return null
        val team=rows(b,"defenseSlots")
        if(team.size!=b.optInt("slotCount")||team.any{it.optInt("picked")!=0||it.optBoolean("selectedDefense")})return null
        val intent=JSONObject().put("key",power.key).put("pid",f.pid).put("controller",b.optInt("controllerId"))
            .put("round",round).put("touch",touch(f)).put("epoch",f.raw.optLong("displayEpoch")).put("at",now)
            .put("sinner",rule.sinner).put("tails",rule.tails)
        fun skip(reason:String):CruiseBattle.Action?{
            s.put(DONE,scope(f,b));trace(s,intent,reason,data)
            return null
        }
        if(!Gate.live(data)||data.optBoolean("menu")||data.has("target"))return skip("busy")
        if(Gate.blocked(data)||!Gate.listed(data,power.key))return skip("unavailable")
        if(power.target){
            val who=team.filter{it.optInt("identity")/100==100+rule.sinner&&it.optInt("hp")>0&&it.optBoolean("playable")}
                .map{it.optInt("unit")}.distinct().singleOrNull()?.takeIf{it!=0}?:return skip("no_unit")
            intent.put("unit",who)
        }
        if(power==Bough.Free) {
            if(rule.freeEgo!=0){
                val target=team.firstOrNull{row->
                    val list=row.optJSONArray("egos")
                    row.optBoolean("playable")&&row.optInt("hp")>0&&row.optInt("identity")/100+100==rule.freeEgo/100&&
                        list!=null&&(0 until list.length()).any{list.optInt(it)==rule.freeEgo}
                }?:return skip("no_equipment")
                val opts=SmartBattle.explicit(s)
                if(opts.egoRules.any{it.inWindow(round,false)}||opts.smart.guarding(round)||opts.fixedGuard)
                    return skip("other_order")
                intent.put("abilityIdentity",target.optInt("identity")).put("abilityEgo",rule.freeEgo)
            }else if(!canUseFree(s,b,team))return skip("no_ego")
        }
        val open=send(s,f,b,now,intent,"open")?:return skip("no_control")
        s.put(DONE,scope(f,b)).put(INTENT,intent)
        return open
    }

    private fun send(s:JSONObject,f:CruiseFrame,b:JSONObject,now:Long,r:JSONObject,step:String):CruiseBattle.Action?{
        val id=Gate.control(b,r,step)
        val button=f.controls.singleOrNull{it.id==id&&it.id!=0}?:return null
        r.put("sentFrame",f.generation).put("sent",step).put("sentAt",now).put("control",id)
        s.put("label","金枝 · "+Bough.find(r.optInt("key"))?.title)
        trace(s,r,step,b.optJSONObject("sapling"))
        return CruiseBattle.Action(button,Gate.PURPOSE)
    }

    private fun register(s:JSONObject,tx:JSONObject){
        val opts=CruiseBattleOptions.parse(s.optJSONObject("battleOptions"))
        val code=tx.optInt("abilityEgo")
        val who=tx.optInt("abilityIdentity")
        val turn=tx.optInt("round")
        if(opts.egoRules.size>=24||who%100==0||who/100+100!=code/100)return
        val rule=CruiseEgoRule(who,code,fromTurn=turn,toTurn=turn)
        val index=opts.egoRules.size
        s.put("battleOptions",opts.copy(egoRules=opts.egoRules+rule).json()).put("smartGenerated",s.optInt("smartGenerated")+1)
        s.put("boughFreePick",JSONObject().put("index",index).put("scope",s.optString(DONE)).put("ego",code).put("who",who))
    }
    fun freePick(s:JSONObject,f:CruiseFrame,b:JSONObject,opts:CruiseBattleOptions,first:Int):SmartCombo.Pick? {
        val req=s.optJSONObject("boughFreePick")?:return null
        if(scope(f,b)!=req.optString("scope")||b.optJSONObject("sapling")?.opt("free")!=true)return null
        val idx=req.optInt("index",-1)
        if(idx<first)return null
        val rule=opts.egoRules.getOrNull(idx)?:return null
        if(rule.ego!=req.optInt("ego")||rule.identity!=req.optInt("who"))return null
        val ego=b.optJSONObject("ego")?:return null
        val slot=rows(ego,"slots").firstOrNull{it.optInt("identity")==rule.identity&&
            !com.lody.virtual.client.automation.LimbusEgoInput.isForcedSlot(it)&&
            rows(it,"candidates").any{item->item.optInt("id")==rule.ego&&CruiseEgo.usable(item,rule)}}?:return null
        return SmartCombo.Pick(idx,slot.optInt("action"),rule,1000.0)
    }
    fun pending(s:JSONObject,f:CruiseFrame,now:Long):CruiseBattle.Action? {
        val tx=s.optJSONObject(INTENT)?:return null
        if(s.has("pending"))return null
        val battle=f.raw.optJSONObject("battle")
        val ui=battle?.optJSONObject("sapling")
        val elapsed=CruiseWaitClock.elapsed(s,tx.optLong("sentAt"),now)
        fun end(reason:String):CruiseBattle.Action?{
            s.remove(INTENT)
            trace(s,tx,reason,ui)
            return null
        }
        if(tx.optInt("pid")!=f.pid||touch(f)>tx.optLong("touch")||f.raw.optBoolean("touchActive")||
            tx.optLong("epoch")!=f.raw.optLong("displayEpoch")||f.raw.optBoolean("displayTransition")||
            SmartBattle.atResult(f))return end("changed")
        // A verified decrease can arrive before the animation has finished.
        // Do not treat a missing menu, a disabled button or just UP as success.
        val before=tx.optInt("before",-1)
        val spentHere=before>0&&ui!=null&&ui.optInt("remaining",-1) in 0 until before &&
            tx.optString("sent") in setOf("apply","confirm")&&ui.optInt("turn")==tx.optInt("round")&&
            battle?.optInt("controllerId")==tx.optInt("controller")&&f.generation>tx.optLong("sentFrame")&&
            !ui.optBoolean("menu")&&!ui.has("target")
        if(spentHere && tx.optInt("abilityEgo")==0)return end("used")
        if(battle==null||ui==null||!battle.optBoolean("turnKnown")||!Gate.live(ui)){
            return if(elapsed>3200)end("transition") else null
        }
        if(scope(f,battle)!=s.optString(DONE))return end("another_turn")
        val receipt=s.optJSONObject("lastInput")
        val acknowledged=receipt!=null&&receipt.optString("purpose")==Gate.PURPOSE&&
            receipt.optInt("pid")==f.pid&&receipt.optLong("generation")==tx.optLong("sentFrame")
        val delivered=acknowledged&&receipt?.opt("delivered")==true
        if(f.generation<=tx.optLong("sentFrame")||f.raw.optLong("capturedElapsed",f.elapsed)<=
            maxOf(receipt?.optLong("at")?:0L,tx.optLong("sentAt")))return if(elapsed>3000)end("stale") else null
        val step=tx.optString("sent")
        val key=tx.optInt("key")
        val popup=ui.optJSONObject("target")
        val menu=ui.optBoolean("menu")
        if(!menu&&popup==null){
            if(step=="apply"||step=="confirm"&&!Gate.targeted(key)){
                val spent=ui.optInt("last")==key||ui.optInt("applied")==key||
                    (tx.has("before")&&ui.optInt("remaining",-1) in 0 until tx.getInt("before"))
                if(tx.optInt("abilityEgo")>0&&ui.opt("free")==true&&delivered){
                    register(s,tx)
                    return end("used")
                }
                if(spent&&tx.optInt("abilityEgo")==0 || elapsed>1900)return end(if(spent)"used" else "closed")
                return null
            }
            if(step in setOf("cancel","back","decline")||elapsed>2600)return end("skipped")
            return null
        }
        if(step=="open"){
            if(!delivered||popup!=null||!menu||ui.optInt("owner")==0)return end("not_owned")
            tx.put("opened",true).put("owner",ui.getInt("owner"))
        }
        if(!tx.optBoolean("opened")||menu&&ui.optInt("owner")!=tx.optInt("owner"))return end("different_menu")
        if(popup!=null){
            if(tx.optBoolean("selectedPower")&&(popup.optInt("key")==0||popup.optInt("instance")==0)&&elapsed<1300)return null
            if(!tx.optBoolean("selectedPower")||popup.optInt("key")!=key||popup.optInt("instance")==0)
                return end("different_picker")
            if(!tx.has("popup"))tx.put("popup",popup.getInt("instance"))
            if(tx.optInt("popup")!=popup.optInt("instance"))return end("different_picker")
            if(popup.optBoolean("asked")&&step=="target"&&delivered){
                tx.put("asked",true).put("ask",popup.optInt("ask"))
            }
        }
        fun act(verb:String)=send(s,f,battle,now,tx,verb)
        fun cancel():CruiseBattle.Action?{
            val verb=when{popup?.optBoolean("asked")==true->"decline";popup!=null->"back";else->"cancel"}
            tx.put("closing",true)
            if(verb==step)return if(elapsed>2000)end("dismissed")else null
            return act(verb)?:if(elapsed>2900)end("unavailable")else null
        }
        if(tx.optBoolean("closing")||s.has("smartNext")||Gate.blocked(ui)||!SmartBattle.enabled(s)||
            CruiseWaitClock.elapsed(s,tx.optLong("at"),now)>12_000)return cancel()
        // Wait for the exact observed selection. Do not keep tapping a button
        // whose first action may still be in flight.
        // The strip slides in, and tapping a clipped card during that slide
        // can produce an accepted UP with no selected ability. A pick has no
        // cost. It may be reacquired only while the very same empty menu is
        // still present. Never dispatch a second Confirm/Apply.
        val captured=f.raw.optLong("capturedElapsed",f.elapsed)
        fun settled(id:Int):Boolean{
            val c=f.controls.singleOrNull{it.id==id&&id!=0}?:return false
            val old=tx.optJSONObject("pickSample")
            if(old==null||old.optInt("id")!=id||kotlin.math.abs(old.optDouble("x")-c.x)>2||
                kotlin.math.abs(old.optDouble("y")-c.y)>2){
                tx.put("pickSample",JSONObject().put("id",id).put("x",c.x).put("y",c.y)
                    .put("frame",f.generation).put("at",captured))
                return false
            }
            return f.generation>old.optLong("frame") && captured>old.optLong("at")
        }
        if(step=="pick"&&menu&&popup==null&&ui.optInt("selected")==0){
            val id=Gate.control(battle,tx,"pick")
            val harmless=delivered||acknowledged&&receipt?.opt("attempted")==false&&
                receipt.optString("reason") in setOf("target_missing","occluded","hit_test_pending","target_disabled",
                    "sapling_selection_changed","target_unlocated","expired")
            if(harmless&&id==tx.optInt("control")&&id!=0&&tx.optInt("pickRetries")<2&&
                !tx.optBoolean("selectedPower")&&Gate.slot(ui,key)?.optBoolean("selected")!=true&&
                ui.optInt("remaining",-1)==tx.optInt("openingUses",-2)&&settled(id)&&elapsed>=850){
                tx.put("pickRetries",tx.optInt("pickRetries")+1);tx.remove("pickSample")
                return act("pick")
            }
            return if(elapsed>2400)cancel() else null
        }
        if(!delivered)return if(acknowledged||elapsed>1600)cancel() else null
        val next=when {
            popup!=null&&popup.optBoolean("asked") -> "apply"
            popup!=null&&(!popup.optBoolean("selected")||popup.optInt("unit")!=Gate.recipient(battle,tx,popup)) -> "unit"
            popup!=null&&key==50101&&(!popup.optBoolean("optionSet")||
                popup.optInt("face",-1)!=(if(tx.optBoolean("tails"))1 else 0)) -> "face"
            popup!=null -> "target"
            step=="confirm"||tx.has("popup") -> ""
            ui.optInt("selected")!=key -> "pick"
            else -> "confirm"
        }
        if(next.isEmpty()||next==step||tx.optBoolean("issued_"+next))return if(elapsed>2400)cancel()else null
        if(popup==null&&(!Gate.usable(Gate.slot(ui,key))))return if(elapsed>600)cancel()else null
        if(next=="pick"){
            if(!settled(Gate.control(battle,tx,"pick"))||elapsed<560L)
                return if(elapsed>2500)cancel()else null
            tx.put("openingUses",ui.optInt("remaining",-1));tx.remove("pickSample")
        }
        val ret=act(next)
        if(ret!=null) {
            tx.put("issued_"+next,true)
            if(next=="confirm")tx.put("selectedPower",true).put("before",ui.optInt("remaining",-1))
            return ret
        }
        return if(elapsed>1700)cancel() else null
    }
}
