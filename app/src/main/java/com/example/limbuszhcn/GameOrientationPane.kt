package com.example.limbuszhcn

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
    val windows = remember(context) { com.example.limbuszhcn.container.GameWindowStore(context.filesDir.toPath()) }
    var windowMode by remember { mutableIntStateOf(windows.read()) }
    var windowError by remember { mutableStateOf(false) }
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, windows) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                windowMode = windows.read()
                frameRate = GameFrameRateStore.read(context)
                selected = store.read()
                resolution = resolutionStore.read()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val home=LocalHomeFx.current
    fun window(mode: Int) {
        windowError = runCatching {
            windows.write(mode)
            windowMode = mode
            if(mode==2)home?.choosePortrait(false)
        }.isFailure
    }
    val modeCard:@Composable ()->Unit={
        DetailCard {
            Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                IconTile(Glyph.Gamepad,true)
                Text("游戏内缩放", Modifier.weight(1f), style=MaterialTheme.typography.titleMedium)
                Switch(windowMode!=0, {window(if(it)1 else 0)},
                    modifier=Modifier.semantics{contentDescription="游戏内缩放开关"})
            }
            if(windowMode!=0)SourceTabs(listOf(1,2),windowMode,{if(it==1)"全屏" else "应用内分栏"},"显示方式",::window)
            Text(when {
                windowError -> "未能保存显示方式，请重试"
                windowMode==0 -> "需要在首页玩时，拉下车票的窗口纸条再启动。"
                windowMode==2 -> "下次横屏启动时，左侧操作游戏，右侧切换功能。"
                else -> "在悬浮窗的「游戏画面」里可切换系统支持的窗口。"
            },color=if(windowError)C.Error else C.Muted,style=MaterialTheme.typography.bodyMedium)
        }
    }
    val renderCard:@Composable ()->Unit={
        DetailCard {
            Text("渲染分辨率",Modifier.guideTarget("渲染分辨率"),style=MaterialTheme.typography.titleMedium)
            SourceTabs(listOf(100,75,50),resolution.percent,{ "$it%" },"分辨率",{ percent ->
                val next=resolution.copy(percent=percent)
                resolutionError=runCatching{resolutionStore.write(next);resolution=next}.isFailure
            })
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text("后台巡航自动降至 50%",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
                Switch(resolution.backgroundPercent==50,onCheckedChange={checked->
                    val next=resolution.copy(backgroundPercent=if(checked)50 else 0)
                    resolutionError=runCatching{resolutionStore.write(next);resolution=next}.isFailure
                })
            }
            if(resolutionError)Text("保存失败，请重试",color=C.Error)
            HorizontalDivider(color=C.Line)
            Text("帧率上限",Modifier.guideTarget("帧率上限"),style=MaterialTheme.typography.titleMedium)
            WorkspaceChoices(GameFrameRateStore.choices,frameRate,3,{if(it==0)"跟随游戏" else "$it FPS"}) { rate->
                frameRateError=runCatching{frameStore.write(rate);frameRate=rate}.isFailure
            }
            if(frameRateError)Text("保存失败，请重试",color=C.Error)
        }
    }
    val directionCard:@Composable ()->Unit={
        DetailCard {
            Text("游戏方向",Modifier.guideTarget("游戏方向"),style=MaterialTheme.typography.titleMedium)
            WorkspaceChoices(GameScreenOrientation.entries,selected,2,{it.title}) { value->
                error=runCatching{store.write(value);selected=value}.isFailure
            }
            Text(if(error)"保存失败，请重试" else "重新启动游戏后生效",color=if(error)C.Error else C.Muted,
                style=MaterialTheme.typography.bodyMedium)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val font=androidx.compose.ui.platform.LocalDensity.current.fontScale
        if(maxWidth>=740.dp && maxWidth>=608.dp*font) {
            Row(horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(16.dp)) {
                    modeCard()
                    directionCard()
                }
                Box(Modifier.weight(1f)){renderCard()}
            }
        } else Column(verticalArrangement=Arrangement.spacedBy(16.dp)) {
            modeCard()
            renderCard()
            directionCard()
        }
    }
}
