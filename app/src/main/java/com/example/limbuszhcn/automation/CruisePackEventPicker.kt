package com.example.limbuszhcn.automation

import com.example.limbuszhcn.ui.theme.rowPress
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
    Surface(onClick={open=true},modifier=Modifier.fillMaxWidth().testTag("pack-event-open"),enabled=editable,
        shape=RoundedCornerShape(14.dp),color=C.AccentSoft) {
        Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            CruiseGlyph(CruiseIcon.Plans,C.OnAccentSoft,Modifier.size(21.dp))
            Text("卡包事件选项",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall,color=C.OnAccentSoft)
            Text(if(value.eventChoices.isEmpty())"默认" else "已设 ${value.eventChoices.size} 条",color=C.OnAccentSoft)
            Text("›",color=C.OnAccentSoft,style=MaterialTheme.typography.titleLarge)
        }
    }
    if (open) CruisePackEventPicker(value.eventChoices, { open = false }) { onChange(value.copy(eventChoices = it)) }
}

private data class PackEventCatalogData(
    val packs: List<CruiseTheme>,
    val membership: Map<Int, List<Int>>,
    val special: Map<Int, Set<Int>>,
    val links: Map<Int, List<Int>>,
    val events: Map<Int, CruisePackEventCatalog.Event>
)

