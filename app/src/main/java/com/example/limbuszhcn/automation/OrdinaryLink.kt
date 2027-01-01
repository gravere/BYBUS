package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusOrdinaryGuardEvidence
import com.lody.virtual.client.automation.LimbusSmartInput
import org.json.JSONObject

/** A delivered tap is not a linked card. Reconcile one unchanged, live gap,
 * never replay an uncertain command or select another skill to make Start pass. */
internal object OrdinaryLink {
    private const val KEY="ordinaryLink"
    private const val PLAN="ordinaryLinkPlan"
    private const val RELOCATION="ordinaryLinkRelocation"
    private const val RELOCATION_WAIT="ordinaryRelocationSince"
    private const val PINNED="ordinaryLinkPinned"
    enum class Check { Blocked, Waiting, Ready }

    private fun scope(f:CruiseFrame,b:JSONObject)="${f.pid}/${b.optInt("controllerId")}/${b.optInt("round")}"
    private fun rows(b:JSONObject)=SmartPlanner.rows(b.optJSONArray("defenseSlots"))
    private fun topology(b:JSONObject):String? {
        if(LimbusOrdinaryGuardEvidence.board(b)==null)return null
        val slots=rows(b)
        if(slots.any{it.optInt("unit")==0})return null
        return slots.joinToString(";"){"${it.optInt("action")}/${it.optInt("unit")}/${it.optInt("identity")}/${it.optBoolean("unableToAct")}"}
    }
    private fun captured(f:CruiseFrame,now:Long):Long? = f.raw.optLong("capturedElapsed").takeIf {
        it>0&&now-it in 0..1500&&f.raw.optLong("displayEpoch",-1)>=0&&
            !f.raw.optBoolean("touchActive")&&!f.raw.optBoolean("truncated")&&!f.raw.optBoolean("displayTransition")
    }

    fun seed(hand:JSONObject,f:CruiseFrame,b:JSONObject,now:Long,rebasedAfter:Long?=null) {
        if((hand.optJSONArray("links")?.length()?:0)==0||!b.optBoolean("selectedAll")&&rebasedAfter==null||captured(f,now)==null)return
        val order=topology(b)?:return
        hand.put(PLAN,JSONObject().put("order",order).put("scope",scope(f,b)).put("after",rebasedAfter?:now)
            .put("generation",f.generation).put("epoch",f.raw.optLong("displayEpoch"))
            .put("width",f.width).put("height",f.height).put("privateDisplay",f.raw.optBoolean("privateDisplay")))
    }

    private fun planCurrent(hand:JSONObject,f:CruiseFrame,b:JSONObject):JSONObject? {
        val plan=hand.optJSONObject(PLAN)?:return null
        return plan.takeIf{
            f.generation>it.optLong("generation")&&scope(f,b)==it.optString("scope")&&topology(b)==it.optString("order")&&
                f.raw.optLong("displayEpoch",-1)==it.optLong("epoch",-2)&&f.width==it.optInt("width")&&f.height==it.optInt("height")&&
                f.raw.optBoolean("privateDisplay")==it.optBoolean("privateDisplay")&&
                (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:-1)<it.optLong("after")
        }
    }

    private const val GAP="ordinaryGapSample"

    /** Wait for the first empty slot to stop moving after the previous edit.
     * No fixed sleep. The guest checks the same board and live centre at DOWN. */
    fun stableGap(s:JSONObject,hand:JSONObject,f:CruiseFrame,b:JSONObject,row:JSONObject,
                  control:CruiseControl,now:Long):JSONObject? {
        val start=hand.optLong("gapSince",now)
        val at=captured(f,now)?:0L
        val board=LimbusOrdinaryGuardEvidence.board(b)
        val sample=hand.optJSONObject(GAP)
        val first=sample?.optLong("first")?:0L
        val tolerance=maxOf(2.0,f.height/360.0)
        val valid=at>0 && board!=null && planCurrent(hand,f,b)!=null &&
            LimbusSmartInput.firstGap(b,row.optInt("action")) && control.x.isFinite() && control.y.isFinite() &&
            control.x>0 && control.x<f.width && control.y>0 && control.y<f.height
        if(!valid)hand.remove(GAP)
        else if(sample==null || first<=0 || at-first !in 0..1500 ||
            sample.optInt("id")!=control.id || sample.optString("board")!=board ||
            kotlin.math.abs(sample.optDouble("x")-control.x)>tolerance ||
            kotlin.math.abs(sample.optDouble("y")-control.y)>tolerance) {
            hand.put(GAP,JSONObject().put("first",at).put("generation",f.generation).put("board",board)
                .put("id",control.id).put("epoch",f.raw.optLong("displayEpoch"))
                .put("x",control.x).put("y",control.y))
        } else if(at>first && f.generation>sample.optLong("generation") &&
            (!f.raw.optBoolean("privateDisplay") || f.raw.optLong("displayLastFrameElapsed")>first)) {
            hand.remove(GAP);hand.remove("gapSince")
            return sample.put("generation",f.generation).put("at",at)
        }
        hand.put("gapSince",start)
        if(CruiseWaitClock.elapsed(s,start,now)>=3500) {
            hand.remove(GAP);hand.remove("gapSince")
            s.put("status","paused").put("label","请核对断开的技能槽")
        } else s.put("label","正在核对连线")
        return null
    }

