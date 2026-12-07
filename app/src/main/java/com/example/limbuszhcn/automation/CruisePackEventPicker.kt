package com.example.limbuszhcn.automation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable internal fun CruisePackEventOption(value: MirrorStrategy, editable: Boolean, onChange: (MirrorStrategy) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton({ open = true }, Modifier.fillMaxWidth().testTag("pack-event-open"), enabled = editable) {
        Text("卡包事件选项", Modifier.weight(1f))
        Text(if (value.eventChoices.isEmpty()) "默认" else "${value.eventChoices.size} 条")
    }
    if (open) CruisePackEventPicker(value.eventChoices, { open = false }) { onChange(value.copy(eventChoices = it)) }
}

@Composable private fun CruisePackEventPicker(
    rules: List<CruisePackEventChoice>, onDismiss: () -> Unit, onChange: (List<CruisePackEventChoice>) -> Unit
) {
    val context = LocalContext.current.applicationContext
    var packs by remember { mutableStateOf<List<CruiseTheme>>(emptyList()) }
    var events by remember { mutableStateOf<Map<Int, CruisePackEventCatalog.Event>>(emptyMap()) }
    var membership by remember { mutableStateOf<Map<Int, List<Int>>>(emptyMap()) }
    var loading by remember { mutableStateOf(true) }
    var pack by remember { mutableIntStateOf(0) }
    var draft by remember { mutableStateOf(rules) }
    LaunchedEffect(context) {
        val (themes, index, entries) = withContext(Dispatchers.IO) {
            Triple(
                runCatching { CruiseThemeCatalog.load(context) }.getOrDefault(emptyList()),
                runCatching { CruisePackEventCatalog.loadMembership(context) }.getOrDefault(emptyMap()),
                runCatching { CruisePackEventCatalog.load(context) }.getOrDefault(emptyList())
            )
        }
        packs = themes
        membership = index
        events = entries.associateBy { it.id }
        loading = false
    }
    val packNames = remember(packs) { packs.associate { it.id to it.name } }
    val counts = remember(draft) { draft.groupingBy { it.pack }.eachCount() }
    val packIds = remember(packs, counts, membership) {
        (counts.keys + packs.map { it.id }).distinct().sortedWith(
            compareBy<Int> { if (it in counts) 0 else if (!membership[it].isNullOrEmpty()) 1 else 2 }
        )
    }
    val eventIds = membership[pack]
    val shown = remember(pack, membership, events) { CruisePackEventCatalog.eventsForPack(pack, membership, events) }
    val configured = remember(pack, draft) { draft.filter { it.pack == pack }.associateBy { it.event } }
    val leftover = remember(configured, shown) { configured.values.filter { rule -> shown.none { it.id == rule.event } } }
    fun remove(event: Int) {
        draft = draft.filterNot { it.pack == pack && it.event == event }
    }
    fun choose(event: Int, caption: String) {
        if (draft.size < CruisePackEventChoices.LIMIT || event in configured) {
            val rule = CruisePackEventChoice(pack, event, caption)
            draft = draft.filterNot { it.pack == pack && it.event == event } + rule
        }
    }
    fun back() { if (pack != 0) pack = 0 else onDismiss() }
    CruiseFullScreenDialog(::back) {
        BackHandler(pack != 0) { pack = 0 }
        Surface(Modifier.fillMaxSize(), color = C.Background, contentColor = C.Ink) {
            Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 820.dp).fillMaxSize()) {
                    Box(Modifier.padding(horizontal = 20.dp)) {
                        CruiseHeader(if (pack == 0) "卡包事件选项" else packNames[pack] ?: "卡包 #$pack", ::back) {
                            TextButton({
                                if (draft != rules) onChange(draft)
                                onDismiss()
                            }, Modifier.testTag("pack-event-save")) { Text("完成") }
                        }
                    }
                    key(pack) {
                        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(20.dp, 8.dp, 20.dp, 24.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (loading) item("load") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                            if (pack == 0) {
                                item("intro") {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("选择卡包", style = MaterialTheme.typography.titleLarge)
                                        Text("点开卡包即可看到事件和选项。完成后回队伍配置保存。",
                                            style = MaterialTheme.typography.bodyMedium, color = C.Muted)
                                    }
                                }
                                if (!loading && packIds.isEmpty()) item("no-packs") { Text("卡包目录暂时无法读取。", color = C.Muted) }
                                items(packIds, key = { "pack-$it" }) { id ->
                                    val n = membership[id]?.size
                                    val count = counts[id]
                                    Surface(shape = RoundedCornerShape(16.dp), color = C.Panel, border = BorderStroke(1.dp, C.Line)) {
                                        Row(Modifier.fillMaxWidth().testTag("pack-event-pack-$id")
                                            .clickable(role = Role.Button) { pack = id }
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            CruiseGlyph(CruiseIcon.Maze, C.Accent, Modifier.size(22.dp))
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                Text(packNames[id] ?: "卡包 #$id", style = MaterialTheme.typography.titleMedium)
                                                Text(when (n) { null -> "事件清单未验证"; 0 -> "暂无可列出的事件"; else -> "$n 个已核对事件" },
                                                    style = MaterialTheme.typography.labelMedium, color = C.Muted)
                                            }
                                            if (count != null) Text("已设 $count 条", style = MaterialTheme.typography.labelMedium, color = C.Accent)
                                            Text("›", color = C.Muted, style = MaterialTheme.typography.titleLarge)
                                        }
                                    }
                                }
                            } else {
                                item("summary") {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("事件与选项", style = MaterialTheme.typography.titleLarge)
                                        Text("只在当前卡包遇到对应事件时生效。未指定则沿用默认。",
                                            style = MaterialTheme.typography.bodyMedium, color = C.Muted)
                                        if (draft.size >= CruisePackEventChoices.LIMIT) Text("已达到规则上限；可修改或清除已有选项。",
                                            style = MaterialTheme.typography.bodyMedium, color = C.Accent)
                                        if (!loading && eventIds == null) Text("这个卡包的事件清单尚未验证，不会借用其他卡包的事件。",
                                            style = MaterialTheme.typography.bodyMedium, color = C.Muted)
                                        else if (!loading && eventIds.isNullOrEmpty()) Text("暂无可列出的卡包事件。",
                                            style = MaterialTheme.typography.bodyMedium, color = C.Muted)
                                        else if (!loading && shown.size < (eventIds?.size ?: 0)) Text("部分事件未读到唯一选项，请先确认汉化已更新。",
                                            style = MaterialTheme.typography.bodyMedium, color = C.Muted)
                                    }
                                }
                                items(shown, key = { "event-${it.id}" }) { entry ->
                                    val configuredRule = configured[entry.id]
                                    val selected = configuredRule?.text?.let(CruisePackEventChoices::key)
                                    CruisePanel {
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            Text(entry.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                            if (configuredRule != null) TextButton({ remove(entry.id) }) { Text("恢复默认") }
                                            else Text("默认", color = C.Muted, style = MaterialTheme.typography.labelMedium)
                                        }
                                        if (selected != null && entry.options.none { CruisePackEventChoices.key(it.message) == selected })
                                            Text("已有规则：$selected", color = C.Muted, style = MaterialTheme.typography.bodySmall)
                                        Column(Modifier.selectableGroup()) {
                                            entry.options.forEachIndexed { i, option ->
                                                val active = selected == CruisePackEventChoices.key(option.message)
                                                val enabled = configuredRule != null || draft.size < CruisePackEventChoices.LIMIT
                                                Row(Modifier.fillMaxWidth().testTag("pack-event-choice-${entry.id}-$i")
                                                    .selectable(active, enabled = enabled, role = Role.RadioButton) { choose(entry.id, option.message) }
                                                    .heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                    RadioButton(active, onClick = null, enabled = enabled)
                                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                        Text(option.label, style = MaterialTheme.typography.bodyMedium,
                                                            color = if (active) C.Accent else if (enabled) C.Ink else C.Muted)
                                                        option.notes.forEach { note ->
                                                            Text(note, style = MaterialTheme.typography.bodySmall, color = C.Muted)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                items(leftover, key = { "legacy-${it.event}" }) { rule ->
                                    CruisePanel {
                                        Text(events[rule.event]?.title ?: "事件 #${rule.event}", style = MaterialTheme.typography.titleMedium)
                                        Text("已有规则：${CruisePackEventChoices.key(rule.text)}", style = MaterialTheme.typography.bodyMedium)
                                        Text("尚无可核对的选项。可保留规则，或恢复默认。", color = C.Muted,
                                            style = MaterialTheme.typography.bodySmall)
                                        TextButton({ remove(rule.event) }) { Text("恢复默认") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
