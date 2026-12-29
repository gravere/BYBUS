package com.example.limbuszhcn

import com.example.limbuszhcn.ui.theme.rowPress
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.example.limbuszhcn.ui.theme.LauncherColors as C

@Composable
internal fun DesktopIconPane() {
    val context = LocalContext.current
    val icons = remember(context) { DesktopIcons(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(icons.selected()) }
    var custom by remember { mutableStateOf<Bitmap?>(null) }
    var current by remember { mutableStateOf<DesktopImage?>(null) }
    var history by remember { mutableStateOf(emptyList<DesktopImage>()) }
    var pinned by remember { mutableStateOf(false) }
    var supported by remember { mutableStateOf(false) }
    var desktopName by remember { mutableStateOf(icons.customName()) }
    var editingName by rememberSaveable { mutableStateOf(false) }
    var nameDraft by rememberSaveable { mutableStateOf("") }
    var pinAttempt by remember { mutableIntStateOf(0) }
    var managing by rememberSaveable { mutableStateOf(false) }
    var clearing by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    var failed by rememberSaveable { mutableStateOf(false) }
    suspend fun reload() {
        val records = withContext(Dispatchers.IO) { icons.images.history() to icons.images.current() }
        history = records.first; current = records.second
        custom = withContext(Dispatchers.IO) { records.second?.bitmap() }
        pinned = withContext(Dispatchers.IO) { icons.isCustomPinned() }
        supported = icons.pinSupported
        desktopName = icons.customName()
    }
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    val resumed = rememberLifecycleAtLeast(lifecycle, androidx.lifecycle.Lifecycle.State.RESUMED)
    LaunchedEffect(resumed.value, pinAttempt) {
        if (resumed.value) {
            try {
                reload()
                if (icons.preferences.contains("pending_request")) {
                    kotlinx.coroutines.delay(1500)
                    if (icons.preferences.contains("pending_request")) {
                        message = "尚未收到桌面确认，可重试或查看桌面权限"; failed = true
                    }
                }
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                message = "图片记录读取失败，请重试"; failed = true
            }
        }
    }
    DisposableEffect(icons) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "pinned_at" && icons.preferences.contains("pinned_at")) {
                message = "自选图标已添加到桌面"; failed = false
                scope.launch { reload() }
            }
        }
        icons.preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { icons.preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    fun work(action: suspend () -> String) {
        if (busy) return
        busy = true; message = null; failed = false
        scope.launch {
            try { message = action(); reload() }
            catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                failed = true; message = error.message ?: "暂时无法设置桌面图标"
            } finally { busy = false }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) work {
            withContext(Dispatchers.IO) { icons.importImage(uri) }
            "图片已保存，点「应用到桌面」生效"
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        var customChoice by rememberSaveable { mutableStateOf(false) }
        val customTab=customChoice || guideStep("desktop-icon")>0
        SourceTabs(listOf(false,true),customTab,{if(it)"自选图片" else "内置样式"},"图标来源",{customChoice=it})
        val onStyle: (DesktopIconStyle) -> Unit = { style -> work {
            withContext(Dispatchers.IO) { icons.select(style) }
            selected = icons.selected()
            "已切换为${style.label}，桌面可能需要片刻刷新。"
        } }
        if(!customTab)DetailCard {
            WorkspaceLabel("BYBUS")
            DesktopIconGrid(listOf(DesktopIconStyle.Default, DesktopIconStyle.Light, DesktopIconStyle.Dark),
                selected, !busy, 3, onStyle)
            HorizontalDivider(color=C.Line)
            WorkspaceLabel("Limbus Company")
            DesktopIconGrid(listOf(DesktopIconStyle.Locomotive, DesktopIconStyle.StackedWordmark,
                DesktopIconStyle.Wordmark, DesktopIconStyle.FullLogo), selected, !busy, 4, onStyle)
        } else WorkspaceSheet {
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Text("创建自选图片的桌面入口，原图标保留。",
                    style = MaterialTheme.typography.bodyMedium, color = C.Muted)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("桌面名称",Modifier.guideTarget("桌面名称"), style = MaterialTheme.typography.bodyMedium, color = C.Muted)
                        Text(desktopName, style = MaterialTheme.typography.bodyLarge)
                    }
                    ActionIconButton(Glyph.Edit, "修改桌面名称", { nameDraft = desktopName; editingName = true }, enabled = !busy)
                }
                Surface(color = C.AccentSoft, shape = RoundedCornerShape(20.dp)) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        if (custom != null) Image(requireNotNull(custom).asImageBitmap(), "自选图标预览",
                            Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)))
                        else LauncherGlyph(Glyph.Image, C.Muted, Modifier.size(40.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(current?.label ?: "选择一张图片", style = MaterialTheme.typography.titleSmall)
                            TextButton(onClick = { runCatching { picker.launch(arrayOf("image/*")) }.onFailure {
                                failed = true; message = "无法打开图片选择器"
                            } }, enabled = !busy, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp)) {
                                Text(if (custom == null) "选择图片" else "更换图片")
                            }
                        }
                        if (current != null) ActionIconButton(Glyph.Close, "清除当前图片", { clearing = true }, enabled = !busy)
                    }
                }
                Button(onClick = { work {
                    withContext(Dispatchers.IO) { icons.requestCustom() }.also { pinAttempt++ }
                } }, enabled = !busy && custom != null && supported,
                    modifier = Modifier.fillMaxWidth().guideTarget("应用到桌面").heightIn(min = 48.dp)) { Text(if (pinned) "更新桌面图标" else "应用到桌面") }
                if (!supported) Text("当前桌面不支持自定义入口，可使用内置样式。", style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        message?.let { Text(it, color = if (failed) C.Error else C.Accent, style = MaterialTheme.typography.bodyMedium) }
        if (failed && icons.preferences.contains("pending_request")) TextButton(onClick = {
            runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:${context.packageName}"))) }.onFailure { message = "请在系统设置中查看 BYBUS 的桌面快捷方式权限" }
        }) { Text("查看应用权限") }
        if (customTab && history.isNotEmpty()) {
            HorizontalDivider(color = C.Line)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("历史图片", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { managing = !managing }, enabled = !busy) { Text(if (managing) "完成" else "管理") }
            }
            DesktopImageGrid(history, current?.id, managing, !busy,
                onSelect = { image -> work {
                    withContext(Dispatchers.IO) { icons.images.select(image.id) }
                    "已选${image.label}，应用到桌面后生效"
                } }, onDelete = { deleting = it.id })
        }
    }
    if (editingName) BybusDialog(guide="desktop-icon", onDismissRequest = { editingName = false }, title = { Text("桌面名称",Modifier.guideTarget("桌面名称")) },
        text = { OutlinedTextField(nameDraft, { if (it.codePointCount(0, it.length) <= 24) nameDraft = it },
            Modifier.fillMaxWidth().semantics { contentDescription = "桌面名称" },
            singleLine = true, textStyle = MaterialTheme.typography.bodyMedium, shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = C.Accent, unfocusedBorderColor = C.Line,
                focusedContainerColor = C.Panel, unfocusedContainerColor = C.Panel)) },
        confirmButton = { TextButton(onClick = { editingName = false; work {
            withContext(Dispatchers.IO) { icons.renameCustom(nameDraft) }; "桌面名称已保存"
        } }, enabled = nameDraft.isNotBlank()) { Text("保存") } },
        dismissButton = { TextButton(onClick = { editingName = false }) { Text("取消") } })
    if (clearing) BybusDialog(onDismissRequest = { clearing = false },
        title = { Text("恢复内置图标？") }, text = { Text("自选图片会保留在历史记录中。") },
        confirmButton = { TextButton(onClick = { clearing = false; work {
            withContext(Dispatchers.IO) { icons.clearCustom() }; "已恢复内置图标"
        } }) { Text("恢复") } }, dismissButton = { TextButton(onClick = { clearing = false }) { Text("取消") } })
    deleting?.let { id -> BybusDialog(onDismissRequest = { deleting = null }, destructive = true,
        title = { Text("删除这张图片？") },
        confirmButton = { TextButton(onClick = { deleting = null; work {
            withContext(Dispatchers.IO) { icons.deleteImage(id) }; "图片已删除"
        } }) { Text("删除") } }, dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } }) }
}