    // A bottom card can turn into a defense without acquiring a target. Only
    // undo our own delivered tap if reversing exactly that one change would
    // recreate the board we sent it on. Never toggle a linked defense.
    fun restoreAttack(s:JSONObject,hand:JSONObject,f:CruiseFrame,b:JSONObject,row:JSONObject,
                      move:JSONObject,now:Long):CruiseDefense.Decision? {
        val input=s.optJSONObject("smartInput")?:return null
        val intent=input.optJSONObject("ordinaryGap")?:return null
        val closing=hand.optString("stage")=="restoreAttack"
        val action=move.optInt("action")
        val card=move.optInt("control")
        if(!closing && (!row.optBoolean("equipped") || row.optInt("defense")!=card))return null
        fun wait():CruiseDefense.Decision {
            val expired=CruiseWaitClock.elapsed(s,hand.optLong("since"),now)>=3500
            if(expired)s.put("status","paused")
            s.put("label",if(expired)"请核对变动的技能槽" else "正在核对连线")
            return CruiseDefense.Decision(true)
        }
        val at=input.optLong("gapDeliveredAt")
        if(s.has("pending") || at<=0 || at>=f.raw.optLong("capturedElapsed") ||
            input.optInt("action")!=action || input.optInt("identity")!=row.optInt("identity") ||
            input.optInt("skill")!=move.optInt("skill") || move.optInt("skill")<=0 ||
            !LimbusSmartInput.firstGap(b,action) || planCurrent(hand,f,b)==null)return wait()
        if(closing) {
            if(row.optBoolean("equipped") || move.optString("beforeRestore")!=LimbusOrdinaryGuardEvidence.board(b) ||
                SmartPlanner.rows(row.optJSONArray("hand")).singleOrNull { it.optInt("id")==card }
                    ?.optInt("skill")!=move.optInt("skill"))return wait()
            // The ordinary card path below still waits for two stable samples.
            return null
        }
        if(move.has("beforeRestore") || move.optBoolean("ordered") || input.optString("stage")!="card" ||
            input.optInt("control")!=card || intent.optInt("id")!=card || !input.optBoolean("quick") ||
            SmartPlanner.rows(row.optJSONArray("hand")).any{it.optInt("id")==card})return wait()
        val prior=JSONObject(b.toString())
        rows(prior).singleOrNull{it.optInt("action")==action}?.put("equipped",false)?.put("defense",0)?:return wait()
        if(intent.optString("board")!=LimbusOrdinaryGuardEvidence.board(prior))return wait()
        val portrait=f.controls.singleOrNull{it.id==row.optInt("portrait") && it.role=="battle_defense_portrait"}?:return wait()
        val proof=stableGap(s,hand,f,b,row,portrait,now)?:return CruiseDefense.Decision(true)
        move.put("beforeRestore",intent.getString("board"))
        hand.put("stage","restoreAttack").put("since",now).put("generation",f.generation)
        s.put("smartInput",JSONObject().put("stage","restoreAttack").put("action",action)
            .put("identity",row.getInt("identity")).put("control",portrait.id).put("skill",move.getInt("skill"))
            .put("restoreCard",card).put("ordinaryGap",proof).put("quick",false).put("picked",0).put("target",0))
        s.put("label","恢复原技能槽").put("phaseSince",now)
        return CruiseDefense.Decision(true,CruiseBattle.Action(portrait,SmartBattle.PURPOSE))
    }

    fun rememberSelection(hand:JSONObject,move:JSONObject,row:JSONObject) {
        val link=SmartPlanner.rows(hand.optJSONArray("links")).singleOrNull {
            it.optInt("action")==move.optInt("action")&&it.optInt("identity")==move.optInt("identity")&&
                it.optInt("unit",row.optInt("unit"))==row.optInt("unit")
        }?:return
        if(move.optBoolean("guard")) {
            if(row.optBoolean("selectedDefense")&&row.optInt("defense")!=0)
                link.put("guard",true).put("skill",0).put("linkedDefense",row.optInt("defense"))
        } else if(!link.optBoolean("ordered")&&!row.optBoolean("selectedDefense")) {
            val picked=row.optInt("picked")
            if(picked!=0&&SmartPlanner.rows(row.optJSONArray("hand")).count {
                it.optInt("id")==picked&&it.optInt("skill")==move.optInt("skill")&&it.optInt("skill")>0
            }==1) {
                link.remove("guard");link.remove("linkedDefense")
                link.put("control",picked).put("skill",move.optInt("skill"))
            }
        }
    }

    /** A view id is an address. Only a uniquely located same-skill card may replace it. */
    // The win-rate filler can disappear below the other attack in a two-card slot.
    // A failed hit is not evidence that the covering card was actually played.
    fun rejectedFiller(hand:JSONObject, link:JSONObject, receipt:JSONObject, retry:Int) {
        val hit=receipt.optJSONObject("occlusionEvidence")
        val proof=hand.optJSONObject(KEY)
        val gen=hit?.optLong("generation")?:0L
        if(proof==null || proof.has("deliveredAt") || hand.optBoolean("focused",true) ||
            link.optBoolean("ordered") || link.optBoolean("guard") || link.optBoolean("switched") ||
            receipt.optString("reason")!="occluded" || hit==null || hit.optString("kind")!="battle_smart" ||
            hit.opt("hittable")!=false || hit.opt("slotMatches")!=true || hit.optInt("hitSamples")<2 ||
            hit.optString("targetRole")!="battle_smart_skill" || hit.optString("centreOwner")!="same_slot_other_card" ||
            hit.optString("lastReportedOwner")!="same_slot_other_card" ||
            gen<proof.optLong("generation") || hit.optLong("displayEpoch",-1)!=proof.optLong("epoch",-2) ||
            listOf("unit","identity","action","control","skill").any{link.optInt(it)==0||link.optInt(it)!=proof.optInt(it)}) {
            link.remove("coveredAt");link.remove("coverConfirmed")
            link.remove("coverControl");link.remove("coverSkill")
            return
        }
        val sibling = hit.optInt("coverControl")
        if (hit.optInt("blockedControl")==link.optInt("control") && sibling!=0 &&
            sibling!=link.optInt("control") && hit.optInt("coverSkill")/100==link.optInt("identity")) {
            // Both raycasts agreed on the same sibling before DOWN. Do not spend
            // the remaining slot budget tapping the obscured card again.
            link.put("coverConfirmed",true).put("coverControl",sibling).put("coverSkill",hit.getInt("coverSkill"))
        } else if(retry==1 && link.optLong("coveredAt") in 1L until gen)link.put("coverConfirmed",true)
        link.put("coveredAt",gen)
    }

