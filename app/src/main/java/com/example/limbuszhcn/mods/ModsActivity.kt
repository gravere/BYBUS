package com.example.limbuszhcn.mods

import android.content.Intent
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.example.limbuszhcn.container.AndroidContainerRuntimeFactory
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import com.example.limbuszhcn.translation.AiSettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable internal fun ModsEntry() {
    val context = LocalContext.current
    DetailActionSection("扩展") { SheetAction(Glyph.Apps,"Mod 与背景音乐",navigation=true) {
        context.startActivity(Intent(context,ModsActivity::class.java))
    } }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
class ModsActivity : ComponentActivity() {
    private val store by lazy { ModStore(filesDir.toPath().resolve("mods")) }
    private val runtime by lazy { AndroidContainerRuntimeFactory.create(applicationContext,filesDir.toPath().resolve("container-workspace")) }
    private var packages by mutableStateOf<List<ModStore.Package>>(emptyList())
    private var conflicts by mutableStateOf<List<ModActivation.Conflict>>(emptyList())
    private var launchSkipped by mutableStateOf(false)
    private var busy by mutableStateOf(false)
    private var message by mutableStateOf("")
    private var error by mutableStateOf(false)
    private data class Compatibility(val packageId: String, val category: ModActivation.Category, val message: String) {
        val aiIssue get() = ModAiCompatibility.issueFor(category)
    }
    private var diagnosis by mutableStateOf<Compatibility?>(null)


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); enableEdgeToEdge()
        setContent { LimbusZhCNTheme {
            var remove by remember { mutableStateOf<ModStore.Package?>(null) }
            var expanded by remember { mutableStateOf<String?>(null) }
            var exporting by remember { mutableStateOf<String?>(null) }
            var confirmAi by remember { mutableStateOf(false) }
            val pager = rememberPagerState { 2 }
            val scope = rememberCoroutineScope()
            val room=listenRoom(pager.currentPage)
            var category by remember { mutableStateOf(ModCategory.All) }
            // Keep the category animation above the grid. Recycling the header while
            // scrolling back to the top must not start a second animation.
            val progress=remember(category){androidx.compose.animation.core.Animatable(0f)}
            LaunchedEffect(progress){progress.animateTo(1f,androidx.compose.animation.core.tween(640))}
            val visible=remember(packages,category){packages.withIndex().filter { category.includes(it.value) }}
            val showMusic = pager.currentPage == 1
            val musicGridState = rememberLazyGridState()
            val gridState = rememberLazyGridState()
            val exportPicker=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
                val id=exporting;exporting=null
                if(uri!=null&&id!=null)work("正在导出 Mod") {store.export(id,requireNotNull(contentResolver.openOutputStream(uri)));"Mod 已导出"}
            }
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { picked ->
                if(picked.isNotEmpty()) {
                    diagnosis=null;expanded=null;category=if(category==ModCategory.Fonts)ModCategory.Fonts else ModCategory.All
                    scope.launch {gridState.scrollToItem(0)}
                    val uris=picked.distinct()
                    work("正在导入 Mod") {
                        var added=0;var duplicates=0;val failed=mutableListOf<String>()
                        for((i,uri) in uris.withIndex())try {
                            withContext(Dispatchers.Main){message="正在检查 ${i+1} / ${uris.size}"}
                            require(uri.scheme=="content")
                            val name = contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use { c ->
                                if(c.moveToFirst()) c.getString(0) else null
                            } ?: "Mod.zip"
                            val imported = store.import(requireNotNull(contentResolver.openInputStream(uri)), name) { source, output ->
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
                            if(uris.size==1 || i==0)withContext(Dispatchers.Main) {
                                category=if(imported.item.font!=null)ModCategory.Fonts else ModCategory.All
                                if(imported.item.font!=null)expanded=imported.item.id
                            }
                            if(imported.duplicate)duplicates++ else added++
                            if(uris.size==1){
                                if(imported.duplicate)return@work "已在库中 · ${imported.item.name}"
                                return@work checkCandidate(imported.item)
                            }
                        } catch(e:CancellationException){throw e}
                        catch(e:Exception){if(uris.size==1)throw e else failed.add(e.message.orEmpty().take(100))}
                        listOfNotNull("新增 $added 个",if(duplicates>0)"已跳过 $duplicates 个重复项" else null,
                            if(failed.isNotEmpty())"${failed.size} 个失败 · ${failed.first()}" else null).joinToString("  ·  ")
                    }
                }
            }
            Surface(Modifier.fillMaxSize(),color=C.Background,contentColor=C.Ink) {
                BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding(),contentAlignment=Alignment.TopCenter) {
                    val gutter=if(maxWidth<400.dp)16.dp else 24.dp
                    val wide=maxWidth>=840.dp && maxWidth>maxHeight && LocalDensity.current.fontScale<=1.3f
                    val importFile={picker.launch(arrayOf("*/*"))}
                    Column(Modifier.widthIn(max=1120.dp).fillMaxSize().padding(horizontal=gutter)) {
                        CruiseHeader("Mod 与背景音乐",::finish) {
                            if (!showMusic) FilledTonalButton(onClick=importFile,enabled=!busy) {
                                LauncherGlyph(Glyph.Import,C.Accent,Modifier.size(18.dp))
                                Spacer(Modifier.width(7.dp));Text("导入")
                            }
                        }
                        CruiseTabs(listOf("Mod" to CruiseIcon.Library, "背景音乐" to CruiseIcon.Music), pager.currentPage) { tab ->
                            scope.launch { pager.animateScrollToPage(tab) }
                        }
                        HorizontalPager(
                            state = pager, modifier = Modifier.weight(1f).fillMaxWidth(),
                            verticalAlignment = Alignment.Top, beyondBoundsPageCount = 0,
                            flingBehavior = PagerDefaults.flingBehavior(state = pager, snapPositionalThreshold = .25f)
                        ) { page ->
                            if (page == 1) {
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
                                if(busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top=8.dp))
                                // Pin import errors above the grid: keyed scroll retention may keep a leading item off screen.
                                if(error && message.isNotBlank()) Box(Modifier.padding(top=8.dp)) {
                                    ModNotice(message, true)
                                }
                                LazyVerticalGrid(columns=GridCells.Fixed(if(wide)2 else 1),
                                    state=gridState, modifier=Modifier.weight(1f).fillMaxWidth(),
                                    contentPadding=PaddingValues(top=14.dp,bottom=24.dp),
                                    horizontalArrangement=Arrangement.spacedBy(12.dp),
                                    verticalArrangement=Arrangement.spacedBy(10.dp)) {
                                    if(!error && message.isNotBlank()) item(key="notice",span={GridItemSpan(maxLineSpan)}) {
                                        ModNotice(message,error)
                                    }
                                        item(key="library",span={GridItemSpan(maxLineSpan)}) {
                                            ModLibraryHeader(category,progress.asState(),visible.size,packages.count{it.enabled},busy) {
                                                work("正在停用") { store.changeSelection(store::disableAll,::apply); "已全部停用，字体将在下次启动游戏时恢复" }
                                            }
                                        }
                                        if(launchSkipped) item(key="launchSkipped",span={GridItemSpan(maxLineSpan)}) {
                                            ModNotice("上次启动未加载 Mod：游戏资源未通过核验。已保留原选择，资源就绪后可重试。",true)
                                        }
                                        diagnosis?.let { issue -> item(key="diagnosis",span={GridItemSpan(maxLineSpan)}) {
                                            ModPanel {
                                                Text("兼容性检查未通过",style=MaterialTheme.typography.titleSmall,color=C.Error)
                                                Text(issue.message,style=MaterialTheme.typography.bodyMedium)
                                                Text(if(issue.aiIssue!=null) "Mod 未启用。可重新检测，或请 AI 分析兼容方案。"
                                                     else "未能确认目标资源，Mod 保持停用。",style=MaterialTheme.typography.bodySmall,color=C.Muted)
                                                FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                                    TextButton(enabled=!busy,onClick={packages.find{it.id==issue.packageId}?.let { p ->
                                                        diagnosis=null; work("重新检查 Mod 兼容性") {checkCandidate(p)}
                                                    }}) { Text("重新检测") }
                                                    if(issue.aiIssue!=null) TextButton(enabled=!busy,onClick={confirmAi=true}) { Text("尝试 AI 兼容") }
                                                }
                                            }
                                        } }
                                        if(category==ModCategory.Fonts) item(key="fontRoles",span={GridItemSpan(maxLineSpan)}) {
                                            FontSelection(packages,busy) {
                                                work("正在恢复字体") { store.resetFonts(); "下次启动游戏时使用内置字体" }
                                            }
                                        }
                                        if(visible.isEmpty()) item(key="empty",span={GridItemSpan(maxLineSpan)}) {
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
                                                Button(onClick=importFile,enabled=!busy){Text("导入 Mod")}
                                            }
                                        }
                                        if(category!=ModCategory.Fonts && conflicts.isNotEmpty()) item(key="conflicts",span={GridItemSpan(maxLineSpan)}) {
                                            ModPanel {
                                                Text("${conflicts.size} 处资源覆盖冲突",style=MaterialTheme.typography.titleSmall,color=C.Accent)
                                                Text("同一资源由多个已启用 Mod 提供时，列表里靠后的优先。",style=MaterialTheme.typography.bodySmall,color=C.Muted)
                                                conflicts.take(4).forEach { Text(it.packages.joinToString(" → "),style=MaterialTheme.typography.bodySmall) }
                                            }
                                        }
                                        packageCards(visible, wide) { (index,p) ->
                                            ModCard(p,index,packages.lastIndex,busy,expanded==p.id,category,store,room,
                                                onExpand={room.stop();expanded=if(expanded==p.id)null else p.id},
                                                onShare={value->work("正在更新词条") {
                                                    store.changeSelection({store.share(p.id,value)},::apply)
                                                    if(value)"已允许共享词条" else "仅保留专属词条"
                                                }},
                                                onFontRoles={roles->work("正在更新字体") {
                                                    store.setFontRoles(p.id,roles)
                                                    "字体设置已保存，下次启动游戏时生效"
                                                }},
                                                onSwitch={on->work(if(on)"正在检查兼容性" else "正在停用") {
                                                    if(p.font!=null) {
                                                        store.select(p.id,on)
                                                        return@work "字体设置已保存，下次启动游戏时生效"
                                                    }
                                                    try { store.changeSelection({store.select(p.id,on)},::apply) }
                                                    catch(e:ModActivation.Blocked) {
                                                        if(on)withContext(Dispatchers.Main){diagnosis=Compatibility(p.id,e.category,e.message.orEmpty())}
                                                        throw e
                                                    }
                                                    if(on)"已选用「${p.name}」，运行中会自动同步" else "已停用「${p.name}」，运行中会自动同步"
                                                }},
                                                onMove={reorder(p.id,it)},
                                                onExport={exporting=p.id;exportPicker.launch("${p.name}.bybus-mod.zip")},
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
                                val connection=AiSettingsStore(this@ModsActivity).connection()
                                val action=ModAiCompatibility.diagnose(connection,aiIssue,p.assets.map{it.kind}.toSet())
                                action.label
                            }
                        }
                    }){Text("确认发送")}},
                    dismissButton={TextButton(onClick={confirmAi=false}){Text("取消")}})
            }
            remove?.let { p -> BybusDialog(onDismissRequest={remove=null},title={Text("删除「${p.name}」？")},
                confirmButton={TextButton(onClick={remove=null;work("正在删除") {store.remove(p.id){if(p.font==null)apply()};"已删除"}},colors=ButtonDefaults.textButtonColors(contentColor=MaterialTheme.colorScheme.error)){Text("删除")}},
                dismissButton={TextButton(onClick={remove=null}){Text("取消")}}) }
        } }
    }
    override fun onResume() {
        super.onResume()
        if(!busy) {
            refresh()
        }
    }

    private suspend fun checkCandidate(p: ModStore.Package): String {
        if(p.font!=null)return "已导入「${p.name}」，可分别选择标题和正文"
        val status=runtime.status()
        if ((status.importedVersionCode ?: 0L) <= 0L && p.assets.any { it.kind!=ModStore.Kind.TEXT }) {
            withContext(Dispatchers.Main) { diagnosis=Compatibility(p.id,ModActivation.Category.MISSING_GAME_RESOURCE,"请先导入当前游戏版本和资源，再重试。") }
            return "已导入「${p.name}」，未启用。"
        }
        val result=try {
            ModActivation(store).prepareCandidate(p,if(p.assets.all { it.kind==ModStore.Kind.TEXT }) emptyMap() else runtime.storage().resourceMigrationRoots(),status.importedVersionCode.toString())
        } catch (e:CancellationException) {throw e}
          catch (e:Exception) {
            val kind=(e as? ModActivation.Blocked)?.category ?: ModActivation.Category.INCOMPATIBLE_DATA
            val reason=(e as? ModActivation.Blocked)?.message ?: "本地兼容转换没有通过校验；原 Mod 与游戏资源未修改。"
            withContext(Dispatchers.Main) { diagnosis=Compatibility(p.id,kind,reason) }
            return "已导入「${p.name}」，未启用。"
        }
        withContext(Dispatchers.Main) { diagnosis=null }
        return "「${p.name}」的 ${result.files} 项资源已通过本机准备，尚未启用。"
    }
    private fun apply() { val status=runtime.status(); ModActivation(store).prepare(runtime.storage().resourceMigrationRoots(),status.importedVersionCode.toString()) }
    private fun reorder(id:String,delta:Int) = work("正在调整优先级") {store.changeSelection({store.move(id,delta)},::apply);"优先级已更新，运行中会自动同步"}
    private var refreshId=0
    private fun refresh() {
        val id=++refreshId
        lifecycleScope.launch {
            val state=withContext(Dispatchers.IO) {
                val activation=ModActivation(store)
                val items=store.list()
                Triple(items,activation.conflicts(items),activation.launchSkipped())
            }
            if(id==refreshId){
                packages=state.first;conflicts=state.second;launchSkipped=state.third
            }
        }
    }
    private fun work(label:String,operation:suspend ()->String) {
        if(busy)return;refreshId++;busy=true;error=false;message=label
        lifecycleScope.launch {
            val result=withContext(Dispatchers.IO){try { Result.success(operation()) } catch(e:CancellationException) { throw e } catch(e:Exception) { Result.failure(e) }}
            error=result.isFailure;message=result.getOrElse{it.message?:"操作未完成"};refresh();busy=false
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
