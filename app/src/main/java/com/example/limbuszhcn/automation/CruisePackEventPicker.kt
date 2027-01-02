package com.example.limbuszhcn.automation

import com.example.limbuszhcn.guideTarget

import com.example.limbuszhcn.ui.theme.rowPress
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.saveable.rememberSaveable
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

@Composable internal fun CruisePackEventOption(value: MirrorStrategy, editable: Boolean, open: () -> Unit) {
    Surface(onClick=open,modifier=Modifier.fillMaxWidth().testTag("pack-event-open"),enabled=editable,
        shape=RoundedCornerShape(14.dp),color=C.AccentSoft) {
        Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            CruiseGlyph(CruiseIcon.Plans,C.OnAccentSoft,Modifier.size(21.dp))
            Text("卡包事件选项",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall,color=C.OnAccentSoft)
            Text(if(value.eventChoices.isEmpty())"默认" else "已设 ${value.eventChoices.size} 条",color=C.OnAccentSoft)
            Text("›",color=C.OnAccentSoft,style=MaterialTheme.typography.titleLarge)
        }
    }
}

private data class PackEventCatalogData(
    val packs: List<CruiseTheme>,
    val membership: Map<Int, List<Int>>,
    val special: Map<Int, Set<Int>>,
    val battles: Map<Int, List<Int>>,
    val links: Map<Int, List<Int>>,
    val events: Map<Int, CruisePackEventCatalog.Event>
)