@Composable
private fun DesktopImageGrid(images: List<DesktopImage>, selected: String?, managing: Boolean, enabled: Boolean,
    onSelect: (DesktopImage) -> Unit, onDelete: (DesktopImage) -> Unit) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = ((maxWidth.value + 12) / (86 * fontScale.coerceAtLeast(1f) + 12)).toInt().coerceIn(1, 5)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            images.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { item ->
                        val bitmap by produceState<Bitmap?>(null, item.id) { value = withContext(Dispatchers.IO) { item.bitmap() } }
                        val active = item.id == selected
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Surface(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                .border(if (active) 2.dp else 1.dp, if (active) C.Accent else C.Line, RoundedCornerShape(16.dp))
                                .semantics { this.selected = active }.rowPress(enabled = enabled, role = Role.RadioButton) { onSelect(item) },
                                color = if (active) C.AccentSoft else C.Background) {
                                Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    bitmap?.let { Image(it.asImageBitmap(), null, Modifier.size(52.dp).clip(RoundedCornerShape(12.dp))) }
                                    Text(item.label, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                            if (managing) TextButton(onClick = { onDelete(item) }, enabled = enabled,
                                colors = ButtonDefaults.textButtonColors(contentColor = C.Error)) { Text("删除") }
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun DesktopIconGrid(styles: List<DesktopIconStyle>, selected: DesktopIconStyle,
    enabled: Boolean, maxColumns: Int, onSelect: (DesktopIconStyle) -> Unit) {
    val context = LocalContext.current
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val fitting = ((maxWidth.value + 12f) / (92f * fontScale.coerceAtLeast(1f) + 12f)).toInt()
            .coerceIn(1, maxColumns)
        val columns = if (styles.size == 4 && fitting == 3) 2 else fitting
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            styles.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { style ->
                        val active = style == selected
                        val color by animateColorAsState(if (active) C.AccentSoft else C.Background,
                            label = "desktop icon selection")
                        val bitmap = remember(style, context.resources.configuration) {
                            val drawable = requireNotNull(context.getDrawable(style.drawable))
                            Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888).also {
                                drawable.setBounds(0, 0, 192, 192); drawable.draw(Canvas(it))
                            }.asImageBitmap()
                        }
                        Surface(Modifier.weight(1f).clip(RoundedCornerShape(20.dp))
                            .border(if (active) 2.dp else 1.dp, if (active) C.Accent else C.Line, RoundedCornerShape(20.dp))
                            .semantics { this.selected = active }
                            .rowPress(enabled = enabled, role = Role.RadioButton) { onSelect(style) }, color = color) {
                            Column(Modifier.padding(horizontal = 10.dp, vertical = 14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Image(bitmap, null, Modifier.size(60.dp))
                                Text(style.label, style = MaterialTheme.typography.labelLarge,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            }
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
