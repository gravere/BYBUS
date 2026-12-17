package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusSmartInput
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
        s.remove("smartNext");s.remove("helmBase");s.remove("helmFloor");s.remove("floorReadAt")
    }
    fun finished(s:JSONObject) {
        clear(s)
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
        finished(s)
        for(key in listOf("battlePhase","egoIntent","egoLedger","defenseRound","defenseRunScope",
            "defenseWaiting","smartAbsent","takeoverRequested",CruiseBattleReceipt.KEY))s.remove(key)
        s.put("smartBetweenBattles",true).put("status","waiting").put("label","等待下一场战斗")
    }
    fun clear(s:JSONObject) {
        s.remove(KEY);s.remove("smartInput");s.remove("smartReading")
    }
    fun rejected(s:JSONObject,p:JSONObject,r:JSONObject):Boolean {
        if(p.optString("purpose")!=PURPOSE||p.optString("id")!=r.optString("id")||r.optBoolean("delivered")||
            !r.has("attempted")||r.optBoolean("attempted"))return false
        val hand=s.optJSONObject(KEY)?:return false
        // Link repair runs after the last move, so the ordinary card retry cursor
        // cannot see it. Re-arm only this verified, never-delivered link.
        val index=hand.optInt("linkAt",-1)
        val link=hand.optJSONArray("links")?.optJSONObject(index)
        val input=s.optJSONObject("smartInput")
        val transient=r.optString("reason") in setOf("occluded","target_missing","target_unlocated",
            "target_disabled","battle_hand_changed","hit_test_pending","capture_incomplete","skill_slot_changed")
        if(OrdinaryGuard.rejected(hand,input,transient))return true
        if(transient && input?.optString("stage")=="card" && input.optInt("skill")>0 && hand.optInt("orders")>0) {
            val order=rows(hand,"links").singleOrNull { it.optBoolean("ordered") &&
                it.optInt("action")==input.optInt("action") && it.optInt("identity")==input.optInt("identity") &&
                it.optInt("skill")==input.optInt("skill") }
            // Before DOWN nothing was delivered. Do not spend the second touch
            // on the same unavailable pair if the target only appears on opening.
            if(order!=null) {
                order.put("sends",(order.optInt("sends")-1).coerceAtLeast(0))
                if(input.optInt("slotEnd")!=0)order.put("openFirst",true)
            }
        }
        if(transient && link!=null && input!=null &&
            input.optString("stage")=="card" && input.optInt("picked",-1)==0 &&
            listOf("action","identity","control").all { link.optInt(it)!=0 && link.optInt(it)==input.optInt(it) } &&
            link.optInt("skill",-1)==input.optInt("skill",-2)) {
            // Keep a single retry budget per slot, including a change of card.
            val retries=hand.optInt("linkRetries")
            if(retries<2) {
                hand.put("retryLink",true).put("linkRetries",retries+1)
                if(retries==1 && r.optString("reason")=="occluded" && link.has("alternate"))
                    hand.put("tryAlternate",true)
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
        if(transient && input?.optString("stage")=="open" && hand.has("preparing")) {
            val step=hand.optJSONArray("moves")?.optJSONObject(hand.optInt("preparing",-1))
            if(step!=null && step.optInt("action")==input.optInt("action") &&
                step.optInt("identity")==input.optInt("identity") && !step.optBoolean("openRetried")) {
                step.remove("opened")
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
        val scope=listOf(s.optInt("planStep"),s.optInt("completedInStep"),f.pid,b.optInt("controllerId")).joinToString(":")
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

    private fun queue(s:JSONObject,f:CruiseFrame,b:JSONObject,p:SmartPolicy):JSONObject {
        // Unity pools action views. Its backing list may have a different order than
        // the chain (especially at equal speed). Never edit to the left of an earlier edit.
        val raw=rows(b,"defenseSlots")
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
        val moves=if(p.scripted) guardSlots(p,visual?:raw).filterNot{it.optBoolean("selectedDefense")}.map{
            SmartPlanner.Pick(it.getInt("action"),it.getInt("identity"),guard=true,source=p.guardLabel())
        } else SmartPlanner.plan(b,p,visual,held,orders).filterNot{it.action in held}
        val slots=(visual?:raw).associateBy{it.optInt("action")}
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
                .put("ordered",action in orders)
                .put("preferred",m.target).put("cover",m.cover).put("original",row.optInt("targetAction")))
        }
        // Keep the original attack and its enemy action together. Re-running P to
        // repair a focused selection would also replace already equipped guards.
        val links=JSONArray()
        if(moves.isNotEmpty()||orders.isNotEmpty())for(row in slots.values) {
            val action=row.optInt("action")
            // An attack saved before a scheduled guard is never a valid fallback
            // for that slot. It would break the very chain we are repairing.
            val link=JSONObject().put("action",action).put("identity",row.optInt("identity"))
            if(desired[action]?.guard==true || row.optBoolean("selectedDefense")) {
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
            if(!p.scripted && !b.optBoolean("focused") && action !in held) {
                cards.singleOrNull{it.optInt("id")!=picked.optInt("id") && it.optInt("id")!=0 && it.optInt("skill")>0}
                    ?.let{link.put("alternate",it.optInt("id")).put("alternateSkill",it.optInt("skill"))}
            }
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
                    " joint="+moves.count{it.source==SmartFamily.Allies.title}+
                    " unmodeled="+hints.joinToString(","))}
            received
        }
        return JSONObject().put("scope",scope(f,b)).put("focused",b.optBoolean("focused")).put("links",links).put("orders",orders.size).put("moves",plan).put("observation",summary).put("at",0)
            .also{s.put(KEY,it)}
    }

    // Stage candidates only. Consent remains specific to the active rule and is rechecked on live input.
    fun prepareEgos(s:JSONObject,b:JSONObject,opts:CruiseBattleOptions):Boolean {
        if(!opts.smart.enabled||s.has("egoIntent"))return false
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
                rule.venue.accepts(b) && b.optInt("round") in rule.from..rule.to &&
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

    fun canSubmit(s:JSONObject,b:JSONObject):Boolean {
        val schedule=schedule(s)?:return true
        when(schedule.guardThisTurn(b)) {
            null -> return false
            false -> return true
            true -> Unit
        }
        val slots=rows(b,"defenseSlots")
        if(!b.optBoolean("selectedAll")||!complete(b)||slots.none{it.optBoolean("playable")||it.optBoolean("selectedDefense")})return false
        if(ThrillTempo.attack(s,b))return true
        return guardSlots(schedule,slots).all{it.optBoolean("selectedDefense")}
    }
    fun startLabel(s:JSONObject,f:CruiseFrame):String {
        val b=f.raw.optJSONObject("battle")?:return "正在开始回合"
        if(ThrillTempo.attack(s,b))return "快感 · 改用胜率进攻"
        schedule(s)?.takeIf{it.guardThisTurn(b)==true}?.let{return it.guardLabel()+" · 已确认"}
        val hand=s.optJSONObject(KEY)?.takeIf{enabled(s)&&it.optString("scope")==scope(f,b)&&it.optBoolean("logged")}
            ?:return "正在开始回合"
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
        if(!com.lody.virtual.client.automation.LimbusHelmCapture.needsHand(opts?.optJSONObject("smart")))return pass
        val b=f.raw.optJSONObject("battle")?:return pass
        if(!b.optBoolean("active")||!b.optBoolean("turnKnown")||b.optInt("controllerId")==0||
            b.optJSONObject("ego")?.optBoolean("open")==true||s.has("egoIntent"))return pass
        fun wait(message:String):CruiseDefense.Decision {
            s.put("label",message)
            return CruiseDefense.Decision(true)
        }
        val schedule=schedule(s)
        if(schedule!=null&&schedule.guardThisTurn(b)!=true)return pass
        var hand=s.optJSONObject(KEY)?.takeIf{it.optString("scope")==scope(f,b)}
        if(hand==null) {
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
            hand=queue(s,f,b,policy).put("partial",partial)
            if(pending!=null) {
                // On resume, resolve the one open reticle before touching another portrait.
                val sequence=rows(hand,"moves").sortedBy{it.optInt("action")!=pending.optInt("action")}
                sequence.firstOrNull{it.optInt("action")==pending.optInt("action")}?.put("guardControl",pending.optInt("defense"))
                hand.put("moves",JSONArray(sequence)).put("stage","card").put("since",now)
                    .put("generation",f.generation)
                return wait("恢复当前守备目标")
            }
        }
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
        // A resumed, already linked board can drop every optional tactics row.
        // The controller and its unique Start still prove readiness. Never relax
        // a required guard, an in-flight edit or a different turn's checks.
        if(incomplete && schedule==null && hand.optInt("orders")==0 && hand.optInt("at")==moves.length() && moves.length()>0 &&
            !hand.has("stage") && !hand.has("preparing") && !s.has("pending") &&
            f.generation>hand.optLong("generation") &&
            CruiseNavigation.battleControl(f,s.optString("policy","winrate"),true)!=null) {
            hand.remove("waitingSince");hand.remove("retryLink");hand.remove("tryAlternate")
            hand.put("boardReady",true)
            s.remove("smartInput")
            return pass
        }
        if((!hand.optBoolean("partial") || hand.optInt("orders")>0) && moves.length()>0 && incomplete) {
            if(!hand.has("waitingSince"))hand.put("waitingSince",now)
            if(CruiseWaitClock.elapsed(s,hand.getLong("waitingSince"),now)>35_000) {
                s.put("status","paused").put("label","未读全本回合行动槽，已保留当前选招")
                return CruiseDefense.Decision(true)
            }
            return wait("正在重新读取行动槽")
        }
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
            if(step.optBoolean("guard") && live?.optBoolean("selectedDefense")==true)
                step.put("linkedDefense",live.optInt("defense"))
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
            if(previous>=0) {
                val m=moves.getJSONObject(previous)
                val live=slots.singleOrNull{it.optInt("action")==m.optInt("action")&&it.optInt("identity")==m.optInt("identity")}
                if(!hand.optBoolean("skip")&&live!=null&&
                    (f.generation<=hand.optLong("generation")||!live.optBoolean("equipped")&&!live.optBoolean("selectedDefense"))&&
                    now-hand.optLong("since")<1600)return wait("核对守备")
                hand.remove("preparing");hand.remove("skip");s.remove("smartInput")
            }
            if(b.optBoolean("selectedAll"))for(i in previous+1 until moves.length()) {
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
        fun satisfied(order:JSONObject,row:JSONObject?)=row!=null && LimbusSmartInput.orderedSkill(row,order) &&
            (!focused || order.optInt("preferred")==0 || order.optInt("preferred")==row.optInt("targetAction"))
        fun holdOrder(message:String):CruiseDefense.Decision {
            if(!hand.has("orderWait"))hand.put("orderWait",now)
            if(CruiseWaitClock.elapsed(s,hand.getLong("orderWait"),now)<3500)return wait(message)
            s.put("status","paused").put("smartEvidence","turn="+b.optInt("round")+" orders="+orders.size+
                " attempts="+orders.sumOf{it.optInt("sends")}+" unresolved")
            return wait("指定技能未确认，已保留连线，未重新自动选招")
        }
        while(true) {
            if(hand.optInt("at")>=moves.length()) {
                // Audit the board, not just the last touch. A later drawer can
                // invalidate an earlier receipt. Repair only that specific action.
                if(orders.isNotEmpty() && (focused || b.optBoolean("selectedAll"))) {
                    val missed=orders.firstOrNull{order->
                        !satisfied(order,slots.singleOrNull{it.optInt("action")==order.optInt("action")})}
                    if(missed!=null) {
                        val live=slots.singleOrNull{it.optInt("action")==missed.optInt("action")}
                        if(live==null || !live.optBoolean("playable") || bindOrder(missed,live)==0 ||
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
                if(!focused||b.optBoolean("selectedAll")||hand.optBoolean("repaired")||moves.length()==0)break
                hand.put("repaired",true)
                for(link in rows(hand,"links")) {
                    if(link.optBoolean("ordered"))continue
                    val row=slots.singleOrNull{it.optInt("action")==link.optInt("action")&&
                        it.optInt("identity")==link.optInt("identity")}?:continue
                    if(!row.optBoolean("playable")||row.optBoolean("selectedDefense")||
                        row.optInt("picked")!=0||link.optInt("original")==0)continue
                    moves.put(link.put("source","补齐集中遭遇战连线").put("repair",true))
                }
                if(hand.optInt("at")>=moves.length())break
            }
            val m=moves.getJSONObject(hand.getInt("at"))
            val row=slots.singleOrNull{it.optInt("action")==m.getInt("action")&&it.optInt("identity")==m.getInt("identity")}
            val elapsed=now-hand.optLong("since")
            if(focused&&!hand.optBoolean("skip")&&hand.has("stage")&&elapsed<1600&&
                (row==null||!row.optBoolean("playable")||!b.optBoolean("defenseComplete")))return wait("核对行动槽")
            val order=if(m.optBoolean("ordered"))orders.singleOrNull{it.optInt("action")==m.optInt("action")}else null
            if(order!=null && (row==null || !row.optBoolean("playable") || hand.optBoolean("skip")))
                return holdOrder("等待指定技能栏就绪")
            if(row==null||!row.optBoolean("playable")||hand.optBoolean("skip")){advance(false);continue}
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
            val guard=m.optBoolean("guard")
            val selected=when {
                guard->row.optBoolean("selectedDefense")
                order!=null->LimbusSmartInput.orderedSkill(row,m)
                else->row.optInt("picked")==m.getInt("control")
            }
            val preferred=m.optInt("preferred")
            val targetOk=preferred==0||row.optInt("targetAction")==preferred||!b.optBoolean("focused")
            if(m.optBoolean("cover")&&stage.isEmpty()&&!targetOk){
                val mask=targets.singleOrNull{it.optInt("action")==preferred}?.optJSONArray("helpers")
                if(!b.optBoolean("selectedAll")||mask==null||mask.length()>24||
                    (0 until mask.length()).none{mask.optInt(it)==row.optInt("action")}||
                    !selected||row.optInt("incoming",-1)!=0||row.optInt("targetAction")!=m.optInt("original")||
                    slots.any{it.optInt("targetAction")==preferred}){
                    advance(false);continue
                }
            }
            fun enemy(action:Int)=targets.singleOrNull{it.optInt("action")==action}
            val wanted=enemy(preferred)?.takeIf{!m.optBoolean("cover")||
                slots.none{other->other!==row&&other.optInt("targetAction")==preferred}}
                ?:if(guard)FocusedGuard.target(targets,m.optInt("original"),row) else enemy(m.optInt("original"))
            if(stage.isNotEmpty()&&f.generation<=hand.optLong("generation")) {
                if(elapsed<1800)return wait("核对选招")
                advance(false);continue
            }
            val linked=focused&&row.optInt("targetAction")!=0&&
                (stage!="target"||row.optInt("targetAction")==s.optJSONObject("smartInput")?.optInt("target"))
            if(selected&&(b.optBoolean("selectedAll")||!focused||linked)&&(targetOk||order==null&&stage.isNotEmpty())) {
                if(order!=null) {
                    m.put("control",row.optInt("picked"))
                    hand.remove("orderWait")
                }
                advance(targetOk);continue
            }
            fun send(kind:String,id:Int,role:String):CruiseDefense.Decision? {
                val control=f.controls.singleOrNull{it.id==id&&it.role==role}?:return null
                if(order!=null && kind=="target" && bindOrder(m,row)==0)
                    return holdOrder("正在核对选招来源")
                if(order!=null && kind=="card") {
                    if(order.optInt("sends")>=2)return holdOrder("核对指定技能")
                    order.put("sends",order.optInt("sends")+1)
                }
                if(focused&&guard&&kind=="card"&&!m.has("guardControl"))m.put("guardControl",id)
                hand.put("stage",kind).put("since",now).put("generation",f.generation)
                val quick=kind=="card"&&b.has("focused")&&!b.optBoolean("focused")&&b.optBoolean("selectedAll")&&
                    row.optInt("picked")!=0&&!m.optBoolean("corrected")
                s.put("smartInput",JSONObject().put("stage",kind).put("quick",quick).put("action",m.getInt("action"))
                    .put("identity",m.getInt("identity")).put("picked",row.optInt("picked"))
                    .put("skill",m.optInt("skill")).put("control",id).put("target",wanted?.optInt("action")?:0))
                if(focused && order!=null && kind=="target")
                    s.getJSONObject("smartInput").put("sourceControl",m.optInt("control"))
                if(focused && order!=null && kind=="card" && wanted!=null && !order.optBoolean("openFirst")) {
                    // Link two live controls in one gesture. The guest probes both
                    // centres again in the DOWN frame, including the exact target.
                    val input=s.getJSONObject("smartInput").put("slotEnd",wanted.optInt("control"))
                    if(!LimbusSmartInput.canLink(f.raw,input))input.remove("slotEnd")
                }
                s.put("label",(if(s.optBoolean("smartOnly"))"" else "领航 · ")+m.getString("source")).put("phaseSince",now)
                return CruiseDefense.Decision(true,CruiseBattle.Action(control,PURPOSE))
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
                        (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:-1)<hand.optLong("since")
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
            if(stage=="card"||stage=="target"||guardPending) {
                if((stage=="card"||stage=="open"&&guardPending)&&focused&&!b.optBoolean("selectedAll")&&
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
                if(focused&&guard&&!b.optBoolean("selectedAll")&&row.optBoolean("equipped")&&
                    !selected&&row===FocusedGuard.missing(slots)&&schedule!=null) {
                    if(elapsed<2800)return wait("核对当前守备的目标")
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
            val links=rows(hand,"links")
            val pending=s.optJSONObject("smartInput")
            val retry=hand.optBoolean("retryLink")
            if(retry) {
                val elapsed=now-hand.optLong("since")
                if(elapsed<550||f.generation<=hand.optLong("generation")&&elapsed<1800)
                    return wait("等待技能栏展开")
                hand.remove("retryLink")
                if(f.generation<=hand.optLong("generation"))hand.put("skip",true)
            }
            if(!retry&&pending!=null&&!hand.optBoolean("skip")&&
                slots.any{it.optInt("action")==pending.optInt("action")&&it.optInt("picked")==0&&!it.optBoolean("selectedDefense")}&&
                now-hand.optLong("since")<1100)return wait("核对技能链")
            val tryAlternate=retry && hand.optBoolean("tryAlternate")
            hand.remove("tryAlternate")
            s.remove("smartInput")
            for((index,link) in links.withIndex()) {
                val row=slots.singleOrNull{it.optInt("action")==link.optInt("action")&&it.optInt("identity")==link.optInt("identity")}?:break
                if(row.optInt("picked")!=0||row.optBoolean("selectedDefense"))continue
                val last=hand.optInt("linkAt",-1)
                if(!row.optBoolean("playable")||last>index||last==index&&!retry||hand.optBoolean("skip"))break
                if(!row.has("picked") || f.raw.optJSONObject("lastUserInput")?.optLong("at")?.let{it>=hand.optLong("since")}==true)break
                val role:String
                if(link.optBoolean("guard")) {
                    // A gap earlier in the chain makes *later* attack cards unreachable.
                    // Reconnect an already equipped defense, never re-toggle its portrait.
                    val step=rows(hand,"moves").singleOrNull{it.optInt("action")==row.optInt("action") &&
                        it.optInt("identity")==row.optInt("identity") && it.optBoolean("guard")}?:break
                    val defense=row.optInt("defense")
                    if(!row.optBoolean("equipped") || defense==0 ||
                        (step.optInt("linkedDefense")!=defense && step.optInt("blockedDefense")!=defense) ||
                        f.controls.count{it.id==defense&&it.role=="battle_defense_skill"}!=1)break
                    role="battle_defense_skill"
                    link.put("control",defense)
                } else {
                    val cards=rows(row,"hand")
                    if(link.optBoolean("ordered") && (bindOrder(link,row)==0 || link.optInt("sends")>=2))break
                    if(cards.count{it.optInt("id")==link.optInt("control")&&it.optInt("skill")==link.optInt("skill")}!=1)break
                    if(tryAlternate && last==index && !row.optBoolean("equipped") &&
                        cards.count{it.optInt("id")==link.optInt("alternate")&&it.optInt("skill")==link.optInt("alternateSkill")}==1 &&
                        attackRole(link.optInt("alternate"))!=null) {
                        link.put("control",link.getInt("alternate")).put("skill",link.getInt("alternateSkill"))
                        hand.put("usedAlternate",true)
                    }
                    role=attackRole(link.optInt("control"))?:break
                }
                val id=link.getInt("control")
                if(link.optBoolean("ordered"))link.put("sends",link.optInt("sends")+1)
                if(last!=index)hand.remove("linkRetries")
                hand.put("linkAt",index).put("since",now).put("generation",f.generation)
                s.put("phaseSince",now)
                s.put("smartInput",JSONObject(link.toString()).put("stage","card").put("picked",0).put("target",0))
                    .put("label","补齐技能链").put("phaseSince",now)
                return CruiseDefense.Decision(true,CruiseBattle.Action(f.controls.single{it.id==id&&it.role==role},PURPOSE))
            }
        } else s.remove("smartInput")
        // Repair an incomplete chain once. Retain the done cursor so that selecting
        // again cannot repeat optional gestures, or undo an E.G.O already equipped.
        if(!focused&&!b.optBoolean("selectedAll")&&!hand.optBoolean("repaired")&&!s.has("egoIntent")&&
            hand.optInt("orders")==0&&moves.length()>0) {
            val defended=slots.filter{it.optBoolean("selectedDefense")}.mapTo(mutableSetOf()){it.optInt("action")}
            if(schedule!=null||rows(hand,"moves").any{it.optBoolean("guard")&&it.optInt("action") in defended})return pass
            val select=CruiseNavigation.battleControl(f,s.optString("policy","winrate"),false)?:return pass
            hand.put("repaired",true)
            s.put("label","自动补齐未选行动")
            return CruiseDefense.Decision(true,CruiseBattle.Action(select,"select"))
        }
        if(orders.isNotEmpty() && !LimbusSmartInput.ordersMatch(b,hand))
            return holdOrder("核对指定技能连线")
        if(!hand.optBoolean("logged")) {
            hand.put("logged",true)
            // Check the *final* board as well as each individual receipt. Re-selecting
            // after a partial chain must never count a reverted guard as a success.
            val verified=rows(hand,"moves").count{m->
                val current=slots.singleOrNull{it.optInt("action")==m.optInt("action")&&it.optInt("identity")==m.optInt("identity")}
                !m.optBoolean("repair")&&current!=null&&(if(m.optBoolean("guard"))current.optBoolean("selectedDefense")
                    else if(m.optBoolean("ordered"))LimbusSmartInput.orderedSkill(current,m)
                    else current.optInt("picked")==m.optInt("control"))&&
                    (!b.optBoolean("focused")||m.optInt("preferred")==0||m.optInt("preferred")==current.optInt("targetAction"))
            }
            hand.put("confirmed",verified)
            val note="turn="+b.optInt("round")+
                " slots="+slots.size+" controllable="+slots.count{it.optBoolean("playable")}+
                " cards="+slots.sumOf{rows(it,"hand").size}+" planned="+moves.length()+
                " orders="+orders.size+" partial="+hand.optBoolean("partial")+" confirmed="+verified+" skipped="+(moves.length()-verified)+" repaired="+hand.optBoolean("repaired")
            s.put("smartEvidence",note)
            runCatching{com.example.limbuszhcn.PersistentDiagnosticLog.info("BybusCruise","SmartP "+note)}
        }
        return pass
    }
}
