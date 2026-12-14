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
import com.example.limbuszhcn.container.GameFrameRateStore
import com.example.limbuszhcn.container.GameOrientationStore
import com.example.limbuszhcn.container.GameScreenOrientation
import com.example.limbuszhcn.container.GameResolutionStore
import com.example.limbuszhcn.ui.theme.LauncherColors as C

@Composable
internal fun GameOrientationPane() {
    val context = LocalContext.current
    val store = remember(context) { GameOrientationStore(context.filesDir.toPath()) }
    var selected by remember { mutableStateOf(store.read()) }
    var error by remember { mutableStateOf(false) }
    val resolutionStore=remember(context){GameResolutionStore(context.filesDir.toPath())}
    var resolution by remember {mutableStateOf(resolutionStore.read())}
    var resolutionError by remember {mutableStateOf(false)}
    val frameStore = remember(context) { GameFrameRateStore(context.filesDir.toPath()) }
    var frameRate by remember(frameStore) { mutableIntStateOf(GameFrameRateStore.read(context)) }
    var frameRateError by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        DetailActionSection("游戏分辨率 · 随时调节") {
            listOf(100 to "原始",75 to "均衡",50 to "低分辨率").forEachIndexed {index,(percent,label)->
                if(index>0)DetailActionDivider()
                Row(Modifier.fillMaxWidth().selectable(resolution.percent==percent,role=Role.RadioButton){
                    val next=resolution.copy(percent=percent)
                    resolutionError=runCatching{resolutionStore.write(next);resolution=next}.isFailure
                }.heightIn(min=56.dp).padding(horizontal=16.dp,vertical=8.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Text(label,Modifier.weight(1f),color=C.Ink,style=MaterialTheme.typography.titleSmall)
                    Text("$percent%",color=C.Muted,style=MaterialTheme.typography.labelLarge)
                    RadioButton(resolution.percent==percent,onClick=null)
                }
            }
            DetailActionDivider()
            Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
                Text("后台巡航自动降至 50%",Modifier.weight(1f),color=C.Ink,style=MaterialTheme.typography.titleSmall)
                Switch(resolution.backgroundPercent==50,onCheckedChange={checked->
                    val next=resolution.copy(backgroundPercent=if(checked)50 else 0)
                    resolutionError=runCatching{resolutionStore.write(next);resolution=next}.isFailure
                })
            }
        }
        Text(if(resolutionError)"保存失败，请重试" else "降低渲染分辨率；返回游戏时恢复所选档位。",color=if(resolutionError)C.Error else C.Muted,
            style=MaterialTheme.typography.bodySmall,modifier=Modifier.padding(horizontal=16.dp))
        DetailActionSection("游戏帧率上限 · 随时调节") {
            GameFrameRateStore.choices.forEachIndexed { index, rate ->
                if (index > 0) DetailActionDivider()
                Row(Modifier.fillMaxWidth().selectable(frameRate == rate, role = Role.RadioButton) {
                    frameRateError = runCatching { frameStore.write(rate); frameRate = rate }.isFailure
                }.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(if (rate == 0) "跟随游戏" else "$rate FPS", Modifier.weight(1f),
                        color = C.Ink, style = MaterialTheme.typography.titleSmall)
                    RadioButton(selected = frameRate == rate, onClick = null)
                }
            }
        }
        Text(if (frameRateError) "保存失败，请重试" else "无需重启。实际帧率仍受屏幕刷新率和设备性能限制。",
            color = if (frameRateError) C.Error else C.Muted,
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp))
        DetailActionSection("游戏方向") {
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
