package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** Deterministic job execution. Input delivery and confirmed game outcomes are separate. */
internal object CruisePlanRunner {
    fun progress(s:JSONObject):String?=runCatching {
        val plan=AutomationPlan.parse(s.getJSONObject("plan"));val index=s.optInt("planStep")
        val step=plan.steps.getOrNull(index)?:return@runCatching "全部任务已完成"
        CruiseProgress.location(s) ?: ("任务 ${index+1}/${plan.steps.size} · ${step.job.title}"+if(step.count>1)" ${s.optInt("completedInStep")}/${step.count}" else "")
    }.getOrNull()
    fun hasPlan(s:JSONObject)=s.optJSONObject("plan")!=null &&
        runCatching {AutomationPlan.parse(s.getJSONObject("plan")).steps.any {it.job!=AutomationJob.Battle}}.getOrDefault(false)
    // A failed decode must not silently demote a saved route to combat only.
    // The review and the running task use the very same explicit Battle step.
    fun battleOnly(s:JSONObject):Boolean {
        val steps=s.optJSONObject("plan")?.optJSONArray("steps")?:return false
        return steps.length()==1 && steps.optJSONObject(0)?.optString("job")==AutomationJob.Battle.name
    }
    fun invalidPlan(s:JSONObject)=s.has("plan") && runCatching {
        AutomationPlan.parse(s.getJSONObject("plan"))
    }.isFailure
    fun ready(f:CruiseFrame)=f.controls.size>2 && !CruiseLogin.present(f)

    /** Only normal task startup gains the sparse-frame path. Login, read-only
     * acquisition and a pure battle job keep their original owners/criteria. */
    fun readyForPlan(s:JSONObject,f:CruiseFrame):Boolean {
        if(!navigationBattleReady(s,f))return false
        if(ready(f))return true
        if(CruiseEntranceSafety.activeBattle(f) && ownsNavigationBattle(s,f) &&
            currentStep(s)?.job==AutomationJob.Mirror)return true
        val step=currentStep(s) ?: return false
        // A sparse task-owned page is also a starting surface. Hand it to
        // that exact task; this is not authority to close or spend on it.
        if(step.job==AutomationJob.ClaimMail && data(f,"MainUI.MailUIPopup").size==1)return true
        if(step.job==AutomationJob.Mirror && CruiseMirrorRewards.present(s,f))return true
        if(CruiseRewards.needsLobby(step.job) && !s.optBoolean("claimSent") &&
            CruiseEntranceSafety.dailyExitForMirror(s,f,f.elapsed)!=null)return true
        if(CruiseEntranceSafety.protectedSurface(f))return false
        if(step.job==AutomationJob.Battle)return false
        if(CruiseEntranceSafety.knownInspection(f))return CruiseEntranceSafety.verifiedClose(f)!=null
        val preflight = CruiseExistingMirror.pending(s)
        val driving = preflight || step.job in setOf(AutomationJob.Mirror,AutomationJob.Experience,AutomationJob.Thread)
        return (!preflight && (CruiseRewards.atLobby(f,step.job) || CruiseEnergy.atEntry(s,f,step.job))) ||
            CruiseEntranceTargets.bottomTab(f,"Lobby")!=null ||
            driving && (CruiseEntranceTargets.bottomTab(f,"Stage")!=null ||
                CruiseEntranceTargets.stageMapBack(f)!=null ||
                CruiseEntranceTargets.stageEntry(f,step.job==AutomationJob.Mirror||preflight)!=null) ||
            (step.job==AutomationJob.Mirror||preflight) && mirrorEntranceReady(f)
    }

    private fun currentStep(s:JSONObject)=runCatching {
        AutomationPlan.parse(s.getJSONObject("plan")).steps.getOrNull(s.optInt("planStep"))
    }.getOrNull()

    internal fun mirrorStep(s:JSONObject)=currentStep(s)?.job==AutomationJob.Mirror

    // The announcer momentarily reports controller=0 between the last active
    // frame and the loss dialog. Keep provenance separate from the live
    // checkpoint. It must never confer control over another playable turn.
    private const val OUTRO_ORIGIN="defeatOrigin"
    internal fun entryHandoff(s:JSONObject,f:CruiseFrame)=s.has("expectedBattleEntry") &&
        CruiseEntranceTargets.hasTypedTabs(f) && CruiseEntranceSafety.activeBattle(f)

    internal fun observeCheckpoint(s:JSONObject,f:CruiseFrame) {
        if(CruiseMirrorLink.ownsRetry(s,f)) {
            CruiseMirrorLink.adoptRetry(s,f)
            return
        }
        if(!navigationBattleReady(s,f))return
        // begin() was delivered on the formation screen. Keep that proof
        // until next() accepts the hand. Replacing it here makes a second
        // ownership check in this very tick see an unrelated active fight.
        if(entryHandoff(s,f))return
        val prev=s.optJSONObject("checkpoint")
        val next=f.checkpoint(prev)
        if(prev!=null && s.optBoolean("seenBattle") && prev.optInt("pid")==f.pid &&
            prev.optLong("lastInputAt")==next.optLong("lastInputAt") && !s.has("expectedBattleEntry")) {
            if(next.opt("battleActive")==false || prev.optInt("battle")==next.optInt("battle") &&
                (!next.has("battleRound") || !next.has("mirrorRun"))) {
                rememberOrigin(s,f,prev,next)
            }
        }
        s.put("checkpoint",next)
    }

