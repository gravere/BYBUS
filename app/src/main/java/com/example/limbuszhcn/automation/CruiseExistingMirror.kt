package com.example.limbuszhcn.automation

import org.json.JSONObject

internal enum class ExistingMirrorAction(val title:String) {
    Continue("继续原探索"), Claim("领取奖励后结束"), Discard("不领奖，结束原探索");
    companion object {fun parse(value:String)=entries.firstOrNull{it.name==value}?:Continue}
}

/** One preflight per new task. Never interpret an ended flag as a reward/discard receipt. */
internal object CruiseExistingMirror {
    private const val REWARD="MainUI.MirrorDungeonRewardPopup_Season4"
    private fun step(s:JSONObject)=runCatching {AutomationPlan.parse(s.getJSONObject("plan")).steps.firstOrNull{it.job==AutomationJob.Mirror}}.getOrNull()
    fun pending(s:JSONObject)=s.has("failedMirror")||!s.optBoolean("existingMirrorChecked") && step(s)?.let{
        ExistingMirrorAction.parse(it.options.optString("existingMirror"))!=ExistingMirrorAction.Continue
    }==true
    fun finish(s:JSONObject) {
        s.put("existingMirrorChecked",true).put("label","旧探索已处理，准备执行本次任务")
        if(s.remove("failedMirror")!=null) {
            // Reset only after the same zero-module discard receipt as manual preflight.
            // Do not increment completedInStep or create a successful reward history.
            CruisePlanRunner.clearRound(s)
            CruisePackEventChoices.clear(s)
            SmartBattle.finished(s)
            s.put("failedRestarts",s.optInt("failedRestarts")+1).put("label","未领奖，重新开始本轮")
        }
        listOf("existingMirrorTx","mirrorRewardTx","mirrorBonusSelection","mirrorEarlyExit","planNavigation","planWait",
            "jobScene","jobSceneSince","mirrorFloor","mirrorFloors","mirrorProgressPid","mirrorProgressStale").forEach(s::remove)
    }
    private fun canLookUpDirectory(s:JSONObject,f:CruiseFrame,now:Long):Boolean =
        CruiseEntranceTargets.hasTypedTabs(f) && f.pid>0 && f.generation>0 && now-f.elapsed in 0L..2500L &&
            listOf("pending","planTransaction","expectedBattleEntry","mirrorRewardTx","mirrorEarlyExit",
                "supplyTransaction","dailySkipTx","shopTransaction","observationTx","startBuffConfirm",
                "themeRefreshTx",CruisePackObservation.KEY).none(s::has) &&
            !f.raw.optBoolean("truncated") && !f.raw.optBoolean("touchActive") && !f.raw.optBoolean("displayTransition") &&
            !CruiseEntranceSafety.protectedSurface(f) && !CruiseMirrorScenes.eventPresent(f) &&
            f.raw.optJSONObject("battle")?.let{it.optBoolean("outroPlaying")||it.optBoolean("outroTouch")}!=true &&
            f.models("MainUI.FormationUIPanel").none{it.optBoolean("battle")}

