@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.example.limbuszhcn.automation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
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

@Composable internal fun CruiseFusionGoalPicker(initial:List<CruiseFusionGoal>,onDismiss:()->Unit,onSave:(List<CruiseFusionGoal>)->Unit) {
    val context=LocalContext.current
    var goals by remember{mutableStateOf(initial)};var query by remember{mutableStateOf("")};var category by remember{mutableStateOf("")}
    var catalog by remember{mutableStateOf<List<CruiseGift>>(emptyList())};var busy by remember{mutableStateOf(true)};var error by remember{mutableStateOf<String?>(null)}
    LaunchedEffect(Unit) {
        runCatching{withContext(Dispatchers.IO){CruiseGiftCatalog.load(context,CruiseGiftCatalog.saved(context),includeUnobserved=true)}}
            .onSuccess{catalog=it.filter{g->g.tier in 1..5&&g.keyword in MirrorSystem.entries.map{m->m.keyword}+"None"}}
            .onFailure{error="无法读取饰品目录"};busy=false
    }
    val byId=remember(catalog){catalog.associateBy{it.id}}
    CruiseFullScreenDialog(onDismiss) {Surface(Modifier.fillMaxSize(),color=C.Background,contentColor=C.Ink) {
        Box(Modifier.fillMaxSize().safeDrawingPadding(),contentAlignment=Alignment.TopCenter) {
            Column(Modifier.widthIn(max=1040.dp).fillMaxSize()) {
                Box(Modifier.padding(horizontal=20.dp)){CruiseHeader("目标合成",onDismiss){TextButton({onSave(goals);onDismiss()}){Text("完成")}}}
                LazyVerticalGrid(GridCells.Adaptive(144.dp),Modifier.weight(1f),contentPadding=PaddingValues(20.dp),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    item("mode",span={GridItemSpan(maxLineSpan)}){CruisePanel {
                        Text("获得目标后停止",style=MaterialTheme.typography.titleSmall)
                        Text("按顺序尝试，次数按每轮镜像迷宫累计。保留合成材料，不自动出售。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                    }}
                    goals.forEachIndexed{index,goal->item("goal-${goal.gift}",span={GridItemSpan(maxLineSpan)}){CruisePanel {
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
                    item("search",span={GridItemSpan(maxLineSpan)}){OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),singleLine=true,placeholder={Text("搜索饰品名称或编号")},shape=RoundedCornerShape(16.dp))}
                    item("categories",span={GridItemSpan(maxLineSpan)}){LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        item{FilterChip(category.isEmpty(),{category=""},label={Text("全部")})}
                        items(MirrorSystem.entries.filter{it!=MirrorSystem.Any}){system->FilterChip(category==system.keyword,{category=system.keyword},label={Text(system.title)})}
                    }}
                    if(busy)item(span={GridItemSpan(maxLineSpan)}){LinearProgressIndicator(Modifier.fillMaxWidth())}
                    error?.let{item(span={GridItemSpan(maxLineSpan)}){Text(it,color=C.Error)}}
                    items(catalog.filter{(category.isEmpty()||it.keyword==category)&&(query.isEmpty()||it.name.contains(query,true)||it.english.contains(query,true)||it.id.toString().contains(query))},key={it.id}){gift->
                        val selected=goals.any{it.gift==gift.id}
                        Surface(shape=RoundedCornerShape(18.dp),color=if(selected)C.AccentSoft else C.Panel,border=BorderStroke(1.dp,if(selected)C.Accent else C.Line)) {
                            Column(Modifier.clickable(enabled=selected||goals.size<20){goals=if(selected)goals.filterNot{it.gift==gift.id}else goals+CruiseFusionGoal(gift.id,gift.tier,gift.keyword)}.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                CruiseGiftPicture(gift,Modifier.fillMaxWidth().height(90.dp))
                                Text(gift.name,Modifier.basicMarquee(),maxLines=1,style=MaterialTheme.typography.labelLarge)
                                Text(if(selected)"已加入目标" else "加入目标",style=MaterialTheme.typography.bodyMedium,color=C.Accent)
                            }
                        }
                    }
                }
            }
        }
    }}
}
