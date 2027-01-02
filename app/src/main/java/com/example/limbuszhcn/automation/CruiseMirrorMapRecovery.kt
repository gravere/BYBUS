package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusMirrorDirectoryEvidence
import org.json.JSONObject
import java.util.UUID

/** Scope the official saved-run map readback to this run and its fresh two-stage receipt.
 * A map is not evidence of a victory, preserved battle controller, or completed turn. */
internal object CruiseMirrorMapRecovery {
    private const val REQUEST = "mirrorDirectoryMapReadback"
    internal const val SCOPE = "sameMirrorMapScope"
    private const val ENTRANCE = "MainUI.MirrorDungeonEntranceScrollUIPanel"
    private const val MAP = "Dungeon.Mirror.MirrorDungeonUIManager"
    private const val SAVE = "Cruise.MirrorSave"
    private const val NODE = "Dungeon.Mirror.Map.UI.MirrorDungeonNodeUI"
    private const val DIRECTORY = "[Canvas]RatioMainUI/[Rect]PanelRoot/[UIPanel]MirrorDungeonEntranceScrollUIPanel(Clone)/"
    internal const val REVIEW = DIRECTORY + "button_enter"
    internal const val CONFIRM =
        DIRECTORY + "[Rect]CheckPopup/PanelGroup/PopupBase/Container/[Script]ReEntryPanel/[Button]ConfirmReEnter"
    private val moneyJournals = setOf("planTransaction","existingMirrorTx","mirrorRewardTx","mirrorEarlyExit",
        "supplyTransaction","dailySkipTx","observationTx","startBuffConfirm","themeRefreshTx",
        CruisePackObservation.KEY,"failedMirror","mirrorRewardReviewRestart")
    private val opening = setOf(CruiseObservation.PANEL,"MirrorDungeonStartBuffCardUIPanel",
        "MainUI.SelectEgoGiftCategorySetUIPanel")

    private fun number(o:JSONObject,k:String):Long? = when(val n=o.opt(k)) {
        is Int -> n.toLong()
        is Long -> n
        else -> null
    }
    private fun zeroOrMissing(o:JSONObject?,key:String):Boolean =
        o==null||!o.has(key)||number(o,key)==0L
    private fun counter(s:JSONObject,key:String):Long? =
        if(s.has(key))number(s,key)?.takeIf{it>=0} else 0L
    private fun safePlan(s:JSONObject):Boolean {
        val p=s.optJSONObject("plan")?:return false
        val steps=p.optJSONArray("steps")?:return false
        val step=steps.optJSONObject(0)?:return false
        val options=step.optJSONObject("options")?:return false
        val strategy=options.optJSONObject("strategy")?:return false
        val supply=options.optJSONObject("supply")?:return false
        val picks=strategy.optJSONObject("picks")
        if(strategy.has("picks")&&picks==null)return false
        return steps.length()==1 && s.optInt("planStep",0)==0 && s.optInt("completedInStep",0)==0 &&
            p.opt("repeat")==false && p.opt("maxLunacyRefills")==0 &&
            step.opt("job")=="Mirror" && step.opt("count")==1 &&
            options.opt("saveRewards")==true && options.opt("repeatUntilNoReward")==false &&
            options.opt("existingMirror")=="Continue" &&
            options.opt("useRemainingStock")==false && supply.opt("boxes")==false && supply.opt("lunacy")==false &&
            strategy.opt("themeRefreshLimit")==0 && strategy.opt("convertRemainingPoints")==false &&
            (!strategy.has("spendStartStarlight")||strategy.opt("spendStartStarlight")==false) &&
            zeroOrMissing(strategy,"fusionStars") && zeroOrMissing(picks,"packBudget") && zeroOrMissing(picks,"restartLimit") &&
            !s.optBoolean("smartOnly") && !CruiseSupply.pending(s) && moneyJournals.none(s::has)
    }
    private fun sameBudget(s:JSONObject,o:JSONObject):Boolean =
        number(s,"modulesUsed")?.let{it>=0 && it==number(o,"modulesUsed")}==true &&
            number(s,"observationSpent")?.let{it>=0 && it==number(o,"observationSpent")}==true &&
            counter(s,"packSpent")?.let{it==counter(o,"packSpent")}==true

    fun parkedBrowseAllowed(s:JSONObject,o:JSONObject):Boolean =
        safePlan(s) && sameBudget(s,o) && !o.has("rewardSurfaceGuard") &&
            listOf("pending","unconfirmedInput","battleRejoin","battleNetworkInterrupted",
                CruiseBattleReceipt.KEY,"expectedBattleEntry","shopTransaction","teamDuplicate",
                CruiseTeamChanges.TASK,CruiseTeamRestoration.KEY).none(s::has) &&
            number(s,"modulesUsed")==0L && counter(s,"lunacyUsed")==0L && counter(s,"refillsUsed")==0L