    fun coveredFiller(s:JSONObject,hand:JSONObject,f:CruiseFrame,b:JSONObject,row:JSONObject,link:JSONObject):JSONObject? {
        if(!link.optBoolean("coverConfirmed") || link.optBoolean("switched") || link.optBoolean("ordered") ||
            link.optBoolean("guard") || s.has("egoIntent") || b.optJSONObject("ego")?.optBoolean("open")==true ||
            !currentPlan(hand,f,b) || f.generation<=link.optLong("coveredAt") || row.opt("equipped")!=false ||
            !LimbusSmartInput.firstGap(b,row.optInt("action")) ||
            SmartPlanner.rows(hand.optJSONArray("moves")).any{it.optInt("action")==row.optInt("action")})return null
        val pinned=hand.optJSONObject(PINNED)?.optJSONObject(row.getInt("action").toString())?:return null
        if(listOf("unit","identity","action","control","skill").any{itKey->
                pinned.optInt(itKey)==0 || pinned.optInt(itKey)!=link.optInt(itKey)})return null
        val cards=SmartPlanner.rows(row.optJSONArray("hand"))
        if(cards.size!=2 || cards.any{it.optInt("skill")/100!=row.optInt("identity") || it.optInt("tier") !in 1..3} ||
            cards.none{it.optInt("id")==link.optInt("control")&&it.optInt("skill")==link.optInt("skill")})return null
        val other=cards.singleOrNull{it.optInt("id")!=link.optInt("control")}?:return null
        if (link.has("coverControl") && (other.optInt("id")!=link.optInt("coverControl") ||
                other.optInt("skill")!=link.optInt("coverSkill") ||
                f.controls.singleOrNull { it.id==other.optInt("id") }?.role!="battle_smart_skill")) return null
        return JSONObject(link.toString()).put("control",other.getInt("id")).put("skill",other.getInt("skill"))
    }

    fun commitFiller(hand:JSONObject,link:JSONObject,other:JSONObject) {
        hand.getJSONObject(PINNED).remove(link.getInt("action").toString())
        link.put("control",other.getInt("control")).put("skill",other.getInt("skill")).put("switched",true)
        link.remove("coverConfirmed");link.remove("coverControl");link.remove("coverSkill")
        hand.put("usedAlternate",true)
    }

    fun attack(f:CruiseFrame,b:JSONObject,row:JSONObject,link:JSONObject,rebind:Boolean):CruiseControl? {
        val cards=SmartPlanner.rows(row.optJSONArray("hand"))
        val skill=link.optInt("skill")
        val exact=cards.singleOrNull{it.optInt("id")==link.optInt("control")&&it.optInt("skill")==skill}
        val card=exact?:if(rebind&&link.optInt("unit")!=0&&link.optInt("unit")==row.optInt("unit"))
            cards.singleOrNull{it.optInt("skill")==skill} else null
        val id=card?.optInt("id")?:return null
        if(skill<=0||id==0||rows(b).sumOf { r->SmartPlanner.rows(r.optJSONArray("hand")).count{it.optInt("id")==id} }!=1)return null
        return f.controls.singleOrNull{it.id==id&&it.role in setOf("battle_smart_skill","battle_ego_slot")}
            ?.takeIf{it.x.isFinite()&&it.y.isFinite()&&it.x>=0&&it.y>=0&&it.x<f.width&&it.y<f.height}
    }

    private fun selected(b:JSONObject,intent:JSONObject):Boolean {
        val row=rows(b).singleOrNull { it.optInt("action")==intent.optInt("action")&&
            it.optInt("identity")==intent.optInt("identity")&&it.optInt("unit")==intent.optInt("unit",it.optInt("unit")) }?:return false
        if(intent.optInt("skill")==0)return row.optBoolean("selectedDefense")&&row.optBoolean("equipped")&&
            row.optInt("defense")==intent.optInt("control")&&(!intent.has("evade")||row.opt("evade")==intent.opt("evade"))
        return LimbusSmartInput.pickedOrdinarySkill(row)==intent.optInt("skill")
    }

    fun canAdvance(hand:JSONObject,f:CruiseFrame,b:JSONObject,now:Long):Boolean {
        val proof=hand.optJSONObject(KEY)?:return true
        val at=captured(f,now)?:return false
        if(scope(f,b)!=proof.optString("scope")||f.generation<=proof.optLong("generation")||
            !proof.has("deliveredAt")||at<=proof.optLong("deliveredAt")||
            f.raw.optLong("displayEpoch",-1)!=proof.optLong("epoch",-2)||f.width!=proof.optInt("width")||
            f.height!=proof.optInt("height")||f.raw.optBoolean("privateDisplay")!=proof.optBoolean("privateDisplay")||
            (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:-1)>=proof.optLong("first",proof.optLong("sent"))||
            hand.has(PLAN)&&planCurrent(hand,f,b)==null)return false
        if(!selected(b,proof))return false
        proof.put("readback","selected")
        return true
    }

    private fun selectedEgo(s:JSONObject,hand:JSONObject,b:JSONObject,expected:JSONObject):Boolean {
        if(expected.optInt("skill")<=0)return false // an E.G.O. cannot replace required defense
        val ledger=s.optJSONObject("egoLedger")?:return false
        if(ledger.optInt("round")!=b.optInt("round")||ledger.optString("scope")!=
            "${s.optInt("planStep")}:${s.optInt("completedInStep")}:${hand.optString("scope").substringBefore('/')}:${b.optInt("controllerId")}")return false
        val ego=b.optJSONObject("ego")?:return false
        if(!ego.optBoolean("encounterKnown")||ego.opt("focused")!=false||ego.opt("open")!=false)return false
        val slot=SmartPlanner.rows(ego.optJSONArray("slots")).singleOrNull{
            it.optInt("action")==expected.optInt("action")&&it.optInt("identity")==expected.optInt("identity")
        }?:return false
        if(slot.optInt("selected")<=0||slot.optInt("selectedSkill")<=0||
            slot.optString("mode") !in setOf("Awakening","StableOverclock","UnstableOverclock"))return false
        val row=rows(b).singleOrNull{it.optInt("action")==slot.optInt("action")&&it.optInt("identity")==slot.optInt("identity")}
            ?:return false
        if(row.optBoolean("selectedDefense")||row.optInt("picked")==0||row.optInt("unit")!=expected.optInt("unit"))return false
        if(SmartPlanner.rows(ego.optJSONArray("chain")).singleOrNull{it.optInt("action")==slot.optInt("action")&&
                it.optInt("unit")==row.optInt("unit")}?.let{it.optInt("selectedSkill")==slot.optInt("selectedSkill")&&
                it.optInt("selectedControl")!=0&&!it.has("inactiveUnit")}!=true)return false
        val done=ledger.optJSONObject("done")?:return false
        val rules=s.optJSONObject("battleOptions")?.optJSONArray("egoRules")?:return false
        return (0 until rules.length()).any{i->done.optString(i.toString())=="selected"&&
            rules.optJSONObject(i)?.let{it.optInt("identity")==slot.optInt("identity")&&it.optInt("ego")==slot.optInt("selected")}==true}
    }

