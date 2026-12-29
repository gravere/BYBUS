package com.example.limbuszhcn.automation

import org.json.JSONObject

/** A single review in the game window. The app's one-time settlement allowance never carries across. */
internal class CruiseOverlayStart private constructor(
    val teamName:String,
    val policy:String,
    val settings:CruisePlanSettings,
    val plan:AutomationPlan,
    private val previousId:String,
    private val roster:String,
    val replacesSolo:Boolean=false
) {
    companion object {
        private fun onlyHelm(task:JSONObject?)=task!=null && task.optBoolean("smartOnly") &&
            !task.has("plan") && task.optString("id").isNotBlank() && CruiseRecovery.unfinished(task)

        fun eligible(task:JSONObject?)=task==null || task.optString("status") in setOf("done","ended","idle") ||
            onlyHelm(task)

        fun permits(previous:JSONObject?,overlay:CruiseOverlayStart?,home:CruiseOverlayStart?):Boolean {
            if(overlay!=null && home!=null)return false
            return previous==null || previous.optString("status") in setOf("ended","done") ||
                (overlay?:home)?.retiringSolo(previous)==true
        }

        fun prepare(next:CruisePresetSelection.Draft,team:AutomationProfile?,previous:JSONObject?,
                    allowSolo:Boolean=false):CruiseOverlayStart {
            val replace=allowSolo && onlyHelm(previous)
            require(replace || previous==null || previous.optString("status") in setOf("ended","done")) { "请先继续或结束当前巡航" }
            require(team!=null && team.id==next.profile && CruiseTeamBinding.real(team)) { "请先在任务设置中选择编队" }
            require(!team.configuration.has(CruiseTeamChanges.SAVED)) { "请先确认游戏编队的变动" }
            require(next.policy in setOf("damage","winrate")) { "请重新选择战斗策略" }
            val settings=CruiseTeams.effective(team,next.plan)
            return CruiseOverlayStart(team.displayName,next.policy,settings,
                CruiseSettlementConsent.freeze(settings.plan(team.id),0,false),
                previous?.optString("id").orEmpty(),CruiseTeams.resolve(team).toString(),replace)
        }
    }

    val settlementLimit:Int get()=plan.steps.singleOrNull{it.job==AutomationJob.Mirror}
        ?.options?.optInt(CruiseSettlementConsent.LIMIT)?:0

    fun withSettlementLimit(limit:Int):CruiseOverlayStart {
        require(CruiseSettlementConsent.available(settings))
        // Always use the original settings: clearing a previously positive
        // amount must remove the permission, not wrap the old plan again.
        val next=CruiseSettlementConsent.freeze(settings.plan(plan.profileId),limit,false)
        return CruiseOverlayStart(teamName,policy,settings,next,previousId,roster,replacesSolo)
    }

    fun retiringSolo(task:JSONObject?)=replacesSolo && onlyHelm(task) && task?.optString("id")==previousId

    // Validate the same team and frozen plan under CruiseService's start lock.
    fun validate(next:CruisePresetSelection.Draft,team:AutomationProfile?,previous:JSONObject?) {
        require(if(replacesSolo)retiringSolo(previous) else previous==null || previous.optString("status") in setOf("ended","done")) { "请先继续或结束当前巡航" }
        require(previous?.optString("id").orEmpty()==previousId) { "上次任务已变化，请重新确认" }
        require(previous?.optString("status")!="done" || !previous.has("earningsStart") ||
            !previous.has("plan") || previous.optBoolean("earningsSettled")) { "正在统计上一轮收益，请稍后再试" }
        require(team!=null && team.id==plan.profileId && next.profile==team.id &&
            !team.configuration.has(CruiseTeamChanges.SAVED) && CruiseTeams.resolve(team).toString()==roster &&
            policy==next.policy && CruiseTeams.effective(team,next.plan).json().toString()==settings.json().toString()) {
            "队伍或任务设置已变化，请重新核对"
        }
    }
}