    private fun bank(f:CruiseFrame):Long? = f.models("Cruise.UserResources").singleOrNull()
        ?.let{number(it,"modules")}?.takeIf{it>=0}

    private fun manual(f:CruiseFrame):Long? =
        if(!f.raw.has("lastUserInput"))0L else f.raw.optJSONObject("lastUserInput")
            ?.let{number(it,"at")}?.takeIf{it in 0..f.raw.optLong("capturedElapsed",f.elapsed)}

    private fun sameManual(o:JSONObject,f:CruiseFrame):Boolean =
        manual(f)?.let{it<=(number(o,"manualAt")?:number(o,"capturedElapsed")?:-1L)}==true

    /** The guest also needs the original cut-off, not the time a later tap was enqueued. */
    fun manualCutoff(s:JSONObject,f:CruiseFrame):Long? {
        val o=s.optJSONObject(SCOPE)?:return null
        val known=number(o,"manualAt")?:number(o,"capturedElapsed")?:return null
        return (known+1).takeIf{known in 0L until f.elapsed && sameManual(o,f) &&
            o.optString("task")==s.optString("id") && o.optInt("pid")==f.pid}
    }

    /** A tap in an already rebound run is not permission to rebind it again.
     * Narrow the new touch fence to the same observed session, balance and run. */
    fun recheckTouch(s:JSONObject,f:CruiseFrame,at:Long) {
        val scope=s.optJSONObject(SCOPE)?:return
        val old=s.optJSONObject("checkpoint")?:return
        val save=f.models(SAVE).singleOrNull()?:return
        val run=CruiseNavigation.mirrorRun(save)?:return
        if (s.optString("status")!="running" || scope.optString("task")!=s.optString("id") ||
            scope.optInt("pid")!=f.pid || old.optInt("pid")!=f.pid || old.optString("mirrorRun")!=run ||
            manual(f)!=at || at<=scope.optLong("manualAt") || !safePlan(s) || !sameBudget(s,scope) ||
            save.optInt("dungeon")!=scope.optInt("dungeon") || lowerThanCapture(scope,f) ||
            bank(f)!=number(scope,"moduleBank") || moneyJournals.any(s::has) ||
            s.has("pending") || s.has("unconfirmedInput") || s.has("battleRejoin") ||
            scope.has("rewardSurfaceGuard") || f.models(ENTRANCE).isNotEmpty()) return
        val session=scope.optString("consentedSession")
        if(session.isNotBlank() && f.raw.optJSONObject("inventory")?.optString("session")!=session)return
        if(CruiseEntranceSafety.activeBattle(f)) {
            if(!CruisePlanRunner.ownsNavigationBattle(s,f))return
        } else {
            val map=f.models(MAP).singleOrNull()?:return
            if(CruiseNavigation.mirrorRun(map)!=run || map.optInt("dungeon")!=scope.optInt("dungeon") ||
                CruiseEntranceSafety.protectedSurface(f) || reachableNode(f)==null)return
        }
        scope.put("manualAt",at).put("capturedElapsed",f.raw.optLong("capturedElapsed",f.elapsed))
    }

    /** Identity of an inactive, still-saved map. This does not publish a replacement gameplay scope. */
    fun coldTitleScopeKey(s:JSONObject,f:CruiseFrame):String? {
        val o=s.optJSONObject(SCOPE)?:return null
        val checkpoint=s.optJSONObject("checkpoint")?:return null
        val id=s.optString("id")
        val profile=s.optString("profileId")
        val run=o.optString("run")
        val old=o.optInt("pid")
        val dungeon=o.optInt("dungeon")
        if(s.optString("status")!="recovering"||id.isBlank()||o.optString("task")!=id||
            profile.isBlank()||s.optJSONObject("plan")?.optString("profileId")!=profile||
            old<=0||old==f.pid||f.pid<=0||checkpoint.optInt("pid")!=old||
            checkpoint.opt("battleActive")!=false||number(checkpoint,"battle")!=0L||
            dungeon<=0||checkpoint.optInt("mirrorDungeon")!=dungeon||
            checkpoint.optString("mirrorRun")!=run||!run.matches(Regex("[0-9]{1,2}:-?[0-9]{1,2}:[1-9][0-9]*:(?:true|false):(?:true|false)"))||
            o.optInt("floor",-1)!=run.substringBefore(':').toIntOrNull()||
            number(o,"capturedElapsed")?.let{it in 1 until f.raw.optLong("capturedElapsed")}!=true||
            number(o,"epoch")?.let{it in 1..o.optLong("capturedElapsed")}!=true||
            number(o,"manualAt")?.let{it in 0..o.optLong("capturedElapsed")}!=true||
            number(o,"display")?.let{it>=0}!=true||o.optInt("moduleBank",-1)<0||
            number(s,"modulesUsed")!=0L||counter(s,"lunacyUsed")!=0L||counter(s,"refillsUsed")!=0L||
            !safePlan(s)||!sameBudget(s,o)||
            o.has("rewardSurfaceGuard")||s.has("pending")||s.has("battleRejoin")||s.has("unconfirmedInput")||
            s.has("expectedBattleEntry")||s.has("shopTransaction")||s.has(CruiseTeamRestoration.KEY))return null
        if(bank(f)?.let{it!=number(o,"moduleBank")}==true||lowerThanCapture(o,f))return null
        return listOf(id,profile,old,run,dungeon,o.optLong("epoch"),o.optLong("capturedElapsed"),
            o.optLong("manualAt"),o.optLong("observationSpent"),o.optInt("moduleBank")).joinToString("|")
    }

