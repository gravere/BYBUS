package com.example.limbuszhcn.automation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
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
    var events by remember { mutableStateOf<List<CruisePackEventCatalog.Event>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var pack by remember { mutableIntStateOf(0) }
    var event by remember { mutableStateOf("") }
    var caption by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(context) {
        withContext(Dispatchers.IO) {
            runCatching { CruiseThemeCatalog.load(context) }.getOrDefault(emptyList()) to
                runCatching { CruisePackEventCatalog.load(context) }.getOrDefault(emptyList())
        }.let { (themes, entries) -> packs = themes; events = entries }
        loading = false
    }
    fun eventName(id: Int) = events.firstOrNull { it.id == id }?.title ?: "事件 #$id"
    fun packName(id: Int) = packs.firstOrNull { it.id == id }?.name ?: "卡包 #$id"
    fun openPack(id: Int) { pack = id; event = ""; caption = ""; query = "" }
    val eventId = event.toIntOrNull()
    val edited = eventId?.let { id -> runCatching { CruisePackEventChoice(pack, id, caption.trim()) }.getOrNull() }
    val canSave = edited != null && (rules.size < CruisePackEventChoices.LIMIT || rules.any { it.pack == pack && it.event == eventId })
    val shownPacks = remember(packs, query) {
        packs.filter { query.isBlank() || it.name.contains(query, true) || it.english.contains(query, true) || it.id.toString().contains(query) }
    }
    val shownEvents = remember(events, query, eventId) {
        if (eventId != null) events.filter { it.id == eventId }
        else if (query.isNotBlank()) events.filter { it.title.contains(query, true) || it.id.toString().contains(query) ||
            it.options.any { text -> CruisePackEventChoices.key(text).contains(query, true) } }
        else emptyList()
    }
    CruiseFullScreenDialog(onDismiss) {
        Surface(Modifier.fillMaxSize(), color = C.Background, contentColor = C.Ink) {
            Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 820.dp).fillMaxSize()) {
                    Box(Modifier.padding(horizontal = 20.dp)) {
                        CruiseHeader(if (pack == 0) "卡包事件选项" else packName(pack),
                            { if (pack != 0) openPack(0) else onDismiss() }) {
                            TextButton(onDismiss) { Text("完成") }
                        }
                    }
                    LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(20.dp, 8.dp, 20.dp, 24.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (loading) item("load") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                        if (pack == 0) {
                            item("packs") {
                                Text("先选卡包，再指定事件选项。规则只在该卡包遇到同一事件时生效。")
                                OutlinedTextField(query, { query = it.take(100) }, Modifier.fillMaxWidth().testTag("pack-event-pack-query"),
                                    label = { Text("搜索卡包名称或编号") }, singleLine = true)
                            }
                            items(rules.map { it.pack }.distinct(), key = { "configured-$it" }) { id ->
                                FilledTonalButton({ openPack(id) }, Modifier.fillMaxWidth()) {
                                    Text("${packName(id)} · ${rules.count { it.pack == id }} 条")
                                }
                            }
                            val manual = query.toIntOrNull()?.takeIf { it > 0 && shownPacks.none { row -> row.id == it } }
                            if (manual != null) item("manual-pack") {
                                OutlinedButton({ openPack(manual) }, Modifier.fillMaxWidth()) { Text("按卡包编号 #$manual 添加") }
                            }
                            items(shownPacks, key = { "pack-${it.id}" }) { theme ->
                                TextButton({ openPack(theme.id) }, Modifier.fillMaxWidth()) {
                                    Text(theme.name, Modifier.weight(1f))
                                    Text("#${theme.id}")
                                }
                            }
                        } else {
                            item("editing") {
                                Text("卡包 #$pack · 没有规则时沿用默认选项；已指定但无法核对时暂停，不代选。")
                                OutlinedTextField(query, { query = it.take(100); event = ""; caption = "" }, Modifier.fillMaxWidth().testTag("pack-event-event-query"),
                                    label = { Text("搜索已安装译文中的事件") }, singleLine = true)
                            }
                            items(shownEvents, key = { "event-${it.id}" }) { entry ->
                                if (eventId == entry.id) CruisePanel {
                                    Text(entry.title)
                                    entry.options.forEach { text ->
                                        TextButton({ caption = text }, Modifier.fillMaxWidth()) {
                                            Text(CruisePackEventChoices.key(text), Modifier.weight(1f))
                                        }
                                    }
                                } else TextButton({ event = entry.id.toString(); caption = rules.firstOrNull { it.pack == pack && it.event == entry.id }?.text.orEmpty() },
                                    Modifier.fillMaxWidth()) {
                                    Text(entry.title, Modifier.weight(1f))
                                    Text("#${entry.id}")
                                }
                            }
                            item("manual") {
                                CruisePanel {
                                    if (!loading && events.isEmpty()) Text("没有读到本地事件词条。可直接填写游戏事件编号与完整选项文字。")
                                    OutlinedTextField(event, { new -> event = new.filter(Char::isDigit).take(10) }, Modifier.fillMaxWidth().testTag("pack-event-id"),
                                        label = { Text("事件编号") }, singleLine = true)
                                    OutlinedTextField(caption, { caption = it.take(159) }, Modifier.fillMaxWidth().testTag("pack-event-caption"),
                                        label = { Text("游戏显示的完整选项文字") }, maxLines = 3)
                                    FilledTonalButton({
                                        edited?.let { row -> onChange(rules.filterNot { it.pack == row.pack && it.event == row.event } + row) }
                                    }, Modifier.testTag("pack-event-save"), enabled = canSave) { Text("保存此事件选项") }
                                }
                            }
                            items(rules.filter { it.pack == pack }, key = { "rule-${it.event}" }) { row ->
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text("${eventName(row.event)} · ${CruisePackEventChoices.key(row.text)}", Modifier.weight(1f))
                                    TextButton({ event = row.event.toString(); caption = row.text }) { Text("编辑") }
                                    TextButton({ onChange(rules - row) }) { Text("移除") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
