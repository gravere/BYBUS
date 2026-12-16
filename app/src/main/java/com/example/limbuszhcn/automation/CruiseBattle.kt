package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Touch receipts prove delivery only. The next action requires the game's observed state. */
internal object CruiseBattle {
    data class Action(val control: CruiseControl, val purpose: String, val dragY: Double = 0.0, val dragX: Double = 0.0,val holdMs:Int=0)

    internal fun descriptionControl(frame:CruiseFrame):CruiseControl? {
        if(frame.raw.optJSONObject("battle")?.optBoolean("active")!=true)return null
        return frame.controls.singleOrNull {it.role=="battle_description"&&it.labels.any(String::isNotBlank)}
    }

    fun readyToBegin(frame: CruiseFrame, policy: String): Boolean =
        CruiseNavigation.battleControl(frame, policy, false) != null || manualStep(frame) != null

    fun finishedAtMap(state: JSONObject, frame: CruiseFrame): Boolean {
        if (state.optInt("turns") == 0 || frame.raw.optJSONObject("battle")?.optBoolean("active") == true) return false
        if (frame.controls.none { it.path.startsWith("Map Canvas/MirrorDungeonFloorUI_ScrollRect/") && it.path.contains("MirrorDungeonNodeUI") }) return false
        state.put("status", "done").put("label", "本场战斗已结束")
        return true // A return to the map proves completion, not victory or a claimed reward.
    }

    /** Only a one-battle request ends here. A daily/maze plan owns its result buttons. */
    fun finishedSingle(state:JSONObject,frame:CruiseFrame):Boolean {
        if(CruisePlanRunner.hasPlan(state)||state.optBoolean("smartOnly"))return false
        if(finishedAtMap(state,frame))return true
        if((!state.optBoolean("seenBattle")&&state.optInt("turns")<=0)||state.has("pending"))return false
        val result=CruisePlanRunner.data(frame,"MainUI.BattleResultUIPanel").singleOrNull()?:return false
        if(result.opt("victory") !is Boolean)return false
        if(result.getBoolean("victory"))state.put("status","done").put("label","本场战斗已结束")
        else state.put("status","ended").put("label","本场战斗未通关")
        return true
    }

    internal fun outro(frame:CruiseFrame):CruiseControl? {
        val b=frame.raw.optJSONObject("battle")?:return null
        val id=b.optInt("outro")
        if(id==0||!b.optBoolean("outroTouch")||b.optBoolean("active")||b.optInt("egoAnimation")!=0||
            frame.controls.any{it.path.contains("Popup")||it.path.contains("BattleResultUIPanel")||
                it.role=="network_retry"||it.role=="battle_start"})return null
        return frame.controls.singleOrNull{it.id==id&&it.role=="battle_outro"}
    }

