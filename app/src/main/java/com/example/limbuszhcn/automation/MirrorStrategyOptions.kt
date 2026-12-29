package com.example.limbuszhcn.automation

import com.example.limbuszhcn.guideTarget

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.DetailDisclosure

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun MirrorStrategyOptions(value:MirrorStrategy,editable:Boolean,identities:List<Int> = emptyList(),openEvents:()->Unit,onChange:(MirrorStrategy)->Unit) {
    Text("队伍体系",Modifier.guideTarget("队伍体系"),style=MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        MirrorSystem.entries.filterNot{it==MirrorSystem.Any}.forEach { system->FilterChip(system in value.selectedSystems,{onChange(value.withSystem(system))},
            enabled=editable,label={Text(system.title)}) }
    }
    ToggleOption("无法参战时使用队内替补",value.useAvailableSubstitutes,editable){onChange(value.copy(useAvailableSubstitutes=it))}
    var observationPicker by remember { mutableStateOf(false) }
    OutlinedButton({observationPicker=true},enabled=editable,modifier=Modifier.fillMaxWidth()) {
        Text("饰品观测",Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
        Text(if(value.skipGiftObservation)"关闭" else if(value.observedGifts.isEmpty())"沿用游戏" else "已选 ${value.observedGifts.size} 件",style=MaterialTheme.typography.bodyMedium)
    }
    if(observationPicker)CruiseObservationPicker(value,{observationPicker=false},onChange)
    var catalogPicker by remember{mutableStateOf(false)}
    OutlinedButton({catalogPicker=true},Modifier.fillMaxWidth()){
        Text("镜像迷宫饰品图鉴",Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
    }
    if(catalogPicker)CruiseFusionGoalPicker(emptyList(),{catalogPicker=false},catalogOnly=true){}
    CruiseGiftLockOption(value.protectedGifts,editable){onChange(value.copy(protectedGifts=it))}
    DetailDisclosure("路线与主题卡包") {
        Text("路线偏好",style=MaterialTheme.typography.labelLarge)
        val routes=listOf(CruiseRoute.Short,CruiseRoute.Events,CruiseRoute.Battle)
        CruiseSegments(routes.map{it.title},routes.indexOf(value.travelMode),editable) {
            onChange(value.routing(routes[it],shop=false))
        }
        Text(when(value.travelMode){
            CruiseRoute.Events->"优先经过更多事件，数量相同时避开高风险战斗。"
            CruiseRoute.Battle->"优先普通战斗，避开高风险战斗。"
            else->"优先减少战斗场次，再选风险低、节点少的路线。"
        },style=MaterialTheme.typography.bodyMedium)
        HorizontalDivider()
        Text("主题卡包",Modifier.guideTarget("主题卡包"),style=MaterialTheme.typography.labelLarge)
        if(value.themeRules.isNotEmpty()||value.themeWeights.isNotEmpty()||value.floorThemes.isNotEmpty()) {
            CountOption("每层最多刷新卡包",value.themeRefreshLimit,0..99,editable){onChange(value.copy(themeRefreshLimit=it))}
            if(value.themeRules.isNotEmpty()||value.themeWeights.isNotEmpty())Text("已导入 ${value.themeRules.size+value.themeWeights.size} 条卡包优先级",style=MaterialTheme.typography.bodyMedium)
        } else if(value.floorThemes.isEmpty())Text("未指定卡包时，沿用通用规则。",style=MaterialTheme.typography.bodyMedium)
        if(value.floorThemes.isNotEmpty())Text("已设置 ${value.floorThemes.size} 组逐层卡包",style=MaterialTheme.typography.bodyMedium)
        CruisePackEventOption(value,editable,openEvents)
    }
    DetailDisclosure("开局恩惠") {
        ToggleOption("开局暂停，手动选择",value.manualStartBuffs,editable){onChange(value.copy(manualStartBuffs=it))}
        if(!value.manualStartBuffs) {
            ToggleOption("剩余星光兑换经费",value.convertRemainingPoints,editable){onChange(value.copy(convertRemainingPoints=it))}
            Text("星芒补差",Modifier.guideTarget("星芒补差"),style=MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                FilterChip(!value.spendStartStarlight,{onChange(value.copy(spendStartStarlight=false))},
                    enabled=editable,label={Text("不消耗库存星芒")})
                FilterChip(value.spendStartStarlight,{onChange(value.copy(spendStartStarlight=true))},
                    enabled=editable,label={Text("消耗库存星芒")})
            }
            Text(if(value.spendStartStarlight)"只扣实际差额，不受编队免费点数限制。" else
                "只用本局编队的免费点数，超出时由 BYBUS 提醒。",style=MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                CruiseStartBuffs.names.forEach{(id,name)->
                    val at=value.startBuffs.indexOf(id)
                    FilterChip(at>=0,{onChange(value.toggleStartBuff(id))},
                        enabled=editable,label={Text(if(at>=0)"${at+1} $name" else name)})
                }
            }
            value.startBuffs.forEach { id ->
                val current=value.startBuffLevels[id]?:1
                if(id==109) {
                    var choosing by remember { mutableStateOf(false) }
                    FilledTonalButton({choosing=true},Modifier.fillMaxWidth(),enabled=editable,shape=MaterialTheme.shapes.large) {
                        CruiseGlyph(CruiseIcon.Rewards)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("全面的可能性",style=MaterialTheme.typography.titleSmall)
                            Text("第一层随机三级饰品 · $current 件",style=MaterialTheme.typography.bodySmall)
                        }
                        Text(if(value.possibilityGifts.isEmpty())"设置优先级" else "已排 ${value.possibilityGifts.size} 件",style=MaterialTheme.typography.labelLarge)
                    }
                    if(choosing)PossibilityGiftPicker(value,{choosing=false},onChange)
                } else Text(CruiseStartBuffs.names.getValue(id),style=MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    listOf("基础","强化 +","强化 ++").forEachIndexed { index,label ->
                        FilterChip(current==index+1,{onChange(value.withStartBuffLevel(id,index+1))},
                            enabled=editable,label={Text(label)})
                    }
                }
            }
        }
    }
    DetailDisclosure("商店购买") {
        ToggleOption("购买体系饰品",value.buy,editable){onChange(value.copy(buy=it))}
        if(value.buy) {
            ToggleOption("四阶前优先购买三级素材",value.shop.buyFusionMaterials,editable){
                onChange(value.copy(shop=value.shop.copy(buyFusionMaterials=it)))
            }
            if(value.shop.buyFusionMaterials) Text("没有四阶饰品时，先买可合成的三级饰品，不限体系。仍遵守购买次数、花费上限和保留费用。",style=MaterialTheme.typography.bodyMedium)
            var purchasePicker by remember {mutableStateOf(false)}
            OutlinedButton({purchasePicker=true},Modifier.fillMaxWidth(),enabled=editable) {
                Text("购买优先级",Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
                Text(if(value.purchasePriority.isEmpty())"按体系选择" else "${value.purchasePriority.size} 件",style=MaterialTheme.typography.bodyMedium)
            }
            if(purchasePicker)CruiseEnhancementPicker(
                CruiseShopOptions(enhancements=value.purchasePriority.map{CruiseGiftEnhancement(it,1)}),
                {purchasePicker=false},purchaseMode=true){onChange(value.copy(purchasePriority=it.enhancements.map{r->r.gift}))}
            NumberOption("至少保留费用",value.reserve,0..100000,editable){onChange(value.copy(reserve=it))}
            NumberOption("每家商店支出上限",value.spendLimit,0..100000,editable){onChange(value.copy(spendLimit=it))}
            CountOption("每家最多购买",value.maxPurchases,0..30,editable){onChange(value.copy(maxPurchases=it))}
        }
    }
    DetailDisclosure("饰品合成") {
        var goalPicker by remember{mutableStateOf(false)}
        OutlinedButton({goalPicker=true},Modifier.fillMaxWidth(),enabled=editable){Text("目标合成",Modifier.weight(1f));Text(if(value.fusionGoals.isEmpty())"未设置" else "${value.fusionGoals.size} 件")}
        if(goalPicker)CruiseFusionGoalPicker(value.fusionGoals,{goalPicker=false}){onChange(value.copy(fusionGoals=it))}
        if(value.fusionGoals.isEmpty())FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            FusionPolicy.entries.forEach { policy->FilterChip(value.fusion==policy,{onChange(value.copy(fusion=policy))},
                enabled=editable,label={Text(policy.title)}) }
        }
        if(value.fusion!=FusionPolicy.Off||value.fusionGoals.isNotEmpty()) {
            if(value.fusionGoals.isEmpty())CountOption("每家最多合成",value.maxFusions,0..20,editable){onChange(value.copy(maxFusions=it))}
            if(value.fusion!=FusionPolicy.Fixed || value.fusionGoals.isNotEmpty()) {
                ToggleOption("保守合成 · 只用三件",value.fusionTriplesOnly,editable){
                    onChange(value.copy(fusionTriplesOnly=it))}
                Text(if(value.fusionTriplesOnly)"凑不齐三件就保留材料。固定配方按游戏要求。"
                    else "优先三件。凑不齐时允许两件随机合成，成功率可能更低。",style=MaterialTheme.typography.bodyMedium)
            }
            ToggleOption("消耗星芒提高合成概率",value.fusionStars>0,editable){
                onChange(value.copy(fusionStars=if(it)20 else 0))}
            if(value.fusionStars>0) {
                CountOption("每局合成星芒上限",value.fusionStars,1..1000,editable){onChange(value.copy(fusionStars=it))}
                Text("仅在随机合成可提升概率且报价在额度内时启用。固定配方和超出额度的合成不花星芒。",
                    style=MaterialTheme.typography.bodyMedium)
            }
            ToggleOption("保留强化过的饰品",value.protectUpgraded,editable){onChange(value.copy(protectUpgraded=it))}
        }
    }
    DetailDisclosure("商店强化与整理") {
        val shop=value.shop
        ToggleOption("商店恢复与复活",shop.heal,editable){onChange(value.copy(shop=shop.copy(heal=it)))}
        ToggleOption("饰品强化",shop.enhance,editable){onChange(value.copy(shop=shop.copy(enhance=it)))}
        if(shop.enhance) {
            FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                FilterChip(!shop.onlySelectedEnhancements,{onChange(value.copy(shop=shop.copy(onlySelectedEnhancements=false)))},enabled=editable,label={Text("体系饰品")})
                FilterChip(shop.onlySelectedEnhancements,{onChange(value.copy(shop=shop.copy(onlySelectedEnhancements=true)))},enabled=editable,label={Text("仅指定饰品")})
            }
            if(!shop.onlySelectedEnhancements)CountOption("默认强化到",shop.targetLevel,1..2,editable){onChange(value.copy(shop=shop.copy(targetLevel=it)))}
            var enhancementPicker by remember{mutableStateOf(false)}
            OutlinedButton({enhancementPicker=true},Modifier.fillMaxWidth(),enabled=editable) {
                Text("逐件强化",Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
                Text(if(shop.enhancements.isEmpty())"未设置" else "${shop.enhancements.size} 项",style=MaterialTheme.typography.bodyMedium)
            }
            if(enhancementPicker)CruiseEnhancementPicker(shop,{enhancementPicker=false}){onChange(value.copy(shop=it))}
            CountOption("每家最多强化",shop.maxEnhancements,1..30,editable){onChange(value.copy(shop=shop.copy(maxEnhancements=it)))}
        }
        ToggleOption("出售闲置饰品",shop.sellSpare,editable){onChange(value.copy(shop=shop.copy(sellSpare=it)))}
        if(shop.sellSpare) {
            if(value.guide==MirrorGuide.Rabbit) {
                Text("兔子洞只在经费不足时出售多余材料，优先保留合成所需的饰品。",style=MaterialTheme.typography.bodySmall)
            } else {
                Text(if(value.selectedSystems.isEmpty())"请先选择队伍体系，未选时不会自动出售。" else
                    "只卖所选体系之外的饰品。已强化、锁定、指定保留和合成目标都不会出售。",style=MaterialTheme.typography.bodySmall)
                Text("最高出售阶级",style=MaterialTheme.typography.labelLarge)
                CruiseSegments(listOf("Ⅱ 阶","Ⅲ 阶","Ⅳ 阶"),shop.sellTierLimit-2,editable) {
                    onChange(value.copy(shop=shop.copy(sellTierLimit=it+2)))
                }
                ToggleOption("也出售无体系饰品",shop.sellKeywordless,editable){onChange(value.copy(shop=shop.copy(sellKeywordless=it)))}
                if(value.fusionGoals.isNotEmpty())Text(if(shop.customSale())"合成目标全部持有后才会出售。" else
                    "当前沿用保守规则，设置了合成目标时暂停出售。",style=MaterialTheme.typography.bodySmall)
            }
            CountOption("每家最多出售",shop.maxSales,1..30,editable){onChange(value.copy(shop=shop.copy(maxSales=it)))}
        }
        if(shop.heal||shop.enhance||shop.sellSpare||shop.skillExchange!=SkillExchange.Off||shop.refreshLimit+shop.keywordRefreshLimit>0) {
            NumberOption("至少保留费用",value.reserve,0..100000,editable){onChange(value.copy(reserve=it))}
            NumberOption("每家商店总支出上限",value.spendLimit,0..100000,editable){onChange(value.copy(spendLimit=it))}
        }
        CountOption("普通刷新上限",shop.refreshLimit,0..20,editable){onChange(value.copy(shop=shop.copy(refreshLimit=it)))}
        CountOption("关键词刷新上限",shop.keywordRefreshLimit,0..20,editable){onChange(value.copy(shop=shop.copy(keywordRefreshLimit=it)))}
        if(shop.refreshLimit+shop.keywordRefreshLimit>0)ToggleOption("仅免费刷新",shop.freeRefreshOnly,editable){onChange(value.copy(shop=shop.copy(freeRefreshOnly=it)))}
    }
    DetailDisclosure("商店技能替换") {
        com.example.limbuszhcn.GuideButton("shop-skills")
        SkillExchangeSettings(value,editable,identities,onChange)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun SkillExchangeSettings(value:MirrorStrategy,editable:Boolean,identities:List<Int>,onChange:(MirrorStrategy)->Unit) {
    val shop=value.shop
    FlowRow(Modifier.guideTarget("允许换技档位"),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        SkillExchange.entries.forEach {mode->FilterChip(shop.skillExchange==mode,{onChange(value.copy(shop=shop.copy(skillExchange=mode)))},enabled=editable,label={Text(mode.title)})}
    }
    if(shop.skillExchange!=SkillExchange.Off) {
        CruiseSkillTargetsOptions(shop,identities,editable){onChange(value.copy(shop=it))}
        CountOption("每家最多替换",shop.maxExchanges,1..30,editable){onChange(value.copy(shop=shop.copy(maxExchanges=it)))}
    }
}
