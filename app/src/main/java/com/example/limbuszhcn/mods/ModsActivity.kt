package com.example.limbuszhcn.mods

import com.example.limbuszhcn.ui.theme.rowPress
import android.content.Intent
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.example.limbuszhcn.*
import com.example.limbuszhcn.automation.CruiseHeader
import com.example.limbuszhcn.automation.CruiseIcon
import com.example.limbuszhcn.automation.CruiseTabs
import com.example.limbuszhcn.automation.DeckTabs
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import com.example.limbuszhcn.container.AndroidContainerRuntimeFactory
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import com.example.limbuszhcn.translation.AiSettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// The overlay service and the activity share a host process. Guest reads use
// the atomic gate instead, never this UI invalidation counter.
private var extensionRevision by mutableIntStateOf(0)

internal fun changeExtension(context:android.content.Context, gate:ExtensionGate, on:Boolean):Boolean {
    return runCatching {
        gate.set(context.filesDir.toPath(),on)
        extensionRevision++
        true
    }.getOrDefault(false)
}

@Composable private fun extensionOn(gate:ExtensionGate):Boolean {
    val context=LocalContext.current
    return remember(gate,extensionRevision) { gate.enabled(context.filesDir.toPath()) }
}

@Composable private fun ExtensionSwitch(gate:ExtensionGate, busy:Boolean=false,compact:Boolean=false) {
    ExtensionControl(gate) { checked, change ->
        Switch(checked=checked,enabled=!busy,onCheckedChange=change,
            modifier=Modifier.padding(end=if(compact)0.dp else 16.dp).guideTarget(if(gate==ExtensionGate.MODS)"Mod 总开关" else "音乐总开关")
                .semantics { contentDescription=gate.label+"开关" })
    }
}

@Composable internal fun ExtensionControl(gate:ExtensionGate, content:@Composable (Boolean,(Boolean)->Unit)->Unit) {
    val context=LocalContext.current
    var confirm by remember(gate){mutableStateOf(false)}
    fun change(on:Boolean) {
        val text = if (!changeExtension(context,gate,on)) "未能保存开关，请重试"
        else if(on) "已启用${gate.label}，游戏会按当前选择加载"
        else "已关闭${gate.label}，缓存的内容在重新加载时还原"
        android.widget.Toast.makeText(context,text,android.widget.Toast.LENGTH_SHORT).show()
    }
    content(extensionOn(gate)) { if(it)confirm=true else change(false) }
    if(confirm) EnableRiskDialog(
        title="启用"+gate.label,
        message=if(gate==ExtensionGate.MODS)
            "Mod 会替换游戏资源，可能导致闪退、显示异常或账号受限。请只导入可信来源的文件。"
            else "自定义音乐会替换登录页或大厅的原声，可能出现无声、播放异常或账号受限。请使用有权使用的音频。",
        onDismiss={confirm=false}, onEnable={confirm=false;change(true)})
}