    // A sparse sample must not erase the last provable owner. Do not tag the sample
    // itself active or invent a save. Re-entry must prove the same run again.
    private fun rememberOrigin(s:JSONObject,f:CruiseFrame,prev:JSONObject,next:JSONObject) {
        if(prev.opt("battleActive")!=true && !prev.has(OUTRO_ORIGIN))return
        if(!mirrorStep(s) || f.raw.optBoolean("truncated") || f.raw.optBoolean("touchActive") ||
            data(f,"Dungeon.Mirror.MirrorDungeonUIManager").isNotEmpty() ||
            data(f,"MainUI.BattleResultUIPanel").isNotEmpty() ||
            data(f,"MainUI.FormationUIPanel").isNotEmpty() || data(f,"MainUI.MirrorDungeonEntranceScrollUIPanel").isNotEmpty() ||
            f.controls.any {it.role.startsWith("mirror_") || it.path.contains("MirrorDungeon") || it.path.contains("FormationUI")} ||
            CruiseMirrorScenes.eventPresent(f) || CruiseMirrorScenes.rewardPresent(f) ||
            CruiseMirrorScenes.floorRewardPresent(f) || CruiseShop.present(f) || CruiseLogin.present(f) ||
            data(f,PossibilityGifts.PANEL).isNotEmpty() || CruiseMirrorRewards.present(s,f))return
        val origin=if(prev.opt("battleActive")==true && prev.optInt("battle")!=0 &&
            prev.optInt("battleRound")>0 && prev.optString("mirrorRun").isNotEmpty() && prev.optInt("mirrorDungeon")>0)
            JSONObject().put("battle",prev.optInt("battle")).put("at",prev.optLong("capturedAt"))
                .put("step",s.optInt("planStep")).put("iteration",s.optInt("completedInStep"))
                .put("run",prev.getString("mirrorRun")).put("dungeon",prev.getInt("mirrorDungeon"))
                .put("round",prev.optInt("battleRound"))
        else prev.optJSONObject(OUTRO_ORIGIN)?:return
        val start=origin.optLong("at")
        if(start<=0 || f.elapsed-start !in 0..CruiseWaitClock.RESPONSE_LIMIT ||
            origin.optInt("step")!=s.optInt("planStep") || origin.optInt("iteration")!=s.optInt("completedInStep") ||
            next.optInt("battle").let{it!=0 && it!=origin.optInt("battle")})return
        val rows=f.models("Cruise.MirrorSave")
        if(rows.size>1)return
        val save=rows.singleOrNull()
        if(save!=null && !CruiseMirrorLink.sameLocation(origin,save))return
        next.put(OUTRO_ORIGIN,origin)
        if((prev.opt("battleActive")==true || prev.optBoolean("bridgeGap")) && !s.has("pending") &&
            !s.optBoolean("outroSent") && f.raw.optJSONObject("battle")?.optInt("liveControllers")?.let{it>1}!=true &&
            (save==null || next.optString("mirrorRun")==origin.optString("run")))
            next.put("bridgeGap",true)
    }

    private fun sameRun(s:JSONObject,f:CruiseFrame,origin:JSONObject):Boolean =
        origin.optInt("step")==s.optInt("planStep") && origin.optInt("iteration")==s.optInt("completedInStep") &&
            origin.optString("run").isNotEmpty() && origin.optString("run")==CruiseNavigation.mirrorRun(f) &&
            origin.optInt("dungeon")>0 && origin.optInt("dungeon")==f.models("Cruise.MirrorSave").singleOrNull()?.optInt("dungeon")

    private fun sameDefeat(s:JSONObject,f:CruiseFrame,previous:JSONObject,battle:JSONObject):Boolean {
        val origin=previous.optJSONObject(OUTRO_ORIGIN)?:return false
        val receipt=s.optJSONObject("lastInput")?:return false
        val start=origin.optLong("at")
        return start>0 && f.elapsed-start in 0..CruiseWaitClock.RESPONSE_LIMIT && origin.optInt("step")==s.optInt("planStep") &&
            origin.optInt("battle")==battle.optInt("controllerId") && origin.optInt("round")>0 &&
            battle.optInt("round")==origin.optInt("round") && battle.optString("stageType")=="MIRROR_DUNGEON" &&
            receipt.optString("purpose")=="battle_outro" && receipt.opt("delivered")==true &&
            receipt.optInt("pid")==f.pid && receipt.optLong("at") in start..f.elapsed &&
            s.optBoolean("outroSent") && currentStep(s)?.job==AutomationJob.Mirror &&
            sameRun(s,f,origin) &&
            (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0L)==previous.optLong("lastInputAt") &&
            data(f,"AskAfterDefeatBattlePopup").singleOrNull()?.optString("selection")=="None"
    }

    private fun resumesAfterCut(s:JSONObject,f:CruiseFrame,previous:JSONObject,battle:JSONObject):Boolean {
        if(!previous.optBoolean("bridgeGap") || s.optBoolean("outroSent") || s.has("pending") ||
            battle.optString("stageType")!="MIRROR_DUNGEON" || battle.optInt("liveControllers")!=1 ||
            !battle.optBoolean("turnKnown") || battle.optBoolean("outroPlaying") ||
            data(f,"AskAfterDefeatBattlePopup").isNotEmpty() || data(f,"MainUI.BattleResultUIPanel").isNotEmpty())return false
        val origin=previous.optJSONObject(OUTRO_ORIGIN)?:return false
        return f.elapsed-origin.optLong("at") in 0L..15_000L &&
            !s.has("unconfirmedInput") && !s.has("planTransaction") && !s.has("mirrorRewardTx") &&
            origin.optInt("battle")==battle.optInt("controllerId") && battle.optInt("round")>=maxOf(1,origin.optInt("round")) &&
            (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0L)==previous.optLong("lastInputAt") &&
            sameRun(s,f,origin) &&
            currentStep(s)?.job==AutomationJob.Mirror
    }

    /** The current frame cannot authorize itself by overwriting the old checkpoint. */
    internal fun ownsNavigationBattle(s:JSONObject,f:CruiseFrame):Boolean {
        val battle=f.raw.optJSONObject("battle")?:return false
        val controller=battle.optInt("controllerId")
        if(!CruiseEntranceSafety.activeBattle(f)||controller==0)return false
        if(expectedBattleEntry(s,f) || CruiseMirrorLink.ownsRetry(s,f))return true
        val previous=s.optJSONObject("checkpoint")?:return false
        return s.optBoolean("seenBattle") && previous.optInt("pid")==f.pid &&
            (previous.opt("battleActive")==true && previous.optInt("battle")==controller ||
                sameDefeat(s,f,previous,battle) || resumesAfterCut(s,f,previous,battle))
    }
    internal fun navigationBattleReady(s:JSONObject,f:CruiseFrame):Boolean =
        !CruiseEntranceTargets.hasTypedTabs(f) || !CruiseEntranceSafety.activeBattle(f) ||
            currentStep(s)?.job.let{it==null||it==AutomationJob.Battle} || ownsNavigationBattle(s,f)

