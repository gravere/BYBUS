package com.example.limbuszhcn.automation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C

@Composable internal fun SmartOptions(value:CruiseBattleOptions,members:List<FormationMember>,
                                     editable:Boolean=true,onChange:(CruiseBattleOptions)->Unit) {
    var show by remember{mutableStateOf(false)}
    val saved=value.smart
    OutlinedButton({show=true},Modifier.fillMaxWidth(),enabled=editable) {
        Text("战斗领航",Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
        Text(if(!saved.enabled)"未启用" else "已开启 · ${saved.rules.count{it.enabled}} 条")
    }
    if(!show)return
    var draft by remember{mutableStateOf(saved)}
    var index by remember{mutableIntStateOf(-1)}
    var editing by remember{mutableStateOf<SmartRule?>(null)}
    val list=rememberLazyListState()
    fun back(){if(editing!=null)editing=null else show=false}
    CruiseFullScreenDialog(::back) {
        Surface(Modifier.fillMaxSize(),color=C.Background,contentColor=C.Ink) {
            Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(),contentAlignment=Alignment.TopCenter) {
                Column(Modifier.widthIn(max=840.dp).fillMaxSize()) {
                    val edit=editing
                    Box(Modifier.padding(horizontal=20.dp)){
                        CruiseHeader(if(edit==null)"战斗领航" else "选招规则",::back) {
                            TextButton({
                                if(edit!=null) {
                                    val rules=draft.rules.toMutableList()
                                    if(index<0)rules.add(0,edit) else rules[index]=edit
                                    draft=draft.copy(rules=rules)
                                    editing=null
                                } else {onChange(value.copy(smart=draft));show=false}
                            }){
                                Text(if(edit!=null)"保存规则" else "完成")
                            }
                        }
                    }
                    if(edit!=null)SmartRuleForm(edit,members){editing=it}
                    else LazyColumn(state=list,contentPadding=PaddingValues(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                        item{CruisePanel {
                            ToggleOption("每回合自动选招并开战",draft.enabled,true){draft=draft.copy(enabled=it)}
                            Text("按上场人格、来袭技能和手牌自动搭配策略。每个行动槽从上到下匹配，找不到可用动作时沿用游戏选招。",color=C.Muted,style=MaterialTheme.typography.bodyMedium)
                        }}
                        item{Row(verticalAlignment=Alignment.CenterVertically){
                            Text("规则顺序",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                            TextButton({index=-1;editing=SmartRule()},enabled=draft.rules.size<64){Text("＋ 添加规则")}
                        }}
                        items(draft.rules.withIndex().toList()){(i,r)->CruisePanel {
                            val preset=standardRules.firstOrNull{it.family==r.family}
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                if(r.identity!=0)TeamPortrait(r.identity,Modifier.size(44.dp))
                                Column(Modifier.weight(1f).clickable{index=i;editing=r}) {
                                    val title=if(preset==null)(if(r.identity==0)"全队" else CruiseSinners.names[r.identity/100-101])+" · "+r.move.title else r.family.title
                                    Text("${i+1}   $title",style=MaterialTheme.typography.titleSmall)
                                    Text(if(preset==null)"回合 ${r.from}–${r.to}  ·  "+r.target.title else r.family.tip,
                                        style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                                }
                                Switch(r.enabled,{on->draft=draft.copy(rules=draft.rules.toMutableList().apply{set(i,r.copy(enabled=on))})})
                            }
                            Row(verticalAlignment=Alignment.CenterVertically){
                                fun move(to:Int){draft=draft.copy(rules=draft.rules.toMutableList().apply{add(to,removeAt(i))})}
                                TextButton({move(i-1)},enabled=i>0){Text("上移")}
                                TextButton({move(i+1)},enabled=i<draft.rules.lastIndex){Text("下移")}
                                Spacer(Modifier.weight(1f))
                                if(preset==null)TextButton({draft=draft.copy(rules=draft.rules.filterIndexed{j,_->j!=i})}){Text("删除")}
                                else if(preset!=r)TextButton({draft=draft.copy(rules=draft.rules.toMutableList().apply{set(i,preset)})}){Text("还原")}
                                TextButton({index=i;editing=r}){Text("微调")}
                            }
                        }}
                    }
                }
            }
        }
    }
}

@Composable private fun SmartRuleForm(r:SmartRule,members:List<FormationMember>,update:(SmartRule)->Unit) {
    LazyColumn(contentPadding=PaddingValues(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        val rabbit=r.family==SmartFamily.Rabbit
        if(r.family!=SmartFamily.Personal)item{CruisePanel {
            Text(r.family.title,style=MaterialTheme.typography.titleMedium)
            Text(r.family.tip,color=C.Muted)
            when(r.family) {
                SmartFamily.Rabbit->{
                    CountOption("空洞最多使用",r.limit,1..12,true){update(r.copy(limit=it))}
                    CountOption("释放后保留理智",r.threshold,0..45,true){update(r.copy(threshold=it))}
                }
                SmartFamily.Middle->{
                    CountOption("完全共鸣点数",r.threshold,3..12,true){update(r.copy(threshold=it))}
                    CountOption("每人最多反击槽位",r.limit,1..12,true){update(r.copy(limit=it))}
                }
                SmartFamily.Index,SmartFamily.Clash->{
                    if(r.family==SmartFamily.Index)ToggleOption("优先解放技能",r.release,true){update(r.copy(release=it))}
                    CountOption("拼点胜率门槛 %",r.threshold,0..100,true){update(r.copy(threshold=it))}
                }
                SmartFamily.Spider->{
                    CountOption("断缘至少",r.threshold,1..99,true){update(r.copy(threshold=it))}
                    CountOption("每人最多反击槽位",r.limit,1..12,true){update(r.copy(limit=it))}
                }
                SmartFamily.Solo->CountOption("开局闪避回合",r.threshold,0..12,true){update(r.copy(threshold=it))}
                SmartFamily.Hunt->CountOption("乘骑后理智至少",r.threshold,0..45,true){update(r.copy(threshold=it))}
                else->Unit
            }
        }}
        if(!rabbit)item{CruisePanel {
            Text("适用人格",style=MaterialTheme.typography.titleSmall)
            LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                item{FilterChip(r.identity==0,{update(r.copy(identity=0))},{Text("全队")})}
                items((members.map{it.identity}+r.identity).filter{it>0}.distinct()){id->
                    Column(horizontalAlignment=Alignment.CenterHorizontally,modifier=Modifier.clickable{update(r.copy(identity=id))}) {
                        TeamPortrait(id,Modifier.size(64.dp))
                        Text((if(r.identity==id)"✓ " else "")+CruiseSinners.names[id/100-101],
                            color=if(r.identity==id)C.Accent else C.Ink)
                    }
                }
            }
            val moves=SmartMove.values().filter{it!=SmartMove.Adaptive||r.family!=SmartFamily.Personal}
            ChoiceChips("优先动作",moves.map{it.title},moves.indexOf(r.move)){
                val move=moves[it]
                update(r.copy(move=move,color=if(move==SmartMove.Affinity&&r.color==0)7 else r.color))
            }
            ChoiceChips("集中战斗目标",SmartTarget.values().map{it.title},r.target.ordinal){
                update(r.copy(target=SmartTarget.values()[it]))
            }
        }}
        item{CruisePanel {
            ChoiceChips("战斗类型",CruiseEgoEncounter.values().map{it.title},r.encounter.ordinal){
                update(r.copy(encounter=CruiseEgoEncounter.values()[it]))
            }
            if(!rabbit){
            ChoiceChips("敌方行动",SmartThreat.values().map{it.title},r.threat.ordinal){update(r.copy(threat=SmartThreat.values()[it]))}
            ToggleOption("只在单通时触发",r.solo,true){update(r.copy(solo=it))}
            CountOption("个人槽位 · 0 为全部",r.slot,0..12,true){update(r.copy(slot=it))}
            }
            CountOption("起始回合",r.from,1..r.to,true){update(r.copy(from=it))}
            CountOption("结束回合",r.to,r.from..99,true){update(r.copy(to=it))}
            if(!rabbit)CountOption("每隔几回合执行",r.every,1..99,true){update(r.copy(every=it))}
            if(!rabbit)ChoiceChips("手牌中缺少",listOf("不限","一技能","二技能","三技能"),r.missing){update(r.copy(missing=it))}
        }}
        if(!rabbit)item{CruisePanel {
            val required=r.move==SmartMove.Affinity
            val offset=if(required)1 else 0
            ChoiceChips("罪孽",smartColors.drop(offset),r.color-offset) {
                update(r.copy(color=it+offset,need=if(it+offset==0)0 else r.need))
            }
            if(r.color!=0)CountOption("全队可选槽位至少",r.need,0..12,true){update(r.copy(need=it))}
            Text("理智 ${r.minSanity} 至 ${r.maxSanity}")
            RangeSlider(value=r.minSanity.toFloat()..r.maxSanity.toFloat(),onValueChange={
                update(r.copy(minSanity=it.start.toInt(),maxSanity=it.endInclusive.toInt()))
            },valueRange=-45f..45f,steps=89)
            Text("生命不高于 ${r.hpAtMost}%")
            Slider(r.hpAtMost.toFloat(),{update(r.copy(hpAtMost=it.toInt()))},valueRange=1f..100f,steps=98)
            OutlinedTextField(r.effect,{if(it.matches(Regex("[A-Za-z0-9_]{0,72}")))update(r.copy(effect=it))},
                Modifier.fillMaxWidth(),label={Text("自身状态 ID · 可选")},singleLine=true)
            if(r.effect.isNotEmpty()){
                NumberOption("强度至少",r.minStacks,0..999,true){update(r.copy(minStacks=it))}
                NumberOption("层数至少",r.minCount,0..999,true){update(r.copy(minCount=it))}
            }
        }}
    }
}
