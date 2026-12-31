package com.example.limbuszhcn.automation

import android.content.Context
import org.json.JSONObject

/** Editable next run; CruiseService stores a separate immutable copy when starting. */
internal data class CruisePlanSettings(
    val daily: Boolean = false, val exp: Int = 1, val thread: Int = 1,
    val expStage: Int = 1, val threadStage: Int = 1,
    val expContinuous: Boolean = false, val threadContinuous: Boolean = false,
    val expBatch: Int = 0, val threadBatch: Int = 0,
    val refill: Boolean = false, val refillTarget: Int = 1, val lunacyLimit: Int = 26,
    val modules: Boolean = false, val moduleCount: Int = 1,
    val mirror: Boolean = false, val hard: Boolean = true, val constraints: Int = 0,
    val mirrorRuns: Int = 1, val saveRewards: Boolean = true,
    val missions: Boolean = false, val pass: Boolean = false, val mail: Boolean = false,
    val battle: Boolean = true, val maxModules: Int = 12,
    val automaticLunacy: Boolean = true,
    val automaticModules: Boolean = maxModules == 12,
    val fillModuleStock: Boolean = true,
    val floorLimit: Int = 0,
    val endFloor: Int = 5, val weeklyBonus: Int = 0,
    val strategy: MirrorStrategy = MirrorStrategy(),val battleOptions:CruiseBattleOptions=CruiseBattleOptions(),
    val existingMirror:ExistingMirrorAction=ExistingMirrorAction.Continue,
    val boxes:Boolean=false,val boxCount:Int=1,val mirrorSupply:CruiseSupplySettings=CruiseSupplySettings(),
    val floorConstraints:Map<Int,List<String>>?=null,
    val expSkip:Int=0,val threadSkip:Int=0,
    // hard means every pack is Hard; a positive switch only belongs to a normal start.
    val hardFromFloor:Int=0,
    val makeAllModules:Boolean=false,
    val rewardsBeforeMirror:Boolean=false
) {
    init {
        require(hardFromFloor==0 || (!hard && endFloor in 2..5 && hardFromFloor in 2..endFloor && weeklyBonus in 0..1)) {
            "转困难只能从第 2～5 层开始，最晚在结束层，且只可使用一次周常加成"
        }
    }
    fun difficultyLabel()=if(hardFromFloor>0)"第 ${hardFromFloor} 层转困难" else if(hard)"困难" else "普通"
    fun withHardFrom(floor:Int):CruisePlanSettings {
        require(!hard && (floor==0 || floor in 2..endFloor))
        return copy(hardFromFloor=floor)
    }
    fun json() = JSONObject().put("schema", 1).put("battleOptions",battleOptions.json()).put("daily", daily).put("exp", exp).put("thread", thread)
        .put("expStage",expStage).put("threadStage",threadStage).put("expContinuous",expContinuous).put("threadContinuous",threadContinuous)
        .put("expBatch",expBatch).put("threadBatch",threadBatch)
        .put("expSkip",expSkip).put("threadSkip",threadSkip)
        .put("refill", refill).put("refillTarget", refillTarget).put("lunacyLimit", lunacyLimit)
        .put("modules", modules).put("moduleCount", moduleCount).put("mirror", mirror).put("hard", hard).apply{if(hardFromFloor!=0)put("hardFromFloor",hardFromFloor)}
        .put("constraints", constraintTarget()).put("mirrorRuns", mirrorRuns).put("saveRewards", saveRewards)
        .apply { if(rewardsBeforeMirror)put("rewardsBeforeMirror",true) }
        .put("missions", missions).put("pass", pass).put("mail", mail).put("battle", battle).put("maxModules", maxModules)
        .put("automaticLunacy", automaticLunacy).put("automaticModules", automaticModules)
        .apply { if(makeAllModules)put("makeAllModules",true) }.put("fillModuleStock", fillModuleStock).put("floorLimit",floorLimit).put("endFloor",endFloor)
        .put("weeklyBonus",weeklyBonus).put("strategy", strategy.json()).put("existingMirror",existingMirror.name)
        .put("boxes",boxes).put("boxCount",boxCount).put("mirrorSupply",mirrorSupply.json())
        .apply {floorConstraints?.let{put("floorConstraints",CruiseAdversity.json(it))}}

    /** Conservative reservation only: execution still checks the game's actual charge. */
    fun requiredModules(): Int = (if(daily) exp * 3 + thread * 2 + expSkip * 6 + threadSkip * 4 else 0) +
        (if(mirror) mirrorRuns.coerceAtLeast(1) * if(hard)18 else 5 else 0) +
        (if(mirror&&existingMirror==ExistingMirrorAction.Claim)18 else 0)
    fun unlimitedMirror() = mirror && mirrorRuns == 0 && !saveRewards
    fun moduleBudget(): Int = if(automaticModules && unlimitedMirror()) 1000 else if(automaticModules)requiredModules() else maxModules

    fun withRefillTarget(target: Int): CruisePlanSettings {
        require(target in 1..10)
        return copy(refillTarget=target, lunacyLimit=if(automaticLunacy)refillBudget(target) else lunacyLimit)
    }

    fun constraintTarget() = CruiseAdversity.target(hard, endFloor,
        floorConstraints?.let{CruiseAdversity.total(it,endFloor)}?:constraints)
    fun withFloorConstraints(floors:Map<Int,List<String>>?):CruisePlanSettings {
        floors?.let(CruiseAdversity::validate)
        val changed=copy(floorConstraints=floors)
        return changed.copy(constraints=changed.constraintTarget())
    }
    fun withMirrorFloors(hard: Boolean = this.hard, endFloor: Int = this.endFloor): CruisePlanSettings {
        val floor = endFloor.coerceIn(1, CruiseFloorThemes.maximum(hard))
        val changed=copy(hard=hard, endFloor=floor,
            hardFromFloor=if(hard||floor<2)0 else hardFromFloor.coerceAtMost(floor),
            constraints=constraints.coerceIn(0, CruiseAdversity.maximum(hard, floor)),
            weeklyBonus=weeklyBonus.coerceAtMost(if(hard)3 else 1),
            floorLimit=floorLimit.coerceAtMost(CruiseFloorThemes.maximum(hard)))
        return changed.copy(constraints=changed.constraintTarget())
    }

    val dailyAttempts:Int get()=exp+thread+expSkip+threadSkip

    fun plan(profileId: String? = null): AutomationPlan {
        // A shared mirror plan can carry an enabled but empty daily section. Ignore
        // only that empty leg; never invent a paid run or fall through to battle-only.
        require(exp in 0..99 && thread in 0..99 && expSkip in 0..99 && threadSkip in 0..99 &&
            (!daily || dailyAttempts>0 || mirror)) { "请设置采光次数" }
        require(expStage in 1..99 && threadStage in 1..99) { "请选择采光关卡" }
        require(expBatch in 0..1000 && threadBatch in 0..1000) { "请设置每批连续次数" }
        require(refillTarget in 1..10 && lunacyLimit in 0..10000 && (!refill || lunacyLimit > 0)) { "请设置狂气使用上限" }
        require(moduleCount in 1..99 && mirrorRuns in 0..99 && constraints in 0..MAX_CONSTRAINT_SCORE && maxModules in 0..1000)
        require(boxCount in 1..99)
        require(floorLimit in 0..CruiseFloorThemes.maximum(hard))
        require(endFloor in 1..CruiseFloorThemes.maximum(hard)) { "请选择结束层数" }
        require(!mirror || constraintTarget() <= CruiseAdversity.maximum(hard, endFloor)) {
            "完成 $endFloor 层最多可获得 ${CruiseAdversity.maximum(hard, endFloor)} 分制约，请调整目标"
        }
        require(weeklyBonus in 0..if(hard)3 else 1) { "每周加成次数无效" }
        require(moduleBudget() <= 1000) { "本次任务所需模块过多，请减少轮次" }
        // The Mirror step can loop until reset. Freeze the selected claims once, outside that loop.
        val claims = buildList {
            if (missions) add(AutomationStep(AutomationJob.ClaimMissions, 1))
            if (pass) add(AutomationStep(AutomationJob.ClaimPass, 1))
            if (mail) add(AutomationStep(AutomationJob.ClaimMail, 1))
        }
        val steps = buildList {
            // Resource preparation precedes the jobs that need it. Optional groups compose, never replace each other.
            if (boxes) add(AutomationStep(AutomationJob.RefillEnergy,boxCount,JSONObject().put("source","boxes")))
            if (refill) add(AutomationStep(AutomationJob.RefillEnergy, 1, JSONObject()
                .put("dailyTarget", refillTarget).put("maxLunacy", lunacyLimit)))
            val stock = if(unlimitedMirror()) requiredModules() else moduleBudget()
            if (modules && makeAllModules) add(AutomationStep(AutomationJob.MakeModules,1,JSONObject().put("makeAll",true)))
            else if (modules) add(AutomationStep(AutomationJob.MakeModules, if(fillModuleStock && stock>0)stock else moduleCount,
                JSONObject().put("targetStock",if(fillModuleStock)stock else 0)))
            if (daily && dailyAttempts>0) {
                if(expSkip>0)add(AutomationStep(AutomationJob.Experience,expSkip,JSONObject().put("stageNumber",expStage).put("skip",true)))
                if(threadSkip>0)add(AutomationStep(AutomationJob.Thread,threadSkip,JSONObject().put("stageNumber",threadStage).put("skip",true)))
                if (exp > 0) add(AutomationStep(AutomationJob.Experience, exp,
                    JSONObject().put("stageNumber",expStage).put("continuous",expContinuous).put("batchCount",expBatch)))
                if (thread > 0) add(AutomationStep(AutomationJob.Thread, thread,
                    JSONObject().put("stageNumber",threadStage).put("continuous",threadContinuous).put("batchCount",threadBatch)))
            }
            if (mirror && rewardsBeforeMirror) addAll(claims)
            if (mirror) add(AutomationStep(AutomationJob.Mirror, mirrorRuns.coerceAtLeast(1), JSONObject()
                .put("repeatUntilNoReward",unlimitedMirror())
                .put("useRemainingStock",unlimitedMirror()&&automaticModules)
                .put("hard", hard).apply{if(hardFromFloor!=0)put("hardFromFloor",hardFromFloor)}.put("constraints", constraintTarget()).put("saveRewards", saveRewards)
                .put("strategy", strategy.json()).put("floorLimit",floorLimit)
                .put("endFloor",endFloor).put("weeklyBonus",weeklyBonus).put("existingMirror",existingMirror.name)
                .put("supply",mirrorSupply.json())
                .apply{floorConstraints?.let{put("floorConstraints",CruiseAdversity.json(it))}}))
            if (!mirror || !rewardsBeforeMirror) addAll(claims)
            if (isBattleOnly()) add(AutomationStep(AutomationJob.Battle, 1))
        }
        require(steps.isNotEmpty()) { "请至少选择一项任务" }
        require(!mirror || !saveRewards || mirrorRuns == 1) { "保留镜像迷宫奖励时只能进行一轮" }
        return AutomationPlan(steps, AutomationBudget(moduleBudget(), if (refill) refillTarget else 0), profileId,battleOptions=battleOptions)
    }
    fun isBattleOnly() = battle && !daily && !refill && !boxes && !modules && !mirror && !missions && !pass && !mail
    fun summary(): String = runCatching { plan().steps.joinToString(" → ") {
        it.cruiseSummary()
    }}.getOrDefault("选择本次任务")

    companion object {
        // MD8 full adversity is 60 points across F10–14, independent of the 15-floor limit.
        const val MAX_CONSTRAINT_SCORE = 60
        // Game's displayed schedule: 26, 52, ... 260. Runtime still verifies the actual price.
        fun refillBudget(target: Int): Int { require(target in 1..10); return 26 * target * (target + 1) / 2 }
        fun load(context: Context): CruisePlanSettings = runCatching {
            parse(JSONObject(CruiseSettings(context).preferences.getString("next_plan", "{}")!!))
        }.getOrDefault(CruisePlanSettings())
        fun save(context: Context, value: CruisePlanSettings) {
            CruiseSettings(context).preferences.edit().putString("next_plan", value.json().toString()).apply()
        }
        fun parse(o: JSONObject) = CruisePlanSettings(
            daily=o.optBoolean("daily"), exp=o.optInt("exp",1).coerceIn(0,99), thread=o.optInt("thread",1).coerceIn(0,99),
            expStage=o.optInt("expStage",1).coerceIn(1,99),threadStage=o.optInt("threadStage",1).coerceIn(1,99),
            expContinuous=o.optBoolean("expContinuous"),threadContinuous=o.optBoolean("threadContinuous"),
            expBatch=o.optInt("expBatch").coerceIn(0,1000),threadBatch=o.optInt("threadBatch").coerceIn(0,1000),
            expSkip=o.optInt("expSkip").also{require(it in 0..99)},threadSkip=o.optInt("threadSkip").also{require(it in 0..99)},
            refill=o.optBoolean("refill"), refillTarget=o.optInt("refillTarget",1).coerceIn(1,10), lunacyLimit=o.optInt("lunacyLimit",26).coerceIn(0,10000),
            modules=o.optBoolean("modules"), moduleCount=o.optInt("moduleCount",1).coerceIn(1,99),
            mirror=o.optBoolean("mirror"), hard=o.optBoolean("hard",true), constraints=o.optInt("constraints",0).also {
                require(it in 0..MAX_CONSTRAINT_SCORE) { "目标制约分数超出支持范围" }
            }.let { CruiseAdversity.target(o.optBoolean("hard",true),o.optInt("endFloor",5),it) },
            mirrorRuns=o.optInt("mirrorRuns",1).coerceIn(0,99), saveRewards=o.optBoolean("saveRewards",true),
            missions=o.optBoolean("missions"), pass=o.optBoolean("pass"), mail=o.optBoolean("mail"),
            battle=o.optBoolean("battle",true), maxModules=o.optInt("maxModules",12).coerceIn(0,1000),
            automaticModules=o.optBoolean("automaticModules",o.optInt("maxModules",12)==12),
            makeAllModules=o.optBoolean("makeAllModules"),rewardsBeforeMirror=o.optBoolean("rewardsBeforeMirror"),
            fillModuleStock=o.optBoolean("fillModuleStock",true),floorLimit=o.optInt("floorLimit",0).coerceIn(0,CruiseFloorThemes.maximum(o.optBoolean("hard",true))),
            endFloor=o.optInt("endFloor",5).coerceIn(1,CruiseFloorThemes.maximum(o.optBoolean("hard",true))),
            weeklyBonus=o.optInt("weeklyBonus",0).coerceIn(0,if(o.optBoolean("hard",true))3 else 1),
            automaticLunacy=o.optBoolean("automaticLunacy",o.optInt("lunacyLimit",26)==26 || o.optInt("lunacyLimit")==refillBudget(o.optInt("refillTarget",1).coerceIn(1,10))),
            strategy=MirrorStrategy.parse(o.optJSONObject("strategy")),battleOptions=CruiseBattleOptions.parse(o.optJSONObject("battleOptions")),
            existingMirror=ExistingMirrorAction.parse(o.optString("existingMirror")),boxes=o.optBoolean("boxes"),boxCount=o.optInt("boxCount",1),
            mirrorSupply=CruiseSupplySettings.parse(o.optJSONObject("mirrorSupply")),
            floorConstraints=CruiseAdversity.read(o),hardFromFloor=CruiseDifficulty.from(o))
            .let { if(it.automaticLunacy)it.withRefillTarget(it.refillTarget) else it }
            .let {if(it.floorConstraints!=null)it.withFloorConstraints(it.floorConstraints) else it}

        fun fromAalc(profile: AutomationProfile): CruisePlanSettings {
            require(profile.kind == AalcImportKind.Configuration) { "请选择包含任务设置的 AALC 配置" }
            val c=profile.configuration
            val team=CruiseTeams.source(c,profile.kind)
            fun on(key:String)=c.opt(key).let { it==true || it is Number && it.toInt()!=0 }
            val floor=team.optInt("normal_to_hard_floor")
            val hard=on("hard_mirror") || floor==1
            return CruisePlanSettings(daily=on("daily_task"),exp=c.optInt("set_EXP_count",1).coerceIn(0,99),
                thread=c.optInt("set_thread_count",1).coerceIn(0,99),refill=on("buy_enkephalin"),
                refillTarget=c.optInt("set_lunacy_to_enkephalin",1).coerceIn(1,10),
                lunacyLimit=refillBudget(c.optInt("set_lunacy_to_enkephalin",1).coerceIn(1,10)),automaticLunacy=true,
                modules=!on("skip_enkephalin"),mirror=on("mirror"),hard=hard,
                hardFromFloor=if(!hard && floor in 2..5)floor else 0,
                mirrorRuns=if(on("save_rewards"))1 else c.optInt("set_mirror_count",1).coerceIn(1,99),
                saveRewards=on("save_rewards"),missions=on("get_reward")&&on("claim_mission_rewards"),
                pass=on("get_reward")&&on("claim_battle_pass_rewards"),mail=on("get_reward")&&on("claim_mail_rewards"),
                strategy=MirrorStrategy.fromAalc(team),battleOptions=CruiseBattleOptions.fromAalc(team))
        }
    }
}

internal fun AutomationStep.cruiseSummary():String = when(job) {
    AutomationJob.Battle -> "仅协助当前战斗 · 手动进关"
    AutomationJob.MakeModules -> when {
        options.optBoolean("makeAll") -> "制作模块 · 当前体力全部兑换"
        options.optInt("targetStock")>0 -> "补足模块 · 库存 $count 个"
        else -> "制作模块 · 最多 $count 个"
    }
    AutomationJob.RefillEnergy -> if(options.optString("source")=="boxes")"脑啡肽盒子 · $count 个" else job.title
    AutomationJob.Mirror -> "镜像迷宫 · " + (if(options.has("hardFromFloor"))"第 ${options.getInt("hardFromFloor")} 层转困难 · " else "") + "${options.optInt("endFloor",5)} 层 · " + if(options.optBoolean("repeatUntilNoReward"))"持续运行" else "$count 轮"
    AutomationJob.Experience,AutomationJob.Thread ->
        "${job.title} · 第 ${options.optInt("stageNumber",1)} 关 · $count 次" +
            if(options.optBoolean("skip"))" · 跳过战斗" else if(options.optBoolean("continuous"))" · 连续运行" else ""
    else -> job.title + if(count>1)" ×$count" else ""
}
