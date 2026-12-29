package com.example.limbuszhcn.automation

import com.example.limbuszhcn.ui.theme.rowPress
import com.example.limbuszhcn.ControlText
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C

@Composable
internal fun SmartOverview(p: SmartPolicy, team: Boolean, toggle: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(color = C.AccentSoft, shape = RoundedCornerShape(15.dp)) {
            CruiseGlyph(CruiseIcon.Compass, modifier = Modifier.padding(10.dp).size(24.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ControlText("自动选招并开战", style = MaterialTheme.typography.titleMedium)
            ControlText(when {
                !p.enabled -> "仅保存配置，开启后生效"
                p.scripted -> p.guardLabel()
                team -> "使用本队规则"
                else -> "已启用 ${p.rules.count { it.enabled }} 条选招规则"
            }, style = MaterialTheme.typography.bodyMedium, color = C.Muted)
        }
        Switch(p.enabled, toggle, Modifier.semantics { contentDescription = "自动选招并开战" })
    }
}

@Composable
internal fun SmartOverrideNotice(p: SmartPolicy, opts: CruiseBattleOptions, clear: () -> Unit) {
    val active = listOfNotNull(
        if (p.guardTurns != 0) "守备计划" else null,
        if (opts.fixedGuard) "固定防御" else null
    ).joinToString("和")
    Surface(shape = MaterialTheme.shapes.medium, color = C.AccentSoft) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(if (p.guardTurns != 0) "${active}优先，计划外按游戏默认选招。"
                else "已设置$active。固定防御回合不执行选招规则。",
                style = MaterialTheme.typography.bodyMedium, color = C.OnAccentSoft)
            TextButton(clear, Modifier.align(Alignment.End)) { Text("关闭$active") }
        }
    }
}

@Composable
internal fun RuleDisclosure(icon: CruiseIcon, title: String, hint: String, open: Boolean, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().rowPress(panelRow = true, onClick = click).heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        CruiseGlyph(icon, modifier = Modifier.size(21.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ControlText(title, style = MaterialTheme.typography.titleSmall)
            if (hint.isNotEmpty()) ControlText(hint, color = C.Muted, style = MaterialTheme.typography.bodyMedium)
        }
        Text(if (open) "收起" else "展开", color = C.Accent, style = MaterialTheme.typography.labelLarge)
    }
}

// The editor keeps the full explanation and controls. In the ordered list
// each rule has one title and one line for its action.
private fun shortTip(r:SmartRule)=when(r.family) {
    SmartFamily.Response->if(r.recoveryEgo)"接招 · 映射恢复" else "硬币判定与接招"
    SmartFamily.Rabbit->"按战况使用空洞"
    SmartFamily.Shield->"低血量时反击"
    SmartFamily.Middle->"嫉妒共鸣与反击"
    SmartFamily.Solo->"优先闪避并保留残"
    SmartFamily.Spider->"残像步会攻击队友"
    SmartFamily.Index->"兼顾拼点与指令"
    SmartFamily.Hunt->"乘骑与反击"
    SmartFamily.Reload->"缺弹时装填"
    SmartFamily.Rescue->"保护受击队友"
    SmartFamily.Shift->"变身与强化技"
    SmartFamily.Allies->"队伍联携与转技"
    SmartFamily.Clash->"比较拼点与伤害"
    SmartFamily.Color->"凑指定罪孽"
    SmartFamily.Power->"比较预估威力"
    else->r.family.tip
}

