@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.example.limbuszhcn.automation

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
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

@Composable internal fun CruiseGiftPicture(gift:CruiseGift,modifier:Modifier=Modifier) {
    val context=LocalContext.current.applicationContext
    val bitmap by produceState(TeamArtwork.cachedGift(gift.id),gift.id,gift.image) {
        if(gift.image.isNotBlank())value=withContext(Dispatchers.IO){TeamArtwork.loadGift(context,gift.id,gift.image)}
    }
    Box(modifier,contentAlignment=Alignment.Center) {
        bitmap?.let{Image(it.asImageBitmap(),gift.name,Modifier.fillMaxSize(),contentScale=ContentScale.Fit)}
            ?:CruiseGlyph(CruiseIcon.Rewards,C.Accent,Modifier.size(28.dp))
    }
}

@Composable internal fun CruiseObservationPicker(value:MirrorStrategy,onDismiss:()->Unit,onChange:(MirrorStrategy)->Unit) {
    val context=LocalContext.current
    var mode by rememberSaveable {mutableIntStateOf(if(value.skipGiftObservation)1 else if(value.observedGifts.isNotEmpty())2 else 0)}
    var selected by rememberSaveable {mutableStateOf(value.observedGifts)}
    var budget by rememberSaveable {mutableIntStateOf(value.observationBudget)}
    var category by rememberSaveable {mutableStateOf("")}
    var tier by rememberSaveable {mutableStateOf<Int?>(null)}
    var query by rememberSaveable {mutableStateOf("")}
    var onlySelected by rememberSaveable {mutableStateOf(false)}
    var catalog by remember{mutableStateOf<List<CruiseGift>>(emptyList())}
    var live by remember{mutableStateOf<org.json.JSONObject?>(null)}
    var busy by remember{mutableStateOf(true)}
    var error by remember{mutableStateOf<String?>(null)}
    LaunchedEffect(Unit) {
        runCatching{withContext(Dispatchers.IO){val saved=CruiseGiftCatalog.saved(context);saved to CruiseGiftCatalog.load(context,saved)}}
            .onSuccess{live=it.first;catalog=it.second}.onFailure{error="暂时无法读取饰品目录"}
        busy=false
    }
    val inventory=LocalCruiseInventory.current
    val knownMaximum=CruiseStarlight.maximum(inventory,live)
    val maximum=knownMaximum?:16
    val balance=CruiseStarlight.balance(inventory)
    val cost=CruiseStarlight.cost(inventory,selected.size)
    val remaining=if(balance!=null&&cost!=null)balance-cost else null
    val synchronized=inventory?.optLong("savedAt")?.let{System.currentTimeMillis()-it in 0..10_000}==true
    LaunchedEffect(inventory?.optString("session"),inventory?.optLong("savedAt")) {
        val saved=withContext(Dispatchers.IO){runCatching{CruiseGiftCatalog.saved(context)}.getOrNull()}
        if(saved?.toString()!=live?.toString()) {
            val changed=saved?.optJSONArray("gifts")?.toString()!=live?.optJSONArray("gifts")?.toString()
            live=saved
            if(changed)runCatching{withContext(Dispatchers.IO){CruiseGiftCatalog.load(context,saved)}}.onSuccess{catalog=it}
        }
    }
    val unavailable=remember(live,inventory?.optString("session")) {
        val list=live?.takeIf{it.optString("session").isNotBlank()&&it.optString("session")==inventory?.optString("session")}?.optJSONArray("gifts")
        (0 until (list?.length()?:0)).mapNotNull{list?.optJSONObject(it)}.filter{it.optBoolean("unobservable")}.map{it.optInt("gift")}.toSet()
    }
    val maximumObservationTier=3
    val hasUnknownTier=catalog.any{it.tierFilterKey==0}
    val activeTier=tier?.takeIf{it in 1..maximumObservationTier||(it==0&&hasUnknownTier)}
    val visible=remember(catalog,category,query,onlySelected,selected,activeTier){
        CruiseGiftCatalog.visibleGifts(catalog,category,query,activeTier).filter{!onlySelected||it.id in selected}
    }
    val canSave=mode!=2||CruiseObservationSelection.canSave(selected,inventory,knownMaximum,unavailable)
    CruiseFullScreenDialog(onDismiss) {
        Surface(Modifier.fillMaxSize(),color=C.Background,contentColor=C.Ink) {
            Box(Modifier.fillMaxSize().safeDrawingPadding(),contentAlignment=Alignment.TopCenter) {
                Column(Modifier.widthIn(max=1040.dp).fillMaxSize()) {
                    Box(Modifier.padding(horizontal=20.dp)){CruiseHeader("饰品观测",onDismiss) {
                        TextButton({onChange(value.copy(skipGiftObservation=mode==1,observedGifts=if(mode==2)selected else emptyList(),observationBudget=if(mode==2)cost?:budget else budget));onDismiss()},enabled=canSave){Text("完成")}
                    }}
                    Box(Modifier.padding(horizontal=20.dp)){SourceTabs(listOf(0,1,2),mode,{listOf("沿用游戏","关闭","指定饰品")[it]},"饰品观测方式",{mode=it})}
                    if(mode!=2) {
                        Text(if(mode==1)"本队巡航会关闭开局饰品观测。" else "保留游戏中的观测开关；观测选择由你完成。",
                            Modifier.padding(24.dp),style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                    } else {
                        LazyVerticalGrid(GridCells.Adaptive(128.dp),Modifier.weight(1f).testTag("observation-grid"),contentPadding=PaddingValues(20.dp),
                            verticalArrangement=Arrangement.spacedBy(10.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            item("selection",span={GridItemSpan(maxLineSpan)}) {CruisePanel {
                                Row(verticalAlignment=Alignment.CenterVertically) {
                                    Text("已选 ${selected.size} / ${knownMaximum?:"—"}",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall,
                                        color=if(selected.size>maximum)C.Error else C.Ink)
                                    TextButton({onlySelected=!onlySelected}){Text(if(onlySelected)"查看全部" else "查看已选")}
                                    TextButton({selected=emptyList()},enabled=selected.isNotEmpty()){Text("清空")}
                                }
                                if(knownMaximum!=null&&selected.size>=maximum)Text(if(selected.size>maximum)"已超过游戏上限，请移除多余饰品。" else "已达到观测上限",style=MaterialTheme.typography.bodyMedium,color=C.Accent)
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                                    StarAmount(if(synchronized)"持有星芒" else "上次读取",balance,Modifier.weight(1f))
                                    StarAmount("观测消耗",cost,Modifier.weight(1f))
                                    StarAmount("选择后剩余",remaining,Modifier.weight(1f))
                                }
                                if(remaining!=null&&remaining<0)Text("星芒不足，请减少选择",color=C.Error,style=MaterialTheme.typography.bodyMedium)
                                else if(balance==null||cost==null) {
                                    Text("尚未读取星芒与价格",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                                    FilledTonalButton({
                                        runCatching{context.startActivity(CruiseLaunch.inventoryIntent(context))}
                                            .onFailure{error=it.message?:"暂时无法开始读取"}
                                    },Modifier.fillMaxWidth()){Text("读取游戏数据",style=MaterialTheme.typography.bodyMedium)}
                                } else if(knownMaximum==null)Text("可先选择饰品；进入观测页后核对数量上限，超出时暂停。",style=MaterialTheme.typography.bodySmall,color=C.Muted)
                            }}
                            item("search",span={GridItemSpan(maxLineSpan)}) {
                                OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),singleLine=true,textStyle=MaterialTheme.typography.bodyMedium,
                                    placeholder={Text("搜索饰品名称或编号")},shape=RoundedCornerShape(16.dp))
                            }
                            item("categories",span={GridItemSpan(maxLineSpan)}) {
                                LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                    item{FilterChip(category.isBlank(),{category=""},label={Text("全部")})}
                                    items(MirrorSystem.entries.filter{it!=MirrorSystem.Any}) {c->FilterChip(category==c.keyword,{category=c.keyword},label={Text(c.title)})}
                                    item{FilterChip(category=="None",{category="None"},label={Text("通用")})}
                                }
                            }
                            item("tiers",span={GridItemSpan(maxLineSpan)}) {
                                CruiseGiftTierFilter(activeTier,{tier=it},includeUnknown=hasUnknownTier,
                                    maximumTier=maximumObservationTier)
                            }
                            if(busy)item("loading",span={GridItemSpan(maxLineSpan)}){LinearProgressIndicator(Modifier.fillMaxWidth())}
                            error?.let{item("error",span={GridItemSpan(maxLineSpan)}){Text(it,color=C.Error)}}
                            if(!busy&&visible.isEmpty())item("empty",span={GridItemSpan(maxLineSpan)}){Text("没有符合条件的饰品",Modifier.padding(vertical=24.dp),color=C.Muted)}
                            items(visible,key={it.id}) {gift->
                                val chosen=gift.id in selected
                                val nextCost=CruiseStarlight.cost(inventory,selected.size+1)
                                val enabled=CruiseObservationSelection.canChoose(selected,gift.id,inventory,knownMaximum,unavailable)
                                Surface(shape=RoundedCornerShape(18.dp),color=if(chosen)C.AccentSoft else C.Panel,
                                    border=BorderStroke(if(chosen)2.dp else 1.dp,if(chosen)C.Accent else C.Line)) {
                                    Column(Modifier.clickable(enabled=enabled){selected=if(chosen)selected-gift.id else selected+gift.id}.padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                                        Box(Modifier.fillMaxWidth().heightIn(max=150.dp).aspectRatio(1f),contentAlignment=Alignment.TopEnd) {
                                            CruiseGiftPicture(gift,Modifier.fillMaxSize().padding(8.dp))
                                            if(chosen)Surface(color=C.Accent,shape=RoundedCornerShape(8.dp)){Text("已选",Modifier.padding(5.dp),color=C.OnPrimary,style=MaterialTheme.typography.labelSmall)}
                                        }
                                        Text(gift.name,Modifier.fillMaxWidth().basicMarquee(iterations=Int.MAX_VALUE),style=MaterialTheme.typography.labelLarge,maxLines=1,softWrap=false)
                                        Text("${gift.tierLabel} · #${gift.id}",style=MaterialTheme.typography.labelSmall,color=C.Muted)
                                        if(gift.id in unavailable)Text("当前不可观测",style=MaterialTheme.typography.labelSmall,color=C.Muted)
                                        else if(!chosen&&selected.size<maximum&&nextCost!=null&&balance!=null&&nextCost>balance)
                                            Text("星芒不足",style=MaterialTheme.typography.labelSmall,color=C.Error)
                                    }
                                }
                            }
                            val missing=selected.filter{id->catalog.none{it.id==id}}
                            if(missing.isNotEmpty())item("missing",span={GridItemSpan(maxLineSpan)}) {
                                Column {Text("以下饰品不在当前目录中",color=C.Error)
                                    missing.forEach{id->TextButton({selected=selected-id}){Text("移除 #$id")}}}
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun StarAmount(label:String,value:Int?,modifier:Modifier=Modifier) {
    Column(modifier,verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Text(label,style=MaterialTheme.typography.labelMedium,color=C.Muted)
        Text(value?.toString()?:"—",style=MaterialTheme.typography.titleMedium,color=if(value!=null&&value<0)C.Error else C.Accent)
    }
}
