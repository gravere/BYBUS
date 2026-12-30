package com.example.limbuszhcn.automation

import com.example.limbuszhcn.guideTarget

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import com.example.limbuszhcn.ui.theme.rowPress

// The owner lives above the pager and lazy items. Rotation can move the trigger off-screen.
internal enum class MirrorPage { Packs, Shop, Events }

@Composable internal fun MirrorEditorPage(page:MirrorPage?,plan:CruisePlanSettings,teamSkips:Set<Int>,
    dismiss:()->Unit,onTeamSkips:((Set<Int>)->Unit)?=null,change:(CruisePlanSettings)->Unit) {
    when(page) {
        null->Unit
        MirrorPage.Events->CruisePackEventPicker(plan.strategy.eventChoices,dismiss) {
            change(plan.copy(strategy=plan.strategy.copy(eventChoices=it)))
        }
        MirrorPage.Packs->CruiseThemePicker(plan.strategy,dismiss){change(plan.copy(strategy=it))}
        MirrorPage.Shop->FloorShopEditor(plan.strategy,CruiseFloorThemes.maximum(plan.hard),teamSkips,
            onTeamSkips!=null,dismiss){picks,skips,locked->
            if(skips!=teamSkips)onTeamSkips?.invoke(skips)
            change(plan.copy(strategy=plan.strategy.copy(picks=picks,protectedGifts=locked)))
            dismiss()
        }
    }
}

@Composable private fun ShopSummary(range:String,preview:FloorShopPreview) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Surface(shape=RoundedCornerShape(12.dp),color=C.AccentSoft,contentColor=C.OnAccentSoft) {
            Text(range,Modifier.padding(horizontal=10.dp,vertical=7.dp),style=MaterialTheme.typography.labelLarge)
        }
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            Text(preview.source,style=MaterialTheme.typography.labelMedium,color=C.Accent)
            Text(preview.summary,Modifier.guideTarget("本层预览"),style=MaterialTheme.typography.bodyMedium,color=C.Ink)
        }
    }
}

@Composable internal fun FloorShopOverview(value:MirrorStrategy,editable:Boolean,maxFloor:Int,
    teamSkips:Set<Int>,open:()->Unit) {
    val groups=remember(value,maxFloor,teamSkips){
        val rows=(1..maxFloor).map{value.picks.preview(value,it,it in teamSkips)}
        buildList {
            var start=0
            for(end in 1..rows.size)if(end==rows.size||rows[end]!=rows[start]){
                val label=if(end==start+1)"第 $end 层" else "${start+1}–$end 层"
                add(label to rows[start])
                start=end
            }
        }
    }
    Surface(onClick=open,enabled=editable,modifier=Modifier.fillMaxWidth(),
        color=C.Panel,shape=RoundedCornerShape(20.dp),border=BorderStroke(1.dp,C.Line)) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                CruiseIconTile(CruiseIcon.Shop)
                Text("分层商店",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,color=C.Ink)
                if(editable) {
                    CruiseGlyph(CruiseIcon.Edit,C.Accent,Modifier.size(18.dp))
                    Text("编辑",Modifier.guideTarget("编辑"),style=MaterialTheme.typography.labelLarge,color=C.Accent)
                }
            }
            groups.forEach{(range,preview)->
                HorizontalDivider(color=C.Line.copy(alpha=.5f))
                ShopSummary(range,preview)
            }
        }
    }
}

@Composable private fun FloorKeys(maxFloor:Int,selected:(Int)->Boolean,disabled:Int=0,choose:(Int)->Unit){
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        (1..maxFloor).chunked(5).forEach{row->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                row.forEach{i->
                    val on=selected(i)
                    Surface(selected=on,onClick={choose(i)},enabled=i!=disabled,shape=RoundedCornerShape(14.dp),
                        color=if(on)C.Accent else C.Background,contentColor=if(on)C.Background else C.Ink,
                        modifier=Modifier.weight(1f).heightIn(min=48.dp).semantics{contentDescription="第 $i 层"}) {
                        Box(contentAlignment=Alignment.Center){Text("$i",style=MaterialTheme.typography.titleSmall)}
                    }
                }
            }
        }
    }
}

