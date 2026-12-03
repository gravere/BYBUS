package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal enum class AutomationJob(val title:String) {
    Experience("经验采光"), Thread("纺锤采光"), Mirror("镜像迷宫"),
    MakeModules("制作模块"), RefillEnergy("补充脑啡肽"),
    ClaimMissions("领取任务奖励"), ClaimPass("领取通行证奖励"), ClaimMail("领取邮件"),
    Battle("自动战斗")
}
internal data class AutomationStep(val job:AutomationJob,val count:Int,val options:JSONObject=JSONObject()) {
    init {require(count in 1..10000)}
    fun json()=JSONObject().put("job",job.name).put("count",count).put("options",options)
}
internal data class AutomationBudget(val maxModules:Int=0,val maxLunacyRefills:Int=0) {
    init {require(maxModules in 0..10000 && maxLunacyRefills in 0..10)}
}
internal data class AutomationPlan(val steps:List<AutomationStep>,val budget:AutomationBudget,
    val profileId:String?=null,val teamQueue:List<String> = emptyList(),val repeat:Boolean=false,
    val repeatFromStep:Int=0,val battleOptions:CruiseBattleOptions=CruiseBattleOptions()) {
    init {require(steps.isNotEmpty()&&steps.size<=100);require(teamQueue.size<=100)
        require(!repeat || repeatFromStep in steps.indices)}
    fun json()=JSONObject().put("schema",1).put("steps",JSONArray(steps.map{it.json()}))
        .put("maxModules",budget.maxModules).put("maxLunacyRefills",budget.maxLunacyRefills)
        .put("profileId",profileId?:JSONObject.NULL).put("teams",JSONArray(teamQueue)).put("repeat",repeat)
        .put("repeatFromStep",repeatFromStep).put("battleOptions",battleOptions.json())
    companion object {
        fun parse(o:JSONObject):AutomationPlan {
            require(o.getInt("schema")==1)
            val steps=o.getJSONArray("steps")
            return AutomationPlan((0 until steps.length()).map {i->val s=steps.getJSONObject(i)
                AutomationStep(AutomationJob.valueOf(s.getString("job")),s.getInt("count"),s.getJSONObject("options"))},
                AutomationBudget(o.getInt("maxModules"),o.getInt("maxLunacyRefills")),
                if(o.isNull("profileId"))null else o.getString("profileId"),
                o.getJSONArray("teams").let {a->(0 until a.length()).map(a::getString)},o.optBoolean("repeat"),o.optInt("repeatFromStep",0),CruiseBattleOptions.parse(o.optJSONObject("battleOptions")))
        }
    }
}

/** AALC task selection becomes a data plan; importing alone never starts it. */
internal object AalcPlanCompiler {
    fun compile(profile:AutomationProfile,budget:AutomationBudget):AutomationPlan {
        require(profile.kind==AalcImportKind.Configuration){"请先选择任务，队伍文件本身不包含任务次数"}
        val cfg=profile.configuration;val steps=mutableListOf<AutomationStep>()
        fun enabled(key:String)=cfg.opt(key).let {it==true || it is Number && it.toInt()!=0}
        fun add(kind:AutomationJob,count:Int=1) {
            require(count in 0..10000){"${kind.title}次数不正确"}
            if(count>0)steps+=AutomationStep(kind,count,JSONObject(cfg.toString()))
        }
        fun rewards() {
            if(enabled("claim_mission_rewards"))add(AutomationJob.ClaimMissions)
            if(enabled("claim_battle_pass_rewards"))add(AutomationJob.ClaimPass)
            if(enabled("claim_mail_rewards"))add(AutomationJob.ClaimMail)
        }
        if(enabled("buy_enkephalin")) {
            val count=cfg.optInt("set_lunacy_to_enkephalin",0)
            require(count<=budget.maxLunacyRefills){"补充次数超过本次设置的上限"}
            add(AutomationJob.RefillEnergy,count)
        }
        if(!enabled("skip_enkephalin")&&(enabled("daily_task")||enabled("mirror")||enabled("buy_enkephalin")))add(AutomationJob.MakeModules)
        if(enabled("daily_task")) {
            add(AutomationJob.Experience,cfg.optInt("set_EXP_count",0))
            add(AutomationJob.Thread,cfg.optInt("set_thread_count",0))
        }
        if(enabled("get_reward"))rewards()
        val repeatMirror=enabled("mirror")&&enabled("infinite_dungeons")
        val mirrorStep=steps.size
        if(enabled("mirror"))add(AutomationJob.Mirror,if(repeatMirror)1 else cfg.optInt("set_mirror_count",0))
        if(enabled("re_claim_rewards"))rewards()
        require(steps.isNotEmpty()){"配置里没有启用任务"}
        val teams=cfg.optJSONArray("teams_active_queue")?.let {a->(0 until a.length()).map{a.get(it).toString()}}?:emptyList()
        val defined=cfg.getJSONObject("teams")
        require(teams.all{defined.has(it)}){"启用队列包含未导入的队伍"}
        return AutomationPlan(steps,budget,profile.id,teams,repeatMirror,if(repeatMirror)mirrorStep else 0)
    }
}

