package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusSmartInput
import com.lody.virtual.client.automation.LimbusSpiderProof
import org.json.JSONArray
import org.json.JSONObject

/** Reconcile each replace with the next rendered hand, not with the touch receipt.
 * One command at a time. Repeated input can toggle a selected card off. */
internal object SmartBattle {
    const val PURPOSE="battle_smart"
    private const val KEY="smartHand"
    private const val ORDER_CARD_RETRY="orderCardRetry"
    private const val ORDER_CARD_MISS_LIMIT=4

    private fun rows(o:JSONObject,key:String)=SmartPlanner.rows(o.optJSONArray(key))
    private fun scope(f:CruiseFrame,b:JSONObject)=listOf(f.pid,b.optInt("controllerId"),b.optInt("round")).joinToString("/")
    // Serialize live changes behind in-flight controls. Never replace an E.G.O
    // intent or replay commands from an already submitted turn.
    fun applyChange(s:JSONObject) {
        val change=s.optJSONObject("smartNext")?:return
        if(s.has("pending")||s.has("egoIntent")||s.has(HelmBough.INTENT)||s.has(CruiseBattleReceipt.KEY)||s.has("smartInput"))return
        finished(s)
        s.put("battleOptions",explicit(s).copy(smart=SmartPolicy.parse(change)).json())
        s.remove("smartNext");HelmFloor.forget(s)
    }
    fun finished(s:JSONObject) {
        clear(s)
        s.remove("boughFreePick")
        s.remove(ThrillTempo.KEY)
        if(s.has("smartGenerated")) {
            s.put("battleOptions",explicit(s).json())
            s.remove("smartGenerated")
        }
    }
    fun enabled(s:JSONObject)=s.optJSONObject("battleOptions")?.optJSONObject("smart")?.optBoolean("enabled")==true
    // A result can be visible for several frames before Unity destroys the controller.
    fun atResult(f:CruiseFrame)=CruiseDefeat.present(f)||
        CruisePlanRunner.data(f,"MainUI.BattleResultUIPanel").isNotEmpty()
    fun canStart(f:CruiseFrame)=f.raw.optJSONObject("battle")?.optBoolean("active")==true&&!atResult(f)
    fun isBattle(f:CruiseFrame):Boolean {
        if(atResult(f))return false
        val b=f.raw.optJSONObject("battle")?:return false
        return b.optBoolean("active")||b.optInt("egoAnimation")!=0||CruiseBattle.outro(f)!=null||
            b.optJSONObject("ego")?.optBoolean("open")==true
    }
    fun standby(s:JSONObject,f:CruiseFrame,now:Long) {
        val exit=atResult(f)||
            f.controls.any{it.path.contains("MirrorDungeonNodeUI")||it.path.endsWith("/[Button]StartBattle")}
        if(!exit) {
            if(!s.has("smartAbsent"))s.put("smartAbsent",now)
            if(f.controls.isEmpty()||f.controls.any{it.path.contains("BattleUI",true)}||
                now-s.optLong("smartAbsent")<3500)return
        }
        if (s.opt("smartOnly") != true || s.has("plan") || s.has("pending") || s.optString("status") == "paused") return
        StandaloneHelm.retire(s)
        s.put("smartBetweenBattles",true).put("status","waiting").put("label","等待下一场战斗")
    }
    fun clear(s:JSONObject) {
        s.remove(KEY);s.remove("smartInput");s.remove("smartReading");BattleSlotTopology.clear(s)
    }
    fun resumed(s:JSONObject,now:Long) {
        val hand=s.optJSONObject(KEY)?:return
        hand.remove("waitingSince")
        OrdinaryLink.forgetSample(hand)
        hand.put("resumedAt",now)
        // Continue grants a new readback window, never another input or retry.
        for(key in listOf("guardFinalSince","guardAudit","focusWait"))if(hand.has(key))hand.put(key,now)
        hand.optJSONObject(ORDER_CARD_RETRY)?.put("waitSince",now)
        rows(hand,"moves").forEach { move ->
            for(key in listOf("targetReadSince","controlsSince"))if(move.has(key))move.put(key,now)
        }
    }
    private fun matchOrderCard(a:JSONObject,b:JSONObject)=
        listOf("action","identity","skill").all{a.optInt(it)!=0 && a.optInt(it)==b.optInt(it)}

    private fun retryOrdinaryOrder(hand:JSONObject,order:JSONObject,input:JSONObject,p:JSONObject,r:JSONObject):Boolean {
        val move=hand.optJSONArray("moves")?.optJSONObject(hand.optInt("at",-1))?:return false
        val requested=p.optJSONObject("smartInput")?:return false
        val sent=p.optLong("createdAt")
        val rejected=r.optLong("at")
        if(hand.optBoolean("focused",true) || !move.optBoolean("ordered") || p.optString("id").isBlank() ||
            input.optInt("slotEnd")!=0 || p.optInt("slotEnd")!=0 || input.optInt("fromSkill")<=0 ||
            input.optInt("picked")==0 || input.optInt("control")==0 || p.optInt("control")!=input.optInt("control") ||
            sent<=0 || rejected<sent || p.optLong("generation")!=hand.optLong("generation") ||
            hand.optString("scope")!="${p.optInt("pid")}/${p.optInt("battleController")}/${p.optInt("battleRound",-1)}" ||
            !matchOrderCard(move,input) || !matchOrderCard(requested,input) || requested.optString("stage")!="card" ||
            listOf("control","picked","fromSkill").any{requested.optInt(it)!=input.optInt(it)})return false
        val misses=(order.optInt("preDownRejects")+1).coerceIn(1,ORDER_CARD_MISS_LIMIT)
        order.put("preDownRejects",misses)
        hand.put(ORDER_CARD_RETRY,JSONObject().put("action",input.optInt("action")).put("identity",input.optInt("identity"))
            .put("skill",input.optInt("skill")).put("fromSkill",input.optInt("fromSkill")).put("sent",sent)
            .put("rejected",rejected).put("waitSince",rejected).put("generation",p.optLong("generation"))
            .put("epoch",p.optLong("displayEpoch",-1)).put("misses",misses))
        hand.remove("retry");hand.remove("skip")
        return true
    }

    // A pause can revoke the queued input before DOWN. A new session alone
    // never authorizes a retry. Bind the negative receipt to this exact move.
    private fun interruptedPortrait(hand:JSONObject,input:JSONObject,p:JSONObject,r:JSONObject):Boolean {
        val sent=p.optJSONObject("smartInput")?:return false
        val scope="${p.optInt("pid")}/${p.optInt("battleController")}/${p.optInt("battleRound")}"
        val expired=r.optString("reason")=="expired" && p.optLong("expires")>p.optLong("createdAt") &&
            r.optLong("at")>=p.optLong("expires")
        return (r.optString("reason")=="session_or_frame_changed" || expired) && r.opt("attempted")==false &&
            r.opt("delivered")==false && p.optString("id").isNotBlank() && p.optLong("createdAt")>0 &&
            r.optLong("at")>=p.optLong("createdAt") && p.optLong("generation")>0 &&
            p.optLong("generation")==hand.optLong("generation") && p.optLong("displayEpoch",-1)>=0 &&
            hand.opt("focused")==false && !hand.optBoolean("prepared") &&
            hand.optString("scope")==scope && hand.optString("slotScope")==scope &&
            p.optInt("battleWave",-1)>=0 && p.optInt("battleWave")==hand.optInt("slotWave",-1) &&
            p.optString("slotTopology").isNotBlank() && p.optString("slotTopology")==hand.optString("slotTopology") &&
            sent.optString("stage")=="open" && sent.optInt("skill",-1)==0 && input.optInt("skill",-1)==0 &&
            p.optInt("control")==input.optInt("control") &&
            listOf("action","identity","control","picked").all{input.optInt(it)!=0 && input.optInt(it)==sent.optInt(it)}
    }

    fun rejected(s:JSONObject,p:JSONObject,r:JSONObject):Boolean {
        if(InterruptedLink.record(s,p,r))return true
        if(p.optString("purpose")!=PURPOSE||p.optString("id")!=r.optString("id")||r.optBoolean("delivered")||
            !r.has("attempted")||r.optBoolean("attempted"))return false
        val hand=s.optJSONObject(KEY)?:return false
        if(OrdinaryGuardTransaction.rejected(s,hand,p))return true
        if(p.optJSONObject("smartInput")?.has("guardBoard")==true) {
            s.put("status","paused").put("label","守备栏已变化，已保留原选招")
            return true
        }
        // Link repair runs after the last move, so the ordinary card retry cursor
        // cannot see it. Re-arm only this verified, never-delivered link.
        val index=hand.optInt("linkAt",-1)
        val link=hand.optJSONArray("links")?.optJSONObject(index)
        val input=s.optJSONObject("smartInput")
        if(OrdinaryLink.rejected(hand,input))return true
        val transient=r.optString("reason") in setOf("occluded","target_missing","target_unlocated",
            "target_disabled","battle_hand_changed","hit_test_pending","capture_incomplete","skill_slot_changed")
        if(input?.optBoolean("pairPicker")==true)return transient && FocusedPicker.rejected(hand,input,p)
        if(transient && input?.optBoolean("focusSwap")==true) {
            val move=hand.optJSONArray("moves")?.optJSONObject(hand.optInt("at"))?:return false
            if(move.optInt("action")!=input.optInt("action")||move.optInt("control")!=p.optInt("control")||
                input.optInt("slotEnd")!=p.optInt("slotEnd")||move.optBoolean("splitOnly"))return false
            // Neither end was touched. Let the existing, camera-aware split
            // path reacquire the exact live card and target once.
            move.put("splitOnly",true)
            hand.put("retry",true).put("retryAt",hand.optInt("at"))
            return true
        }
        if (input?.optBoolean("repairLink")==true && transient) {
            // Nothing reached DOWN. Re-resolve the pair once, never replay a delivered gesture.
            val key=input.optInt("action").toString()
            val attempts=hand.optJSONObject("pairAttempts") ?: return false
            if (attempts.optInt(key)!=1 || p.optInt("slotEnd")!=input.optInt("slotEnd") ||
                p.optInt("control")!=input.optInt("control")) return false
            attempts.put(key,-1)
            s.remove("smartInput")
            return true
        }
        if(input?.optBoolean("guardPair")==true && transient) {
            val move=hand.optJSONArray("moves")?.optJSONObject(hand.optInt("at")) ?: return false
            if(input.optInt("action")!=move.optInt("action") || input.optInt("control")!=p.optInt("control") ||
                input.optInt("slotEnd")!=p.optInt("slotEnd") || !move.optBoolean("guard"))return false
            // No DOWN: the enemy may only become hittable after opening the card.
            // Use the split path once, not a series of drags at the former position.
            move.put("splitOnly",true)
            hand.remove("stage");s.remove("smartInput")
            return true
        }
        if(OrdinaryGuard.rejected(hand,input,transient,p,r))return true
        if(transient && input?.optString("stage")=="card" && input.optInt("skill")>0 && hand.optInt("orders")>0) {
            val order=rows(hand,"links").singleOrNull { it.optBoolean("ordered") &&
                it.optInt("action")==input.optInt("action") && it.optInt("identity")==input.optInt("identity") &&
                it.optInt("skill")==input.optInt("skill") }
            // Before DOWN nothing was delivered. Do not spend the second touch
            // on the same unavailable pair if the target only appears on opening.
            if(order!=null) {
                // A pre-DOWN input is not a failed selection. An explicit
                // ordinary order owns its slot until the same card can be
                // re-bound in a fresh hand (or its bounded window ends).
                val sameOrdinaryCard=!hand.optBoolean("focused",true)&&input.has("fromSkill")
                if(sameOrdinaryCard&&!retryOrdinaryOrder(hand,order,input,p,r))return false
                order.put("sends",(order.optInt("sends")-1).coerceAtLeast(0))
                if(sameOrdinaryCard)return true
                if(input.optInt("slotEnd")!=0)order.put("openFirst",true)
            }
        }
        if(transient && link!=null && input!=null &&
            input.optString("stage")=="card" && input.optInt("picked",-1)==0 &&
            listOf("action","identity","control").all { link.optInt(it)!=0 && link.optInt(it)==input.optInt(it) } &&
            link.optInt("skill",-1)==input.optInt("skill",-2)) {
            // Keep a single retry budget per slot, including a change of card.
            val retries=hand.optInt("linkRetries")
            OrdinaryLink.rejectedFiller(hand,link,r,retries)
            if(retries<2) {
                hand.put("retryLink",true).put("linkRetries",retries+1)
            } else hand.put("skip",true)
            return true
        }
        if(r.optString("reason")=="occluded" && input?.optString("stage")=="card" &&
            input.optInt("skill",-1)==0 && input.optInt("picked",-1)==0) {
            hand.optJSONArray("moves")?.optJSONObject(hand.optInt("at"))?.takeIf {
                it.optBoolean("guard") && it.optInt("action")==input.optInt("action") &&
                    it.optInt("identity")==input.optInt("identity")
            }?.put("blockedDefense",input.optInt("control"))
        }
        // A card drawer can replace its target before DOWN. Only re-resolve
        // an unattempted step, once, and require the same live action below.
        if(input?.optString("stage")=="open" && hand.has("preparing")) {
            val step=hand.optJSONArray("moves")?.optJSONObject(hand.optInt("preparing",-1))
            if(step!=null && step.optInt("action")==input.optInt("action") &&
                step.optInt("identity")==input.optInt("identity") && !step.optBoolean("openRetried") &&
                (transient || step.optBoolean("guard") && step.optBoolean("opened") &&
                    interruptedPortrait(hand,input,p,r))) {
                if(transient)step.remove("opened")
                else step.put("portraitRejectedAt",r.getLong("at")).put("portraitPick",input.getInt("picked"))
                step.put("openRetried",true)
                hand.put("skip",true)
                return true
            }
        }
        if(transient && hand.optString("stage") in setOf("card","open","target") &&
            hand.optInt("retryAt",-1)!=hand.optInt("at")) {
            // The *undelivered* center hit may coincide with the skill drawer moving.
            // Only try a fresh hit on the same slot, never replay an attempted touch.
            // Leave a pending target linked to the existing defense. Reopening
            // that portrait could undo the guard while its enemy is rebinding.
            if(hand.optString("stage")=="open")
                hand.optJSONArray("moves")?.optJSONObject(hand.optInt("at"))?.remove("opened")
            hand.put("retryAt",hand.optInt("at")).put("retry",true)
        } else hand.put("skip",true)
        return true
    }

