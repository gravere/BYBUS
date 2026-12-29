@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.example.limbuszhcn.automation

import com.example.limbuszhcn.guideTarget

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import com.example.limbuszhcn.BybusDialog

@Composable internal fun CruiseTeamHeading(profile:AutomationProfile,modifier:Modifier=Modifier) {
    Column(modifier,verticalArrangement=Arrangement.spacedBy(7.dp)) {
        Text(profile.displayName,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold,maxLines=2,overflow=TextOverflow.Ellipsis)
        if(profile.remark.isNotEmpty()&&profile.remark!=profile.name)
            Text("游戏内 · ${profile.name}",Modifier.basicMarquee(iterations=Int.MAX_VALUE),style=MaterialTheme.typography.bodySmall,color=C.Muted,maxLines=1,softWrap=false)
        if(profile.kind!=AalcImportKind.ThemeWeights)Surface(color=C.AccentSoft,shape=RoundedCornerShape(8.dp)) {
            Text(CruiseTeamBinding.status(profile),Modifier.padding(horizontal=9.dp,vertical=4.dp),
                style=MaterialTheme.typography.labelMedium,color=C.Accent)
        }
    }
}

@Composable internal fun CruiseRemarkField(value:String,label:String="BYBUS 备注",onChange:(String)->Unit) {
    OutlinedTextField(value,{if(it.codePointCount(0,it.length)<=CruiseTeamLabels.MAX_LENGTH)onChange(it)},
        modifier=Modifier.fillMaxWidth(),singleLine=true,shape=RoundedCornerShape(14.dp),
        label={Text(label)},placeholder={Text("例如，十五层挑战")},
        textStyle=MaterialTheme.typography.bodyLarge,
        trailingIcon=if(value.isNotEmpty()){{TextButton({onChange("")}){Text("清除",style=MaterialTheme.typography.labelMedium)}}}else null,
        colors=OutlinedTextFieldDefaults.colors(focusedBorderColor=C.Accent,unfocusedBorderColor=C.Line))
}

@Composable internal fun CruiseRemarkDialog(profile:AutomationProfile,busy:Boolean,onDismiss:()->Unit,onSave:(String)->Unit) {
    var value by rememberSaveable(profile.id){mutableStateOf(profile.remark)}
    BybusDialog(guide="team-edit", onDismissRequest={if(!busy)onDismiss()},title={Text("队伍备注")},
        text={CruiseRemarkField(value){value=it}},
        confirmButton={TextButton({onSave(value)},enabled=!busy){Text("保存")}},
        dismissButton={TextButton(onDismiss,enabled=!busy){Text("取消")}})
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun CruiseNameChoices(catalog:FormationNameCatalog?,selected:List<FormationNamePart>,onChange:(List<FormationNamePart>)->Unit) {
    var group by remember {mutableIntStateOf(0)}
    SectionTitle(CruiseIcon.Crew,"游戏队伍名称")
    if(catalog==null) {
        Text("同步游戏编队后，可选择游戏中的名称词条。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
        return
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(if(selected.isEmpty())"默认编队名称" else runCatching{catalog.display(selected)}.getOrDefault("请重新选择词条"),
            Modifier.weight(1f),style=MaterialTheme.typography.titleSmall,color=C.Accent)
        TextButton({onChange(emptyList())},enabled=selected.isNotEmpty()){Text("重选")}
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        catalog.groups.forEachIndexed {i,g->FilterChip(i==group,{group=i},label={Text(g.title)})}
    }
    FlowRow(horizontalArrangement=Arrangement.spacedBy(7.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
        catalog.groups.getOrElse(group){catalog.groups.first()}.choices.forEach {choice->
            val at=selected.indexOf(choice.part)
            FilterChip(at>=0,{onChange(if(at>=0)selected-choice.part else selected+choice.part)},
                enabled=at>=0||selected.size<catalog.maximum,label={Text(if(at>=0)"${at+1} ${choice.text}" else choice.text)})
        }
    }
    Text("${selected.size} / ${catalog.maximum} 个词条",style=MaterialTheme.typography.labelMedium,color=C.Muted)
}

@Composable internal fun CruiseStartSteps(teamReady:Boolean,enabled:Boolean,onTeam:()->Unit,onTasks:()->Unit,onStart:()->Unit) {
    CruisePanel {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text("三步开始",style=MaterialTheme.typography.titleMedium,modifier=Modifier.weight(1f))
            TextButton(onTasks,enabled=enabled){Text("快捷任务",Modifier.guideTarget("快捷任务"))}
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val steps=listOf("选择队伍" to onTeam,"配置任务" to onTasks,"开始巡航" to onStart)
            if(maxWidth<400.dp*maxOf(1f,LocalDensity.current.fontScale))Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                steps.forEachIndexed {i,(title,action)->
                    CruiseStartStep(i,title,teamReady,enabled,action,false,Modifier.fillMaxWidth())
                }
            } else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                steps.forEachIndexed {i,(title,action)->
                    CruiseStartStep(i,title,teamReady,enabled,action,true,Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable private fun CruiseStartStep(index:Int,title:String,teamReady:Boolean,enabled:Boolean,action:()->Unit,stacked:Boolean,modifier:Modifier) {
    val allowed=enabled&&(index<2||teamReady)
    val number:@Composable ()->Unit={
        if(index==0&&teamReady)CruiseGlyph(CruiseIcon.Check,C.Accent,Modifier.size(20.dp))
        else Text("${index+1}",style=MaterialTheme.typography.labelLarge,color=if(allowed)C.Accent else C.Muted)
    }
    val label:@Composable (Modifier)->Unit={m->Text(title,m,style=MaterialTheme.typography.labelLarge,
        color=if(allowed)C.Ink else C.Muted,textAlign=TextAlign.Center,maxLines=1,softWrap=false)}
    FilledTonalButton(onClick=action,enabled=allowed,modifier=modifier,
        shape=RoundedCornerShape(16.dp),contentPadding=PaddingValues(horizontal=16.dp,vertical=12.dp),
        colors=ButtonDefaults.filledTonalButtonColors(containerColor=C.AccentSoft,contentColor=C.Ink)) {
        if(stacked)Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(7.dp)){number();label(Modifier.fillMaxWidth())}
        else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(16.dp),verticalAlignment=Alignment.CenterVertically){
            Box(Modifier.width(24.dp),contentAlignment=Alignment.Center){number()};label(Modifier.weight(1f));Spacer(Modifier.width(24.dp))
        }
    }
}