    fun canSubmit(s:JSONObject,hand:JSONObject,b:JSONObject):Boolean {
        val active=hand.optJSONObject(KEY)?:return true
        val slots=rows(b)
        if(!b.optBoolean("selectedAll")||!b.optBoolean("defenseComplete")||!b.optBoolean("tactics")||b.optBoolean("guardDrawing")||
            slots.isEmpty()||slots.size!=b.optInt("slotCount")||slots.distinctBy{it.optInt("action")}.size!=slots.size||
            slots.any { it.optInt("action")==0||it.optInt("unit")==0||it.optInt("identity")<=0||!it.has("picked")||
                if(it.optBoolean("unableToAct"))it.optBoolean("playable")||it.optInt("picked")!=0||it.optBoolean("selectedDefense")
                else it.optInt("picked")==0&&!it.optBoolean("selectedDefense") })return false
        fun matches(expected:JSONObject)=selected(b,expected)||selectedEgo(s,hand,b,expected)
        val pinned=hand.optJSONObject(PINNED)
        return matches(active)&&(pinned==null||pinned.keys().asSequence().all{pinned.optJSONObject(it)?.let(::matches)==true})
    }

    private fun pin(hand:JSONObject,b:JSONObject,input:JSONObject) {
        val known=hand.optJSONObject(PINNED)?:JSONObject().also{hand.put(PINNED,it)}
        fun remember(row:JSONObject,control:Int,skill:Int) {
            val key=row.optInt("action").toString()
            if(row.optInt("action")==0||control==0||known.has(key))return
            known.put(key,JSONObject().put("action",row.optInt("action")).put("identity",row.optInt("identity"))
                .put("unit",row.optInt("unit")).put("control",control).put("skill",skill)
                .apply{if(skill==0&&row.optBoolean("selectedDefense")&&row.has("evade"))put("evade",row.getBoolean("evade"))})
        }
        for(row in rows(b)) {
            val picked=row.optInt("picked")
            if(row.optInt("action")==input.optInt("action"))remember(row,input.optInt("control"),input.optInt("skill"))
            else if(row.optBoolean("selectedDefense"))remember(row,row.optInt("defense"),0)
            else if(picked!=0)LimbusSmartInput.pickedOrdinarySkill(row).takeIf{it>0}
                ?.let{remember(row,picked,it)}
        }
    }

    fun forgetSample(hand:JSONObject) {
        hand.optJSONObject(KEY)?.apply { remove("sample");remove("swapSample") }
        hand.remove(GAP);hand.remove(RELOCATION)
    }

    fun observe(s:JSONObject,hand:JSONObject,f:CruiseFrame,b:JSONObject,incomplete:Boolean,now:Long) {
        val proof=hand.optJSONObject(KEY)
        val relocation=hand.optJSONObject(RELOCATION)
        fun invalid(sample:JSONObject,shape:String?)=incomplete||captured(f,now)==null||
            shape!=sample.optString("board")||now-sample.optLong("captured")>1600||
            CruiseWaitClock.elapsed(s,sample.optLong("captured"),now)!=now-sample.optLong("captured")
        hand.optJSONObject(GAP)?.let { sample->
            val first=sample.optLong("first")
            if(incomplete || first<=0 || captured(f,now)==null || now-first !in 0L..1500L ||
                CruiseWaitClock.elapsed(s,first,now)!=now-first)hand.remove(GAP)
        }
        if(proof!=null)for(key in listOf("sample","swapSample"))
            proof.optJSONObject(key)?.let { if(invalid(it,shape(b,proof)))proof.remove(key) }
        if(relocation!=null&&invalid(relocation,LimbusOrdinaryGuardEvidence.board(b)))hand.remove(RELOCATION)
    }

    /** For a not-yet-repaired gap, use the original full plan, not a fictitious delivery. */
    fun relocation(s:JSONObject,f:CruiseFrame,b:JSONObject,hand:JSONObject,link:JSONObject,control:CruiseControl,now:Long):JSONObject? {
        val plan=planCurrent(hand,f,b)?:return null
        if(s.has("pending")||b.opt("selectedAll")!=false||link.optInt("unit")==0)return null
        val board=LimbusOrdinaryGuardEvidence.board(b)?:return null
        val at=captured(f,now)?:return null
        val raw=f.raw
        val old=hand.optJSONObject(RELOCATION)
        if(old==null||old.optInt("action")!=link.optInt("action")||old.optInt("control")!=control.id||
            old.optString("board")!=board||old.optDouble("x")!=control.x||old.optDouble("y")!=control.y) {
            hand.put(RELOCATION,JSONObject().put("board",board).put("action",link.optInt("action"))
                .put("control",control.id).put("x",control.x).put("y",control.y).put("captured",at)
                .put("generation",f.generation).put("draws",raw.optLong("displayFrames")))
            return null
        }
        val first=old.getLong("captured")
        if(f.generation<=old.optLong("generation")||at-first !in 200..1600||raw.optBoolean("privateDisplay")&&
            (raw.optLong("displayFrames")<=old.optLong("draws")||raw.optLong("displayLastFrameElapsed")<=first))return null
        hand.remove(RELOCATION)
        return snapshot(f,link,control,board,plan.getLong("after"),first,at)
    }

