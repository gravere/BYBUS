package com.example.limbuszhcn.automation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.*
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import org.json.JSONObject

/** Each row represents a game slot, including all local strategies bound to it. */
@Composable internal fun DeckOrderDialog(all:List<AutomationProfile>,source:String?,enabled:Boolean,
    close:()->Unit,local:(List<String>)->Unit,send:(JSONObject)->Unit) {
    val base=remember(all){CruiseDeckOrder.choices(all)}
    val counts=remember(all){all.groupingBy(CruiseDeckOrder::slot).eachCount()}
    val ids=remember(base){base.map{it.id}}
    val byId=remember(base){base.associateBy{it.id}}
    val initial=base.firstOrNull{it.id==source}?:all.singleOrNull{it.id==source}?.let{p->
        base.firstOrNull {CruiseDeckOrder.slot(p)!=null && CruiseDeckOrder.slot(it)==CruiseDeckOrder.slot(p)}
    }
    var draft by rememberSaveable(ids){mutableStateOf(ArrayList(ids))}
    var picked by rememberSaveable(ids){mutableStateOf(initial?.id)}
    var issue by remember{mutableStateOf("")}
    val arranged=remember(draft,byId){draft.mapNotNull(byId::get)}
    val dirty=draft!=ids
    val bound=arranged.filter { CruiseDeckOrder.slot(it)!=null }
    val unknown=bound.any{CruiseDeckOrder.rank(it)==null}
    val needsPush=bound.size>=2 && (unknown || bound!=bound.sortedBy{CruiseDeckOrder.rank(it)})
    val start=arranged.indexOfFirst{it.id==picked}.coerceAtLeast(0)
    val list=rememberLazyListState(start)
    val haptic=androidx.compose.ui.platform.LocalHapticFeedback.current
    fun exchange(a:Int,b:Int) {
        if(!enabled || a !in draft.indices || b !in draft.indices || a==b)return
        draft=ArrayList(draft).also{java.util.Collections.swap(it,a,b)}
        picked=null
        issue=""
        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
    }
    BybusDialog(onDismissRequest=close,title={Text("调整队伍顺序")},text={
        Column(verticalArrangement=Arrangement.spacedBy(7.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Text(if(picked!=null)"再点一队互换" else "点两队互换，或用箭头微调",
                    Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium,color=C.Accent)
                if(dirty)TextButton({draft=ArrayList(ids);picked=null;issue=""},enabled=enabled,
                    contentPadding=PaddingValues(horizontal=6.dp)){Text("重置")}
            }
            val inside=LocalGamePanel.current!=null
            LazyColumn(Modifier.fillMaxWidth().heightIn(max=if(inside)206.dp else 328.dp)
                .guideTarget("编队位置"),state=list,verticalArrangement=Arrangement.spacedBy(4.dp)) {
                itemsIndexed(arranged,key={_,p->p.id}) {index,p->
                    val mark=p.id==picked
                    val slot=CruiseDeckOrder.slot(p)
                    val copies=if(slot==null)1 else counts[slot]?:1
                    val pos=CruiseDeckOrder.rank(p)
                    Surface(modifier=Modifier.animateItem(),onClick={
                        issue=""
                        val before=picked?.let{draft.indexOf(it)}?:-1
                        when{before<0->picked=p.id;before==index->picked=null;else->exchange(before,index)}
                    },enabled=enabled,shape=RoundedCornerShape(15.dp),
                        color=if(mark)C.AccentSoft else C.Muted.copy(alpha=.06f)){
                        Row(Modifier.fillMaxWidth().heightIn(min=55.dp).padding(start=9.dp,end=3.dp,top=4.dp,bottom=4.dp),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                            Box(Modifier.size(28.dp).background(if(mark)C.Accent else C.Panel,CircleShape),
                                contentAlignment=Alignment.Center){
                                Text((index+1).toString(),color=if(mark)C.OnPrimary else C.Muted,
                                    style=MaterialTheme.typography.labelLarge,fontWeight=FontWeight.Bold)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(p.displayName,style=MaterialTheme.typography.bodyLarge,maxLines=1,overflow=TextOverflow.Ellipsis)
                                val detail=listOfNotNull(when{
                                    slot==null->"仅本机"
                                    pos!=null->"游戏第 ${pos+1} 位"
                                    else->"游戏编队 ${slot+1}"
                                }, "$copies 份方案".takeIf{copies>1}).joinToString(" · ")
                                Text(detail,color=C.Muted,style=MaterialTheme.typography.bodyMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
                            }
                            for(delta in listOf(-1,1)){
                                val can=enabled && index+delta in draft.indices
                                IconButton({exchange(index,index+delta)},Modifier.size(40.dp).semantics{
                                    contentDescription=(if(delta<0)"上移" else "下移")+p.displayName
                                },enabled=can){
                                    LauncherGlyph(Glyph.Chevron,if(can)C.Accent else C.Muted.copy(alpha=.35f),
                                        Modifier.size(17.dp).rotate(if(delta<0)-90f else 90f))
                                }
                            }
                        }
                    }
                }
            }
            Text(when {
                issue.isNotBlank()->issue
                bound.size<2->"未绑定游戏的队伍只在本机移动。"
                dirty->"可以连续调整。保存本机不会打开游戏。"
                needsPush->"可一次写入所有已绑定队伍的顺序。"
                else->"同一编队的任务方案会一起移动。"
            },style=MaterialTheme.typography.bodyMedium,color=if(issue.isNotEmpty())C.Error else C.Muted)
        }
    },confirmButton={
        Button({
            runCatching{CruiseDeckOrder.publish(arranged)}
                .onSuccess(send).onFailure{issue=it.message?:"请先从游戏重新读取队伍"}
        },Modifier.fillMaxWidth().heightIn(min=46.dp),contentPadding=PaddingValues(horizontal=4.dp),
            enabled=enabled&&needsPush){
            Text("同步到游戏",maxLines=1)
        }
    },dismissButton={
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(2.dp)) {
            TextButton({local(draft.toList())},Modifier.weight(1.22f),contentPadding=PaddingValues(0.dp),
                enabled=enabled&&dirty){Text("存本机",maxLines=1)}
            TextButton(close,Modifier.weight(1f),contentPadding=PaddingValues(0.dp),enabled=enabled){Text("取消",maxLines=1)}
        }
    })
}
