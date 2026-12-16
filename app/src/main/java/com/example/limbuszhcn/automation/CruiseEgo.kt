package com.example.limbuszhcn.automation

import com.example.limbuszhcn.PersistentDiagnosticLog
import com.lody.virtual.client.automation.LimbusEgoInput
import org.json.JSONArray
import org.json.JSONObject

/** A selected E.G.O is confirmed from the game, never from a successful touch receipt. */
internal object CruiseEgo {
    data class Decision(val handled:Boolean,val action:CruiseBattle.Action?=null)
    private fun rows(a:JSONArray?)=(0 until (a?.length()?:0)).mapNotNull{a?.optJSONObject(it)}
    internal fun usable(candidate:JSONObject?,rule:CruiseEgoRule)=
        LimbusEgoInput.playable(LimbusEgoInput.resolveMode(candidate,rule.json()))
    // Project only the pending action's evidence. No raw frame, display labels, team, or account data.
    private fun recordTimeout(s:JSONObject,f:CruiseFrame,battle:JSONObject,intent:JSONObject,rule:CruiseEgoRule?,reason:String) {
        val action=intent.optInt("action");val sentAt=intent.optLong("sentAt")
        val phase=intent.optString("phase").takeIf{it in setOf("opening","selecting","confirming","chaining","restoring")}
        val previous=s.optJSONObject("egoTimeout")
        if(previous!=null&&previous.optInt("action")==action&&previous.optLong("sentAt")==sentAt&&previous.optString("reason")==reason)return
        val ego=battle.optJSONObject("ego")
        val slot=rows(ego?.optJSONArray("slots")).singleOrNull{it.optInt("action")==action}
        val candidate=rule?.let{r->rows(slot?.optJSONArray("candidates")).singleOrNull{it.optInt("id")==r.ego}}
        val choice=rule?.let{r->rows(ego?.optJSONArray("choices")).singleOrNull{it.optInt("action")==action&&it.optInt("ego")==r.ego}}
        val intendedMode=intent.optString("mode",rule?.mode?.name.orEmpty())
        val mode=(if(ego?.optBoolean("open")==true)choice else candidate)
            ?.optJSONObject(if(intendedMode=="Awakening")"awakening" else "overclock")
        val target=intent.optInt("target")
        val targets=rows(battle.optJSONArray("defenseTargets"))
        val targetControl=targets.singleOrNull{target!=0&&it.optInt("action")==target}?.optInt("control")?:0
        val next=if(rule==null||ego==null)0 else com.lody.virtual.client.automation.LimbusEgoInput.nextSlot(intent,ego,rule.json())
        fun number(source:JSONObject?,name:String)=source?.opt(name) as? Int
        fun flag(source:JSONObject?,name:String)=source?.opt(name) as? Boolean
        val input=s.optJSONObject("lastInput")
        val purpose=input?.optString("purpose")?.takeIf{it in setOf("battle_ego_open","battle_ego_select","battle_ego_confirm",
            "battle_ego_restore","battle_ego_target","battle_ego_slot")}
        val evidence=JSONObject().put("reason",reason).put("phase",phase).put("sentAt",sentAt)
            .put("action",action).put("controller",battle.optInt("controllerId")).put("round",battle.optInt("round"))
            .put("active",battle.optBoolean("active")).put("turnKnown",battle.optBoolean("turnKnown"))
            .put("selectedAll",battle.optBoolean("selectedAll")).put("endEnabled",battle.optBoolean("endEnabled"))
            .put("egoPresent",ego!=null).put("open",flag(ego,"open")).put("focused",flag(ego,"focused"))
            .put("slotPresent",slot!=null).put("choicePresent",choice!=null).put("candidatePresent",candidate!=null)
            .put("identity",rule?.identity).put("ego",rule?.ego).put("mode",intendedMode)
            .put("selected",number(slot,"selected")).put("selectedSkill",number(slot,"selectedSkill"))
            .put("unitUncontrollable",flag(slot,"unitUncontrollable")).put("portraitUncontrollable",flag(slot,"portraitUncontrollable"))
            .put("selectedMode",slot?.optString("mode")?.takeIf{it in setOf("Awakening","StableOverclock","UnstableOverclock","Unknown")})
            .put("confirmDelivered",intent.optBoolean("confirmDelivered")).put("chainSent",intent.optInt("chainSent")).put("linkRetries",intent.optInt("linkRetries"))
            .put("observedSlot",rows(ego?.optJSONArray("chain")).singleOrNull{it.optInt("action")==action}?.optInt("selectedControl"))
            .put("awakeId",number(candidate,"awakeId")).put("erosionId",number(candidate,"erosionId"))
            .put("repeatHold",intent.optBoolean("repeatHold"))
            .put("equippedKnown",flag(candidate,"equippedKnown")).put("equipped",flag(candidate,"equipped"))
            .put("equippedSlot",number(candidate,"equippedSlot")).put("equippedSkill",number(candidate,"equippedSkill"))
            .put("equippedMode",candidate?.optString("equippedMode")?.takeIf{it in setOf("Awakening","StableOverclock","UnstableOverclock","Unknown")})
            .put("known",flag(mode,"known")).put("available",flag(mode,"available"))
            .put("unstable",flag(mode,"unstableAvailable")).put("solo",flag(mode,"confirmedSolo"))
            .put("sanityAfter",number(mode,"sanityAfter")).put("friendlyFire",flag(mode,"friendlyFire"))
            .put("ignoreSanityThreshold",rule?.ignoreSanityThreshold).put("minSanityAfter",rule?.minSanityAfter)
            .put("nextSlot",next).put("nextSlotVisible",next!=0&&f.controls.any{it.id==next&&it.role in setOf("battle_ego_slot","battle_defense_skill")})
            .put("target",target).put("targetControl",targetControl).put("targetCount",targets.size)
            .put("targetVisible",targetControl!=0&&f.controls.any{it.id==targetControl&&it.role=="battle_defense_target"})
            .put("targetSent",intent.optBoolean("targetSent")).put("lastPurpose",purpose)
            .put("lastDelivered",if(purpose!=null)flag(input,"delivered") else null)
        s.put("egoTimeout",evidence)
        runCatching{PersistentDiagnosticLog.info("BybusCruise","EgoTimeout $evidence")}
    }
    fun acceleration(s:JSONObject,f:CruiseFrame):CruiseBattle.Action? {
        if(!CruiseBattleOptions.parse(s.optJSONObject("battleOptions")).accelerateEgo)return null
        val id=f.raw.optJSONObject("battle")?.optInt("egoAnimation")?:0
        val control=f.controls.singleOrNull{it.id==id&&it.role=="battle_ego_hold"}?:return null
        s.put("label","播放 E.G.O · 长按加速")
        return CruiseBattle.Action(control,"battle_ego_speed",holdMs=900)
    }
    private val rabbitDefault by lazy { MirrorGuide.Rabbit.battle().freeze() }
    private val retryRabbitDefault by lazy {
        rabbitDefault.copy(egoRules=listOf(rabbitDefault.egoRules.single().copy(shortage=CruiseEgoShortage.Retry)))
    }
    // Recognize only the shipped short/long templates. Never shorten a user's custom rule.
    private val rabbitDefaults by lazy {
        listOf(rabbitDefault,retryRabbitDefault).flatMap { opts ->
            listOf(opts,opts.copy(egoRules=listOf(opts.egoRules.single().copy(toTurn=4))))
        }
    }
    internal fun skipSoloRepeat(s:JSONObject,battle:JSONObject,options:CruiseBattleOptions,used:Int):Boolean {
        if(used<=0||MirrorGuide.active(s)!=MirrorGuide.Rabbit||options !in rabbitDefaults)return false
        val enemies=battle.optInt("enemyCount")
        if(enemies in 2..64)return false
        // The Knight's second phase can expose one body while a guest is present.
        // This only permits another check. The live card still decides the form.
        val lineup=s.optJSONObject("rabbitLineup")
        return !(options==rabbitDefault&&enemies==1&&battle.optInt("round") in 2..3&&
            lineup?.optInt("stage")==2068201&&lineup.optInt("verified")==1&&
            battle.optJSONObject("ego")?.optInt("theme")==1119)
    }

