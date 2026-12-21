package com.example.limbuszhcn.automation

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.DetailDisclosure
import com.example.limbuszhcn.ui.theme.LauncherColors as C

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun <T> RankedChips(title:String,choices:List<T>,selected:List<T>,editable:Boolean,
    label:(T)->String,change:(List<T>)->Unit) {
    Text(title,style=MaterialTheme.typography.titleSmall)
    if(selected.isNotEmpty())Text(selected.joinToString("  →  ",transform=label),
        style=MaterialTheme.typography.labelLarge,color=C.Accent)
    FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        choices.forEach { choice->
            val rank=selected.indexOf(choice)
            FilterChip(rank>=0,{change(if(rank<0)selected+choice else selected-choice)},enabled=editable,
                label={Text(if(rank<0)label(choice) else "${rank+1}  ${label(choice)}")})
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun MirrorPickOptions(value:MirrorStrategy,editable:Boolean,maxFloor:Int,
    teamSkips:Set<Int>,openShop:()->Unit,change:(MirrorStrategy)->Unit) {
    val picks=value.picks
    fun update(p:MirrorPicks)=change(value.copy(picks=p))
    FloorShopOverview(value,editable,maxFloor,teamSkips,openShop)
    DetailDisclosure("饰品与关底苦难") {
        Text("按点选先后排序，再点一次移除。留空沿用原规则。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
        val systems=MirrorSystem.entries.filterNot{it==MirrorSystem.Any}
        RankedChips("开局体系",systems,picks.opening,editable,{it.title}){update(picks.copy(opening=it))}
        Text("优先于队伍的单一开局体系。仍按队伍指定的格子顺序选取。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
        HorizontalDivider()
        RankedChips("途中饰品",systems,picks.gifts,editable,{it.title}){update(picks.copy(gifts=it))}
        HorizontalDivider()
        RankedChips("优先接受的敌方强化",Hardship.entries,picks.hardships,editable,{it.title}){update(picks.copy(hardships=it))}
        HorizontalDivider()
        ToggleOption("关底优先高阶饰品",picks.highTierAtFloorEnd,editable){
            update(picks.copy(highTierAtFloorEnd=it))
        }
        Text(if(picks.highTierAtFloorEnd)"每层关底先选已知阶数最高的饰品。同阶或阶数都未知时，沿用原有规则。"
            else "关底按苦难、指定饰品和体系选择。同档优先低风险组合。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
    }
    DetailDisclosure("重试仍失败时") {
        ToggleOption("放弃奖励重新开局",picks.restartLimit>0,editable){update(picks.copy(restartLimit=if(it)1 else 0))}
        if(picks.restartLimit>0){
            CountOption("每轮最多重开",picks.restartLimit,1..10,editable){update(picks.copy(restartLimit=it))}
            Text("同一场重试一次仍失败，结束探索且不领奖。新局重新计算星芒额度，重开用完后保留现场。",color=C.Error,style=MaterialTheme.typography.bodyMedium)
        } else Text("同一场重试一次仍失败时，暂停并保留探索。",color=C.Muted,style=MaterialTheme.typography.bodyMedium)
    }
}

@Composable internal fun ThemeBudget(value:MirrorStrategy,floor:Int?,change:(MirrorStrategy)->Unit) {
    val picks=value.picks
    if(picks.line2Only) {
        ToggleOption("第五层补选 2 号线",true,true){
            change(value.copy(picks=picks.copy(packBudget=0,line2Only=false)))
        }
        Text("仅在困难第五层免费刷新用完时观测 2 号线，最多 20 星芒。关闭后可改用普通观测。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
        return
    }
    ToggleOption("启用卡包观测",picks.packBudget>0,true){
        change(value.copy(picks=picks.copy(packBudget=if(it)100 else 0)))
    }
    if(picks.packBudget>0) {
        if(floor!=null) {
            ToggleOption("允许第 $floor 层观测",picks.allowsObservation(floor),true){ enabled ->
                val skipped=if(enabled)picks.skipPackFloors-floor else picks.skipPackFloors+floor
                change(value.copy(picks=picks.copy(skipPackFloors=skipped)))
            }
        }
        if(picks.skipPackFloors.isNotEmpty()) Text(
            "第 "+picks.skipPackFloors.sorted().joinToString("、")+" 层只刷新和选包，不花星芒观测。",
            style=MaterialTheme.typography.bodyMedium,color=C.Muted)
        CountOption("每局主题观测上限",picks.packBudget,1..100000,true){change(value.copy(picks=picks.copy(packBudget=it)))}
        if(picks.packPerFloor>0)Text("每层最多 ${picks.packPerFloor} 星芒。",color=C.Accent)
        Text("仅在允许观测的楼层，候选和通用备选都没出现时才观测最高顺位卡包。星芒或额度不足时，从当前卡包中随机选一个。此额度独立于饰品观测。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
    }
}
