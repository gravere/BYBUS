package com.example.limbuszhcn.automation

import com.example.limbuszhcn.automation.CruiseDefense.Decision
import org.json.JSONObject

/** Single owner from initial selection to Start. The task only supplies an
 * option snapshot. No planner can issue a second action in the same tick. */
internal object HelmBattle {
    private val explicitOnly=SmartPolicy(enabled=true,rules=emptyList())

    fun preset(guide:MirrorGuide)=when(guide) {
        MirrorGuide.Rabbit -> CruiseBattleOptions(smart=explicitOnly,accelerateEgo=true,
            egoRules=listOf(HelmHollow.cast))
        MirrorGuide.Thrill -> CruiseBattleOptions(smart=explicitOnly.copy(guardTurns=-1,guardGift=9060))
    }

    // Old Rabbit exports omitted smart entirely. An explicitly disabled new
    // profile has an empty rule list, and must stay disabled across a restart.
    fun saved(guide:String,raw:JSONObject?):CruiseBattleOptions? {
        if(raw==null)return null
        val opts=CruiseBattleOptions.parse(raw)
        return if(guide==MirrorGuide.Rabbit.name && !raw.has("smart") && opts.egoRules.any{it.ego==20211})
            opts.copy(smart=explicitOnly) else opts
    }

    fun upgradeRunning(s:JSONObject) {
        val raw=s.optJSONObject("battleOptions")?:return
        if(s.optString("mirrorGuide")==MirrorGuide.Rabbit.name && !raw.has("smart") && !s.has("smartNext"))
            saved(MirrorGuide.Rabbit.name,raw)?.let{s.put("battleOptions",it.json())}
        s.put("guideHelm",true)
    }

    private fun usesPolicy(s:JSONObject)=com.lody.virtual.client.automation.LimbusHelmCapture.usesOrders(s)
    fun acceleration(s:JSONObject,f:CruiseFrame)=if(usesPolicy(s))CruiseEgo.acceleration(s,f) else null

    fun turn(state:JSONObject,frame:CruiseFrame,now:Long,battle:JSONObject?,phase:String):Decision {
        val active=battle?.optBoolean("active")==true
        val selected=battle?.optBoolean("selectedAll")==true
        if(battle!=null&&BattleSlotTopology.waitForChange(state,frame,battle,now))return Decision(true)
        // A visible E.G.O. selector/animation owns input even if the operation
        // bar still reports yesterday's linked hand during the transition.
        if(battle?.optInt("egoAnimation")?.let{it!=0}==true)return Decision(true)
        if(state.has("egoIntent")) {
            val ego=CruiseEgo.next(state,frame,now)
            if(ego.handled)return Decision(true,ego.action)
            val retained=state.optJSONObject("egoIntent")
            if(retained!=null) {
                if(CruiseWaitClock.elapsed(state,retained.optLong("sentAt",now),now)>8000)state.put("status","paused")
                state.put("label","当前 E.G.O. 选择尚未确认")
                return Decision(true)
            }
        }
        if(battle?.optJSONObject("ego")?.optBoolean("open")==true)return Decision(true)
        if(battle!=null&&BattleSlotTopology.incompleteBeforeEdit(state,frame,battle,now))return Decision(true)
        val useRules=usesPolicy(state)
        if(useRules&&!state.has(BattleSlotTopology.RECOVERY)) {
            val defense=CruiseDefense.next(state,frame,now)
            if(defense.handled)return defense
        }
        val schedule=SmartBattle.schedule(state)
        // An already-linked hand (manual input or resuming) belongs to the same turn.
        // Do not issue P again and discard a guard the player or navigator has linked.
        val openGuard=schedule!=null&&active&&battle!=null&&
            (SmartBattle.pendingGuard(battle,schedule)!=null||OrdinaryGuard.pending(battle,schedule))
        val linked=active && selected && battle?.optBoolean("endEnabled")==true &&
            SmartBattle.enabled(state) && frame.controls.count{it.role=="battle_start"}==1
        if(phase=="selecting"||state.has(BattleSlotTopology.RECOVERY)||openGuard||linked||schedule!=null&&active&&selected&&frame.controls.any{it.role=="battle_start"}) {
            if(phase!="selecting")state.put("battlePhase","selecting").put("phaseSince",now)
            // Resolve any two-turn opener before reserving actions for the hand.
            if(useRules && battle!=null && schedule==null && selected && HelmHollow.tracks(state) &&
                com.lody.virtual.client.automation.LimbusHelmCapture.needsHand(state.optJSONObject("battleOptions")?.optJSONObject("smart")))
                HelmHollow.resolve(state,battle)
            val smart=SmartBattle.next(state,frame,now)
            if(smart.handled)return smart
            if(battle==null||!SmartBattle.canSubmit(state,battle)) {
                if(!state.has("phaseSince"))state.put("phaseSince",now)
                if(CruiseBattleWait.expired(state,frame,now,8000)) {
                    // Keep the unfinished intent and its delivery/correction budget.
                    // Continue only grants readback time; clearing here made the same
                    // incomplete hand impossible to reconcile, or a fresh plan on resume.
                    state.put("status","paused").put("label","未确认守备与连线，已保留当前选招")
                } else state.put("label","核对守备与连线")
                return Decision(true)
            }
            if(useRules&&(schedule==null||battle!=null&&schedule.guardThisTurn(battle)==false)) {
                val ego=CruiseEgo.next(state,frame,now);if(ego.handled)return Decision(true,ego.action)
            }
            val start = CruiseNavigation.battleControl(frame, state.optString("policy", "winrate"), true)
            if (start != null) {
                state.put("label", SmartBattle.startLabel(state,frame))
                return Decision(true,CruiseBattle.Action(start, "start"))
            }
            if (CruiseBattleWait.expired(state, frame, now, 6000)) {
                state.put("status", "paused").put("label", "选招尚未完成，请确认画面后继续")
            } else state.put("label", "等待选招完成")
            return Decision(true)
        }
        val spider=state.optJSONObject("battleOptions")?.optJSONObject("smart")
        val videoP=battle?.has("spiderRun")==true &&
            com.lody.virtual.client.automation.LimbusHelmCapture.spiderVideo(spider)
        val select = CruiseNavigation.battleControl(frame, if(videoP)"winrate" else state.optString("policy", "winrate"), false)
        if (select != null) {
            state.remove("manualScene"); state.remove("manualSince"); state.remove("manualGeneration")
            state.put("label", "正在选择技能")
            return Decision(true,CruiseBattle.Action(select, "select"))
        }
        return Decision(false)
    }
}