    // A fixed guard has already had first refusal. A playable explicit E.G.O
    // owns one action, not every additional speed slot of that sinner.
    internal fun reserved(s:JSONObject,f:CruiseFrame,b:JSONObject):Set<Int> {
        val ego=b.optJSONObject("ego")?:return emptySet()
        val rules=explicit(s).egoRules
        if(rules.isEmpty())return emptySet()
        val round=b.optInt("round")
        val scope=CruiseEgo.scope(s,f.pid,b.optInt("controllerId"))
        val ledger=s.optJSONObject("egoLedger")?.takeIf{it.optString("scope")==scope&&it.optInt("round")<=round}
        val focused=ego.takeIf{it.optBoolean("encounterKnown")}?.optBoolean("focused")
        val theme=ego.takeIf{it.has("theme")&&!SmartVenue.Outside.accepts(b)}?.optInt("theme")
        val held=mutableMapOf<Int,Int>()
        for((i,rule) in rules.withIndex()) {
            val key=i.toString()
            if(rule.identity in held||!rule.matches(round,theme,focused,ledger?.optJSONObject("deferred")?.optBoolean(key)==true)||
                (ledger?.optJSONObject("uses")?.optInt(key)?:0)>=rule.maxUses)continue
            if(HelmHollow.skipRepeat(s,b,rule,ledger?.optJSONObject("uses")?.optInt(key)?:0))continue
            val slot=HelmHollow.ordered(s,f,rule,rows(ego,"slots")).firstOrNull{row->
                row.optInt("identity")==rule.identity&&row.optInt("action")!=0&&row.optInt("selected")==0&&
                    !com.lody.virtual.client.automation.LimbusEgoInput.isForcedSlot(row)&&
                    CruiseEgo.usable(rows(row,"candidates").singleOrNull{it.optInt("id")==rule.ego},rule)
            }?:continue
            held[rule.identity]=slot.getInt("action")
        }
        return held.values.toSet()
    }

    private fun queue(s:JSONObject,f:CruiseFrame,b:JSONObject,p:SmartPolicy,now:Long,recovery:JSONObject?=null):JSONObject {
        // Unity pools action views. Its backing list may have a different order than
        // the chain (especially at equal speed). Never edit to the left of an earlier edit.
        val raw=rows(b,"defenseSlots")
        // A card's vertical position is read only to tell top from bottom.
        // Match both live controls by ID, never use the order of a pooled list.
        for(row in raw)if(row.optInt("identity")==11018){
            row.remove("frontSkill")
            val cards=rows(row,"hand")
            val positions=cards.mapNotNull{card->
                f.controls.singleOrNull{it.id==card.optInt("id")&&it.role in setOf("battle_smart_skill","battle_ego_slot")}
                    ?.let{it.y to it.id}
            }
            if(cards.size==2&&positions.size==2&&kotlin.math.abs(positions[0].first-positions[1].first)>1.0)
                row.put("frontSkill",positions.maxBy{it.first}.second)
        }
        val portraits=f.controls.filter{it.role=="battle_defense_portrait"}.groupBy{it.id}
        val located=raw.mapNotNull{slot->
            portraits[slot.optInt("portrait")]?.singleOrNull()?.x?.let{it to slot}
        }
        // Proven inactive slots have no portrait control. They still belong to
        // the deployment, but cannot affect the live left-to-right input order.
        val inactive=raw.filter{it.optBoolean("unableToAct")}
        val visual=if(located.size+inactive.size==raw.size&&located.distinctBy{it.first}.size==located.size)
            located.sortedBy{it.first}.map{it.second}+inactive else null
        val held=if(p.scripted)emptySet() else reserved(s,f,b)
        val orders=mutableMapOf<Int,SmartPlanner.Pick>()
        var helpers=emptyList<JSONObject>()
        var minWin=0
        val videoRules=p.rules.filter{p.enabled&&it.enabled&&it.family==SmartFamily.Spider&&it.spiderVideo}
        val spiderRule=videoRules.singleOrNull()
        val videoOrder=visual?:if(spiderRule!=null&&!b.optBoolean("focused"))SpiderVideoHelm.visualOrder(f,raw)else null
        val spider=if(p.scripted)null else SpiderVideoHelm.initialProof(b,videoOrder,spiderRule,held)
        val moves=when {
            p.scripted->guardSlots(p,visual?:raw).filterNot{it.optBoolean("selectedDefense")}.map{
                SmartPlanner.Pick(it.getInt("action"),it.getInt("identity"),guard=true,source=p.guardLabel(),requireGuard=true)
            }
            spider!=null->spider.moves.also{list->list.filterNot{it.guard}.forEach{orders[it.action]=it}}
            else-> {
                // An explicitly enabled video rule may not fall back to an unverified
                // ally sacrifice when its formation/encounter inputs are missing.
                val other=if(videoRules.isEmpty())p else p.copy(rules=p.rules.filterNot{it.family==SmartFamily.Spider})
                SmartPlanner.plan(b,other,visual,held,orders) { eligible,threshold->
                    helpers=eligible
                    minWin=threshold
                }.filterNot{it.action in held}
            }
        }
        val slots=((if(spider!=null)videoOrder else visual)?:raw).associateBy{it.optInt("action")}
        val plan=JSONArray()
        val desired=moves.associateBy{it.action}
        val last=slots.keys.indexOfLast{it in desired}
        for((i,row) in slots.values.withIndex()) {
            val action=row.getInt("action")
            val m=desired[action]?:run {
                // In ordinary fights changing slot N can clear every slot to its
                // right, including guards that were selected before planning.
                // Keep their intent, but only tap if the live selection disappears.
                if(b.optBoolean("focused")||plan.length()==0||action in held)null
                else if(row.optBoolean("selectedDefense")&&row.optBoolean("playable"))
                    SmartPlanner.Pick(action,row.optInt("identity"),guard=true,source="恢复守备连线")
                else if(i>=last)null
                else rows(row,"hand").singleOrNull{it.optInt("id")==row.optInt("picked")}?.let{
                    SmartPlanner.Pick(action,row.optInt("identity"),it.optInt("skill"),source="补齐技能链",control=it.optInt("id"))
                }
            }?:continue
            plan.put(JSONObject().put("action",m.action).put("identity",m.identity).put("skill",m.skill)
                .put("control",m.control).put("guard",m.guard).put("source",m.source)
                .put("unit",row.optInt("unit"))
                .put("ordered",action in orders).put("requireGuard",m.requireGuard)
                .put("preferred",m.target).put("cover",m.cover).put("original",row.optInt("targetAction")).apply {
                    if(m.guardOn>0) {
                        val original=rows(row,"hand").singleOrNull{it.optInt("id")==row.optInt("picked")}
                        put("ruleTier",m.guardOn.takeIf{it in 1..3}?:0)
                        put("ruleHand",m.guardIfInHand)
                        put("priorTier",original?.optInt("tier")?:0)
                    }
                    if(m.guard && m.target==0 && !f.raw.optBoolean("truncated") && !f.raw.optBoolean("touchActive") &&
                        !f.raw.optBoolean("displayTransition")) {
                        val shared=FocusedGuard.sharedTarget(b,slots.values,row)
                        if(shared!=0)put("sharedGuardTarget",shared)
                    }
                })
        }
        // Keep the original attack and its enemy action together. Re-running P to
        // repair a focused selection would also replace already equipped guards.
        val links=JSONArray()
        if(moves.isNotEmpty()||orders.isNotEmpty())for(row in slots.values) {
            val action=row.optInt("action")
            // An attack saved before a scheduled guard is never a valid fallback
            // for that slot. It would break the very chain we are repairing.
            val link=JSONObject().put("action",action).put("identity",row.optInt("identity")).put("unit",row.optInt("unit"))
            if(desired[action]?.guard==true || row.optBoolean("selectedDefense")) {
                // A guard selected before planning may not have a move step.
                // Preserve its exact live provenance, not a guessed replacement.
                if(row.optBoolean("selectedDefense")&&row.optInt("defense")!=0)
                    link.put("linkedDefense",row.optInt("defense"))
                if(!b.optBoolean("focused"))links.put(link.put("guard",true).put("skill",0))
                continue
            }
            val order=orders[action]
            if(order!=null) {
                links.put(link.put("ordered",true).put("skill",order.skill).put("control",order.control)
                    .put("preferred",order.target).put("original",row.optInt("targetAction")))
                continue
            }
            if(b.optBoolean("focused")&&(action in held || action in desired))continue
            val cards=rows(row,"hand")
            val picked=cards.singleOrNull{it.optInt("id")==row.optInt("picked")}?:continue
            links.put(link.put("control",picked.getInt("id")).put("skill",picked.getInt("skill"))
                .put("original",row.optInt("targetAction")))
        }
        val summary=if(p.scripted)"guard slots="+raw.size+" moves="+moves.size else {
            val enemies=raw.flatMap(SmartEncounter::incoming)
            val cards=raw.flatMap{rows(it,"hand")}
            val samples=cards+enemies
            val received="stage="+b.optString("stageType","unknown")+" count="+b.optInt("enemyCount")+
                " waves="+b.optInt("waves")+" gear="+raw.count{it.has("egos")}+" seen="+enemies.size+" graded="+samples.count{it.has("grades")}+"/"+samples.size+
                " signed="+samples.count{it.has("scales")}+" defense="+raw.count{it.has("guardCard")}+
                " duel="+enemies.count{it.has("duel")}+" mutual="+enemies.count{it.optBoolean("clashing")}+
                " green="+enemies.count(CruiseSmartClash::green)+" red="+enemies.count(CruiseSmartClash::red)+
                " resist="+samples.count{it.has("physicalResist")}+" aid="+moves.count{it.cover}
            val book=SmartSkillBook.current
            val hints=cards.map{it.optInt("skill")}.filter{it in 1010101..1129999}
                .filter{book.skills[it]?.unknown==true||SmartSkillBook.newer(it/100)&&!book.skills.containsKey(it)}
                .distinct().take(8)
            runCatching{com.example.limbuszhcn.PersistentDiagnosticLog.info("BybusCruise",
                "Helm read "+received+" book="+book.skills.size+
                    HelmMapping.receipt(b,raw,moves.count{it.source.startsWith("映射 · ")})+
                    (if(SmartVenue.Mapping.accepts(b)) {
                        val live=b.optJSONObject("ego")?.let{rows(it,"slots")}.orEmpty().flatMap{rows(it,"candidates")}
                        val awake=live.mapNotNull{it.optJSONObject("awakening")}
                        " auto="+s.optInt("smartGenerated")+" ready="+awake.count{it.optBoolean("available")}+
                            " rolls="+awake.count{it.has("roll")}+" wounded="+raw.count{
                                it.optInt("maxHp")>0&&it.optInt("hp")*4L<it.optInt("maxHp")*3L}+
                            " pressure="+raw.count{ally->rows(ally,"effects").any{it.optString("key")=="Laceration"&&it.optInt("stack")>=8}}
                    }else "")+
                    " joint="+moves.count{it.source==SmartFamily.Allies.title}+
                    " unmodeled="+hints.joinToString(","))}
            received
        }
        return JSONObject().put("scope",scope(f,b)).put("focused",b.optBoolean("focused")).put("links",links).put("orders",orders.size).put("moves",plan).put("observation",summary).put("at",0)
            .also {
                BattleSlotTopology.seed(it,f,b,now)
                if(recovery==null&&spider==null)FocusedCover.seed(it,f,b,helpers,minWin,now)
                // A confirmed different layout invalidates the previous video
                // count/target proof. Never make the new board satisfy old S3
                // or guard duties. Generic recovery still preserves exact picks.
                spider?.proof?.let{proof->it.put("spiderProof",proof)}
                if(recovery!=null)BattleSlotTopology.rebuild(it,f,b,slots.values.toList(),recovery,s.optString("policy","winrate"),now)
                spider?.let{read->
                    it.put("spiderPhase",read.phase.label)
                    runCatching{com.example.limbuszhcn.PersistentDiagnosticLog.info("BybusCruise",
                        "SpiderVideo phase="+read.phase.name+" round="+b.optInt("round")+
                            " live="+read.livingSpiders+" slots="+read.actualSlots+
                            " observedDead="+(read.observedDead?.toString()?:"unknown")+" confirmedCut="+read.cutSeen+
                            " plan="+read.moves.size)}
                }
                OrdinaryLink.seed(it,f,b,now,recovery?.optLong("manualAfter"))
                s.put(KEY,it)
            }
    }

