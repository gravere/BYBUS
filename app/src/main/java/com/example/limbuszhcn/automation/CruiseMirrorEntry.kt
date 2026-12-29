package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusMirrorSavedBattleEntry
import org.json.JSONObject

/** A delivered input is not a scene transition. A repeat is allowed only for
 * a verified zero-cost node, never for daily entry, settlement or a modal. */
internal object CruiseMirrorEntry {
    private const val KEY="expectedBattleEntry"
    private const val MAX_RETRIES=2

    private fun freeStage(m:JSONObject):Int? = m.optInt("stage").takeIf {
        it>0 && m.opt("cost") is Number && m.optDouble("cost")==0.0 && !m.has("dailyKind") &&
            m.opt("battle")==true && m.opt("mirrorFormation")==true && m.opt("showDeck")==false
    }

    private fun unsafeSavedEntry(s:JSONObject,f:CruiseFrame,c:CruiseControl):Boolean =
        s.has(CruiseMirrorMapRecovery.SCOPE) &&
            LimbusMirrorSavedBattleEntry.proof(s,f.raw,c.id,c.path)==null

    fun begin(s:JSONObject,f:CruiseFrame,m:JSONObject,start:CruiseControl,now:Long):CruiseBattle.Action? {
        if(unsafeSavedEntry(s,f,start))
            return CruisePlanRunner.stop(s,"未确认原探索战斗为零消耗，已保留进度")
        val action=CruisePlanRunner.send(s,f,start,"开始镜像迷宫战斗",now,"plan_battle_entry")?:return null
        val tx=JSONObject().put("pid",f.pid).put("at",now).put("generation",f.generation)
        freeStage(m)?.let { stage->
            tx.put("freeStage",stage).put("formationId",m.optInt("formationId",-1))
            // Re-forming after a rejected start must not create a fresh retry budget.
            s.optJSONObject("entryRepair")?.takeIf { it.optInt("stage")==stage && it.optInt("pid")==f.pid }
                ?.let{tx.put("retries",it.optInt("retries"))}
        }
        val save=f.models("Cruise.MirrorSave").singleOrNull()
            ?:f.models("Dungeon.Mirror.MirrorDungeonUIManager").singleOrNull()
        val floor=save?.optInt("floor",-1)?.takeIf{it in 0..14}
            ?:s.optInt("mirrorFloor",-1).takeIf{s.optInt("mirrorProgressPid")==f.pid&&!s.optBoolean("mirrorProgressStale")}
        if(floor!=null&&floor in 0..14)tx.put("originFloor",floor)
        if(save!=null&&save.optInt("dungeon")>0)tx.put("dungeon",save.optInt("dungeon"))
        CruiseNavigation.mirrorRun(save)?.let{tx.put("run",it)}
        s.put(KEY,tx)
        return action
    }

    // A verified touch during loading must not orphan our own delivered start.
    // Never use this exception for paid entries or a controller from another run.
    internal fun verifiedLoadingTouch(s:JSONObject,f:CruiseFrame,tx:JSONObject,previous:JSONObject):Boolean {
        val start=tx.optLong("at")
        val manual=f.raw.optJSONObject("lastUserInput")?.optLong("at")?:return false
        val b=f.raw.optJSONObject("battle")?:return false
        val last=s.optJSONObject("lastInput")?:return false
        if(s.optJSONObject(KEY)!==tx || !CruisePlanRunner.mirrorStep(s) ||
            f.pid<=0 || tx.optInt("pid")!=f.pid || tx.optInt("freeStage")<=0 || tx.opt("delivered")!=true ||
            last.optString("purpose")!="plan_battle_entry" || last.optInt("pid")!=f.pid ||
            last.opt("delivered")!=true || last.optLong("generation",-1)!=tx.optLong("generation") ||
            f.generation<=tx.optLong("generation") || start<=0 || f.elapsed-start !in 1..30_000 ||
            last.optLong("at") !in start..f.elapsed || previous.opt("battleActive")!=false ||
            previous.optInt("pid")!=f.pid || previous.optLong("capturedAt") !in start..f.elapsed ||
            manual<=start || manual>=f.elapsed || manual!=s.optLong("resumeTouchAt") || s.optInt("touchPid")!=f.pid ||
            s.has("pending") || f.raw.optBoolean("touchActive") || f.raw.optBoolean("displayTransition") ||
            f.raw.optBoolean("truncated") || b.opt("active")!=true || b.optInt("liveControllers")!=1 ||
            b.optInt("controllerId")==0 || b.optInt("round")!=1 || b.optString("stageType")!="MIRROR_DUNGEON")return false
        val run=tx.optString("run").ifEmpty{previous.optString("mirrorRun")}
        val dungeon=tx.optInt("dungeon",previous.optInt("mirrorDungeon"))
        val save=f.models("Cruise.MirrorSave").singleOrNull()?:return false
        return run.isNotEmpty() && run==CruiseNavigation.mirrorRun(save) && dungeon>0 && dungeon==save.optInt("dungeon")
    }

