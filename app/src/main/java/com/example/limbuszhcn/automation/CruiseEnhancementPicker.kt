@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.example.limbuszhcn.automation

import com.example.limbuszhcn.guideTarget

import androidx.compose.foundation.*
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

@Composable internal fun CruiseEnhancementPicker(value:CruiseShopOptions,onDismiss:()->Unit,purchaseMode:Boolean=false,onChange:(CruiseShopOptions)->Unit) {
    val context=LocalContext.current
    var rules by remember{mutableStateOf(value.enhancements)}
    var query by remember{mutableStateOf("")}
    var category by remember{mutableStateOf("")}
    var tier by remember{mutableStateOf<Int?>(null)}
    var catalog by remember{mutableStateOf<List<CruiseGift>>(emptyList())}
    var busy by remember{mutableStateOf(true)}
    var error by remember{mutableStateOf<String?>(null)}
    var reload by remember{mutableIntStateOf(0)}
    LaunchedEffect(context,reload) {
        busy=true
        error=null
        runCatching{withContext(Dispatchers.IO){CruiseGiftCatalog.load(context,CruiseGiftCatalog.saved(context),includeUnobserved=true)}}
            .onSuccess{catalog=it}.onFailure{error="暂时无法读取饰品目录"}
        busy=false
    }
    val byId=remember(catalog){catalog.associateBy{it.id}}
    val visible=remember(catalog,category,query,tier){CruiseGiftCatalog.visibleGifts(catalog,category,query,tier)}
    fun level(id:Int,next:Int) {rules=if(next==0)rules.filterNot{it.gift==id}
        else if(rules.any{it.gift==id})rules.map{if(it.gift==id)it.copy(level=next)else it}
        else rules+CruiseGiftEnhancement(id,next)}
    CruiseFullScreenDialog(onDismiss) {
        Surface(Modifier.fillMaxSize(),color=C.Background,contentColor=C.Ink) {
            Box(Modifier.fillMaxSize().safeDrawingPadding(),contentAlignment=Alignment.TopCenter) {
                Column(Modifier.widthIn(max=1040.dp).fillMaxSize()) {
                    Box(Modifier.padding(horizontal=20.dp)){CruiseHeader(if(purchaseMode)"购买优先级" else "逐件强化",onDismiss){
                        TextButton({onChange(value.copy(enhancements=rules));onDismiss()},Modifier.guideTarget("完成")){Text("完成")}
                    }}
                    Box(Modifier.padding(horizontal=20.dp)){GiftCatalogToolbar(busy){reload++}}
                    LazyVerticalGrid(GridCells.Adaptive(144.dp),Modifier.weight(1f),contentPadding=PaddingValues(20.dp),
                        verticalArrangement=Arrangement.spacedBy(10.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        if(rules.isNotEmpty())item("order",span={GridItemSpan(maxLineSpan)}) {
                            CruisePanel {
                                Text(if(purchaseMode)"购买顺序" else "强化顺序",style=MaterialTheme.typography.titleSmall)
                                rules.forEachIndexed{index,rule->
                                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                        Text("${index+1}",style=MaterialTheme.typography.labelMedium,color=C.Muted)
                                        Text(byId[rule.gift]?.name?:"饰品 #${rule.gift}",Modifier.weight(1f).basicMarquee(),maxLines=1,softWrap=false,style=MaterialTheme.typography.bodyMedium)
                                        if(!purchaseMode)Text(if(rule.level==1)"+" else "++",style=MaterialTheme.typography.labelLarge,color=C.Accent)
                                        TextButton({rules=rules.toMutableList().apply{add(index-1,removeAt(index))}},enabled=index>0,
                                            contentPadding=PaddingValues(horizontal=8.dp)){Text("上移")}
                                        IconButton({level(rule.gift,0)}){CruiseGlyph(CruiseIcon.Trash,C.Muted)}
                                    }
                                }
                            }
                        }
                        item("search",contentType="search",span={GridItemSpan(maxLineSpan)}) {
                            OutlinedTextField(query,{query=it},Modifier.fillMaxWidth().guideTarget("查找饰品"),singleLine=true,textStyle=MaterialTheme.typography.bodyMedium,
                                placeholder={Text("搜索饰品名称或编号")},shape=RoundedCornerShape(16.dp))
                        }
                        item("categories",span={GridItemSpan(maxLineSpan)}) {
                            LazyRow(Modifier.guideTarget("筛选体系"),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                item{FilterChip(category.isBlank(),{category=""},label={Text("全部")})}
                                item{FilterChip(category=="None",{category="None"},label={Text("无关键词")})}
                                items(MirrorSystem.entries.filter{it!=MirrorSystem.Any}){c->FilterChip(category==c.keyword,{category=c.keyword},label={Text(c.title)})}
                            }
                        }
                        item("tiers",span={GridItemSpan(maxLineSpan)}) {
                            CruiseGiftTierFilter(tier,{tier=it},includeUnknown=catalog.any{it.tierFilterKey==0})
                        }
                        if(busy)item("loading",span={GridItemSpan(maxLineSpan)}){LinearProgressIndicator(Modifier.fillMaxWidth())}
                        error?.let{item("error",span={GridItemSpan(maxLineSpan)}){Text(it,color=C.Error)}}
                        if(!busy&&visible.isEmpty())item("empty",span={GridItemSpan(maxLineSpan)}){Text("没有符合条件的饰品",style=MaterialTheme.typography.bodyMedium,color=C.Muted)}
                        items(visible,key={it.id}){gift->
                            val selected=rules.firstOrNull{it.gift==gift.id}?.level?:0
                            Surface(shape=RoundedCornerShape(18.dp),color=if(selected>0)C.AccentSoft else C.Panel,
                                border=BorderStroke(1.dp,if(selected>0)C.Accent else C.Line)) {
                                Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                    CruiseGiftPicture(gift,Modifier.fillMaxWidth().height(80.dp))
                                    Text(gift.name,Modifier.fillMaxWidth().basicMarquee(),style=MaterialTheme.typography.labelLarge,maxLines=1,softWrap=false)
                                    Text("${gift.tierLabel} · #${gift.id}",style=MaterialTheme.typography.labelSmall,color=C.Muted)
                                    Row(Modifier.fillMaxWidth().then(if(gift==visible.firstOrNull())Modifier.guideTarget("饰品目标") else Modifier),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                        (if(purchaseMode)listOf(1) else listOf(1,2)).forEach{target->FilterChip(selected==target,{level(gift.id,if(selected==target)0 else target)},
                                            modifier=Modifier.weight(1f),enabled=selected>0||rules.size<200,
                                            label={Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center){Text(if(purchaseMode)"优先购买" else if(target==1)"+" else "++")}})}
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
