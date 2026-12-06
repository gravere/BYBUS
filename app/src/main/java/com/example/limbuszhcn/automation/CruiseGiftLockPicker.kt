package com.example.limbuszhcn.automation

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A per-team lock covers all copies of the selected gift ID, regardless of enhancement. */
@Composable
internal fun CruiseGiftLockOption(locked:Set<Int>,editable:Boolean,onChange:(Set<Int>)->Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton({open=true},Modifier.fillMaxWidth(),enabled=editable) {
        Text("E.G.O 饰品锁定",Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
        Text(if(locked.isEmpty())"未锁定" else "${locked.size} 件",style=MaterialTheme.typography.bodyMedium)
    }
    if(open)CruiseGiftLockPicker(locked,{open=false}){onChange(it);open=false}
}

private const val LOCK_LIMIT=200 // MirrorStrategy's existing persisted protectedGifts limit.

@Composable
private fun CruiseGiftLockPicker(locked:Set<Int>,onDismiss:()->Unit,onSave:(Set<Int>)->Unit) {
    val context=LocalContext.current
    var chosen by remember { mutableStateOf(locked) }
    var query by remember { mutableStateOf("") }
    var tier by remember { mutableStateOf<Int?>(null) }
    var onlyLocked by remember { mutableStateOf(false) }
    var catalog by remember { mutableStateOf<List<CruiseGift>>(emptyList()) }
    var busy by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(context) {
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
        else if(chosen.size<LOCK_LIMIT)chosen=chosen+id
    }
    CruiseFullScreenDialog(onDismiss) {
        Surface(Modifier.fillMaxSize(),color=C.Background,contentColor=C.Ink) {
            Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                Column(Modifier.widthIn(max=900.dp).fillMaxSize().align(androidx.compose.ui.Alignment.TopCenter)) {
                    Box(Modifier.padding(horizontal=20.dp)) {
                        CruiseHeader("E.G.O 饰品锁定",onDismiss) {
                            TextButton({onSave(chosen)}){Text("保存")}
                        }
                    }
                    LazyColumn(Modifier.weight(1f),contentPadding=PaddingValues(horizontal=20.dp,vertical=12.dp),
                        verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        item("hint") {
                            Text("下次启动该队伍的巡航时生效。已锁定的饰品不会被用作合成材料或出售，仍可强化。",style=MaterialTheme.typography.bodyMedium)
                        }
                        item("search") {
                            OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),singleLine=true,
                                label={Text("搜索名称或编号")})
                        }
                        item("tier") {CruiseGiftTierFilter(tier,{tier=it},includeSpecial=true)}
                        item("only") {
                            FilterChip(onlyLocked,{onlyLocked=!onlyLocked},label={Text("只看已锁定 · ${chosen.size}")})
                        }
                        if(chosen.size>=LOCK_LIMIT)item("limit"){Text("已达 $LOCK_LIMIT 件上限，解锁后可添加其他饰品。",color=C.Muted)}
                        if(busy)item("loading"){LinearProgressIndicator(Modifier.fillMaxWidth())}
                        if(failed)item("failed"){Text("暂时无法加载饰品目录，已保存的锁定仍有效。",color=C.Error)}
                        if(!busy&&visible.isEmpty())item("empty"){Text("没有符合条件的饰品",color=C.Muted)}
                        items(visible,key={it.id}){gift->
                            val selected=gift.id in chosen
                            val enabled=selected||chosen.size<LOCK_LIMIT
                            FilterChip(selected,{toggle(gift.id)},modifier=Modifier.fillMaxWidth(),enabled=enabled,
                                label={
                                    Column(Modifier.fillMaxWidth().padding(vertical=5.dp)) {
                                        Text(gift.name,style=MaterialTheme.typography.bodyLarge)
                                        Text("#${gift.id} · ${gift.tierLabel} · ${if(selected)"已锁定" else "未锁定"}",
                                            style=MaterialTheme.typography.bodySmall,color=C.Muted)
                                    }
                                })
                        }
                    }
                }
            }
        }
    }
}
