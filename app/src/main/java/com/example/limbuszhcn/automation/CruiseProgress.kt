package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Small, shared progress projection. Never infer location from a caption or a missing number. */
internal object CruiseProgress {
    data class Task(val title:String,val detail:String,val state:String)
    fun tasks(source:JSONObject):List<Task> {
        val plan=runCatching{AutomationPlan.parse(source.getJSONObject("plan"))}.getOrNull()
        val done=source.optString("status")=="done"
        if(plan==null)return listOf(Task(if(source.optBoolean("inventoryOnly"))"读取观测数据" else if(source.optBoolean("catalogOnly"))"读取采光关卡" else if(source.optBoolean("syncOnly"))"同步游戏队伍" else "当前战斗",
            source.optString("label"),if(done)"done" else if(source.optString("status")=="paused")"paused" else "current"))
        val index=source.optInt("planStep").coerceIn(0,plan.steps.size)
        return plan.steps.mapIndexed {i,step->
            val ended=source.optString("status")=="ended"
            val outcome=source.optJSONObject("stepResults")?.optJSONObject(i.toString())
            val status=when {outcome?.optString("status")=="stopped"->"pending";i<index->"done";ended||i>index->"pending";source.optString("status")=="paused"->"paused";else->"current"}
            val detail=when {
                status=="done"->"已完成"
                outcome?.optString("status")=="stopped"->outcome.optString("reason","已结束")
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
        val tasks=tasks(state);val done=tasks.count{it.state=="done"}
        return "主任务 $done / ${tasks.size}"+tasks.firstOrNull{it.state=="current"||it.state=="paused"}?.let{" · ${it.title}"}.orEmpty()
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

    fun uiSnapshot(source: JSONObject) = JSONObject().apply {
        listOf("status", "label", "turns", "modulesUsed", "lunacyUsed", "plan", "planStep",
            "completedInStep", "policy", "battleOptions", "smartNext", "smartOnly", "mirrorFloor", "mirrorFloors", "mirrorProgressStale",
            "syncOnly","catalogOnly","inventoryOnly","teamDuplicate","refillsUsed","boxesUsed","supplyBoxesUsed","supplyRefillsUsed","supplyLunacyUsed","id","earningsStart","earningsNow","earningsReceipts","earningsInterrupted",
            "mirrorEarnings","weeklyProjection","weeklyBonusesUsed","mirrorRoundsDone","latestStarlight","observationSpent","stepResults").forEach { key ->
            if (source.has(key)) put(key, source.get(key))
        }
    }

    fun notificationTitle(state: JSONObject): String {
        val status = if (state.optString("status") == "paused") "巡航已暂停" else "巡航运行中"
        return location(state)?.let { "$status · 第 ${state.getInt("mirrorFloor") + 1} 层" } ?: status
    }

    fun notificationKey(state: JSONObject) = notificationTitle(state) + "\n" + mainProgress(state)+"\n"+state.optString("label")
}