internal enum class AutomationRunStatus { Ready, Running, Paused, Cancelled, Completed }
internal data class AutomationPending(val id:String,val action:String,val process:Int,val generation:Long,
    val createdAt:Long,val moduleCost:Int=0,val refillCost:Int=0) {
    fun json()=JSONObject().put("id",id).put("action",action).put("process",process).put("generation",generation)
        .put("createdAt",createdAt).put("moduleCost",moduleCost).put("refillCost",refillCost)
}

/** One atomic checkpoint owns progress and outstanding input. Unconfirmed actions are never replayed. */
internal class AutomationTask(private val store:AutomationStore) {
    private var value:JSONObject?=store.read("task.json")
    val snapshot:JSONObject? get()=value?.let{JSONObject(it.toString())}
    val status:AutomationRunStatus? get()=value?.getString("status")?.let(AutomationRunStatus::valueOf)
    init {
        if(status==AutomationRunStatus.Running)update {it.put("status",AutomationRunStatus.Paused.name).put("reason","应用重新启动，请确认游戏状态后继续")}
    }
    fun create(plan:AutomationPlan,now:Long):String {
        require(status==null||status in setOf(AutomationRunStatus.Cancelled,AutomationRunStatus.Completed)){"已有任务，请先继续或取消"}
        val id=UUID.randomUUID().toString()
        val state=JSONObject().put("schema",1).put("id",id).put("plan",plan.json()).put("status",AutomationRunStatus.Ready.name)
            .put("createdAt",now).put("updatedAt",now).put("step",0).put("completedInStep",0).put("cycles",0)
            .put("modulesUsed",0).put("refillsUsed",0).put("reason","").put("pending",JSONObject.NULL)
        save(state);return id
    }
    fun resume(now:Long) {
        require(status==AutomationRunStatus.Ready||status==AutomationRunStatus.Paused){"当前任务不能继续"}
        update {it.put("status",AutomationRunStatus.Running.name).put("updatedAt",now).put("reason","")}
    }
    fun pause(reason:String,now:Long) {
        if(status!=AutomationRunStatus.Running)return
        update {it.put("status",AutomationRunStatus.Paused.name).put("reason",reason.take(160)).put("updatedAt",now)}
    }
    fun cancel(now:Long) {
        if(status in setOf(null,AutomationRunStatus.Cancelled,AutomationRunStatus.Completed))return
        update {it.put("status",AutomationRunStatus.Cancelled.name).put("pending",JSONObject.NULL).put("updatedAt",now)}
    }
    fun prepare(action:String,process:Int,generation:Long,now:Long,moduleCost:Int=0,refillCost:Int=0):AutomationPending {
        require(status==AutomationRunStatus.Running){"任务未运行"}
        val current=requireNotNull(value)
        require(current.isNull("pending")){"需要先核对上次操作的结果"}
        require(action.length in 1..128&&process>0&&generation>0&&moduleCost>=0&&refillCost>=0)
        val budget=AutomationPlan.parse(current.getJSONObject("plan")).budget
        require(current.getInt("modulesUsed").toLong()+moduleCost<=budget.maxModules &&
            current.getInt("refillsUsed").toLong()+refillCost<=budget.maxLunacyRefills){"已达到本次资源使用上限"}
        val pending=AutomationPending(UUID.randomUUID().toString(),action,process,generation,now,moduleCost,refillCost)
        update {it.put("pending",pending.json()).put("updatedAt",now)}
        return pending
    }
    fun resolve(id:String,confirmed:Boolean,now:Long) {
        if(status!=AutomationRunStatus.Running && status!=AutomationRunStatus.Paused)return
        val pending=value?.optJSONObject("pending")?:return
        require(pending.getString("id")==id){"操作结果不属于当前任务"}
        update {
            if(confirmed) {
                it.put("modulesUsed",it.getInt("modulesUsed")+pending.getInt("moduleCost"))
                it.put("refillsUsed",it.getInt("refillsUsed")+pending.getInt("refillCost"))
            }
            it.put("pending",JSONObject.NULL).put("updatedAt",now)
        }
    }
    fun completedIteration(now:Long) {
        require(status==AutomationRunStatus.Running)
        val current=requireNotNull(value);require(current.isNull("pending")){"操作尚未确认"}
        val plan=AutomationPlan.parse(current.getJSONObject("plan"))
        update {s ->
            var index=s.getInt("step");var done=s.getInt("completedInStep")+1
            require(index in plan.steps.indices)
            if(done>=plan.steps[index].count){index++;done=0}
            if(index>=plan.steps.size) {
                s.put("cycles",s.getInt("cycles")+1)
                if(plan.repeat)index=plan.repeatFromStep else s.put("status",AutomationRunStatus.Completed.name)
            }
            s.put("step",index).put("completedInStep",done).put("updatedAt",now)
        }
    }
    private fun update(change:(JSONObject)->Unit) {
        val next=JSONObject(requireNotNull(value).toString());change(next);save(next)
    }
    private fun save(next:JSONObject) {store.write("task.json",next);value=next}
}
