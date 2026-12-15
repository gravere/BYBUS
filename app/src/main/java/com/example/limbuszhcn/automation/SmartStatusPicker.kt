package com.example.limbuszhcn.automation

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

@Composable internal fun SmartStatusField(
    rule: SmartRule, entries: Map<String, SmartStatusIndex.Entry>, change: (SmartRule) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    val selected = entries[rule.effect]
    Row(Modifier.fillMaxWidth().rowPress(panelRow = true) { open = true }.heightIn(min = 52.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        CruiseGlyph(CruiseIcon.Search, C.Accent)
        Column(Modifier.weight(1f)) {
            Text("自身状态 · 可选", color = C.Muted, style = MaterialTheme.typography.labelMedium)
            Text(selected?.name ?: if (rule.effect.isEmpty()) "不限状态" else "未收录（${rule.effect}）",
                style = MaterialTheme.typography.titleSmall)
            if (selected?.duplicate == true) Text(selected.key, color = C.Muted, style = MaterialTheme.typography.bodySmall)
        }
        Text(if (rule.effect.isEmpty()) "选择" else "更换", color = C.Accent, style = MaterialTheme.typography.labelLarge)
    }
    if (rule.effect.isNotEmpty()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("只检查行动者本人。设为 0 的项不限数值，仍须带有该状态。", Modifier.weight(1f),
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
                    CruiseHeader("选择自身状态", { open = false })
                    OutlinedTextField(query, { query = it.take(72) }, Modifier.fillMaxWidth(),
                        label = { Text("搜索状态名，如充能、破裂") }, singleLine = true, shape = MaterialTheme.shapes.large,
                        leadingIcon = { CruiseGlyph(CruiseIcon.Search) },
                        trailingIcon = { if (query.isNotEmpty()) TextButton({ query = "" }) { Text("清空") } })
                    LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        item(key = "") { StatusChoice("不限状态", "不检查行动者的状态", rule.effect.isEmpty()) { choose("") } }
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
                            StatusChoice(entry.name, hint, rule.effect == entry.key) { choose(entry.key) }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun StatusChoice(title: String, info: String, active: Boolean, select: () -> Unit) {
    Surface(color = if (active) C.AccentSoft else C.Panel, shape = MaterialTheme.shapes.large) {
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