    // A loading fight can expose a controller before its ID and slots exist.
    // Keep the entry and checkpoint intact until a usable sample or normal timeout.
    fun loadingController(s:JSONObject,f:CruiseFrame,now:Long):Boolean {
        val tx=s.optJSONObject(KEY)?:return false
        val b=f.raw.optJSONObject("battle")?:return false
        return tx.optInt("pid")==f.pid&&tx.opt("delivered")==true&&tx.optInt("freeStage")>0&&
            now-tx.optLong("at") in 0..30_000&&b.opt("active")==false&&b.optInt("liveControllers")==1&&
            b.optInt("controllerId")==0&&b.optInt("slotCount")==0&&b.optInt("egoAnimation")==0&&
            f.models("MainUI.BattleResultUIPanel").isEmpty()&&f.models("MirrorDungeonSelectThemeUIPanel").isEmpty()
    }

    // If the observer missed the fight, only a live next-floor picker can
    // supersede its loading ticket. No victory, payout or new start is inferred.
    fun atNextTheme(s:JSONObject,f:CruiseFrame,tx:JSONObject):Boolean {
        if(tx.optInt("pid")!=f.pid||tx.optInt("freeStage")<=0||tx.opt("delivered")!=true||
            f.generation<=tx.optLong("generation")||s.has("pending")||s.has("unconfirmedInput")||
            s.has("planTransaction")||s.has("mirrorRewardTx")||s.has("shopTransaction")||
            f.raw.optBoolean("truncated")||f.raw.optBoolean("displayTransition")||f.raw.optBoolean("touchActive")||
            CruisePopups.present(f)||CruiseDefeat.present(f)||f.models("MainUI.BattleResultUIPanel").isNotEmpty()||
            f.models("MainUI.FormationUIPanel").isNotEmpty()||f.models("MirrorDungeonSelectThemeUIPanel").size!=1||
            f.raw.optJSONObject("battle")?.let{it.optBoolean("active")||it.optInt("egoAnimation")!=0}==true)return false
        val run=f.models("Dungeon.Mirror.MirrorDungeonUIManager").singleOrNull()?:return false
        val floor=tx.optInt("originFloor",-1)
        val captured=f.raw.optLong("capturedElapsed",f.elapsed)
        if(floor !in 0..13||run.opt("running")!=true||run.optBoolean("ended")||run.optBoolean("cleared")||
            run.optInt("clearedFloor",-1)!=floor||run.optInt("floor",-1) !in floor..floor+1||
            tx.has("dungeon")&&tx.opt("dungeon")!=run.opt("dungeon")||
            captured<=tx.optLong("retryAt",tx.optLong("at"))||captured>f.elapsed)return false
        if(f.models("MirrorDungeonSelectThemeItemUI").none{it.optInt("theme")>0&&
            CruisePlanRunner.button(f,it,"select")!=null})return false
        s.remove(KEY);s.remove("entryRepair");s.remove("formationRefresh");s.remove("planNavigation")
        s.remove("planWait");s.remove("jobScene")
        return true
    }

    private fun current(s:JSONObject,f:CruiseFrame,tx:JSONObject):JSONObject? {
        if(s.has("pending")||s.has("planTransaction")||tx.optInt("pid")!=f.pid||
            f.generation<=tx.optLong("generation")||f.raw.optBoolean("truncated")||
            f.raw.optBoolean("displayTransition")||CruisePopups.present(f)||
            f.raw.optJSONObject("battle")?.let{it.optBoolean("active")||it.optInt("egoAnimation")!=0}==true)
            return null
        val form=CruisePlanRunner.data(f,"MainUI.FormationUIPanel").singleOrNull()?:return null
        val stage=freeStage(form)?:return null
        // A previous build only recorded the cost proof in its complete signature.
        val original=tx.optInt("freeStage").takeIf{it>0} ?: tx.optString("signature")
            .split('/').takeIf{it.size==6 && it.first()==f.pid.toString()}?.get(3)?.toIntOrNull()
        if(stage!=original||form.optInt("instance")==0||form.optInt("start")==0||
            !form.has("canStart")||tx.optInt("formationId",-1)!=-1&&tx.optInt("formationId")!=form.optInt("formationId",-1)||
            !CruiseTeamApply.matches(s,f))return null
        return form
    }

