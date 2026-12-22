package com.example.limbuszhcn.automation

import org.json.JSONObject

/** One verified Retry can create a different Unity operation controller. The old
 * one must neither veto that first hand nor authorize an unrelated encounter. */
internal object CruiseMirrorLink {
    private const val KEY="retryOrigin"
    private const val RESULT="MainUI.BattleResultUIPanel"
    private const val PANEL="[Canvas]MirrorDungeonPanels/BattleResultPanel_renewal/"

    fun mark(s:JSONObject,f:CruiseFrame,tx:JSONObject) {
        val save=f.models("Cruise.MirrorSave").singleOrNull()?:return
        val run=CruiseNavigation.mirrorRun(save)?:return
        val battle=f.raw.optJSONObject("battle")?:return
        val controller=battle.optInt("controllerId")
        if(!s.optBoolean("seenBattle") || save.optInt("dungeon")<=0 || controller==0 ||
            battle.optString("stageType")!="MIRROR_DUNGEON" || battle.optInt("liveControllers")!=1 ||
            battle.optInt("round")<=0 || !CruisePlanRunner.ownsNavigationBattle(s,f))return
        tx.put(KEY,JSONObject().put("pid",f.pid).put("controller",controller)
            .put("generation",f.generation).put("step",s.optInt("planStep"))
            .put("completed",s.optInt("completedInStep")).put("run",run).put("dungeon",save.getInt("dungeon"))
            .put("lastInputAt",f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0L))
    }

    // MirrorDispatch has already verified operation id, control, generation and pid.
    fun receipt(tx:JSONObject,previous:String,result:JSONObject) {
        val origin=tx.optJSONObject(KEY)?:return
        val at=result.optLong("at")
        if(previous=="retry" && result.opt("delivered")==true && at>=tx.optLong("at") && at>0)
            origin.put("confirmedAt",at)
        else tx.remove(KEY)
    }

    fun ownsRetry(s:JSONObject,f:CruiseFrame):Boolean {
        val tx=s.optJSONObject("battleRetry")?:return false
        val old=tx.optJSONObject(KEY)?:return false
        val at=old.optLong("confirmedAt")
        if(!tx.optBoolean("sent") || tx.has("dispatch") || at<=0 || f.pid<=0 ||
            old.optInt("pid")!=f.pid || tx.optString("battle")!="${f.pid}:${old.optInt("controller")}")return false
        if(s.optString("status") !in setOf("running","recovering") || s.optInt("battleRetries")!=1 ||
            s.optInt("planStep")!=old.optInt("step",-1) || s.optInt("completedInStep")!=old.optInt("completed",-1) ||
            !CruisePlanRunner.mirrorStep(s) || s.has("failedMirror") || s.has("pending") ||
            s.has("unconfirmedInput") || s.has("planTransaction") || s.has("expectedBattleEntry") ||
            s.has("mirrorRewardTx") || s.has("shopTransaction") || s.has(CruiseBattleReceipt.KEY) ||
            s.has(CruiseTouch.KEY) || f.generation<=old.optLong("generation") ||
            f.elapsed-at !in 1..CruiseWaitClock.RESPONSE_LIMIT || f.raw.optLong("capturedElapsed",f.elapsed)<=at ||
            f.raw.optBoolean("touchActive") || f.raw.optBoolean("displayTransition") || f.raw.optBoolean("truncated") ||
            (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0L)!=old.optLong("lastInputAt") ||
            CruisePopups.present(f) || CruiseDefeat.present(f) || f.models(RESULT).isNotEmpty())return false
        val save=f.models("Cruise.MirrorSave").singleOrNull()?:return false
        if(save.optInt("dungeon")!=old.optInt("dungeon") || CruiseNavigation.mirrorRun(save)!=old.optString("run"))return false
        val b=f.raw.optJSONObject("battle")?:return false
        return b.opt("active")==true && b.optInt("controllerId")!=0 && b.optInt("liveControllers")==1 &&
            b.optString("stageType")=="MIRROR_DUNGEON" && b.opt("turnKnown")==true && b.optInt("round")==1 &&
            b.optInt("egoAnimation")==0 && !b.optBoolean("outroPlaying") && b.optJSONObject("ego")?.optBoolean("open")!=true &&
            (CruiseBattle.descriptionControl(f)!=null || f.controls.any { it.role=="battle_winrate" || it.role=="battle_damage" })
    }

    fun adoptRetry(s:JSONObject,f:CruiseFrame) {
        // Preserve the retry quota until the map or victory is actually visible.
        SmartBattle.finished(s)
        CruiseReopenedHand.forgetOldHand(s)
        for (key in listOf("battleRetry","outroSent","planWait","battleNetworkInterrupted","planNavigation",
            "egoIntent","egoLedger","defenseRunScope","descriptionSent","descriptionSignature","phaseSince",
            "roundUnreadSince","battleInputRetry","battleResponse","smartAbsent","lastInput"))s.remove(key)
        s.put("checkpoint",f.checkpoint()).put("seenBattle",true)
    }

    fun sameLocation(origin:JSONObject,save:JSONObject):Boolean {
        val run=origin.optString("run").split(':')
        return run.size==5 && origin.optInt("dungeon")>0 && origin.optInt("dungeon")==save.optInt("dungeon") &&
            save.optInt("floor",-1).toString()==run[0] && save.optInt("theme").toString()==run[2] &&
            save.opt("hard") is Boolean && save.optBoolean("hard").toString()==run[3] &&
            save.opt("infinity") is Boolean && save.optBoolean("infinity").toString()==run[4]
    }

    /** A completed floor can change the save before the old controller leaves.
     * Only acknowledge this exact victory button. Never route a turn or a payout. */
    fun victory(s:JSONObject,f:CruiseFrame,now:Long):CruiseBattle.Action? {
        val result=f.models(RESULT).singleOrNull()?:return null
        if(result.opt("victory")!=true || result.opt("defeat")!=false || result.optInt("stage")<=0 ||
            s.optString("status")!="running" || !s.optBoolean("outroSent") || s.has("pending") ||
            s.has("planTransaction") || s.has("mirrorRewardTx") || s.has("failedMirror") ||
            s.has("expectedBattleEntry") || s.has("shopTransaction") || s.has("unconfirmedInput") ||
            s.has(CruiseTouch.KEY) || f.raw.optBoolean("touchActive") || f.raw.optBoolean("truncated") ||
            f.raw.optBoolean("displayTransition") || CruisePopups.present(f) || CruiseDefeat.present(f) ||
            !CruisePlanRunner.mirrorStep(s))return null
        val save=f.models("Cruise.MirrorSave").singleOrNull()?:return null
        val cp=s.optJSONObject("checkpoint")?:return null
        val origin=cp.optJSONObject("defeatOrigin")?:return null
        val floor=save.optInt("floor",-1)
        if(floor !in 0..14 || save.optInt("clearedFloor",-1)!=floor || !sameLocation(origin,save) ||
            f.raw.optJSONObject("battle")?.optInt("liveControllers")!=1 ||
            f.controls.any { it.role=="battle_start" || it.role=="battle_winrate" || it.role=="battle_damage" })return null
        val button=CruisePlanRunner.button(f,result,"confirm")?.takeIf{it.path.startsWith(PANEL)}?:return null
        return CruisePlanRunner.send(s,f,button,"确认已完成战斗",now)
    }
}
