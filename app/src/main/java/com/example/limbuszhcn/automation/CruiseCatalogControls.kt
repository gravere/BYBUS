package com.example.limbuszhcn.automation

import com.example.limbuszhcn.guideTarget

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable internal fun CruiseAction(label:String,icon:CruiseIcon,modifier:Modifier=Modifier,
    enabled:Boolean=true,primary:Boolean=false,busy:Boolean=false,onClick:()->Unit) {
    val active=enabled || busy
    val tint=when { !active->C.Muted; primary->C.OnPrimary; else->C.OnAccentSoft }
    Surface(onClick=onClick,modifier=modifier.guideTarget(label),enabled=enabled&&!busy,shape=RoundedCornerShape(14.dp),
        color=when { !active->C.Line.copy(alpha=.18f); primary->MaterialTheme.colorScheme.primary; else->C.AccentSoft },
        contentColor=tint) {
        Row(Modifier.heightIn(min=46.dp).padding(horizontal=12.dp,vertical=9.dp),
            horizontalArrangement=Arrangement.spacedBy(8.dp,Alignment.CenterHorizontally),
            verticalAlignment=Alignment.CenterVertically) {
            if(busy)CircularProgressIndicator(Modifier.size(17.dp),color=tint,strokeWidth=2.dp)
            else CruiseGlyph(icon,tint,Modifier.size(19.dp))
            Text(label,style=MaterialTheme.typography.labelLarge,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
    }
}

@Composable internal fun CruiseSegments(labels:List<String>,selected:Int,enabled:Boolean=true,choose:(Int)->Unit) {
    Surface(color=C.AccentSoft.copy(alpha=.58f),shape=RoundedCornerShape(15.dp)) {
        Row(Modifier.fillMaxWidth().padding(4.dp),horizontalArrangement=Arrangement.spacedBy(2.dp)) {
            labels.forEachIndexed { index,label ->
                val active=selected==index
                Surface(onClick={choose(index)},modifier=Modifier.weight(1f).guideTarget(label),enabled=enabled,
                    color=if(active)MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent,
                    contentColor=if(active)C.OnPrimary else C.OnAccentSoft,shape=RoundedCornerShape(12.dp)) {
                    Box(Modifier.heightIn(min=40.dp).padding(horizontal=2.dp,vertical=7.dp),contentAlignment=Alignment.Center) {
                        Text(label,style=MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable internal fun CruiseCatalogStatus(text:String,failed:Boolean) {
    val color=if(failed)C.Error else C.Accent
    Surface(color=color.copy(alpha=.09f),shape=RoundedCornerShape(12.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=9.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            CruiseGlyph(if(failed)CruiseIcon.Signal else CruiseIcon.Check,color,Modifier.size(18.dp))
            Text(text,color=color,style=MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Keep sync state outside lazy items, so scrolling cannot drop a result or restart a request. */
@Composable internal fun GiftCatalogToolbar(busy:Boolean,reload:()->Unit) {
    val context=LocalContext.current.applicationContext
    var running by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(running) {
        if(running) {
            val result=withContext(Dispatchers.IO) { runCatching { CruiseGiftIndex.refresh(context) } }
            running=false
            failed=result.isFailure
            message=result.getOrNull()?:"同步未完成，已保留原饰品目录"
            if(!failed)reload()
        }
    }
    Surface(shape=RoundedCornerShape(16.dp),color=C.Panel,border=BorderStroke(1.dp,C.Line.copy(alpha=.42f))) {
        Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            CruiseGlyph(CruiseIcon.Library,C.Accent,Modifier.size(21.dp))
            Text(if(running)"正在核对饰品" else message?:"饰品目录",Modifier.weight(1f),
                style=MaterialTheme.typography.labelLarge,color=if(!running&&failed)C.Error else C.Ink)
            CruiseAction(if(running)"同步中" else "同步饰品",CruiseIcon.Sync,enabled=!busy,busy=running) {running=true}
        }
    }
}