    fun ownsPlan(hand:JSONObject)=hand.has(PLAN)
    fun currentPlan(hand:JSONObject,f:CruiseFrame,b:JSONObject)=planCurrent(hand,f,b)!=null
    fun active(hand:JSONObject)=hand.has(KEY)
    fun manualCutoff(hand:JSONObject)=hand.optJSONObject(PLAN)?.optLong("after")
        ?:hand.optJSONObject(KEY)?.optLong("first",hand.optLong("since"))?:hand.optLong("since")

    fun relocationExpired(s:JSONObject,link:JSONObject,now:Long):Boolean {
        if(!link.has(RELOCATION_WAIT))link.put(RELOCATION_WAIT,now)
        return CruiseWaitClock.elapsed(s,link.getLong(RELOCATION_WAIT),now)>=4800
    }

    fun clearRelocationWait(link:JSONObject){link.remove(RELOCATION_WAIT)}

    private fun shape(b:JSONObject,proof:JSONObject):String? = if(proof.optBoolean("fullBoard"))
        LimbusOrdinaryGuardEvidence.board(b) else LimbusSmartInput.ordinaryChain(b)

    private fun snapshot(f:CruiseFrame,link:JSONObject,control:CruiseControl,board:String,after:Long,first:Long,at:Long)=
        JSONObject().put("board",board).put("after",after).put("capturedElapsed",at).put("generation",f.generation)
            .put("renderedAfter",first).put("epoch",f.raw.optLong("displayEpoch",-1)).put("width",f.width).put("height",f.height)
            .put("privateDisplay",f.raw.optBoolean("privateDisplay")).put("displayFrames",f.raw.optLong("displayFrames"))
            .put("action",link.optInt("action")).put("identity",link.optInt("identity"))
            .put("skill",link.optInt("skill")).put("control",control.id)
            .put("rebound",link.optInt("skill")>0&&link.optInt("control")!=control.id)
            .also{if(link.optInt("unit")!=0)it.put("unit",link.optInt("unit"))}

    private fun same(a:JSONObject,b:JSONObject)=listOf("action","identity","control","skill","picked")
        .all{a.has(it)&&b.has(it)&&a.optInt(it)==b.optInt(it)} &&
        a.optString("stage")=="card"&&b.optString("stage")=="card"&&
        a.optBoolean("quick")==b.optBoolean("quick") && a.optInt("swapTo")==b.optInt("swapTo")

    fun sent(hand:JSONObject,f:CruiseFrame,b:JSONObject,input:JSONObject,now:Long) {
        pin(hand,b,input)
        val prior=hand.optJSONObject(KEY)
        val sameSlot=prior!=null&&listOf("action","identity","unit","skill").all{prior.optInt(it)==input.optInt(it)}
        val corrections=if(sameSlot)prior!!.optInt("corrections") else 0
        val full=LimbusOrdinaryGuardEvidence.board(b)
        val first=if(sameSlot)prior!!.optLong("first",now) else hand.optJSONObject(PLAN)?.optLong("after")?:now
        val action=input.optInt("action")
        val row=rows(b).singleOrNull{it.optInt("action")==action}
        hand.put(KEY,JSONObject(input.toString()).put("generation",f.generation).put("sent",now)
            .put("scope",hand.optString("scope")).put("shape",full?:LimbusSmartInput.ordinaryChain(b)).put("fullBoard",full!=null)
            .put("withoutCurrentTarget",if(full!=null&&action!=0&&input.optInt("skill")>0)
                LimbusOrdinaryGuardEvidence.boardWithoutOneTarget(b,action) else null)
            .put("targetAtSend",row?.optInt("targetAction")).put("first",first).put("corrections",corrections)
            .put("epoch",f.raw.optLong("displayEpoch",-1)).put("width",f.width).put("height",f.height)
            .put("privateDisplay",f.raw.optBoolean("privateDisplay")).put("draws",f.raw.optLong("displayFrames")))
    }

    fun delivered(s:JSONObject,p:JSONObject,r:JSONObject) {
        val hand=s.optJSONObject("smartHand")?:return
        val input=s.optJSONObject("smartInput")?:return
        val requested=p.optJSONObject("smartInput")?:return
        if(input.has("ordinaryGap") && p.optString("purpose")==SmartBattle.PURPOSE &&
            p.optString("id").isNotBlank() && p.optString("id")==r.optString("id") && r.opt("delivered")==true &&
            p.optLong("createdAt")>0 && r.optLong("at")>=p.optLong("createdAt") &&
            p.optLong("generation")==hand.optLong("generation") &&
            hand.optString("scope")=="${p.optInt("pid")}/${p.optInt("battleController")}/${p.optInt("battleRound",-1)}" &&
            p.optInt("control")==input.optInt("control") && input.optString("stage")==requested.optString("stage") &&
            input.optJSONObject("ordinaryGap")?.optString("board")==requested.optJSONObject("ordinaryGap")?.optString("board") &&
            listOf("action","control","identity","skill").all {input.optInt(it)==requested.optInt(it)}) {
            input.put("gapDeliveredAt",r.getLong("at"))
        }
        val proof=hand.optJSONObject(KEY)?:return
        if(p.optString("purpose")!=SmartBattle.PURPOSE||p.optString("id").isBlank()||
            p.optString("id")!=r.optString("id")||r.opt("delivered")!=true||
            r.optLong("at")<=0||r.optLong("at")<p.optLong("createdAt")||
            p.optLong("createdAt")<proof.optLong("sent")||proof.optLong("generation")!=p.optLong("generation")||
            proof.optString("scope")!="${p.optInt("pid")}/${p.optInt("battleController")}/${p.optInt("battleRound",-1)}"||
            p.optInt("control")!=proof.optInt("control")||!same(proof,input)||!same(proof,requested))return
        proof.put("deliveredAt",r.getLong("at"))
    }

