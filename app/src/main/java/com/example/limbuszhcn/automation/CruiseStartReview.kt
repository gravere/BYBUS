package com.example.limbuszhcn.automation

/** Both the app and in-game review show identical ceilings and destructive choices. */
internal data class CruiseReviewLine(val label:String, val value:String?=null, val warning:Boolean=false)

internal fun cruiseResourceReview(plan:CruisePlanSettings,openingWarning:String?,settlementLimit:Int):List<CruiseReviewLine> = buildList {
    fun row(label:String,value:String,warning:Boolean=false){add(CruiseReviewLine(label,value,warning))}
    fun note(text:String,warning:Boolean=false){add(CruiseReviewLine(text,warning=warning))}
    if (plan.refill) {
        row("狂气上限", "${plan.lunacyLimit}", warning = true)
        row("今日兑换上限", "${plan.refillTarget} 次")
    }
    if(plan.boxes)row("启动时使用盒子","${plan.boxCount} 个",true)
    if(plan.modules && plan.makeAllModules)row("制作模块","用完当前可兑换的体力",true)
    if (plan.daily || plan.mirror) row(if(plan.automaticModules)"预计消耗模块" else "模块使用上限",
        if (plan.unlimitedMirror() && plan.automaticModules) "补给不足即停" else if(plan.automaticModules)"最多 ${plan.moduleBudget()} 个" else "${plan.moduleBudget()} 个")
    if(plan.mirror&&!plan.saveRewards) {
        val supply=plan.mirrorSupply
        if(supply.boxes)row("循环补给 · 盒子",if(supply.boxLimit==0)"不限" else "最多 ${supply.boxLimit} 个",true)
        if(supply.lunacy)row("循环补给 · 狂气",if(supply.refillLimit==0)"不限次数" else "最多 ${supply.refillLimit} 次",true)
    }
    if(plan.mirror) {
        if(plan.strategy.fusionStars>0)row("合成提概率","每局最多 ${plan.strategy.fusionStars} 星芒",true)
        val picks=plan.strategy.picks
        if(picks.packBudget>0)row(if(picks.line2Only)"第五层补选 2 号线" else "卡包观测",
            if(picks.packPerFloor>0)"每层 ≤ ${picks.packPerFloor} · 每局 ≤ ${picks.packBudget} 星芒"
            else "最多 ${picks.packBudget} 星芒",true)
        if(picks.packBudget>0 && picks.skipPackFloors.isNotEmpty())
            row("跳过观测","第 "+picks.skipPackFloors.sorted().joinToString("、")+" 层")
        if(plan.strategy.buy && plan.strategy.shop.buyFusionMaterials)
            row("四阶前","优先购买可合成的三级饰品")
        if(picks.restartLimit>0) {
            row("重试仍失败","不领奖，最多重开 ${picks.restartLimit} 次",true)
            note("重开会放弃本局奖励。饰品和主题观测额度按新局重新计算。")
        }
    }
    if(plan.mirror)plan.strategy.guide?.let{guide->
        row("镜牢专用策略",guide.title)
        if(guide==MirrorGuide.Rabbit)row("连续战",if(plan.strategy.rabbitReserve)"后备增援" else "仅兔浮")
        if((plan.strategy.guideBattle?:guide.battle()).hasSoloUnstable())
            note("仅单人允许不稳定超频，可能透支罪孽资源。")
    }
    if(plan.mirror && !plan.strategy.skipGiftObservation && plan.strategy.observedGifts.isNotEmpty())
        row("每轮饰品观测","最多 ${plan.strategy.observationBudget} 星芒",true)
    if (plan.mirror) row("镜像迷宫奖励", if (plan.saveRewards)
        if(plan.endFloor%5!=0)"保留探索，不结算" else "保留，不结算"
        else if(plan.endFloor%5!=0)"第 ${plan.endFloor} 层后提前结算" else "通关后领取")
    if (plan.mirror&&!plan.strategy.manualStartBuffs) {
        val spend=plan.strategy.spendStartStarlight
        row("开局星芒补差",if(spend)"消耗库存星芒（仅补差额）" else "不消耗库存星芒",spend)
        if(!spend)note(openingWarning ?: "按本局编队的免费星芒选恩惠。若点数不够，BYBUS 会在开局提醒，不扣库存。",openingWarning!=null)
    }
    if(settlementLimit>0 && plan.mirror && (!plan.saveRewards || plan.existingMirror==ExistingMirrorAction.Claim))
        row("本次领奖", "最多扣 $settlementLimit 星芒",true)
    if (plan.mirror) row("已有探索",plan.existingMirror.title,plan.existingMirror==ExistingMirrorAction.Discard)
    if (plan.mirror && !plan.saveRewards) row("每周加成",
        if (plan.weeklyBonus == 0) "不使用" else "每轮 ${plan.weeklyBonus} 次")
}