    fun dispatchCutoff(s:JSONObject,f:CruiseFrame,c:CruiseControl,purpose:String,now:Long):Long? =
        manualCutoff(s,f)?:CruiseColdSavedTitle.dispatchCutoff(s,f,c,purpose,now)

    fun dispatchHold(s:JSONObject,f:CruiseFrame):String =
        if(CruiseColdSavedTitle.needed(s,f))"游戏已重启，未确认原探索，未使用资源"
        else "检测到新的手动操作，已保留原探索"


    // The account value and the active exploration's adjusted balance are distinct.
    // Only compare each source with itself; missing or stale samples are not debits.
    private fun accountStars(f:CruiseFrame):Long? = f.raw.optJSONObject("inventory")
        ?.takeIf{it.opt("ready")==true && CruiseStarlight.fresh(f)}
        ?.let{number(it,"starlight")}?.takeIf{it>=0}
    private fun runStars(f:CruiseFrame,dungeon:Int):Long? = f.models(SAVE).singleOrNull()
        ?.takeIf{it.opt("running")==true && it.opt("dungeon")==dungeon}
        ?.let{number(it,"totalStarlight")}?.takeIf{it>=0}

    private fun lowerThanCapture(o:JSONObject,f:CruiseFrame):Boolean {
        fun debit(key:String,now:Long?):Boolean=now!=null&&number(o,key)?.let{now<it}==true
        return debit("accountStarlight",accountStars(f))||debit("runStarlight",runStars(f,o.optInt("dungeon")))
    }

    private fun rememberBalances(o:JSONObject,f:CruiseFrame) {
        if(!o.has("accountStarlight"))accountStars(f)?.let{o.put("accountStarlight",it)}
        if(!o.has("runStarlight"))runStars(f,o.optInt("dungeon"))?.let{o.put("runStarlight",it)}
    }

    private fun witness(s:JSONObject,anchor:JSONObject,f:CruiseFrame,c:CruiseControl,j:JSONObject):JSONObject {
        val o=JSONObject().put("task",s.optString("id")).put("run",anchor.optString("mirrorRun"))
            .put("dungeon",anchor.optInt("mirrorDungeon")).put("pid",f.pid)
            .put("epoch",s.optLong("inputEpochStartedAt")).put("display",f.raw.optLong("displayEpoch",-1))
            .put("generation",f.generation).put("control",c.id).put("path",c.path)
            .put("capturedElapsed",f.raw.optLong("capturedElapsed",f.elapsed))
            .put("routeGeneration",j.optLong("openGeneration"))
        number(s,"modulesUsed")?.let{o.put("modulesUsed",it)}
        number(s,"observationSpent")?.let{o.put("observationSpent",it)}
        bank(f)?.let{o.put("moduleBank",it)}
        o.put("manualAt",manual(f)?:-1L)
        counter(s,"packSpent")?.let{o.put("packSpent",it)}
        rememberBalances(o,f)
        return o
    }