    fun check(s:JSONObject,f:CruiseFrame,b:JSONObject,hand:JSONObject,now:Long):Check {
        val proof=hand.optJSONObject(KEY)?:return Check.Blocked
        if(proof.optBoolean("blocked"))return Check.Blocked
        fun paused(reason:String):Check {
            proof.put("blocked",true).put("blockReason",reason)
            return Check.Blocked
        }
        fun waiting(reason:String):Check {
            proof.put("readback",reason);proof.remove("sample")
            return Check.Waiting
        }
        val input=s.optJSONObject("smartInput")?:return paused("intentMissing")
        val link=hand.optJSONArray("links")?.optJSONObject(hand.optInt("linkAt",-1))?:return paused("slotCursorMissing")
        if(proof.optInt("corrections")>=1)return paused("budgetExhausted")
        if(!same(proof,input)||listOf("action","identity","unit","skill").any{link.optInt(it)!=proof.optInt(it)})
            return paused("intentChanged")
        if(!proof.has("deliveredAt"))return paused("deliveryUnproven")
        val delivered=proof.getLong("deliveredAt")
        if(s.has("pending")||b.opt("focused")!=false||b.opt("selectedAll")!=false||
            proof.optString("scope")!=scope(f,b)||
            proof.optLong("epoch",-1)!=f.raw.optLong("displayEpoch",-1)||
            proof.optInt("width")!=f.width||proof.optInt("height")!=f.height||
            proof.optBoolean("privateDisplay")!=f.raw.optBoolean("privateDisplay"))return paused("surfaceOrRoundChanged")
        if((f.raw.optJSONObject("lastUserInput")?.optLong("at")?:-1)>=proof.optLong("first",proof.optLong("sent")))
            return paused("manualInput")
        val age=CruiseWaitClock.elapsed(s,delivered,now)
        if(age>4800)return paused(if(proof.optBoolean("targetProgress"))"targetOnlyTimedOut" else "readbackTimedOut")
        // Wait for two post-UP observations; a duplicate capture or a moving
        // pointer is not evidence that the game ignored the tap.
        val captured=captured(f,now)?:return Check.Waiting.also{proof.remove("sample")}
        val privateDisplay=f.raw.optBoolean("privateDisplay")
        if(f.generation<=proof.optLong("generation")||captured<=delivered||age<1100||
            privateDisplay&&(f.raw.optLong("displayFrames")<=proof.optLong("draws")||f.raw.optLong("displayLastFrameElapsed")<=delivered)) {
            proof.remove("sample");return Check.Waiting
        }
        val row=rows(b).singleOrNull {
            it.optInt("action")==proof.optInt("action")&&it.optInt("identity")==proof.optInt("identity")&&
                it.optInt("unit")==proof.optInt("unit",it.optInt("unit"))
        }?:return waiting("slotUnreadable")
        proof.put("readGeneration",f.generation).put("readPicked",row.optInt("picked",-1))
            .put("readSkill",LimbusSmartInput.pickedOrdinarySkill(row)).put("readTarget",row.optInt("targetAction"))
        val current=shape(b,proof)?:return waiting("handUnreadable")
        if(current!=proof.optString("shape")) {
            // A game target appeared on this exact action after UP, while every
            // other slot is unchanged. That's progress, not a confirmed skill
            // and not an untouched board that may be tapped a second time.
            val target=row.optInt("targetAction")
            if(proof.optInt("skill")>0&&target!=0&&target!=proof.optInt("targetAtSend")&&
                target==proof.optInt("original")&&row.optInt("picked",-1)==0&&
                !row.optBoolean("selectedDefense")&&proof.has("withoutCurrentTarget")&&
                LimbusOrdinaryGuardEvidence.boardWithoutOneTarget(b,proof.optInt("action"))==proof.optString("withoutCurrentTarget")) {
                proof.put("targetProgress",true)
                return waiting("targetOnly")
            }
            return paused("boardChanged")
        }
        if(proof.optBoolean("targetProgress"))return waiting("targetOnly")
        if(!row.optBoolean("playable")||row.optInt("picked",-1)!=0||row.optBoolean("selectedDefense"))return paused("slotNoLongerEmpty")
        val guard=proof.optInt("skill")==0
        val control=if(guard) {
            if(!link.optBoolean("guard")||!row.optBoolean("equipped")||row.optInt("defense")!=proof.optInt("control"))
                return paused("guardControlChanged")
            f.controls.singleOrNull{it.id==proof.optInt("control")&&it.role=="battle_defense_skill"}
        } else if(!link.optBoolean("guard"))attack(f,b,row,proof,proof.optBoolean("fullBoard")) else null
        if(control==null)return waiting("cardNotLocated")
        if(!control.x.isFinite()||!control.y.isFinite()||control.x<0||control.y<0||
            control.x>=f.width||control.y>=f.height)return paused("cardOffScreen")
        val sample=proof.optJSONObject("sample")
        if(sample==null||sample.optInt("control")!=control.id||sample.optDouble("x")!=control.x||sample.optDouble("y")!=control.y) {
            proof.put("sample",JSONObject().put("generation",f.generation).put("captured",captured)
                .put("draws",f.raw.optLong("displayFrames")).put("x",control.x).put("y",control.y)
                .put("board",current).put("control",control.id))
            return Check.Waiting
        }
        if(f.generation<=sample.optLong("generation")||captured-sample.optLong("captured")<200||
            privateDisplay&&(f.raw.optLong("displayFrames")<=sample.optLong("draws")||
                f.raw.optLong("displayLastFrameElapsed")<=sample.optLong("captured")))return Check.Waiting
        proof.put("corrections",1)
        proof.put("correction",snapshot(f,proof,control,current,proof.optLong("first",proof.getLong("sent")),
            sample.getLong("captured"),captured).put("deliveredAt",delivered).put("fullBoard",proof.optBoolean("fullBoard")))
        return Check.Ready
    }

    fun correction(hand:JSONObject):JSONObject = JSONObject(hand.getJSONObject(KEY).getJSONObject("correction").toString())