@Composable private fun CruisePackEventPicker(
    rules: List<CruisePackEventChoice>, onDismiss: () -> Unit, onChange: (List<CruisePackEventChoice>) -> Unit
) {
    val context = LocalContext.current.applicationContext
    var catalog by remember { mutableStateOf<PackEventCatalogData?>(null) }
    var pack by remember { mutableIntStateOf(0) }
    var event by remember { mutableIntStateOf(0) }
    var filter by remember { mutableIntStateOf(0) }
    var draft by remember { mutableStateOf(rules) }
    var refresh by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(true) }
    var notice by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(context,refresh) {
        busy=true
        notice=null
        val (updated,snapshot) = withContext(Dispatchers.IO) {
            val result=runCatching { CruiseThemeCatalog.snapshot(context,refresh>0) }.getOrNull()
            val index=result?.events?:runCatching{CruisePackEventCatalog.loadIndex(context)}.getOrDefault(org.json.JSONObject())
            val membership=runCatching{CruisePackEventCatalog.parseMembership(index)}.getOrDefault(emptyMap())
            PackEventCatalogData(
                result?.themes.orEmpty(),
                membership,
                runCatching { CruisePackEventCatalog.special(index,membership) }.getOrDefault(emptyMap()),
                runCatching { result?.stages?.let(CruisePackEventCatalog::parseStageLinks)?:CruisePackEventCatalog.loadStageLinks(context) }.getOrDefault(emptyMap()),
                runCatching { CruisePackEventCatalog.load(context) }.getOrDefault(emptyList()).associateBy { it.id }
            ) to result
        }
        if(snapshot!=null || catalog==null)catalog=updated
        failed=snapshot==null || snapshot.refreshFailed
        notice=if(snapshot==null)"暂时无法读取卡包目录" else snapshot.message
        busy=false
    }
    val data = catalog
    val themes = remember(data) { data?.packs.orEmpty().associateBy { it.id } }
    val counts = remember(draft) { draft.groupingBy { it.pack }.eachCount() }
    val packIds = remember(themes, counts, data) {
        (counts.keys + themes.keys).distinct().sortedWith(
            compareBy<Int> { if (it in counts) 0 else if (!data?.membership?.get(it).isNullOrEmpty()) 1 else 2 }
        )
    }
    val groups = remember(pack, data) {
        if (data == null || pack == 0) emptyList()
        else CruisePackEventCatalog.groupsForPack(pack, data.membership, data.links, data.events)
    }
    val selected = groups.firstOrNull { it.root.id == event }
    val configured = remember(pack, draft) { draft.filter { it.pack == pack }.associateBy { it.event } }
    val known = remember(groups) { groups.flatMap { g -> g.stages.map { it.event.id } }.toSet() }
    val legacy = remember(configured, known) { configured.values.filter { it.event !in known } }
    val special=data?.special?.get(pack).orEmpty()
    val groupList = when (filter) {
        1 -> groups.filterNot { it.isMultiStage }
        2 -> groups.filter { it.isMultiStage }
        3 -> groups.filter { it.root.id in special }
        else -> groups.sortedByDescending { it.root.id in special }
    }
    fun remove(id: Int) { draft = draft.filterNot { it.pack == pack && it.event == id } }
    fun choose(id: Int, caption: String) {
        if (draft.size < CruisePackEventChoices.LIMIT || id in configured) {
            val rule = CruisePackEventChoice(pack, id, caption)
            draft = draft.filterNot { it.pack == pack && it.event == id } + rule
        }
    }
    fun back() {
        when {
            event != 0 -> event = 0
            pack != 0 -> { pack = 0; filter = 0 }
            else -> onDismiss()
        }
    }
    CruiseFullScreenDialog(::back) {
        BackHandler(pack != 0, onBack = ::back)
        Surface(Modifier.fillMaxSize(), color = C.Background, contentColor = C.Ink) {
            Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 1040.dp).fillMaxSize()) {
                    Box(Modifier.padding(horizontal = 20.dp)) {
                        val title = selected?.root?.title ?: if (pack == 0) "卡包事件选项" else themes[pack]?.name ?: "卡包 #$pack"
                        CruiseHeader(title, ::back) {
                            CruiseAction("完成",CruiseIcon.Check,Modifier.testTag("pack-event-save"),primary=true) {
                                if (draft != rules) onChange(draft)
                                onDismiss()
                            }
                        }
                    }
                    if (pack == 0) {
                        LazyVerticalGrid(GridCells.Adaptive(132.dp), Modifier.weight(1f).testTag("pack-event-theme-grid"),
                            contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            item("intro", span = { GridItemSpan(maxLineSpan) }) {
                                CruisePanel {
                                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                                            Text("选择卡包",style=MaterialTheme.typography.titleMedium)
                                            Text(if(draft.isEmpty())"尚未指定事件" else "${counts.size} 个卡包 · 已设 ${draft.size} 条",
                                                color=C.Muted,style=MaterialTheme.typography.bodyMedium)
                                        }
                                        CruiseAction(if(busy)"读取中" else "同步事件",CruiseIcon.Sync,busy=busy) { refresh++ }
                                    }
                                    EventRuleExchange(draft){ draft=it }
                                    notice?.let { CruiseCatalogStatus(it,failed) }
                                }
                            }
                            if (data == null) item("load", span = { GridItemSpan(maxLineSpan) }) {
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                            }
                            if (data != null && packIds.isEmpty()) item("empty", span = { GridItemSpan(maxLineSpan) }) {
                                Text("卡包目录暂时无法读取。", style = MaterialTheme.typography.bodyMedium, color = C.Muted)
                            }
                            items(packIds, key = { it }) { id ->
                                val n = data?.membership?.get(id)?.size
                                CruiseThemeTile(id, themes[id]?.name ?: "卡包 #$id", themes[id],
                                    badge = counts[id]?.let { "已设 $it 条" }, highlighted = id in counts,
                                    subtitle = n?.let { "$it 个事件" } ?: "清单未验证",
                                    modifier = Modifier.testTag("pack-event-pack-$id")) { pack = id }
                            }
                        }
                    } else {
                        key(pack, event) {
                            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(20.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (selected == null) {
                                    item("summary") {
                                        CruisePanel {
                                            Text("所属事件 · ${groups.size} 个", style = MaterialTheme.typography.titleSmall)
                                            Text("按卡包和事件阶段匹配。未指定时选首个可读选项。",
                                                style = MaterialTheme.typography.bodyMedium, color = C.Muted)
                                            val labels=listOf("全部","单阶段","多阶段") + if(special.isEmpty())emptyList() else listOf("专属")
                                            CruiseSegments(labels,filter){filter=it}
                                            val expected = data?.membership?.get(pack)
                                            when {
                                                expected == null -> Text("这个卡包的事件清单尚未验证。", style = MaterialTheme.typography.bodySmall, color = C.Muted)
                                                expected.isEmpty() -> Text("暂无可列出的卡包事件。", style = MaterialTheme.typography.bodySmall, color = C.Muted)
                                                groups.size < expected.size -> Text("部分事件暂缺唯一选项，可先更新汉化资源。", style = MaterialTheme.typography.bodySmall, color = C.Muted)
                                            }
                                            if (groupList.isEmpty() && groups.isNotEmpty()) Text("此分类暂无事件。",
                                                style = MaterialTheme.typography.bodySmall, color = C.Muted)
                                        }
                                    }
                                    items(groupList, key = { "event-${it.root.id}" }) { group ->
                                        val applied = group.stages.count { it.event.id in configured }
                                        Surface(shape = RoundedCornerShape(18.dp), color = C.Panel, border = BorderStroke(1.dp, C.Line)) {
                                            Row(Modifier.fillMaxWidth().testTag("pack-event-event-${group.root.id}")
                                                .rowPress(role = Role.Button) { event = group.root.id }
                                                .padding(horizontal = 16.dp, vertical = 13.dp),
                                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                    Text((if(group.root.id in special)"专属 · " else "")+group.root.title, style = MaterialTheme.typography.titleSmall)
                                                    Text(if (group.isMultiStage) "多阶段 · ${group.stages.size} 个可配置阶段/分支" else "单阶段",
                                                        style = MaterialTheme.typography.labelMedium, color = C.Muted)
                                                }
                                                if (applied > 0) Text("已设 $applied 条", style = MaterialTheme.typography.labelMedium, color = C.Accent)
                                                Text("›", color = C.Muted, style = MaterialTheme.typography.titleLarge)
                                            }
                                        }
                                    }
                                    if (filter == 0) items(legacy, key = { "legacy-${it.event}" }) { rule ->
                                        CruisePanel {
                                            Text(data?.events?.get(rule.event)?.title ?: "事件 #${rule.event}", style = MaterialTheme.typography.titleSmall)
                                            Text("已有规则：${CruisePackEventChoices.key(rule.text)}", style = MaterialTheme.typography.bodySmall)
                                            Text("尚无可核对的选项。可保留规则，或恢复默认。", color = C.Muted, style = MaterialTheme.typography.bodySmall)
                                            StageReset(true) { remove(rule.event) }
                                        }
                                    }
                                } else {
                                    item("stage-intro") {
                                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                            if (selected.isMultiStage) {
                                                Text("多阶段事件", style = MaterialTheme.typography.titleSmall)
                                                Text("每个阶段或分支可单独配置。只有实际进入对应分支时，其设置才生效。",
                                                    style = MaterialTheme.typography.bodyMedium, color = C.Muted)
                                            }
                                            if (draft.size >= CruisePackEventChoices.LIMIT) Text("已达到规则上限；可修改或清除已有选项。",
                                                style = MaterialTheme.typography.bodySmall, color = C.Accent)
                                        }
                                    }
                                    items(selected.stages, key = { "stage-${it.event.id}" }) { stage ->
                                        val peers = selected.stages.filter { it.depth == stage.depth }
                                        val label = if (!selected.isMultiStage) "事件选项"
                                            else if (stage.depth == 0) "初始选择"
                                            else if (peers.size == 1) "后续选择 · 第 ${stage.depth + 1} 阶段"
                                            else "后续选择 · 第 ${stage.depth + 1} 阶段 · 分支 ${peers.indexOf(stage) + 1}"
                                        val rule = configured[stage.event.id]
                                        StageChoices(stage.event, label, stage.event.title.takeIf { stage.depth > 0 && it != selected.root.title },
                                            rule, rule != null || draft.size < CruisePackEventChoices.LIMIT,
                                            { remove(stage.event.id) }, { choose(stage.event.id, it) })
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

@Composable private fun StageReset(configured: Boolean, onReset: () -> Unit) {
    TextButton(onReset, enabled = configured, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
        Text(if (configured) "恢复默认" else "默认", style = MaterialTheme.typography.labelMedium,
            color = if (configured) C.Accent else C.Muted, maxLines = 1)
    }
}

@Composable private fun StageChoices(
    entry: CruisePackEventCatalog.Event, heading: String, subtitle: String?, rule: CruisePackEventChoice?,
    enabled: Boolean, onReset: () -> Unit, onChoose: (String) -> Unit
) {
    val selected = rule?.text?.let(CruisePackEventChoices::key)
    CruisePanel {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(heading, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            StageReset(rule != null, onReset)
        }
        subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = C.Muted) }
        if (selected != null && entry.options.none { CruisePackEventChoices.key(it.message) == selected }) {
            Text("已有规则：$selected", color = C.Muted, style = MaterialTheme.typography.bodySmall)
        }
        Column(Modifier.selectableGroup(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            entry.options.forEachIndexed { i, option ->
                val active = selected == CruisePackEventChoices.key(option.message)
                Row(Modifier.fillMaxWidth().testTag("pack-event-choice-${entry.id}-$i")
                    .clip(RoundedCornerShape(14.dp)).background(if(active)C.AccentSoft else C.Background)
                    .selectable(active, enabled = enabled, role = Role.RadioButton) { onChoose(option.message) }
                    .heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