    // An interrupted observer may first see the result, missing all active
    // turns. Keep the ordinary result handler in charge. A map in the
    // background is not evidence of a completed fight.
    fun resultReached(s:JSONObject,f:CruiseFrame,tx:JSONObject):Boolean {
        val stage=tx.optInt("freeStage")
        if(stage<=0 || tx.optInt("pid")!=f.pid || !tx.optBoolean("delivered") ||
            f.generation<=tx.optLong("generation") ||
            f.raw.optLong("capturedElapsed",f.elapsed)<=tx.optLong("retryAt",tx.optLong("at")) ||
            s.has("pending") || s.has("planTransaction") || f.raw.optBoolean("truncated") ||
            f.raw.optBoolean("touchActive") || f.raw.optBoolean("displayTransition") ||
            f.raw.optJSONObject("battle")?.optBoolean("active")==true ||
            CruisePlanRunner.data(f,"MainUI.FormationUIPanel").isNotEmpty())return false
        val result=CruisePlanRunner.data(f,"MainUI.BattleResultUIPanel").singleOrNull()?:return false
        if(result.optInt("stage")!=stage || result.opt("victory")!=true || result.opt("defeat")!=false ||
            CruisePlanRunner.button(f,result,"confirm")?.path?.startsWith(
                "[Canvas]MirrorDungeonPanels/BattleResultPanel_renewal/")!=true)return false
        s.remove(KEY);s.remove("entryRepair");s.remove("formationRefresh");s.remove("planNavigation")
        s.put("seenBattle",true)
        return true
    }

    fun resume(s:JSONObject,f:CruiseFrame,now:Long) {
        val tx=s.optJSONObject(KEY)?:return
        if(current(s,f,tx)==null)return
        // An explicit Continue is a new observation window, never a replay.
        s.remove("entryRepair")
        tx.remove("seen");tx.remove("retryAt")
        tx.put("at",now).put("retries",0).put("generation",f.generation).put("recheck",true)
    }

    fun retry(s:JSONObject,f:CruiseFrame,tx:JSONObject,now:Long):CruiseBattle.Action? {
        if((!tx.optBoolean("delivered")&&!tx.optBoolean("recheck"))||tx.optInt("retries")>=MAX_RETRIES||
            CruiseWaitClock.elapsed(s,tx.optLong("retryAt",tx.getLong("at")),now)<if(tx.optBoolean("recheck"))1200L else 10000L)return null
        val form=current(s,f,tx)
        if(form==null){tx.remove("seen");return null}
        val items=CruisePlanRunner.data(f,"MainUI.FormationPersonalityUI").filter{it.optBoolean("hasData")}
        if(items.size!=12 || items.mapNotNull{CruiseSinners.index(it.optInt("identity"))}.distinct().size!=12||
            items.any{it.opt("selected") !is Boolean||it.opt("blocked") !is Boolean}||
            CruiseFormation.verifiedCount(form,items)!=form.optInt("dataSelectedCount",-1)) {
            tx.remove("seen");return null
        }
        val start=CruisePlanRunner.button(f,form,"start")
        // A tooltip or animated counter behind the formation changes the scene
        // hash. Compare only this typed panel, its real button and ordered slots.
        val captured=f.raw.optLong("capturedElapsed",f.elapsed)
        if(captured<=tx.optLong("retryAt",tx.optLong("at")) || captured>now || f.raw.optBoolean("touchActive")){
            tx.remove("seen");return null
        }
        val key=listOf(f.raw.optLong("displayEpoch"),form.optInt("stage"),form.optInt("formationId",-1),
            form.optInt("instance"),form.optInt("start"),form.optBoolean("canStart"),start?.path,
            form.optInt("maximum"),form.optInt("activeMaximum"),f.raw.optJSONObject("lastUserInput")?.optLong("at"),
            items.sortedBy{it.optInt("identity")}.map{listOf(it.optInt("identity"),it.optBoolean("blocked"),
                it.optBoolean("selected"),it.optInt("order"))}).joinToString("/")
        if(tx.optString("seen")!=key || captured-tx.optLong("seenAt")>5000L) {
            tx.put("seen",key).put("seenAt",captured).put("seenGeneration",f.generation)
            return null
        }
        if(captured-tx.getLong("seenAt")<800L||f.generation<=tx.getLong("seenGeneration"))return null
        val count=tx.optInt("retries")+1
        if(!CruiseFormation.ready(s,f,form)) {
            // Return control to ordered selection. Blocked members, opt-in reserves
            // and deliberate single deployments use exactly the ordinary policy.
            s.put("entryRepair",JSONObject().put("stage",form.getInt("stage")).put("pid",f.pid).put("retries",count))
            for(k in listOf(KEY,"planNavigation","planWait","formationRefresh"))s.remove(k)
            s.put("label","重新核对可出战队员")
            return null
        }
        if(start==null)return null
        if(unsafeSavedEntry(s,f,start))
            return CruisePlanRunner.stop(s,"未确认原探索战斗为零消耗，已保留进度")
        s.remove("planNavigation")
        val action=CruisePlanRunner.send(s,f,start,"重新确认当前战斗",now,"plan_battle_entry")?:return null
        tx.remove("seen");tx.remove("recheck")
        tx.put("retryAt",now).put("generation",f.generation).put("delivered",false).put("retries",count)
        return action
    }
}