    /** A tap can close the gap with the other card. Treat that as a new
     * selection, not a missing link and not a failed guard. All other slots
     * (including targets) must still be exactly as they were before the tap. */
    fun reconcileAttack(s:JSONObject,hand:JSONObject,f:CruiseFrame,b:JSONObject,now:Long):CruiseDefense.Decision? {
        val proof=hand.optJSONObject(KEY)?:return null
        if(proof.optInt("skill")<=0 || proof.optBoolean("blocked") || s.has("pending") ||
            b.opt("focused")!=false || !b.has("selectedAll") || b.optBoolean("guardDrawing"))return null
        val action=proof.optInt("action")
        val slots=rows(b)
        val row=slots.singleOrNull{it.optInt("action")==action}?:return null
        val picked=row.optInt("picked")
        val actual=LimbusSmartInput.pickedOrdinarySkill(row)
        if(actual<=0 || actual==proof.optInt("skill") || row.optBoolean("equipped") ||
            com.lody.virtual.client.automation.LimbusBattleSlots.selectedEgo(b,row)!=null) {
            proof.remove("swapSample")
            return null
        }
        val position=slots.indexOf(row)+1
        fun hold(text:String):CruiseDefense.Decision {
            if(!proof.has("swapSince"))proof.put("swapSince",now)
            val expired=CruiseWaitClock.elapsed(s,proof.getLong("swapSince"),now)>=4500
            if(expired)s.put("status","paused")
            s.put("label",if(expired)"第${position}槽技能未换回，已保留连线" else text)
            return CruiseDefense.Decision(true)
        }
        // This was an actual replacement, never reapply it or re-select the team.
        if(proof.has("fromSkill"))return hold("正在确认第${position}槽技能")
        val gap=proof.optJSONObject("ordinaryGap")?:return null
        val delivered=proof.optLong("deliveredAt")
        val link=hand.optJSONArray("links")?.optJSONObject(hand.optInt("linkAt",-1))?:return null
        val expected=hand.optJSONObject(PINNED)?.optJSONObject(action.toString())?:return null
        if(delivered<=0 || proof.optInt("corrections")!=0 || proof.optInt("picked",-1)!=0 ||
            !proof.optBoolean("fullBoard") || gap.optString("board")!=proof.optString("shape") ||
            proof.optString("scope")!=scope(f,b) || proof.optInt("targetAtSend")!=0 ||
            !row.optBoolean("playable") || row.optBoolean("unableToAct") || link.optBoolean("guard") ||
            listOf("action","identity","unit","skill").any { key->proof.optInt(key)==0 ||
                proof.optInt(key)!=link.optInt(key) || proof.optInt(key)!=expected.optInt(key) ||
                key!="skill" && row.optInt(key)!=proof.optInt(key) } ||
            SmartPlanner.rows(row.optJSONArray("hand")).count{it.optInt("id")==picked&&it.optInt("skill")==actual}!=1)
            return null
        val at=captured(f,now)
        val label="核对第${position}槽技能"
        fun resample():CruiseDefense.Decision { proof.remove("swapSample");return hold(label) }
        val plan=planCurrent(hand,f,b)?:return resample()
        val after=plan.optLong("after")
        if(at==null || at<=delivered || after<=0 || after!=proof.optLong("first") ||
            f.generation<=proof.optLong("generation") ||
            proof.optInt("original")!=0 && proof.optInt("original")!=row.optInt("targetAction"))return resample()
        val before=JSONObject(b,arrayOf("focused","tactics","defenseComplete","slotCount","ego"))
        before.put("defenseSlots",org.json.JSONArray(slots.map {
            if(it!==row)it else JSONObject(row, row.keys().asSequence().toList().toTypedArray()).put("picked",0).put("targetAction",0)
        }))
        if(LimbusOrdinaryGuardEvidence.board(before)!=proof.optString("shape"))return resample()
        val control=attack(f,b,row,link,true)?.takeIf{it.id!=picked}?:return resample()
        val source=f.controls.singleOrNull { it.id==picked && it.role in setOf("battle_smart_skill","battle_ego_slot") }
            ?:return resample()
        val board=LimbusOrdinaryGuardEvidence.board(b)?:return resample()
        val sample=proof.optJSONObject("swapSample")
        val first=sample?.optLong("captured")?:0
        val raw=f.raw
        if(sample==null || sample.optString("board")!=board || sample.optInt("control")!=control.id ||
            sample.optDouble("x")!=control.x || sample.optDouble("y")!=control.y ||
            sample.optDouble("startX")!=source.x || sample.optDouble("startY")!=source.y ||
            sample.opt("complete")!=b.opt("selectedAll") || at-first !in 0..1600) {
            proof.put("swapSample",JSONObject().put("board",board).put("control",control.id)
                .put("x",control.x).put("y",control.y).put("generation",f.generation).put("captured",at)
                .put("startX",source.x).put("startY",source.y)
                .put("draws",raw.optLong("displayFrames")).put("complete",b.getBoolean("selectedAll")))
            return hold(label)
        }
        if(f.generation<=sample.optLong("generation") || at-first<200 ||
            raw.optBoolean("privateDisplay") && (raw.optLong("displayFrames")<=sample.optLong("draws") ||
                raw.optLong("displayLastFrameElapsed")<=first))return hold(label)
        val swap=snapshot(f,link,control,board,after,first,at).put("deliveredAt",delivered)
            .put("fullBoard",true).put("complete",b.getBoolean("selectedAll")).put("picked",picked).put("fromSkill",actual)
        val input=JSONObject().put("action",action).put("identity",row.getInt("identity")).put("unit",row.getInt("unit"))
            .put("skill",link.getInt("skill")).put("control",control.id).put("fromSkill",actual).put("picked",picked)
            .put("target",0).put("stage","card").put("quick",false).put("ordinaryLinkAfter",after).put("ordinaryCorrection",swap)
        // In a folded, completed chain the selected card covers the drawer.
        // Begin on that exact live selection and slide within its own pair.
        val slide=b.optBoolean("selectedAll") && kotlin.math.abs(source.y-control.y)>=f.height*.02
        if(slide)input.put("swapTo",control.id).put("control",source.id)
        proof.put("corrections",1)
        hand.put("since",now).put("generation",f.generation)
        hand.remove("guardFinalSince")
        sent(hand,f,b,input,now)
        s.put("smartInput",input).put("phaseSince",now).put("label","换回第${position}槽技能")
        return CruiseDefense.Decision(true,CruiseBattle.Action(if(slide)source else control,SmartBattle.PURPOSE))
    }