    // A result touch can reveal the next menu before the old combat controller
    // detaches. Keep the ownership gate and its original timeout untouched.
    internal fun waitForBattleTransition(s:JSONObject,f:CruiseFrame,now:Long):CruiseBattle.Action? {
        val pending = waitOrPause(s,now,"当前战斗不属于本任务，任务进度已保留")
        val last = s.optJSONObject("lastInput") ?: return pending
        val at = last.optLong("at",-1)
        if (s.optString("status")!="paused" && s.optBoolean("seenBattle") &&
            last.optString("purpose")=="battle_outro" && last.opt("delivered")==true &&
            f.pid>0 && last.optInt("pid")==f.pid && last.optLong("generation",-1) in 0L until f.generation.toLong() &&
            at>=0 && f.elapsed-at in 0L..CruiseWaitClock.RESPONSE_LIMIT && now-at in 0L..CruiseWaitClock.RESPONSE_LIMIT &&
            f.raw.optLong("capturedElapsed",f.elapsed)>=at) {
            val same=sameOutroController(s,f,at)
            if(maxOf(f.elapsed,now)-at<=8_000L || same)s.put("label","等待战斗结算画面切换")
            if(same)return CruiseMirrorLink.victory(s,f,now)
        }
        return pending
    }

    // A slow result request can re-expose the just-dismissed controller.
    // This may identify a result, never a playable turn.
    private fun sameOutroController(s:JSONObject,f:CruiseFrame,at:Long):Boolean {
        val previous=s.optJSONObject("checkpoint")?:return false
        val origin=previous.optJSONObject(OUTRO_ORIGIN)?:return false
        val battle=f.raw.optJSONObject("battle")?:return false
        val save=f.models("Cruise.MirrorSave").singleOrNull()?:return false
        val dungeon=origin.optInt("dungeon",previous.optInt("mirrorDungeon"))
        val observed=origin.optLong("at")
        return previous.optInt("pid")==f.pid && previous.opt("battleActive")==false &&
            observed>0 && at-observed in 0L..CruiseWaitClock.RESPONSE_LIMIT &&
            previous.optLong("lastInputAt")== (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0L) &&
            origin.optInt("step",-1)==s.optInt("planStep") && origin.optInt("iteration")==s.optInt("completedInStep") &&
            origin.optInt("battle")!=0 &&
            battle.optBoolean("active") && battle.optInt("controllerId")==origin.optInt("battle") &&
            battle.optString("stageType")=="MIRROR_DUNGEON" && battle.optInt("round")>0 &&
            battle.optInt("round")==origin.optInt("round") && dungeon>0 && save.optInt("dungeon")==dungeon &&
            save.optInt("floor",-1)>=0 && save.optInt("floor")==s.optInt("mirrorFloor",-1) &&
            currentStep(s)?.job==AutomationJob.Mirror
    }

    internal fun mirrorEntranceReady(f:CruiseFrame):Boolean {
        val m=models(f,"MainUI.MirrorDungeonEntranceScrollUIPanel").singleOrNull()?:return false
        if(listOf("entryConfirm","entryCancel","resumeConfirm","resumeCancel").any{m.optInt(it)!=0})return false
        return control(f,m,"enter")?.path?.startsWith(
            "[Canvas]RatioMainUI/[Rect]PanelRoot/[UIPanel]MirrorDungeonEntranceScrollUIPanel(Clone)/") == true
    }

