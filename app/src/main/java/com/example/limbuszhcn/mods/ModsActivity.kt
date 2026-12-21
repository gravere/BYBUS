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

@Composable private fun ExtensionSwitch(gate:ExtensionGate, busy:Boolean=false) {
    val context=LocalContext.current
    var confirm by remember(gate){mutableStateOf(false)}
    fun change(on:Boolean) {
        val text = if (!changeExtension(context,gate,on)) "未能保存开关，请重试"
        else if(on) "已启用${gate.label}，启动游戏时加载已选内容"
        else "已关闭${gate.label}，已载入的资源可重启游戏完全还原"
        android.widget.Toast.makeText(context,text,android.widget.Toast.LENGTH_SHORT).show()
    }
    Switch(checked=extensionOn(gate),enabled=!busy,onCheckedChange={
        if(it)confirm=true else change(false)
    },modifier=Modifier.padding(end=16.dp).semantics { contentDescription=gate.label+"开关" })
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


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); enableEdgeToEdge()
        setContent { LimbusZhCNTheme {
            var remove by remember { mutableStateOf<ModStore.Package?>(null) }
            var expanded by remember { mutableStateOf<String?>(null) }
            var exporting by remember { mutableStateOf<String?>(null) }
            var confirmAi by remember { mutableStateOf(false) }
            val pager = rememberPagerState(initialPage=if(intent.getBooleanExtra("music",false))1 else 0) { 2 }
            val modsOn=extensionOn(ExtensionGate.MODS)
            val musicOn=extensionOn(ExtensionGate.MUSIC)
            val scope = rememberCoroutineScope()
            val room=listenRoom(pager.currentPage)
            LaunchedEffect(modsOn,musicOn) {
                room.stop()
                if (modsOn && !busy) refresh()
                if (!modsOn) { packages=emptyList();conflicts=emptyList();expanded=null;diagnosis=null }
            }
            var category by remember { mutableStateOf(ModCategory.All) }
            // Keep the category animation above the grid. Recycling the header while
            // scrolling back to the top must not start a second animation.
            val progress=remember(category){androidx.compose.animation.core.Animatable(0f)}
            LaunchedEffect(progress){progress.animateTo(1f,androidx.compose.animation.core.tween(640))}
            val visible=remember(packages,category){packages.withIndex().filter { category.includes(it.value) }}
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
                            val batch = store.importLibrary(input, name?.takeIf { it.isNotBlank() } ?: "Mod.zip") { source, output ->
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
                BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding(),contentAlignment=Alignment.TopCenter) {
                    val gutter=if(maxWidth<400.dp)16.dp else 24.dp
                    val wide=maxWidth>=840.dp && maxWidth>maxHeight && LocalDensity.current.fontScale<=1.3f
                    val importFile={picker.launch(arrayOf("*/*"))}
                    Column(Modifier.widthIn(max=1120.dp).fillMaxSize().padding(horizontal=gutter)) {
                        CruiseHeader("Mod 与背景音乐",::finish) {
                            if (!showMusic && modsOn) FilledTonalButton(onClick=importFile,enabled=!busy) {
                                LauncherGlyph(Glyph.Import,C.Accent,Modifier.size(18.dp))
                                Spacer(Modifier.width(7.dp));Text("导入")
                            }
                        }
                        CruiseTabs(listOf("Mod" to CruiseIcon.Library, "背景音乐" to CruiseIcon.Music), pager.currentPage) { tab ->
                            scope.launch { pager.animateScrollToPage(tab) }
                        }
                        val gate=if(showMusic)ExtensionGate.MUSIC else ExtensionGate.MODS
                        val enabled=if(showMusic)musicOn else modsOn
                        Row(Modifier.fillMaxWidth().padding(top=12.dp),
                            verticalAlignment=Alignment.CenterVertically) {
                            Text(gate.label+if(enabled)"已启用" else "已关闭",Modifier.weight(1f),
                                style=MaterialTheme.typography.titleMedium,color=C.Ink)
                            ExtensionSwitch(gate,busy)
                        }
                        HorizontalPager(
                            state = pager, modifier = Modifier.weight(1f).fillMaxWidth(),
                            verticalAlignment = Alignment.Top, beyondBoundsPageCount = 0,
                            flingBehavior = PagerDefaults.flingBehavior(state = pager, snapPositionalThreshold = .25f)
                        ) { page ->
                            val enabled=if(page==1)musicOn else modsOn
                            if (!enabled) {
                                Text("已保存的文件和选择会保留。启用后可管理与使用。",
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
                                                work("正在停用") { store.changeSelection(store::disableAll,::apply); "已保存全部停用；整包和字体需重启游戏后核对还原" }
                                            }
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
                                                    }}) { Text("重新检测") }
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
                                                conflicts.map { it.packages }.distinct().take(4).forEach { pair ->
                                                    Text(pair.joinToString(" → "),style=MaterialTheme.typography.bodyMedium)
                                                }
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
                                                    withContext(Dispatchers.Main) { if(diagnosis?.packageId == p.id) diagnosis = null }
                                                    modSavedSelectionMessage(p,on)
                                                }},
                                                onMove={reorder(p.id,it)},
                                                onExport={
                                                    val notice=ExactSceneProfile.exportNotice(p)
                                                    if(notice!=null) android.widget.Toast.makeText(this@ModsActivity,notice,android.widget.Toast.LENGTH_LONG).show()
                                                    else { exporting=p.id;exportPicker.launch("${p.name}.bybus-mod.zip") }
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
    override fun onStop() {
        super.onStop()
        if(!isChangingConfigurations) releaseModThumbnails()
    }
    override fun onResume() {
        super.onResume()
        if(!busy) {
            refresh()
        }
    }

    private suspend fun checkCandidate(p: ModStore.Package, duplicate: Boolean = false): String {
        val saved = if (duplicate) "已在库中" else "已导入"
        if (p.font != null) return if (p.enabled) "「${p.name}」的字体设置已保存，下次启动游戏时生效。"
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

    private fun reorder(id:String,delta:Int) = work("正在调整优先级") {store.changeSelection({store.move(id,delta)},::apply);"优先级已保存，整包在重新启动游戏后核对"}
    // Package IDs include every asset digest. Cache only the library warning
    // across card expansion, sorting, toggling and returning from a picker.
    private val missingRangeCounts=java.util.concurrent.ConcurrentHashMap<String,Int>()
    private var refreshId=0
    private fun refresh() {
        val id=++refreshId
        if (!ExtensionGate.MODS.enabled(filesDir.toPath()))return
        lifecycleScope.launch {
            val state=withContext(Dispatchers.IO) {
                val activation=ModActivation(store)
                val items=store.list().map { p ->
                    val n=missingRangeCounts.getOrPut(p.id) { store.missingRanges(p).size }
                    if(n>0)p.copy(missingRanges=n) else p
                }
                Triple(items,activation.conflicts(items),activation.launchSkipped() to activation.launchOmitted())
            }
            if(id==refreshId){
                packages=state.first;conflicts=state.second;launchSkipped=state.third.first;launchOmitted=state.third.second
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