@Composable internal fun CruisePackEventPicker(
    rules: List<CruisePackEventChoice>, onDismiss: () -> Unit, onChange: (List<CruisePackEventChoice>) -> Unit
) {
    val context = LocalContext.current.applicationContext
    var catalog by remember { mutableStateOf<PackEventCatalogData?>(null) }
    var pack by rememberSaveable { mutableIntStateOf(0) }
    var event by rememberSaveable { mutableIntStateOf(0) }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var packQuery by rememberSaveable { mutableStateOf("") }
    var packDifficulty by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var packFloor by rememberSaveable { mutableIntStateOf(0) }
    val packGrid = rememberLazyGridState()
    val packFloorRow = rememberLazyListState()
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
            val map=runCatching{CruisePackEventCatalog.parseMembership(index)}.getOrDefault(emptyMap())
            val battles=runCatching {
                CruisePackEventCatalog.parseMembership(index.optJSONObject("battle")?:CruisePackEventCatalog.battleIndex(context))
            }.getOrDefault(emptyMap())
            val membership=CruisePackEventCatalog.addBattles(map,battles)
            PackEventCatalogData(
                result?.themes.orEmpty(),
                membership,
                runCatching { CruisePackEventCatalog.special(index,membership) }.getOrDefault(emptyMap()),
                battles,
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
    val shared=pack==CruisePackEventChoices.SHARED
    val sharedCounts=remember(data) { CruisePackEventCatalog.sharedCounts(data?.membership.orEmpty()) }
    val membership=remember(data) {
        data?.membership.orEmpty()+(CruisePackEventChoices.SHARED to sharedCounts.keys.toList())
    }
    val common=remember(draft) {
        draft.filter { it.pack==CruisePackEventChoices.SHARED }.associateBy { it.event }
    }
    val overrides=remember(draft) { draft.filter { it.pack>0 }.groupingBy { it.event }.eachCount() }
    var search by rememberSaveable(pack) { mutableStateOf("") }
    val themes = remember(data) { data?.packs.orEmpty().associateBy { it.id } }
    val counts = remember(draft) { draft.filter { it.pack>0 }.groupingBy { it.pack }.eachCount() }
    // Freeze the initial order so saving one rule does not move the card out of view.
    val pinned = remember { rules.map { it.pack }.filter { it>0 }.toSet() }
    val packIds = remember(themes, counts, data) {
        (pinned + themes.keys + counts.keys).filter { it in themes || it in counts }.sortedWith(
            compareBy<Int> { if (it in pinned) 0 else if (!data?.membership?.get(it).isNullOrEmpty()) 1 else 2 }
        )
    }
    val visiblePacks = remember(packIds,themes,packQuery,packDifficulty,packFloor) {
        packIds.filter { matchesThemePack(it,themes[it],packQuery,packDifficulty,packFloor) }
    }
    val groups = remember(pack, data) {
        if (data == null || pack == 0) emptyList()
        else CruisePackEventCatalog.groupsForPack(pack, membership, data.links, data.events)
    }
    val selected = groups.firstOrNull { it.root.id == event }
    val configured = remember(pack, draft) { draft.filter { it.pack == pack }.associateBy { it.event } }
    val known = remember(groups) { groups.flatMap { g -> g.stages.map { it.event.id } }.toSet() }
    val legacy = remember(configured, known) { configured.values.filter { it.event !in known } }
    val special=data?.special?.get(pack).orEmpty()
    val combat=remember(data,pack) {
        if(shared)data?.battles.orEmpty().values.flatten().toSet() else data?.battles?.get(pack).orEmpty().toSet()
    }
    val groupList = remember(groups,filter,search,special,combat) {
        val query=search.trim()
        val visible=when (filter) {
        1 -> groups.filterNot { it.isMultiStage }
        2 -> groups.filter { it.isMultiStage }
        3 -> groups.filter { it.root.id in if(combat.isNotEmpty())combat else special }
        4 -> groups.filter { it.root.id in special }
        else -> groups.sortedByDescending { it.root.id in special }
        }
        if(query.isEmpty())visible else visible.filter { g ->
            g.stages.any { stage -> stage.event.title.contains(query,true) ||
                stage.event.options.any { it.label.contains(query,true) } }
        }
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
                        val title = selected?.root?.title ?: if (pack == 0) "卡包事件选项" else if(shared)"共用事件" else themes[pack]?.name ?: "卡包 #$pack"
                        CruiseHeader(title, ::back,"events") {
                            CruiseAction(if(event!=0)"保存" else "完成",CruiseIcon.Check,Modifier.testTag("pack-event-save"),primary=true) {
                                if (draft != rules) onChange(draft)
                                back()
                            }
                        }
                    }
                    if (pack == 0) {
                        LazyVerticalGrid(GridCells.Adaptive(132.dp), Modifier.weight(1f).testTag("pack-event-theme-grid"),
                            state = packGrid, contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            item("intro", span = { GridItemSpan(maxLineSpan) }) {
                                CruisePanel {
                                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                                            Text("选择卡包",Modifier.guideTarget("事件选择"),style=MaterialTheme.typography.titleMedium)
                                            Text(if(draft.isEmpty())"尚未指定事件" else "共用 ${common.size} 条 · 单包 ${draft.size-common.size} 条",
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
                            if(sharedCounts.isNotEmpty()||common.isNotEmpty())item("shared",span={GridItemSpan(maxLineSpan)}) {
                                Surface(onClick={pack=CruisePackEventChoices.SHARED},
                                    modifier=Modifier.fillMaxWidth().testTag("pack-event-shared"),
                                    color=C.AccentSoft,shape=RoundedCornerShape(18.dp)) {
                                    Row(Modifier.padding(16.dp),verticalAlignment=Alignment.CenterVertically,
                                        horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                                        CruiseGlyph(CruiseIcon.Plans,C.OnAccentSoft,Modifier.size(24.dp))
                                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                                            Text("共用事件",Modifier.guideTarget("共用事件"),style=MaterialTheme.typography.titleMedium,color=C.OnAccentSoft)
                                            Text("设置一次，所有遇到该事件的卡包都生效。单包设置优先。",
                                                style=MaterialTheme.typography.bodyMedium,color=C.OnAccentSoft)
                                        }
                                        Text("${sharedCounts.size} 项  ›",style=MaterialTheme.typography.titleSmall,color=C.OnAccentSoft)
                                    }
                                }
                            }
                            item("pack-filters",contentType="search",span={GridItemSpan(maxLineSpan)}) {
                                CruiseThemeFilters(packQuery,{packQuery=it},packDifficulty,packFloor,
                                    allowAll=true,floorState=packFloorRow) { mode,n->packDifficulty=mode;packFloor=n }
                            }
                            if(packIds.isNotEmpty() && visiblePacks.isEmpty())item("no-match",span={GridItemSpan(maxLineSpan)}) {
                                Column(Modifier.fillMaxWidth().padding(vertical=12.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                                    Text("没有符合条件的卡包",color=C.Muted,style=MaterialTheme.typography.bodyMedium)
                                    TextButton({packDifficulty=null;packFloor=0;packQuery=""}){Text("重置筛选")}
                                }
                            }
                            items(visiblePacks, key = { it }) { id ->
                                val n = data?.membership?.get(id)?.size
                                CruiseThemeTile(id, themes[id]?.name ?: "卡包 #$id", themes[id],
                                    badge = counts[id]?.let { "已设 $it 条" }, highlighted = id in counts,
                                    subtitle = n?.let { "$it 个事件" } ?: "清单未验证",
                                    modifier = Modifier.testTag("pack-event-pack-$id")) { pack = id }
                            }
                        }
                    } else {
                        key(pack) {
                            val eventList = rememberLazyListState()
                            val stageList = key(event) { rememberLazyListState() }
                            LazyColumn(Modifier.weight(1f).fillMaxWidth()
                                .testTag(if(selected==null)"pack-event-list" else "pack-event-stages"),
                                state = if(selected==null)eventList else stageList, contentPadding = PaddingValues(20.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (selected == null) {
                                    item("summary") {
                                        CruisePanel {
                                            Text((if(shared)"共用事件" else "卡包事件")+" · ${groups.size} 个", style = MaterialTheme.typography.titleSmall)
                                            Text(if(shared)"按覆盖的卡包数量排列。各阶段分别设置，保留单包例外。"
                                                else "本包设置优先。未设置时跟随共用规则，再按任务策略选择。",
                                                style = MaterialTheme.typography.bodyMedium, color = C.Muted)
                                            if(groups.isNotEmpty())OutlinedTextField(search,{search=it.take(80)},
                                                modifier=Modifier.fillMaxWidth(),singleLine=true,shape=RoundedCornerShape(14.dp),
                                                placeholder={Text("查找事件或选项")})
                                            val labels=listOf("全部","单阶段","多阶段") + listOfNotNull("战斗".takeIf{combat.isNotEmpty()},"专属".takeIf{special.isNotEmpty()})
                                            CruiseSegments(labels,filter){filter=it}
                                            val expected = membership[pack]
                                            when {
                                                expected == null -> Text("这个卡包的事件清单尚未验证。", style = MaterialTheme.typography.bodySmall, color = C.Muted)
                                                expected.isEmpty() -> Text("暂无可列出的卡包事件。", style = MaterialTheme.typography.bodySmall, color = C.Muted)
                                                groups.size < expected.size -> Text("部分事件暂缺唯一选项，可先更新汉化资源。", style = MaterialTheme.typography.bodySmall, color = C.Muted)
                                            }
                                            if (groupList.isEmpty() && groups.isNotEmpty()) Text(if(search.isBlank())"此分类暂无事件。" else "没有匹配的事件。",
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
                                                    Text((when(group.root.id) { in combat->"战斗 · "; in special->"专属 · "; else->"" })+group.root.title, style = MaterialTheme.typography.titleSmall)
                                                    val sharedHint=if(shared)"${sharedCounts[group.root.id]} 个卡包 · "
                                                        else if(group.stages.any { it.event.id in common && it.event.id !in configured })"跟随共用 · " else ""
                                                    Text(sharedHint+if (group.isMultiStage) "多阶段 · ${group.stages.size} 个阶段或分支" else "单阶段",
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
                                            if (draft.size >= CruisePackEventChoices.LIMIT) Text("已达到规则上限，可修改或清除已有选项。",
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
                                            rule, if(shared)null else common[stage.event.id],
                                            if(shared)overrides[stage.event.id]?:0 else 0,
                                            rule != null || draft.size < CruisePackEventChoices.LIMIT,
                                            { remove(stage.event.id) }, { choose(stage.event.id, it) },
                                            { draft=CruisePackEventChoices.followShared(draft,stage.event.id) })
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

@Composable private fun StageReset(configured: Boolean, inherited:Boolean=false, onReset: () -> Unit) {
    TextButton(onReset, enabled = configured, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
        Text(if(inherited) "跟随共用" else if (configured) "恢复默认" else "默认", style = MaterialTheme.typography.labelMedium,
            color = if (configured) C.Accent else C.Muted, maxLines = 1)
    }
}

@Composable private fun StageChoices(
    entry: CruisePackEventCatalog.Event, heading: String, subtitle: String?, rule: CruisePackEventChoice?,
    sharedRule:CruisePackEventChoice?, overrideCount:Int,
    enabled: Boolean, onReset: () -> Unit, onChoose: (String) -> Unit, onMerge: () -> Unit
) {
    val selected = (rule?:sharedRule)?.text?.let(CruisePackEventChoices::key)
    CruisePanel {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(heading, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            StageReset(rule != null, sharedRule!=null, onReset)
        }
        if(overrideCount>0) {
            var review by remember(entry.id,rule,overrideCount){mutableStateOf(false)}
            Surface(shape=RoundedCornerShape(14.dp),color=C.AccentSoft,contentColor=C.OnAccentSoft) {
                Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text("$overrideCount 个卡包有单独设置",style=MaterialTheme.typography.titleSmall)
                    if(rule==null || entry.options.none { CruisePackEventChoices.key(it.message)==selected }) {
                        Text("选好共用选项后，可一并替换这些卡包在本阶段的选择。",style=MaterialTheme.typography.bodyMedium)
                    } else if(review) {
                        Text("移除这 $overrideCount 处单独设置，今后都跟随本阶段的共用选项。其他阶段保持不变。",
                            style=MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            Button(onClick=onMerge,modifier=Modifier.weight(1f).testTag("shared-accept-${entry.id}")) { Text("统一应用") }
                            OutlinedButton(onClick={review=false},modifier=Modifier.weight(1f)) { Text("取消") }
                        }
                    } else {
                        Text("默认保留这些例外。",style=MaterialTheme.typography.bodyMedium)
                        OutlinedButton(onClick={review=true},modifier=Modifier.fillMaxWidth().testTag("shared-merge-${entry.id}")) {
                            Text("让这些卡包也跟随共用")
                        }
                    }
                }
            }
        }
        if(sharedRule!=null)Text(if(rule!=null)"本包优先，点「跟随共用」可移除例外。"
            else "当前沿用共用选择。改选仅对本包生效。",color=C.Muted,style=MaterialTheme.typography.bodyMedium)
        subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = C.Muted) }
        if (selected != null && entry.options.none { CruisePackEventChoices.key(it.message) == selected }) {
            Text("已保存「$selected」", color = C.Muted, style = MaterialTheme.typography.bodySmall)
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