    fun loadingGrace(s:JSONObject):Long = if(s.optJSONObject("planTransaction")?.optString("kind")=="daily_entry" ||
        s.has("expectedBattleEntry") || s.optBoolean("seenBattle") || s.optString("battlePhase")=="await_transition") 90_000 else 10_000
    fun expectedBattleEntry(s:JSONObject,f:CruiseFrame):Boolean {
        val checkpoint=s.optJSONObject("checkpoint")?:return false
        val tx=s.optJSONObject("planTransaction")?.takeIf{it.optString("kind")=="daily_entry"}
            ?:s.optJSONObject("expectedBattleEntry")?.takeIf{it.optInt("pid")==f.pid}?:return false
        return checkpoint.optInt("pid")==f.pid &&
            f.raw.optJSONObject("battle")?.optBoolean("active")==true &&
            ((f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0)<=tx.optLong("at") ||
                CruiseMirrorEntry.verifiedLoadingTouch(s,f,tx,checkpoint))
    }
    fun expectedBattleResult(s:JSONObject,f:CruiseFrame):Boolean {
        val checkpoint=s.optJSONObject("checkpoint")?:return false
        if(checkpoint.optInt("pid")!=f.pid || checkpoint.optInt("battle")==0 || !s.optBoolean("seenBattle") ||
            f.raw.optJSONObject("battle")?.optBoolean("active")==true ||
            (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0)>checkpoint.optLong("lastInputAt"))return false
        val step=runCatching {AutomationPlan.parse(s.getJSONObject("plan")).steps.getOrNull(s.optInt("planStep"))}.getOrNull()
        if(step?.job !in setOf(AutomationJob.Experience,AutomationJob.Thread))return false
        val outcome=models(f,"MainUI.BattleResultUIPanel").singleOrNull()?:return false
        // Pausing automation cannot stop an already running game animation. Recognize its
        // completed battle, but leave victory/defeat handling and result input to daily().
        return outcome.optBoolean("victory") != outcome.optBoolean("defeat") && control(f,outcome,"confirm")!=null
    }
    private fun models(f:CruiseFrame,type:String)=f.models(type)
    private fun control(f:CruiseFrame,m:JSONObject?,key:String)=m?.optInt(key)?.takeIf{it!=0}?.let{id->f.controls.singleOrNull{it.id==id}}
    private fun find(f:CruiseFrame,vararg suffix:String)=f.controls.filter {c->suffix.any{c.path.endsWith(it)}}.singleOrNull()
    private fun pause(s:JSONObject,message:String):CruiseBattle.Action? {s.put("status","paused").put("label",message);return null}
    private fun action(s:JSONObject,f:CruiseFrame,c:CruiseControl?,label:String,now:Long,purpose:String="plan_navigate"):CruiseBattle.Action? {
        if(c==null)return waitOrPause(s,now,"等待页面就绪")
        val last=s.optJSONObject("planNavigation")
        if(last?.optString("scene")==f.scene && last.optInt("id")==c.id) {
            val limit=if(purpose.startsWith("plan_scroll"))12_000L else CruiseWaitClock.RESPONSE_LIMIT
            if(now-last.optLong("at")>limit)CruiseTakeover.request(s,"页面响应较慢，正在重新定位")
            return null
        }
        s.put("planNavigation",JSONObject().put("scene",f.scene).put("id",c.id).put("at",now))
            .put("label",label)
        s.remove("planWait")
        return CruiseBattle.Action(c,purpose)
    }
    private fun complete(s:JSONObject,step:AutomationStep,count:Int=1,keepScene:Boolean=false) {
        if(step.job==AutomationJob.MakeModules)CruiseModuleRecovery.clearOrphan(s)
        val done=s.optInt("completedInStep")+count
        CruiseHistory.result(s,s.optInt("planStep"),done,done>=step.count&&!step.options.optBoolean("repeatUntilNoReward"))
        if(done>=step.count && !step.options.optBoolean("repeatUntilNoReward"))s.put("planStep",s.optInt("planStep")+1).put("completedInStep",0)
        else s.put("completedInStep",done)
        for(k in listOf("planNavigation","jobState","planTransaction","jobScene","jobSceneSince","seenBattle","battlePhase","selectedCost","selectedStage","selectedAt","selectedPid","claimSent","claimObserved","passClaim","mailClaim","rewardSection","rewardTab","rewardMission","rewardViewport","eventState","eventSince","eventGeneration","observedConstraintScore","refillConfirmed","selectedBatch","resultCount","dailyCounterState","dailyScrollState","teamApplyWait","appliedTeamCode")) {
            if(keepScene&&done<step.count&&k in setOf("jobScene","jobSceneSince"))continue
            s.remove(k)
        }
        s.remove("dailyEntryProof")
        CruisePackEventChoices.clear(s)
        s.remove("planWait")
        s.put("label","${step.job.title}已完成")
        if(step.job==AutomationJob.Mirror) {
            clearRound(s)
            s.remove("failedRestarts")
            s.put("mirrorRoundsDone",s.optInt("mirrorRoundsDone")+count)
        }
    }
    internal fun clearRound(s:JSONObject) {
            CruiseBench.clear(s)
            CruiseMirrorContinuation.clear(s)
            // Only after a confirmed settlement/discard. A network restart
            // in the next run must not try to rejoin the previous floor.
            s.remove("battleRejoin")
            s.remove("battleNetworkInterrupted")
            if(s.optJSONObject("checkpoint")?.optBoolean("battleActive")==true)s.remove("checkpoint")
            for(key in listOf("fusionStarsSpent","packSpent","packPaidThrough","packDraw","packFallback",CruisePackObservation.KEY,
                "themeRefreshClosed","battleRetry","battleRetries","openingSelection","openingCheck","battlePhase",
                "seenBattle","selectedStage","shopTransaction","targetFusion","guideChoice","guideRoute","guideReward","floorRewardChoice","expectedBattleEntry","egoLedger","egoIntent","boughTurn",HelmBough.INTENT,"driveDirectoryRead","driveDirectoryRetry"))s.remove(key)
            s.remove("startBuffConfirm");s.remove("startBuffSelection");s.remove("openingStarlightReceipt")
            for(k in listOf("observationFilterReset","observationSelection","observationScroll"))s.remove(k)
            for(k in listOf("mirrorRewardTx","mirrorBonusSelection","verifiedConstraintScore","mirrorEarlyExit"))s.remove(k)
            for(k in listOf("mirrorStartFloor","mirrorStartClearedFloor","mirrorFloor","mirrorFloors","mirrorProgressPid","mirrorProgressStale","themeRefreshVisit","themeRefreshUsed","themeRefreshTx",
                "mirrorClearedFloor","mirrorSummaryPage","themeSelection","themeDecision","shopVisit","shopProgress",
                "constraintSelection","startBuffObservation",PossibilityGifts.CLOSED,"formationSelection","formationRefresh","verifiedGameSlot"))s.remove(k)
    }
    fun next(s:JSONObject,f:CruiseFrame,now:Long):CruiseBattle.Action? {
        val plan=AutomationPlan.parse(s.getJSONObject("plan"))
        val step=plan.steps.getOrNull(s.optInt("planStep"))
        // Receipts can open after the balance already advanced the ledger. Drain
        // the owned final-summary notice before navigating or declaring done.
        if(step?.job==AutomationJob.Mirror ||
            plan.steps.getOrNull(s.optInt("planStep")-1)?.job==AutomationJob.Mirror) {
            CruiseMirrorSummary.receipt(f)?.let {
                return CruiseMirrorRewardNotices.acknowledge(s,f,it,now)
            }
        }
        if(CruiseSupply.levelReady(s,f,plan,now))return CruiseSupply.next(s,f,now)
        if(step==null) {s.put("status","done").put("label",s.optString("stopReason","本次任务已全部完成"));return null}
        if(step.job==AutomationJob.Mirror&&step.options.optBoolean(CruiseSettlementConsent.PREVIEW))
            return CruiseMirrorRewards.preview(s,f,step,now)
        if(!navigationBattleReady(s,f))
            return waitForBattleTransition(s,f,now)
        if(CruiseSupply.pending(s))return CruiseSupply.next(s,f,now)
        CruiseProgress.observe(s,f)
        if(CruiseDefeat.present(f))return CruiseDefeat.next(s,f,now)
        if(f.raw.optJSONObject("battle")?.optBoolean("active")!=true&&
            (data(f,"Dungeon.Mirror.MirrorDungeonUIManager").isNotEmpty()||
                data(f,"MainUI.BattleResultUIPanel").singleOrNull()?.optBoolean("victory")==true)) {
            s.remove("battleRetry");s.remove("battleRetries")
            // Unity can reuse the same controller, including after a one-turn fight.
            // Only an observed result/map resets per-battle E.G.O limits, never an animation.
            SmartBattle.finished(s);s.remove("egoLedger");s.remove("egoIntent")
            s.remove("boughTurn");s.remove(HelmBough.INTENT)
        }
        if(CruiseMirrorScenes.giftNoticePresent(f))return CruiseMirrorScenes.giftNotice(s,f,now)
        s.remove("giftNoticeState")
        // These informational overlays can appear on navigation even on an existing account.
        // Their underlying controls stay alive; never try to click through them.
        informationalClose(f)?.let { return action(s,f,it,"关闭游戏说明",now,"plan_notice") }
        // The battle controller and event dialogue can outlive the visible post-elite gift.
        // Route the complete single-offer model first. Never infer selection from a label.
        if(step.job==AutomationJob.Mirror && !s.has("mirrorRewardTx") && !f.raw.optBoolean("truncated")) {
            val single=data(f,PossibilityGifts.PANEL).singleOrNull()
            if(single!=null && single.optInt("maximum")==1 && single.has("giveUp") &&
                data(f,PossibilityGifts.ITEM).size==1)
                return CruiseMirror.singleReward(s,f,single,now)
        }
        // Pause/resume leaves the immutable plan and outstanding transaction intact.
        if(s.optBoolean("seenBattle")&&step.job in setOf(AutomationJob.Experience,AutomationJob.Thread,AutomationJob.Mirror,AutomationJob.Battle)&&
            CruiseBattle.outro(f)!=null)return CruiseBattle.next(s,f,now)
        val battle=f.raw.optJSONObject("battle")?.let{it.optBoolean("active")||it.optInt("egoAnimation")!=0}==true
        if(CruiseEntranceTargets.hasTypedTabs(f) && CruiseMirrorScenes.eventPresent(f) &&
            step.job !in setOf(AutomationJob.Mirror,AutomationJob.Battle) &&
            !CruiseMirrorScenes.combatEvent(f,step.job,ownsNavigationBattle(s,f)))
            return waitOrPause(s,now,"当前事件不属于这项巡航任务，未代选")
        if(CruiseMirrorScenes.eventPresent(f) && step.job in setOf(AutomationJob.Experience,AutomationJob.Thread,AutomationJob.Mirror,AutomationJob.Battle))
            return CruiseMirrorScenes.event(s,f,now,if(step.job==AutomationJob.Mirror)
                CruiseTreatment.strategy(step.options.optJSONObject("strategy"),s.optJSONObject("teamSnapshot")).eventChoices
            else emptyList())
        for(k in listOf("eventState","eventSince","eventGeneration"))s.remove(k)
        if(battle || f.controls.any{it.role=="mirror_theme" || it.path.contains("/MirrorDungeonNodeUI/")})
            CruisePackEventChoices.leave(s,f,now)
        if(battle) {
            s.remove("planWait")
            if(step.job !in setOf(AutomationJob.Experience,AutomationJob.Thread,AutomationJob.Mirror,AutomationJob.Battle))
                return pause(s,"当前正在战斗，请先结束战斗后继续任务")
            if(s.has("expectedBattleEntry")||s.optJSONObject("planTransaction")?.optString("kind")=="daily_entry") {
                // An especially short fight can go straight from Start to
                // results. The next confirmed entry cannot own its old phase.
                s.remove(CruiseBattleWait.KEY);s.remove("battlePhase");s.remove("roundUnreadSince")
                SmartBattle.clear(s)
            }
            if(s.has("expectedBattleEntry") && CruiseEntranceTargets.hasTypedTabs(f))
                s.put("checkpoint",f.checkpoint())
            s.put("seenBattle",true)
            s.remove("expectedBattleEntry");s.remove("entryRepair")
            s.remove("formationRefresh")
            if(s.optJSONObject("planTransaction")?.optString("kind")=="daily_entry") {
                val tx=s.getJSONObject("planTransaction")
                s.put("modulesUsed",s.optInt("modulesUsed")+tx.getInt("cost"));s.remove("planTransaction")
            }
            return CruiseBattle.next(s,f,now)
        }
        val dailyEntry=s.optJSONObject("planTransaction")?.takeIf{it.optString("kind")=="daily_entry"}
        val observedResult=models(f,"MainUI.BattleResultUIPanel").singleOrNull()
        if(dailyEntry!=null && observedResult!=null && s.optInt("selectedStage")>0 &&
            observedResult.optInt("stage") == s.optInt("selectedStage") &&
            observedResult.optBoolean("victory") != observedResult.optBoolean("defeat")) {
            // The game can finish while automation is paused. Its actual result settles
            // the entry; a delivered tap alone never proves a completed daily run.
            s.put("seenBattle",true).put("modulesUsed",s.optInt("modulesUsed")+dailyEntry.getInt("cost"))
            s.remove("planTransaction")
        }
        if(dailyEntry==null && step.job==AutomationJob.Mirror)
            s.optJSONObject("expectedBattleEntry")?.let{
                if(!CruiseMirrorEntry.resultReached(s,f,it))CruiseMirrorEntry.atNextTheme(s,f,it)
            }
        val entry=s.optJSONObject("planTransaction")?.takeIf{it.optString("kind")=="daily_entry"}
            ?:s.optJSONObject("expectedBattleEntry")
        if(entry!=null) {
            if(dailyEntry==null&&step.job==AutomationJob.Mirror) {
                CruiseMirrorEntry.retry(s,f,entry,now)?.let{return it}
                if(!s.has("expectedBattleEntry"))return null
                if(models(f,"MainUI.FormationUIPanel").any{it.optBoolean("mirrorFormation")&&it.optBoolean("battle")}) {
                    if(CruiseWaitClock.expired(s,entry.optLong("at"),now))return pause(s,"仍在出战页，请检查可出战人员或开始按钮")
                    s.put("label","正在确认是否已进入战斗");return null
                }
            }
            if(CruiseWaitClock.expired(s,entry.optLong("at"),now))return pause(s,"战斗加载尚未完成，进度已保留")
            s.put("label","正在载入战斗");return null
        }
        // Never act on a one-frame pool/scene transition.
        if(s.optString("jobScene")!=f.scene) {
            s.remove("planWait")
            s.put("jobScene",f.scene).put("jobSceneSince",now).put("jobGeneration",f.generation).put("jobFrameAt",f.elapsed);return null
        }
        if(f.elapsed<=s.optLong("jobFrameAt")||!CruisePacing.settled(f,s.optLong("jobGeneration"),s.optLong("jobSceneSince"),now))return null
        if(step.job !in setOf(AutomationJob.RefillEnergy,AutomationJob.MakeModules) &&
            (models(f,"MainUI.ChargeEnkephalinByLunacyPanel").isNotEmpty()||
                models(f,"MainUI.PurchaseEnkephalinModulePanel").isNotEmpty()||
                models(f,"MainUI.ChargeEnkephalinByEnkephalinBoxPanel").isNotEmpty())) {
            val close=CruiseEnergy.completedPanel(s,f)
                ?:return waitOrPause(s,now,"正在核对脑啡肽窗口")
            return action(s,f,close,"返回任务",now)
        }
        if(step.job!=AutomationJob.ClaimMail) models(f,"MainUI.MailUIPopup").singleOrNull()?.let {m->
            return action(s,f,control(f,m,"close"),"返回任务",now)
        }
        if(step.job !in setOf(AutomationJob.ClaimMissions,AutomationJob.ClaimPass)) models(f,"MainUI.BattlePassUIPopup").singleOrNull()?.let {m->
            return action(s,f,control(f,m,"close"),"返回任务",now)
        }
        return when(step.job) {
            AutomationJob.RefillEnergy->refill(s,f,step,now)
            AutomationJob.MakeModules->modules(s,f,step,now)
            AutomationJob.Experience,AutomationJob.Thread->if(step.options.optBoolean("skip"))CruiseDailySkip.next(s,f,step,plan.budget,now) else daily(s,f,step,plan.budget,now)
            AutomationJob.ClaimMissions,AutomationJob.ClaimPass,AutomationJob.ClaimMail->rewards(s,f,step,now)
            AutomationJob.Mirror->CruiseMirror.next(s,f,step,now)
            AutomationJob.Battle->CruiseBattle.next(s,f,now)
        }
    }

