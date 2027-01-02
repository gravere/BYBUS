package com.example.limbuszhcn

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import com.example.limbuszhcn.container.GameLaunchCompatibility
import com.example.limbuszhcn.container.LocalContainerRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Explicit, one-shot launch. Never import, change sources or pass BYBUS data to the game. */
@Composable
internal fun OriginalGameRecovery(state: LauncherUiState, onUpdates: () -> Unit) {
    val installed = state.desktopVersion.takeUnless { state.desktopCopyOnly }
    val hasUpdate = state.gameUpdate.newerSources(state.installedVersionName).isNotEmpty() ||
        (state.independent && state.onlineGame?.updateFor(state.installedVersion ?: 0L, null) != null)
    val context = LocalContext.current
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var show by remember { mutableStateOf(false) }
    var opening by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    TextButton(onClick = { show = true; error = null }) {
        Text(if (hasUpdate) "启动中断 · 查看游戏更新" else "启动中断 · 查看可用方案")
    }
    if (!show) return
    AlertDialog(
        onDismissRequest = { if (!opening) show = false },
        title = { Text("游戏在加载中文前退出") },
        text = {
            androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.verticalScroll(rememberScrollState())) {
                Text(error ?: LaunchProblems.sourceHint(state.independent,state.installedVersion,installed)
                    ?: "系统记录了信号 9，已保留 BYBUS 数据。可以先核对游戏本体的版本与来源。")
                TextButton(enabled = !opening, onClick = { show = false; onUpdates() }) {
                    Text(if (hasUpdate) "有新版可用 · 查看游戏更新" else "检查游戏更新")
                }
                if (installed != null) {
                    Text("也可单独打开桌面原版。它使用自己的账号与数据，不加载 BYBUS 汉化、Mod 或巡航，不改变当前游戏来源。",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        dismissButton = { TextButton(enabled = !opening, onClick = { show = false }) { Text("返回") } },
        confirmButton = {
            if (installed != null) TextButton(enabled = !opening, onClick = {
                opening = true
                scope.launch {
                    try {
                        val intent = withContext(Dispatchers.IO) {
                            val compatibility = GameLaunchCompatibility(context.applicationContext)
                            val build = compatibility.requireApproved(desktop = true)
                            val pkg = LocalContainerRuntime.GAME_PACKAGE
                            val target = context.packageManager.getLaunchIntentForPackage(pkg)
                            check(build.version == installed && target?.component?.packageName == pkg)
                            compatibility.requireUnchanged(build, desktop = true)
                            requireNotNull(target)
                        }
                        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                            context.startActivity(intent)
                            show = false
                        }
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        error = "未能打开桌面原版，请确认游戏已完整安装并重新检测。"
                    } finally {
                        opening = false
                    }
                }
            }) { Text(if (opening) "正在核验…" else "打开原版") }
        }
    )
}