    private fun receipt(s:JSONObject,o:JSONObject,f:CruiseFrame):Long? {
        val r=s.optJSONObject("lastInput")?:return null
        val at=number(r,"at")?:return null
        val captured=f.raw.optLong("capturedElapsed",f.elapsed)
        return at.takeIf{
            o.optString("task").isNotEmpty() && o.optString("task")==s.optString("id") &&
            number(o,"epoch")==number(s,"inputEpochStartedAt") && number(o,"epoch")==number(r,"epoch") &&
            o.optInt("pid")>0 && o.optInt("pid")==f.pid && number(o,"pid")==number(r,"pid") &&
            number(o,"display")==number(f.raw,"displayEpoch") && o.optLong("display",-1)>=0 &&
            o.optLong("generation")>o.optLong("routeGeneration") && f.generation>o.optLong("generation") &&
            r.opt("purpose")==LimbusMirrorDirectoryEvidence.PURPOSE && r.opt("attempted")==true &&
            r.opt("delivered")==true && number(o,"generation")==number(r,"generation") &&
            o.optInt("control")!=0 && number(o,"control")==number(r,"control") && o.optString("path")==r.optString("path") &&
            at>=o.optLong("capturedElapsed") && at>=s.optLong("resumeStartedAt") && captured>at && captured-at<=30_000L &&
            sameBudget(s,o) && bank(f)?.let{it==number(o,"moduleBank")}==true &&
            sameManual(o,f) && !lowerThanCapture(o,f)
        }
    }
    private fun boundBrowse(s:JSONObject,anchor:JSONObject,f:CruiseFrame):JSONObject? {
        val j=anchor.optJSONObject("directoryRefresh")?:return null
        return j.takeIf {
            safePlan(s) && !s.has("unconfirmedInput") && !s.has("expectedBattleEntry") &&
            !anchor.has("uncertain") && !anchor.has("startCheck") &&
            anchor.optInt("mirrorDungeon")>0 && anchor.optInt("pid")>0 && anchor.optInt("pid")!=f.pid &&
            j.optString("task")==s.optString("id") && j.optString("run")==anchor.optString("mirrorRun") &&
            j.optInt("pid")==f.pid && j.optLong("epoch")==s.optLong("inputEpochStartedAt") &&
            j.optLong("display",-1)==f.raw.optLong("displayEpoch",-2) && j.optInt("opened")!=0 &&
            j.optLong("openGeneration")>j.optLong("generation") && j.optLong("generation")>0
        }
    }
    /** Call only after the corresponding existing-directory model + path + hit check
     * selected the exact control and registered its once-only visit. */
    fun note(s:JSONObject,anchor:JSONObject,f:CruiseFrame,c:CruiseControl) {
        val j=boundBrowse(s,anchor,f)?:return
        val visits=anchor.optJSONObject("visited")?:return
        if(visits.optLong("${f.pid}:${c.path}")!=f.generation)return
        if(c.path==REVIEW) {
            anchor.put(REQUEST,witness(s,anchor,f,c,j))
            return
        }
        if(c.path!=CONFIRM)return
        val review=anchor.optJSONObject(REQUEST)?.takeIf{it.optString("path")==REVIEW}?:return
        val at=receipt(s,review,f)?:return
        if(review.optLong("generation")!=visits.optLong("${f.pid}:$REVIEW")||
            review.optLong("routeGeneration")!=j.optLong("openGeneration")||
            review.optString("run")!=j.optString("run"))return
        val confirmed=witness(s,anchor,f,c,j).put("reviewGeneration",review.getLong("generation")).put("reviewAt",at)
        // Keep the earlier baseline for a source the confirmation UI did not emit.
        for(k in listOf("accountStarlight","runStarlight"))if(!confirmed.has(k))number(review,k)?.let{confirmed.put(k,it)}
        anchor.put(REQUEST,confirmed)
    }

    private val handOnly=setOf("select","start","battle_defense",SmartBattle.PURPOSE,
        "battle_ego_open","battle_ego_choice","battle_ego_hold","battle_ego_confirm",
        "battle_ego_restore","battle_ego_select","battle_ego_speed","battle_ego_slot","battle_ego_target")

    // A stale hand gesture cannot be retried on a map. Keep requiring evidence
    // for the exact previous task, host and controller. A monetary journal or
    // a navigation request has to be reconciled by its own owner.
    private fun retiredHand(s:JSONObject,anchor:JSONObject,f:CruiseFrame):String? {
        val input=s.optJSONObject("unconfirmedInput")?:return null
        val id=input.optString("id")
        val issued=number(input,"createdAt")?:return null
        val expiry=number(input,"expires")?:return null
        val captured=number(f.raw,"capturedElapsed")?:return null
        if(id.isBlank() || id.length>100 || s.optString("id").isBlank() || input.opt("task")!=s.opt("id") ||
            input.optString("purpose") !in handOnly || input.opt("pid")!=f.pid ||
            input.optInt("battleController")==0 || number(input,"battleController")!=number(anchor,"battle") ||
            input.has("battleRound") && input.optInt("battleRound",-1)!=anchor.optInt("battleRound",-2) ||
            issued<=0 || expiry<issued || captured<=expiry || issued>=s.optLong("resumeStartedAt") ||
            input.optLong("generation") !in 1 until f.generation || anchor.has("startCheck") ||
            anchor.has("uncertain") && anchor.optJSONObject("uncertain")?.optString("id")!=id)return null
        return id
    }