    internal fun informationalClose(f:CruiseFrame):CruiseControl? {
        val help=models(f,"Manual.ManualPanelBase").mapNotNull{control(f,it,"close")}.distinctBy{it.id}
        if(help.size==1)return help.single()
        return f.controls.singleOrNull {
            it.path == "[Canvas]RatioMainUI/[Rect]PopupRoot/PersonalityLevelLimitReleaseUIPopup(Clone)/PanelGroup/PopupBase/Container/Button_OK"
        }
    }

    private fun refill(s:JSONObject,f:CruiseFrame,step:AutomationStep,now:Long)=
        if(step.options.optString("source")=="boxes")CruiseSupply.boxes(s,f,step,now)else CruiseEnergy.refill(s,f,step,now)
    private fun modules(s:JSONObject,f:CruiseFrame,step:AutomationStep,now:Long):CruiseBattle.Action? {
        val panel=models(f,"MainUI.PurchaseEnkephalinModulePanel").singleOrNull()
        val resources=models(f,"Cruise.UserResources").singleOrNull()
        val outstanding=s.optJSONObject("planTransaction")
        fun converted(tx:JSONObject,owned:Int,energy:Int):Boolean {
            val count=tx.optInt("quantity",1)
            // Natural energy regeneration can tick during the confirmation.
            return tx.optString("kind")=="module" && count>0 && tx.optInt("cost")>0 &&
                tx.optInt("before",-1)>=0 && owned.toLong()==tx.optLong("before")+count &&
                energy>=0 && energy.toLong()<=tx.optLong("energy")-tx.optLong("cost")+1
        }
        if(outstanding!=null && resources!=null &&
            converted(outstanding,resources.optInt("modules",-1),resources.optInt("energy",-1))) {
            CruiseLastRun.moduleReceipt(s,outstanding)
            complete(s,step,keepScene=true);return null
        }
        if(outstanding?.optBoolean("makeAll")==true){
            if(CruiseWaitClock.expired(s,outstanding.optLong("at"),now))
                return pause(s,"模块数量尚未核对，不会重复兑换")
            s.put("label","正在核对模块与体力余额")
            return null
        }
        if(panel==null)return energyPage(s,f,true,now)
        val m=JSONObject(panel.toString())
        if(resources?.has("energy")==true)m.put("energy",resources.getInt("energy"))
        if(resources?.has("modules")==true)m.put("owned",resources.getInt("modules"))
        if(!listOf("owned","quantity","energy","unitEnergy").all(m::has))return pause(s,"无法核对模块制作数量，未消耗体力")
        val tx=s.optJSONObject("planTransaction")
        if(tx!=null) {
            if(converted(tx,m.getInt("owned"),m.getInt("energy"))) {
                CruiseLastRun.moduleReceipt(s,tx)
                complete(s,step,keepScene=true);return null
            }
            if(!CruiseWaitClock.expired(s,tx.optLong("at"),now))return null
            when(CruiseModuleRecovery.check(s,tx,f,now,panel,resources)) {
                CruiseModuleRecovery.Result.STOP -> return pause(s,"模块制作结果未确认，不会重复操作")
                CruiseModuleRecovery.Result.OBSERVE -> { s.put("label","正在核对模块与脑啡肽余额");return null }
                CruiseModuleRecovery.Result.REPLAN -> s.remove("planNavigation")
            }
        }
        if(step.options.optBoolean("makeAll")) {
            val max=m.optInt("maximum",-1)
            val energy=m.getInt("energy")
            val unit=m.getInt("unitEnergy")
            if(resources==null || resources.optInt("energy",-1)!=energy || resources.optInt("modules",-1)!=m.getInt("owned") ||
                energy<0 || m.getInt("owned")<0 || unit<=0 || max<0 || max>energy/unit)
                return waitOrPause(s,now,"核对可制作的模块数量")
            if(max==0){
                if(energy>=unit)return waitOrPause(s,now,"等待模块制作上限刷新")
                complete(s,step);s.put("label","当前体力不足以制作模块，已跳过");return null
            }
            if(m.getInt("quantity")!=max)
                return action(s,f,control(f,m,"maximumButton"),"选择全部 $max 个模块",now,"plan_counter")
            val request=action(s,f,control(f,m,"confirm"),"制作 $max 个模块",now,"plan_module")?:return null
            CruiseModuleRecovery.clearOrphan(s)
            s.put("planTransaction",JSONObject().put("kind","module").put("makeAll",true)
                .put("before",m.getInt("owned")).put("quantity",max).put("energy",energy)
                .put("cost",max*unit).put("at",now))
            return request
        }
        val target=step.options.optInt("targetStock",0)
        if(target>0 && m.getInt("owned")>=target) {complete(s,step.copy(count=1));return null}
        if(m.getInt("quantity")!=1) {
            val minimum=control(f,m,"minimum")?:return pause(s,"请将模块制作数量设为 1 后继续")
            return action(s,f,minimum,"设置制作数量",now,"plan_counter")
        }
        if(m.getInt("unitEnergy")<=0)return pause(s,"无法核对制作消耗，未制作模块")
        if(m.getInt("energy")<m.getInt("unitEnergy")) {
            if(target>m.getInt("owned"))return pause(s,"模块还差 ${target-m.getInt("owned")} 个，体力不足")
            complete(s,step.copy(count=1));return null
        }
        val button=control(f,m,"confirm")?:return pause(s,"当前不能制作模块")
        val request=action(s,f,button,"制作模块 · ${s.optInt("completedInStep")+1}/${step.count}",now,"plan_module")?:return null
        CruiseModuleRecovery.clearOrphan(s)
        s.put("planTransaction",JSONObject().put("kind","module").put("before",m.getInt("owned"))
            .put("energy",m.getInt("energy")).put("cost",m.getInt("unitEnergy")).put("at",now)
            .apply { if(tx!=null) put("replanned",true) })
        return request
    }
    internal fun energyPage(s:JSONObject,f:CruiseFrame,modules:Boolean,now:Long):CruiseBattle.Action? {
        val tab=f.controls.filter {it.path.contains("PurchaseEnkephalinUIPopup") &&
            it.path.endsWith(if(modules)"/[Button]ChargeModule" else "/[Button]ChargeAsLunacy")}.singleOrNull()
        if(tab!=null)return action(s,f,tab,if(modules)"打开模块制作" else "打开体力兑换",now)
        val open=CruiseEnergy.stamina(f)
        return if(open!=null)action(s,f,open,"打开脑啡肽",now) else goHome(s,f,now)
    }
    private fun daily(s:JSONObject,f:CruiseFrame,step:AutomationStep,budget:AutomationBudget,now:Long):CruiseBattle.Action? {
        val exp=step.job==AutomationJob.Experience
        val outcome=models(f,"MainUI.BattleResultUIPanel").singleOrNull()
        val result=control(f,outcome,"confirm")
        if(s.optBoolean("seenBattle") && result!=null) {
            if(outcome?.optBoolean("defeat")==true)return pause(s,"本次采光未通关，已暂停；不会重复消耗模块")
            if(outcome?.optBoolean("victory")!=true)return pause(s,"尚未确认采光胜利，未计入完成次数")
            val batch=s.optInt("selectedBatch",1)
            val actual=outcome.optInt("progressCount",if(batch==1)1 else -1)
            if(actual!=batch || outcome.has("stage")&&outcome.optInt("stage")!=s.optInt("selectedStage"))
                return pause(s,"游戏返回的采光完成次数与本批不符，进度已保留")
            CruiseEarnings.recordBattleResult(s,outcome)
            s.put("jobState","result_seen").put("resultCount",actual)
            return action(s,f,result,"结束本场采光",now)
        }
        if(s.optString("jobState")=="result_seen" && f.controls.none{it.path.contains("BattleResult")||it.path.contains("ResultPanel")}) {
            complete(s,step,s.optInt("resultCount",1));return null
        }
        if(s.optBoolean("seenBattle"))return waitOrPause(s,now,"等待采光结算")
        val fallbackStart=f.controls.filter {it.path.endsWith("/[Button]StartBattle") &&
            (it.path.contains("Formation")||it.path.contains("BattleReady")||it.path.contains("BattlePrepare"))}.singleOrNull()
        val formation=models(f,"MainUI.FormationUIPanel").singleOrNull()?.takeIf{it.optBoolean("battle")}
        val start=if(formation?.has("start")==true)control(f,formation,"start") else fallbackStart
        if(start!=null||formation!=null) {
            val cost=s.optInt("selectedCost",-1)
            if(cost<=0||s.optInt("modulesUsed").toLong()+cost>budget.maxModules)return pause(s,"无法确认模块消耗或已达到本次上限")
            if(formation==null || !formation.has("stage"))return waitOrPause(s,now,"正在读取采光编队与消耗")
            if(!dailyCostMatches(formation,f,s.optInt("selectedStage",0),cost,exp,s.optInt("selectedBatch",1),s,now))
                return pause(s,"当前采光关卡或消耗与计划不符，未开始战斗")
            if(s.optInt("selectedPid")!=f.pid||(f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0)>s.optLong("selectedAt"))
                return pause(s,"采光设置已改变，请返回关卡选择后继续")
            if(!CruiseFormation.ready(s,f,formation))return CruiseFormation.select(s,f,formation,now)
            if(s.optJSONObject("planTransaction")!=null)return waitOrPause(s,now,"等待进入采光战斗")
            if(start==null)return waitOrPause(s,now,"等待编队确认")
            val request=action(s,f,start,"开始${step.job.title}",now,"plan_daily_entry")?:return null
            CruiseBattleRejoin.rememberRoster(s,f)
            s.put("planTransaction",JSONObject().put("kind","daily_entry").put("cost",cost).put("at",now))
            return request
        }
        val number=step.options.optInt("stageNumber",1)
        val stage=if(exp) {
            val selected=CruiseDaily.selected(f,true,number)
            if(selected==null&&CruiseDaily.stages(f,true).isNotEmpty())return CruiseDaily.reveal(s,f,number,now)
            selected
        } else {
            val pick=CruiseThreadPicker.locate(s,f,number,false,now)
            if(pick!=null&&pick.stage==null)return pick.action
            pick?.stage
        }
        if(stage!=null) {
            if(!stage.optBoolean("unlocked"))return pause(s,"所选采光关卡尚未解锁")
            if(control(f,stage,"enter")==null && exp)return CruiseDaily.reveal(s,f,step.options.optInt("stageNumber",1),now)
            val batch=CruiseDaily.batch(step.count-s.optInt("completedInStep"),step.options.optBoolean("continuous"),CruiseDaily.counter(f,stage),stage,step.options.optInt("batchCount"))
                ?:return waitOrPause(s,now,"等待游戏连续运行上限")
            val counter=CruiseDaily.counter(f,stage)
            if(stage.optInt("count",-1)!=batch || counter!=null &&
                (counter.optBoolean("openState") || counter.optInt("count",-1)!=batch))
                return CruiseDaily.setCount(s,f,stage,batch,now)
            val cost=CruiseDaily.totalCost(stage,batch)
                ?:return pause(s,"所选采光消耗尚未核对，未开始战斗")
            if(cost<=0||s.optInt("modulesUsed").toLong()+cost>budget.maxModules)return pause(s,"本次模块上限不足，未开始采光")
            val button=control(f,stage,"enter")?:return waitOrPause(s,now,"等待所选关卡就绪")
            CruiseDaily.rememberEntry(s,f,stage,cost,batch,now)
            return action(s,f,button,"选择${step.job.title} · 第 ${step.options.optInt("stageNumber",1)} 关",now)
        }
        if(!exp)models(f,"MainUI.ThreadDungeonItem").mapNotNull{control(f,it,"enter")}.singleOrNull()?.let {
            return action(s,f,it,"选择纺锤关卡",now)
        }
        val tab=f.controls.filter {it.path.contains("RewardDungeonUIPanel") &&
            it.path.endsWith(if(exp)"/[Button]Exp" else "/[Button]Thread")}.singleOrNull()
        if(tab!=null)return action(s,f,tab,"打开${step.job.title}",now)
        return goDrive(s,f,if(exp)"exp" else "thread",now)
    }
    private fun rewards(s:JSONObject,f:CruiseFrame,step:AutomationStep,now:Long):CruiseBattle.Action? =
        CruiseRewards.next(s,f,step,now)