    // Stage candidates only. Consent remains specific to the active rule and is rechecked on live input.
    fun prepareEgos(s:JSONObject,b:JSONObject,opts:CruiseBattleOptions):Boolean {
        if(!opts.smart.enabled||s.has("egoIntent"))return false
        if(HelmSupport.observe(s,b,opts))return true
        val deployed=rows(b,"defenseSlots")
        val ids=deployed.map{it.optInt("identity")}.toSet()
        val ryoshu=ids==setOf(10415)
        val family=if(ryoshu)SmartFamily.Solo else SmartFamily.Rabbit
        val rule=opts.smart.rules.firstOrNull{it.family==family&&it.enabled}?:return false
        if(!rule.venue.accepts(b)||b.optInt("round") !in rule.from..rule.to)return false
        if(rule.encounter!=CruiseEgoEncounter.Any&&(!b.has("focused")||
            b.optBoolean("focused")!=(rule.encounter==CruiseEgoEncounter.Focused)))return false
        if(ryoshu) {
            if(!rule.soloUnstable||!rule.appliesTo(ids)||opts.egoRules.any{it.identity==10415}||
                deployed.any{it.optInt("unit")==0||it.optInt("unit")!=deployed.first().optInt("unit")})return false
            val cards=deployed.first().optJSONArray("egos")?:return false
            if(cards.length() !in 1..10)return false
            val add=(0 until cards.length()).map{cards.optInt(it)}.filter{it in 20401..20499}.distinct()
                .take(24-opts.egoRules.size).map{CruiseEgoRule(10415,it,fromTurn=rule.from,toTurn=rule.to,
                    maxUses=rule.limit,mode=CruiseEgoMode.StableOverclock,soloOnly=true,soloUnstable=true)}
            if(add.isEmpty())return false
            s.put("battleOptions",opts.copy(egoRules=opts.egoRules+add).json()).put("smartGenerated",s.optInt("smartGenerated")+add.size)
            return true
        }
        fun possible(id:Int,ego:Int)=deployed.any{slot->
            val list=slot.optJSONArray("egos")
            slot.optInt("identity")==id&&(list==null||(0 until list.length()).any{list.optInt(it)==ego})
        }
        if(!possible(10212,20211)||!rule.appliesTo(ids)||rule.solo&&ids.size!=1)return false
        val extras=mutableListOf<CruiseEgoRule>()
        if(opts.egoRules.take((opts.egoRules.size-s.optInt("smartGenerated")).coerceAtLeast(0)).any{it.identity==10212})return false
        for(id in ids.sortedBy{if(it==10212)0 else 1}) {
            if(opts.egoRules.any{it.identity==id})continue
            val ego=when {
                id==10212->20211
                id/100==105->20510
                id/100==101->20107
                else->continue
            }
            if(!possible(id,ego))continue
            // Registers observation only. The live equipped card and its value
            // versus the ordinary chain are checked again before any input.
            extras+=CruiseEgoRule(id,ego,fromTurn=rule.from,toTurn=if(id==10212)rule.to else rule.from,
                minSanityAfter=rule.threshold.coerceIn(0,45),maxUses=if(id==10212)rule.limit else 1,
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

    private fun selectedOrdinarySkill(row:JSONObject):Int {
        val picked=row.optInt("picked")
        return if(picked==0)0 else rows(row,"hand").singleOrNull{it.optInt("id")==picked}?.optInt("skill")?:0
    }

    // The game's all-selected flag can be set one or more frames before
    // the selected hand and its Unity controls have been rebound.
    // A pooled slot id may now display the other card. Rebind only inside the
    // same live action, and only to the same skill (including duplicate cards).
    private fun bindOrder(step:JSONObject,row:JSONObject):Int {
        if(row.optBoolean("selectedDefense") || row.optInt("action")!=step.optInt("action") ||
            row.optInt("identity")!=step.optInt("identity") || !row.has("picked"))return 0
        val cards=rows(row,"hand")
        val wanted=cards.filter { it.optInt("skill")==step.optInt("skill") && it.optInt("id")!=0 &&
            !CruiseSmartClash.forbidden(it) }
        if(row.optInt("picked")!=0 && cards.count{it.optInt("id")==row.optInt("picked")}!=1)return 0
        val id=(wanted.singleOrNull{it.optInt("id")==row.optInt("picked")}
            ?:wanted.singleOrNull{it.optInt("id")==step.optInt("control")}?:wanted.singleOrNull())?.optInt("id")?:0
        if(id==0 || cards.count{it.optInt("id")==id}!=1)return 0
        step.put("control",id)
        return id
    }

    // selectedAll becomes true before the second view has bound on some frames.
    // A single card can prove the current selection but cannot prove that the
    // requested tier is absent. Only wait for rows covered by a real order.
    private fun readingOrder(b:JSONObject,policy:SmartPolicy):Boolean {
        if(policy.scripted || policy.rules.none{it.enabled && it.explicitAttack})return false
        val all=rows(b,"defenseSlots")
        return all.any { row ->
            if(!row.optBoolean("playable") || row.optBoolean("selectedDefense"))return@any false
            val hand=row.optJSONArray("hand")
            val first=hand?.optJSONObject(0)
            val second=hand?.optJSONObject(1)
            if(first!=null && second!=null && first.optInt("id")!=second.optInt("id") &&
                first.optInt("tier") in 1..3 && second.optInt("tier") in 1..3)return@any false
            policy.rules.any { rule -> rule.enabled && rule.explicitAttack &&
                (rule.identity==0||rule.identity==row.optInt("identity")) &&
                rule.venue.accepts(b) && rule.wave.accepts(b) && b.optInt("round") in rule.from..rule.to &&
                (rule.encounter==CruiseEgoEncounter.Any ||
                    b.optBoolean("focused")== (rule.encounter==CruiseEgoEncounter.Focused)) &&
                (if(rule.specificSkill!=0)first?.optInt("skill")!=rule.specificSkill
                    else first?.optInt("tier")!=rule.move.ordinal)
            }
        }
    }

    private fun complete(b:JSONObject):Boolean {
        if (!b.optBoolean("tactics") || !b.optBoolean("defenseComplete")) return false
        val slots=rows(b,"defenseSlots")
        if(slots.isEmpty() || slots.size!=b.optInt("slotCount") ||
            slots.distinctBy { it.optInt("action") }.size!=slots.size) return false
        return slots.all { row ->
            row.optInt("action")!=0 && (!row.optBoolean("playable") || row.optBoolean("selectedDefense") ||
                row.optInt("identity")>0 && rows(row,"hand").count {
                    it.optInt("id")!=0 && it.optInt("id")==row.optInt("picked") && it.optInt("skill")>0
                }==1)
        }
    }

    fun schedule(s:JSONObject):SmartPolicy? {
        val o=s.optJSONObject("battleOptions")?.optJSONObject("smart")?:return null
        if(!o.optBoolean("enabled")||o.optInt("guardTurns")==0)return null
        return SmartPolicy.readSchedule(o,emptyList(),includeFloors=false)
    }
    private fun guardSlots(p:SmartPolicy,slots:List<JSONObject>)=slots.filter {
        (it.optBoolean("playable")||it.optBoolean("selectedDefense")) &&
            (p.guardIdentity==0||p.guardIdentity==it.optInt("identity"))
    }
    // Check the final board, including retries. A successful tap is not proof that
    // the later chain edits preserved every defense and focused target.
    fun pendingGuard(b:JSONObject,p:SmartPolicy):JSONObject? {
        if(!b.optBoolean("focused")||b.optBoolean("selectedAll")||p.guardThisTurn(b)!=true||
            !b.optBoolean("defenseComplete")||!b.optBoolean("tactics"))return null
        val slots=rows(b,"defenseSlots")
        if(slots.size!=b.optInt("slotCount")||slots.any{it.optInt("action")==0}||
            slots.distinctBy{it.optInt("action")}.size!=slots.size)return null
        return FocusedGuard.missing(slots)?.takeIf{p.guardIdentity==0||p.guardIdentity==it.optInt("identity")}
    }

    private fun requiredGuard(step:JSONObject)=step.optBoolean("guard") &&
        (step.optBoolean("requireGuard") || step.has("linkedDefense"))

    private fun aimedGuard(step:JSONObject)=step.optBoolean("guard") && step.optInt("aimedGuardTarget")!=0
    internal fun guardTarget(step:JSONObject)=step.optInt("preferred").takeIf{it!=0}
        ?:step.optInt("aimedGuardTarget").takeIf{it!=0}?:step.optInt("linkedTarget")

    fun canSubmit(s:JSONObject,b:JSONObject):Boolean {
        if(!BattleSlotTopology.canSubmit(s,b))return false
        // The active plan can require a guard without a turn-wide guard schedule.
        // Recheck that intent after every other edit, including E.G.O selection.
        val hand=s.optJSONObject(KEY)?.takeIf {
            com.lody.virtual.client.automation.LimbusHelmCapture.needsHand(s.optJSONObject("battleOptions")?.optJSONObject("smart")) &&
                it.optString("scope").substringAfter('/')=="${b.optInt("controllerId")}/${b.optInt("round")}"
        }
        if(hand!=null&&(hand.has("closingEdit")||OrdinaryGuardTransaction.tracked(hand)))return false
        if(hand?.optBoolean("focused")==true && (hand.has("openPair") || b.optBoolean("guardDrawing") ||
                (hand.optInt("at")>0 || hand.has("stage")) && b.opt("selectedAll")==false))return false
        if(hand?.has("spiderProof")==true&&!LimbusSpiderProof.matches(b,hand.optJSONObject("spiderProof")))return false
        if(hand!=null&&!b.optBoolean("focused")&&!OrdinaryLink.canSubmit(s,hand,b))return false
        val required=hand?.let {
            val steps=rows(it,"moves")
            val checkAim=b.optBoolean("focused") && steps.any(::aimedGuard)
            val observed=if(checkAim)rows(b,"defenseSlots") else emptyList()
            val incomplete=checkAim && (!b.optBoolean("defenseComplete") || observed.size!=b.optInt("slotCount"))
            val selected=observed.filter{slot->slot.optBoolean("selectedDefense")}.mapTo(mutableSetOf()){slot->slot.optInt("action")}
            // An optional guard can still use the unmodified attack, but an actual
            // guard may not inherit an unverified target from the game's readback.
            steps.filter { step -> requiredGuard(step) || checkAim && aimedGuard(step) &&
                (incomplete || step.optInt("action") in selected) }.distinctBy { step->step.optInt("action") }
        }.orEmpty()
        if(required.isNotEmpty() && !LimbusSmartInput.guardsMatch(b,JSONArray(required.map { step ->
                JSONObject().put("action",step.optInt("action")).put("identity",step.optInt("identity")).apply {
                    // Ordinary chains can carry advisory incoming enemy IDs,
                    // but only a focused encounter has an explicit target slot.
                    val target=guardTarget(step)
                    if(b.optBoolean("focused")&&target!=0)put("target",target)
                }
            })))return false
        val schedule=schedule(s)?:return true
        when(schedule.guardThisTurn(b)) {
            null -> return false
            false -> return true
            true -> Unit
        }
        val slots=rows(b,"defenseSlots")
        if(!b.optBoolean("selectedAll")||!complete(b)||slots.none{it.optBoolean("playable")||it.optBoolean("selectedDefense")})return false
        if(ThrillTempo.attack(s,b))return true
        return !b.optBoolean("guardDrawing") && guardSlots(schedule,slots).all{it.optBoolean("selectedDefense") &&
            (!b.optBoolean("focused") || it.optInt("targetAction")!=0)}
    }
    fun startLabel(s:JSONObject,f:CruiseFrame):String {
        val b=f.raw.optJSONObject("battle")?:return "正在开始回合"
        if(ThrillTempo.attack(s,b))return "快感 · 改用胜率进攻"
        schedule(s)?.takeIf{it.guardThisTurn(b)==true}?.let{return it.guardLabel()+" · 已确认"}
        val hand=s.optJSONObject(KEY)?.takeIf{enabled(s)&&it.optString("scope")==scope(f,b)&&it.optBoolean("logged")}
            ?:return "正在开始回合"
        if(hand.optString("spiderPhase").isNotEmpty())return hand.getString("spiderPhase")+" · 已核对"
        val count=hand.optInt("confirmed")
        return when {
            count>0 -> "领航已调整 "+count+" 个行动"
            hand.optBoolean("partial") -> "领航读取不全，沿用游戏选招"
            hand.optJSONArray("moves")?.length()==0 -> "领航已核对，保留当前选招"
            else -> "领航未确认调整，保留当前选招"
        }
    }

    fun next(s:JSONObject,f:CruiseFrame,now:Long):CruiseDefense.Decision {
        val pass=CruiseDefense.Decision(false)
        val opts=s.optJSONObject("battleOptions")
        if(!com.lody.virtual.client.automation.LimbusHelmCapture.needsHand(opts?.optJSONObject("smart"))&&
            !s.has(BattleSlotTopology.RECOVERY)&&s.optJSONObject(KEY)?.optBoolean("slotRebased")!=true)return pass
        val b=f.raw.optJSONObject("battle")?:return pass
        if(!b.optBoolean("active")||!b.optBoolean("turnKnown")||b.optInt("controllerId")==0||
            b.optJSONObject("ego")?.optBoolean("open")==true||s.has("egoIntent"))return pass
        fun wait(message:String):CruiseDefense.Decision {
            s.put("label",message)
            return CruiseDefense.Decision(true)
        }
        if(BattleSlotTopology.waitForChange(s,f,b,now))return wait(s.optString("label"))
        val schedule=schedule(s)
        if(schedule!=null&&schedule.guardThisTurn(b)!=true&&!s.has(BattleSlotTopology.RECOVERY))return pass
        var hand=s.optJSONObject(KEY)?.takeIf{it.optString("scope")==scope(f,b)}
        if(hand==null) {
            val recovery=BattleSlotTopology.recovery(s,f,b)
            if(recovery!=null) {
                val policy=CruiseBattleOptions.parse(opts).turnPolicy()
                queue(s,f,b,policy,now,recovery)
                s.remove(BattleSlotTopology.RECOVERY)
                return wait("按当前行动槽恢复连线")
            }
            if(s.has(BattleSlotTopology.RECOVERY))return wait("正在重新读取行动槽")
            val pending=schedule?.let{pendingGuard(b,it)}
            val reconnect=schedule!=null&&OrdinaryGuard.pending(b,schedule)
            if(!b.optBoolean("selectedAll")&&pending==null&&!reconnect)return pass
            // A floor or policy change can leave a guard-only frame in flight.
            // Never plan an adaptive swap from the lightweight hand.
            val linksOnly=schedule==null && b.opt("tacticsDetail")==false
            val options=CruiseBattleOptions.parse(opts)
            val policy=options.turnPolicy()
            val partial=pending==null&&!reconnect&&(linksOnly||!complete(b)||readingOrder(b,policy))
            if(partial) {
                val turn=scope(f,b)
                val read=s.optJSONObject("smartReading")?.takeIf{it.optString("scope")==turn}
                    ?:JSONObject().put("scope",turn).put("at",now).also{s.put("smartReading",it)}
                if(now-read.optLong("at") in 0L..1599L)return wait("领航正在核对手牌")
            }
            // Keep the start of this incomplete read until a full snapshot or a new turn.
            if(linksOnly || schedule!=null&&partial)return pass
            s.remove("smartReading")
            if(schedule!=null&&!partial&&pending==null&&!reconnect) {
                ThrillTempo.read(s,f,b,options)
                if(ThrillTempo.attack(s,b))return pass
            }
            if(schedule==null&&prepareEgos(s,b,options))return wait("核对可用 E.G.O")
            hand=queue(s,f,b,policy,now).put("partial",partial)
            if(pending!=null) {
                // On resume, resolve the one open reticle before touching another portrait.
                val sequence=rows(hand,"moves").sortedBy{it.optInt("action")!=pending.optInt("action")}
                sequence.firstOrNull{it.optInt("action")==pending.optInt("action")}?.put("guardControl",pending.optInt("defense"))
                hand.put("moves",JSONArray(sequence)).put("stage","card").put("since",now)
                    .put("generation",f.generation)
                return wait("恢复当前守备目标")
            }
        }
        if(InterruptedLink.waiting(s,hand,f,b,now))return CruiseDefense.Decision(true)
        FocusedPicker.next(s,hand,f,b,now)?.let{return it}
        val moves=hand.getJSONArray("moves")
        val slots=rows(b,"defenseSlots")
        val focused=hand.optBoolean("focused")||b.optBoolean("focused")
        // During an ordinary guard change IsPossiblePointerCommon can be
        // temporarily false. Native then emits fewer rows than the controller
        // reports, even with defenseComplete=true. Never advance the move cursor
        // or abandon a link on that observation.
        val incomplete = !b.optBoolean("defenseComplete") || !b.optBoolean("tactics") ||
            slots.size!=b.optInt("slotCount") || slots.any{it.optInt("action")==0} ||
            slots.distinctBy{it.optInt("action")}.size!=slots.size
        OrdinaryGuardTransaction.observe(hand,f,b,incomplete)
        OrdinaryLink.observe(s,hand,f,b,incomplete,now)
        val slotLock=BattleSlotTopology.lockReason(hand,f,b)
        if(slotLock.isNotEmpty()) {
            if(!hand.has("slotLockSince"))hand.put("slotLockSince",now)
            if(CruiseWaitClock.elapsed(s,hand.optLong("slotLockSince"),now)>=8000)s.put("status","paused")
            return wait(slotLock)
        }
        hand.remove("slotLockSince")
        // A resumed, already linked board can drop every optional tactics row.
        // The controller and its unique Start still prove readiness. Never relax
        // a required guard, an in-flight edit or a different turn's checks.
        if(incomplete && schedule==null && !hand.optBoolean("slotRebased") && hand.optInt("orders")==0 &&
            rows(hand,"moves").none{requiredGuard(it)||aimedGuard(it)} && !OrdinaryLink.active(hand) &&
            hand.optInt("at")==moves.length() && moves.length()>0 &&
            !hand.has("stage") && !hand.has("preparing") && !s.has("pending") &&
            f.generation>hand.optLong("generation") &&
            CruiseNavigation.battleControl(f,s.optString("policy","winrate"),true)!=null) {
            hand.remove("waitingSince");hand.remove("retryLink");hand.remove("tryAlternate")
            hand.put("boardReady",true)
            s.remove("smartInput")
            return pass
        }
        if((hand.optBoolean("slotRebased")||(!hand.optBoolean("partial") || hand.optInt("orders")>0)&&moves.length()>0) && incomplete) {
            if(!hand.has("waitingSince"))hand.put("waitingSince",now)
            // A manual Start can leave the previous turn's bar flags visible
            // during animation with no readable hand. Only grant this grace
            // after Continue and only on the retained, completely empty turn.
            val resumedAnimation=hand.has("resumedAt") && focused && slots.isEmpty() &&
                b.optBoolean("tactics") && !b.optBoolean("defenseComplete") &&
                b.optBoolean("selectedAll") && b.optBoolean("endEnabled") &&
                b.optInt("barRead")==7 && b.optInt("slotCount")>0
            if(resumedAnimation && CruiseWaitClock.elapsed(s,hand.getLong("resumedAt"),now)<90_000)
                return wait("等待战斗动画结束")
            if(CruiseWaitClock.elapsed(s,hand.getLong("waitingSince"),now)>35_000) {
                s.put("status","paused").put("label","未读全本回合行动槽，已保留当前选招")
                return CruiseDefense.Decision(true)
            }
            return wait("正在重新读取行动槽")
        }
        if (!incomplete && !focused) OrdinaryLink.reviewGuards(s,hand,f,b,now)
        hand.remove("resumedAt")
        if(hand.has("waitingSince")) {
            // Preserve the outstanding gesture, including its retry count. Time
            // without a readable hand is not evidence that the gesture failed.
            val gap=CruiseWaitClock.elapsed(s,hand.getLong("waitingSince"),now)
            if(hand.has("since"))hand.put("since",minOf(now,hand.optLong("since")+gap))
            hand.remove("waitingSince")
            s.put("phaseSince",now)
        }
        val targets=if(focused)FocusedGuard.targets(f,b) else emptyList()
        fun attackRole(id:Int)=f.controls.singleOrNull{it.id==id&&it.role in setOf("battle_smart_skill","battle_ego_slot")}?.role
        fun advance(ok:Boolean) {
            val step=moves.getJSONObject(hand.getInt("at"))
            val live=slots.firstOrNull{it.optInt("action")==step.optInt("action")}
            runCatching{android.util.Log.i("BybusCruise","Helm step="+hand.optInt("at")+
                " phase="+hand.optString("stage","preset")+" guard="+step.optBoolean("guard")+" corrected="+step.optBoolean("corrected")+
                " equipped="+live?.optBoolean("equipped")+" defend="+live?.optBoolean("selectedDefense")+
                " aim="+step.optInt("retargets")+" ok="+ok+" linked="+(live?.optInt("picked")!=0)+" rejected="+hand.optBoolean("skip"))}
            if(step.optBoolean("guard") && (!focused || ok) && live?.optBoolean("selectedDefense")==true &&
                OrdinaryGuardTransaction.confirmed(s,step,f,b,live,now)) {
                step.put("linkedDefense",live.optInt("defense"))
                if (focused && live.optInt("targetAction")!=0) step.put("linkedTarget",live.optInt("targetAction"))
            }
            if(ok&&!focused&&live!=null)OrdinaryLink.rememberSelection(hand,step,live)
            if(!ok && focused && !incomplete && !b.optBoolean("selectedAll"))
                FocusedGuard.holdEdit(hand,step,live,now)
            val field=if(ok)"verified" else "skipped"
            hand.put(field,hand.optInt(field)+1).put("at",hand.optInt("at")+1)
            hand.remove("stage");hand.remove("skip");hand.remove("retry");s.remove("smartInput")
            s.put("phaseSince",now)
        }
        // Ordinary fights hide the portrait strip as soon as a card is changed.
        // Equip *all* requested defenses while the complete chain is still visible,
        // then resolve the chain in screen order. The portrait can itself select
        // defense, so we always re-read it and never issue a second toggle.
        if(!b.optBoolean("focused")&&moves.length()>1&&!hand.optBoolean("prepared")) {
            val previous=hand.optInt("preparing",-1)
            var nextPortrait=previous+1
            if(previous>=0) {
                val m=moves.getJSONObject(previous)
                val live=slots.singleOrNull{it.optInt("action")==m.optInt("action")&&it.optInt("identity")==m.optInt("identity")}
                if(m.has("portraitRejectedAt")) {
                    val rejectedAt=m.getLong("portraitRejectedAt")
                    if(!BattleSlotTopology.confirmedAfter(hand,f,b,now,rejectedAt)) {
                        if(now-rejectedAt<3500)
                            return wait("核对守备")
                    } else if(live!=null && live.opt("equipped")==false && live.opt("selectedDefense")==false &&
                        live.optInt("picked")==m.optInt("portraitPick") && live.optInt("targetAction")==m.optInt("original") &&
                        (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0)<hand.optLong("since")) {
                        // Re-resolve just this portrait below. Never rewind over a confirmed guard.
                        nextPortrait=previous
                    }
                    m.remove("portraitRejectedAt");m.remove("portraitPick")
                }
                if(!hand.optBoolean("skip")&&live!=null&&
                    (f.generation<=hand.optLong("generation")||!live.optBoolean("equipped")&&!live.optBoolean("selectedDefense"))&&
                    now-hand.optLong("since")<1600)return wait("核对守备")
                hand.remove("preparing");hand.remove("skip");s.remove("smartInput")
            }
            if(b.optBoolean("selectedAll"))for(i in nextPortrait until moves.length()) {
                val m=moves.getJSONObject(i)
                if(!m.optBoolean("guard"))continue
                val live=slots.singleOrNull{it.optInt("action")==m.optInt("action")&&it.optInt("identity")==m.optInt("identity")}?:continue
                if(!live.optBoolean("playable")||live.optBoolean("equipped")||live.optBoolean("selectedDefense"))continue
                val control=f.controls.singleOrNull{it.id==live.optInt("portrait")&&it.role=="battle_defense_portrait"}?:continue
                hand.put("preparing",i).put("generation",f.generation).put("since",now)
                m.put("opened",true)
                s.put("smartInput",JSONObject().put("stage","open").put("action",m.getInt("action"))
                    .put("identity",m.getInt("identity")).put("picked",live.optInt("picked"))
                    .put("skill",0).put("control",control.id).put("target",0))
                    .put("label","准备守备 · "+m.getString("source")).put("phaseSince",now)
                return CruiseDefense.Decision(true,CruiseBattle.Action(control,PURPOSE))
            }
            hand.put("prepared",true)
        }
        if(!focused&&b.has("focused")&&schedule?.guardIdentity==0&&slots.size>1&&moves.length()>0) {
            OrdinaryGuard.next(s,f,b,hand,slots,now)?.let{return it}
        }
        val orders=if(hand.optInt("orders")>0)rows(hand,"links").filter{it.optBoolean("ordered")} else emptyList()
        fun orderMatches(row:JSONObject,order:JSONObject)=LimbusSmartInput.orderedSkill(row,order) ||
            LimbusSpiderProof.skillMatches(hand.optJSONObject("spiderProof"),row,order)
        fun satisfied(order:JSONObject,row:JSONObject?)=row!=null && orderMatches(row,order) &&
            (!focused || order.optInt("preferred")==0 || order.optInt("preferred")==row.optInt("targetAction"))
        fun holdOrder(message:String):CruiseDefense.Decision {
            if(!hand.has("orderWait"))hand.put("orderWait",now)
            if(CruiseWaitClock.elapsed(s,hand.getLong("orderWait"),now)<3500)return wait(message)
            s.put("status","paused").put("smartEvidence","turn="+b.optInt("round")+" orders="+orders.size+
                " attempts="+orders.sumOf{it.optInt("sends")}+" unresolved")
            return wait("指定技能未确认，已保留连线，未重新自动选招")
        }
        while(true) {
            if(focused && !incomplete && hand.has("closingEdit"))
                FocusedGuard.finishEdit(s,f,b,hand,slots,targets,now)?.let{return it}
            if(hand.optInt("at")>=moves.length()) {
                // A complete row of attacks can have the same selectedAll flag as
                // the intended defense. An explicit guard must survive every edit.
                if (!incomplete && b.optBoolean("selectedAll")) {
                    val missed=rows(hand,"moves").firstOrNull { step ->
                        requiredGuard(step) && !step.optBoolean("repair") &&
                            slots.singleOrNull{ it.optInt("action")==step.optInt("action") &&
                                it.optInt("identity")==step.optInt("identity") }?.optBoolean("selectedDefense")!=true
                    }
                    if (missed!=null) {
                        val live=slots.singleOrNull {it.optInt("action")==missed.optInt("action") &&
                            it.optInt("identity")==missed.optInt("identity") }
                        if (live==null || !live.optBoolean("playable") || missed.optBoolean("restoring") ||
                            f.generation<=hand.optLong("generation") || hand.optBoolean("partial") ||
                            (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:-1)>=hand.optLong("since",now) ||
                            missed.optInt("linkedDefense")==0 || OrdinaryGuardTransaction.recoveryPending(missed) ||
                            OrdinaryGuardTransaction.blocked(missed) ||
                            FocusedGuard.control(f,live)==null) {
                            if(!hand.has("guardAudit"))hand.put("guardAudit",now)
                            if(CruiseWaitClock.elapsed(s,hand.getLong("guardAudit"),now)>4500) {
                                s.put("status","paused")
                                return wait("指定守备尚未生效，已保留其他选招")
                            }
                            return wait("核对指定守备")
                        }
                        missed.put("restoring",true)
                        moves.put(JSONObject().put("action",missed.optInt("action")).put("identity",missed.optInt("identity"))
                            .put("guard",true).put("skill",0).put("source","恢复指定守备")
                            .put("repair",true).put("requireGuard",true).put("original",missed.optInt("linkedTarget",missed.optInt("original")))
                            .put("preferred",guardTarget(missed)))
                        hand.remove("logged");hand.remove("repaired")
                        continue
                    }
                    hand.remove("guardAudit")
                }
                if(!focused && !incomplete && !hand.optBoolean("skip"))
                    OrdinaryLink.reconcileAttack(s,hand,f,b,now)?.let { return it }
                // Relink a selected card before the order audit considers
                // resending it. A tap could toggle off the correct card.
                if(focused && !b.optBoolean("selectedAll") && !incomplete && !hand.optBoolean("partial")) {
                    FocusedGuard.relink(s,f,b,hand,slots,targets,now)?.let { return it }
                }
                // Audit the board, not just the last touch. A later drawer can
                // invalidate an earlier receipt. Repair only that specific action.
                if(orders.isNotEmpty() && (focused || b.optBoolean("selectedAll"))) {
                    val missed=orders.firstOrNull{order->
                        !satisfied(order,slots.singleOrNull{it.optInt("action")==order.optInt("action")})}
                    if(missed!=null) {
                        val live=slots.singleOrNull{it.optInt("action")==missed.optInt("action")}
                        if(live==null || !live.optBoolean("playable") ||
                            focused && !b.optBoolean("selectedAll") && live.optInt("targetAction",-1)==0 &&
                                orderMatches(live,missed) ||
                            bindOrder(missed,live)==0 ||
                            missed.optBoolean("checked") || missed.optInt("sends")>=2 ||
                            f.generation<=hand.optLong("generation") || hand.optBoolean("skip") ||
                            f.raw.optJSONObject("lastUserInput")?.optLong("at")?.let{it>=hand.optLong("since",now)}==true)
                            return holdOrder("核对指定技能和目标")
                        missed.put("checked",true)
                        moves.put(JSONObject(missed.toString()).put("source","恢复指定技能连线")
                            .put("repair",true).put("corrected",true))
                        hand.remove("logged");hand.remove("linkAt");hand.remove("repaired")
                        continue
                    }
                    hand.remove("orderWait")
                }
                if(focused&&!incomplete&&b.optBoolean("selectedAll")&&
                    FocusedCover.append(s,hand,f,b,slots,targets))continue
                if(!focused||b.optBoolean("selectedAll")||moves.length()==0)break
                if(hand.optBoolean("repaired"))break
                for(link in rows(hand,"links")) {
                    if(link.optBoolean("ordered"))continue
                    val row=slots.singleOrNull{it.optInt("action")==link.optInt("action")&&
                        it.optInt("identity")==link.optInt("identity")}?:continue
                    if(!row.optBoolean("playable")||row.optBoolean("selectedDefense")||
                        row.optInt("picked")!=0||link.optInt("original")==0)continue
                    moves.put(link.put("source","补齐集中遭遇战连线").put("repair",true))
                }
                if(hand.optInt("at")>=moves.length())break
                hand.put("repaired",true)
            }
            val m=moves.getJSONObject(hand.getInt("at"))
            val row=slots.singleOrNull{it.optInt("action")==m.getInt("action")&&it.optInt("identity")==m.getInt("identity")}
            val guard=m.optBoolean("guard")
            val preferred=m.optInt("preferred")
            val expected=if(guard)guardTarget(m) else m.optInt("tapAim",preferred)
            val actual=row?.optInt("targetAction")?:0
            if(focused && guard && row?.optBoolean("selectedDefense")==true &&
                (actual==0 && b.optBoolean("selectedAll") || actual!=0 && expected!=0 && actual!=expected)) {
                // Unlike a genuinely open picker, the wrong nonzero target cannot
                // be finished by another tap. Check this even if the drawer
                // briefly makes the source slot non-playable.
                if(!m.has("targetReadSince"))m.put("targetReadSince",now)
                if(CruiseWaitClock.elapsed(s,m.getLong("targetReadSince"),now)>=3500)s.put("status","paused")
                return wait("核对守备目标，已保留当前选招")
            }
            m.remove("targetReadSince")
            val since=hand.optLong("since")
            val elapsed=if(guard&&OrdinaryGuardTransaction.tracked(m))CruiseWaitClock.elapsed(s,since,now) else now-since
            if(focused&&!hand.optBoolean("skip")&&hand.has("stage")&&elapsed<1600&&
                (row==null||!row.optBoolean("playable")||!b.optBoolean("defenseComplete")))return wait("核对行动槽")
            val order=if(m.optBoolean("ordered"))orders.singleOrNull{it.optInt("action")==m.optInt("action")}else null
            val retry=hand.optJSONObject(ORDER_CARD_RETRY)?.takeIf{order!=null&&matchOrderCard(m,it)}
            if(retry!=null) {
                val age=CruiseWaitClock.elapsed(s,retry.optLong("waitSince"),now)
                fun blocked(reason:String):CruiseDefense.Decision {
                    s.put("status","paused")
                    return wait(reason)
                }
                // A newer manual touch owns the entire board, not just this card.
                if((f.raw.optJSONObject("lastUserInput")?.optLong("at")?:-1)>=retry.optLong("sent"))
                    return blocked("手动操作后已保留当前选招")
                val epoch=retry.optLong("epoch",-1)
                if(epoch>=0&&f.raw.optLong("displayEpoch",-1)!=epoch)
                    return blocked("游戏画面已切换，已保留当前选招")
                val fresh=f.generation>retry.optLong("generation") &&
                    f.raw.optLong("capturedElapsed",f.elapsed)>retry.optLong("rejected")
                val stable=fresh&&!focused&&b.has("focused")&&!incomplete&&b.optBoolean("selectedAll") &&
                    b.optBoolean("endEnabled")&&!f.raw.optBoolean("truncated")&&!f.raw.optBoolean("touchActive")&&
                    !f.raw.optBoolean("displayTransition")&&row?.optBoolean("playable")==true
                val already=stable&&row!=null&&orderMatches(row,m)
                val misses=retry.optInt("misses")
                if(!already) {
                    if((stable&&misses>=ORDER_CARD_MISS_LIMIT) || age>=4500)
                        return blocked("指定技能仍不可点击，已保留当前连线")
                    val delay=450+(misses-1).coerceAtLeast(0)*250
                    val original=stable&&row!=null&&!row.optBoolean("selectedDefense")&&
                        selectedOrdinarySkill(row)==retry.optInt("fromSkill")
                    val id=if(original&&row!=null&&age>=delay)bindOrder(m,row) else 0
                    if(id==0||attackRole(id)==null)return wait("等待指定技能栏重新就绪")
                }
                hand.remove(ORDER_CARD_RETRY);hand.remove("stage");hand.remove("orderWait")
                s.remove("smartInput")
            }
            if(order!=null && (row==null || !row.optBoolean("playable") || hand.optBoolean("skip")))
                return holdOrder("等待指定技能栏就绪")
            // A late game result can finish the transaction without another gesture,
            // but it must still belong to the delivered leg and untouched original board.
            if(!focused&&guard&&OrdinaryGuardTransaction.tracked(m)&&row?.optBoolean("selectedDefense")==true) {
                if(OrdinaryGuardTransaction.confirmed(s,m,f,b,row,now)){advance(true);continue}
                if(elapsed<1800)return wait("核对守备恢复结果")
                OrdinaryGuardTransaction.stop(s,m,"confirmation_unproven")
                return wait("守备结果证据不足，已保留当前选招")
            }
            if(OrdinaryGuardTransaction.blocked(m)) {
                s.put("status","paused")
                return wait("守备恢复已停止，保留当前选招")
            }
            if(OrdinaryGuardTransaction.tracked(m)&&(row==null||!row.optBoolean("playable"))) {
                if(elapsed<1800)return wait("核对守备恢复结果")
                OrdinaryGuardTransaction.stop(s,m,"recovery_slot_unreadable")
                return wait("守备恢复未确认，已保留当前选招")
            }
            if(row==null||!row.optBoolean("playable")||hand.optBoolean("skip")){advance(false);continue}
            if(m.optBoolean("cover")&&hand.optBoolean("retry")){advance(false);continue}
            if(hand.optBoolean("retry")) {
                if(elapsed<450||f.generation<=hand.optLong("generation"))return wait("等待技能栏展开")
                if(hand.optString("stage")=="target") {
                    // Re-resolve only the target, never select the card again.
                    if(!focused||b.optBoolean("selectedAll")||row.optInt("targetAction")!=0) {
                        hand.remove("retry")
                    } else {
                        hand.put("stage","card");hand.remove("retry")
                    }
                } else {
                    hand.remove("stage");hand.remove("retry");s.remove("smartInput")
                }
            }
            val stage=hand.optString("stage")
            val selected=when {
                guard->row.optBoolean("selectedDefense")
                order!=null->orderMatches(row,m)
                else->row.optInt("picked")==m.getInt("control")
            }
            val targetOk=expected==0||actual==expected||!(if(guard)focused else b.optBoolean("focused"))
            if(m.optBoolean("cover")&&stage.isEmpty()&&!targetOk){
                val mask=targets.singleOrNull{it.optInt("action")==preferred}?.optJSONArray("helpers")
                if(!b.optBoolean("selectedAll")||mask==null||mask.length()>24||
                    (0 until mask.length()).none{mask.optInt(it)==row.optInt("action")}||
                    !selected||row.optInt("incoming",-1)!=0||row.optInt("targetAction")!=m.optInt("original")||
                    (if(m.has("assist"))!LimbusSmartInput.uncovered(b,m.optJSONObject("assist"))
                        else slots.any{it.optInt("targetAction")==preferred})){
                    advance(false);continue
                }
            }
            fun enemy(action:Int)=targets.singleOrNull{it.optInt("action")==action}
            val spider=hand.optJSONObject("spiderProof")
            val strictBoss=!guard&&spider?.optString("phase")=="Papa"
            if(strictBoss&&(!LimbusSpiderProof.targetMatches(b,spider,preferred)||enemy(preferred)==null))
                return holdOrder("核对鸡爸目标")
            val wanted=if(guard) {
                if(expected!=0)enemy(expected)
                else if(FocusedGuard.mayReuseTarget(m,row))enemy(m.getInt("sharedGuardTarget"))
                // A sole shared enemy that this very slot already targeted is
                // not a stolen link. A temporarily hidden second control does
                // not count as a single-target encounter.
                else if(b.optJSONArray("defenseTargets")?.length()==1&&
                    targets.singleOrNull()?.optInt("action")==m.optInt("original"))targets.single()
                else FocusedGuard.target(targets,m.optInt("original"),row) { id ->
                    // A temporarily missing enemy does not free a teammate's target.
                    slots.any { it!==row && it.optInt("targetAction")==id } ||
                        rows(hand,"links").any { it.optInt("action")!=row.optInt("action")&&
                            (it.optInt("original")==id || it.optInt("preferred")==id) } ||
                        rows(hand,"moves").any { it!==m && it.optInt("action")!=row.optInt("action")&&
                            (it.optInt("preferred")==id || it.optInt("aimedGuardTarget")==id) }
                }
            } else if(m.has("tapAim"))enemy(m.getInt("tapAim"))
            else if(m.optBoolean("cover"))enemy(preferred)
            else enemy(preferred)?:enemy(m.optInt("original"))
            val linked=focused&&actual!=0&&(if(guard)targetOk
                else stage!="target"||actual==s.optJSONObject("smartInput")?.optInt("target"))
            if(focused && guard && m.has("sharedGuardTarget") && stage=="card" && !b.optBoolean("selectedAll")) {
                val sameSlot=FocusedGuard.mayReuseTarget(m,row)
                val drawing=b.optJSONObject("drawingFrom")
                val otherSource=drawing!=null && (listOf("action","unit","identity").any{
                    drawing.has(it) && drawing.optInt(it)!=m.optInt(it)
                } || drawing.has("control") && drawing.optInt("control")!=row.optInt("defense"))
                if(!sameSlot || otherSource || wanted==null || f.raw.optBoolean("truncated") ||
                    f.raw.optBoolean("touchActive") || f.raw.optBoolean("displayTransition") ||
                    f.raw.optJSONObject("lastUserInput")?.optLong("at")?.let{it>=since}==true ||
                    (!selected && row!==FocusedGuard.missing(slots))) {
                    if(CruiseWaitClock.elapsed(s,since,now)>=3500)s.put("status","paused")
                    return wait("正在核对原守备目标")
                }
            }
            if(focused&&m.has("tapAim")&&stage=="card"&&!b.optBoolean("selectedAll")) {
                val aim=wanted?.let{t->f.controls.singleOrNull{it.id==t.optInt("control")&&it.role=="battle_defense_target"}}
                val changed=f.raw.optJSONObject("lastUserInput")?.optLong("at")?.let{it>=since}==true
                if(changed||f.raw.optBoolean("touchActive")||f.raw.optBoolean("displayTransition")||
                    aim==null||f.generation<=hand.optLong("generation")||FocusedGuard.settling(m,f,aim)) {
                    if(elapsed>=3500)s.put("status","paused")
                    return wait("正在核对连线")
                }
            }
            if(stage.isNotEmpty()&&f.generation<=hand.optLong("generation")) {
                if(elapsed>=1800&&OrdinaryGuardTransaction.tracked(m)) {
                    OrdinaryGuardTransaction.stop(s,m,"readback_not_advanced")
                    return wait("守备读回未更新，已保留当前选招")
                }
                if(elapsed<1800)return wait("核对选招")
                advance(false);continue
            }
            if(m.optBoolean("cover")&&stage.isNotEmpty()) {
                // A link receipt acknowledges dispatch, not the target. A stale
                // complete hand can persist briefly. Never toggle this card or
                // press P on an unconfirmed optional edit.
                if(!incomplete&&b.optBoolean("selectedAll")&&selected&&targetOk)advance(true)
                else if(elapsed<900)return wait("核对接招目标")
                else advance(false)
                continue
            }
            if(selected&&(!focused||linked||!guard&&b.optBoolean("selectedAll"))&&(targetOk||order==null&&stage.isNotEmpty())) {
                if(order!=null) {
                    m.put("control",row.optInt("picked"))
                    hand.remove("orderWait")
                }
                advance(targetOk);continue
            }
            if(!focused&&!guard&&!selected&&(stage=="card"||stage=="restoreAttack")) {
                OrdinaryLink.restoreAttack(s,hand,f,b,row,m,now)?.let{return it}
            }
            if(!focused&&guard&&OrdinaryGuardTransaction.recoveryPending(m)&&
                (stage=="card"||stage=="open"&&!row.optBoolean("equipped"))) {
                if(elapsed<1800)return wait("核对守备恢复结果")
                OrdinaryGuardTransaction.stop(s,m,"recovery_effect_unconfirmed")
                return wait("守备恢复未确认，已保留当前选招")
            }
            fun send(kind:String,id:Int,role:String):CruiseDefense.Decision? {
                val control=f.controls.singleOrNull{it.id==id&&it.role==role}?:return null
                val gap=if(kind=="card" && !focused && b.opt("selectedAll")==false &&
                    row.optInt("picked",-1)==0 && OrdinaryLink.ownsPlan(hand) &&
                    !m.optBoolean("corrected") && !OrdinaryGuardTransaction.recoveryPending(m)) {
                    OrdinaryLink.stableGap(s,hand,f,b,row,control,now)?:return CruiseDefense.Decision(true)
                } else null
                if(order!=null && kind=="target" && bindOrder(m,row)==0)
                    return holdOrder("正在核对选招来源")
                if(order!=null && kind=="card") {
                    if(order.optInt("sends")>=2)return holdOrder("核对指定技能")
                    order.put("sends",order.optInt("sends")+1)
                }
                if(focused && guard && !m.has("guardBeganAt"))m.put("guardBeganAt",now)
                if(focused&&guard&&kind=="card"&&!m.has("guardControl"))m.put("guardControl",id)
                hand.put("stage",kind).put("since",now).put("generation",f.generation)
                val quick=gap!=null||kind=="card"&&b.has("focused")&&!b.optBoolean("focused")&&b.optBoolean("selectedAll")&&
                    row.optInt("picked")!=0&&!m.optBoolean("corrected")
                s.put("smartInput",JSONObject().put("stage",kind).put("quick",quick).put("action",m.getInt("action"))
                    .put("identity",m.getInt("identity")).put("picked",row.optInt("picked"))
                    .put("skill",m.optInt("skill")).put("control",id).put("target",wanted?.optInt("action")?:0))
                // Opening a skill can move every enemy control. Select the card
                // first on a live multi-target dashboard and resolve by action
                // ID on a fresh frame. Leave direct repair of a linked card alone.
                val replacement=if(kind=="card" && focused && order==null && !guard && !selected &&
                    !m.optBoolean("repair") && !m.optBoolean("cover") && !m.optBoolean("splitOnly") &&
                    !m.optBoolean("rearmed") && wanted!=null && m.optInt("original")==wanted.optInt("action") &&
                    m.optInt("unit")==row.optInt("unit") && targets.size>1)
                    FocusedPicker.replacement(f,b,row,s.getJSONObject("smartInput"),wanted) else null
                if(replacement!=null) {
                    s.put("smartInput",replacement)
                    hand.put("pairedSwaps",hand.optInt("pairedSwaps")+1)
                }
                val tap=if(replacement==null && kind=="card" && !selected && !m.optBoolean("rearmed"))
                    FocusedGuard.tapTarget(f,b,targets,wanted) else null
                if(tap!=null) {
                    m.put("splitOnly",true).put("tapAim",wanted!!.getInt("action"))
                    FocusedGuard.settling(m,f,tap)
                }
                if (focused && guard && kind=="card" && wanted!=null && !m.optBoolean("splitOnly") &&
                    !m.optBoolean("paired") && !m.optBoolean("rearmed") &&
                    (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:-1)<now &&
                    (m.optInt("original")==wanted.optInt("action") || m.optInt("preferred")==wanted.optInt("action"))) {
                    FocusedGuard.pair(f,row,wanted)?.let { pair ->
                        m.put("paired",true)
                        s.put("smartInput",pair).put("label","守备 · 连接目标")
                        hand.put("guardPairs",hand.optInt("guardPairs")+1)
                    }
                }
                val input=s.getJSONObject("smartInput")
                if(gap!=null)input.put("ordinaryGap",gap)
                if(kind=="card"&&guard&&!focused)OrdinaryGuardTransaction.sent(s,m,f,b,input,now)
                if(guard && tap!=null)FocusedGuardCorrection.remember(f,m,input,now)
                if(kind=="card" && order!=null && !focused && b.optBoolean("selectedAll"))
                    input.put("fromSkill",selectedOrdinarySkill(row))
                // Opening the portrait or card may let the game keep its own
                // target. Pin a target only when this gesture actually aims there.
                if(focused && guard && (kind=="target" || tap!=null || input.optBoolean("guardPair")) && input.optInt("target")!=0)
                    m.put("aimedGuardTarget",input.optInt("target"))
                if(focused && order!=null && kind=="target")
                    input.put("sourceControl",m.optInt("control"))
                if(focused && order!=null && kind=="card" && wanted!=null && tap==null && !order.optBoolean("openFirst") && !m.optBoolean("interruptionChecked")) {
                    // Link two live controls in one gesture. The guest probes both
                    // centres again in the DOWN frame, including the exact target.
                    input.put("slotEnd",wanted.optInt("control")).put("unit",row.optInt("unit"))
                    if(!LimbusSmartInput.canLink(f.raw,input))input.remove("slotEnd")
                }
                s.put("label",(if(s.optBoolean("smartOnly"))"" else "领航 · ")+m.getString("source")).put("phaseSince",now)
                return CruiseDefense.Decision(true,CruiseBattle.Action(control,PURPOSE))
            }
            if(m.optBoolean("cover")) {
                // Retarget only the already selected skill to its exact action.
                // A tap would toggle the source off if the paired input expired.
                val id=m.optInt("control")
                val control=f.controls.singleOrNull{it.id==id&&it.role in setOf("battle_smart_skill","battle_ego_slot")}
                val pair=JSONObject().put("stage","card").put("action",m.optInt("action")).put("cover",true)
                    .put("identity",m.optInt("identity")).put("picked",id).put("control",id)
                    .put("skill",m.optInt("skill")).put("target",preferred).put("slotEnd",wanted?.optInt("control")?:0)
                    .put("unit",m.optInt("unit",row.optInt("unit"))).put("fromTarget",m.optInt("original"))
                m.optJSONObject("assist")?.let{pair.put("assist",it)}
                if(focused&&control!=null&&selected&&wanted!=null&&LimbusSmartInput.canLink(f.raw,pair)) {
                    hand.put("stage","card").put("since",now).put("generation",f.generation)
                    s.put("smartInput",pair).put("label",(if(s.optBoolean("smartOnly"))"" else "领航 · ")+m.getString("source")).put("phaseSince",now)
                    return CruiseDefense.Decision(true,CruiseBattle.Action(control,PURPOSE))
                }
                advance(false);continue
            }
            if(order!=null && stage.isEmpty()) {
                val id=bindOrder(m,row)
                // Some enemy slots are only exposed after opening the hand. A
                // known card may then be selected first, but never tap it again
                // when it is already correct and only the enemy slot is missing.
                if(id==0)return holdOrder("等待指定技能和目标就绪")
                if(focused && selected && !linked && !b.optBoolean("selectedAll") && wanted!=null)
                    return send("target",wanted.getInt("control"),"battle_defense_target")!!
                if(attackRole(id)==null || focused && selected && wanted==null || order.optInt("sends")>=2)
                    return holdOrder("等待指定技能和目标就绪")
                if(focused && selected && wanted!=null) {
                    val probe=JSONObject().put("action",m.optInt("action")).put("identity",m.optInt("identity"))
                        .put("control",id).put("stage","card").put("picked",row.optInt("picked"))
                        .put("skill",m.optInt("skill")).put("target",wanted.optInt("action")).put("slotEnd",wanted.optInt("control"))
                    if(order.optBoolean("openFirst") || !LimbusSmartInput.canLink(f.raw,probe))
                        return holdOrder("等待指定技能目标")
                }
                hand.remove("orderWait")
            }
            if(focused && guard && (stage=="card" || stage=="open")) {
                FocusedGuardCorrection.next(s,hand,m,row,f,wanted,now)?.let{return it}
            }
            // A delivered slot-to-slot link must settle before ANY other edit.
            // Only an actual open picker can still need the second half of a drag.
            val source=s.optJSONObject("smartInput")
            if (focused && guard && stage=="card" && source?.optBoolean("guardPair")==true &&
                b.opt("guardDrawing")!=true && !selected) {
                if(elapsed<950)return wait("核对守备连线")
                if (row.optBoolean("equipped") && row.optInt("defense")==source.optInt("control") &&
                    row.optInt("picked")==source.optInt("picked") && row.optInt("targetAction")==source.optInt("fromTarget") &&
                    f.generation>hand.optLong("generation") && !m.optBoolean("splitOnly") &&
                    (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:-1)<hand.optLong("since")) {
                    // No change, even after UP. A split tap can open a picker
                    // that the game would not allow us to drag directly.
                    m.put("splitOnly",true)
                    FocusedGuard.control(f,row)?.let{ return send("card",it.id,it.role)!! }
                }
                if(elapsed<2600)return wait("正在确认守备结果")
                s.put("status","paused")
                return wait("守备目标未确认，已保留当前连线")
            }
            // When the guard picker owns the pointer, every other portrait may disappear.
            // Finish this exact link before moving the cursor. Never press P or toggle it off.
            if(focused&&guard&&wanted!=null&&row.optBoolean("equipped")&&!b.optBoolean("selectedAll")) {
                val enemyControl=f.controls.single{it.id==wanted.optInt("control")&&it.role=="battle_defense_target"}
                val moving=FocusedGuard.moving(m,f,enemyControl)
                if(stage=="target"&&!selected&&row===FocusedGuard.missing(slots)) {
                    val prior=s.optJSONObject("smartInput")
                    val own=prior!=null&&prior.optString("stage")=="target"&&
                        prior.optInt("action")==row.optInt("action")&&prior.optInt("identity")==row.optInt("identity")&&
                        prior.optInt("target")==wanted.optInt("action")&&prior.optInt("skill",-1)==0&&
                        (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:-1)<m.optLong("guardBeganAt",hand.optLong("since"))
                    // The picker can disappear after a delivered target tap.
                    // Retapping the enemy without a source cannot repair this.
                    // Relink once from the exact vacant card to its own proven
                    // shared target. Never aim a neighbouring action by position.
                    if(own && m.optBoolean("splitOnly") && !m.optBoolean("paired") && !m.optBoolean("rearmed") &&
                        m.optLong("guardBeganAt")>0 &&
                        m.optInt("retargets")==1 && !s.has("pending") && !moving && elapsed>=500 &&
                        f.generation>hand.optLong("generation")+1 && f.raw.optLong("capturedElapsed")>hand.optLong("since") &&
                        b.opt("guardDrawing")==false && b.optJSONObject("drawingFrom")==null &&
                        b.optInt("egoAnimation")==0 && b.optJSONObject("ego")?.optBoolean("open")!=true &&
                        row.optInt("defense")!=0 && row.optInt("defense")==m.optInt("guardControl") &&
                        enemyControl.id==prior?.optInt("control") && FocusedGuard.mayReuseTarget(m,row) &&
                        m.optInt("sharedGuardTarget")==wanted.optInt("action") && m.optInt("preferred")==0 &&
                        slots.all { it===row || it.optBoolean("unableToAct") ||
                            (it.optInt("picked")!=0 && it.optInt("targetAction")!=0) }) {
                        val pair=FocusedGuard.pair(f,row,wanted)
                        val card=FocusedGuard.control(f,row)
                        if(pair!=null && card!=null) {
                            pair.put("unit",row.getInt("unit")).put("vacantGuard",true)
                            m.put("paired",true)
                            hand.put("stage","card").put("since",now).put("generation",f.generation)
                                .put("guardPairs",hand.optInt("guardPairs")+1)
                            s.put("smartInput",pair).put("label","重新连接原守备槽和目标").put("phaseSince",now)
                            return CruiseDefense.Decision(true,CruiseBattle.Action(card,PURPOSE))
                        }
                    }
                    if (own && !m.optBoolean("paired") && !m.optBoolean("splitOnly") &&
                        !moving && elapsed>=450 && b.opt("guardDrawing")==false &&
                        row.optInt("defense")!=0 && row.optInt("defense")==m.optInt("guardControl") &&
                        FocusedGuard.pair(f,row,wanted)!=null) {
                        return send("card",row.optInt("defense"),"battle_defense_skill")!!
                    }
                    if(own&&m.optInt("retargets")<2) {
                        if(elapsed<450 || moving&&elapsed<1300)return wait("等待目标位置稳定")
                        // The game can return to the idle bar with the guard equipped
                        // but no active picker. Enemy taps alone cannot recreate it.
                        if(m.optInt("retargets")==1 && !m.optBoolean("rearmed") &&
                            b.opt("guardDrawing")==false && !moving && !f.raw.optBoolean("touchActive") &&
                            row.optInt("defense")!=0 && row.optInt("defense")==m.optInt("guardControl") &&
                            f.generation>hand.optLong("generation")+1) {
                            val card=FocusedGuard.control(f,row)
                            if(card!=null) {
                                m.put("rearmed",true)
                                val action=send("card",card.id,card.role)!!
                                s.getJSONObject("smartInput").put("rearm",true)
                                s.put("label","重新选中当前守备牌")
                                runCatching{com.example.limbuszhcn.PersistentDiagnosticLog.info("BybusCruise",
                                    "GuardQueue rearm turn="+b.optInt("round")+" index="+hand.optInt("at"))}
                                return action
                            }
                        }
                        m.put("retargets",m.optInt("retargets")+1)
                        return send("target",enemyControl.id,enemyControl.role)!!
                    }
                }
                if(stage=="card"||stage=="open"&&selected) {
                    if(moving&&elapsed<1100)return wait("目标正在移动")
                    if(elapsed>=260)return send("target",enemyControl.id,enemyControl.role)!!
                }
            }
            // The portrait can already select defense while dropping the target.
            // Tapping the defense again toggles it off. Complete this action first.
            val guardPending=focused&&guard&&selected&&!b.optBoolean("selectedAll")
            if(!focused&&guard&&stage=="card"&&!selected&&!row.optBoolean("equipped")) {
                when(OrdinaryGuardTransaction.check(s,f,b,m,row,now)) {
                    OrdinaryGuardTransaction.Check.Waiting -> return wait("核对收起的守备槽")
                    OrdinaryGuardTransaction.Check.Reopen -> {
                        val action=send("open",row.optInt("portrait"),"battle_defense_portrait")
                        if(action!=null) {
                            s.getJSONObject("smartInput").put("ordinaryGuardReopen",OrdinaryGuardTransaction.proof(m))
                            m.put("opened",true)
                            s.put("label","重新打开原守备槽，保留其他连线")
                            return action
                        }
                    }
                    OrdinaryGuardTransaction.Check.Blocked -> {
                        s.put("status","paused")
                        return wait("守备槽恢复证据不足，已保留其他连线")
                    }
                    OrdinaryGuardTransaction.Check.None -> Unit
                    OrdinaryGuardTransaction.Check.Commit -> Unit
                }
            }
            if(stage=="card"||stage=="target"||guardPending) {
                // A delivered replacement owns its own picker. Do not issue a
                // bare target tap after its proof expired or the board changed.
                if(source?.optBoolean("focusSwap")!=true &&
                    (stage=="card"||stage=="open"&&guardPending)&&focused&&!b.optBoolean("selectedAll")&&
                    wanted!=null&&elapsed>=260 && (order==null || selected ||
                        s.optJSONObject("smartInput")?.has("slotEnd")!=true && row.optInt("targetAction")==0 &&
                        (row.optInt("picked")==0 || row.optInt("picked")==s.optJSONObject("smartInput")?.optInt("picked"))))
                    send("target",wanted.optInt("control"),"battle_defense_target")?.let{return it}
                if(order!=null && focused && stage=="card" && wanted==null && !b.optBoolean("selectedAll"))
                    return holdOrder("等待敌方目标出现")
                if(elapsed<1500)return wait("核对选招和目标")
                // A delivered touch may expand the hand or auto-link an attack
                // instead of the equipped defense. This also happens in the
                // middle of a broken chain, when a quick tap is not possible.
                val prior=s.optJSONObject("smartInput")
                if(stage=="card"&&prior!=null&&!m.optBoolean("corrected")&&
                    b.has("focused")&&!focused&&b.optBoolean("defenseComplete")&&!selected&&
                    !row.optBoolean("selectedDefense")&&row.has("picked")&&
                    prior.optInt("action")==row.optInt("action")&&prior.optInt("identity")==row.optInt("identity")&&
                    f.generation>hand.optLong("generation")&&elapsed<=4800&&
                    f.raw.optJSONObject("lastUserInput")?.optLong("at")?.let{it>=hand.optLong("since")}!=true) {
                    val id=prior.optInt("control")
                    val picked=row.optInt("picked")
                    val initial=prior.optInt("picked")
                    val ordinary=picked!=0&&rows(row,"hand").count{it.optInt("id")==picked&&it.optInt("skill")>0}==1
                    if(guard&&id!=0&&row.optBoolean("equipped")&&row.optInt("defense")==id&&
                        (initial==0||initial==picked)&&(ordinary||picked==0&&!b.optBoolean("selectedAll"))) {
                        m.put("corrected",true)
                        send("card",id,"battle_defense_skill")?.let{return it}
                    }
                    if(!guard&&prior.optBoolean("quick")&&b.optBoolean("selectedAll")&&ordinary&&picked==initial&&
                        rows(row,"hand").any{it.optInt("id")==id&&it.optInt("skill")==m.optInt("skill")}) {
                        m.put("corrected",true)
                        attackRole(id)?.let{role->send("card",id,role)?.let{return it}}
                    }
                }
                if(focused && guard && !b.optBoolean("selectedAll") && row.optBoolean("equipped") &&
                    row.optInt("targetAction")==0 && (m.optBoolean("requireGuard") ||
                        row===FocusedGuard.missing(slots) || b.opt("guardDrawing")==true)) {
                    if(elapsed<2800)return wait("核对当前守备的目标")
                    s.remove("smartInput")
                    s.put("status","paused")
                    return wait("未确认第${hand.optInt("at")+1}个守备目标，已保留其他连线")
                }
                advance(false);continue
            }
            // Unity reports selectedAll before sliding the portrait strip back on screen.
            // A valid model with a missing touch control is not a move that we skipped.
            if(focused&&guard&&!row.optBoolean("selectedDefense")&&stage.isEmpty()) {
                if(FocusedGuard.control(f,row)==null) {
                    if(!m.has("controlsSince"))m.put("controlsSince",now)
                    val age=CruiseWaitClock.elapsed(s,m.getLong("controlsSince"),now)
                    if(age<3500)return wait("等待守备栏归位")
                    if(schedule!=null) {
                        s.put("status","paused")
                        return wait("守备栏未就绪，已保留当前连线")
                    }
                } else m.remove("controlsSince")
            }
            if(guard&&!row.optBoolean("equipped")) {
                if(stage.isEmpty()&&!m.optBoolean("opened"))send("open",row.optInt("portrait"),"battle_defense_portrait")?.let{return it}
                if(stage=="open"&&elapsed<1600)return wait("等待守备技能")
                advance(false);continue
            }
            if(guard) {
                if(!focused)when(OrdinaryGuardTransaction.commit(s,f,b,m,row,now)) {
                    OrdinaryGuardTransaction.Check.Waiting -> return wait("核对重新打开的守备槽")
                    OrdinaryGuardTransaction.Check.Blocked -> {
                        s.put("status","paused")
                        return wait("守备恢复期间选招变化，已保留连线")
                    }
                    OrdinaryGuardTransaction.Check.Commit -> {
                        val action=send("card",row.optInt("defense"),"battle_defense_skill")
                        if(action!=null) {
                            s.getJSONObject("smartInput").put("ordinaryGuardCommit",OrdinaryGuardTransaction.proof(m,true))
                            return action
                        }
                        s.put("status","paused")
                        return wait("守备恢复控件不可用，已保留连线")
                    }
                    else -> Unit
                }
                send("card",row.optInt("defense"),"battle_defense_skill")?.let{return it}
                if(stage=="open"&&elapsed<1600)return wait("读取守备技能")
            } else if(rows(row,"hand").any{it.optInt("id")==m.optInt("control")&&it.optInt("skill")==m.optInt("skill")}) {
                attackRole(m.getInt("control"))?.let{role->send("card",m.getInt("control"),role)?.let{return it}}
            }
            advance(false)
        }
        // Restore only missing links in the original order. A missing card, recycled
        // control or inconclusive receipt stops repair; do not replay a button.
        if(!focused&&!b.optBoolean("selectedAll")&&!hand.optBoolean("repaired")) {
            if(s.has("pending"))return wait("等待当前连线操作回执")
            val links=rows(hand,"links")
            val pending=s.optJSONObject("smartInput")
            val retry=hand.optBoolean("retryLink")
            if(retry) {
                val elapsed=CruiseWaitClock.elapsed(s,hand.optLong("since"),now)
                if(elapsed<550||f.generation<=hand.optLong("generation")&&elapsed<1800)
                    return wait("等待技能栏展开")
                hand.remove("retryLink")
                if(f.generation<=hand.optLong("generation"))hand.put("skip",true)
            }
            if(!retry&&pending!=null&&!hand.optBoolean("skip")&&
                slots.any{it.optInt("action")==pending.optInt("action")&&it.optInt("picked")==0&&!it.optBoolean("selectedDefense")}&&
                CruiseWaitClock.elapsed(s,hand.optLong("since"),now)<1100)return wait("核对技能链")
            hand.remove("tryAlternate")
            val previousConfirmed=OrdinaryLink.canAdvance(hand,f,b,now)
            val check=if(!retry&&!hand.optBoolean("skip")&&!previousConfirmed)OrdinaryLink.check(s,f,b,hand,now)
                else OrdinaryLink.Check.Blocked
            if(check==OrdinaryLink.Check.Waiting)return wait("核对未闭合的技能链")
            val correction=check==OrdinaryLink.Check.Ready
            val correctionProof=if(correction)OrdinaryLink.correction(hand) else null
            s.remove("smartInput")
            val currentPlan=OrdinaryLink.currentPlan(hand,f,b)
            for((index,link) in links.withIndex()) {
                if(OrdinaryLink.ownsPlan(hand)&&!currentPlan)break
                val row=slots.singleOrNull{it.optInt("action")==link.optInt("action")&&it.optInt("identity")==link.optInt("identity")&&
                    it.optInt("unit")==link.optInt("unit",it.optInt("unit"))}?:break
                if(row.optInt("picked")!=0||row.optBoolean("selectedDefense"))continue
                val last=hand.optInt("linkAt",-1)
                if(!row.optBoolean("playable")||last>index&&!currentPlan||last==index&&!retry&&!correction||
                    correction&&last!=index||last!=index&&link.optBoolean("repairTouched")||hand.optBoolean("skip")||
                    last!=index&&!previousConfirmed)break
                val cutoff=OrdinaryLink.manualCutoff(hand)
                if(!row.has("picked") || f.raw.optJSONObject("lastUserInput")?.optLong("at")?.let{it>=cutoff}==true)break
                val alternate=if(retry && currentPlan && !correction && last==index)
                    OrdinaryLink.coveredFiller(s,hand,f,b,row,link) else null
                val saved=(alternate?:link).optInt("control")
                val control=if(link.optBoolean("guard")) {
                    // A gap earlier in the chain makes *later* attack cards unreachable.
                    // Reconnect an already equipped defense, never re-toggle its portrait.
                    val step=rows(hand,"moves").singleOrNull{it.optInt("action")==row.optInt("action") &&
                        it.optInt("identity")==row.optInt("identity") && it.optBoolean("guard")}
                    val defense=row.optInt("defense")
                    if(!row.optBoolean("equipped") || defense==0 ||
                        (step?.optInt("linkedDefense")!=defense && step?.optInt("blockedDefense")!=defense &&
                            link.optInt("linkedDefense")!=defense) ||
                        f.controls.count{it.id==defense&&it.role=="battle_defense_skill"}!=1)break
                    f.controls.single{it.id==defense&&it.role=="battle_defense_skill"}
                } else {
                    if(link.optBoolean("ordered")&&link.optInt("sends")>=2)break
                    OrdinaryLink.attack(f,b,row,alternate?:link,currentPlan||correction)?:break
                }
                val id=control.id
                if(correction&&correctionProof?.optInt("control")!=id)break
                val needsRelocation=!correction&&(!link.optBoolean("guard")&&id!=saved||last>index)
                val relocation=if(needsRelocation) {
                    if(OrdinaryLink.relocationExpired(s,link,now)) {
                        s.put("status","paused")
                        return wait("原技能槽位置未稳定，已保留当前选招")
                    }
                    OrdinaryLink.relocation(s,f,b,hand,link,control,now)?:return wait("核对原技能槽的新位置")
                } else null
                // A refusal before DOWN never selected a card. Expanding an ordinary
                // hand moves its tail: obtain two fresh samples of the same first gap
                // again, instead of turning both remaining sends into identical holds.
                val gap=if(alternate!=null || currentPlan && !correction && !needsRelocation) {
                    val stable=OrdinaryLink.stableGap(s,hand,f,b,row,control,now)
                    if(stable==null) {
                        if(retry && s.optString("status")!="paused")hand.put("retryLink",true)
                        return CruiseDefense.Decision(true)
                    }
                    if(alternate!=null)OrdinaryLink.commitFiller(hand,link,alternate)
                    stable
                } else null
                OrdinaryLink.clearRelocationWait(link)
                link.put("control",id).put("repairTouched",true)
                if(link.optBoolean("ordered"))link.put("sends",link.optInt("sends")+1)
                if(last!=index)hand.remove("linkRetries")
                hand.put("linkAt",index).put("since",now).put("generation",f.generation)
                s.put("phaseSince",now)
                // A short attack tap needs a stable, rechecked first gap.
                val quick=gap!=null||link.optBoolean("guard")&&b.opt("focused")==false&&
                    (!correction||pending?.optBoolean("quick")!=true)
                val input=JSONObject(link.toString()).put("stage","card").put("picked",0).put("target",0).put("quick",quick)
                if(gap!=null)input.put("ordinaryGap",gap)
                if(cutoff>0)input.put("ordinaryLinkAfter",cutoff)
                if(correctionProof!=null)input.put("ordinaryCorrection",correctionProof)
                if(relocation!=null)input.put("ordinaryRelocation",relocation)
                OrdinaryLink.sent(hand,f,b,input,now)
                s.put("smartInput",input)
                    .put("label","补齐技能链").put("phaseSince",now)
                return CruiseDefense.Decision(true,CruiseBattle.Action(control,PURPOSE))
            }
        } else s.remove("smartInput")
        // Repair an incomplete chain once. Retain the done cursor so that selecting
        // again cannot repeat optional gestures, or undo an E.G.O already equipped.
        if(!focused&&!b.optBoolean("selectedAll")&&!hand.optBoolean("repaired")&&!s.has("egoIntent")&&
            hand.optInt("orders")==0&&moves.length()>0) {
            val defended=slots.filter{it.optBoolean("selectedDefense")}.mapTo(mutableSetOf()){it.optInt("action")}
            if(schedule!=null || hand.optBoolean("slotRebased") || OrdinaryLink.preserve(hand) ||
                rows(hand,"links").any{it.optBoolean("guard")&&it.optInt("linkedDefense")!=0} ||
                rows(hand,"moves").any{ requiredGuard(it) ||
                    it.optBoolean("guard")&&it.optInt("action") in defended })return pass
            val select=CruiseNavigation.battleControl(f,s.optString("policy","winrate"),false)?:return pass
            hand.put("repaired",true)
            s.put("label","自动补齐未选行动")
            return CruiseDefense.Decision(true,CruiseBattle.Action(select,"select"))
        }
        if(orders.isNotEmpty() && !LimbusSmartInput.ordersMatch(b,hand))
            return holdOrder("核对指定技能连线")
        if(rows(hand,"moves").any{requiredGuard(it)||aimedGuard(it)} && !canSubmit(s,b)) {
            if(!hand.has("guardFinalSince"))hand.put("guardFinalSince",now)
            if(CruiseWaitClock.elapsed(s,hand.getLong("guardFinalSince"),now)>4500)s.put("status","paused")
            if(!focused && !OrdinaryLink.canSubmit(s,hand,b))return wait("技能链与原计划不符，已保留选招")
            return wait("核对指定守备与目标，已保留当前选招")
        }
        hand.remove("guardFinalSince")
        // A target tap can unequip an optional attack. Keep the hand lease until
        // the dashboard has really settled. Logging it as done drops tactics data.
        if(focused&&moves.length()>0&&b.opt("selectedAll")==false&&!hand.optBoolean("partial")) {
            if(!hand.has("focusWait"))hand.put("focusWait",now)
            if(CruiseWaitClock.elapsed(s,hand.getLong("focusWait"),now)>6500) {
                s.put("status","paused")
                return wait("集中战仍有空槽，已保留其他连线")
            }
            return wait("核对集中战剩余连线")
        }
        hand.remove("focusWait")
        if(!hand.optBoolean("logged")) {
            hand.put("logged",true)
            // Check the *final* board as well as each individual receipt. Re-selecting
            // after a partial chain must never count a reverted guard as a success.
            val verified=rows(hand,"moves").count{m->
                val current=slots.singleOrNull{it.optInt("action")==m.optInt("action")&&it.optInt("identity")==m.optInt("identity")}
                val target=if(m.optBoolean("guard"))guardTarget(m) else m.optInt("preferred")
                !m.optBoolean("repair")&&current!=null&&(if(m.optBoolean("guard"))current.optBoolean("selectedDefense") &&
                    (!b.optBoolean("focused") || current.optInt("targetAction")!=0)
                    else if(m.optBoolean("ordered"))orderMatches(current,m)
                    else current.optInt("picked")==m.optInt("control"))&&
                    (!b.optBoolean("focused")||target==0||target==current.optInt("targetAction"))
            }
            hand.put("confirmed",verified)
            val note="turn="+b.optInt("round")+
                " slots="+slots.size+" controllable="+slots.count{it.optBoolean("playable")}+
                " cards="+slots.sumOf{rows(it,"hand").size}+" planned="+moves.length()+
                " orders="+orders.size+" partial="+hand.optBoolean("partial")+" assists="+hand.optInt("assists")+" confirmed="+verified+" skipped="+(moves.length()-verified)+" repaired="+hand.optBoolean("repaired")
            s.put("smartEvidence",note)
            runCatching{com.example.limbuszhcn.PersistentDiagnosticLog.info("BybusCruise","SmartP "+note)}
        }
        return pass
    }
}
