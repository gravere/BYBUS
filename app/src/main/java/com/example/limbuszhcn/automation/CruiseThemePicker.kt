@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.example.limbuszhcn.automation

import com.example.limbuszhcn.guideTarget

import com.example.limbuszhcn.ui.theme.rowPress

import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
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

/** Route preferences can fall back to all packs when a floor is missing. Event lookup is strict. */
internal fun matchesThemePack(id:Int, theme:CruiseTheme?, query:String, hard:Boolean?, floor:Int):Boolean {
    val term=query.trim()
    if(term.isNotEmpty() && theme?.name?.contains(term,true)!=true && theme?.english?.contains(term,true)!=true &&
        !id.toString().contains(term.removePrefix("#")))return false
    if(hard==null && floor==0)return true
    if(theme==null)return false
    fun available(difficult:Boolean)=theme.floors(difficult).let{if(floor==0)it.isNotEmpty() else floor in it}
    return if(hard==null)available(false)||available(true) else available(hard)
}

/** Shared pack search, difficulty and floor controls. A route always edits one concrete floor. */
@Composable internal fun CruiseThemeFilters(
    query:String, onQuery:(String)->Unit, hard:Boolean?, floor:Int,
    allowAll:Boolean=false, floorState:LazyListState=rememberLazyListState(),
    searchHint:String="搜索卡包名称或编号",
    onFloor:((Boolean?,Int)->Unit)?=null
) {
    Column(Modifier.fillMaxWidth().guideTarget("卡包筛选"),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        if(onFloor!=null) {
            val options=if(allowAll)listOf(null,false,true) else listOf(false,true)
            SourceTabs(options,hard,{when(it){null->"全部";true->"困难";false->"普通"}},"卡包难度",{mode->
                val max=CruiseFloorThemes.maximum(mode!=false)
                onFloor(mode,if(allowAll&&floor>max)0 else floor.coerceAtMost(max))
            })
            val start=if(allowAll)0 else 1
            val end=CruiseFloorThemes.maximum(hard!=false)
            LaunchedEffect(floor,end) {
                if(floorState.layoutInfo.visibleItemsInfo.none{it.index==floor-start})floorState.scrollToItem(floor-start)
            }
            LazyRow(state=floorState,horizontalArrangement=Arrangement.spacedBy(7.dp),
                modifier=Modifier.fillMaxWidth().guideTarget("卡包楼层").testTag("theme-floor-list")) {
                items((start..end).toList(),key={it}) {n->
                    FilterChip(floor==n,{onFloor(hard,n)},modifier=Modifier.testTag("theme-floor-$n"),
                        label={Text(if(n==0)"全部楼层" else "第 $n 层",maxLines=1,softWrap=false)})
                }
            }
        }
        OutlinedTextField(query,{onQuery(it.take(100))},Modifier.fillMaxWidth().testTag("theme-search").guideTarget("搜索卡包"),
            singleLine=true,textStyle=MaterialTheme.typography.bodyMedium,
            placeholder={Text(searchHint)},shape=RoundedCornerShape(16.dp),
            trailingIcon=if(query.isEmpty())null else {{TextButton(onClick={onQuery("")}){Text("清空")}}})
    }
}

