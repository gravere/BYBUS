@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.example.limbuszhcn.automation

import com.example.limbuszhcn.ui.theme.rowPress

import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.limbuszhcn.SourceTabs
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable internal fun CruiseThemePicture(theme:CruiseTheme,modifier:Modifier=Modifier) {
    val context=LocalContext.current.applicationContext
    val bitmap by produceState(TeamArtwork.cachedTheme(theme.image),theme.image){value=withContext(Dispatchers.IO){TeamArtwork.loadTheme(context,theme.image)}}
    val overlay by produceState(TeamArtwork.cachedTheme(theme.overlay),theme.overlay){
        if(theme.overlay.isNotEmpty())value=withContext(Dispatchers.IO){TeamArtwork.loadTheme(context,theme.overlay)}
    }
    Box(modifier,contentAlignment=Alignment.Center) {
        bitmap?.let{Image(it.asImageBitmap(),theme.name,Modifier.fillMaxSize(),contentScale=ContentScale.Fit)}
            ?:CruiseGlyph(CruiseIcon.Maze,C.Accent,Modifier.size(28.dp))
        overlay?.let{Image(it.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=ContentScale.Fit)}
    }
}

/** Shared illustrated card: route editing toggles priority; event editing opens a pack. */
@Composable internal fun CruiseThemeTile(
    id: Int, name: String, theme: CruiseTheme?, badge: String? = null,
    highlighted: Boolean = false, subtitle: String = "#$id",
    modifier: Modifier = Modifier, onClick: () -> Unit
) {
    Surface(shape = RoundedCornerShape(18.dp), color = if (highlighted) C.AccentSoft else C.Panel,
        border = BorderStroke(if (highlighted) 2.dp else 1.dp, if (highlighted) C.Accent else C.Line)) {
        Column(modifier.rowPress(onClick = onClick).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.fillMaxWidth().heightIn(max = 210.dp).aspectRatio(.72f),
                contentAlignment = Alignment.TopEnd) {
                if (theme != null) CruiseThemePicture(theme, Modifier.fillMaxSize())
                else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CruiseGlyph(CruiseIcon.Maze, C.Accent, Modifier.size(28.dp))
                }
                if (badge != null) Surface(color = C.Accent, shape = RoundedCornerShape(8.dp)) {
                    Text(badge, Modifier.padding(7.dp), color = C.OnPrimary, style = MaterialTheme.typography.labelMedium)
                }
            }
            Text(name, Modifier.fillMaxWidth().basicMarquee(iterations = Int.MAX_VALUE),
                style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = C.Muted, maxLines = 1)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun CruiseThemePicker(value:MirrorStrategy,onDismiss:()->Unit,onChange:(MirrorStrategy)->Unit) {
    val context=LocalContext.current
    var hard by rememberSaveable{mutableStateOf(true)}
    var floor by rememberSaveable{mutableIntStateOf(1)}
    var query by rememberSaveable{mutableStateOf("")}
    var catalog by remember{mutableStateOf<List<CruiseTheme>>(emptyList())}
    var refresh by remember{mutableIntStateOf(0)}
    var busy by remember{mutableStateOf(true)}
    var error by remember{mutableStateOf<String?>(null)}
    var updateNotice by remember{mutableStateOf<String?>(null)}
    var selectedId by remember{mutableIntStateOf(0)}
    var shared by rememberSaveable{mutableStateOf(false)}
    val key=CruiseFloorThemes.key(hard,floor)
    val selected=if(shared)value.picks.common else value.floorThemes[key].orEmpty()
    LaunchedEffect(refresh) {
        busy=true;error=null;updateNotice=null
        runCatching{withContext(Dispatchers.IO){CruiseThemeCatalog.snapshot(context,refresh>0)}}
            .onSuccess{catalog=it.themes;if(it.refreshFailed)error=it.message else updateNotice=it.message}.onFailure{error=it.message?:"无法读取卡包"}
        busy=false
    }
    fun set(ids:List<Int>) {
        if(shared) {onChange(value.copy(picks=value.picks.copy(common=ids)));return}
        onChange(value.copy(floorThemes=value.floorThemes.toMutableMap().apply{if(ids.isEmpty())remove(key)else put(key,ids)}))}
    val exactFloorAvailable=!shared&&catalog.any{floor in it.floors(hard)}
    val visible=remember(catalog,hard,floor,query,shared){catalog.filter{(!exactFloorAvailable||floor in it.floors(hard))&&
        (query.isBlank()||it.name.contains(query,true)||it.english.contains(query,true)||it.id.toString().contains(query))}}
    CruiseFullScreenDialog(onDismiss) {
        Surface(Modifier.fillMaxSize(),color=C.Background,contentColor=C.Ink) {
            Box(Modifier.fillMaxSize().safeDrawingPadding(),contentAlignment=Alignment.TopCenter) {
                Column(Modifier.widthIn(max=1040.dp).fillMaxSize()) {
                    Box(Modifier.padding(horizontal=20.dp)){CruiseHeader("主题卡包",onDismiss){TextButton(onDismiss){Text("完成")}}}
                    Column(Modifier.padding(horizontal=20.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        SourceTabs(listOf(false,true),shared,{if(it)"通用备选"else"逐层优先"},"选择顺序",{shared=it;selectedId=0;query=""})
                        if(!shared)SourceTabs(listOf(false,true),hard,{if(it)"困难"else"普通"},"卡包难度",{hard=it;floor=floor.coerceAtMost(CruiseFloorThemes.maximum(it));selectedId=0})
                        if(!shared)LazyRow(horizontalArrangement=Arrangement.spacedBy(7.dp)) {items((1..CruiseFloorThemes.maximum(hard)).toList()) {n->
                            FilterChip(floor==n,{floor=n;selectedId=0},label={Text("第 $n 层",maxLines=1,softWrap=false)})
                        }}
                        OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),singleLine=true,textStyle=MaterialTheme.typography.bodyMedium,
                            placeholder={Text("搜索卡包名称或编号")},shape=RoundedCornerShape(16.dp))
                    }
                    LazyVerticalGrid(GridCells.Adaptive(132.dp),Modifier.weight(1f).testTag("theme-grid"),contentPadding=PaddingValues(20.dp),
                        verticalArrangement=Arrangement.spacedBy(10.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        item("order",span={GridItemSpan(maxLineSpan)}) {CruisePanel {
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Text(if(selected.isEmpty())"按通用规则选包"else"优先顺序 · ${selected.size} 个",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
                                TextButton({set(emptyList())},enabled=selected.isNotEmpty()){Text("重选")}
                            }
                            if(selected.isNotEmpty()) {
                                LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {items(selected,key={it}) {id->
                                    val row=catalog.firstOrNull{it.id==id}
                                    FilterChip(selectedId==id,{selectedId=id},label={
                                        Text("${selected.indexOf(id)+1}  ${row?.name?:"卡包 $id"}",Modifier.widthIn(max=220.dp).basicMarquee(iterations=Int.MAX_VALUE),maxLines=1,softWrap=false)
                                    })
                                }}
                                val at=selected.indexOf(selectedId)
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                                    TextButton({set(selected.toMutableList().apply{add(at-1,removeAt(at))})},enabled=at>0){Text("提前")}
                                    TextButton({set(selected.toMutableList().apply{add(at+1,removeAt(at))})},enabled=at>=0&&at<selected.lastIndex){Text("后移")}
                                    TextButton({set(selected-selectedId);selectedId=0},enabled=at>=0){Text("移除",color=if(at>=0)C.Error else C.Muted)}
                                }
                            }
                            CountOption("每层最多刷新",value.themeRefreshLimit,0..99,true){onChange(value.copy(themeRefreshLimit=it))}
                            Text("先找逐层首选，用完刷新再按通用备选顺序选。只考虑当前难度可用的卡包。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                            ThemeBudget(value,onChange)
                        }}
                        item("catalog",span={GridItemSpan(maxLineSpan)}) {
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Text(if(shared)"全部卡包 · ${visible.size}" else if(exactFloorAvailable)"本层卡包 · ${visible.size}" else "卡包偏好 · ${visible.size}",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
                                CruiseAction(if(busy)"读取中" else "同步卡包",CruiseIcon.Sync,busy=busy){refresh++}
                            }
                        }
                        if(!shared&&!exactFloorAvailable&&!busy)item("floor-unavailable",span={GridItemSpan(maxLineSpan)}) {
                            Text("本层目录尚未收录。可先选择偏好，运行时只选游戏实际出现的卡包。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                        }
                        if(busy)item("loading",span={GridItemSpan(maxLineSpan)}){LinearProgressIndicator(Modifier.fillMaxWidth())}
                        updateNotice?.let{message->item("updated",span={GridItemSpan(maxLineSpan)}){Text(message,color=C.Muted,style=MaterialTheme.typography.bodyMedium)}}
                        error?.let{message->item("error",span={GridItemSpan(maxLineSpan)}){Text(message,color=C.Error,style=MaterialTheme.typography.bodyMedium)}}
                        items(visible,key={it.id}){theme->
                            val rank=selected.indexOf(theme.id)+1
                            CruiseThemeTile(theme.id, theme.name, theme, badge = rank.takeIf { it > 0 }?.toString(),
                                highlighted = rank > 0) {
                                if(rank>0||selected.size<(if(shared)200 else 100))set(if (rank > 0) selected - theme.id else selected + theme.id)
                                selectedId = theme.id
                            }
                        }
                    }
                }
            }
        }
    }
}
