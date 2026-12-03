package com.example.limbuszhcn.automation

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C

@Composable internal fun CruiseStarlightSummary(strategy:MirrorStrategy) {
    val inventory=LocalCruiseInventory.current
    val balance=CruiseStarlight.balance(inventory)
    val count=if(strategy.skipGiftObservation)0 else strategy.observedGifts.size
    val cost=CruiseStarlight.cost(inventory,count)
    val remaining=if(balance!=null&&cost!=null)balance-cost else null
    val fresh=inventory?.optLong("savedAt")?.let{System.currentTimeMillis()-it in 0..10000}==true
    CruisePanel {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            listOf((if(fresh)"持有星芒" else "上次读取星芒") to balance,"观测消耗" to cost,"观测后剩余" to remaining).forEach{(label,value)->
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text(label,style=MaterialTheme.typography.labelMedium,color=C.Muted)
                    Text(value?.toString()?:"—",style=MaterialTheme.typography.titleMedium,color=if(value!=null&&value<0)C.Error else C.Accent)
                }
            }
        }
        if(remaining!=null&&remaining<0)Text("星芒不足，请调整观测饰品",style=MaterialTheme.typography.bodyMedium,color=C.Error)
    }
}