@Composable internal fun CruiseThemePicker(value:MirrorStrategy,onDismiss:()->Unit,onChange:(MirrorStrategy)->Unit) {
    val context=LocalContext.current
    var hard by rememberSaveable{mutableStateOf(true)}
    var floor by rememberSaveable{mutableIntStateOf(1)}
    var query by rememberSaveable{mutableStateOf("")}
    var catalog by remember{mutableStateOf<List<CruiseTheme>>(emptyList())}
    var gifts by remember{mutableStateOf<List<CruiseGift>>(emptyList())}
    LaunchedEffect(context) {
        gifts=withContext(Dispatchers.IO){
            runCatching{CruiseGiftCatalog.load(context,null,includeUnobserved=true,registryOnly=true)}.getOrDefault(emptyList())
        }
    }
    var refresh by remember{mutableIntStateOf(0)}
    var busy by remember{mutableStateOf(true)}
    var error by remember{mutableStateOf<String?>(null)}
    var updateNotice by remember{mutableStateOf<String?>(null)}
    var selectedId by rememberSaveable{mutableIntStateOf(0)}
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
    val giftIds=remember(query,gifts) {
        val term=query.trim()
        if(term.isBlank())emptySet() else gifts.filter {
            it.name.contains(term,true) || it.english.contains(term,true) || it.aliases.any { name->name.contains(term,true) }
        }.mapTo(mutableSetOf()){it.id}+listOfNotNull(term.removePrefix("#").toIntOrNull())
    }
    val visible=remember(catalog,hard,floor,query,shared,giftIds){
        catalog.filter{theme->
            val matchesGift=theme.giftPool.any(giftIds::contains)
            matchesThemePack(theme.id,theme,if(matchesGift)"" else query,hard.takeIf{exactFloorAvailable},if(exactFloorAvailable)floor else 0)
        }
    }
    val matchingPacks=visible.filter{t->t.giftPool.any(giftIds::contains)}.map{it.id}
    CruiseFullScreenDialog(onDismiss) {
        Surface(Modifier.fillMaxSize(),color=C.Background,contentColor=C.Ink) {
            Box(Modifier.fillMaxSize().safeDrawingPadding(),contentAlignment=Alignment.TopCenter) {
                Column(Modifier.widthIn(max=1040.dp).fillMaxSize()) {
                    Box(Modifier.padding(horizontal=20.dp)){CruiseHeader("主题卡包",onDismiss){TextButton(onDismiss){Text("完成")}}}
                    Column(Modifier.padding(horizontal=20.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        SourceTabs(listOf(false,true),shared,{if(it)"通用备选"else"逐层优先"},"选择顺序",{shared=it;selectedId=0;query=""})
                        CruiseThemeFilters(query,{query=it},hard,floor,searchHint="搜索卡包或饰品",onFloor=if(shared)null else {mode,n->
                            hard=requireNotNull(mode);floor=n;selectedId=0
                        })
                    }
                    LazyVerticalGrid(GridCells.Adaptive(132.dp),Modifier.weight(1f).testTag("theme-grid"),contentPadding=PaddingValues(20.dp),
                        verticalArrangement=Arrangement.spacedBy(10.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        if(matchingPacks.isNotEmpty())item("gift",span={GridItemSpan(maxLineSpan)}) {
                            CruisePanel {
                                val ids=visible.flatMap{it.giftPool}.toSet().intersect(giftIds)
                                val names=gifts.filter{it.id in ids}.map{it.name}.ifEmpty{ids.map{"#$it"}}
                                Text("含${names.take(3).joinToString("、")}的卡包 · ${matchingPacks.size}",style=MaterialTheme.typography.titleSmall)
                                val merged=(matchingPacks+selected).distinct()
                                FilledTonalButton({set(merged);selectedId=merged.first()},enabled=merged!=selected&&merged.size<=(if(shared)200 else 100)) {
                                    Text("优先选这些卡包",Modifier.guideTarget("优先选这些卡包"))
                                }
                                Text("只按专属饰品池匹配，进入卡包后不保证获得。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                            }
                        } else if(!busy&&query.isNotBlank()&&visible.isEmpty())item("empty",span={GridItemSpan(maxLineSpan)}) {
                            Text("没有匹配的卡包。通用掉落和合成饰品不限定卡包。",color=C.Muted)
                        }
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
                                    TextButton({set(selected.toMutableList().apply{add(at-1,removeAt(at))})},enabled=at>0){Text("提前",Modifier.guideTarget("提前"))}
                                    TextButton({set(selected.toMutableList().apply{add(at+1,removeAt(at))})},enabled=at>=0&&at<selected.lastIndex){Text("后移",Modifier.guideTarget("后移"))}
                                    TextButton({set(selected-selectedId);selectedId=0},enabled=at>=0){Text("移除",color=if(at>=0)C.Error else C.Muted)}
                                }
                            }
                            CountOption("每层最多刷新",value.themeRefreshLimit,0..99,true){onChange(value.copy(themeRefreshLimit=it))}
                            Text("先找逐层首选，用完刷新再按通用备选顺序选。只考虑当前难度可用的卡包。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                            ThemeBudget(value,if(shared)null else floor,onChange)
                        }}
                        item("catalog",contentType="search",span={GridItemSpan(maxLineSpan)}) {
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
