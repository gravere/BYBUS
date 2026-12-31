package com.example.limbuszhcn.automation

import com.example.limbuszhcn.guideTarget

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.BybusDialog
import com.example.limbuszhcn.ui.theme.LauncherColors as C

// Only an explicit online action can create a share. Each new dialog starts offline.
@Composable internal fun ShareMethod(online:Boolean,enabled:Boolean,select:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        CruiseAction("离线码",CruiseIcon.Export,Modifier.weight(1f),enabled,primary=!online){select(false)}
        CruiseAction("在线短码",CruiseIcon.Signal,Modifier.weight(1f),enabled,primary=online){select(true)}
    }
}

// Unlike online sharing this action stays on the device and copies only the
// native code the game accepts, including any locally edited identity or E.G.O.
internal fun copyGameRoster(context:android.content.Context, profile:AutomationProfile) {
    val raw=CruiseTeams.gameCode(profile)
    requireNotNull(context.getSystemService(ClipboardManager::class.java))
        .setPrimaryClip(ClipData.newPlainText("边狱巴士编队码",raw))
}

@Composable internal fun ShortCodeReady(value:String,close:()->Unit) {
    val context=LocalContext.current
    var copied by remember(value){mutableStateOf<Boolean?>(null)}
    LaunchedEffect(value) {
        copied=runCatching {
            requireNotNull(context.getSystemService(ClipboardManager::class.java))
                .setPrimaryClip(ClipData.newPlainText("BYBUS 在线短码",value))
        }.isSuccess
    }
    BybusDialog(guide="team-share", onDismissRequest=close,title={Text("在线短码",Modifier.guideTarget("在线短码"))},text={
        Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally,
            verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(16.dp),color=C.AccentSoft) {
                SelectionContainer {
                    Text(value,Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=18.dp),
                        style=MaterialTheme.typography.titleMedium,fontFamily=FontFamily.Monospace,
                        color=C.OnAccentSoft,textAlign=TextAlign.Center)
                }
            }
            Text(when(copied) {
                true -> "已复制 · 长按短码可选取"
                false -> "自动复制失败，长按短码可选取并复制"
                null -> "长按短码可选取"
            },color=C.Muted,style=MaterialTheme.typography.bodyMedium,textAlign=TextAlign.Center)
        }
    },confirmButton={
        Button(onClick=close,modifier=Modifier.fillMaxWidth().heightIn(min=50.dp),
            shape=RoundedCornerShape(15.dp)){Text("完成")}
    })
}