    fun next(s:JSONObject,f:CruiseFrame,now:Long):Decision {
        val options=CruiseBattleOptions.parse(s.optJSONObject("battleOptions"))
        val rules=options.egoRules
        if(rules.isEmpty())return Decision(false)
        val battle=f.raw.optJSONObject("battle")?:return Decision(false)
        if(!battle.optBoolean("active")||!battle.optBoolean("turnKnown")) {
            val pending=s.optJSONObject("egoIntent")?:return Decision(false)
            // An opening/closing selector can hide the operation layer for a frame.
            // Keep ownership, send no input from stale data, and use the E.G.O deadline.
            if(CruiseWaitClock.elapsed(s,pending.optLong("sentAt",now),now)>8000) {
                recordTimeout(s,f,battle,pending,rules.getOrNull(pending.optInt("rule",-1)),"turnUnavailable")
                s.put("status","paused").put("label","E.G.O 选择结果未确认，已暂停")
            }
            else s.put("label","等待 E.G.O 窗口")
            return Decision(true)
        }
        val scope="${s.optInt("planStep")}:${s.optInt("completedInStep")}:${f.pid}:${battle.optInt("controllerId")}"
        val round=battle.optInt("round")
        var ledger=s.optJSONObject("egoLedger")
        if(ledger==null||ledger.optString("scope")!=scope||round<ledger.optInt("round")) {
            ledger=JSONObject().put("scope",scope).put("round",round).put("uses",JSONObject()).put("done",JSONObject())
            s.put("egoLedger",ledger);s.remove("egoIntent")
        }
        if(round!=ledger.optInt("round")) {
            ledger.put("round",round).put("done",JSONObject());ledger.remove("waiting");s.remove("egoIntent")
        }
        val done=ledger.getJSONObject("done");val uses=ledger.getJSONObject("uses")
        val deferred=ledger.optJSONObject("deferred")?:JSONObject().also{ledger.put("deferred",it)}
        fun shortage(key:String,rule:CruiseEgoRule,result:String) {
            if(result=="Shortage"&&rule.shortage==CruiseEgoShortage.Retry)deferred.put(key,true)
        }
        fun pendingObservation(key:String,reason:String):Boolean {
            if(done.has(key))return false
            val waits=ledger.optJSONObject("waiting")?:JSONObject().also{ledger.put("waiting",it)}
            val first=waits.optJSONObject(key)?:JSONObject().put("at",now).put("frameAt",f.elapsed).also{waits.put(key,it)}
            if(CruiseWaitClock.elapsed(s,first.optLong("at"),now)<2500) {
                s.put("label","读取指定 E.G.O 使用条件");return true
            }
            // Missing optional data must not silently discard a first-turn rule
            // on its initial capture. Once bounded waiting expires, report why.
            done.put(key,reason);s.put("egoSkipReason","指定 E.G.O 数据尚未就绪，沿用当前选招")
            runCatching{PersistentDiagnosticLog.info("BybusCruise","EgoRule round=$round rule=$key reason=$reason")}
            return false
        }
        val ego=battle.optJSONObject("ego")
        if(ego==null) {
            if(rules.withIndex().any{(i,r)->!done.has(i.toString())&&r.inWindow(round,deferred.optBoolean(i.toString()))&&uses.optInt(i.toString())<r.maxUses}&&
                pendingObservation("capture","egoMissing"))return Decision(true)
            s.put("egoSkipReason","当前画面尚未提供 E.G.O 选招数据")
            return Decision(false)
        }
        val slots=rows(ego.optJSONArray("slots"))
        val choices=rows(ego.optJSONArray("choices"))
        val intent=s.optJSONObject("egoIntent")
        fun wait(label:String):Decision {s.put("label",label);return Decision(true)}
        fun pause(label:String):Decision {s.put("status","paused");return wait(label)}
        fun act(control:CruiseControl,purpose:String,hold:Int=0):Decision {
            s.optJSONObject("egoIntent")?.put("sentAt",now)?.put("generation",f.generation)?.put("frameAt",f.elapsed)
            return Decision(true,CruiseBattle.Action(control,purpose,holdMs=hold))
        }
        if(intent!=null) {
            val i=intent.optInt("rule",-1);val rule=rules.getOrNull(i)?:return pause("E.G.O 配置已变化，已暂停")
            fun examinedPause(reason:String,label:String):Decision {
                recordTimeout(s,f,battle,intent,rule,reason)
                return pause(label)
            }
            if(intent.optInt("rejectedInputs")>=6)return examinedPause("inputsRejected","E.G.O 操作持续受阻，已暂停")
            val slot=slots.singleOrNull{it.optInt("action")==intent.optInt("action")}
            val selected=LimbusEgoInput.selectedAsRequested(intent,slot,rule.json())
            if(selected&&!ego.optBoolean("open")&&battle.optBoolean("selectedAll")&&battle.optBoolean("endEnabled")) {
                deferred.remove(i.toString());done.put(i.toString(),"selected");s.remove("egoIntent")
                return wait("E.G.O 已确认")
            }
            val age=CruiseWaitClock.elapsed(s,intent.optLong("sentAt",now),now)
            // Geometry generations can remain unchanged after selecting a skill.
            // A newer capture of that same page can already expose its target picker.
            if(f.generation<=intent.optLong("generation")&&f.elapsed<=intent.optLong("frameAt"))return wait("等待 E.G.O 选择")
            val phase=intent.optString("phase")
            if(phase in setOf("opening","selecting")&&slot?.optInt("identity")==rule.identity&&
                com.lody.virtual.client.automation.LimbusEgoInput.isForcedSlot(slot)) {
                // If the state changes after opening a card, keep ownership of
                // that in-flight intent rather than assuming it can be dropped.
                return if(age>8000)examinedPause("slotForced","E.G.O 行动槽不可控制，已暂停") else wait("等待可控制的 E.G.O 行动槽")
            }
            if(phase=="opening"&&!ego.optBoolean("open")&&slot!=null&&slot.optInt("selected")==0&&age>=1500&&intent.optInt("openRetries")<2) {
                val candidate=rows(slot.optJSONArray("candidates")).singleOrNull{it.optInt("id")==rule.ego}
                val control=f.controls.singleOrNull{it.id==slot.optInt("portrait")&&it.role=="battle_defense_portrait"}
                val hold=slot.optInt("holdMs")
                if(control!=null&&hold in 200..1100&&usable(candidate,rule)&&!candidate!!.optBoolean("equipped")) {
                    intent.put("mode",LimbusEgoInput.resolveMode(candidate,rule.json()))
                    intent.put("openRetries",intent.optInt("openRetries")+1)
                    return act(control,"battle_ego_open",hold)
                }
            }
            if(!ego.optBoolean("open")&&phase in setOf("selecting","confirming","chaining","restoring")) {
                var next=LimbusEgoInput.nextSlot(intent,ego,rule.json())
                val sent=intent.optInt("chainSent")
                // The trailing slot can be hidden by the collapsed chain. A
                // rejected DOWN on a normal follow-up must not reopen the E.G.O.
                if(next!=0&&phase=="chaining"&&selected&&!battle.optBoolean("selectedAll")&&
                    ego.optBoolean("encounterKnown")&&!ego.optBoolean("focused",true)&&
                    intent.optInt("blockedLink")==next&&intent.optInt("blockedCount")>=2) {
                    val old=rows(intent.optJSONArray("chain")).singleOrNull{
                        it.optInt("selectedControl")==next&&!it.has("replacement")&&it.optInt("action")!=intent.optInt("action")}
                    val live=rows(ego.optJSONArray("chain")).singleOrNull{it.optInt("action")==old?.optInt("action")}
                    if(old!=null&&live!=null&&live.optInt("selectedControl")==0) {
                        val other=rows(live.optJSONArray("choices")).singleOrNull{it.optInt("control")!=next&&
                            it.optInt("control")!=0&&it.optBoolean("ordinaryAttack")}?.optInt("control")
                        if(other!=null&&f.controls.count{it.id==other&&it.role=="battle_ego_slot"}==1) {
                            old.put("replacement",other)
                            if(LimbusEgoInput.nextSlot(intent,ego,rule.json())==other){
                                next=other
                                intent.remove("blockedLink");intent.remove("blockedCount")
                                runCatching { PersistentDiagnosticLog.info("BybusCruise","EgoChain round=$round outcome=alternate") }
                            }else old.remove("replacement")
                        }
                    }
                }
                val control=f.controls.singleOrNull{it.id==next&&next!=0&&it.role in setOf("battle_ego_slot","battle_defense_skill")}
                // Unity may accept UP while still moving the drawer. Re-check the *whole*
                // hand and the requested form (also rechecked at DOWN). Never repeat
                // an ambiguous partial input, a focused target or a popup confirmation.
                val ordinary=ego.optBoolean("encounterKnown")&&!ego.optBoolean("focused",true)
                val delivered=sent!=0&&intent.optInt("linkedTap")==sent&&intent.optBoolean("confirmDelivered")
                val fresh=f.elapsed>maxOf(intent.optLong("frameAt"),intent.optLong("linkedAt"))
                val unchanged=ordinary&&delivered&&fresh&&next==sent&&phase=="chaining"&&age>=850&&
                    slot!=null&&!LimbusEgoInput.isForcedSlot(slot)&&!intent.optBoolean("targetSent")
                val retry=unchanged&&intent.optInt("linkRetries")<2
                if(unchanged&&!retry&&battle.optBoolean("selectedAll")&&battle.optBoolean("endEnabled")&&
                    LimbusEgoInput.originalHand(intent,ego,rule.json())) {
                    done.put(i.toString(),"skipped")
                    if(i>=rules.size-s.optInt("smartGenerated"))ledger.put("skipComboRound",round)
                    s.remove("egoIntent")
                    s.put("egoSkipReason","E.G.O 未入链，已核对并保留原技能")
                    runCatching { PersistentDiagnosticLog.info("BybusCruise","EgoChain round=$round outcome=original") }
                    return wait("已保留原技能链")
                }
                // The game may have dropped a middle link and cleared every
                // following skill. Rebuild once via the normal win-rate policy
                // only if this was our auto order, no E.G.O actually took, and
                // no explicit commands or other E.G.O selections could be lost.
                if(unchanged&&!retry&&!selected&&battle.opt("selectedAll")==false&&
                    i>=rules.size-s.optInt("smartGenerated")&&slots.isNotEmpty()&&
                    slots.all{it.optInt("selected",-1)==0&&!LimbusEgoInput.isForcedSlot(it)}&&
                    done.keys().asSequence().none{done.optString(it)=="selected"}&&
                    ledger.optInt("rechainRound")!=round&&f.controls.any{it.role=="battle_winrate"}) {
                    done.put(i.toString(),"skipped")
                    ledger.put("skipComboRound",round).put("rechainRound",round)
                    s.remove("egoIntent");s.remove(CruiseBattleWait.KEY)
                    s.put("battlePhase","ready")
                    runCatching { PersistentDiagnosticLog.info("BybusCruise","EgoChain round=$round outcome=reselect") }
                    return wait("未连接 E.G.O，重新选择普通技能")
                }
                if(control!=null&&(next!=sent||retry)&&intent.optInt("linkSteps")<2*(intent.optJSONArray("chain")?.length()?:1)+4) {
                    if(retry)intent.put("linkRetries",intent.optInt("linkRetries")+1)
                    intent.remove("linkedTap");intent.remove("linkedAt")
                    intent.put("chainSent",next).put("linkSteps",intent.optInt("linkSteps")+1)
                    if(phase!="restoring")intent.put("phase","chaining")
                    s.put("label",if(phase=="restoring")"恢复普通技能链" else "连接 E.G.O 技能链")
                    return act(control,"battle_ego_slot")
                }
            }
            // The first tap previews the card; a live equip-ready state requires a
            // second, short confirmation. Never infer this from touch delivery.
            if(phase in setOf("opening","selecting")&&ego.optBoolean("open")) {
                val ready=choices.singleOrNull{it.optInt("action")==intent.optInt("action")&&it.optInt("ego")==rule.ego}
                val control=f.controls.singleOrNull{it.id==ready?.optInt("control")&&it.role=="battle_ego_choice"}
                val actual=intent.optString("mode",rule.mode.name)
                val live=LimbusEgoInput.resolveMode(ready,rule.json())
                if(phase=="selecting"&&live in setOf("Shortage","Unavailable","Policy")&&
                    slot?.optInt("selected")==0&&slot.optInt("identity")==rule.identity&&
                    ready?.optBoolean("equipReady")==true&&LimbusEgoInput.previewMatches(ready,actual)) {
                    shortage(i.toString(),rule,live)
                    intent.put("phase","restoring").put("sentAt",now).put("restoreSent",false)
                    s.put("egoSkipReason","E.G.O 预览条件已变化，恢复普通技能")
                }
                // On a newly opened card the first hold can land as a tap. Only retry once,
                // after a fresh frame positively shows the ordinary preview for the same action.
                if(phase=="selecting" && age>=1350 && !intent.optBoolean("repeatHold") &&
                    actual in setOf("StableOverclock","UnstableOverclock") && live==actual && control!=null &&
                    ready!=null && LimbusEgoInput.ordinaryPreview(ready) && ready.optInt("holdMs") in 200..1100 &&
                    slot?.optInt("selected")==0 && slot.optInt("identity")==rule.identity) {
                    intent.put("repeatHold",true)
                    s.put("label","已显示觉醒，重新长按切换超频")
                    return act(control,"battle_ego_select",ready.optInt("holdMs"))
                }
                if(LimbusEgoInput.previewMatches(ready,actual)&&live==actual&&control!=null) {
                    intent.put("phase","confirming").put("confirmedPreview",actual);s.put("label","确认指定 E.G.O")
                    return act(control,"battle_ego_confirm")
                }
            }
            if(phase=="opening"&&ego.optBoolean("open")) {
                val choice=choices.singleOrNull{it.optInt("action")==intent.optInt("action")&&it.optInt("ego")==rule.ego}
                // Opening the selector and populating its cards are separate frames.
                // Missing observations cannot prove a resource failure.
                val resolved=LimbusEgoInput.resolveMode(choice,rule.json())
                if(choice==null||resolved=="Unknown") {
                    return if(age>8000)examinedPause("cardUnknown","E.G.O 卡片尚未就绪，已暂停") else wait("等待 E.G.O 卡片")
                }
                shortage(i.toString(),rule,resolved)
                if(LimbusEgoInput.playable(resolved)) {
                    intent.put("mode",resolved)
                    val control=f.controls.singleOrNull{it.id==choice.optInt("control")&&it.role=="battle_ego_choice"}
                    val hold=if(resolved=="Awakening")0 else choice.optInt("holdMs")
                    if(control!=null&&(resolved=="Awakening"||hold in 200..1100)) {
                        intent.put("phase","selecting");s.put("label","选择指定 E.G.O")
                        return act(control,"battle_ego_select",hold)
                    }
                    return if(age>8000)examinedPause("cardControlMissing","E.G.O 卡片尚未就绪，已暂停") else wait("等待 E.G.O 卡片")
                }
                // A resource change between opening and selecting must not choose a different E.G.O.
                intent.put("phase","restoring").put("sentAt",now).put("restoreSent",false)
                s.put("egoSkipReason","指定 E.G.O 当前不可用，保留普通技能")
            }
            if(intent.optString("phase")=="restoring") {
                if(!ego.optBoolean("open")&&slot!=null&&slot.optInt("selected")==0&&battle.optBoolean("selectedAll")) {
                    done.put(i.toString(),"skipped");s.remove("egoIntent");return Decision(false)
                }
                val control=f.controls.singleOrNull{it.id==intent.optInt("restore")&&it.role in setOf("battle_ego_restore","battle_ego_slot")}
                if(!intent.optBoolean("restoreSent")&&control!=null) {
                    intent.put("restoreSent",true);return act(control,"battle_ego_restore")
                }
            }
            // Focused battles may require selecting an enemy after choosing the E.G.O.
            if(phase in setOf("selecting","confirming","chaining","restoring")&&ego.optBoolean("focused")&&!ego.optBoolean("open")&&!intent.optBoolean("targetSent")&&age>=600) {
                val target=rows(battle.optJSONArray("defenseTargets")).singleOrNull{it.optInt("action")==intent.optInt("target")}
                val control=f.controls.singleOrNull{it.id==target?.optInt("control")&&it.role=="battle_defense_target"}
                if(control!=null){intent.put("targetSent",true);return act(control,"battle_ego_target")}
            }
            if(age>8000)return examinedPause("choiceUnconfirmed","E.G.O 选择结果未确认，已暂停")
            return wait("核对 E.G.O 选择")
        }
        if(ego.optBoolean("open"))return pause("E.G.O 窗口与配置不一致，已暂停")
        if(!battle.optBoolean("selectedAll"))return Decision(false)
        val defenses=rows(battle.optJSONArray("defenseSlots"))
        val focused=if(ego.optBoolean("encounterKnown"))ego.optBoolean("focused") else null
        val theme=ego.takeIf{it.has("theme")&&!SmartVenue.Outside.accepts(battle)}?.optInt("theme")
        // The suffix only requests read-only E.G.O observations. Price the
        // options after fixed guards and explicit orders have taken effect.
        val firstAuto=rules.size-s.optInt("smartGenerated").coerceIn(0,rules.size)
        val recommendation by lazy(LazyThreadSafetyMode.NONE) {
            if(ledger.optInt("skipComboRound",-1)==round)null else SmartCombo.choose(battle,options,firstAuto,uses,done,s.optJSONObject("smartHand"))
        }
        for((i,configured) in rules.withIndex()) {
            val key=i.toString()
            val auto=if(i>=firstAuto){recommendation?.takeIf{it.index==i}?:continue} else null
            val rule=auto?.rule?:configured
            if(done.has(key)||uses.optInt(key)>=rule.maxUses||!rule.matches(round,theme,focused,deferred.optBoolean(key)))continue
            if(skipSoloRepeat(s,battle,options,uses.optInt(key)))continue
            // One E.G.O per identity per round. Defense has priority in explicitly defensive turns.
            val options=slots.filter{it.optInt("identity")==rule.identity&&(auto==null||auto.action==it.optInt("action"))}
            if(options.any{it.optInt("selected")!=0}){done.put(key,"occupied");continue}
            val eligible=options.filter{row->defenses.none{it.optInt("action")==row.optInt("action")&&it.optBoolean("selectedDefense")}}
            val candidates=eligible.filter{!com.lody.virtual.client.automation.LimbusEgoInput.isForcedSlot(it)}
            // Models follow the speed queue, not necessarily their on-screen order.
            val availableSlots=if(rule.ego==20211 && MirrorGuide.active(s)==MirrorGuide.Rabbit)
                candidates.sortedBy{row->f.controls.singleOrNull{it.id==row.optInt("portrait")&&it.role=="battle_defense_portrait"}
                    ?.x?:Double.POSITIVE_INFINITY}
                else candidates
            fun candidateFor(row:JSONObject)=rows(row.optJSONArray("candidates")).singleOrNull{it.optInt("id")==rule.ego}
            val slot=availableSlots.firstOrNull{usable(candidateFor(it),rule)}?:availableSlots.firstOrNull()
            if(slot==null&&eligible.isNotEmpty()){
                done.put(key,"forced");s.put("egoSkipReason","当前行动槽由游戏控制，跳过指定 E.G.O");continue
            }
            val candidate=slot?.let{rows(it.optJSONArray("candidates")).singleOrNull{c->c.optInt("id")==rule.ego}}
            val hold=slot?.optInt("holdMs")?:0
            val resolved=LimbusEgoInput.resolveMode(candidate,rule.json())
            val control=slot?.let{row->f.controls.singleOrNull{it.id==row.optInt("portrait")&&it.role=="battle_defense_portrait"}}
            val incomplete=slot==null||resolved=="Unknown"||LimbusEgoInput.playable(resolved)&&(hold !in 200..1100||control==null)
            if(incomplete) {
                if(auto!=null)continue
                if(options.isNotEmpty()&&eligible.isEmpty()) {
                    done.put(key,"defense");s.put("egoSkipReason","本回合已按守备规则选招，跳过指定 E.G.O");continue
                }
                if(pendingObservation(key,"candidateIncomplete"))return Decision(true)
                continue
            }
            if(!LimbusEgoInput.playable(resolved)) {
                shortage(key,rule,resolved)
                val reason=when(resolved) {
                    "Shortage"->if(deferred.optBoolean(key))"E.G.O 资源不足，后续回合补放" else "E.G.O 资源不足，跳过本回合"
                    "Policy"->"E.G.O 不满足理智或友伤条件"
                    else->"游戏判定当前资源或行动条件不足"
                }
                done.put(key,"unavailable");s.put("egoSkipReason",reason)
                runCatching {
                    val over = candidate?.optJSONObject("overclock")
                    val evidence = if (rule.mode != CruiseEgoMode.StableOverclock || over == null) "" else
                        listOf("resourceAvailable","canEquip","stable","unstableAvailable","confirmedSolo","friendlyFire","forecastOk","predictedUnstable")
                            .joinToString(" ",prefix=" ") { "$it=${over.opt(it) as? Boolean ?: "-"}" }
                    val base=candidate?.optJSONObject("awakening")
                    PersistentDiagnosticLog.info("BybusCruise","EgoRule round=$round rule=$key reason=$resolved$evidence base=${base?.opt("available")}/${base?.opt("canEquip")}/${base?.opt("resourceAvailable")}")
                }
                continue
            }
            val liveSlot=slot?:continue
            if(MirrorGuide.active(s)==MirrorGuide.Rabbit && rule.ego==20211)runCatching {
                val over=candidate?.optJSONObject("overclock")
                PersistentDiagnosticLog.info("BybusCruise","RabbitCast round=$round mode=$resolved slot=${availableSlots.indexOf(liveSlot)+1}/${availableSlots.size} solo=${over?.optBoolean("confirmedSolo")} resource=${over?.optBoolean("resourceAvailable")}")
            }
            if(auto!=null&&rule!=configured) {
                // Keep the same ledger index across awakening and stable
                // overclock. Restore the explicit config at battle exit.
                s.getJSONObject("battleOptions").getJSONArray("egoRules").put(i,rule.json())
            }
            val defense=defenses.singleOrNull{it.optInt("action")==liveSlot.optInt("action")}
            s.put("egoIntent",JSONObject().put("rule",i).put("mode",resolved).put("action",liveSlot.optInt("action"))
                .put("restore",liveSlot.optInt("restore")).put("target",defense?.optInt("targetAction")?:0).put("phase","opening")
                .put("chain",ego.optJSONArray("chain")?.let{JSONArray(it.toString())}))
                .put("label","打开指定 E.G.O")
            return act(control?:continue,"battle_ego_open",hold)
        }
        return Decision(false)
    }
    fun transitioned(s:JSONObject) {
        val ledger=s.optJSONObject("egoLedger")?:return
        if(ledger.optInt("creditedRound",-1)==ledger.optInt("round"))return
        val uses=ledger.optJSONObject("uses")?:return
        val done=ledger.optJSONObject("done")?:return
        done.keys().forEach{if(done.optString(it)=="selected")uses.put(it,uses.optInt(it)+1)}
        ledger.put("creditedRound",ledger.optInt("round"));s.remove("egoIntent")
    }
    fun resumed(s:JSONObject,now:Long,generation:Long) {
        s.optJSONObject("egoIntent")?.apply {
            put("sentAt",now);put("generation",generation);put("frameAt",now)
            remove("rejectedInputs");remove("openRetries")
        }
    }
    fun receipt(s:JSONObject,result:JSONObject):Boolean {
        val p=s.optJSONObject("pending")?:return false
        if(!p.optString("purpose").startsWith("battle_ego_"))return false
        if(p.optString("purpose")=="battle_ego_speed")return true // An ending animation cancels its hold normally.
        val intent=s.optJSONObject("egoIntent")
        if(p.optString("purpose")=="battle_ego_slot"&&intent!=null&&result.optBoolean("delivered")&&
            p.optInt("control")==intent.optInt("chainSent")&&p.optInt("control")!=0) {
            intent.put("linkedTap",p.optInt("control")).put("linkedAt",result.optLong("at"))
        }
        if(p.optString("purpose")=="battle_ego_confirm"&&intent!=null&&intent.optString("phase")=="confirming") {
            if(result.optBoolean("delivered"))intent.put("confirmDelivered",true)
            else intent.remove("confirmDelivered")
        }
        if(!result.optBoolean("attempted")&&!result.optBoolean("delivered")) {
            // A rejected DOWN changed nothing. Keep ownership of an already-open popup,
            // recheck it before retrying, and never replay a partially delivered gesture.
            intent?.put("rejectedInputs",intent.optInt("rejectedInputs")+1)
            when(p.optString("purpose")) {
                "battle_ego_open"->intent?.put("phase","opening")
                "battle_ego_select"->intent?.put("phase","opening")
                "battle_ego_confirm"->intent?.put("phase","selecting")
                "battle_ego_restore"->intent?.put("restoreSent",false)
                "battle_ego_target"->intent?.put("targetSent",false)
                "battle_ego_slot"->intent?.apply {
                    val blocked=p.optInt("control")
                    if(result.optString("reason")=="occluded"&&blocked!=0&&blocked==optInt("chainSent")) {
                        put("blockedCount",if(optInt("blockedLink")==blocked)optInt("blockedCount")+1 else 1)
                        put("blockedLink",blocked)
                    }else{remove("blockedLink");remove("blockedCount")}
                    remove("chainSent")
                }
            }
        }
        return true
    }
}