    /** A manual re-chain can replace a confirmed guard with an attack. Only an
     * explicit Continue can accept that newly filled board as the starting point.
     * Keep current attacks, require the same real slots and reapply missing guards once. */
    fun armGuardReview(s: JSONObject, f: CruiseFrame, now: Long) {
        val hand = s.optJSONObject("smartHand") ?: return
        val proof = hand.optJSONObject(KEY) ?: return
        val last = s.optJSONObject("lastInput") ?: return
        val manual = f.raw.optJSONObject("lastUserInput")?.optLong("at") ?: return
        val battle = f.raw.optJSONObject("battle") ?: return
        val plan = hand.optJSONObject(PLAN) ?: return
        if (hand.has("guardReviewUsed") || hand.optBoolean("focused",true) || hand.optBoolean("partial") ||
            hand.optInt("orders") != 0 || hand.has("stage") || hand.has("preparing") ||
            s.has("pending") || s.has("egoIntent") || s.has(HelmBough.INTENT) || s.has(CruiseBattleReceipt.KEY) ||
            proof.has("deliveredAt") || proof.optInt("skill")<=0 || proof.has("ordinaryCorrection") ||
            last.opt("attempted")!=false || last.opt("delivered")!=false ||
            last.optString("purpose")!="battle_smart" || last.optString("reason")!="occluded" ||
            last.optInt("pid")!=f.pid || last.optLong("generation")!=proof.optLong("generation") ||
            manual<=last.optLong("at") || manual>=now || scope(f,battle)!=plan.optString("scope") ||
            topology(battle)!=plan.optString("order") || f.raw.optLong("displayEpoch",-1)!=plan.optLong("epoch",-2) ||
            battle.opt("selectedAll")!=true || battle.opt("focused")!=false) return
        val moves = SmartPlanner.rows(hand.optJSONArray("moves"))
        if (moves.isEmpty() || moves.size!=hand.optInt("at") || moves.size!=hand.optInt("verified") ||
            moves.any { !it.optBoolean("guard") || it.optBoolean("repair") || it.optBoolean("restoring") ||
                it.has("ruleTier") || it.optInt("linkedDefense")==0 || OrdinaryGuardTransaction.blocked(it) ||
                OrdinaryGuardTransaction.recoveryPending(it) }) return
        val board = LimbusOrdinaryGuardEvidence.board(battle) ?: return
        hand.put("guardReview",JSONObject().put("board",board).put("at",now).put("manual",manual).put("generation",f.generation))
    }

    fun reviewGuards(s: JSONObject, hand: JSONObject, f: CruiseFrame, b: JSONObject, now: Long) {
        val review = hand.optJSONObject("guardReview") ?: return
        if (f.generation<=review.optLong("generation")) return
        hand.remove("guardReview")
        val plan = hand.optJSONObject(PLAN) ?: return
        if (now - review.optLong("at") !in 0..10000L || captured(f,now)==null ||
            f.raw.optLong("capturedElapsed")<=review.optLong("at") ||
            f.raw.optJSONObject("lastUserInput")?.optLong("at")!=review.optLong("manual") ||
            b.opt("focused")!=false || b.opt("selectedAll")!=true || b.opt("guardDrawing")==true ||
            s.has("pending") || s.has("egoIntent") || b.optJSONObject("ego")?.optBoolean("open")==true ||
            f.raw.optLong("displayEpoch",-1)!=plan.optLong("epoch",-2) || f.width!=plan.optInt("width") ||
            f.height!=plan.optInt("height") || f.raw.optBoolean("privateDisplay")!=plan.optBoolean("privateDisplay") ||
            plan.optString("scope")!=scope(f,b) || topology(b)!=plan.optString("order") ||
            LimbusOrdinaryGuardEvidence.board(b)!=review.optString("board")) return
        val slots=rows(b)
        val links=SmartPlanner.rows(hand.optJSONArray("links"))
        if (links.size!=slots.size || links.distinctBy { it.optInt("action") }.size!=links.size) return
        val updated=org.json.JSONArray()
        for (link in links) {
            if (link.optBoolean("ordered")) return
            val row=slots.singleOrNull { it.optInt("action")==link.optInt("action") &&
                it.optInt("unit")==link.optInt("unit") && it.optInt("identity")==link.optInt("identity") } ?: return
            val copy=JSONObject(link.toString())
            if (!link.optBoolean("guard")) {
                val skill=LimbusSmartInput.pickedOrdinarySkill(row)
                if (skill<=0 || row.optBoolean("selectedDefense") || row.optBoolean("equipped") ||
                    f.controls.singleOrNull { it.id==row.optInt("picked") }?.role!="battle_smart_skill") return
                copy.put("skill",skill).put("control",row.optInt("picked"))
            }
            for (key in listOf("repairTouched","switched","coverConfirmed","coverControl","coverSkill","coveredAt",RELOCATION_WAIT))
                copy.remove(key)
            updated.put(copy)
        }
        for (key in listOf(KEY,PINNED,GAP,RELOCATION,"skip","retryLink","linkAt","linkRetries","gapSince","guardAudit","guardFinalSince"))
            hand.remove(key)
        s.remove("smartInput")
        hand.put("links",updated).put("guardReviewUsed",true).put("since",now).put("generation",f.generation)
        seed(hand,f,b,now)
    }

    fun preserve(hand:JSONObject)=ownsPlan(hand)||active(hand)

    fun rejected(hand:JSONObject,input:JSONObject?):Boolean {
        if(input==null||!input.has("ordinaryCorrection")&&!input.has("ordinaryRelocation"))return false
        // The correction is the last permitted attempt. A pre-DOWN rejection
        // cannot route it into the older alternate-card or retry-link paths.
        hand.optJSONObject(KEY)?.put("blocked",true)?.put("blockReason","guestRejected")
        hand.put("skip",true)
        return true
    }
}
