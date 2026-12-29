package com.example.limbuszhcn.automation

import com.example.limbuszhcn.LocalGuideReview

import com.example.limbuszhcn.guideTarget

import com.example.limbuszhcn.ui.theme.rowPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C

private enum class BattleFilter(val title:String) {
    Scene("适用关卡"), Format("战斗类型"), Wave("战斗波次"), Action("敌方行动"), Status("目标状态")
}

@Composable internal fun BattleConditions(r:SmartRule,scope:SmartVenue?,book:SmartSkillBook.Book,update:(SmartRule)->Unit) {
    // One dimension at a time. A scoped editor cannot add an incompatible
    // stage constraint. Previously imported constraints remain visible and editable.
    val options=remember(scope,r.family,r.venue) {
        val preferred=when(scope){
            SmartVenue.Mapping,SmartVenue.Railway->BattleFilter.Action
            SmartVenue.Daily,SmartVenue.Mirror->BattleFilter.Wave
            SmartVenue.Event->BattleFilter.Status
            null,SmartVenue.Any->BattleFilter.Scene
            else->BattleFilter.Format
        }
        val allowed=BattleFilter.entries.filter{field->when(field){
            BattleFilter.Scene->scope==null || r.venue!=SmartVenue.Any
            BattleFilter.Format->true
            BattleFilter.Action->r.family!=SmartFamily.Rabbit
            else->r.family==SmartFamily.Personal
        }}
        allowed.sortedBy{it!=preferred}
    }
    var selected by remember(scope,r.family){mutableStateOf(options.first())}
    val field=selected.takeIf{it in options}?:options.first()
    if(options.size>1)HelmRail(options.map{it.title},options.indexOf(field),"关卡条件"){selected=options[it]}
    when(field) {
        BattleFilter.Scene->{
            val venues=if(scope==null)SmartVenue.entries.toList() else listOf(SmartVenue.Any,r.venue).distinct()
            ChoiceChips("适用范围",venues.map{if(it==SmartVenue.Any && scope!=null)"当前场景" else it.title},
                venues.indexOf(r.venue)){update(r.copy(venue=venues[it]))}
        }
        BattleFilter.Format->ChoiceChips("遭遇方式",CruiseEgoEncounter.entries.map{it.title},r.encounter.ordinal){
            update(r.copy(encounter=CruiseEgoEncounter.entries[it]))
        }
        BattleFilter.Wave->ChoiceChips("生效波次",SmartWave.entries.map{it.title},r.wave.ordinal){
            update(r.copy(wave=SmartWave.entries[it]))
        }
        BattleFilter.Action->{
            val actions=remember(scope){HelmStudioModel.threats(scope)}
            ChoiceChips("触发条件",actions.map{it.title},actions.indexOf(r.threat)){
                update(r.copy(threat=actions[it]))
            }
        }
        BattleFilter.Status->TargetStatus(r,book,update)
    }
}

@Composable private fun TargetStatus(r:SmartRule,book:SmartSkillBook.Book,update:(SmartRule)->Unit){
    SmartStatusField(r.copy(effect=r.targetEffect,minStacks=r.targetStacks,minCount=0),book.statuses,{
        update(r.copy(targetEffect=it.effect,targetStacks=it.minStacks))
    },enemy=true)
    if(r.targetEffect.isNotEmpty()){
        NumberOption("目标状态强度至少",r.targetStacks,0..999,true){update(r.copy(targetStacks=it))}
    }
}