@Composable internal fun ModsEntry() {
    val context = LocalContext.current
    DetailActionSection("扩展") {
        ExtensionGate.entries.forEach { gate ->
            Row(Modifier.fillMaxWidth().rowPress {
                context.startActivity(Intent(context,ModsActivity::class.java).putExtra("music",gate==ExtensionGate.MUSIC))
            }.heightIn(min=64.dp),verticalAlignment=Alignment.CenterVertically) {
                Row(Modifier.weight(1f).padding(horizontal=16.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                    IconTile(if(gate==ExtensionGate.MODS)Glyph.Apps else Glyph.Music)
                    Text(gate.label,style=MaterialTheme.typography.titleSmall,modifier=Modifier.weight(1f))
                    LauncherGlyph(Glyph.Chevron,C.Muted,Modifier.size(17.dp))
                }
                ExtensionSwitch(gate)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
class ModsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LimbusZhCNTheme(firstVisits=true) { Box(Modifier.fillMaxSize()) {
                    ModWorkspace(intent.getBooleanExtra("music",false),close=::finish)
                    com.example.limbuszhcn.CommunityCompanion()
                    com.example.limbuszhcn.automation.CruiseShelfHost()
                } }
        }
    }
}

@Composable internal fun ComponentActivity.ModWorkspace(music:Boolean=false,embedded:Boolean=false,quick:Boolean=false,front:Boolean=true,arriving:Boolean=front,close:()->Unit) {
    val controller=remember(this) { ModWorkspaceController(this) }
    val visible by rememberUpdatedState(front)
    DisposableEffect(controller) {
        var stopped=false
        val observer=LifecycleEventObserver { _,event ->
            if(event==Lifecycle.Event.ON_STOP) {
                stopped=true
                if(!isChangingConfigurations)releaseModThumbnails()
            }
            // Adding an observer to a resumed Activity delivers ON_RESUME
            // synchronously. Only a genuine return needs a second library read.
            if(event==Lifecycle.Event.ON_RESUME && stopped){
                stopped=false
                if(visible)controller.resume()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer);controller.detach() }
    }
    controller.Content(music,embedded,quick,front,arriving,close)
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
private class ModWorkspaceController(private val host:ComponentActivity) {
    private val filesDir get()=host.filesDir
    private val applicationContext get()=host.applicationContext
    private val lifecycleScope get()=host.lifecycleScope
    private val contentResolver get()=host.contentResolver
    private val store by lazy { ModStore(filesDir.toPath().resolve("mods")) }
    private val runtime by lazy { AndroidContainerRuntimeFactory.create(applicationContext,filesDir.toPath().resolve("container-workspace")) }
    private var packages by mutableStateOf<List<ModStore.Package>>(emptyList())
    private var conflicts by mutableStateOf<List<ModActivation.Conflict>>(emptyList())
    private var launchSkipped by mutableStateOf(false)
    private var launchOmitted by mutableStateOf(0)
    private var busy by mutableStateOf(false)
    private var message by mutableStateOf("")
    private var error by mutableStateOf(false)
    private data class Compatibility(val packageId: String, val category: ModActivation.Category, val message: String) {
        val aiIssue get() = ModAiCompatibility.issueFor(category)
    }
    private var diagnosis by mutableStateOf<Compatibility?>(null)


    private var loaded by mutableStateOf(false)
    private var reading:kotlinx.coroutines.Job?=null
    fun detach(){refreshId++;reading?.cancel();reading=null}

    @Composable fun Content(music:Boolean,embedded:Boolean,quick:Boolean,front:Boolean,arriving:Boolean,close:()->Unit) {
        key(host) {
            var remove by remember { mutableStateOf<ModStore.Package?>(null) }
            var expanded by remember { mutableStateOf<String?>(null) }
            var exporting by remember { mutableStateOf<String?>(null) }
            var confirmAi by remember { mutableStateOf(false) }
            val pager = rememberPagerState(initialPage=if(music)1 else 0) { 2 }
            val modsOn=extensionOn(ExtensionGate.MODS)
            val musicOn=extensionOn(ExtensionGate.MUSIC)
            val scope = rememberCoroutineScope()
            val room=listenRoom(if(front)pager.currentPage else -1)
            LaunchedEffect(modsOn,musicOn) {room.stop()}
            // A partially visible destination can read metadata. Merely laying
            // it out cannot import resources or start music.
            val requested=!quick || front || arriving
            LaunchedEffect(modsOn,requested) {
                if(!modsOn){
                    detach()
                    packages=emptyList();conflicts=emptyList();expanded=null;diagnosis=null;loaded=false
                } else if(requested && !busy)refresh()
            }
            var category by remember { mutableStateOf(ModCategory.All) }
            // Keep the category animation above the grid. Recycling the header while
            // scrolling back to the top must not start a second animation.
            val progress=remember(category){androidx.compose.animation.core.Animatable(0f)}
            LaunchedEffect(progress){progress.animateTo(1f,androidx.compose.animation.core.tween(640))}
            val visible=remember(packages,category){packages.withIndex().filter { category.includes(it.value) }}
            val duplicates=remember(packages){packages.groupingBy{it.name}.eachCount().filterValues{it>1}.keys}
            val overlapCounts=remember(conflicts){conflicts.flatMap{it.ownerIds}.groupingBy{it}.eachCount()}
            val showMusic = pager.currentPage == 1
            val musicGridState = rememberLazyGridState()
            val gridState = rememberLazyGridState()
            var showImportResult by remember { mutableStateOf(false) }
            // Scroll when the keyed receipt is in the grid, not before the import.
            LaunchedEffect(busy, showImportResult, diagnosis) {
                if (!busy && (showImportResult || diagnosis != null)) {
                    gridState.scrollToItem(0)
                    showImportResult = false
                }
            }
            val exportPicker=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
                val id=exporting;exporting=null
                if(uri!=null&&id!=null)work("正在导出 Mod") {store.export(id,requireNotNull(contentResolver.openOutputStream(uri)));"Mod 已导出"}
            }
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { picked ->
                if(picked.isNotEmpty()) {
                    diagnosis=null;expanded=null;category=if(category==ModCategory.Fonts)ModCategory.Fonts else ModCategory.All
                    showImportResult = true
                    val uris=picked.distinct()
                    work("正在导入 Mod") {
                        var added=0;var duplicates=0;var projected=0;val failed=mutableListOf<String>()
                        for((i,uri) in uris.withIndex())try {
                            withContext(Dispatchers.Main){message="正在检查 ${i+1} / ${uris.size}"}
                            require(uri.scheme=="content") { "请通过系统文件选择器导入 Mod" }
                            // A document provider can allow streaming without a display name.
                            val name = try {
                                contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use { c ->
                                    if(c.moveToFirst() && c.columnCount > 0) c.getString(0) else null
                                }
                            } catch (e: CancellationException) { throw e }
                              catch (_: Exception) { null }
                            val input = requireNotNull(contentResolver.openInputStream(uri)) { "无法读取所选文件，请先下载到本机再导入" }
                            val batch = store.importForGame(input, name?.takeIf { it.isNotBlank() } ?: "Mod.zip",
                                {runtime.storage().resourceMigrationRoots().values}) { source, output ->
                                try {
                                    MusicWavConverter.convert(source.toFile(), output.toFile())
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: IllegalArgumentException) {
                                    throw e
                                } catch (e: MusicSizeLimit) {
                                    throw e
                                } catch (e: Exception) {
                                    throw IllegalArgumentException("事件音频解码失败。请检查音频文件和剩余空间。", e)
                                }
                            }
                            failed += batch.skipped
                            val single = uris.size == 1 && batch.items.size == 1 && batch.skipped.isEmpty()
                            for (imported in batch.items) {
                                val item = imported.item
                                PersistentDiagnosticLog.info("LimbusMods", "stage=save result=ok duplicate=${imported.duplicate} enabled=${item.enabled} kinds=${item.kinds.joinToString { it.name }}")
                                if (single || i == 0) withContext(Dispatchers.Main) {
                                    category = if (item.font != null) ModCategory.Fonts else ModCategory.All
                                    if (item.font != null) expanded = item.id
                                    if (single && !item.enabled && item.font == null) {
                                        message = "已保存，正在检查兼容性"
                                        refresh()
                                    }
                                }
                                if (imported.duplicate) duplicates++ else added++
                                if (item.artworkNote != null) projected++
                                if (single) return@work checkCandidate(item, imported.duplicate)
                            }
                        } catch(e:CancellationException){throw e}
                        catch(e:Exception) {
                            val (reason, detail) = when (e) {
                                is SecurityException -> "permission" to "无法访问文件，请重新选择本地文件"
                                is java.util.zip.ZipException -> "zip" to "ZIP 目录无法读取，请检查压缩包是否完整"
                                is java.io.IOException -> "io" to "文件读写失败，请确认文件已下载且存储空间充足"
                                is org.json.JSONException -> "json" to "Mod 清单或 JSON 数据格式有误，请检查必填字段"
                                is IllegalArgumentException -> "validation" to (e.message ?: "无法识别所选文件，请检查 Mod 格式")
                                else -> "other" to "导入未完成，请检查文件格式或重新选择文件"
                            }
                            PersistentDiagnosticLog.info("LimbusMods", "stage=save result=failed reason=$reason")
                            if(uris.size==1) throw IllegalArgumentException(detail, e)
                            failed.add(detail.take(100))
                        }
                        listOfNotNull("新增 $added 个",
                            if(projected>0)"其中 $projected 个为画面兼容，详情可查实际转换内容" else null,
                            if(duplicates>0)"已跳过 $duplicates 个重复项" else null,
                            if(failed.isNotEmpty())"${failed.size} 个失败 · ${failed.first()}" else null).joinToString("  ·  ")
                    }
                }
            }
            Surface(Modifier.fillMaxSize(),color=C.Background,contentColor=C.Ink) {
                BoxWithConstraints(Modifier.fillMaxSize().then(if(embedded||quick)Modifier else Modifier.safeDrawingPadding()),contentAlignment=Alignment.TopCenter) {
                    val gutter=if(embedded||quick)0.dp else if(maxWidth<400.dp)16.dp else 24.dp
                    val wide=maxWidth>=840.dp && maxWidth>maxHeight && LocalDensity.current.fontScale<=1.3f
                    val importFile={picker.launch(arrayOf("*/*"))}
                    Column(Modifier.widthIn(max=if(quick&&!wide)680.dp else 1120.dp).fillMaxSize().padding(horizontal=gutter)
                        .quickPageBoundary(pager,quick && front && !busy)) {
                        if(!quick)CruiseHeader(if(embedded)"Mod 与音乐" else "Mod 与背景音乐",close,if(showMusic)"music" else "mods",autoGuide=front && !pager.isScrollInProgress) {
                            if (!showMusic && modsOn) FilledTonalButton(onClick=importFile,modifier=Modifier.guideTarget("导入 Mod"),enabled=!busy) {
                                LauncherGlyph(Glyph.Import,C.Accent,Modifier.size(18.dp))
                                Spacer(Modifier.width(7.dp));Text("导入")
                            }
                        }
                        val switchTab:(Int)->Unit={tab->scope.launch { pager.animateScrollToPage(tab) }}
                        if(quick)Spacer(Modifier.height(8.dp))
                        if(embedded||quick)DeckTabs(listOf("Mod","背景音乐"),pager.currentPage,
                            position={pager.currentPage+pager.currentPageOffsetFraction},select=switchTab)
                        else CruiseTabs(listOf("Mod" to CruiseIcon.Library, "背景音乐" to CruiseIcon.Music),pager.currentPage,switchTab)
                        val gate=if(showMusic)ExtensionGate.MUSIC else ExtensionGate.MODS
                        val enabled=if(showMusic)musicOn else modsOn
                        if(quick) {
                            QuickModHeader(showMusic,!showMusic && modsOn,busy,front && !pager.isScrollInProgress,importFile){
                                ExtensionSwitch(gate,busy,compact=true)
                            }
                        } else Row(Modifier.fillMaxWidth().padding(top=if(embedded)0.dp else 12.dp),
                            verticalAlignment=Alignment.CenterVertically) {
                            Text(gate.label+if(enabled)"已启用" else "已关闭",Modifier.weight(1f),
                                style=MaterialTheme.typography.titleMedium,color=C.Ink)
                            ExtensionSwitch(gate,busy)
                        }
                        val musicStep=com.example.limbuszhcn.guideStep("music")
                        LaunchedEffect(musicStep){
                            if(musicStep>=0 && showMusic && musicOn)musicGridState.scrollToItem(if(musicStep==2)1 else 0)
                        }
                        HorizontalPager(
                            state = pager, modifier = Modifier.weight(1f).fillMaxWidth(),
                            verticalAlignment = Alignment.Top, beyondViewportPageCount = 0,
                            flingBehavior = PagerDefaults.flingBehavior(state = pager, snapPositionalThreshold = .25f)
                        ) { page ->
                            val enabled=if(page==1)musicOn else modsOn
                            if (!enabled) {
                                if(quick)InactiveExtension(page==1)
                                else Text("已保存的文件和选择会保留。启用后可管理与使用。",
                                    Modifier.padding(top=12.dp),style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                            } else if (page == 1) {
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(if (wide) 2 else 1),
                                    state = musicGridState,
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(vertical = 14.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    items(GameMusicSlot.entries, key = { it.name }) { slot -> GameMusicSlotCard(slot,room) }
                                }
                            } else Column(Modifier.fillMaxSize()) {
                                ModCategories(packages,category) { next->
                                    expanded=null;room.stop();category=next
                                    scope.launch { gridState.scrollToItem(0) }
                                }
                                if(busy) {
                                    Text(message.ifBlank{"正在核对 Mod"},color=C.Accent,
                                        style=MaterialTheme.typography.bodyMedium,modifier=Modifier.padding(top=6.dp))
                                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top=6.dp))
                                }
                                // Pin import errors above the grid: keyed scroll retention may keep a leading item off screen.
                                if(error && message.isNotBlank()) Box(Modifier.padding(top=8.dp)) {
                                    ModNotice(message, true)
                                }
                                LazyVerticalGrid(columns=GridCells.Fixed(if(wide)2 else 1),
                                    state=gridState, modifier=Modifier.weight(1f).fillMaxWidth(),
                                    contentPadding=PaddingValues(top=14.dp,bottom=24.dp),
                                    horizontalArrangement=Arrangement.spacedBy(12.dp),
                                    verticalArrangement=Arrangement.spacedBy(10.dp)) {
                                    if(embedded||quick)item(key="live",span={GridItemSpan(maxLineSpan)}) {
                                        LiveModReceipt(front && !showMusic && !busy)
                                    }
                                    if(!busy && !error && message.isNotBlank()) item(key="notice",span={GridItemSpan(maxLineSpan)}) {
                                        ModNotice(message,error)
                                    }
                                        item(key="library",span={GridItemSpan(maxLineSpan)}) {
                                            if(!loaded) {
                                                Box(Modifier.fillMaxWidth().heightIn(min=56.dp),contentAlignment=Alignment.Center) {
                                                    if(requested)LinearProgressIndicator(Modifier.fillMaxWidth())
                                                }
                                                return@item
                                            }
                                            val disableAll:()->Unit={
                                                work("正在停用") { store.changeSelection(store::disableAll){ apply(); GameFonts.stageLive(store) }; "已全部停用，缓存的资源将在重新加载时还原" }
                                            }
                                            if(quick)QuickLibraryCount(visible.size,packages.count{it.enabled},busy,::refresh,disableAll)
                                            else ModLibraryHeader(category,progress.asState(),visible.size,packages.count{it.enabled},busy,disableAll)
                                        }
                                        if (launchOmitted > 0) item(key="launchOmitted",span={GridItemSpan(maxLineSpan)}) {
                                            ModNotice("有 $launchOmitted 个包未通过兼容检查，本次整包跳过。其他兼容包不受影响，原选择已保留。",true)
                                        }
                                        if(launchSkipped) item(key="launchSkipped",span={GridItemSpan(maxLineSpan)}) {
                                            ModNotice("上次启动未加载 Mod：当前选择未通过兼容检查。原选择已保留。",true)
                                        }
                                        diagnosis?.let { issue -> item(key="diagnosis",span={GridItemSpan(maxLineSpan)}) {
                                            ModPanel {
                                                Text("兼容性检查未通过",style=MaterialTheme.typography.titleSmall,color=C.Error)
                                                Text(issue.message,style=MaterialTheme.typography.bodyMedium)
                                                Text(if(issue.aiIssue!=null) "本次检查未通过。可重新检测，或请 AI 分析兼容方案。"
                                                     else "原文件已保留，可在处理后重新检测。",style=MaterialTheme.typography.bodySmall,color=C.Muted)
                                                FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                                    TextButton(enabled=!busy,onClick={packages.find{it.id==issue.packageId}?.let { p ->
                                                        diagnosis=null; work("重新检查 Mod 兼容性") {checkCandidate(p)}
                                                    }}) { Text("重新检测",Modifier.guideTarget("重新检测")) }
                                                    packages.find { it.id == issue.packageId }?.let { original ->
                                                        ModCompatibleCopy.option(original)?.let { label ->
                                                            TextButton(enabled = !busy, onClick = {
                                                                work("正在另存兼容内容") {
                                                                    val copy = ModCompatibleCopy.create(store, original, runtime.storage().resourceMigrationRoots().values)
                                                                    checkCandidate(copy.item, copy.duplicate)
                                                                }
                                                            }) { Text(label) }
                                                        }
                                                    }
                                                    if(issue.aiIssue!=null) TextButton(enabled=!busy,onClick={confirmAi=true}) { Text("尝试 AI 兼容") }
                                                }
                                            }
                                        } }
                                        if(category==ModCategory.Fonts) item(key="fontRoles",span={GridItemSpan(maxLineSpan)}) {
                                            FontSelection(packages,busy) {
                                                work("正在恢复字体") { store.changeSelection(store::resetFonts){GameFonts.stageLive(store)}; "已切换到内置字体" }
                                            }
                                        }
                                        if(loaded && visible.isEmpty()) item(key="empty",span={GridItemSpan(maxLineSpan)}) {
                                            ModPanel {
                                                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                                                    IconTile(Glyph.Apps)
                                                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                                        Text(if(category==ModCategory.All)"还没有 Mod" else "尚无${category.caption}类 Mod",style=MaterialTheme.typography.titleMedium)
                                                        Text(if(category==ModCategory.Fonts)"导入含中文的 TTF、OTF 或 TTC 文件。可多选，TTC 读取首个字面。"
                                                            else "支持 ZIP、7z、carra、carra2、中文字体和 BYBUS Mod 包。",
                                                            style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                                                    }
                                                }
                                                Button(onClick=importFile,enabled=!busy){Text("导入 Mod",Modifier.guideTarget("导入 Mod"))}
                                            }
                                        }
                                        if(category!=ModCategory.Fonts && conflicts.isNotEmpty()) item(key="conflicts",span={GridItemSpan(maxLineSpan)}) {
                                            ModPanel {
                                                Text("${conflicts.size} 处资源覆盖冲突",style=MaterialTheme.typography.titleSmall,color=C.Accent)
                                                Text("同一资源由多个已启用 Mod 提供时，列表里靠后的优先。",style=MaterialTheme.typography.bodySmall,color=C.Muted)
                                                conflicts.map { it.packages }.distinct().take(4).forEach { pair ->
                                                    Text(pair.joinToString(" → "),style=MaterialTheme.typography.bodyMedium)
                                                }
                                            }
                                        }
                                        packageCards(visible, wide) { (index,p) ->
                                            ModCard(p,index,packages.lastIndex,busy,expanded==p.id,category,store,room,
                                                overlaps=overlapCounts[p.id]?:0,sameName=p.name in duplicates,
                                                first=p.id==visible.firstOrNull()?.value?.id,
                                                onExpand={room.stop();expanded=if(expanded==p.id)null else p.id},
                                                onShare={value->work("正在更新词条") {
                                                    store.changeSelection({store.share(p.id,value)},::apply)
                                                    if(value)"已允许共享词条" else "仅保留专属词条"
                                                }},
                                                onFontRoles={roles->work("正在更新字体") {
                                                    store.changeSelection({store.setFontRoles(p.id,roles)}){GameFonts.stageLive(store)}
                                                    "已保存字体选择，游戏会在排版时读取"
                                                }},
                                                onSwitch={on->work(if(on)"正在检查兼容性" else "正在停用") {
                                                    if(p.font!=null) {
                                                        store.changeSelection({store.select(p.id,on)}){GameFonts.stageLive(store)}
                                                        return@work "已保存字体选择，游戏会在排版时读取"
                                                    }
                                                    try { store.changeSelection({store.select(p.id,on)},::apply) }
                                                    catch(e:ModActivation.Blocked) {
                                                        if(on)withContext(Dispatchers.Main){diagnosis=Compatibility(p.id,e.category,e.message.orEmpty())}
                                                        throw e
                                                    }
                                                    withContext(Dispatchers.Main) { if(diagnosis?.packageId == p.id) diagnosis = null }
                                                    modSavedSelectionMessage(p,on)
                                                }},
                                                onMove={reorder(p.id,it)},
                                                onExport={
                                                    val notice=ExactSceneProfile.exportNotice(p)
                                                    if(notice!=null) android.widget.Toast.makeText(host,notice,android.widget.Toast.LENGTH_LONG).show()
                                                    else { exporting=p.id;exportPicker.launch(ModName.exportFile(p.name,p.id)) }
                                                },
                                                onRemove={remove=p})
                                        }
                                }
                            }
                        }
                    }
                }
            }
            if(confirmAi) diagnosis?.let { issue ->
                val aiIssue=issue.aiIssue ?: return@let
                BybusDialog(onDismissRequest={confirmAi=false},
                    title={Text("用 AI 分析兼容方案？")},
                    text={Text("复用 AI 翻译的服务和模型。只发送错误类别与资源类型，不发送 Mod、文件路径或账号信息。会发出一次请求，服务方可能计费。AI 不会直接改写或启用资源。")},
                    confirmButton={TextButton(onClick={
                        confirmAi=false
                        packages.find{it.id==issue.packageId}?.let { p ->
                            work("正在请求 AI 兼容建议") {
                                val connection=AiSettingsStore(host).connection()
                                val action=ModAiCompatibility.diagnose(connection,aiIssue,p.assets.map{it.kind}.toSet())
                                action.label
                            }
                        }
                    }){Text("确认发送")}},
                    dismissButton={TextButton(onClick={confirmAi=false}){Text("取消")}})
            }
            remove?.let { p -> BybusDialog(onDismissRequest={remove=null},destructive=true,title={Text("删除这个 Mod？")},
                text={Text(p.name,style=MaterialTheme.typography.bodyLarge)},
                confirmButton={TextButton(onClick={remove=null;work("正在删除") {store.remove(p.id){if(p.font==null)apply() else GameFonts.stageLive(store)};"已删除"}},colors=ButtonDefaults.textButtonColors(contentColor=MaterialTheme.colorScheme.error)){Text("删除")}},
                dismissButton={TextButton(onClick={remove=null}){Text("取消")}}) }
        }
    }
    // Keep the live status in a separate composition. Polling and tab
    // visibility must never shift the remembered document launchers or
    // either grid's scroll state in the parent.
    @Composable private fun LiveModReceipt(visible:Boolean) {
        var receipt by remember { mutableStateOf("") }
        LaunchedEffect(visible,packages) {
            if(!visible)return@LaunchedEffect
            val controls=ModLiveControls(applicationContext)
            host.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while(true) {
                    receipt=withContext(Dispatchers.IO) {
                        runCatching { controls.runtimeState().message }.getOrDefault("未能读取当前游戏的 Mod 状态")
                    }
                    kotlinx.coroutines.delay(1800)
                }
            }
        }
        Box(Modifier.fillMaxWidth().heightIn(min=22.dp)) {
            if(receipt.isNotBlank())ControlText(receipt,color=C.Muted,style=MaterialTheme.typography.bodyMedium)
        }
    }

    fun resume() {
        if(!busy)refresh()
    }

    private suspend fun checkCandidate(p: ModStore.Package, duplicate: Boolean = false): String {
        val saved = if (duplicate) "已在库中" else "已导入"
        if (p.font != null) return if (p.enabled) "「${p.name}」的已保存字体选择，游戏会在排版时读取。"
            else "$saved「${p.name}」，可分别选择标题和正文。"
        val missing=store.missingRanges(p).size
        if(missing>0)return "$saved「${p.name}」，缺少 $missing 张连续动作图。请重新导入完整原包。"
        if(!p.enabled && store.list().any { store.completes(p,it) })
            return "已找回缺失的战斗动作。启用「${p.name}」完整版本后，旧版会保留在库中。"
        // The saved switch can outlive the game build and resource roots. Check
        // the candidate again rather than treating the switch as an activation receipt.
        val result = try {
            ModActivation(store).prepareLocal(p) { runtime.storage().resourceMigrationRoots() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val blocked = e as? ModActivation.Blocked
            val kind = blocked?.category ?: ModActivation.Category.INCOMPATIBLE_DATA
            val reason = blocked?.message ?: "本机未能完成资源检查，原文件和当前选择已保留。"
            PersistentDiagnosticLog.info("LimbusMods", "stage=check result=blocked category=$kind")
            withContext(Dispatchers.Main) { diagnosis = Compatibility(p.id, kind, reason) }
            return if (p.enabled) "「${p.name}」的已选用状态保留，但本次资源检查未通过。"
                else "$saved「${p.name}」，未选用。可重新检测。"
        }
        PersistentDiagnosticLog.info("LimbusMods", "stage=check result=ready files=${result.files}")
        withContext(Dispatchers.Main) { diagnosis = null }
        p.artworkNote?.let { return "$saved「${p.name}」。$it" }
        return if (p.enabled) "「${p.name}」已选用，${result.files} 项资源检查通过。"
            else "$saved「${p.name}」，${result.files} 项资源检查通过。请在列表中启用。"
    }

    private fun apply() {
        check(ExtensionGate.MODS.enabled(filesDir.toPath())) { "请先启用 Mod" }
        ModActivation(store).prepareLocal { runtime.storage().resourceMigrationRoots() }
    }

    private fun reorder(id:String,delta:Int) = work("正在调整优先级") {store.changeSelection({store.move(id,delta)},::apply);"已更新优先级，后续读取将使用新顺序"}
    // Package IDs include every asset digest. Cache only the library warning
    // across card expansion, sorting, toggling and returning from a picker.
    private val missingRangeCounts=java.util.concurrent.ConcurrentHashMap<String,Int>()
    private var refreshId=0
    private fun refresh() {
        if(reading?.isActive==true)return
        val id=++refreshId
        reading=lifecycleScope.launch {
            try {
                val items=withContext(Dispatchers.IO){
                    if(!ExtensionGate.MODS.enabled(filesDir.toPath()))null else store.list()
                }?:return@launch
                if(id!=refreshId)return@launch
                // Paint the inventory before checking long sprite sequences.
                // Selection and import still go through the normal validation path.
                if(!loaded){
                    packages=items
                    loaded=true
                }
                val state=withContext(Dispatchers.IO) {
                    val activation=ModActivation(store)
                    val checked=items.map { p ->
                        val n=missingRangeCounts.getOrPut(p.id) { store.missingRanges(p).size }
                        if(n>0)p.copy(missingRanges=n) else p
                    }
                    Triple(checked,activation.conflicts(checked),activation.launchSkipped() to activation.launchOmitted())
                }
                if(id==refreshId){
                    packages=state.first;conflicts=state.second;launchSkipped=state.third.first;launchOmitted=state.third.second
                }
            } catch(cancelled:CancellationException){throw cancelled}
            catch(_:Exception){
                if(id==refreshId){loaded=true;error=true;message="未能读取模组库，请重新检测"}
            }
        }
    }
    private fun work(label:String,operation:suspend ()->String) {
        if(busy)return;detach();busy=true;error=false;message=label
        lifecycleScope.launch {
            val result=withContext(Dispatchers.IO){try { Result.success(operation()) } catch(e:CancellationException) { throw e } catch(e:Exception) { Result.failure(e) }}
            error=result.isFailure;message=result.getOrElse{it.message?:"操作未完成"}
            detach();refresh();busy=false
        }
    }
}