    /** Only the same live run may retire a stale battle gesture. The ordinary
     * reward reader owns selection, confirmation and accounting on the next frame. */
    fun postBattleChoice(s:JSONObject,anchor:JSONObject,f:CruiseFrame):String? {
        if(!s.has("unconfirmedInput") || s.has("pending") || s.has(CruiseBattleReceipt.KEY) ||
            !s.optBoolean("seenBattle") || anchor.opt("battleActive")!=true || anchor.optInt("battle")==0 ||
            anchor.optInt("pid")!=f.pid || anchor.optInt("step",-1)!=s.optInt("planStep") ||
            anchor.optInt("completed",-1)!=s.optInt("completedInStep") ||
            anchor.has("directoryRefresh") || anchor.has("visited") || anchor.has(REQUEST) ||
            s.has("expectedBattleEntry") || s.has("shopTransaction") || moneyJournals.any(s::has) ||
            f.raw.optBoolean("truncated") || f.raw.optBoolean("touchActive") || f.raw.optBoolean("displayTransition") ||
            f.raw.optJSONObject("battle")?.let { it.optInt("controllerId")!=0 || it.optBoolean("outroPlaying") ||
                it.optBoolean("outroTouch") }==true || f.models("MainUI.BattleResultUIPanel").isNotEmpty() ||
            f.models(ENTRANCE).isNotEmpty() || f.models("MainUI.FormationUIPanel").isNotEmpty() ||
            opening.any{f.models(it).isNotEmpty()} || CruiseMirrorSummary.present(f) ||
            CruiseMirrorRewards.present(s,f) || CruiseLogin.present(f) || CruiseShop.present(f) ||
            CruiseMirrorScenes.eventPresent(f) || CruiseMirrorScenes.giftNoticePresent(f))return null
        val save=f.models(SAVE).singleOrNull()?:return null
        val run=CruiseNavigation.mirrorRun(save)?:return null
        val dungeon=anchor.optInt("mirrorDungeon")
        // A boss can advance only clearedFloor before the in-run card panel closes.
        // The floor, pack, dungeon, difficulty, task and original battle must all agree.
        val floor=save.optInt("floor",-1)
        val beforeClear=if(floor>=0 && save.optInt("clearedFloor",-2)==floor)
            listOf(floor,floor-1,save.getInt("theme"),save.getBoolean("hard"),save.getBoolean("infinity")).joinToString(":")
            else null
        if(dungeon<=0 || save.opt("dungeon")!=dungeon || save.opt("running")!=true ||
            save.opt("ended")!=false || save.opt("cleared")!=false ||
            anchor.optString("mirrorRun")!=run && anchor.optString("mirrorRun")!=beforeClear)return null
        val maps=f.models(MAP)
        if(maps.size>1 || maps.any{it.opt("dungeon")!=dungeon||CruiseNavigation.mirrorRun(it)!=run})return null
        val id=retiredHand(s,anchor,f)?:return null
        val choice=CruiseMirrorScenes.rewardChoiceKey(f)?:return null
        return "post-choice:$run:$dungeon:$id:$choice"
    }

    /** A direct return must match both the save and the visible map.
     * This does not grant any authority to rebind a cold-started game. */
    fun liveReturn(s:JSONObject,anchor:JSONObject,f:CruiseFrame,map:JSONObject):String? {
        val dungeon=anchor.optInt("mirrorDungeon")
        val run=anchor.optString("mirrorRun")
        val save=f.models(SAVE).singleOrNull()?:return null
        val retired=if(s.has("unconfirmedInput"))retiredHand(s,anchor,f)?:return null else null
        if (dungeon<=0 || run.isBlank() || anchor.optInt("pid")!=f.pid || anchor.optInt("battle")==0 ||
            anchor.opt("battleActive")!=true || !s.optBoolean("seenBattle") ||
            anchor.has("directoryRefresh") || anchor.has("visited") || anchor.has(REQUEST) ||
            s.has("pending") || s.has("shopTransaction") ||
            s.has(CruiseBattleReceipt.KEY) || save.opt("running")!=true ||
            save.opt("ended")!=false || save.opt("cleared")!=false ||
            s.has("expectedBattleEntry") || moneyJournals.any(s::has) ||
            !CruiseEntranceTargets.hasTypedTabs(f) || CruiseEntranceSafety.protectedSurface(f) ||
            f.models(ENTRANCE).isNotEmpty() || f.models("MainUI.FormationUIPanel").isNotEmpty() ||
            opening.any { f.models(it).isNotEmpty() } || f.raw.optJSONObject("battle")?.let {
                it.optBoolean("outroPlaying") || it.optBoolean("outroTouch") || it.optInt("controllerId")!=0
            } == true || map.optInt("instance")==0 || map.opt("dungeon")!=dungeon ||
            save.opt("dungeon")!=dungeon || CruiseNavigation.mirrorRun(save)!=run ||
            CruiseNavigation.mirrorRun(map)!=run) return null
        val owner=when {
            CruiseMirrorScenes.eventPresent(f) -> "event"
            f.models(PossibilityGifts.PANEL).size==1 -> "offer"
            CruiseShop.present(f) -> "shop"
            else -> "node:" + (reachableNode(f) ?: return null)
        }
        // For an unacknowledged gesture only a reachable, unblocked map node
        // proves the picker went away. Do not apply this to rewards or shops.
        if(retired!=null && (!owner.startsWith("node:") || CruiseMirrorScenes.rewardPresent(f) ||
            CruiseMirrorScenes.floorRewardPresent(f) || f.models("MainUI.BattleResultUIPanel").isNotEmpty()))return null
        return "live-map:$run:$dungeon:" + map.getInt("instance") + ":" + owner + ":" + (retired?:"")
    }

