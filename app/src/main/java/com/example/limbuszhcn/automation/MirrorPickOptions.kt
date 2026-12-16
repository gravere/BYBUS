package com.example.limbuszhcn.automation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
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
@Composable internal fun MirrorPickOptions(value:MirrorStrategy,editable:Boolean,maxFloor:Int,change:(MirrorStrategy)->Unit) {
    val picks=value.picks
    fun update(p:MirrorPicks)=change(value.copy(picks=p))
    DetailDisclosure("分层商店") {
        Text("每层只执行已选项目。购买包含刷新，其他包含恢复、出售和换技能。仍遵循商店总开关、预算和跳过楼层。",
            style=MaterialTheme.typography.bodyMedium,color=C.Muted)
        var floor by rememberSaveable(maxFloor){mutableIntStateOf(1)}
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            FilledTonalButton({update(picks.copy(shops=MirrorPicks.staged))},enabled=editable){Text("前两层买 · 三四层合成强化")}
            OutlinedButton({update(picks.copy(shops=emptyMap()))},enabled=editable){Text("全部跟随")}
        }
        LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
            items((1..maxFloor).toList()){i->
                FilterChip(floor==i,{floor=i},label={Text("第 $i 层"+if(i in picks.shops)" ·" else "")})
            }
        }
        val mask=picks.mask(floor)
        val actions=listOf(MirrorPicks.BUY to "购买",MirrorPicks.FUSE to "合成",MirrorPicks.ENHANCE to "强化",MirrorPicks.OTHER to "其他")
        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            actions.forEach{(bit,name)->FilterChip(mask and bit!=0,{update(picks.set(floor,mask xor bit))},enabled=editable,label={Text(name)})}
        }
        val inactive=actions.filter{(bit,_)->mask and bit!=0&&when(bit){
            MirrorPicks.BUY->!value.buy
            MirrorPicks.FUSE->value.fusion==FusionPolicy.Off&&value.fusionGoals.isEmpty()
            MirrorPicks.ENHANCE->!value.shop.enhance
            else->false
        }}
        if(inactive.isNotEmpty())Text("总设置未开启  "+inactive.joinToString("、"){it.second},style=MaterialTheme.typography.bodyMedium,color=C.Muted)
        Surface(shape=MaterialTheme.shapes.large,color=C.AccentSoft) {
            Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                val rules=picks.shops.toSortedMap().filterKeys{it<=maxFloor}
                if(rules.isEmpty())Text("全部楼层跟随总设置",color=C.OnAccentSoft)
                rules.forEach{(i,bits)->Text("第 $i 层    "+actions.filter{bits and it.first!=0}.joinToString(" · "){it.second}.ifEmpty{"跳过商店"},
                    style=MaterialTheme.typography.labelLarge,color=C.OnAccentSoft)}
            }
        }
    }
    DetailDisclosure("饰品与关底苦难") {
        Text("按点选先后排序，再点一次移除。留空沿用原规则。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
        val systems=MirrorSystem.entries.filterNot{it==MirrorSystem.Any}
        RankedChips("开局体系",systems,picks.opening,editable,{it.title}){update(picks.copy(opening=it))}
        Text("优先于队伍的单一开局体系。仍按队伍指定的格子顺序选取。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
        HorizontalDivider()
        RankedChips("途中饰品",systems,picks.gifts,editable,{it.title}){update(picks.copy(gifts=it))}
        HorizontalDivider()
        RankedChips("优先接受的敌方强化",Hardship.entries,picks.hardships,editable,{it.title}){update(picks.copy(hardships=it))}
        Text("关底先按苦难顺序，再看指定饰品和体系，同档选风险较低的组合。复合苦难也会匹配。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
    }
    DetailDisclosure("重试仍失败时") {
        ToggleOption("放弃奖励重新开局",picks.restartLimit>0,editable){update(picks.copy(restartLimit=if(it)1 else 0))}
        if(picks.restartLimit>0){
            CountOption("每轮最多重开",picks.restartLimit,1..10,editable){update(picks.copy(restartLimit=it))}
            Text("同一场重试一次仍失败，结束探索且不领奖。新局重新计算星芒额度，重开用完后保留现场。",color=C.Error,style=MaterialTheme.typography.bodyMedium)
        } else Text("同一场重试一次仍失败时，暂停并保留探索。",color=C.Muted,style=MaterialTheme.typography.bodyMedium)
    }
}

@Composable internal fun ThemeBudget(value:MirrorStrategy,change:(MirrorStrategy)->Unit) {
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
        CountOption("每局主题观测上限",picks.packBudget,1..100000,true){change(value.copy(picks=picks.copy(packBudget=it)))}
        if(picks.packPerFloor>0)Text("每层最多 ${picks.packPerFloor} 星芒。",color=C.Accent)
        Text("本层候选和通用备选都没出现时，观测最高顺位卡包。星芒或额度不足时，从当前卡包中随机选一个。此额度独立于饰品观测。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
    }
}
