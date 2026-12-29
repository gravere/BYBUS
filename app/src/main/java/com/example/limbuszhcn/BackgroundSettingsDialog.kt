package com.example.limbuszhcn

import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import com.example.limbuszhcn.automation.CruiseBackgroundEvidence
import com.example.limbuszhcn.ui.theme.rowPress
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.limbuszhcn.translation.AiBackgroundAccess
import com.example.limbuszhcn.ui.theme.LauncherColors as C

private data class BackgroundReading(val label: String, val glyph: Glyph = Glyph.Cruise, val live: Boolean = false)

@Composable
internal fun BackgroundSettingsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var exempt by remember { mutableStateOf(AiBackgroundAccess.allowed(context)) }
    var restricted by remember { mutableStateOf(AiBackgroundAccess.backgroundRestricted(context)) }
    var unavailable by remember { mutableStateOf(false) }
    var visible by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            visible = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (event == Lifecycle.Event.ON_RESUME) {
                exempt = AiBackgroundAccess.allowed(context)
                restricted = AiBackgroundAccess.backgroundRestricted(context)
                unavailable = false
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val automation = remember(context) { java.io.File(context.filesDir, "automation-runtime") }
    val cruise by produceState(BackgroundReading("正在读取巡航状态"), automation, visible) {
        if (!visible || !BuildConfig.CRUISE_AVAILABLE) return@produceState
        val taskStore=com.example.limbuszhcn.automation.AutomationStore(automation)
        val snapshot=java.io.File(automation,"snapshot.json")
        val frames=com.example.limbuszhcn.automation.CruiseObservationReader(snapshot.toPath())
        val installedAt=runCatching {context.packageManager.getPackageInfo(context.packageName,0).lastUpdateTime}.getOrDefault(0L)
        while(true) {
            value=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val task=taskStore.read("cruise.json")
                    when(task?.optString("status")){
                        "paused" -> BackgroundReading(task.optString("label").take(40).let {
                            if (it.isBlank()) "巡航已暂停" else "巡航已暂停 · $it"
                        }, Glyph.Pause)
                        "running","waiting","recovering"->{
                            val frame=frames.read()
                            val now=android.os.SystemClock.elapsedRealtime()
                            val evidence = CruiseBackgroundEvidence.classify(
                                frame,snapshot.lastModified(),installedAt,now)
                            BackgroundReading(evidence.message, live = evidence == CruiseBackgroundEvidence.BACKGROUND)
                        }
                        else -> BackgroundReading("尚未开始巡航", Glyph.Play)
                    }
                }.getOrDefault(BackgroundReading("暂时无法读取巡航状态", Glyph.Info))
            }
            kotlinx.coroutines.delay(2200)
        }
    }
    val identity = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase()
    val vivo = listOf("vivo", "iqoo", "bbk").any(identity::contains)
    fun openSettings() { unavailable = !AiBackgroundAccess.openSettings(context) }
    BybusDialog(guide="background", onDismissRequest = onDismiss, title = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LauncherGlyph(Glyph.Battery, C.Accent, Modifier.size(23.dp))
            Text("后台运行",Modifier.guideTarget("后台运行"))
        }
    }, text = {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (BuildConfig.CRUISE_AVAILABLE) {
                Surface(color = C.AccentSoft, shape = RoundedCornerShape(18.dp)) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        LauncherGlyph(cruise.glyph, C.OnAccentSoft, Modifier.size(28.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("巡航状态",Modifier.guideTarget("巡航状态"), color = C.OnAccentSoft, style = MaterialTheme.typography.labelMedium)
                            Text(cruise.label, color = C.OnAccentSoft, style = MaterialTheme.typography.titleSmall)
                        }
                        if (cruise.live) LauncherGlyph(Glyph.Check, C.Ready, Modifier.size(18.dp))
                    }
                }
            }
            Surface(color = C.Background, shape = RoundedCornerShape(18.dp)) {
                Column {
                    AccessRow(Glyph.Shield, "电池优化", if (exempt) "已豁免" else "去豁免", exempt) {
                        unavailable = !AiBackgroundAccess.open(context)
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = C.Line)
                    AccessRow(Glyph.Apps, "后台限制", when (restricted) {
                        true -> "受限制"
                        false -> "未限制"
                        null -> "去检查"
                    }, restricted == false, ::openSettings)
                }
            }
            if (!exempt || restricted != false || vivo || unavailable) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(if (vivo) "允许后台高耗电" else "检查后台耗电设置", style = MaterialTheme.typography.labelLarge)
                    Text(if (vivo) "设置 → 电池 → 后台耗电管理 → BYBUS" else "应用设置 → 电池 → 不受限制",
                        color = C.Muted, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (unavailable) Text("系统无法直接打开，请按上方路径手动设置。", color = C.Error,
                style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LauncherGlyph(Glyph.Info, C.Muted, Modifier.size(16.dp))
                Text("切到后台时请保留最近任务。即使已豁免，系统仍可能停止游戏。",
                    color = C.Muted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }, confirmButton = {
        Button(onClick = ::openSettings, modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp)) { Text("去设置") }
    }, dismissButton = { TextButton(onDismiss, Modifier.fillMaxWidth()) { Text("关闭") } })
}

@Composable
private fun AccessRow(icon: Glyph, title: String, status: String, ready: Boolean, onClick: () -> Unit) {
    val action = if (ready) Modifier else Modifier.rowPress(role = Role.Button) { onClick() }
    Row(Modifier.fillMaxWidth().guideTarget(title).then(action).heightIn(min = 54.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LauncherGlyph(icon, C.Muted, Modifier.size(19.dp))
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Surface(shape = RoundedCornerShape(12.dp),
            color = if (ready) C.Ready.copy(alpha = .1f) else C.AccentSoft) {
            Row(Modifier.padding(horizontal = 8.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(status, style = MaterialTheme.typography.labelMedium, color = if (ready) C.Ready else C.OnAccentSoft)
                LauncherGlyph(if (ready) Glyph.Check else Glyph.Chevron, if (ready) C.Ready else C.OnAccentSoft, Modifier.size(13.dp))
            }
        }
    }
}