    private fun reachableNode(f:CruiseFrame):Int? = f.models(NODE).firstNotNullOfOrNull {
        if (it.opt("shown")!=true || it.opt("next")!=true || it.opt("interactable")!=true) null
        else CruisePlanRunner.button(f,it,"enter")?.takeIf { c ->
            c.path.startsWith("Map Canvas/MirrorDungeonFloorUI_ScrollRect/") &&
                c.path.contains("/MirrorDungeonNodeUI") && CruiseNavigation.rejoinControl(f,c)
        }?.id
    }

    /** The outer recovery loop makes this identity stable over two fresh captures.
     * It does not emit any touch upon adopting the checkpoint. */
    fun key(s:JSONObject,anchor:JSONObject,f:CruiseFrame,map:JSONObject):String? {
        val j=boundBrowse(s,anchor,f)?:return null
        val o=anchor.optJSONObject(REQUEST)?.takeIf{it.optString("path")==CONFIRM}?:return null
        val at=receipt(s,o,f)?:return null
        val visits=anchor.optJSONObject("visited")?:return null
        val dungeon=anchor.optInt("mirrorDungeon")
        val run=anchor.optString("mirrorRun")
        val saves=f.models(SAVE)
        val save=saves.singleOrNull()?:return null
        if(o.optLong("routeGeneration")!=j.optLong("openGeneration")||
            o.optLong("reviewGeneration")!=visits.optLong("${f.pid}:$REVIEW")||
            o.optLong("generation")!=visits.optLong("${f.pid}:$CONFIRM")||
            o.optLong("reviewAt")<=0 || o.optLong("reviewAt")>=at || o.optString("run")!=run ||
            o.optInt("dungeon")!=dungeon || !CruiseEntranceTargets.hasTypedTabs(f) ||
            CruiseEntranceSafety.protectedSurface(f) || CruiseMirrorScenes.eventPresent(f) ||
            opening.any{f.models(it).isNotEmpty()} || f.models(PossibilityGifts.PANEL).isNotEmpty() || f.models(ENTRANCE).isNotEmpty() ||
            f.models("MainUI.FormationUIPanel").isNotEmpty() || CruiseShop.present(f) ||
            f.raw.optJSONObject("battle")?.let{it.optBoolean("outroPlaying")||it.optBoolean("outroTouch")}==true ||
            map.optInt("instance")==0 || map.opt("dungeon")!=dungeon || save.opt("dungeon")!=dungeon ||
            CruiseNavigation.mirrorRun(map)!=run || CruiseNavigation.mirrorRun(save)!=run)return null
        if(reachableNode(f)==null)return null
        return "saved-map:$run:$dungeon:${map.optInt("instance")}:${o.optLong("generation")}:$at"
    }

    fun adopt(s:JSONObject,anchor:JSONObject,f:CruiseFrame) {
        val o=anchor.getJSONObject(REQUEST)
        val scope=JSONObject(o.toString()).put("floor",anchor.optString("mirrorRun").substringBefore(':').toInt())
        rememberBalances(scope,f)
        installScope(s,scope,f)
    }

    /** The user selected this particular present save after the old version
     * could not identify it. Preserve its predecessor as historical evidence,
     * and carry its spent-budget fences as limits, not a new result. */
    fun adoptConsentedMap(s:JSONObject,m:JSONObject,f:CruiseFrame,capture:Long,runStars:Long):Boolean {
        val old=s.optJSONObject(SCOPE)?:return false
        val original=s.optJSONObject("checkpoint")?:return false
        val receiptAt=m.optLong("confirmAt")
        val scopeAt=m.optLong("epoch")
        val review=m.optString("reviewRequest")
        val confirm=m.optString("confirmRequest")
        if(s.optString("status")!="recovering"||s.optJSONObject(CruiseInactiveMirrorMigration.KEY)!==m||
            s.has(CruiseInactiveMirrorMigration.PRIOR)||!parkedBrowseAllowed(s,old)||
            m.optString("phase")!="readMap"||m.optString("approval")!="user_confirmed_existing"||
            review.isBlank()||confirm.isBlank()||review==confirm||m.optLong("reviewAt") !in (scopeAt+1) until receiptAt||
            scopeAt!=s.optLong("inputEpochStartedAt")||receiptAt>=capture||f.pid!=m.optInt("pid")||
            f.raw.optJSONObject("inventory")?.optString("session")!=m.optString("session")||
            runStars<0||f.raw.optJSONObject("battle")?.opt("active")!=false)return false
        val newScope=JSONObject(old.toString())
        for(k in listOf("control","path","routeGeneration","reviewGeneration","reviewAt"))newScope.remove(k)
        val run=m.getString("run")
        newScope.put("pid",f.pid).put("epoch",scopeAt).put("display",m.getLong("display"))
            .put("generation",f.generation).put("capturedElapsed",capture).put("manualAt",m.getLong("manual"))
            .put("run",run).put("floor",run.substringBefore(':').toInt())
            .put("moduleBank",m.getLong("modules")).put("accountStarlight",m.getLong("stars"))
            .put("runStarlight",runStars).put("consentedSession",m.getString("session"))
            .put(CruiseConsentedMirrorTrial.KEY,CruiseConsentedMirrorTrial.prepare(m,capture))
        val priorMetrics=JSONObject()
        for(k in segmentMetrics) {
            if(s.has(k))priorMetrics.put(k,s.remove(k))
        }
        s.put(CruiseInactiveMirrorMigration.PRIOR,JSONObject().put("checkpoint",JSONObject(original.toString()))
            .put("scope",JSONObject(old.toString())).put("metrics",priorMetrics)
            .put("review",review).put("confirm",confirm).put("confirmedAt",scopeAt)
            .put("resultCarried",false))
        s.put("turns",0).put("startedAt",System.currentTimeMillis()).put("runElapsedMs",0)
            .put("runTimerAt",capture).put("runTimingComplete",true).put("runTimed",false)
            .put("historySegment","legacy-check-"+UUID.randomUUID().toString())
        CruiseEarnings.observe(s,f.raw.optJSONObject("inventory"))
        s.put("executionSession",m.getString("session"))
        installScope(s,newScope,f)
        for(k in listOf("checkTeamChange","teamChangeWaitAt","verifiedGameSlot","appliedTeamCode","teamApplyWait",
            "entryRepair","formationRefresh","recoverySteps","resumeNavigation","takeoverRequested"))s.remove(k)
        return true
    }