@Composable
internal fun SmartRuleCard(index: Int, r: SmartRule, p: SmartPolicy, book: SmartSkillBook.Book,
                          actors: List<Int>, opts: CruiseBattleOptions, edit: (Int, SmartRule) -> Unit,
                          change: (List<SmartRule>) -> Unit) {
    val base = standardRules.firstOrNull { it.family == r.family }
    val title = if (base == null) SmartRuleGuide.scope(r.identity, book) else r.family.title
    val summary = when {
        base == null -> SmartRuleGuide.sentence(r, book)
        base.copy(enabled = r.enabled) == r -> shortTip(r)
        base.copy(enabled=r.enabled,recoveryEgo=r.recoveryEgo)==r ->shortTip(r)
        else -> if (r.effect.isBlank()) ruleSummary(r)
            else ruleSummary(r) + " · " + SmartStatusIndex.label(r, book.statuses)
    }
    var menu by remember(index, r) { mutableStateOf(false) }
    fun replace(next: SmartRule) = change(p.rules.toMutableList().apply { set(index, next) })
    fun move(to: Int) = change(p.rules.toMutableList().apply { add(to, removeAt(index)) })
    val earlier=remember(index,p.rules) {
        if(!r.enabled || base!=null) -1 else (0 until index).firstOrNull { j ->
            val rule=p.rules[j]
            rule.enabled && SmartRuleGuide.sameConditions(rule,r)
        }?:-1
    }
    var deleting by remember(index,r){mutableStateOf(false)}
    Surface(color=C.Panel,shape=RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=6.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                Box {
                    Surface(onClick={menu=true},shape=RoundedCornerShape(14.dp),
                        modifier=Modifier.size(48.dp).semantics{contentDescription="第 ${index+1} 条，排序与管理"},
                        color=if(r.enabled)C.AccentSoft else C.Background) {
                        Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                            Text((index+1).toString().padStart(2,'0'),style=MaterialTheme.typography.titleMedium,
                                color=if(r.enabled)C.OnAccentSoft else C.Muted)
                            CruiseGlyph(CruiseIcon.More,C.Muted,Modifier.size(14.dp))
                        }
                    }
                    CruiseMenu(menu,{menu=false}) {
                        @Composable fun option(label:String,action:()->Unit) {
                            DropdownMenuItem(text={Text(label)},onClick={menu=false;action()})
                        }
                        option("修改规则"){edit(index,r)}
                        if(index>1)option("置顶"){move(0)}
                        if(index>0)option("上移"){move(index-1)}
                        if(index<p.rules.lastIndex)option("下移"){move(index+1)}
                        if(index<p.rules.lastIndex-1)option("移到底部"){move(p.rules.lastIndex)}
                        if(base==null) {
                            if(p.rules.size<64)option("复制后修改"){edit(-1,r.copy(enabled=true))}
                            option("删除规则"){deleting=true}
                        } else if(base!=r)option("恢复默认"){replace(base)}
                    }
                }
                Column(Modifier.weight(1f).rowPress(onClickLabel="修改规则"){edit(index,r)}
                    .heightIn(min=58.dp).padding(vertical=8.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
                        if(r.identity!=0 && base==null)TeamPortrait(r.identity,Modifier.size(34.dp),trainingOverlay=false)
                        ControlText(title,Modifier.weight(1f),style=MaterialTheme.typography.titleSmall,color=if(r.enabled)C.Ink else C.Muted)
                    }
                    ControlText(summary,style=MaterialTheme.typography.bodyMedium,
                        color=if(r.enabled&&base==null)C.Accent else C.Muted)
                }
                Switch(r.enabled,{replace(r.copy(enabled=it))},Modifier.semantics{contentDescription="启用$title"})
            }
            if(r.enabled && base==null) {
                val warning=when {
                    SmartRuleGuide.contradictory(r)->"缺少的技能无法使用，请修改条件"
                    actors.isNotEmpty() && r.identity!=0 && r.identity !in actors->"当前队伍未携带这个人格"
                    earlier>=0 -> "与第 ${earlier+1} 条条件相同，先判断前一条"
                    opts.egoRules.any{(r.identity==0 || r.identity==it.identity)&&it.fromTurn<=r.to&&r.from<=it.toTurn}->
                        "同一行动槽有可用的指定 E.G.O 时，先用 E.G.O"
                    else -> null
                }
                if(warning!=null)Text(warning,Modifier.padding(start=10.dp,bottom=6.dp),color=C.Error,style=MaterialTheme.typography.bodyMedium)
            }
        }
    }
    if(deleting)com.example.limbuszhcn.BybusDialog({deleting=false},
        title={Text("删除第 ${index+1} 条规则？")},text={Text("$title\n$summary")},
        confirmButton={TextButton({deleting=false;change(p.rules.filterIndexed { i,_->i!=index })}){Text("删除",color=C.Error)}},
        dismissButton={TextButton({deleting=false}){Text("取消")}})
}
