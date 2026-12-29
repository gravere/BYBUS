package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Mirror progression is selected from actual visible, reachable node models. */
internal object CruiseMirror {
    fun enteredExploration(s:JSONObject,f:CruiseFrame,path:String):Boolean {
        if(!path.contains("MirrorDungeonEntranceScrollUIPanel")||
            !(path.endsWith("/button_enter")||path.endsWith("/[Button]ConfirmReEnter")))return false
        val plan=runCatching{AutomationPlan.parse(s.getJSONObject("plan"))}.getOrNull()?:return false
        val step=plan.steps.getOrNull(s.optInt("planStep"))?.takeIf{it.job==AutomationJob.Mirror}?:return false
        val saved=CruisePlanRunner.data(f,"Dungeon.Mirror.MirrorDungeonUIManager").singleOrNull()?:return false
        if(!saved.optBoolean("running")||!saved.has("hard")||!CruiseDifficulty.matches(step.options,saved)||
            saved.optBoolean("cleared"))return false
        return f.controls.any {c->c.role=="mirror_theme"||c.path.contains("SelectEgoGiftWithEnemyBuffPanel/")||
            c.path.contains("SelectConstraint")||c.path.contains("MirrorDungeonNodeUI/")}
    }
    fun singleReward(s:JSONObject,f:CruiseFrame,panel:JSONObject,now:Long):CruiseBattle.Action? {
        CruiseMirrorScenes.startingGiftKeywordClose(f)?.let {
            return CruisePlanRunner.send(s,f,it,"关闭饰品关键词说明",now,"plan_notice")
        }
        val item=CruisePlanRunner.data(f,PossibilityGifts.ITEM).singleOrNull()
        val count=panel.optInt("selectedCount",-1)
        if(item==null || item.optInt("gift")<=0 || count !in 0..1 || item.opt("selected")!=(count==1) ||
            panel.optInt("maximum")!=1 || f.raw.optBoolean("truncated"))
            return CruisePlanRunner.waitOrPause(s,now,"核对单件饰品状态")
        val button=if(count==1)CruisePlanRunner.button(f,panel,"confirm") else CruisePlanRunner.button(f,item,"select")
        if(button==null || button.id==panel.optInt("giveUp") || button.id==panel.optInt("refresh"))
            return CruisePlanRunner.waitOrPause(s,now,"等待饰品领取按钮")
        return CruisePlanRunner.send(s,f,button,if(count==1)"确认领取饰品" else "选择战斗饰品",now)
    }