    private val segmentMetrics=listOf(CruiseRoundTimes.KEY,CruiseRoundTimes.BASE,CruiseRoundTimes.MONOTONIC,"turns","startedAt","runElapsedMs","runTimerAt","runTimed","runTimingComplete",
            "stepResults","earningsStart","earningsNow","earningsReceipts","earningsInterrupted",
            "earningsSettleAt","earningsSettled","mirrorEarnings","mirrorRoundsDone","weeklyProjection","weeklyBonusesUsed")

    // A paid, pending, rejected, or already played entry can never take
    // this path. A dead guest's zero-cost admission is not an authority to
    // issue an action in its replacement. Only restore the directory search.
    private fun interruptedFreeEntry(s:JSONObject,t:JSONObject,pid:Int):Boolean {
        val entry=s.optJSONObject("expectedBattleEntry")?:return false
        val old=t.optInt("pid",-1)
        val issued=number(entry,"at")?:return false
        val delivered=number(t,"afterAt")?:return false
        return pid>0 && old>0 && pid!=old && entry.optInt("pid")==old &&
            entry.opt("delivered")==true && entry.optInt("freeStage")>0 &&
            entry.optInt("freeStage")==t.optInt("stage") && issued>0 && delivered-issued in 0..30_000 &&
            t.optLong("afterGen")>0 && number(entry,"generation")==number(t,"afterGen") &&
            listOf("nodeReceipt","stageReceipt","entryReceipt").all{t.optString(it).isNotBlank()} &&
            listOf("battleSample","battleIdentityAt","identityController","progress","round").none(t::has) &&
            !s.optBoolean("seenBattle") && !s.has("smartInput") && !s.has("egoIntent")
    }

    /** Restore only the old read-only checkpoint, never the previous approval.
     * A new visible directory offer is required before any new trial. */
    fun unstartedCheckpoint(stored:JSONObject,newPid:Int=0):JSONObject? {
        val scope=stored.optJSONObject(SCOPE)?:return null
        val t=scope.optJSONObject(CruiseConsentedMirrorTrial.KEY)?:return null
        val entered=interruptedFreeEntry(stored,t,newPid)
        val s=if(!entered)stored else JSONObject(stored.toString()).apply {
            remove("expectedBattleEntry")
            remove("planNavigation")
        }
        val saved=s.optJSONObject(CruiseInactiveMirrorMigration.PRIOR)?:return null
        val anchor=saved.optJSONObject("checkpoint")?:return null
        val old=saved.optJSONObject("scope")?:return null
        val metrics=saved.optJSONObject("metrics")?:return null
        val team=s.optJSONObject("teamSnapshot")?:return null
        if(s.optString("status")!="paused"||s.optInt("turns",-1)!=0||t.optString("phase")!="closed"||
            listOf("issued","start","controller","testPassed").any(t::has)||
            (!entered&&listOf("afterGen","nodeReceipt","stageReceipt","entryReceipt").any(t::has))||
            old.has(CruiseConsentedMirrorTrial.KEY)||saved.opt("resultCarried")!=false||
            !parkedBrowseAllowed(s,old)||!parkedBrowseAllowed(s,scope)||
            listOf("planTransaction","supplyTransaction","mirrorRewardTx","mirrorEarlyExit","observationTx",
                "themeRefreshTx","startBuffConfirm","dailySkipTx",CruisePackObservation.KEY).any(s::has)||
            s.optString("id").isBlank()||listOf(scope,old).any{it.optString("task")!=s.optString("id")||
                it.optString("run")!=t.optString("run")||it.optInt("dungeon",-1)!=t.optInt("dungeon",-2)}||
            t.optInt("slot",-1)!=team.optInt("_gameFormationId",-2)||
            !CruiseTeamBinding.sameCode(team.optString("team_code"),t.optString("slotCode"))||
            metrics.optInt("turns",-1)<0||anchor.opt("battleActive")!=false)return null
        return JSONObject(s.toString()).apply {
            put(SCOPE,JSONObject(old.toString()))
            put("checkpoint",JSONObject(anchor.toString()))
            remove(CruiseInactiveMirrorMigration.PRIOR)
            remove("historySegment")
            for(key in segmentMetrics) {
                remove(key)
                if(metrics.has(key))put(key,metrics.get(key))
            }
        }
    }