@Composable private fun ModPanel(content:@Composable ColumnScope.()->Unit) {
    Surface(color=C.Panel,shape=RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp),content=content)
    }
}

@Composable private fun ModNotice(message:String,error:Boolean) {
    Surface(color=if(error)MaterialTheme.colorScheme.errorContainer else C.AccentSoft,
        shape=RoundedCornerShape(14.dp)) {
        Text(message,Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=11.dp),
            style=MaterialTheme.typography.bodyMedium,color=if(error)MaterialTheme.colorScheme.onErrorContainer else C.OnAccentSoft)
    }
}

// Short collections fit in a bounded number of rows. Keep them composed during a fling
// so scrolling does not rebuild controls, request thumbnails or lay out text again.
// Larger collections still recycle one cell at a time. Neither path changes a span
// when the expanded package moves, so the other cell cannot be placed twice.
private fun LazyGridScope.packageCards(
    entries: List<IndexedValue<ModStore.Package>>,
    wide: Boolean,
    card: @Composable (IndexedValue<ModStore.Package>) -> Unit
) {
    val columns = if (wide) 2 else 1
    if (entries.isEmpty()) return
    if (entries.size > 10 * columns) {
        items(entries, key = { "mod:${it.value.id}" }, contentType = { "package" }) { card(it) }
        return
    }
    item(key = "package-rows", span = { GridItemSpan(maxLineSpan) }) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (first in entries.indices step columns) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    repeat(columns) { column ->
                        val entry = entries.getOrNull(first + column)
                        if (entry == null) {
                            Spacer(Modifier.weight(1f))
                        } else key(entry.value.id) {
                            Box(Modifier.weight(1f)) { card(entry) }
                        }
                    }
                }
            }
        }
    }
}