    internal fun dailyCostMatches(formation:JSONObject?,f:CruiseFrame,stage:Int,cost:Int,exp:Boolean,batch:Int=1,s:JSONObject?=null,now:Long=f.elapsed):Boolean {
        if(formation==null||cost<=0||batch<=0||formation.optInt("stage",-1)!=stage)return false
        // Some daily stages store raw enkephalin in StageStaticData. The daily entry's
        // own RequiredItem is authoritative; never assume an energy/module conversion.
        if(formation.optBoolean("usesModules")&&formation.optInt("cost",-1).toLong()*batch==cost.toLong())return true
        if(formation.optString("dailyKind")!=(if(exp)"exp" else "thread"))return false
        val entries=models(f,if(exp)"MainUI.ExpDungeonItem" else "MainUI.ThreadDungeonSelectStageButton")
            .filter{it.optInt("stage",-1)==stage}
        if(entries.isNotEmpty())return entries.singleOrNull()?.let {
            it.optBoolean("unlocked")&&!it.optBoolean("skip")&&CruiseDaily.totalCost(it,batch)==cost
        }==true
        return CruiseDaily.entryStillMatches(s,f,stage,cost,exp,batch,now)
    }

    internal fun latestDailyStage(frame:CruiseFrame,exp:Boolean):JSONObject? =
        models(frame,if(exp)"MainUI.ExpDungeonItem" else "MainUI.ThreadDungeonSelectStageButton")
            .filter{it.optBoolean("unlocked")&&!it.optBoolean("skip")&&it.optInt("stage")>0}
            .maxByOrNull{it.optInt("stage")}