@Composable internal fun SmartStatusField(
    rule: SmartRule, entries: Map<String, SmartStatusIndex.Entry>, change: (SmartRule) -> Unit, enemy:Boolean=false
) {
    val reviewing=LocalGuideReview.current?.topic=="condition"
    var open by remember { mutableStateOf(reviewing) }
    val selected = entries[rule.effect]
    Row(Modifier.fillMaxWidth().rowPress(panelRow = true) { open = true }.heightIn(min = 52.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        CruiseGlyph(CruiseIcon.Search, C.Accent)
        Column(Modifier.weight(1f)) {
            Text(if(enemy)"集中战 · 当前目标状态" else "自身状态 · 可选", color = C.Muted, style = MaterialTheme.typography.labelMedium)
            Text(selected?.name ?: if (rule.effect.isEmpty()) "不限状态" else "未收录（${rule.effect}）",
                style = MaterialTheme.typography.titleSmall)
            if (selected?.duplicate == true) Text(selected.key, color = C.Muted, style = MaterialTheme.typography.bodySmall)
        }
        Text(if (rule.effect.isEmpty()) "选择" else "更换", color = C.Accent, style = MaterialTheme.typography.labelLarge)
    }
    if (rule.effect.isNotEmpty()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if(enemy)"仅检查集中战当前瞄准的目标。未读到目标状态时跳过这条规则。" else "只检查行动者本人。设为 0 的项不限数值，仍须带有该状态。", Modifier.weight(1f),
                color = C.Muted, style = MaterialTheme.typography.bodyMedium)
            TextButton({ change(SmartStatusIndex.select(rule, "")) }) { Text("清除") }
        }
    }
    if (!open) return
    var query by remember { mutableStateOf("") }
    val matched = remember(entries, query) { SmartStatusIndex.search(entries, query) }
    val list = rememberLazyListState()
    LaunchedEffect(query) { list.scrollToItem(0) }
    fun choose(key: String) {
        change(SmartStatusIndex.select(rule, key))
        open = false
    }
    CruiseFullScreenDialog({ open = false }) {
        Surface(Modifier.fillMaxSize(), color = C.Background, contentColor = C.Ink) {
            Box(Modifier.safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 720.dp).fillMaxSize().padding(horizontal = 16.dp)) {
                    CruiseHeader(if(enemy)"选择目标状态" else "选择自身状态", { open = false })
                    OutlinedTextField(query, { query = it.take(72) }, Modifier.fillMaxWidth().guideTarget("搜索状态名，如充能、破裂"),
                        label = { Text("搜索状态名，如充能、破裂") }, singleLine = true, shape = MaterialTheme.shapes.large,
                        leadingIcon = { CruiseGlyph(CruiseIcon.Search) },
                        trailingIcon = { if (query.isNotEmpty()) TextButton({ query = "" }) { Text("清空") } })
                    LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        item(key = "") { StatusChoice("不限状态", if(enemy)"不检查目标状态" else "不检查行动者的状态", rule.effect.isEmpty()) { choose("") } }
                        if (entries === SmartStatusIndex.common) item {
                            Text("当前仅列出常用状态。更新汉化包后重新打开领航，可查看完整列表。", color = C.Muted)
                        }
                        if (matched.isEmpty()) item {
                            Text("没有找到这个状态，试试更短的名字。", color = C.Muted)
                            // Allow an explicitly supplied key for new statuses without changing saved identifiers.
                            val key = query.trim()
                            if (SmartStatusIndex.identifier.matches(key)) {
                                TextButton({ choose(key) }) { Text("使用未收录的标识 $key") }
                            }
                        }
                        items(matched, key = { it.key }) { entry ->
                            val hint = if (entry.duplicate) listOf(entry.detail, entry.key)
                                .filter { it.isNotBlank() }.joinToString("  ·  ") else entry.detail
                            StatusChoice(entry.name, hint, rule.effect == entry.key,entry==matched.firstOrNull()) { choose(entry.key) }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun StatusChoice(title: String, info: String, active: Boolean, first:Boolean=false, select: () -> Unit) {
    val target=when{
        first->Modifier.guideTarget("状态选项")
        title=="不限状态"->Modifier.guideTarget("不限状态")
        else->Modifier
    }
    Surface(modifier=target,color = if (active) C.AccentSoft else C.Panel, shape = MaterialTheme.shapes.large) {
        Row(Modifier.fillMaxWidth().rowPress(role = Role.RadioButton, checked = active, onClick = select)
            .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = if (active) C.OnAccentSoft else C.Ink)
                if (info.isNotBlank()) Text(info, style = MaterialTheme.typography.bodyMedium, color = C.Muted,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (active) CruiseGlyph(CruiseIcon.Check, C.Accent)
        }
    }
}