@Composable private fun FloorShopEditor(value:MirrorStrategy,maxFloor:Int,teamSkips:Set<Int>,editTeam:Boolean,
    dismiss:()->Unit,apply:(MirrorPicks,Set<Int>,Set<Int>)->Unit) {
    var floor by rememberSaveable(maxFloor){mutableIntStateOf(1)}
    var draft by rememberSaveable(maxFloor){mutableStateOf(IntArray(15){value.picks.shops[it+1]?:-1})}
    var skipped by rememberSaveable(maxFloor){mutableStateOf(teamSkips.toIntArray())}
    var locks by rememberSaveable { mutableStateOf(value.protectedGifts.toIntArray()) }
    var targets by rememberSaveable(maxFloor){mutableStateOf(intArrayOf())}
    val picks=remember(draft,value.picks){value.picks.copy(shops=draft.indices.filter{draft[it]>=0}.associate{it+1 to draft[it]})}
    val skip=floor in skipped
    val preview=picks.preview(value,floor,skip)
    fun store(updated:MirrorPicks){draft=IntArray(15){updated.shops[it+1]?:-1}}
    val scroll=rememberScrollState()
    CruiseFullScreenDialog(dismiss){
        Surface(Modifier.fillMaxSize(),color=C.Background,contentColor=C.Ink){
            Box(Modifier.fillMaxSize().safeDrawingPadding(),contentAlignment=Alignment.TopCenter) {
                Column(Modifier.widthIn(max=720.dp).fillMaxSize().padding(horizontal=16.dp)) {
                    CruiseHeader("分层商店",dismiss) {
                        FilledTonalButton({apply(picks,skipped.toSet(),locks.toSet())}){Text("完成",maxLines=1)}
                    }
                    Surface(color=C.Panel,shape=RoundedCornerShape(18.dp),border=BorderStroke(1.dp,C.Line)){
                        Box(Modifier.padding(horizontal=16.dp,vertical=10.dp)){ShopSummary("第 $floor 层",preview)}
                    }
                    Column(Modifier.weight(1f).verticalScroll(scroll).padding(vertical=12.dp),
                        verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        CruisePanel {
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Text("选择楼层",Modifier.weight(1f).guideTarget("选择楼层"),style=MaterialTheme.typography.titleSmall)
                                TextButton({store(picks.copy(shops=picks.shops.filterKeys{it>maxFloor}));targets=intArrayOf()},
                                    enabled=picks.shops.keys.any{it<=maxFloor}){Text("全部跟随")}
                            }
                            FloorKeys(maxFloor,{it==floor}) {floor=it;targets=intArrayOf()}
                        }
                        CruiseGiftLockOption(locks.toSet(),true,allFloors=true){locks=it.toIntArray()}
                        CruisePanel {
                            if(editTeam){
                                ToggleOption("这支队伍始终跳过本层",skip,true){on->
                                    skipped=(if(on)skipped.toSet()+floor else skipped.toSet()-floor).toIntArray()
                                }
                            }
                            if(skip) {
                                Text(if(editTeam)"关闭上方开关后，可调整本层操作。" else "这支队伍设置为跳过本层。请在队伍配置的分层商店里修改。",
                                    style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                            } else {
                                val mask=picks.shops[floor]
                                Row(Modifier.fillMaxWidth().guideTarget("商店模式"),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                    listOf("跟随","自定义","跳过").forEachIndexed{i,label->
                                        val active=when(i){0->mask==null;1->mask!=null&&mask!=0;else->mask==0}
                                        Surface(selected=active,onClick={
                                            if(!active)store(when(i){
                                                0->picks.follow(floor)
                                                1->picks.set(floor,MirrorPicks.ALL)
                                                else->picks.set(floor,0)
                                            })
                                        },color=if(active)C.AccentSoft else C.Background,shape=RoundedCornerShape(14.dp),
                                            modifier=Modifier.weight(1f).heightIn(min=48.dp)) {
                                            Box(contentAlignment=Alignment.Center) {
                                                Text(label,style=MaterialTheme.typography.labelLarge,color=if(active)C.OnAccentSoft else C.Ink)
                                            }
                                        }
                                    }
                                }
                                Text(when(mask){
                                    null->"沿用商店总设置。勾选或取消任一操作即可自定义。"
                                    0->"本层不在商店操作。勾选任一操作即可恢复。"
                                    else->"只执行勾选且总设置已开启的操作。预算和次数仍按总设置。"
                                },style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                                Column {
                                    ShopAction.entries.forEach{action->
                                        val on=action in preview.allowed
                                        Row(Modifier.fillMaxWidth().rowPress(true,panelRow=true,role=Role.Checkbox,checked=on){
                                            val next=if(on)preview.allowed-action else preview.allowed+action
                                            store(picks.set(floor,ShopAction.encode(next)))
                                        }.heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically,
                                            horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                            Checkbox(on,null)
                                            Text(action.title,Modifier.weight(1f),style=MaterialTheme.typography.bodyLarge)
                                            if(!action.enabled(value))Text("总设置未开启",style=MaterialTheme.typography.labelMedium,color=C.Muted)
                                        }
                                    }
                                }
                                Text("在队伍配置里设置购买、刷新次数和其他商店操作。",color=C.Muted,style=MaterialTheme.typography.bodySmall)
                            }
                        }
                        if(!skip)CruisePanel {
                            Text("把本层规则复制到",style=MaterialTheme.typography.titleSmall)
                            FloorKeys(maxFloor,{it in targets},floor){i->
                                targets=if(i in targets)targets.filterNot{it==i}.toIntArray() else targets+i
                            }
                            if(targets.any{it in skipped})Text("队伍指定跳过的楼层仍会跳过。",color=C.Muted,style=MaterialTheme.typography.bodyMedium)
                            FilledTonalButton({store(picks.copyShop(floor,targets.toSet()));targets=intArrayOf()},
                                Modifier.fillMaxWidth(),enabled=targets.isNotEmpty()){
                                Text(if(targets.isEmpty())"选择要覆盖的楼层" else "复制到 ${targets.sorted().joinToString("、")} 层")
                            }
                        }
                    }
                }
            }
        }
    }
}