    private fun navigationBlocked(s:JSONObject,f:CruiseFrame,now:Long):Boolean {
        if(!CruiseEntranceSafety.protectedSurface(f))return false
        waitOrPause(s,now,"当前界面需原任务处理，进度已保留")
        return true
    }
    internal fun goHome(s:JSONObject,f:CruiseFrame,now:Long):CruiseBattle.Action? {
        if(CruiseRewards.needsLobby(currentStep(s)?.job) && !s.optBoolean("claimSent"))
            CruiseEntranceSafety.dailyExitForMirror(s,f,now)?.let {
                return action(s,f,it,"退出采光选关，返回首页",now)
            }
        if(navigationBlocked(s,f,now))return null
        if(CruiseEntranceSafety.knownInspection(f))
            return action(s,f,CruiseEntranceSafety.verifiedClose(f),"关闭查看页面",now)
        val typed=CruiseEntranceTargets.hasTypedTabs(f)
        val home=if(typed)CruiseEntranceTargets.bottomTab(f,"Lobby") ?: CruiseEntranceTargets.stageMapBack(f)
                 else f.controls.singleOrNull{it.path.endsWith("/[Script]LowerMenuButtonSlot")}
        return if(home!=null)action(s,f,home,"返回首页",now) else waitOrPause(s,now,"等待首页入口")
    }
    internal fun goDrive(s:JSONObject,f:CruiseFrame,target:String,now:Long):CruiseBattle.Action? {
        if(target=="mirror")CruiseEntranceSafety.dailyExitForMirror(s,f,now)?.let {
            return action(s,f,it,"从采光返回驶入",now)
        }
        if(navigationBlocked(s,f,now))return null
        if(CruiseEntranceSafety.knownInspection(f))
            return action(s,f,CruiseEntranceSafety.verifiedClose(f),"关闭查看页面",now)
        val mirror=target=="mirror"
        val typed=CruiseEntranceTargets.hasTypedTabs(f)
        val entry=if(typed)CruiseEntranceTargets.stageEntry(f,mirror) else f.controls.singleOrNull{
            it.path.contains(if(mirror)"EnterMirrorDungeon" else "EnterRewardDungeon")
        }
        if(entry!=null){
            CruiseLocation.reached(s)
            return action(s,f,entry,"打开${if(mirror)"镜像迷宫" else "采光"}",now)
        }
        if(typed) {
            val back=CruiseEntranceTargets.stageMapBack(f)
            if(back!=null)return action(s,f,back,"返回驶入章节列表",now)
            if(CruiseEntranceTargets.selected(f,"Stage")){
                val home=CruiseLocation.resetTab(s,f,target,now)
                if(home!=null)return action(s,f,home,"重新打开驶入目录",now)
                return waitOrPause(s,now,"等待驶入任务入口")
            }
            CruiseLocation.clearRead(s)
            val stage=CruiseEntranceTargets.bottomTab(f,"Stage")
            if(stage!=null)return action(s,f,stage,"打开驶入",now)
        } else {
            val drive=f.controls.singleOrNull{it.path.contains("LowerMenuButtonSlot (2)")}
            if(drive!=null)return action(s,f,drive,"打开${if(mirror)"镜像迷宫" else "采光"}",now)
        }
        return goHome(s,f,now)
    }
    internal fun waitOrPause(s:JSONObject,now:Long,label:String):CruiseBattle.Action? {
        s.put("label",label)
        val previous=s.optJSONObject("planWait")
        if(previous?.optString("label")!=label || now<previous.optLong("since")) {
            s.put("planWait",JSONObject().put("label",label).put("since",now))
        } else if(now-previous.optLong("since")>CruiseWaitClock.RESPONSE_LIMIT)pause(s,label+"，已暂停")
        return null
    }
    internal fun finishStep(s:JSONObject,step:AutomationStep)=complete(s,step)
    internal fun finishIterations(s:JSONObject,step:AutomationStep,count:Int)=complete(s,step,count)
    internal fun stopRepeating(s:JSONObject,reason:String,endTask:Boolean=false):CruiseBattle.Action? {
        CruiseHistory.result(s,s.optInt("planStep"),s.optInt("completedInStep"),false,reason)
        if(endTask)s.put("planStoppedAt",s.optInt("planStep"))
        s.put("planStep",s.optInt("planStep")+1).put("completedInStep",0).put("stopReason",reason).put("label",reason)
        if(endTask)s.put("status","ended")
        listOf("planNavigation","planWait","mirrorRewardTx","mirrorEarlyExit").forEach(s::remove)
        return null
    }
    internal fun send(s:JSONObject,f:CruiseFrame,c:CruiseControl?,label:String,now:Long,purpose:String="plan_navigate")=action(s,f,c,label,now,purpose)
    internal fun stop(s:JSONObject,label:String)=pause(s,label)
    internal fun data(f:CruiseFrame,type:String)=models(f,type)
    internal fun button(f:CruiseFrame,m:JSONObject?,key:String)=control(f,m,key)
    internal fun plainNumber(text:String):Int? {
        val plain=text.replace(Regex("<[^>]+>"),"").replace(",","").trim()
        return if(plain.matches(Regex("[0-9]{1,7}")))plain.toIntOrNull() else null
    }
}
