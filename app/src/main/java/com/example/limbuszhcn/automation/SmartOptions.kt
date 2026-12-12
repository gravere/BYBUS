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
        Text("智能 P",Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
        Text(if(!saved.enabled)"未启用" else saved.style.title+if(saved.rules.isEmpty())"" else " · ${saved.rules.size} 条")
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
                        CruiseHeader(if(edit==null)"智能 P" else "选招规则",::back) {
                            TextButton({
                                if(edit!=null) {
                                    val rules=draft.rules.toMutableList()
                                    if(index<0)rules.add(edit) else rules[index]=edit
                                    draft=draft.copy(rules=rules,enabled=true)
                                    editing=null
                                } else {onChange(value.copy(smart=draft));show=false}
                            },enabled=edit!=null||!draft.enabled||draft.style!=SmartStyle.Custom||draft.rules.isNotEmpty()){
                                Text(if(edit!=null)"保存规则" else "完成")
                            }
                        }
                    }
                    if(edit!=null)SmartRuleForm(edit,members){editing=it}
                    else LazyColumn(state=list,contentPadding=PaddingValues(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                        item{CruisePanel {
                            ToggleOption("每回合自动选招并开战",draft.enabled,true){draft=draft.copy(enabled=it)}
                            ChoiceChips("战斗策略",SmartStyle.values().map{it.title},draft.style.ordinal) {
                                draft=draft.copy(style=SmartStyle.values()[it],enabled=true)
                            }
                            Text(when(draft.style) {
                                SmartStyle.Auto->"按出场人格和当前手牌判断共鸣、指令和单通闪避。"
                                SmartStyle.Middle->"优先凑六点嫉妒完全共鸣，保留合适的进攻槽。"
                                SmartStyle.Rabbit->"卯魁首浮士德出场时，开局尝试空洞与凶弹。缺少装备或资源时照常选招。"
                                SmartStyle.Solo->"单人出场时用一个槽位闪避，保留强化技能和其余输出。"
                                SmartStyle.Custom->"按顺序匹配每个槽位。没有匹配项时沿用游戏选招。"
                            },color=C.Muted,style=MaterialTheme.typography.bodyMedium)
                        }}
                        if(draft.style==SmartStyle.Auto)item{CruisePanel {
                            ToggleOption("食指 · 遵循指令",draft.index,true){draft=draft.copy(index=it)}
                            if(draft.index)ToggleOption("优先解放技能",draft.prioritizeRelease,true){draft=draft.copy(prioritizeRelease=it)}
                            ToggleOption("荒猎 · 反击",draft.hunt,true){draft=draft.copy(hunt=it)}
                            ToggleOption("拇指 · 开局装填",draft.reload,true){draft=draft.copy(reload=it)}
                        }}
                        if(draft.style==SmartStyle.Solo||draft.style==SmartStyle.Auto)item{CruisePanel {
                            CountOption("小指良开局闪避回合",draft.soloTurns,0..12,true){draft=draft.copy(soloTurns=it)}
                        }}
                        if(draft.style!=SmartStyle.Custom)item{CruisePanel {
                            ChoiceChips("额外优先的罪孽",smartColors,draft.resonance){draft=draft.copy(resonance=it)}
                            if(draft.resonance!=0)CountOption("至少可选槽位",draft.minimum,1..12,true){draft=draft.copy(minimum=it)}
                            ToggleOption("其余槽位优先预估威力",draft.power,true){draft=draft.copy(power=it)}
                        }}
                        item{Row(verticalAlignment=Alignment.CenterVertically){
                            Text("优先规则",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                            TextButton({index=-1;editing=SmartRule()},enabled=draft.rules.size<48){Text("＋ 添加规则")}
                        }}
                        items(draft.rules.withIndex().toList()){(i,r)->CruisePanel {
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                                if(r.identity!=0)TeamPortrait(r.identity,Modifier.size(52.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("${i+1}  "+(if(r.identity==0)"全队" else CruiseSinners.names[(r.identity/100)-101])+" · "+r.move.title,style=MaterialTheme.typography.titleSmall)
                                    Text("回合 ${r.from}–${r.to}  ·  "+r.target.title,color=C.Muted)
                                }
                                TextButton({index=i;editing=r}){Text("编辑")}
                            }
                            Row{
                                fun move(to:Int){draft=draft.copy(rules=draft.rules.toMutableList().apply{add(to,removeAt(i))})}
                                TextButton({move(i-1)},enabled=i>0){Text("上移")}
                                TextButton({move(i+1)},enabled=i<draft.rules.lastIndex){Text("下移")}
                                Spacer(Modifier.weight(1f))
                                TextButton({draft=draft.copy(rules=draft.rules.filterIndexed{j,_->j!=i})}){Text("删除")}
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
        item{CruisePanel {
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
            ChoiceChips("优先动作",SmartMove.values().map{it.title},r.move.ordinal){
                val move=SmartMove.values()[it]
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
            ToggleOption("只在单通时触发",r.solo,true){update(r.copy(solo=it))}
            CountOption("个人槽位 · 0 为全部",r.slot,0..12,true){update(r.copy(slot=it))}
            CountOption("起始回合",r.from,1..r.to,true){update(r.copy(from=it))}
            CountOption("结束回合",r.to,r.from..99,true){update(r.copy(to=it))}
            CountOption("每隔几回合执行",r.every,1..99,true){update(r.copy(every=it))}
            ChoiceChips("手牌中缺少",listOf("不限","一技能","二技能","三技能"),r.missing){update(r.copy(missing=it))}
        }}
        item{CruisePanel {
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
