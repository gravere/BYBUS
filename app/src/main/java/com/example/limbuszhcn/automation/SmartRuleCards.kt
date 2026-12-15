package com.example.limbuszhcn.automation

import com.example.limbuszhcn.ui.theme.rowPress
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
            Text("自动选招并开战", style = MaterialTheme.typography.titleSmall)
            Text(when {
                !p.enabled -> "仅保存配置，开启后生效"
                p.scripted -> p.guardLabel()
                team -> "调整当前选招规则"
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
            Text(if (p.guardTurns != 0) "已设置$active。守备计划启用时不执行下方选招规则，计划外按游戏默认方式选招。"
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
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (hint.isNotEmpty()) Text(hint, color = C.Muted, style = MaterialTheme.typography.bodyMedium)
        }
        Text(if (open) "收起" else "展开", color = C.Accent, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
internal fun SmartTemplates(actors: List<Int>, p: SmartPolicy, book: SmartSkillBook.Book,
                           use: (SmartRule) -> Unit, edit: (Int, SmartRule) -> Unit) {
    val id = when {
        actors.isEmpty() || SmartRuleGuide.NOIR_DON in actors -> SmartRuleGuide.NOIR_DON
        else -> actors.first()
    }
    val rule = SmartRuleGuide.opener(id)
    val old = SmartRuleGuide.indexOf(p, rule)
    val active = old == 0 && p.rules[old].enabled
    val space = p.rules.size < 64
    Surface(color = C.AccentSoft, shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                TeamPortrait(id, Modifier.size(48.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(SmartRuleGuide.scope(id, book), style = MaterialTheme.typography.titleSmall, color = C.OnAccentSoft)
                    Text("首回合无三技能就守备", style = MaterialTheme.typography.bodyMedium, color = C.OnAccentSoft)
                }
            }
            Text("有三技能时，按后续规则选招。", color = C.Muted,
                style = MaterialTheme.typography.bodyMedium)
            CruiseActionPair({ m ->
                OutlinedButton({ edit(-1, rule) }, m.heightIn(min = 46.dp), enabled = space,
                    contentPadding = PaddingValues(horizontal = 8.dp), shape = RoundedCornerShape(14.dp)) { Text("换人格") }
            }, { m ->
                Button({ use(rule) }, m.heightIn(min = 46.dp), enabled = !active && (space || old >= 0),
                    contentPadding = PaddingValues(horizontal = 8.dp), shape = RoundedCornerShape(14.dp)) {
                    Text(when {
                        active -> "已添加"
                        SmartRuleGuide.starter(p) -> "套用并开启"
                        old >= 0 -> "启用并置顶"
                        else -> "一键套用"
                    })
                }
            })
        }
    }
    val who = actors.firstOrNull() ?: 0
    CruiseActionPair({ m ->
        FilledTonalButton({ edit(-1, SmartRule(identity = who, move = SmartMove.Defense, to = 2)) },
            m.heightIn(min = 46.dp), enabled = space, shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(horizontal = 6.dp)) { Text("前两回合守备") }
    }, { m ->
        FilledTonalButton({ edit(-1, SmartRule(identity = who, move = SmartMove.Third)) },
            m.heightIn(min = 46.dp), enabled = space, shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(horizontal = 6.dp)) { Text("优先三技能") }
    })
}

@Composable
internal fun SmartRuleCard(index: Int, r: SmartRule, p: SmartPolicy, book: SmartSkillBook.Book,
                          actors: List<Int>, opts: CruiseBattleOptions, edit: (Int, SmartRule) -> Unit,
                          change: (List<SmartRule>) -> Unit) {
    val base = standardRules.firstOrNull { it.family == r.family }
    val title = if (base == null) SmartRuleGuide.scope(r.identity, book) else r.family.title
    val summary = when {
        base == null -> SmartRuleGuide.sentence(r, book)
        base.copy(enabled = r.enabled) == r -> r.family.tip
        else -> if (r.effect.isBlank()) ruleSummary(r)
            else ruleSummary(r) + " · " + SmartStatusIndex.label(r, book.statuses)
    }
    var menu by remember(index, r) { mutableStateOf(false) }
    fun replace(next: SmartRule) = change(p.rules.toMutableList().apply { set(index, next) })
    fun move(to: Int) = change(p.rules.toMutableList().apply { add(to, removeAt(index)) })
    Surface(shape = RoundedCornerShape(20.dp), color = C.Panel) {
        Column(Modifier.fillMaxWidth().rowPress(onClickLabel = "编辑规则") { edit(index, r) }
            .padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(color = C.AccentSoft, shape = MaterialTheme.shapes.small) {
                        Text((index + 1).toString().padStart(2, '0'), Modifier.padding(7.dp), color = C.OnAccentSoft,
                            style = MaterialTheme.typography.labelLarge)
                    }
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                }
                Switch(r.enabled, { replace(r.copy(enabled = it)) },
                    Modifier.semantics { contentDescription = "启用$title" })
                Box {
                    IconButton({ menu = true }, Modifier.semantics { contentDescription = "规则排序与管理" }) {
                        CruiseGlyph(CruiseIcon.More)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        @Composable fun option(label: String, action: () -> Unit) {
                            DropdownMenuItem(text = { Text(label) }, onClick = { menu = false; action() })
                        }
                        option("编辑规则") { edit(index, r) }
                        if (index > 1) option("置顶") { move(0) }
                        if (index > 0) option("上移") { move(index - 1) }
                        if (index < p.rules.lastIndex) option("下移") { move(index + 1) }
                        if (base == null) {
                            if (p.rules.size < 64) option("复制后修改") { edit(-1, r.copy(enabled = true)) }
                            option("删除规则") { change(p.rules.filterIndexed { i, _ -> i != index }) }
                        } else if (base != r) option("恢复默认") { replace(base) }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (r.identity != 0 && base == null) TeamPortrait(r.identity, Modifier.size(42.dp))
                Text(summary, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                    color = if (base == null && r.enabled) C.Accent else C.Muted)
                CruiseGlyph(CruiseIcon.Edit, C.Muted, Modifier.size(17.dp))
            }
            if (r.enabled && base == null) {
                val message = when {
                    SmartRuleGuide.contradictory(r) -> "所选招式与缺牌条件相同，请修改一项"
                    actors.isNotEmpty() && r.identity != 0 && r.identity !in actors -> "当前队伍没有这个人格"
                    opts.egoRules.any { (r.identity == 0 || r.identity == it.identity) &&
                        it.fromTurn <= r.to && r.from <= it.toTurn } -> "同一行动槽可用指定 E.G.O 时，先执行 E.G.O"
                    else -> null
                }
                if (message != null) Text(message, color = C.Muted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
