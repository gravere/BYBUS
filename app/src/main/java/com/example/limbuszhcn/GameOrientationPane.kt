package com.example.limbuszhcn

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.container.GameOrientationStore
import com.example.limbuszhcn.container.GameScreenOrientation
import com.example.limbuszhcn.ui.theme.LauncherColors as C

@Composable
internal fun GameOrientationPane() {
    val context = LocalContext.current
    val store = remember(context) { GameOrientationStore(context.filesDir.toPath()) }
    var selected by remember { mutableStateOf(store.read()) }
    var error by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        DetailActionSection("游戏画面") {
            GameScreenOrientation.entries.forEachIndexed { index, value ->
                if (index > 0) DetailActionDivider()
                Row(Modifier.fillMaxWidth().selectable(selected == value, role = Role.RadioButton) {
                    error = runCatching { store.write(value); selected = value }.isFailure
                }.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(value.title, Modifier.weight(1f), color = C.Ink, style = MaterialTheme.typography.titleSmall)
                    RadioButton(selected = selected == value, onClick = null)
                }
            }
        }
        Text(if (error) "保存失败，请重试" else "重新启动游戏后生效", color = if (error) C.Error else C.Muted,
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp))
    }
}
