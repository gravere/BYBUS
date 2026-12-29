package com.example.limbuszhcn.automation

import com.example.limbuszhcn.guideTarget

import com.example.limbuszhcn.ui.theme.rowPress
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C

@Composable internal fun CruiseAdversityPicker(value:CruisePlanSettings,onDismiss:()->Unit,onChange:(CruisePlanSettings)->Unit) {
    var floor by rememberSaveable{mutableIntStateOf(11)}
    val selected=value.floorConstraints?.get(floor).orEmpty()
    val choices=CruiseAdversity.choices(floor)
    fun set(ids:List<String>)=onChange(value.withFloorConstraints(value.floorConstraints.orEmpty().toMutableMap().apply{put(floor,ids)}))
    CruiseFullScreenDialog(onDismiss) {
        Surface(Modifier.fillMaxSize(),color=C.Background,contentColor=C.Ink) {
            Box(Modifier.fillMaxSize().safeDrawingPadding(),contentAlignment=Alignment.TopCenter) {
                Column(Modifier.widthIn(max=1040.dp).fillMaxSize()) {
                    Box(Modifier.padding(horizontal=20.dp)){CruiseHeader("逐层制约",onDismiss){TextButton(onDismiss,Modifier.guideTarget("完成")){Text("完成")}}}
                    Column(Modifier.padding(horizontal=20.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        LazyRow(Modifier.guideTarget("制约楼层"),horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                            items((11..value.endFloor).toList()){n->FilterChip(floor==n,{floor=n},label={Text("第 $n 层",maxLines=1)})}
                        }
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                            Text("${selected.size} / 6 项 · 累计 ${value.constraintTarget()} 分",Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                            TextButton({set(choices.map{it.id})},enabled=selected.size<choices.size){Text("全选")}
                            TextButton({set(emptyList())},enabled=selected.isNotEmpty()){Text("清空")}
                        }
                    }
                    LazyVerticalGrid(GridCells.Adaptive(300.dp),Modifier.weight(1f),contentPadding=PaddingValues(20.dp),
                        horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                        items(choices,key={it.id}){choice->
                            val checked=choice.id in selected
                            Surface(shape=RoundedCornerShape(18.dp),color=if(checked)C.AccentSoft else C.Panel,
                                border=BorderStroke(1.dp,if(checked)C.Accent else C.Line)) {
                                Column(Modifier.then(if(choice==choices.firstOrNull())Modifier.guideTarget("制约选项") else Modifier).rowPress{set(if(checked)selected-choice.id else selected+choice.id)}.padding(16.dp),
                                    verticalArrangement=Arrangement.spacedBy(10.dp)) {
                                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                        Text(choice.name,Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
                                        Text("${choice.score} 分",style=MaterialTheme.typography.labelLarge,color=C.Accent)
                                        Checkbox(checked,null)
                                    }
                                    Text(choice.description,style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