    fun next(s:JSONObject,f:CruiseFrame,step:AutomationStep,now:Long):CruiseBattle.Action? {
        if(runCatching{CruiseDifficulty.from(step.options)}.isFailure)return CruisePlanRunner.stop(s,"转困难设置无效，探索已保留")
        if(!CruiseMirrorRewards.validRestart(s,f,step,now))return null
        // Once settlement has started, event/floor panels cannot take ownership
        // of the current reward transaction or click through its result sheet.
        if(s.has("mirrorRewardTx"))return CruiseMirrorRewards.next(s,f,step,now)
        val savedRun=CruisePlanRunner.data(f,"Dungeon.Mirror.MirrorDungeonUIManager").singleOrNull()
        if(savedRun!=null && savedRun.optBoolean("running") && savedRun.has("floor") && savedRun.has("clearedFloor")) {
            val floor=savedRun.getInt("floor");val cleared=savedRun.getInt("clearedFloor")
            if(floor in 0..14) {
                if(!s.has("mirrorStartFloor"))s.put("mirrorStartFloor",floor).put("mirrorStartClearedFloor",cleared)
                s.put("mirrorFloor",floor).put("mirrorClearedFloor",cleared)
                val limit=step.options.optInt("floorLimit")
                if(limit>0 && cleared-s.getInt("mirrorStartClearedFloor")>=limit && cleared>=s.getInt("mirrorStartFloor") &&
                    nextFloorReady(f)) {
                    CruisePlanRunner.finishStep(s,step.copy(count=1));s.put("label","已完成 $limit 层，探索已保留");return null
                }
            }
        }
        // Intentional early exits show DEFEAT above a still-mounted theme selector.
        // Only dismiss this run's result. Rewards require their own receipt.
        if(s.has("mirrorEarlyExit") && f.models("MainUI.BattleResultUIPanel").isNotEmpty()) {
            val exit=s.getJSONObject("mirrorEarlyExit")
            val target=step.options.optInt("endFloor",5)
            val result=f.models("MainUI.BattleResultUIPanel").singleOrNull()
            if(exit.optInt("pid")!=f.pid || target !in 1..14 || target%5==0 ||
                step.options.optBoolean("saveRewards") || result?.opt("defeat")!=true ||
                result.optBoolean("victory") || f.raw.optJSONObject("battle")?.optBoolean("active")==true)
                return CruisePlanRunner.stop(s,"探索结果与指定结束楼层不一致，已保留进度")
            val saved=f.models("Cruise.MirrorSave").singleOrNull()?:savedRun
            val cleared=exit.optInt("clearedFloor",saved?.optInt("clearedFloor",s.optInt("mirrorClearedFloor",-1))?:-1)
            if(cleared<target-1 || saved?.opt("ended")!=true || f.raw.optBoolean("truncated") ||
                f.raw.optBoolean("displayTransition") || f.raw.optBoolean("touchActive"))
                return CruisePlanRunner.waitOrPause(s,now,"正在核对指定楼层的探索结果")
            val confirm=CruisePlanRunner.button(f,result,"confirm")?.takeIf {
                it.path.startsWith("[Canvas]MirrorDungeonPanels/BattleResultPanel_renewal/")
            }?:return CruisePlanRunner.waitOrPause(s,now,"等待探索结果确认按钮")
            return CruisePlanRunner.send(s,f,confirm,"确认第 $target 层探索结果",now)
        }
        if(CruiseEventBuffs.present(f))return CruiseEventBuffs.next(s,f,now)
        if(CruiseMirrorScenes.floorRewardPresent(f))return CruiseMirrorScenes.floorReward(s,f,now,
            CruiseTreatment.strategy(step.options.optJSONObject("strategy"),s.optJSONObject("teamSnapshot")))
        if(CruiseMirrorScenes.rewardPresent(f))return CruiseMirrorScenes.reward(s,f,now)
        if(CruiseMirrorRewards.present(s,f))return CruiseMirrorRewards.next(s,f,step,now)
        if(CruiseMirrorSummary.present(f))return CruiseMirrorSummary.next(s,f,step,now)
        val endFloor=step.options.optInt("endFloor",5)
        if(s.has("mirrorEarlyExit") || (endFloor%5!=0&&savedRun?.optInt("clearedFloor",-1)?.let{it>=endFloor-1}==true&&nextFloorReady(f)))
            return exitAtFloor(s,f,step,now)
        val strategy=CruiseTreatment.strategy(step.options.optJSONObject("strategy"),s.optJSONObject("teamSnapshot"))
        if(CruiseObservation.present(s,f))return CruiseObservation.next(s,f,strategy,now)
        // The first-floor popup can coexist with the theme selector behind it.
        val offers=CruisePlanRunner.data(f,PossibilityGifts.PANEL)
        if(offers.isNotEmpty() && PossibilityGifts.active(s,f,strategy)) {
            val offer=offers.singleOrNull()?:return CruisePlanRunner.waitOrPause(s,now,"等待随机饰品页面稳定")
            return PossibilityGifts.next(s,f,offer,strategy,now)
        }
        if(strategy.possibilityGifts.isNotEmpty() && (s.optInt("mirrorFloor")>0 ||
            s.has("selectedStage") || s.optBoolean("seenBattle") || CruiseShop.present(f) ||
            s.has("expectedBattleEntry")))
            s.put(PossibilityGifts.CLOSED,true)
        if(CruiseStartBuffs.present(f))return CruiseStartBuffs.next(s,f,strategy,now)
        CruisePlanRunner.data(f,"MainUI.SelectEgoGiftCategorySetUIPanel").singleOrNull()?.let {panel->
            s.remove("startBuffConfirm")
            return CruiseTeamChoices.opening(s,f,panel,strategy,now)
        }
        if(CruiseShop.present(f)) {
            val skip=CruiseTeamChoices.skipShop(s.optJSONObject("teamSnapshot")?:JSONObject(),s.optInt("mirrorFloor",-1))
            return CruiseShop.next(s,f,strategy.picks.restrict(strategy,s.optInt("mirrorFloor",-1),skip),now)
        }
        val entrance=CruisePlanRunner.data(f,"MainUI.MirrorDungeonEntranceScrollUIPanel").singleOrNull()
        if(entrance!=null)CruiseMirrorEarnings.entrance(s,entrance)
        val finished=CruisePlanRunner.data(f,"MainUI.MirrorDungeonFinishedPanel").singleOrNull()
        val terminalRewards=CruisePlanRunner.data(f,"MainUI.MirrorDungeonRewardPopup_Season4")
        if(terminalRewards.size>1)return CruisePlanRunner.stop(s,"无法核对通关奖励页面，奖励已保留")
        val reward=terminalRewards.singleOrNull()
        val saved=reward?:CruisePlanRunner.data(f,"Dungeon.Mirror.MirrorDungeonUIManager").singleOrNull()?:entrance
        // New runs first choose a roster and opening gifts. The hard flag is only set
        // when the first theme is chosen; false during preparation is not a normal run.
        val preparing=saved?.optBoolean("running")==true&&!saved.optBoolean("cleared")&&!saved.optBoolean("ended")&&
            saved.optInt("floor",-1)==0&&saved.optInt("clearedFloor",0)==-1&&saved.optInt("theme",-1)==0
        if(preparing) {
            val roster=CruisePlanRunner.data(f,"MainUI.FormationUIPanel").singleOrNull()?.takeIf {
                it.has("battle")&&!it.getBoolean("battle")&&it.optBoolean("mirrorFormation")
            }
            if(roster!=null) {
                if(!CruiseBench.prepare(s,f,now))return null
                if(!CruiseTeamApply.matches(s,f))return CruiseTeamApply.next(s,f,roster,now)
                if(!roster.optBoolean("canStart"))return CruisePlanRunner.waitOrPause(s,now,"等待镜像迷宫编队就绪")
                return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,roster,"start"),"确认镜像迷宫编队",now)
            }
        }
        val themes=CruisePlanRunner.data(f,"MirrorDungeonSelectThemeItemUI")
        CruiseThemes.resumeVisit(s,f.pid)
        if(s.has("themeRefreshTx")||s.has(CruisePackObservation.KEY))return CruiseThemes.next(s,f,themes,strategy,step.options.optBoolean("hard"),now,CruiseDifficulty.from(step.options))
        if(saved!=null&&(saved.optBoolean("running")||saved.optBoolean("cleared"))&&themes.isEmpty()) {
            if(!saved.has("hard"))return CruisePlanRunner.stop(s,"无法核对已有镜像迷宫难度，探索已保留")
            if(!preparing&&!CruiseDifficulty.matches(step.options,saved))return CruisePlanRunner.stop(s,"已有镜像迷宫难度与计划不同，探索已保留")
            val endFloor=step.options.optInt("endFloor",5)
            if(saved.optBoolean("infinity")&&endFloor<=5)
                return CruisePlanRunner.stop(s,"已有探索超过本次结束层数，探索已保留")
            if(saved.optBoolean("cleared")) {
                val extension=CruisePlanRunner.data(f,"InfinityFloorCheckModal")+
                    CruisePlanRunner.data(f,"InfinityExtremeFloorCheckModal")
                if(extension.size>1)return CruisePlanRunner.stop(s,"通关提示无法核对，奖励已保留")
                extension.singleOrNull()?.let {modal->
                    val boundary=if(modal.optString("type")=="InfinityExtremeFloorCheckModal")10 else 5
                    val extend=step.options.optBoolean("hard")&&endFloor>boundary
                    val button=CruisePlanRunner.button(f,modal,if(extend)"confirm" else "cancel")?.takeIf {
                        it.path.startsWith("[Canvas]MirrorDungeonPanels/${modal.optString("type")}/")
                    }
                    if(!modal.optBoolean("opened")||button==null)
                        return CruisePlanRunner.waitOrPause(s,now,"等待通关提示就绪")
                    return CruisePlanRunner.send(s,f,button,if(extend)"继续第 ${boundary+1} 层" else "结束本轮探索",now)
                }
                if(finished==null) {
                    // IsEndDungeon becomes true before the final victory screen closes.
                    // Neither it nor IsClearDungeon proves that rewards were received.
                    val battleResults=CruisePlanRunner.data(f,"MainUI.BattleResultUIPanel")
                    if(battleResults.isNotEmpty()) {
                        val result=battleResults.singleOrNull()
                        if(result==null||!result.optBoolean("victory")||result.optBoolean("defeat"))
                            return CruisePlanRunner.stop(s,"无法核对战斗结果，探索已保留")
                        val confirm=CruisePlanRunner.button(f,result,"confirm")?.takeIf {
                            it.path.startsWith("[Canvas]MirrorDungeonPanels/BattleResultPanel_renewal/")
                        }
                        if(confirm==null)return CruisePlanRunner.waitOrPause(s,now,"等待战斗结果就绪")
                        return CruisePlanRunner.send(s,f,confirm,"确认已完成战斗",now)
                    }
                    if(saved.optBoolean("ended")&&step.options.optBoolean("saveRewards",true)) {
                        if(CruiseAdversity.target(step.options)>0)
                            return CruisePlanRunner.stop(s,"已通关，奖励已保留；无法核对本轮制约分数")
                        CruisePlanRunner.finishStep(s,step);return null
                    }
                    if(entrance?.optBoolean("running")==true) {
                        val root="[Canvas]RatioMainUI/[Rect]PanelRoot/[UIPanel]MirrorDungeonEntranceScrollUIPanel(Clone)/"
                        val check=root+"[Rect]CheckPopup/"
                        if(f.controls.any{it.path.startsWith(root)&&it.path.contains("/MirrorDungeonRewardPopup")})
                            return CruisePlanRunner.waitOrPause(s,now,"等待通关奖励信息")
                        if(extended(step)&&endFloor>saved.optInt("clearedFloor",4)+1&&!entranceModeReady(entrance,step))
                            return adjustEntranceMode(s,f,entrance,step,now)
                        val resume=f.controls.singleOrNull {
                            it.path==check+"PanelGroup/PopupBase/Container/[Script]ReEntryPanel/[Button]ConfirmReEnter"
                        }
                        if(resume!=null)return CruisePlanRunner.send(s,f,resume,"返回已通关探索",now)
                        if(f.controls.none{it.path.startsWith(check)}) {
                            val enter=CruisePlanRunner.button(f,entrance,"enter")?.takeIf{it.path.startsWith(root)}
                            if(enter!=null)return CruisePlanRunner.send(s,f,enter,"查看通关探索",now)
                        }
                    }
                    return CruisePlanRunner.waitOrPause(s,now,"等待通关结果")
                }

            }
        }
        val constraint=CruisePlanRunner.data(f,"MirrorDungeonSelectConstraintUIPanel").singleOrNull()
        if(constraint!=null) {
            if(!constraint.has("accumulated")||!constraint.has("selectedScore"))return CruisePlanRunner.stop(s,"无法核对制约分数，未确认选择")
            val required=(CruiseAdversity.target(step.options)-constraint.getInt("accumulated")).coerceAtLeast(0)
            val current=constraint.getInt("selectedScore")
            val candidates=CruisePlanRunner.data(f,"MirrorDungeonSelectConstraintUISlot")
            if(candidates.any{!it.has("selected")||!it.has("score")})return CruisePlanRunner.stop(s,"当前制约选项尚未适配，未改变选择")
            val custom=CruiseAdversity.read(step.options)
            val chosen=if(custom!=null) {
                val effective=custom.filterKeys{it<=step.options.optInt("endFloor",5)}
                val match=CruiseAdversity.match(candidates,effective)
                    ?:return CruisePlanRunner.stop(s,"游戏制约选项与配置不符，请核对后继续")
                if(match.floor>step.options.optInt("endFloor",5))
                    return CruisePlanRunner.stop(s,"已到达配置的结束层数，未进入下一层")
                if(constraint.getInt("accumulated")!=CruiseAdversity.total(effective,match.floor-1))
                    return CruisePlanRunner.stop(s,"已选制约分数与逐层配置不符，请核对后继续")
                if(match.selected.size>constraint.optInt("selectableCount"))
                    return CruisePlanRunner.stop(s,"本层选择超过游戏允许的制约数量")
                match.selected
            } else selectConstraints(candidates.map{it.optInt("score")},constraint.optInt("selectableCount"),required)
                ?:return CruisePlanRunner.stop(s,"本层制约无法在目标范围内选择")
            val change=candidates.indices.firstOrNull{candidates[it].optBoolean("selected")!=(it in chosen)}
            if(change!=null) {
                val signature=candidates.joinToString(","){it.optBoolean("selected").toString()}
                if(s.optString("constraintSelection")!=signature){s.put("constraintSelection",signature);s.remove("planNavigation")}
                return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,candidates[change],"select"),"选择本层制约",now)
            }
            if(current!=chosen.sumOf{candidates[it].optInt("score")})return CruisePlanRunner.stop(s,"制约合计尚未确认，未继续")
            s.put("observedConstraintScore",constraint.getInt("accumulated"))
            return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,constraint,"confirm"),"确认本层制约 · 累计 ${constraint.getInt("accumulated")+current}",now)
        }
        if(themes.isNotEmpty()||CruisePlanRunner.data(f,"MirrorDungeonSelectThemeUIPanel").isNotEmpty())
            return CruiseThemes.next(s,f,themes,strategy,step.options.optBoolean("hard"),now,CruiseDifficulty.from(step.options))
        val gifts=offers.singleOrNull()
        if(gifts!=null) {
            // Keyword text is itself a tap target. Close only a foreground, reversible
            // dismissal under a keyword overlay before deciding whether the card was selected.
            CruiseMirrorScenes.startingGiftKeywordClose(f)?.let {
                return CruisePlanRunner.send(s,f,it,"关闭饰品关键词说明",now,"plan_notice")
            }
            val items=CruisePlanRunner.data(f,PossibilityGifts.ITEM)
            val count=gifts.optInt("selectedCount",-1)
            val max=gifts.optInt("maximum",-1)
            if(max==1 && items.size==1 && gifts.has("giveUp"))return singleReward(s,f,gifts,now)
            if(max !in 1..64 || count !in 0..max)return CruisePlanRunner.waitOrPause(s,now,"核对饰品选择数量")
            if(count==max) {
                val ok=CruisePlanRunner.button(f,gifts,"confirm")?.takeIf{it.id!=gifts.optInt("giveUp")}
                return CruisePlanRunner.send(s,f,ok,"确认饰品",now)
            }
            val gift=items.filter{it.has("selected")&&!it.optBoolean("selected")}
                .sortedWith(CruiseEnemyBuffRisk.giftOrder(strategy))
                .firstNotNullOfOrNull{CruisePlanRunner.button(f,it,"select")}
            return if(gift!=null)CruisePlanRunner.send(s,f,gift,"选择饰品",now)
                else CruisePlanRunner.waitOrPause(s,now,"等待可选饰品就绪")
        }
        // The selected node opens an overlay while all map models remain alive underneath it.
        // Advance the overlay before consulting reachable nodes again; a second map click is occluded.
        // The formation is in front of StageInfo, which in turn covers the map.
        // During pooling, Start can exist a frame before its FormationUIPanel.
        val panels=CruisePlanRunner.data(f,"MainUI.FormationUIPanel")
        val formation=panels.singleOrNull()?.takeIf{it.optBoolean("battle")}
        val starts=f.controls.filter{it.path.endsWith("/[Button]StartBattle")}
        if(formation!=null) {
            if(!CruiseFormation.ready(s,f,formation))return CruiseFormation.select(s,f,formation,now)
            val start=if(formation.has("start"))CruisePlanRunner.button(f,formation,"start") else starts.singleOrNull()
            if(start==null)return CruisePlanRunner.waitOrPause(s,now,"等待编队确认")
            return CruiseMirrorEntry.begin(s,f,formation,start,now)
        }
        if(starts.isNotEmpty() || panels.size>1 || panels.any{!it.has("battle")})
            return CruisePlanRunner.waitOrPause(s,now,"正在读取出战编队")
        val enter=f.controls.filter{it.path.startsWith("[Script]UIFrontCanvas/[UIPanel]StageInfoUI/") &&
            it.path.endsWith("/[Button]EnterButton")}.singleOrNull()
        if(enter!=null)return CruisePlanRunner.send(s,f,enter,"进入已选节点",now)
        val nodes=CruisePlanRunner.data(f,"Dungeon.Mirror.Map.UI.MirrorDungeonNodeUI")
        if(nodes.isNotEmpty()) {
            if(saved==null)return CruisePlanRunner.stop(s,"地图已读取，但无法核对当前镜像迷宫设置")
            val reachable=nodes.filter{it.optBoolean("shown")&&it.optBoolean("next")&&it.optBoolean("interactable")}
            if(reachable.isNotEmpty()) {
                CruiseShopServices.discardOnMap(s)
                CruiseFusionReceipt.retireDeparted(s,f,now)
            }
            val routeFloor=savedRun?.optInt("floor",-1)?:-1
            val skipShops=CruiseTeamChoices.skipShop(s.optJSONObject("teamSnapshot")?:JSONObject(),routeFloor)||strategy.picks.mask(routeFloor+1)==0
            val here=reachable.map{it.optInt("nodeFloor",-1)}.distinct().singleOrNull()
            val visitedShop=here!=null&&here>=0&&nodes.any{
                it.optInt("nodeFloor",-1)==here&&it.optBoolean("visited")&&it.optString("encounterName")=="MIRROR_SHOP"
            }
            val seekShop=strategy.visitShop&&!skipShops&&!visitedShop
            val rabbitRoute=strategy.guide==MirrorGuide.Rabbit&&strategy.travelMode==CruiseRoute.Events
            val theme=savedRun?.takeIf{it.opt("running")==true}?.optInt("theme")?:0
            val candidates=reachable.sortedWith(compareBy<JSONObject>{it.optInt("sector")}.thenBy{
                if(rabbitRoute&&theme>0)CruiseNormalRoute.pressure(theme,it.optString("encounterName")) else 0
            }.thenBy{
                routePriority(it.optString("encounterName"),strategy.travelMode,seekShop,skipShops)
            }.thenBy{it.optInt("room")}).filter{CruisePlanRunner.button(f,it,"enter")!=null}
            val planned=if(savedRun?.opt("running")==true&&
                candidates.size==reachable.size&&candidates.distinctBy{it.optInt("enter")}.size==candidates.size) {
                CruiseNormalRoute.choose(nodes,candidates,strategy.travelMode,skipShops,seekShop,
                    avoidChains=rabbitRoute,theme=theme)
            } else null
            val node=planned?:candidates.firstOrNull()
            if(node!=null) {
                val action=CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,node,"enter"),if(planned!=null)"按整层路线前进" else "前往下一节点",now)
                if(action!=null && strategy.possibilityGifts.isNotEmpty())s.put(PossibilityGifts.CLOSED,true)
                if(action!=null&&rabbitRoute)s.put("guideRoute",JSONObject()
                    .put("floor",routeFloor+1).put("theme",theme).put("planned",planned!=null)
                    .put("choices",candidates.size).put("encounter",node.optInt("encounter",-1))
                    .put("pressure",CruiseNormalRoute.pressure(theme,node.optString("encounterName"))))
                if(action!=null&&node.optString("encounterName")=="MIRROR_SHOP")
                    s.put("shopVisit","${saved.optInt("floor")}:${node.optInt("sector")}:${node.optInt("room")}:${s.optInt("completedInStep")}")
                return action
            }
            return CruisePlanRunner.waitOrPause(s,now,"等待可进入的路线节点")
        }
        if(f.controls.any{it.path.contains("SelectTheme")||it.path.contains("ChoiceEvent")||it.path.contains("SelectEgoGift")||it.path.contains("Shop")})
            return CruisePlanRunner.waitOrPause(s,now,"当前节点需要确认策略")
        if(entrance!=null) {
            if(!entrance.optBoolean("running")) {
                if(!CruiseStarlight.beforeRound(s,f,strategy,now))return null
                if(step.options.optBoolean("repeatUntilNoReward")) {
                    val resources=CruisePlanRunner.data(f,"Cruise.UserResources").singleOrNull()
                    if(resources?.has("modules")!=true)return CruisePlanRunner.waitOrPause(s,now,"核对剩余模块")
                    if(s.has("mirrorBonusRemaining")&&s.optInt("mirrorBonusRemaining")<step.options.optInt("weeklyBonus"))
                        return CruisePlanRunner.stopRepeating(s,"每周加成次数不足，巡航已停止")
                    val budget=AutomationPlan.parse(s.getJSONObject("plan")).budget.maxModules
                    if(!step.options.optBoolean("useRemainingStock")&&budget-s.optInt("modulesUsed")<s.optInt("mirrorLastCost",1))
                        return CruisePlanRunner.stopRepeating(s,"已达到本次模块上限，巡航已停止")
                    if(resources.optInt("modules")<s.optInt("mirrorLastCost",1)) {
                        if(CruiseSupply.begin(s,s.optInt("mirrorLastCost",1).coerceAtLeast(1),step.options,now))
                            return CruiseSupply.next(s,f,now)
                        return null
                    }
                }
            }
            // Check the entrance preference before extending a base run. Once the save
            // is already extended, its active mode takes precedence over this switch.
            if(!entranceModeReady(entrance,step))return adjustEntranceMode(s,f,entrance,step,now)
            if(!entrance.optBoolean("running")) {
                val confirm=CruisePlanRunner.button(f,entrance,"entryConfirm")
                if(confirm!=null)return CruisePlanRunner.send(s,f,confirm,"确认进入镜像迷宫",now)
            }
            val resume=CruisePlanRunner.button(f,entrance,"resumeConfirm")
                ?:f.controls.singleOrNull{it.path==ENTRANCE_ROOT+"[Rect]CheckPopup/PanelGroup/PopupBase/Container/[Script]ReEntryPanel/[Button]ConfirmReEnter"}
            if(resume!=null)return CruisePlanRunner.send(s,f,resume,"继续已有探索",now)
            return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,entrance,"enter"),"进入镜像迷宫",now)
        }
        return CruisePlanRunner.goDrive(s,f,"mirror",now)
    }
    private const val ENTRANCE_ROOT="[Canvas]RatioMainUI/[Rect]PanelRoot/[UIPanel]MirrorDungeonEntranceScrollUIPanel(Clone)/"
    private fun extended(step:AutomationStep)=step.options.optBoolean("hard")&&step.options.optInt("endFloor",5)>5
    private fun entranceModeReady(entrance:JSONObject,step:AutomationStep):Boolean {
        // Restarting the game may reset/disable the entrance switch while the server
        // save remains in Infinity/Extreme. Re-entry must not wait on a disabled switch.
        if(extended(step)&&entrance.optBoolean("running")&&entrance.optBoolean("hard")&&
            entrance.optBoolean("infinity"))return true
        return entrance.has("infinityMode")&&entrance.getBoolean("infinityMode")==extended(step)
    }
    private fun adjustEntranceMode(s:JSONObject,f:CruiseFrame,entrance:JSONObject,step:AutomationStep,now:Long):CruiseBattle.Action? {
        if(!entrance.has("infinityMode"))return CruisePlanRunner.waitOrPause(s,now,"等待镜像迷宫模式读取")
        val cancel=CruisePlanRunner.button(f,entrance,"entryCancel")?:CruisePlanRunner.button(f,entrance,"resumeCancel")
        if(cancel!=null)return CruisePlanRunner.send(s,f,cancel,"返回入口设置平行叠加",now)
        // Do not tap the switch through an unrecognized confirmation overlay.
        if(f.controls.any{it.path.startsWith(ENTRANCE_ROOT+"[Rect]CheckPopup/")})
            return CruisePlanRunner.waitOrPause(s,now,"等待入口提示关闭")
        return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,entrance,"infinityToggle"),
            if(extended(step))"开启平行叠加" else "关闭平行叠加",now)
    }
    private fun exitAtFloor(s:JSONObject,f:CruiseFrame,step:AutomationStep,now:Long):CruiseBattle.Action? {
        if(step.options.optBoolean("saveRewards")) {
            CruisePlanRunner.finishStep(s,step);s.put("label","已完成第 ${step.options.optInt("endFloor")} 层，探索已保留");return null
        }
        if(!s.has("mirrorEarlyExit"))s.put("mirrorEarlyExit",JSONObject().put("pid",f.pid).put("at",now)
            .put("clearedFloor",s.optInt("mirrorClearedFloor",-1)))
        val exit=s.getJSONObject("mirrorEarlyExit")
        if(exit.optInt("pid")!=f.pid)return CruisePlanRunner.stop(s,"游戏已重启，请先核对探索是否结束")
        val confirm=CruisePlanRunner.data(f,"MirrorDungeonExitPopup").singleOrNull()
        if(confirm!=null) {
            if(!confirm.has("giveUp")||!confirm.getBoolean("giveUp"))return CruisePlanRunner.stop(s,"退出提示与计划不符，未确认")
            return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,confirm,"confirm"),"结束本轮探索，查看奖励",now)
        }
        val menu=CruisePlanRunner.data(f,"MirrorDungeonProgressPopup").singleOrNull()
        if(menu!=null)return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,menu,"giveUp"),"按指定层数结束探索",now)
        val themes=CruisePlanRunner.data(f,"MirrorDungeonSelectThemeUIPanel").singleOrNull()
        if(themes!=null)return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,themes,"settings"),"打开探索菜单",now)
        return CruisePlanRunner.waitOrPause(s,now,"等待探索结算")
    }
    private fun nextFloorReady(f:CruiseFrame):Boolean {
        // The saved floor advances before queued gift notices are shown. A gap between
        // popups is not completion: stop at the next playable theme selection boundary.
        if(CruiseMirrorScenes.floorRewardPresent(f)||CruiseMirrorScenes.rewardPresent(f)||
            CruiseMirrorScenes.giftNoticePresent(f)||
            CruisePlanRunner.data(f,"MainUI.SelectEgoGiftPanel").isNotEmpty())return false
        if(CruisePlanRunner.data(f,"MirrorDungeonSelectThemeUIPanel").size!=1)return false
        return CruisePlanRunner.data(f,"MirrorDungeonSelectThemeItemUI")
            .any{CruisePlanRunner.button(f,it,"select")!=null}
    }
    internal fun routePriority(type:String,route:CruiseRoute,seekShop:Boolean=route==CruiseRoute.Shop,skipShops:Boolean=false):Int {
        if(type=="STAIRS"||type=="SAVE")return 0
        if(type=="MIRROR_SHOP"&&seekShop&&!skipShops)return 1
        if(type=="BATTLE"&&route==CruiseRoute.Battle)return if(seekShop)2 else 1
        return when(type) {
            "EVENT","MIRROR_SELECT_EVENT"->if(route==CruiseRoute.Battle)3 else if(seekShop)2 else 1
            "MIRROR_SHOP"->if(skipShops||route==CruiseRoute.Battle)4 else 2
            "BATTLE"->3
            "EVENT_BATTLE"->5
            "AB_BATTLE"->6
            "HARD_BATTLE","HARD_AB_BATTLE"->7
            else->8
        }
    }
    /** Choose a bounded subset for this floor, never mistake a 15-point run goal for 15 points per floor. */
    internal fun selectConstraints(scores:List<Int>,limit:Int,remaining:Int):Set<Int>? {
        if(scores.size>16||limit !in 0..16||remaining<0||scores.any{it !in 1..15})return null
        var best:Set<Int>?=if(remaining==0)emptySet() else null
        var value=-1
        fun visit(index:Int,chosen:Set<Int>,sum:Int) {
            if(sum>remaining||chosen.size>limit)return
            if(chosen.isNotEmpty()&&sum>value){best=chosen;value=sum}
            if(index>=scores.size)return
            visit(index+1,chosen+index,sum+scores[index]);visit(index+1,chosen,sum)
        }
        visit(0,emptySet(),0);return best
    }
}