@Composable private fun QuickLibraryCount(total:Int,active:Int,busy:Boolean,refresh:()->Unit,disable:()->Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        ControlText("当前 $total 项  ·  全库启用 $active 项",Modifier.weight(1f),
            style=MaterialTheme.typography.bodyMedium,color=C.Muted)
        if(active>0)TextButton(disable,enabled=!busy){Text("全部停用")}
        ActionIconButton(Glyph.Refresh,"刷新模组",refresh,enabled=!busy)
    }
}

@Composable private fun InactiveExtension(music:Boolean) {
    val rows=if(music)listOf(Glyph.Play to "启动页",Glyph.Music to "大厅与歌单") else
        listOf(Glyph.Image to "立绘与战斗",Glyph.Music to "语音与音效",Glyph.Translation to "文字与字体")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical=12.dp),
        verticalArrangement=Arrangement.spacedBy(14.dp)) {
        WorkspaceSheet(highlighted=true) {
            Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                Text(if(music)"当前使用游戏原声" else "当前使用原版资源",style=MaterialTheme.typography.titleMedium)
                Text("已保留你的文件和选择，打开上方开关即可管理。",style=MaterialTheme.typography.bodyMedium)
            }
        }
        DetailCard {
            rows.forEach { (icon,title) ->
                Row(Modifier.fillMaxWidth().heightIn(min=46.dp),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(12.dp)){
                    IconTile(icon,true)
                    Text(title,style=MaterialTheme.typography.titleSmall)
                }
            }
        }
    }
}