    private fun installScope(s:JSONObject,scope:JSONObject,f:CruiseFrame) {
        s.put(SCOPE,scope)
        SmartBattle.finished(s)
        // These are local to the retired game process / action or describe a
        // pending Start, not resources, paid observation or a game result.
        for(k in listOf("lastInput","blockedNavigation","seenBattle","selectedStage","selectedPid","selectedAt",
            "selected","battlePhase","phaseSince","battleInputRetry","battleRetry","battleRetries","roundUnreadSince",
            "battleResponse","battleCardOcclusion","floorReadAt","outroSent","descriptionBattle","descriptionCount",
            "defenseRunScope","defenseRound","defenseStarted","defenseWaiting","defenseWaitingAt","defenseInput",
            "defenseTargets","defenseAimedTargets","defenseTargetSince","defenseReadySince","defenseAim",
            "egoIntent","egoLedger","egoTimeout",CruiseBattleWait.KEY,CruiseBattleReceipt.KEY))s.remove(k)
        s.put("mirrorProgressStale",true).remove("mirrorProgressPid")
        s.put(PossibilityGifts.CLOSED,true).put("nextActionAt",f.elapsed)
    }

    /** Run this before even ordinary popup dispatch can interact with a transient
     * reward surface. A second call in the same capture cannot add proof. */
    fun blockRewardSurface(s:JSONObject,f:CruiseFrame,now:Long):Boolean {
        val scope=s.optJSONObject(SCOPE)?:return false
        return CruiseRecoveredRunRewards.block(s,scope,f,now,manualCutoff(s,f)!=null)
    }

    /** A later return to a directory or setup screen is not another run authorization.
     * In-run route actions are left to the existing planner; terminal reward pages are
     * left untouched and the original counters are not credited here. */
    fun pauseIfUnsafe(s:JSONObject,f:CruiseFrame):Boolean {
        val o=s.optJSONObject(SCOPE)?:return false
        fun hold(label:String):Boolean {CruisePlanRunner.stop(s,label);return true}
        if(!safePlan(s)||!sameBudget(s,o)||o.optString("task")!=s.optString("id")||f.pid!=o.optInt("pid"))
            return hold("原探索状态已变化，未使用资源或重开")
        val confirmed=o.optString("consentedSession")
        if(confirmed.isNotBlank()&&f.raw.optJSONObject("inventory")?.let{
                it.opt("ready")==true&&it.optString("session")!=confirmed
            }==true)return hold("当前游戏会话已变化，未继续探索")
        if(manualCutoff(s,f)==null)return hold("检测到新的手动操作，已保留原探索")
        if(blockRewardSurface(s,f,f.elapsed))return true
        if(CruiseDefeat.present(f))return hold("当前战斗未通过，保留原探索，未重试或重开")
        if(bank(f)?.let{it!=number(o,"moduleBank")}==true)
            return hold("模块余额已变化，保留原探索，未继续")
        if(lowerThanCapture(o,f))return hold("星芒余额下降，保留原探索，未继续")
        if(f.models(ENTRANCE).isNotEmpty()||opening.any{f.models(it).isNotEmpty()})
            return hold("已离开原探索路线，未重新开局")
        val visible=f.models(MAP)+f.models(SAVE)
        // When a panel does expose a type-safe identity, an unrelated or rewound
        // save is not permission to click through it. Read-only gaps are handled
        // by the ordinary owner planner; a glass/stage route must not recover a
        // new exploration behind this fence.
        if(visible.any{it.opt("running")==true&&(it.opt("dungeon")!=o.optInt("dungeon")||
                    it.optInt("floor",-1)<o.optInt("floor"))} ||
            f.models(MAP).size>1 || f.models(SAVE).size>1 ||
            (visible.none{it.opt("running")==true || it.opt("cleared")==true} &&
                (CruiseEntranceTargets.bottomTab(f,"Lobby")!=null || CruiseEntranceTargets.bottomTab(f,"Stage")!=null ||
                 CruiseEntranceTargets.stageEntry(f,true)!=null)))
            return hold("无法核对原探索，未重新开局")
        rememberBalances(o,f)
        return false
    }
}
