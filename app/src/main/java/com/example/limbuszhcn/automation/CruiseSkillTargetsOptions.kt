package com.example.limbuszhcn.automation

import com.example.limbuszhcn.guideTarget

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun CruiseSkillTargetsOptions(shop:CruiseShopOptions,identities:List<Int>,editable:Boolean,
    onChange:(CruiseShopOptions)->Unit) {
    val selected=shop.skillPersonalities
    FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        FilterChip(selected==null,{onChange(shop.copy(skillPersonalities=null,skillOverrides=emptyMap()))},enabled=editable,label={Text("按参战顺序")})
        FilterChip(selected!=null,{onChange(shop.copy(skillPersonalities=selected?:emptyList()))},modifier=Modifier.guideTarget("指定人格"),enabled=editable,label={Text("指定人格")})
    }
    if(selected==null) {
        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {listOf(1,3,7,12).forEach {count->
            FilterChip(shop.skillSinnerCount==count,{onChange(shop.copy(skillSinnerCount=count))},enabled=editable,
                label={Text(if(count==12)"全部罪人" else "前 $count 人")})}}
        return
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(if(selected.isEmpty())"选择要替换技能的人格" else "替换顺序 · 已选 ${selected.size} 人",Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
        TextButton({onChange(shop.copy(skillPersonalities=emptyList(),skillOverrides=emptyMap()))},enabled=editable&&selected.isNotEmpty()){Text("清空")}
    }
    if(identities.isEmpty())Text("请先同步或导入编队",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
    val choices=(identities+selected).distinct()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns=if(maxWidth>=720.dp)6 else if(maxWidth>=440.dp)4 else 3
        val portraitHeight=(((maxWidth-8.dp*(columns-1))/columns-12.dp)/1.05f).coerceIn(1.dp,100.dp)
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            choices.chunked(columns).forEach {row->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                row.forEach {id->
                    val rank=selected.indexOf(id)+1
                    Surface(onClick={onChange(shop.copy(skillPersonalities=if(rank>0)selected-id else selected+id,skillOverrides=shop.skillOverrides-id))},
                        enabled=editable&&(rank>0||selected.size<12),modifier=Modifier.weight(1f),shape=RoundedCornerShape(14.dp),
                        color=if(rank>0)C.AccentSoft else C.Panel,
                        border=BorderStroke(if(rank>0)2.dp else 1.dp,if(rank>0)C.Accent else C.Line)) {
                        Column(Modifier.padding(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                            TeamPortrait(id,Modifier.fillMaxWidth().height(portraitHeight))
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                Text(CruiseSinners.index(id)?.let{CruiseSinners.names[it]}?:"人格 $id",Modifier.weight(1f),
                                    style=MaterialTheme.typography.labelMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
                                if(rank>0)Text(rank.toString(),style=MaterialTheme.typography.labelLarge,color=C.Accent)
                            }
                            if(id !in identities)Text("不在当前编队",style=MaterialTheme.typography.labelSmall,color=C.Error)
                        }
                    }
                }
                repeat(columns-row.size){Spacer(Modifier.weight(1f))}
            }}
        }
    }
    selected.forEachIndexed { index,id->
        val name=CruiseSinners.index(id)?.let{CruiseSinners.names[it]}?:id.toString()
        val title="${index+1} · $name"
        if(editable)ChoiceChips(title,listOf("跟随默认")+SkillExchange.entries.drop(1).map{it.title},
            shop.skillOverrides[id]?.ordinal?:0) { n->
            onChange(shop.copy(skillOverrides=if(n==0)shop.skillOverrides-id else shop.skillOverrides+(id to SkillExchange.entries[n])))
        } else Text("$title · ${shop.exchangeFor(id).title}")
    }
}
