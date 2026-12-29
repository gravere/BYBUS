package com.example.limbuszhcn.automation

import com.example.limbuszhcn.PersistentDiagnosticLog
import com.lody.virtual.client.automation.LimbusEgoInput
import org.json.JSONArray
import org.json.JSONObject

/** A selected E.G.O is confirmed from the game, never from a successful touch receipt. */
internal object CruiseEgo {
    data class Decision(val handled:Boolean,val action:CruiseBattle.Action?=null)
    fun scope(s:JSONObject,pid:Int,controller:Int)="${s.optInt("planStep")}:${s.optInt("completedInStep")}:$pid:$controller"

    fun resumeTurn(s:JSONObject,origin:JSONObject,f:CruiseFrame) {
        val ledger=s.optJSONObject("egoLedger")?:return
        val b=f.raw.getJSONObject("battle")
        if(ledger.optString("scope")!=scope(s,origin.optInt("pid"),origin.optInt("battle")) ||
            ledger.optInt("round") !in 1..b.optInt("round"))return
        ledger.put("scope",scope(s,f.pid,b.getInt("controllerId")))
        // The usage and completed rule keys still belong to this turn.
        // Timers, target IDs and partially observed selections do not.
        for(key in listOf("waiting","skipComboRound","rechainRound"))ledger.remove(key)
    }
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
        val link=if(rule==null||ego==null)null else LimbusEgoInput.nextLink(intent,ego,rule.json())
        val next=link?.control?:0
        fun number(source:JSONObject?,name:String)=source?.opt(name) as? Int
        fun flag(source:JSONObject?,name:String)=source?.opt(name) as? Boolean
        val input=s.optJSONObject("lastInput")
        val purpose=input?.optString("purpose")?.takeIf{it in setOf("battle_ego_open","battle_ego_select","battle_ego_confirm",
            "battle_ego_restore","battle_ego_target","battle_ego_slot")}
        val gap=link?.row?.takeIf{it>0}?.let{ego?.optJSONArray("chain")?.optJSONObject(it-1)}
        val before=link?.row?.takeIf{it>0}?.let{intent.optJSONArray("chain")?.optJSONObject(it-1)}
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
            .put("chainRows",ego?.optJSONArray("chain")?.length())
            .put("linkReason",link?.reason).put("linkRow",link?.row)
            .put("guardBefore",flag(before,"guardEquipped")).put("guardNow",flag(gap,"guardEquipped"))
            .put("pointerReady",flag(gap,"pointerReady")).put("savedSkill",number(before,"selectedSkill"))
            .put("liveSkills",JSONArray(rows(gap?.optJSONArray("choices")).take(3).map{it.optInt("skill")}))
            .put("attacks",rows(gap?.optJSONArray("choices")).count{it.optBoolean("ordinaryAttack")})
            .put("blockedCount",intent.optInt("blockedCount"))
            .put("lastLinkRow",intent.optInt("linkRow")).put("lastLinkAction",intent.optInt("linkAction"))
            .put("inactiveRows",rows(ego?.optJSONArray("chain")).count{it.optInt("inactiveUnit")!=0})
            .put("unlinkedRows",rows(ego?.optJSONArray("chain")).count{it.optInt("selectedControl")==0})
            .put("confirmDelivered",intent.optBoolean("confirmDelivered")).put("chainSent",intent.optInt("chainSent")).put("linkRetries",intent.optInt("linkRetries"))
            .put("observedSlot",rows(ego?.optJSONArray("chain")).singleOrNull{it.optInt("action")==action}?.optInt("selectedControl"))
            .put("awakeId",number(candidate,"awakeId")).put("erosionId",number(candidate,"erosionId"))
            .put("repeatHold",intent.optBoolean("repeatHold"))
            .put("equipReady",flag(choice,"equipReady")).put("overclockPreview",flag(choice,"previewOverclock"))
            .put("cardEnabled",choice?.let{it.optInt("control")!=0}).put("retriedCard",intent.optBoolean("retriedCard"))
            .put("previewMatches",LimbusEgoInput.previewMatches(choice,intendedMode))
            .put("confirmedForm",intent.optString("confirmedPreview")==intendedMode)
            .put("ordinaryStillSelected",LimbusEgoInput.ordinaryStillSelected(intent,slot))
            .put("nextCastMode",rule?.let{LimbusEgoInput.resolveMode(candidate,it.json())})
            .put("liveMode",rule?.let{LimbusEgoInput.resolveMode(choice,it.json())})
            .put("equippedKnown",flag(candidate,"equippedKnown")).put("equipped",flag(candidate,"equipped"))
            .put("equippedSlot",number(candidate,"equippedSlot")).put("equippedSkill",number(candidate,"equippedSkill"))
            .put("equippedMode",candidate?.optString("equippedMode")?.takeIf{it in setOf("Awakening","StableOverclock","UnstableOverclock","Unknown")})
            .put("known",flag(mode,"known")).put("available",flag(mode,"available"))
            .put("availabilityKnown",flag(mode,"availabilityKnown")).put("friendlyFireKnown",flag(mode,"friendlyFireKnown"))
            .put("stableTeamKill",flag(mode,"stableTeamKill")).put("safeStablePreview",flag(intent,"safeStablePreview"))
            .put("missingAction",flag(mode,"missingAction")).put("stable",flag(mode,"stable"))
            .put("forecastOk",flag(mode,"forecastOk")).put("predictedUnstable",flag(mode,"predictedUnstable"))
            .put("linkSkill",number(intent,"linkSkill")).put("aimRound",number(intent,"aimRound"))
            .put("slotDelivered",intent.optInt("chainSent")!=0&&intent.optInt("linkedTap")==intent.optInt("chainSent"))
            .put("unstable",flag(mode,"unstableAvailable")).put("solo",flag(mode,"confirmedSolo"))
            .put("sanityAfter",number(mode,"sanityAfter")).put("friendlyFire",flag(mode,"friendlyFire"))
            .put("ignoreSanityThreshold",rule?.ignoreSanityThreshold).put("minSanityAfter",rule?.minSanityAfter)
            .put("nextSlot",next).put("nextSlotVisible",next!=0&&f.controls.any{it.id==next&&it.role in setOf("battle_ego_slot","battle_defense_skill")})
            .put("target",target).put("targetControl",targetControl).put("targetCount",targets.size)
            .put("targetVisible",targetControl!=0&&f.controls.any{it.id==targetControl&&it.role=="battle_defense_target"})
            .put("targetSent",intent.optBoolean("targetSent")).put("aimRetried",intent.optBoolean("aimRetried"))
            .put("slotLink",intent.optInt("slotEnd")!=0)
            .put("pairedAfterTap",intent.optBoolean("pairedAfterTap"))
            .put("aimReceipt",intent.has("targetAt")).put("lastPurpose",purpose)
            .put("lastDelivered",if(purpose!=null)flag(input,"delivered") else null)
        s.put("egoTimeout",evidence)
        s.put("lastEgoFailure",evidence)
        runCatching{PersistentDiagnosticLog.info("BybusCruise","EgoTimeout $evidence")}
    }
    fun acceleration(s:JSONObject,f:CruiseFrame):CruiseBattle.Action? {
        if(s.optJSONObject("battleOptions")?.optBoolean("accelerateEgo")!=true)return null
        val id=f.raw.optJSONObject("battle")?.optInt("egoAnimation")?:0
        val control=f.controls.singleOrNull{it.id==id&&it.role=="battle_ego_hold"}?:return null
        s.put("label","播放 E.G.O · 长按加速")
        return CruiseBattle.Action(control,"battle_ego_speed",holdMs=900)
    }
    internal fun activeOptions(s:JSONObject,battle:JSONObject)=HelmHollow.resolve(s,battle)
    internal fun skipSoloRepeat(s:JSONObject,battle:JSONObject,options:CruiseBattleOptions,used:Int):Boolean =
        options.egoRules.singleOrNull()?.let{HelmHollow.skipRepeat(s,battle,it,used)}==true

    // Only steer an actual target-picker link. No synthetic tap on a random
    // corrosion. If either part cannot be confirmed, preserve the game's link.
    private fun focusedTarget(s:JSONObject,f:CruiseFrame,battle:JSONObject,ego:JSONObject,intent:JSONObject):Int {
        if(!intent.optBoolean("guideRose"))return intent.optInt("target")
        val original=intent.optInt("originalTarget",intent.optInt("target"))
        intent.remove("aimFlesh")
        if(intent.optString("phase")!="chaining"||
            !intent.optBoolean("confirmDelivered")||intent.optInt("chainSent")==0||
            intent.optInt("chainSent")!=intent.optInt("linkedTap")||
            !LimbusEgoInput.observeRoseParts(s)||ego.optInt("theme")!=1109||
            !LimbusEgoInput.rosePair(battle.optJSONArray("defenseTargets")))return original
        val live=FocusedGuard.targets(f,battle)
        if(live.size!=battle.optJSONArray("defenseTargets")?.length())return original
        val claimed=rows(battle.optJSONArray("defenseSlots")).filter{it.optInt("action")!=intent.optInt("action")}
            .map{it.optInt("targetAction")}.toSet()
        val heads=live.filter{it.optInt("enemyUnit")==LimbusEgoInput.ROSE_FLESH}
        val preferred=heads.firstOrNull{it.optInt("action")==original}
            ?:heads.firstOrNull{it.optInt("action") !in claimed}?:return original
        intent.put("aimFlesh",true)
        return preferred.getInt("action")
    }

    fun next(s:JSONObject,f:CruiseFrame,now:Long):Decision {
        val battle=f.raw.optJSONObject("battle")?:return Decision(false)
        if(!s.has("egoIntent") && (s.optJSONObject("battleOptions")?.optJSONArray("egoRules")?.length()?:0)==0)
            return Decision(false)
        val options=activeOptions(s,battle)
        val rules=options.egoRules
        if(rules.isEmpty())return Decision(false)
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
        val scope=scope(s,f.pid,battle.optInt("controllerId"))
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
            val pending=s.optJSONObject("egoIntent")
            if(pending!=null) {
                if(CruiseWaitClock.elapsed(s,pending.optLong("sentAt",now),now)>8000) {
                    recordTimeout(s,f,battle,pending,rules.getOrNull(pending.optInt("rule",-1)),"intentObservationLost")
                    s.put("status","paused").put("label","E.G.O. 选择结果未确认，已暂停")
                } else s.put("label","等待 E.G.O. 选择结果")
                return Decision(true)
            }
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
            if(!LimbusEgoInput.sameSlotOwner(intent,ego)) {
                if(CruiseWaitClock.elapsed(s,intent.optLong("sentAt",now),now)>8000)
                    return examinedPause("ownerMismatch","E.G.O. 行动槽身份未确认，已暂停")
                return wait("正在核对当前 E.G.O. 行动槽")
            }
            val slot=slots.singleOrNull{it.optInt("action")==intent.optInt("action")}
            val selected=LimbusEgoInput.selectedAsRequested(intent,slot,rule.json())
            // START may light up while the game is still clearing the suffix.
            val activeGap=selected&&ego.opt("focused")==false&&rows(ego.optJSONArray("chain")).any{
                it.optInt("selectedControl",-1)==0&&it.optInt("inactiveUnit")==0}
            if(selected&&!activeGap&&!ego.optBoolean("open")&&battle.optBoolean("selectedAll")&&battle.optBoolean("endEnabled")) {
                if(!BattleSlotTopology.egoHandReadable(f,battle,ego,intent))return wait("正在核对 E.G.O. 后续全部行动槽")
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
                val policy=rule.json()
                var link=LimbusEgoInput.nextLink(intent,ego,policy)
                var next=link.control
                val sent=intent.optInt("chainSent")
                // A fast second press can expose guard instead of committing
                // the follow-up. Retry only the unlinked action, never the cast.
                val ordinary=ego.optBoolean("encounterKnown")&&!ego.optBoolean("focused",true)
                val delivered=sent!=0&&intent.optInt("linkedTap")==sent&&intent.optBoolean("confirmDelivered")
                val fresh=f.elapsed>maxOf(intent.optLong("frameAt"),intent.optLong("linkedAt"))
                val live=if(ordinary&&link.row>0)ego.optJSONArray("chain")?.optJSONObject(link.row-1) else null
                val displaced=delivered&&fresh&&link.reason=="cardChanged"&&live!=null&&
                    live.optInt("action")==intent.optInt("linkAction")&&live.optBoolean("guardEquipped")&&
                    live.optBoolean("pointerReady")&&live.optInt("unit")!=0
                val occluded=next!=0&&intent.optInt("blockedLink")==next&&intent.optInt("blockedCount")>=2
                val preserveOrder=intent.optBoolean("verifiedInterruption")
                // Recovery owns the saved action, not permission to pick a different card.
                if(!preserveOrder&&ordinary&&phase=="chaining"&&selected&&!battle.optBoolean("selectedAll")&&
                    live!=null&&live.optInt("selectedControl",-1)==0&&(displaced||occluded)) {
                    val old=intent.optJSONArray("chain")?.optJSONObject(link.row-1)
                    val saved=rows(old?.optJSONArray("choices"))
                    val base=saved.singleOrNull{it.optInt("control")==old?.optInt("selectedControl")}
                    if(old!=null&&old.optInt("action")!=intent.optInt("action")&&!old.has("replacement")&&
                        base!=null&&!base.optBoolean("defense")&&(!displaced||
                            old.opt("guardEquipped")==false&&base.optBoolean("ordinaryAttack")&&
                            base.optInt("skill")==intent.optInt("linkSkill"))) {
                        val other=rows(live.optJSONArray("choices")).singleOrNull{c->
                            val id=c.optInt("control")
                            id!=0&&id!=next&&id!=base.optInt("control")&&c.optBoolean("ordinaryAttack")&&
                                saved.singleOrNull{it.optInt("control")==id&&it.optBoolean("ordinaryAttack")&&
                                    it.optInt("skill")==c.optInt("skill")}!=null
                        }?.optInt("control")
                        if(other!=null&&f.controls.count{it.id==other&&it.role=="battle_ego_slot"}==1) {
                            old.put("replacement",other)
                            if(displaced)old.put("guardRecovery",true).put("displacedSkill",base.optInt("skill"))
                            val alternate=LimbusEgoInput.nextLink(intent,ego,policy)
                            if(alternate.control==other){
                                link=alternate
                                next=other
                                intent.remove("blockedLink");intent.remove("blockedCount")
                                runCatching { PersistentDiagnosticLog.info("BybusCruise","EgoChain round=$round row="+link.row+" outcome=alternate guard="+displaced) }
                            }else {
                                old.remove("replacement");old.remove("guardRecovery");old.remove("displacedSkill")
                            }
                        }
                    }
                }
                val control=f.controls.singleOrNull{it.id==next&&next!=0&&it.role in setOf("battle_ego_slot","battle_defense_skill")}
                // Adjacent DOWN events 174-244 ms apart repeatedly toggled
                // guards on Android. Pace *only* successive ordinary taps from
                // the last UP. Late frames need no extra delay. No blocking sleep.
                if(ordinary&&next!=0&&delivered&&intent.optLong("linkedAt")>0&&
                    (link.action!=intent.optInt("linkAction")||link.skill!=intent.optInt("linkSkill"))&&
                    f.elapsed-intent.optLong("linkedAt")<270L)
                    return wait("等待下一格可连线")
                val sameLink=next!=0&&if(intent.has("linkAction"))intent.optInt("linkAction")==link.action&&
                    intent.optInt("linkSkill")==link.skill else next==sent
                val unchanged=ordinary&&delivered&&fresh&&sameLink&&phase=="chaining"&&age>=850&&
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
                if(!preserveOrder&&unchanged&&!retry&&!selected&&battle.opt("selectedAll")==false&&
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
                val cancelledAt=intent.optLong("linkCancelledAt")
                val interrupted=cancelledAt>0&&sameLink&&ordinary&&phase=="chaining"&&
                    !intent.has("targetSent")&&intent.optBoolean("confirmDelivered")&&
                    !intent.optBoolean("recoveredLink")&&f.elapsed>cancelledAt&&
                    link.action!=intent.optInt("action")&&selected&&control?.role=="battle_ego_slot"&&
                    !f.raw.optBoolean("displayTransition")&&!f.raw.optBoolean("touchActive")&&!f.raw.optBoolean("truncated")
                if(cancelledAt>0&&!interrupted)intent.remove("gapSample")
                if(interrupted&&!intent.has("gapSample")){
                    intent.put("gapSample",f.elapsed)
                    return wait("重新核对未连线的技能")
                }
                val recover=interrupted&&f.elapsed>intent.optLong("gapSample")
                if(control!=null&&(!sameLink||sent==0||retry||recover)&&
                    (sent==0||f.elapsed>maxOf(intent.optLong("linkedAt"),cancelledAt))&&
                    intent.optInt("linkSteps")<2*(intent.optJSONArray("chain")?.length()?:1)+4) {
                    if(!sameLink) {
                        intent.remove("linkRetries");intent.remove("recoveredLink")
                    }
                    if(recover)intent.put("recoveredLink",true)
                    if(retry)intent.put("linkRetries",intent.optInt("linkRetries")+1)
                    intent.remove("linkCancelledAt");intent.remove("gapSample")
                    intent.put("linkAction",link.action).put("linkSkill",link.skill).put("linkRow",link.row)
                    intent.remove("linkedTap");intent.remove("linkedAt")
                    if(ordinary)runCatching {
                        PersistentDiagnosticLog.info("BybusCruise","EgoChain round=$round row=${link.row} via=${link.reason} retry=$retry recovery=$recover")
                    }
                    intent.put("chainSent",next).put("linkSteps",intent.optInt("linkSteps")+1)
                    if(phase!="restoring")intent.put("phase","chaining")
                    // Focused: the player card and the enemy action are one
                    // gesture. Only bind ids here; the guest resolves geometry
                    // for BOTH after Unity has performed the fresh hit tests.
                    if(link.reason=="focused" && !intent.optBoolean("guideRose") &&
                        control.role=="battle_ego_slot" && intent.optInt("target")!=0 &&
                        intent.optBoolean("confirmDelivered") && intent.has("aimController") &&
                        slot?.optInt("selectedSkill",-1)==0 && battle.opt("selectedAll")==false) {
                        val end=FocusedGuard.targets(f,battle).singleOrNull{it.optInt("action")==intent.optInt("target")}?.optInt("control")?:0
                        if(end!=0&&LimbusEgoInput.canLinkSlots(f.raw,intent,policy,next,end)) {
                            intent.put("slotEnd",end).put("aimAction",intent.optInt("target")).put("aimControl",end)
                            s.put("label","连接双方技能槽")
                        } else if(intent.optBoolean("slotLinkRequired")||policy.optBoolean("soloUnstable")&&intent.optString("mode")=="UnstableOverclock") {
                            intent.remove("chainSent")
                            intent.put("linkSteps",intent.optInt("linkSteps")-1)
                            return if(age>8000)examinedPause("slotsUnavailable","敌我技能槽尚未就绪，已暂停") else wait("核对敌我技能槽")
                        }
                    }
                    if(intent.has("slotEnd")) {
                        intent.put("slotLinkRequired",true)
                        return act(control,"battle_ego_slot")
                    }
                    s.put("label",if(phase=="restoring")"恢复普通技能链" else "连接 E.G.O 技能链")
                    return act(control,"battle_ego_slot")
                }
            }
            // Reconcile cancelled card gestures separately from an unattempted DOWN.
            // Two post-receipt observations must agree. A closed picker is handled by
            // the equipped/linked checks above; no synthetic success or blind Start.
            if(intent.has("interruptedAt")&&phase in setOf("selecting","confirming")&&ego.optBoolean("open")) {
                val card=choices.singleOrNull{it.optInt("action")==intent.optInt("action")&&it.optInt("ego")==rule.ego}
                val control=f.controls.singleOrNull{it.id==intent.optInt("interruptedControl")&&it.role=="battle_ego_choice"}
                val gesture=if(control==null||f.elapsed<=intent.optLong("interruptedAt")||f.raw.optBoolean("truncated")||
                    f.raw.optBoolean("displayTransition")||f.raw.optBoolean("touchActive")) ""
                    else LimbusEgoInput.interruptedCard(intent,ego,rule.json(),card)
                val sample=intent.optJSONObject("interruptedSample")
                if(gesture.isEmpty())intent.remove("interruptedSample")
                else if(sample?.optString("gesture")!=gesture) {
                    intent.put("interruptedSample",JSONObject().put("gesture",gesture).put("at",f.elapsed))
                    return wait("重新核对 E.G.O 预览")
                } else if(f.elapsed<=sample.optLong("at"))return wait("等待新的 E.G.O 预览")
                else if(control!=null&&card!=null) {
                    val hold=if(gesture=="hold")card.optInt("holdMs") else 0
                    if(gesture!="hold"||hold in 200..1100) {
                        intent.remove("interruptedSample");intent.remove("interruptedAt")
                        intent.put("retriedCard",true).put("recoveryGesture",gesture).put("phase","selecting")
                        intent.remove("confirmedPreview");intent.remove("safeStablePreview");intent.remove("repeatHold")
                        if(gesture!="confirm") {
                            s.put("label","继续选择指定 E.G.O")
                            return act(control,"battle_ego_select",hold)
                        }
                    }
                }
                if(intent.has("interruptedAt")&&age<=8000)return wait("核对中断的 E.G.O 操作")
                if(intent.has("interruptedAt"))return examinedPause("gestureUnconfirmed","E.G.O 中断后状态未确认，已暂停")
            }
            // The first tap previews the card; a live equip-ready state requires a
            // second, short confirmation. Never infer this from touch delivery.
            if((phase in setOf("opening","selecting")||intent.optString("recoveryGesture")=="confirm")&&ego.optBoolean("open")) {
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
                    val forecast=ready?.optJSONObject("overclock")
                    val safe=actual=="StableOverclock"&&forecast?.opt("stable")==true&&
                        forecast.opt("friendlyFire")==false&&forecast.opt("friendlyFireKnown")==true&&
                        forecast.opt("stableTeamKill")==false
                    intent.put("phase","confirming").put("confirmedPreview",actual)
                        .put("confirmEverRequested",true).put("safeStablePreview",safe)
                        .put("aimController",battle.optInt("controllerId")).put("aimRound",round)
                    s.put("label","确认指定 E.G.O")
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
            val aiming=phase=="chaining"&&intent.optInt("linkedTap")!=0&&intent.optInt("linkedTap")==intent.optInt("chainSent")&&
                f.elapsed>maxOf(intent.optLong("frameAt"),intent.optLong("linkedAt"))&&
                rows(slot?.optJSONArray("candidates")).singleOrNull{it.optInt("id")==rule.ego}
                    ?.optJSONObject("overclock")?.opt("missingAction")==true
            // A delivered focus tap is not a confirmed link. Two fresh matching
            // game observations must still show this exact detached action.
            val captured=f.raw.optLong("capturedElapsed",f.elapsed)
            val retryAim=intent.has("targetAt")&&!intent.optBoolean("aimRetried")&&aiming&&
                age in 420..6500&&captured>intent.optLong("targetAt")&&captured<=now&&
                LimbusEgoInput.sameUnlinkedAim(f.raw,intent,rule.json(),intent.optInt("aimControl"))
            // A changed endpoint cancels a slot drag after DOWN. That is
            // neither a delivered UP nor proof that the card is untouched.
            // Only the actual equipped, still-unlinked pair may be reacquired.
            val interruptedAt=intent.optLong("cancelledPairAt")
            val retryPair=interruptedAt>0&&phase=="chaining"&&!intent.optBoolean("aimRetried")&&
                !intent.has("targetSent")&&!intent.has("linkedTap")&&intent.optInt("slotEnd")!=0&&
                intent.optInt("slotEnd")==intent.optInt("aimControl")&&
                intent.optInt("aimAction")==intent.optInt("target")&&captured-interruptedAt in 200L..6500L&&captured<=now&&
                f.generation>intent.optLong("cancelledPairFrame")&&f.raw.optLong("displayEpoch")==intent.optLong("cancelledPairEpoch")&&
                (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0L)<intent.optLong("cancelledPairStart")&&
                rows(slot?.optJSONArray("candidates")).singleOrNull{it.optInt("id")==rule.ego}
                    ?.optJSONObject("overclock")?.opt("missingAction")==true
            if(!retryAim&&!retryPair)intent.remove("aimSample")
            // Delivery only confirms UP. Re-read the live selected skill above.
            // A failed link can be repeated once after two fresh, stationary
            // samples, without re-equipping the E.G.O or tapping a stale enemy.
            val source=intent.optInt("chainSent")
            val retryTarget=intent.optInt("aimControl")
            // Equipping can leave the old ordinary action selected for one capture.
            // That first slot tap cannot use the paired gesture yet. If the later
            // enemy tap also leaves this exact equipped action detached, repeat
            // BOTH live ends once rather than tapping the enemy alone again.
            // A matching UP plus two new, stationary samples is still mandatory.
            val pairAfterTap=retryAim&&!intent.has("slotEnd")&&
                f.controls.any{it.id==source&&it.role=="battle_ego_slot"}&&
                LimbusEgoInput.canLinkSlots(f.raw,intent,rule.json(),source,retryTarget)
            if(intent.has("slotEnd")||pairAfterTap) {
                val end=if(pairAfterTap)retryTarget else intent.optInt("slotEnd")
                if((retryAim||retryPair)&&LimbusEgoInput.canLinkSlots(f.raw,intent,rule.json(),source,end)) {
                    val from=f.controls.singleOrNull{it.id==source&&it.role=="battle_ego_slot"}
                    val to=f.controls.singleOrNull{it.id==end&&it.role=="battle_defense_target"}
                    if(from!=null&&to!=null) {
                        val prior=intent.optJSONObject("aimSample")
                        if(prior!=null&&captured>prior.optLong("at")&&
                            (!retryPair||f.generation>prior.optLong("generation"))&&
                            kotlin.math.abs(prior.optDouble("sx")-from.x)<=2&&kotlin.math.abs(prior.optDouble("sy")-from.y)<=2&&
                            kotlin.math.abs(prior.optDouble("tx")-to.x)<=2&&kotlin.math.abs(prior.optDouble("ty")-to.y)<=2) {
                            if(pairAfterTap)intent.put("slotEnd",end).put("slotLinkRequired",true).put("pairedAfterTap",true)
                            intent.put("aimRetried",true)
                            intent.remove("aimSample")
                            s.put("label","重新连接双方技能槽")
                            return act(from,"battle_ego_slot")
                        }
                        intent.put("aimSample",JSONObject().put("at",captured).put("generation",f.generation).put("sx",from.x).put("sy",from.y)
                            .put("tx",to.x).put("ty",to.y))
                    } else intent.remove("aimSample")
                } else intent.remove("aimSample")
                return if(age>8000)examinedPause("slotLinkUnconfirmed","技能槽未连线，已暂停") else wait("核对 E.G.O 连线")
            }
            if(phase in setOf("selecting","confirming","chaining","restoring")&&ego.optBoolean("focused")&&!ego.optBoolean("open")&&
                !LimbusEgoInput.ordinaryStillSelected(intent,slot)&&
                ((!intent.optBoolean("targetSent")&&!intent.optBoolean("aimRetried"))||retryAim)&&(aiming||age>=600)) {
                val aim=if(retryAim)intent.optInt("aimAction") else focusedTarget(s,f,battle,ego,intent)
                val target=rows(battle.optJSONArray("defenseTargets")).singleOrNull{it.optInt("action")==aim}
                val control=f.controls.singleOrNull{it.id==target?.optInt("control")&&it.role=="battle_defense_target"}
                if(control!=null){
                    if(retryAim){
                        val sample=intent.optJSONObject("aimSample")
                        if(sample==null||sample.optInt("control")!=control.id||
                            kotlin.math.abs(sample.optDouble("x")-control.x)>2||kotlin.math.abs(sample.optDouble("y")-control.y)>2){
                            intent.put("aimSample",JSONObject().put("at",captured).put("control",control.id)
                                .put("x",control.x).put("y",control.y))
                            return wait("核对未连接的敌方技能")
                        }
                        if(captured<=sample.optLong("at"))return wait("核对未连接的敌方技能")
                    }else if(aiming&&captured-intent.optLong("linkedAt")<220&&age<600){
                        // The targeting animation moves the enemy slots into place.
                        return wait("等待敌方技能就位")
                    }
                    if(intent.optBoolean("guideRose"))runCatching {
                        PersistentDiagnosticLog.info("BybusCruise","RabbitRose round=$round both=${LimbusEgoInput.rosePair(battle.optJSONArray("defenseTargets"))} flesh=${intent.optBoolean("aimFlesh")}")
                    }
                    intent.put("target",aim)
                    // Same predicate at planning and DOWN. A transient frame should cost
                    // one observation, not one more failed tap or a reset of the clock.
                    val check=JSONObject().put("purpose","battle_ego_target").put("control",control.id)
                        .put("battleController",battle.optInt("controllerId")).put("battleRound",round)
                    if(!LimbusEgoInput.allowed(s,f.raw,check))
                        return if(age>8000)examinedPause("targetUnverified","E.G.O 目标或状态已变化，已暂停")
                            else wait("核对 E.G.O 敌方目标")
                    if(aiming)runCatching { PersistentDiagnosticLog.info("BybusCruise","EgoChain round=$round via=focusedAim retry=$retryAim") }
                    if(retryAim)intent.put("aimRetried",true)
                    intent.put("targetSent",true).put("aimAction",aim).put("aimControl",control.id)
                    return act(control,"battle_ego_target")
                }
            }
            // A closed picker and a successful tap do not mean an E.G.O was cast.
            // Require two independent post-animation reads of the exact pre-cast
            // chain AND an explicitly unequipped card. Never auto-submit a gap.
            val intact=age>=1800 && phase in setOf("selecting","confirming","chaining") &&
                !intent.optBoolean("targetSent") && !intent.has("interruptedAt") &&
                intent.optInt("chainSent")==0 && !s.has("pending") &&
                battle.opt("selectedAll")==true && battle.opt("endEnabled")==true &&
                ego.opt("open")==false && f.raw.opt("displayTransition")!=true &&
                f.raw.optJSONObject("lastUserInput")?.optLong("at",0)?.let{it>=intent.optLong("sentAt")}!=true &&
                rows(slot?.optJSONArray("candidates")).singleOrNull { it.optInt("id")==rule.ego }?.let {
                    it.opt("equippedKnown")==true && it.opt("equipped")==false
                }==true && LimbusEgoInput.originalHand(intent,ego,rule.json())
            if(!intact)intent.remove("unchangedAt")
            else {
                val at=intent.optLong("unchangedAt")
                if(at==0L || intent.optLong("unchangedEpoch")!=f.raw.optLong("displayEpoch")) {
                    intent.put("unchangedAt",f.elapsed).put("unchangedEpoch",f.raw.optLong("displayEpoch"))
                    return wait("复核原技能链")
                }
                if(f.elapsed-at>=160) {
                    done.put(i.toString(),"skipped")
                    if(i>=rules.size-s.optInt("smartGenerated"))ledger.put("skipComboRound",round)
                    if(rule.shortage==CruiseEgoShortage.Retry)deferred.put(i.toString(),true)
                    s.remove("egoIntent")
                    s.put("egoSkipReason","E.G.O 未装备，已两次核对并保留原技能链")
                    runCatching { PersistentDiagnosticLog.info("BybusCruise","EgoChain round=$round outcome=intact phase=$phase") }
                    return wait("已保留原技能链")
                }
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
            if(ledger.optInt("skipComboRound",-1)==round)null else
                HelmBough.freePick(s,f,battle,options,firstAuto)?:SmartCombo.choose(battle,options,firstAuto,uses,done,s.optJSONObject("smartHand"))
        }
        for((i,configured) in rules.withIndex()) {
            val key=i.toString()
            val auto=if(i>=firstAuto){recommendation?.takeIf{it.index==i}?:continue} else null
            val rule=auto?.rule?:configured
            if(done.has(key)||uses.optInt(key)>=rule.maxUses||!rule.matches(round,theme,focused,deferred.optBoolean(key)))continue
            if(HelmHollow.skipRepeat(s,battle,rule,uses.optInt(key)))continue
            val rose=focused==true&&theme==1109&&HelmHollow.aimsAtCore(s,battle,i,rule)
            // One E.G.O per identity per round. Defense has priority in explicitly defensive turns.
            val options=slots.filter{it.optInt("identity")==rule.identity&&(auto==null||auto.action==it.optInt("action"))}
            if(options.any{it.optInt("selected")!=0}){done.put(key,"occupied");continue}
            val eligible=options.filter{row->defenses.none{it.optInt("action")==row.optInt("action")&&it.optBoolean("selectedDefense")}}
            val candidates=eligible.filter{!com.lody.virtual.client.automation.LimbusEgoInput.isForcedSlot(it)}
            // Models follow the speed queue, not necessarily their on-screen order.
            val availableSlots=HelmHollow.ordered(s,f,rule,candidates)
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
                val awake=candidate?.optInt("awakeId")
                val mp=candidate?.optJSONObject("awakening")?.opt("sanityAfter")
                PersistentDiagnosticLog.info("BybusCruise","RabbitCast round=$round mode=$resolved awake=$awake mpAfterAwake=$mp bodies=${battle.optInt("enemyCount")} loadPair=${s.optBoolean("rabbitLoadedShot")} slot=${availableSlots.indexOf(liveSlot)+1}/${availableSlots.size} solo=${over?.optBoolean("confirmedSolo")} resource=${over?.optBoolean("resourceAvailable")} stable=${over?.opt("stable")} baseRisk=${over?.opt("baseTeamKill")} stableRisk=${over?.opt("stableTeamKill")} activeRisk=${over?.opt("friendlyFire")}")
            }
            if(auto!=null&&SmartVenue.Mapping.accepts(battle))runCatching{
                PersistentDiagnosticLog.info("BybusCruise","Helm cast round=$round skill=${rule.ego} mode=$resolved")
            }
            if(auto!=null&&rule!=configured) {
                // Keep the same ledger index across awakening and stable
                // overclock. Restore the explicit config at battle exit.
                s.getJSONObject("battleOptions").getJSONArray("egoRules").put(i,rule.json())
            }
            val defense=defenses.singleOrNull{it.optInt("action")==liveSlot.optInt("action")}
            val original=defense?.optInt("targetAction")?:0
            s.put("egoIntent",JSONObject().put("rule",i).put("mode",resolved).put("action",liveSlot.optInt("action"))
                .apply{if(rose)put("guideRose",true).put("originalTarget",original)}
                .put("restore",liveSlot.optInt("restore")).put("target",original).put("phase","opening")
                .put("confirmEverRequested",false)
                .put("chain",ego.optJSONArray("chain")?.let{JSONArray(it.toString())})
                .also { ticket ->
                    defense?.let{ticket.put("slotOwnerUnit",it.optInt("unit")).put("slotOwnerIdentity",it.optInt("identity"))}
                    val chain=rows(ego.optJSONArray("chain")).singleOrNull{it.optInt("action")==liveSlot.optInt("action")}
                    if(ticket.optInt("slotOwnerUnit")==0)ticket.put("slotOwnerUnit",
                        liveSlot.optInt("unit").takeIf{it!=0}?:chain?.optInt("unit")?:0)
                        .put("slotOwnerIdentity",liveSlot.optInt("identity"))
                    BattleSlotTopology.seed(ticket,f,battle,now)
                    if(ticket.optInt("slotOwnerUnit")!=0&&(ticket.has("slotScope")||liveSlot.optInt("unit")!=0))
                        ticket.put("strictSlotOwner",true)
                })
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
    /** A real network interruption invalidates partial readback, not the saved hand. */
    fun networkInterrupted(s:JSONObject) {
        val intent=s.optJSONObject("egoIntent")?:return
        intent.put("verifiedInterruption",true)
        intent.remove("gapSample");intent.remove("interruptedSample")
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
        // A reconnect can present a delayed receipt from the old gesture. Never
        // let it reopen, confirm or retry whichever E.G.O. request is pending now.
        val requestId=p.optString("id")
        val resultId=result.optString("id")
        if((requestId.isNotEmpty()||resultId.isNotEmpty())&&
            (requestId.isEmpty()||requestId!=resultId))return false
        if(p.optString("purpose")=="battle_ego_speed")return true // An ending animation cancels its hold normally.
        val intent=s.optJSONObject("egoIntent")
        if(p.optString("purpose")=="battle_ego_target"&&intent!=null&&
            !intent.optBoolean("aimRetried")&&intent.optBoolean("targetSent")&&
            result.optBoolean("delivered")&&result.optBoolean("attempted")&&
            p.optString("id").isNotEmpty()&&p.optString("id")==result.optString("id")&&
            p.optInt("control")!=0&&p.optInt("control")==intent.optInt("aimControl")&&
            result.optLong("at")>intent.optLong("linkedAt"))intent.put("targetAt",result.optLong("at"))
        if(p.optString("purpose")=="battle_ego_slot"&&intent!=null&&result.optBoolean("delivered")&&
            p.optInt("control")==intent.optInt("chainSent")&&p.optInt("control")!=0) {
            if(intent.has("slotEnd")&&(!result.optBoolean("attempted")||p.optString("id").isEmpty()||
                p.optString("id")!=result.optString("id")||p.optInt("slotEnd")!=intent.optInt("slotEnd")||
                result.optLong("at")<=0))return true
            intent.put("linkedTap",p.optInt("control")).put("linkedAt",result.optLong("at"))
            if(intent.has("slotEnd"))intent.put("targetSent",true).put("targetAt",result.optLong("at"))
        }
        if(p.optString("purpose")=="battle_ego_slot"&&intent!=null&&
            result.opt("attempted")==true&&result.opt("delivered")==false&&
            (result.optString("reason") in setOf("touch_cancelled","game_frames_stalled") ||
                result.optString("reason")=="skill_slot_changed"&&p.optInt("slotEnd")!=0&&
                p.optInt("slotEnd")==intent.optInt("slotEnd"))&&
            p.optString("id").isNotEmpty()&&p.optString("id")==result.optString("id")&&
            p.optInt("control")!=0&&p.optInt("control")==intent.optInt("chainSent")&&result.optLong("at")>0) {
            intent.put("verifiedInterruption",true)
            intent.put("linkCancelledAt",result.getLong("at"));intent.remove("gapSample")
            if(p.optInt("slotEnd")!=0&&p.optInt("slotEnd")==intent.optInt("slotEnd")&&
                p.optInt("battleController")==intent.optInt("aimController")&&
                p.optInt("battleRound")==intent.optInt("aimRound")&&p.optLong("createdAt")>0&&
                p.optLong("generation")>0&&p.has("displayEpoch")&&result.optLong("at")>=p.optLong("createdAt")){
                intent.put("cancelledPairAt",result.getLong("at")).put("cancelledPairFrame",p.getLong("generation"))
                    .put("cancelledPairEpoch",p.getLong("displayEpoch")).put("cancelledPairStart",p.getLong("createdAt"))
                intent.remove("aimSample")
            }
        }
        if(p.optString("purpose")=="battle_ego_restore"&&intent!=null&&intent.optString("phase")=="restoring") {
            val at=result.optLong("at")
            val epoch=(p.opt("displayEpoch") as? Number)?.toLong()
            val expected=p.optInt("pid").toString()+"/"+p.optInt("battleController")+"/"+p.optInt("battleRound")
            if(requestId.isNotEmpty()&&p.optInt("control")!=0&&p.optInt("control")==intent.optInt("restore")&&
                intent.optBoolean("restoreSent")&&result.opt("attempted")==true&&result.opt("delivered")==true&&
                at>intent.optLong("sentAt")&&epoch!=null&&epoch>=0&&p.optLong("generation")>0&&
                p.optLong("generation")==intent.optLong("generation")&&expected==intent.optString("slotScope")) {
                intent.put("restoreDeliveredAt",at).put("restoreEpoch",epoch)
                    .put("restoreGeneration",p.getLong("generation"))
            } else intent.remove("restoreDeliveredAt")
        }
        if(p.optString("purpose")=="battle_ego_confirm"&&intent!=null&&intent.optString("phase")=="confirming") {
            if(result.optBoolean("delivered"))intent.put("confirmDelivered",true)
            else intent.remove("confirmDelivered")
        }
        // This receipt proves interruption, not whether the game applied DOWN.
        // Preserve the exact control and the old hand until fresh observations resolve it.
        if(intent!=null&&p.optString("purpose") in setOf("battle_ego_select","battle_ego_confirm")) {
            intent.remove("recoveryGesture")
            val interrupted=result.opt("attempted")==true&&result.opt("delivered")==false&&
                result.optString("reason") in setOf("touch_cancelled","game_frames_stalled")&&
                p.optString("id").isNotEmpty()&&p.optString("id")==result.optString("id")&&
                p.optInt("control")!=0&&result.optLong("at")>0
            if(interrupted)intent.put("verifiedInterruption",true)
            if(interrupted&&!intent.optBoolean("retriedCard")) {
                intent.put("interruptedControl",p.optInt("control")).put("interruptedAt",result.getLong("at"))
                intent.remove("interruptedSample")
            } else intent.remove("interruptedAt")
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
                    if(has("slotEnd")&&!optBoolean("aimRetried")) {
                        remove("slotEnd");remove("aimControl");remove("aimAction")
                    }
                    if(!has("slotEnd"))remove("chainSent")
                }
            }
        }
        return true
    }
}