    fun next(s:JSONObject,f:CruiseFrame,now:Long):CruiseBattle.Action? {
        val failed=s.optJSONObject("failedMirror")
        val original=if(failed==null)step(s)?:return null else {
            val current=AutomationPlan.parse(s.getJSONObject("plan")).steps.getOrNull(s.optInt("planStep"))
            if(current?.job!=AutomationJob.Mirror||failed.optInt("pid")!=f.pid||failed.optInt("step")!=s.optInt("planStep")||
                s.has("mirrorRewardTx")||s.optInt("failedRestarts")>=MirrorStrategy.parse(current.options.optJSONObject("strategy")).picks.restartLimit)
                return CruisePlanRunner.stop(s,"任务或探索已变化，未放弃奖励")
            if(CruiseDefeat.present(f)||f.raw.optJSONObject("battle")?.optBoolean("active")==true)
                return CruisePlanRunner.waitOrPause(s,now,"等待失败战斗返回地图")
            current
        }
        val mode=if(failed!=null)ExistingMirrorAction.Discard else ExistingMirrorAction.parse(original.options.optString("existingMirror"))
        if(mode==ExistingMirrorAction.Continue){s.put("existingMirrorChecked",true);return null}
        val entrances=CruisePlanRunner.data(f,"MainUI.MirrorDungeonEntranceScrollUIPanel")
        val entrance=entrances.singleOrNull()
        val saved=CruisePlanRunner.data(f,"Cruise.MirrorSave").singleOrNull()
            ?:entrance ?:CruisePlanRunner.data(f,"Dungeon.Mirror.MirrorDungeonUIManager").singleOrNull()
        var tx=s.optJSONObject("existingMirrorTx")
        val rewards=CruisePlanRunner.data(f,REWARD)
        val reward=rewards.singleOrNull()
        if(tx==null && (entrances.size>1 || rewards.size>1))
            return CruisePlanRunner.waitOrPause(s,now,"等待唯一的镜像迷宫页面")
        if(failed!=null) {
            val receipt=tx?.optString("phase") in listOf("discardReview","discardSent")
            if(saved?.optBoolean("cleared")==true || saved?.has("floor")==true&&saved.optBoolean("running")&&
                saved.optInt("floor")!=failed.optInt("floor"))
                return CruisePlanRunner.stop(s,"探索已通关或楼层已变化，未继续重开")
            if(!receipt&&saved?.has("running")==true&&!saved.optBoolean("running")&&reward==null)
                return CruisePlanRunner.waitOrPause(s,now,"核对失败的探索")
            if(tx==null&&(saved?.optBoolean("running")!=true||saved.optInt("floor",-1)!=failed.optInt("floor")||
                saved.optBoolean("ended")||reward!=null))
                return CruisePlanRunner.waitOrPause(s,now,"等待本层地图恢复")
        }
        // A lobby save may still describe the previous run after a server refresh.
        // At the live entrance, recheck *before* dispatching behind the check popup.
        // Only abandon a read-only lookup. Never acknowledge a pending transaction.
        if(failed==null && rewards.isEmpty() && !s.has("mirrorRewardTx") && entrance!=null &&
            (tx==null || tx.optString("phase")=="navigate" && tx.optInt("pid")==f.pid && tx.optString("mode")==mode.name) &&
            !CruiseMirrorSummary.present(f) && !f.raw.optBoolean("truncated") &&
            f.raw.optJSONObject("battle")?.optBoolean("active")!=true) {
            val opening=entrance.optInt("entryConfirm")!=0 || entrance.optInt("entryCancel")!=0
            val resume=entrance.optInt("resumeConfirm")!=0 || entrance.optInt("resumeCancel")!=0
            if(entrance.opt("running")==false && !resume && saved?.optBoolean("ended")!=true) {
                finish(s)
                return null // normal planner still validates mode, budget and entry
            }
            if(opening || resume && entrance.opt("running")!=true)
                return CruisePlanRunner.waitOrPause(s,now,"等待入口与探索状态同步")
        }
        if(tx==null) {
            if(failed==null && entrances.isEmpty() && rewards.isEmpty()) {
                val exit=CruiseEntranceSafety.dailyExitForMirror(s,f,now)
                if(exit!=null)return CruisePlanRunner.send(s,f,exit,"返回驶入，核对镜像迷宫",now)
            }
            // The final summary remains visible after MirrorSave resets. Open its
            // reward choices first; neither that reset nor this button claims a reward.
            if(CruiseMirrorSummary.present(f))return CruiseMirrorSummary.next(s,f,original.copy(options=
                JSONObject(original.options.toString()).put("saveRewards",false).put("constraints",0)),now)
            if(reward==null) {
                val running=saved?.opt("running") as? Boolean
                val difficultyKnown=saved?.opt("hard") is Boolean
                if(running!=true || !difficultyKnown) {
                    // Opening the outer directory is read-only. A missing/empty lobby
                    // save cannot prove the run is absent and must not block this route.
                    // Only the actual entrance (not the tap receipt) can finish preflight.
                    if(failed==null && entrances.isEmpty() && rewards.isEmpty() && canLookUpDirectory(s,f,now))
                        return CruisePlanRunner.goDrive(s,f,"mirror",now)
                    return CruisePlanRunner.waitOrPause(s,now,when {
                        running==true -> "读取旧探索难度"
                        entrance!=null -> "核对入口探索状态"
                        else -> "检查是否有未完成镜像迷宫"
                    })
                }
            }
            val hard=(reward?:saved)?.opt("hard") as? Boolean
                ?:return CruisePlanRunner.waitOrPause(s,now,"读取旧探索难度")
            tx=JSONObject().put("pid",f.pid).put("mode",mode.name).put("hard",hard)
                .put("at",now).put("phase","navigate")
            s.put("existingMirrorTx",tx)
        }
        if(tx.optString("mode")!=mode.name)return CruisePlanRunner.stop(s,"旧探索处理选项已变化，请重新开始巡航")
        // Ending can return directly to the lobby (including an already-abandoned
        // exploration). Re-open the entrance to obtain a server-backed save, not a
        // lobby singleton. This branch never submits give-up, discard or a claim.
        if(tx.optString("phase")=="ending" && rewards.isEmpty() && !s.has("mirrorRewardTx") &&
            !CruiseMirrorSummary.present(f) && !CruiseEntranceSafety.activeBattle(f) &&
            CruisePlanRunner.data(f,"MainUI.BattleResultUIPanel").isEmpty()) {
            if(entrances.isNotEmpty()) {
                val running=entrance?.opt("running") as? Boolean
                if(entrance!=null && running!=null) {
                    val resume=entrance.optInt("resumeConfirm")!=0 || entrance.optInt("resumeCancel")!=0
                    if(!running && !resume){finish(s);return null}
                    val opening=entrance.optInt("entryConfirm")!=0 || entrance.optInt("entryCancel")!=0
                    val hard=tx.opt("hard") as? Boolean
                    if(running && !resume && !opening && hard!=null && saved?.opt("ended")==true && saved.opt("hard")==hard)
                        return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,entrance,"enter"),"返回旧探索结算",now)
                }
                return CruisePlanRunner.waitOrPause(s,now,"核对旧探索结束结果")
            }
            val safeEntry=if(CruiseEntranceTargets.hasTypedTabs(f))canLookUpDirectory(s,f,now) &&
                (CruiseEntranceTargets.stageEntry(f,true)!=null || CruiseEntranceTargets.stageMapBack(f)!=null ||
                 CruiseEntranceTargets.bottomTab(f,"Stage")!=null || CruiseEntranceTargets.bottomTab(f,"Lobby")!=null)
                else f.controls.any{it.path.contains("MainLobbyUIPanel/")||it.path.contains("EnterMirrorDungeon")}
            if(safeEntry)return CruisePlanRunner.goDrive(s,f,"mirror",now)
        }
        if(tx.optInt("pid")!=f.pid)return CruisePlanRunner.stop(s,"游戏已重启，请核对旧探索结果后重新开始巡航")
        if(mode==ExistingMirrorAction.Claim && (reward!=null||s.has("mirrorRewardTx"))) {
            val hard=tx.opt("hard") as? Boolean ?:return CruisePlanRunner.waitOrPause(s,now,"核对旧探索难度")
            val options=JSONObject(original.options.toString()).put("hard",hard)
                .put("constraints",0).put("saveRewards",false).put("weeklyBonus",0).put("settleExisting",true).apply{remove("hardFromFloor")}
            return CruiseMirrorRewards.next(s,f,original.copy(count=1,options=options),now)
        }
        if(mode==ExistingMirrorAction.Discard&&tx.optString("phase")=="discardSent") {
            val resources=CruisePlanRunner.data(f,"Cruise.UserResources").singleOrNull()
            if(saved?.opt("running")==false&&rewards.isEmpty()&&resources?.has("modules")==true) {
                if(resources.getInt("modules")!=tx.getInt("modulesBefore"))return CruisePlanRunner.stop(s,"模块余额已变化，请核对旧探索结果")
                finish(s);return null
            }
            if(CruiseWaitClock.expired(s,tx.optLong("sentAt"),now))return CruisePlanRunner.stop(s,"等待旧探索结束结果，未重复确认")
            s.put("label","等待旧探索结束");return null
        }
        if(mode==ExistingMirrorAction.Discard&&tx.optString("phase")=="discardReview") {
                val confirm=CruisePlanRunner.data(f,"MainUI.TextOkUIPopup").singleOrNull {
                    it.optInt("confirmationOwner",0)==tx.optInt("rewardOwner",-1)
                }
                if(confirm!=null) {
                    val control=CruisePlanRunner.button(f,confirm,"receive")
                        ?:return CruisePlanRunner.waitOrPause(s,now,"等待放弃奖励确认")
                    if(tx.has("confirmControl")&&tx.optInt("confirmControl")!=control.id)
                        return CruisePlanRunner.stop(s,"旧探索确认窗口已变化，未重复确认")
                    return CruisePlanRunner.send(s,f,control,"确认不领奖，结束旧探索",now,"plan_existing_discard")?.also {
                        MirrorDispatch.mark(tx,f,it,"discardReview")
                        tx.put("phase","discardSent").put("sentAt",now).put("confirmControl",control.id)
                    }
                }
                // The reward panel can become hidden while its confirmation remains visible.
                if(saved?.opt("running")==false&&rewards.isEmpty()) {
                    val modules=CruisePlanRunner.data(f,"Cruise.UserResources").singleOrNull()?.optInt("modules",-1)
                    if(modules==tx.optInt("modulesBefore",-2)){finish(s);return null}
                    return CruisePlanRunner.stop(s,"旧探索已结束，请核对模块余额")
                }
                return CruisePlanRunner.waitOrPause(s,now,"等待放弃奖励提示")
        }
        if(mode==ExistingMirrorAction.Discard&&reward!=null) {
            val resources=CruisePlanRunner.data(f,"Cruise.UserResources").singleOrNull()
            if(resources?.has("modules")!=true)return CruisePlanRunner.waitOrPause(s,now,"核对模块余额")
            // btn_close only returns to the entrance and leaves rewards pending.
            // btn_cancel opens the reward owner's explicit discard confirmation.
            val discard=CruisePlanRunner.button(f,reward,"cancel")?:return CruisePlanRunner.waitOrPause(s,now,"等待不领奖选项")
            val owner=reward.optInt("instance")
            if(owner==0||tx.has("rewardOwner")&&tx.optInt("rewardOwner")!=owner)
                return CruisePlanRunner.stop(s,"结算窗口已变化，未放弃奖励")
            return CruisePlanRunner.send(s,f,discard,"不领奖，结束旧探索",now,"plan_existing_discard_review")?.also {
                MirrorDispatch.mark(tx,f,it,"navigate")
                tx.put("phase","discardReview").put("rewardOwner",owner).put("modulesBefore",resources.getInt("modules"))
            }
        }
        fun end(control:CruiseControl?,label:String):CruiseBattle.Action? {
            val previous=tx.getString("phase")
            return CruisePlanRunner.send(s,f,control,label,now)?.also {
                MirrorDispatch.mark(tx,f,it,previous)
                tx.put("phase","ending")
            }
        }
        // Giving up an exploration first shows the game's defeat result, even
        // when no battle was active. Its confirmation only opens the summary;
        // reward selection remains a separate, verified step above.
        val outcome=CruisePlanRunner.data(f,"MainUI.BattleResultUIPanel").singleOrNull()
        if(saved?.optBoolean("ended")==true && outcome!=null) {
            if(!outcome.optBoolean("defeat")||outcome.optBoolean("victory"))
                return CruisePlanRunner.stop(s,"无法核对旧探索结果，进度已保留")
            val confirm=CruisePlanRunner.button(f,outcome,"confirm")?.takeIf {
                it.path.startsWith("[Canvas]MirrorDungeonPanels/BattleResultPanel_renewal/")
            }?:return CruisePlanRunner.waitOrPause(s,now,"等待旧探索结果就绪")
            return end(confirm,"确认旧探索结束")
        }
        if(CruiseMirrorSummary.present(f))return CruiseMirrorSummary.next(s,f,original.copy(options=
            JSONObject(original.options.toString()).put("saveRewards",false).put("constraints",0)),now)
        if(tx.optString("phase")=="ending")
            return CruisePlanRunner.waitOrPause(s,now,"等待旧探索结算")
        if(f.raw.optJSONObject("battle")?.optBoolean("active")==true)
            return CruisePlanRunner.stop(s,"当前正在战斗，旧探索处理已暂停")
        val exit=CruisePlanRunner.data(f,"MirrorDungeonExitPopup").singleOrNull()
        if(exit!=null) {
            if(!exit.optBoolean("giveUp"))return CruisePlanRunner.stop(s,"退出提示与旧探索处理不一致")
            return end(CruisePlanRunner.button(f,exit,"confirm"),"结束旧探索，查看奖励")
        }
        val progress=CruisePlanRunner.data(f,"MirrorDungeonProgressPopup").singleOrNull()
        if(progress!=null)return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,progress,"giveUp"),"结束旧探索，查看奖励",now)
        val finished=CruisePlanRunner.data(f,"MainUI.MirrorDungeonFinishedPanel").singleOrNull()
        if(finished!=null)return CruiseMirrorSummary.next(s,f,original.copy(options=
            JSONObject(original.options.toString()).put("saveRewards",false).put("constraints",0)),now)
        val ask=CruisePlanRunner.data(f,"MirrorDungeonAskPopup").singleOrNull()
        if(ask!=null) {
            CruisePlanRunner.button(f,ask,"giveUpConfirm")?.let{return end(it,"查看旧探索结算")}
            CruisePlanRunner.button(f,ask,"stop")?.let{return CruisePlanRunner.send(s,f,it,"处理未完成探索",now)}
        }
        val themes=CruisePlanRunner.data(f,"MirrorDungeonSelectThemeUIPanel").singleOrNull()
        if(themes!=null)return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,themes,"settings"),"打开旧探索菜单",now)
        f.controls.singleOrNull{it.path=="[Script]FixedUICanvas/[Button]DungeonSetting"}?.let {
            return CruisePlanRunner.send(s,f,it,"打开旧探索菜单",now)
        }
        if(entrance!=null && listOf("entryConfirm","entryCancel","resumeConfirm","resumeCancel").any { entrance.optInt(it)!=0 })
            return CruisePlanRunner.waitOrPause(s,now,"核对镜像迷宫入口弹窗")
        if(entrance!=null)return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,entrance,"enter"),"查看未完成镜像迷宫",now)
        return CruisePlanRunner.goDrive(s,f,"mirror",now)
    }
}
