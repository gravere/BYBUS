@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.example.limbuszhcn.automation

import com.example.limbuszhcn.guideTarget

import com.example.limbuszhcn.ui.theme.rowPress

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable internal fun CruiseFusionGoalPicker(initial:List<CruiseFusionGoal>,onDismiss:()->Unit,catalogOnly:Boolean=false,onSave:(List<CruiseFusionGoal>)->Unit) {
    val context=LocalContext.current
    var goals by remember{mutableStateOf(initial)};var query by remember{mutableStateOf("")};var category by remember{mutableStateOf("")}
    var catalog by remember{mutableStateOf<List<CruiseGift>>(emptyList())};var busy by remember{mutableStateOf(true)};var error by remember{mutableStateOf<String?>(null)}
    var browsing by remember{mutableStateOf(catalogOnly)}
    var tier by remember{mutableStateOf<Int?>(null)}
    var targets by remember{mutableStateOf<List<CruiseGift>>(emptyList())}
    var reload by remember{mutableIntStateOf(0)}
    LaunchedEffect(context,reload) {
        busy=true
        error=null
        runCatching{withContext(Dispatchers.IO){
            val registry=CruiseGiftCatalog.registry(context)
            val currentTargets=if(catalogOnly)emptyList() else CruiseGiftCatalog.targetFusionGifts(
                CruiseGiftCatalog.load(context,CruiseGiftCatalog.saved(context),includeUnobserved=true))
            registry to currentTargets
        }}
            .onSuccess{(registry,currentTargets)->
                targets=currentTargets
                val known=registry.map{it.id}.toSet()
                catalog=registry+currentTargets.filter{it.id !in known}
            }
            .onFailure{error="无法读取饰品目录"};busy=false
    }
    val byId=remember(catalog){catalog.associateBy{it.id}}
    val visible=remember(targets,catalog,browsing,category,query,tier) {
        CruiseGiftCatalog.visibleGifts(if(browsing)catalog else targets,category,query,tier)
    }
    fun exitCatalog() {
        if(catalogOnly)onDismiss()
        else {browsing=false;if(tier==0||tier==-1)tier=null}
    }
    CruiseFullScreenDialog(onDismiss) {Surface(Modifier.fillMaxSize(),color=C.Background,contentColor=C.Ink) {
        Box(Modifier.fillMaxSize().safeDrawingPadding(),contentAlignment=Alignment.TopCenter) {
            Column(Modifier.widthIn(max=1040.dp).fillMaxSize()) {
                Box(Modifier.padding(horizontal=20.dp)){
                    if(browsing) CruiseHeader("镜像迷宫饰品图鉴",::exitCatalog) {
                        TextButton(::exitCatalog,Modifier.guideTarget("关闭图鉴")){Text(if(catalogOnly)"关闭" else "返回目标合成")}
                    }
                    else CruiseHeader("目标合成",onDismiss){TextButton({onSave(goals);onDismiss()},Modifier.guideTarget("完成")){Text("完成")}}
                }
                Box(Modifier.padding(horizontal=20.dp)){GiftCatalogToolbar(busy){reload++}}
                LazyVerticalGrid(GridCells.Adaptive(144.dp),Modifier.weight(1f),contentPadding=PaddingValues(20.dp),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    item("mode",span={GridItemSpan(maxLineSpan)}){CruisePanel {
                        if(browsing) Text("已收录 ${catalog.size} 件。含 5 种残影、EX 和历史限时联动饰品；强化版不单列。图鉴收录不代表本轮可获得或合成。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                        else {
                            Text("获得目标后停止",style=MaterialTheme.typography.titleSmall)
                            Text("按顺序尝试，次数按每轮镜像迷宫累计。保留合成材料，不自动出售。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                            TextButton({browsing=true},Modifier.guideTarget("查看饰品图鉴")){Text("查看饰品图鉴")}
                        }
                    }}
                    if(!browsing)goals.forEachIndexed{index,goal->item("goal-${goal.gift}",span={GridItemSpan(maxLineSpan)}){CruisePanel {
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            byId[goal.gift]?.let{CruiseGiftPicture(it,Modifier.size(54.dp))}
                            Column(Modifier.weight(1f)) {
                                Text("${index+1} · ${byId[goal.gift]?.name?:"饰品 #${goal.gift}"}",Modifier.basicMarquee(),maxLines=1,style=MaterialTheme.typography.titleSmall)
                            }
                            TextButton({goals=goals.toMutableList().apply{add(index-1,removeAt(index))}},enabled=index>0){Text("上移")}
                            IconButton({goals=goals.filterNot{it.gift==goal.gift}}){CruiseGlyph(CruiseIcon.Trash,C.Muted)}
                        }
                        CountOption("每轮最多尝试",goal.attempts,1..20,true){n->goals=goals.map{if(it.gift==goal.gift)it.copy(attempts=n)else it}}
                    }}}
                    item("search",contentType="search",span={GridItemSpan(maxLineSpan)}){OutlinedTextField(query,{query=it},Modifier.fillMaxWidth().guideTarget("查找饰品"),singleLine=true,placeholder={Text("搜索饰品名称或编号")},shape=RoundedCornerShape(16.dp))}
                    item("categories",span={GridItemSpan(maxLineSpan)}){LazyRow(Modifier.guideTarget("筛选体系"),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        item{FilterChip(category.isEmpty(),{category=""},label={Text("全部")})}
                        item{FilterChip(category=="None",{category="None"},label={Text("无关键词")})}
                        items(MirrorSystem.entries.filter{it!=MirrorSystem.Any}){system->FilterChip(category==system.keyword,{category=system.keyword},label={Text(system.title)})}
                    }}
                    item("tiers",span={GridItemSpan(maxLineSpan)}) {
                        CruiseGiftTierFilter(tier,{tier=it},includeSpecial=browsing,includeUnknown=browsing&&catalog.any{it.tierFilterKey==0})
                    }
                    if(busy)item(span={GridItemSpan(maxLineSpan)}){LinearProgressIndicator(Modifier.fillMaxWidth())}
                    error?.let{item(span={GridItemSpan(maxLineSpan)}){Text(it,color=C.Error)}}
                    if(!busy&&error==null&&visible.isEmpty())item(span={GridItemSpan(maxLineSpan)}) {
                        Text("未找到匹配的饰品",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                    }
                    items(visible,key={it.id}){gift->
                        val selected=!browsing&&goals.any{it.gift==gift.id}
                        Surface(shape=RoundedCornerShape(18.dp),color=if(selected)C.AccentSoft else C.Panel,border=BorderStroke(1.dp,if(selected)C.Accent else C.Line)) {
                            val card=if(browsing)Modifier else Modifier.rowPress(enabled=selected||goals.size<20){
                                goals=if(selected)goals.filterNot{it.gift==gift.id}else goals+CruiseFusionGoal(gift.id,gift.tier,gift.keyword)
                            }
                            Column(card.then(if(gift==visible.firstOrNull())Modifier.guideTarget("饰品目标")else Modifier).padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                CruiseGiftPicture(gift,Modifier.fillMaxWidth().height(90.dp))
                                Text(gift.name,Modifier.basicMarquee(),maxLines=1,style=MaterialTheme.typography.labelLarge)
                                Text("${gift.tierLabel} · #${gift.id}",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                                if(!browsing) Text(if(selected)"已加入目标" else "加入目标",style=MaterialTheme.typography.bodyMedium,color=C.Accent)
                                else if(gift.displayOnly||gift.materialOnly) Text(if(gift.materialOnly)"仅合成材料" else "仅图鉴",
                                    style=MaterialTheme.typography.labelSmall,color=C.Muted)
                            }
                        }
                    }
                }
            }
        }
    }}
}
