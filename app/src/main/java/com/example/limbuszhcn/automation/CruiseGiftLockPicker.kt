package com.example.limbuszhcn.automation

import com.example.limbuszhcn.guideTarget

import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A per-team lock covers all copies of the selected gift ID, regardless of enhancement. */
@Composable
internal fun CruiseGiftLockOption(locked:Set<Int>,editable:Boolean,allFloors:Boolean=false,onChange:(Set<Int>)->Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton({open=true},Modifier.fillMaxWidth(),enabled=editable) {
        Text(if(allFloors)"饰品锁定 · 全部楼层" else "E.G.O 饰品锁定",Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
        Text(if(locked.isEmpty())"未锁定" else "${locked.size} 件",style=MaterialTheme.typography.bodyMedium)
    }
    if(open)CruiseGiftLockPicker(locked,{open=false}){onChange(it);open=false}
}

private const val LOCK_LIMIT=200 // MirrorStrategy's existing persisted protectedGifts limit.

@Composable
internal fun CruiseGiftLockPicker(locked:Set<Int>,onDismiss:()->Unit,trigger:Boolean=false,onSave:(Set<Int>)->Unit) {
    val context=LocalContext.current
    var chosen by remember { mutableStateOf(locked) }
    var query by remember { mutableStateOf("") }
    var tier by remember { mutableStateOf<Int?>(null) }
    var onlyLocked by remember { mutableStateOf(false) }
    var catalog by remember { mutableStateOf<List<CruiseGift>>(emptyList()) }
    var busy by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var reload by remember{mutableIntStateOf(0)}
    LaunchedEffect(context,reload) {
        busy=true
        failed=false
        runCatching{withContext(Dispatchers.IO){
            (CruiseGiftCatalog.registry(context)+CruiseGiftCatalog.load(context,CruiseGiftCatalog.saved(context),includeUnobserved=true))
                .distinctBy{it.id}
        }}.onSuccess{catalog=it}.onFailure{failed=true}
        busy=false
    }
    val catalogIds=remember(catalog){catalog.mapTo(hashSetOf()){it.id}}
    val visible=remember(catalog,chosen,onlyLocked,query,tier) {
        val missing=chosen.filterNot(catalogIds::contains)
            .map{CruiseGift(it,"饰品 #$it","","","",0)}
        val candidates=(catalog+missing).filter{!onlyLocked||it.id in chosen}
        CruiseGiftCatalog.visibleGifts(candidates,"",query.trim(),tier)
    }
    fun toggle(id:Int) {
        if(id in chosen)chosen=chosen-id
        else if(trigger)chosen=setOf(id)
        else if(chosen.size<LOCK_LIMIT)chosen=chosen+id
    }
    CruiseFullScreenDialog(onDismiss) {
        Surface(Modifier.fillMaxSize(),color=C.Background,contentColor=C.Ink) {
            Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                Column(Modifier.widthIn(max=1040.dp).fillMaxSize().align(Alignment.TopCenter)) {
                    Box(Modifier.padding(horizontal=20.dp)) {
                        CruiseHeader(if(trigger)"守备触发饰品" else "E.G.O 饰品锁定",onDismiss) {
                            TextButton({onSave(chosen)},Modifier.guideTarget("保存")){Text("保存")}
                        }
                    }
                    Box(Modifier.padding(horizontal=20.dp)){GiftCatalogToolbar(busy){reload++}}
                    CruiseGiftSelectionGrid(Modifier.weight(1f).testTag("gift-lock-grid")) {
                        item("summary", span = { GridItemSpan(maxLineSpan) }) {
                            CruisePanel {
                                Text(if(trigger)"选择一件饰品，持有期间才守备。再次点选可取消。" else "下次启动该队伍的巡航时生效。已锁定的饰品不会被用作合成材料或出售，仍可强化。",
                                    style = MaterialTheme.typography.bodyMedium)
                                FilterChip(onlyLocked, { onlyLocked = !onlyLocked },modifier=Modifier.guideTarget("只看已选"),
                                    label = { Text(if(trigger)"只看已选" else "只看已锁定 · ${chosen.size}") })
                            }
                        }
                        item("search", contentType = "search", span = { GridItemSpan(maxLineSpan) }) {
                            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().guideTarget("搜索名称或编号").testTag("gift-lock-search"),
                                singleLine = true, label = { Text("搜索名称或编号") }, shape = RoundedCornerShape(16.dp))
                        }
                        item("tier", span = { GridItemSpan(maxLineSpan) }) {
                            CruiseGiftTierFilter(tier, { tier = it }, includeSpecial = true)
                        }
                        if (chosen.size >= LOCK_LIMIT) item("limit", span = { GridItemSpan(maxLineSpan) }) {
                            Text("已达 $LOCK_LIMIT 件上限，解锁后可添加其他饰品。", color = C.Muted)
                        }
                        if (busy) item("loading", span = { GridItemSpan(maxLineSpan) }) {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        if (failed) item("failed", span = { GridItemSpan(maxLineSpan) }) {
                            Text("暂时无法加载饰品目录，已保存的选择仍有效。", color = C.Error)
                        }
                        if (!busy && visible.isEmpty()) item("empty", span = { GridItemSpan(maxLineSpan) }) {
                            Text("没有符合条件的饰品", color = C.Muted)
                        }
                        items(visible, key = { it.id }) { gift ->
                            val selected = gift.id in chosen
                            CruiseSelectableGiftCard(gift, selected, trigger || selected || chosen.size < LOCK_LIMIT, if(trigger)"已选" else "已锁定",
                                onClick = { toggle(gift.id) }, modifier = Modifier.testTag("gift-lock-card-${gift.id}"))
                        }
                    }
                }
            }
        }
    }
}
