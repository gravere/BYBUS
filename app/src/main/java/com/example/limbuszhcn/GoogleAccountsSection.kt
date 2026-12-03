package com.example.limbuszhcn

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.limbuszhcn.container.GoogleAccountsRepository
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class AccountNotice(val text: String) {
    ReadFailed("账号读取失败，请重试"),
    RemoveFailed("账号未能移除，请重试"),
    Removed("已从 BYBUS 移除，可重新登录")
}

@Composable
internal fun GoogleAccountsSection() {
    val repository = remember { GoogleAccountsRepository() }
    val scope = rememberCoroutineScope()
    // Names exist only in this screen's memory, never LauncherUiState or diagnostics.
    var accounts by remember { mutableStateOf<List<String>?>(null) }
    var pending by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<AccountNotice?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh++
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(refresh) {
        if (removing) return@LaunchedEffect
        try {
            accounts = withContext(Dispatchers.IO) { repository.list() }
            if (notice == AccountNotice.ReadFailed) notice = null
        } catch (e: CancellationException) { throw e
        } catch (_: Exception) {
            notice = AccountNotice.ReadFailed
        }
    }
    DetailActionSection("已保存的账号") {
        val rows = accounts
        when {
            rows == null -> Text(if (notice == AccountNotice.ReadFailed) "暂时无法读取" else "正在读取账号…",
                Modifier.padding(16.dp), color = C.Muted, style = MaterialTheme.typography.bodyMedium)
            rows.isEmpty() -> Text("尚未添加 Google 账号", Modifier.padding(16.dp),
                color = C.Muted, style = MaterialTheme.typography.bodyMedium)
            else -> rows.forEachIndexed { index, name ->
                if (index > 0) DetailActionDivider()
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LauncherGlyph(Glyph.Account, C.Accent, Modifier.size(24.dp))
                    Text(name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { pending = name }, enabled = !removing,
                        colors = ButtonDefaults.textButtonColors(contentColor = C.Error)) { Text("移除") }
                }
            }
        }
        if (removing) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (notice == AccountNotice.ReadFailed) {
            DetailActionDivider()
            SheetAction(Glyph.Refresh, "重新读取账号", enabled = !removing, onClick = { refresh++ })
        }
    }
    notice?.let { Text(it.text, color = if (it == AccountNotice.Removed) C.Muted else C.Error,
        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp)) }
    pending?.let { name ->
        BybusDialog(destructive = true, onDismissRequest = { pending = null },
            title = { Text("从 BYBUS 移除账号？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(name, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Text("只移除 BYBUS 内的登录信息。手机系统账号和游戏存档会保留。")
                }
            },
            confirmButton = { TextButton(onClick = {
                pending = null; removing = true; refresh++; notice = null
                scope.launch {
                    try {
                        accounts = withContext(Dispatchers.IO) { repository.remove(name) }
                        notice = AccountNotice.Removed
                    } catch (e: CancellationException) { throw e
                    } catch (_: Exception) {
                        notice = AccountNotice.RemoveFailed
                    } finally { removing = false }
                }
            }) { Text("移除") } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("取消") } })
    }
}
