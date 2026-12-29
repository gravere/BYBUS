package com.example.limbuszhcn.mods

import com.example.limbuszhcn.guideTarget

import android.graphics.Typeface
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable internal fun FontSelection(items:List<ModStore.Package>,busy:Boolean,reset:()->Unit) {
    val active=items.filter { it.fontRoles!=0 }
    Column(Modifier.fillMaxWidth().background(C.Panel,RoundedCornerShape(18.dp)).padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("游戏中文字体",Modifier.weight(1f).guideTarget("游戏中文字体"),style=MaterialTheme.typography.titleMedium)
            com.example.limbuszhcn.GuideButton("fonts")
            if(active.isNotEmpty())TextButton(reset,enabled=!busy){Text("恢复默认")}
        }
        listOf(GameFonts.TITLE to "标题",GameFonts.BODY to "正文").forEach { (role,title) ->
            Row(Modifier.guideTarget(title),horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                Text(title,color=C.Muted)
                Text(active.firstOrNull { it.fontRoles and role!=0 }?.name ?: "内置字体",
                    maxLines=1,overflow=TextOverflow.Ellipsis,color=C.Accent)
            }
        }
        Text("游戏会重新排版，缺字由内置字体补齐。",Modifier.guideTarget("字体回退"),style=MaterialTheme.typography.bodyMedium,color=C.Muted)
    }
}

@Composable internal fun FontSample(item:ModStore.Package,store:ModStore,busy:Boolean,onRoles:(Int)->Unit) {
    val asset=item.font ?: return
    val preview by produceState<Result<Typeface>?>(null,item.id) {
        value=withContext(Dispatchers.IO) {
            runCatching { requireNotNull(Typeface.Builder(store.assetPath(item,asset).toFile()).setTtcIndex(0).build()) }
        }
    }
    val family=remember(preview) { preview?.getOrNull()?.let { FontFamily(it) } }
    Column(Modifier.fillMaxWidth().background(C.AccentSoft,RoundedCornerShape(14.dp)).padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(6.dp)) {
        if(family!=null) {
            Text("镜像迷宫",Modifier.guideTarget("镜像迷宫"),style=MaterialTheme.typography.headlineSmall,fontFamily=family)
            Text("巴士驶过都市，下一站即将抵达。",style=MaterialTheme.typography.bodyLarge,fontFamily=family)
        } else Text(if(preview==null)"正在载入预览" else "此设备无法预览该字体")
    }
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        listOf(GameFonts.TITLE to "标题", GameFonts.BODY to "正文").forEach { (role,label) ->
            FilterChip(selected=item.fontRoles and role!=0,onClick={onRoles(item.fontRoles xor role)},
                label={Text(label)},enabled=!busy)
        }
    }
}