    fun next(state: JSONObject, frame: CruiseFrame, now: Long): Action? {
        val outro=outro(frame)
        if(outro!=null){
            if(state.optBoolean("seenBattle")&&!state.optBoolean("outroSent")&&!state.has("pending")){
                state.put("outroSent",true).put("label","跳过战后播报")
                return Action(outro,"battle_outro")
            }
            return null
        }
        if(state.optBoolean("smartOnly")&&!SmartBattle.isBattle(frame)) {
            SmartBattle.standby(state,frame,now)
            return null
        }
        if(CruiseDefeat.present(frame))return CruiseDefeat.next(state,frame,now)
        if (finishedSingle(state,frame))return null
        val battle = frame.raw.optJSONObject("battle")
        val active = battle?.optBoolean("active") == true
        if(active&&battle?.optBoolean("turnKnown")==true&&frame.controls.any {it.role=="battle_winrate"}) {
            state.remove("outroSent");state.put("seenBattle",true)
        }
        val description=descriptionControl(frame)
        if(description!=null) {
            val signature=description.id.toString()+":"+description.labels.joinToString("|")
            if(state.optString("descriptionSignature")!=signature) {
                state.put("descriptionSignature",signature).put("descriptionSince",now)
                    .put("descriptionGeneration",frame.generation).put("descriptionSent",false)
                state.put("label","等待战斗说明");return null
            }
            if(state.optBoolean("descriptionSent")) {
                if(CruiseWaitClock.elapsed(state,state.optLong("descriptionSince"),now)>12_000)state.put("status","paused").put("label","战斗说明尚未结束，已暂停")
                else state.put("label","等待说明结束")
                return null
            }
            if(frame.generation<=state.optLong("descriptionGeneration")||!CruisePacing.settled(frame,state.optLong("descriptionGeneration"),state.optLong("descriptionSince"),now))return null
            val controller=battle!!.optInt("controllerId")
            val count=if(state.optInt("descriptionBattle")==controller)state.optInt("descriptionCount") else 0
            if(controller==0||count>=32) {state.put("status","paused").put("label","战斗说明需要确认，已暂停");return null}
            state.put("descriptionBattle",controller).put("descriptionCount",count+1).put("descriptionSent",true)
                .put("label","继续战斗说明")
            return Action(description,"battle_description")
        }
        state.remove("descriptionSignature");state.remove("descriptionSent")
        val popup=frame.controls.filter {it.path.startsWith("[Script]BattleUIRoot/[Canvas]BattleFrontUI/")&&
            it.path.split('/').any{part->part.endsWith("Popup(Clone)")}}
        if(popup.isNotEmpty()) {
            val signature=popup.map{it.path.substringBefore("Popup(Clone)")+"Popup(Clone)"}.distinct().sorted().joinToString("|")
            if(state.optString("unknownBattlePopup")!=signature)
                state.put("unknownBattlePopup",signature).put("unknownBattlePopupAt",now)
            if(CruiseWaitClock.elapsed(state,state.optLong("unknownBattlePopupAt"),now)>=20_000)
                state.put("status","paused").put("label","战斗弹窗尚未处理，已暂停")
            else state.put("label","等待战斗弹窗")
            return null
        }
        state.remove("unknownBattlePopup");state.remove("unknownBattlePopupAt")
        if(active && battle!=null && battle.optBoolean("turnKnown") && !HelmFloor.select(state,battle)) {
            if(!state.has("floorReadAt"))state.put("floorReadAt",now)
            state.put("label","正在读取本场楼层")
            if(now-state.optLong("floorReadAt")>15000) {
                state.remove("floorReadAt")
                state.put("status","paused").put("label","楼层尚未确认，保留当前选招")
            }
            return null
        }
        state.remove("floorReadAt")
        val selected = battle?.optBoolean("selectedAll") == true
        val endEnabled = battle?.optBoolean("endEnabled") == true
        val phase = state.optString("battlePhase", "ready")
        // A manually started turn during intervention may enter animation without
        // our Start receipt. Retire the stale picker without crediting an automatic use.
        if(state.has("egoIntent")&&phase!="await_transition"&&battle!=null&&
            battle.optJSONObject("ego")?.optBoolean("open")!=true&&battle.optInt("egoAnimation")!=0&&
            frame.controls.none{it.role=="battle_start"||it.role=="battle_winrate"||it.role=="battle_damage"}&&
            frame.controls.any{it.role=="battle_ego_hold"&&it.id==battle.optInt("egoAnimation")}) {
            state.remove("egoIntent");state.remove(CruiseBattleWait.KEY)
            state.put("battlePhase","ready")
        }
        CruiseEgo.acceleration(state,frame)?.let {
            if(phase=="await_transition") {
                CruiseDefense.transitioned(state);CruiseEgo.transitioned(state);SmartBattle.clear(state)
                state.remove(CruiseBattleWait.KEY)
                state.put("battlePhase","ready")
            }
            return it
        }
        if (phase == "await_transition") {
            // A receipt alone is never a reason to send another Start.
            val operationBarVisible = frame.controls.any { it.role in setOf("battle_start","battle_winrate","battle_damage") }
            // The controller keeps its selection flags during combat animations. Its operation
            // bar has already closed then; a retained flag is not a failed start.
            val changed=!active || !selected || !endEnabled || !operationBarVisible
            if (CruiseBattleWait.transitioned(state,frame,changed)) {
                state.remove(CruiseBattleWait.KEY)
                CruiseDefense.transitioned(state)
                CruiseEgo.transitioned(state);SmartBattle.clear(state)
                state.put("battlePhase", "ready").put("label", "等待下个回合")
            } else {
                CruiseBattleReceipt.linkedStart(state,frame,now,changed)?.let{return it}
                if (CruiseBattleWait.expired(state, frame, now, 8000))
                    state.put("status", "paused").put("label", "战斗尚未开始，请确认画面后继续")
                else state.put("label", "等待战斗开始")
            }
            return null
        }
        // Resolve the real round before starting a strategy. P can be visible
        // earlier than StageController, including after a display handoff.
        if(active && battle?.has("barRead")==true && !battle.optBoolean("turnKnown") &&
            (SmartBattle.enabled(state)||state.has("egoIntent")||phase=="selecting")) {
            val since=state.optLong("roundUnreadSince",now)
            if(!state.has("roundUnreadSince"))state.put("roundUnreadSince",now)
            if(CruiseWaitClock.elapsed(state,since,now)>35_000) {
                state.remove("roundUnreadSince")
                state.put("status","paused").put("label","未读到当前回合，已保留选招")
            } else state.put("label","正在核对当前回合")
            return null
        }
        state.remove("roundUnreadSince")
        // A manually played turn (including while paused) invalidates only that
        // hand. It is not a BYBUS start receipt and cannot credit an E.G.O use.
        if(phase=="selecting"&&active&&battle?.optBoolean("turnKnown")==true&&
            battle.optJSONObject("ego")?.optBoolean("open")!=true&&
            (CruiseBattleWait.nextRound(state,frame,afterStart=false)||
                state.optJSONObject("egoLedger")?.let {
                    it.optString("scope")=="${state.optInt("planStep")}:${state.optInt("completedInStep")}:${frame.pid}:${battle.optInt("controllerId")}"&&
                    it.optInt("round") in 1 until battle.optInt("round") && state.has("egoIntent")
                }==true)) {
            state.remove(CruiseBattleWait.KEY);state.remove("egoIntent");SmartBattle.clear(state)
            state.put("battlePhase","ready").put("label","回合已变化，重新选招")
            return null
        }
        if(state.has("egoIntent")) {val ego=CruiseEgo.next(state,frame,now);if(ego.handled)return ego.action}
        val defense=CruiseDefense.next(state,frame,now)
        if(defense.handled)return defense.action
        val schedule=SmartBattle.schedule(state)
        // An already-linked hand (manual input or resuming) belongs to the same turn.
        // Do not issue P again and discard a guard the player or navigator has linked.
        val openGuard=schedule!=null&&active&&battle!=null&&
            (SmartBattle.pendingGuard(battle,schedule)!=null||OrdinaryGuard.pending(battle,schedule))
        if(phase=="selecting"||openGuard||schedule!=null&&active&&selected&&frame.controls.any{it.role=="battle_start"}) {
            if(phase!="selecting")state.put("battlePhase","selecting").put("phaseSince",now)
            val smart=SmartBattle.next(state,frame,now)
            if(smart.handled)return smart.action
            if(schedule!=null&&(battle==null||!SmartBattle.canSubmit(state,battle))) {
                if(!state.has("phaseSince"))state.put("phaseSince",now)
                if(CruiseBattleWait.expired(state,frame,now,8000)) {
                    SmartBattle.clear(state)
                    state.put("status","paused").put("label","未确认守备与连线，已保留当前选招")
                } else state.put("label","核对守备与连线")
                return null
            }
            if(schedule==null||battle!=null&&schedule.guardThisTurn(battle)==false) {
                val ego=CruiseEgo.next(state,frame,now);if(ego.handled)return ego.action
            }
            val start = CruiseNavigation.battleControl(frame, state.optString("policy", "winrate"), true)
            if (start != null) {
                state.put("label", SmartBattle.startLabel(state,frame))
                return Action(start, "start")
            }
            if (CruiseBattleWait.expired(state, frame, now, 6000)) {
                state.put("status", "paused").put("label", "选招尚未完成，请确认画面后继续")
            } else state.put("label", "等待选招完成")
            return null
        }
        val select = CruiseNavigation.battleControl(frame, state.optString("policy", "winrate"), false)
        if (select != null) {
            state.remove("manualScene"); state.remove("manualSince"); state.remove("manualGeneration")
            state.put("label", "正在选择技能")
            return Action(select, "select")
        }
        val manual = manualStep(frame)
        if (manual != null) {
            // Scene construction briefly exposes pooled panels before the map finishes loading.
            // Require the same page in distinct observations; never classify an entrance button
            // or a single transitional frame as a request for manual game navigation.
            val scene=frame.scene+":"+manual
            if (state.optString("manualScene") != scene) {
                state.put("manualScene",scene).put("manualSince",now).put("manualGeneration",frame.generation)
            }
            if (frame.generation>state.optLong("manualGeneration") && now-state.optLong("manualSince")>=1500) {
                state.put("status", "paused").put("label", manual)
            } else state.put("label", "正在读取当前页面")
        } else {
            state.remove("manualScene"); state.remove("manualSince"); state.remove("manualGeneration")
            state.put("label", if (frame.controls.any { it.path.contains("BattleUI", true) }) "等待战斗操作" else "等待进入战斗")
        }
        return null
    }

    private fun manualStep(frame: CruiseFrame): String? {
        val paths = frame.controls.map { it.path }
        return when {
            paths.any { it.contains("SelectTheme", true) } -> "请选择主题卡包，进入战斗后继续"
            paths.any { it.contains("ReEntryPanel") } -> "请继续已有镜像迷宫，进入战斗后继续"
            paths.any { it.endsWith("/[Button]StartBattle") } -> "请确认编队并进入战斗后继续"
            paths.any { it.contains("MirrorDungeonNodeUI") } -> "请选择路线，进入战斗后继续"
            paths.none { it.contains("BattleUI", true) } && paths.any { it.contains("EgoGift", true) && !it.contains("EgoGiftInventoryPanel") } -> "请完成饰品选择，进入战斗后继续"
            else -> null
        }
    }
}
