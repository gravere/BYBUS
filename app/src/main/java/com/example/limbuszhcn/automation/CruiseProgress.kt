package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Small, shared progress projection. Never infer location from a caption or a missing number. */
internal object CruiseProgress {
    data class Task(val title:String,val detail:String,val state:String,val icon:String=state)
    // Waiting between battles keeps the navigator armed, but no battle is running.
    fun navigatorWaiting(s:JSONObject) = s.optBoolean("smartOnly") && s.optString("status")=="waiting"
    private fun single(s:JSONObject):List<Task> {
        val status=s.optString("status")
        if(status=="idle"||status.isBlank())return emptyList()
        val between=navigatorWaiting(s)&&s.optBoolean("smartBetweenBattles")
        val operation=when {
            s.optBoolean("inventoryOnly")->"读取观测数据"
            s.optBoolean("catalogOnly")->"读取采光关卡"
            s.optBoolean("teamRestoreOnly")||s.has(CruiseTeamRestoration.KEY)->"恢复编队"
            s.optBoolean("syncOnly")||s.optBoolean("teamSyncOnly")->"同步游戏队伍"
            else->null
        }
        val title=operation?:when {
            between->"上一场战斗"
            s.optBoolean("smartOnly")&&status !in setOf("running","recovering")->"战斗领航"
            status=="ended"||status=="done"->"本场战斗"
            else->"当前战斗"
        }
        val mark=when(status) {
            "done","paused","ended"->status
            "running","recovering"->"current"
            "waiting"->if(between)"finished" else "waiting"
            else->"pending"
        }
        val detail=if(between)"已结束 · 等待下一场" else s.optString("label")
        val icon=if(operation==null&&mark=="done")"finished" else mark
        return listOf(Task(title,detail,mark,icon))
    }
    fun tasks(source:JSONObject):List<Task> {
        val plan=runCatching{AutomationPlan.parse(source.getJSONObject("plan"))}.getOrNull() ?: return single(source)
        // Battle-only jobs use the battle runner, which doesn't advance planStep.
        if(plan.steps.all{it.job==AutomationJob.Battle})return single(source)
        val phase=source.optString("status")
        val ended=phase=="ended"||phase=="done"
        val index=source.optInt("planStep").coerceIn(0,plan.steps.size)
        return plan.steps.mapIndexed {i,step->
            val outcome=source.optJSONObject("stepResults")?.optJSONObject(i.toString())
            val status=when {
                outcome?.optString("status")=="stopped"->"ended"
                i<index->"done"
                phase=="ended"&&i==index&&!source.has("planStoppedAt")->"ended"
                ended||i>index->"pending"
                phase=="paused"->"paused"
                phase=="waiting"->"waiting"
                else->"current"
            }
            val rounds=outcome?.optInt("completed")?:if(i==index)source.optInt("completedInStep") else 0
            val detail=when {
                step.options.optBoolean("repeatUntilNoReward")&&status in setOf("ended","done")->
                    "已完成 $rounds 轮"+outcome?.optString("reason")?.takeIf{it.isNotBlank()}?.let{" · $it"}.orEmpty()
                status=="done"->"已完成"
                outcome?.optString("status")=="stopped"->outcome.optString("reason","已结束")
                status=="ended"->"已结束"
                ended->"未执行"
                i==index->if(step.job==AutomationJob.RefillEnergy&&step.options.optString("source")=="boxes")"已使用 ${source.optInt("boxesUsed")} / ${step.count} 个盒子"
                    else if(step.job==AutomationJob.RefillEnergy)"${source.optInt("refillsUsed")} 次兑换已完成"
                    else if(step.options.optBoolean("repeatUntilNoReward"))"已完成 ${source.optInt("completedInStep")} 轮 · 持续运行"
                    else if(step.count>1)"${source.optInt("completedInStep")} / ${step.count}" else source.optString("label")
                else->if(step.count>1)"${step.count} 次" else "待完成"
            }
            Task(if(step.job==AutomationJob.RefillEnergy&&step.options.optString("source")=="boxes")"使用脑啡肽盒子" else step.job.title,detail,status)
        }
    }
    fun mainProgress(state:JSONObject):String {
        if(navigatorWaiting(state))return "战斗领航 · 待命"
        val tasks=tasks(state);val done=tasks.count{it.state=="done"}
        return "主任务 $done / ${tasks.size}"+tasks.firstOrNull{it.state=="current"||it.state=="paused"||it.state=="waiting"}?.let{" · ${it.title}"}.orEmpty()
    }
    fun showOverlay(frame:JSONObject?,now:Long):Boolean = frame!=null &&
        frame.optInt("schema")==1 && frame.optBoolean("foreground",frame.optBoolean("focused")) &&
        now-frame.optLong("observedElapsed",-1) in 0..10_000
    private fun mirrorStep(state: JSONObject): Boolean = runCatching {
        AutomationPlan.parse(state.getJSONObject("plan")).steps
            .getOrNull(state.optInt("planStep"))?.job == AutomationJob.Mirror
    }.getOrDefault(false)

    fun observe(state: JSONObject, frame: CruiseFrame) {
        if (!mirrorStep(state) || state.optString("status") !in setOf("waiting", "running", "recovering")) return
        if (state.has("mirrorProgressPid") && state.getInt("mirrorProgressPid") != frame.pid) {
            state.put("mirrorProgressStale", true)
            return // An old task cannot describe the location of a restarted game.
        }
        val model = CruisePlanRunner.data(frame, "Dungeon.Mirror.MirrorDungeonUIManager").singleOrNull() ?: return
        if (!model.optBoolean("running") || !model.has("floor")) return
        val floor = model.optInt("floor", -1)
        if (floor !in 0..14) return
        val total = model.optInt("floors", 0)
        if (total > 0 && floor >= total) return
        state.put("mirrorFloor", floor).put("mirrorProgressPid", frame.pid).put("mirrorProgressStale", false)
        if (total in 1..100) state.put("mirrorFloors", total)
    }

    fun location(state: JSONObject): String? {
        if (!mirrorStep(state) || state.optBoolean("mirrorProgressStale") || !state.has("mirrorFloor")) return null
        val floor = state.optInt("mirrorFloor", -1)
        if (floor !in 0..14) return null
        val total = state.optInt("mirrorFloors", 0)
        val target=runCatching{AutomationPlan.parse(state.getJSONObject("plan")).steps[state.optInt("planStep")]
            .options.optInt("endFloor",5)}.getOrDefault(5)
        // GetMaxFloorCount reports the currently unlocked 5/10/15-floor segment.
        // It must not silently turn an extended or early-exit plan into a five-floor task.
        if(target in 1..15&&target!=total&&target>floor)
            return "镜像迷宫 · 第 ${floor+1} 层 / 目标 $target 层"
        return "镜像迷宫 · 第 ${floor + 1} 层" + if (total > floor && total <= 100) " / 共 $total 层" else ""
    }

    fun currentScene(source:JSONObject?):SmartVenue? {
        if(source==null || source.optString("status")!="running")return null
        val name=source.optString("helmDetectedScene")
        if(name.isEmpty())return null
        // Project only the active fight. A compact UI snapshot contains no checkpoint.
        if(source.has("helmDetectedController")){
            val live=source.optJSONObject("checkpoint")
            if(live!=null && (live.opt("battleActive")==false ||
                    live.optInt("battle")!=source.optInt("helmDetectedController")))return null
            if(live==null && !source.optBoolean("smartOnly"))return null
        }
        return HelmScene.choices.firstOrNull{it.name==name}
    }

    fun uiSnapshot(source: JSONObject) = JSONObject().apply {
        currentScene(source)?.let{put("helmDetectedScene",it.name)}
        if(source.has(CruiseTeamRestoration.KEY))put("teamRestoreOnly",true)
        if (source.has("historySegment")) put("historySegment", source.opt("historySegment"))
        if (source.optString("status") in setOf("done","ended","failed") && source.has("plan")) {
            for (key in listOf("startedAt","updatedAt","runElapsedMs","runTimerAt","failureReason","modulesMade",
                "moduleEnergySpent","packObservationTotal",CruiseSettlementConsent.SPENT)) {
                if (source.has(key)) put(key, source.opt(key))
            }
        }
        CruiseInactiveMirrorMigration.project(source,this)
        CruiseShelf.project(source,this)
        listOf(CruiseCompletion.EXIT, CruiseRoundTimes.KEY, "status", "label", "turns", "modulesUsed", "lunacyUsed", "plan", "planStep",
            "completedInStep", "policy", "battleOptions", "smartNext", "smartOnly", "autoHelmTeam", "helmMatchName", "helmSceneName", "mirrorFloor", "mirrorFloors", "mirrorProgressStale",
            "teamSyncOnly","teamRestoreOnly","smartBetweenBattles","orderInterrupted","syncOnly","catalogOnly","inventoryOnly","teamDuplicate","refillsUsed","boxesUsed","supplyBoxesUsed","supplyRefillsUsed","supplyLunacyUsed","id","earningsStart","earningsNow","earningsReceipts","earningsInterrupted",
            "mirrorEarnings","weeklyProjection","weeklyBonusesUsed","mirrorRoundsDone","latestStarlight","observationSpent","stepResults").forEach { key ->
            if (source.has(key)) put(key, source.get(key))
        }
    }

    // Each mirror run has its own floor scale, even with no round limit.
    fun notificationProgress(state:JSONObject):Pair<Int,Int> {
        val plan=runCatching{AutomationPlan.parse(state.getJSONObject("plan"))}.getOrNull()
        val step=plan?.steps?.getOrNull(state.optInt("planStep"))
        if(step?.job==AutomationJob.Mirror) {
            val total=step.options.optInt("endFloor",5).coerceIn(1,15)
            val floor=if(state.optBoolean("mirrorProgressStale"))0 else state.optInt("mirrorFloor",-1)+1
            return total to floor.coerceIn(0,total)
        }
        if(step!=null&&step.count>1)return step.count to state.optInt("completedInStep").coerceIn(0,step.count)
        val tasks=tasks(state)
        return tasks.size to tasks.count{it.state=="done"}
    }

    /** The panel already shows the live action and a separate progress control. */
    fun panelTitle(state:JSONObject):String {
        if(location(state)==null)return notificationTitle(state)
        val prefix=if(state.optString("status")=="paused")"暂停" else "巡航"
        val (total,floor)=notificationProgress(state)
        val round=state.optInt("completedInStep")+1
        return "$prefix · ${floor}/${total} 层"+if(round>1)" · 第 $round 轮" else ""
    }

    fun notificationTitle(state: JSONObject): String {
        if(navigatorWaiting(state))return "领航待命"
        val status = if (state.optString("status") == "paused") "巡航已暂停" else "巡航运行中"
        return location(state)?.let {
            val (total,floor)=notificationProgress(state)
            "$status · 第 $floor 层 / 共 $total 层 · 第 ${state.optInt("completedInStep")+1} 轮"
        } ?: status
    }

    fun notificationKey(state: JSONObject) = notificationTitle(state) + "\n" + mainProgress(state)+"\n"+state.optString("label")+"\n"+notificationProgress(state)
}
