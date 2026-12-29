package com.example.limbuszhcn.automation

import com.example.limbuszhcn.guideTarget

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.BybusDialog
import com.example.limbuszhcn.ui.theme.LauncherColors as C

/** Dialogs use the same trailing cancellation action as BybusDialog.
 * Measure the actual labels instead of assuming a phone width or system font scale. */
@Composable internal fun CruiseActionPair(
    secondary: String, primary: String, cancel: () -> Unit, confirm: () -> Unit,
    enabled: Boolean = true, secondaryEnabled: Boolean = true, inlineActions: Boolean = false
) {
    val style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
    val measure = rememberTextMeasurer()
    val corners = RoundedCornerShape(14.dp)
    val inset = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
    @Composable fun secondaryButton(modifier: Modifier) {
        FilledTonalButton(cancel, modifier.guideTarget(secondary).heightIn(min = 48.dp), enabled = secondaryEnabled,
            shape = corners, contentPadding = inset,
            colors = ButtonDefaults.filledTonalButtonColors(containerColor = C.Line.copy(alpha = .38f), contentColor = C.Ink)) {
            Text(secondary, style = style)
        }
    }
    @Composable fun primaryButton(modifier: Modifier) {
        Button(confirm, modifier.guideTarget(primary).heightIn(min = 48.dp), enabled = enabled, shape = corners,
            contentPadding = inset, colors = ButtonDefaults.buttonColors(containerColor = C.Accent)) {
            Text(primary, style = style)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val label = maxOf(measure.measure(secondary, style, softWrap = false).size.width,
            measure.measure(primary, style, softWrap = false).size.width)
        if (constraints.maxWidth < label * 2 + with(androidx.compose.ui.platform.LocalDensity.current) { 46.dp.roundToPx() }) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.End) {
                if (inlineActions) secondaryButton(Modifier.fillMaxWidth())
                primaryButton(Modifier.fillMaxWidth())
                if (!inlineActions) secondaryButton(Modifier.widthIn(min = 112.dp))
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (inlineActions) secondaryButton(Modifier.weight(1f))
                primaryButton(Modifier.weight(1f))
                if (!inlineActions) secondaryButton(Modifier.weight(1f))
            }
        }
    }
}

@Composable internal fun LoadTeamTaskDialog(
    teamName: String?, summary: String, imported: Boolean, replaceSaved: Boolean,
    enabled: Boolean, dismiss: () -> Unit, load: () -> Unit
) {
    BybusDialog(guide="team-task", onDismissRequest = dismiss, title = {
        Text(if (imported) "队伍附带任务" else "载入队伍任务", fontWeight = FontWeight.SemiBold)
    }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(color = C.AccentSoft, shape = RoundedCornerShape(16.dp)) {
                Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    CruiseGlyph(CruiseIcon.Plans, C.Accent, Modifier.size(24.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(teamName ?: "队伍已不可用", color = C.Ink, style = MaterialTheme.typography.titleSmall)
                        Text(summary, color = C.Accent,
                            style = MaterialTheme.typography.bodyMedium.copy(lineBreak = LineBreak.Heading))
                    }
                }
            }
            Text(if (replaceSaved) "覆盖队伍方案和当前任务，需手动开始巡航。"
                else "替换当前任务，需手动开始巡航。", color = C.Muted,
                style = MaterialTheme.typography.bodyMedium.copy(lineBreak = LineBreak.Heading))
        }
    }, confirmButton = {
        CruiseActionPair(if (imported && !replaceSaved) "仅保存" else "取消",
            if (replaceSaved) "覆盖并载入" else "载入任务", dismiss, load, enabled && teamName != null)
    })
}

@Composable internal fun CruiseTeamActions(team:AutomationProfile,editable:Boolean,edit:()->Unit,manage:()->Unit,
    save:()->Unit,load:()->Unit) {
    val task=remember(team){runCatching{CruiseTeams.attachedTask(team,"winrate")?.plan?.summary()}.getOrNull()}
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        @Composable fun RowScope.action(title:String,icon:CruiseIcon,enabled:Boolean,click:()->Unit) {
            Surface(onClick=click,enabled=enabled,modifier=Modifier.weight(1f).guideTarget(title).heightIn(min=48.dp),
                shape=RoundedCornerShape(14.dp),color=C.AccentSoft) {
                Row(Modifier.padding(8.dp),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically) {
                    CruiseGlyph(icon,C.Accent,Modifier.size(18.dp))
                    Spacer(Modifier.width(7.dp))
                    Text(title,style=MaterialTheme.typography.bodyMedium,fontWeight=FontWeight.Medium)
                }
            }
        }
        action("编辑队伍",CruiseIcon.Edit,editable,edit)
        action("管理队伍",CruiseIcon.Crew,true,manage)
    }
    Surface(shape=RoundedCornerShape(16.dp),color=C.Line.copy(alpha=.18f)) {
        Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                CruiseGlyph(CruiseIcon.Plans,C.Accent,Modifier.size(20.dp))
                Text("队伍任务",Modifier.guideTarget("本队任务概览"),style=MaterialTheme.typography.titleSmall)
            }
            Text(task?:"此队伍还未保存任务",style=MaterialTheme.typography.bodyMedium,color=if(task==null)C.Muted else C.Ink,
                maxLines=2,overflow=TextOverflow.Ellipsis)
            CruiseActionPair("保存到队伍", "载入任务", save, load, editable && task != null, editable, inlineActions = true)
        }
    }
}

@Composable internal fun ImportTeamStrategyDialog(template:AalcTeamTemplate,teams:List<AutomationProfile>,
    busy:Boolean, active:Boolean, dismiss:()->Unit, sync:()->Unit, withCode:(AalcImportResult)->Unit,
    apply:(AutomationProfile)->Unit) {
    val choices=remember(template,teams){
        teams.filter(CruiseTeamBinding::real).sortedByDescending(template::matches)
    }
    var id by remember(template){mutableStateOf(choices.singleOrNull(template::matches)?.id)}
    val target=choices.firstOrNull{it.id==id}
    var paste by remember(template){mutableStateOf(choices.isEmpty())}
    var code by remember(template){mutableStateOf("")}
    var error by remember(template){mutableStateOf<String?>(null)}
    val canEdit=!busy&&!active
    BybusDialog(guide="team-task", onDismissRequest={if(!busy)dismiss()}, title={Text("导入队伍策略")},text={
        Column(Modifier.heightIn(max=420.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(template.title,style=MaterialTheme.typography.titleMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
            Text("文件未启用编队码。选择队伍后更新策略和出战顺序，保留人格、E.G.O 和已存任务。",style=MaterialTheme.typography.bodyMedium)
            if(template.order.isNotEmpty())Text(template.order.joinToString(" → "){CruiseSinners.names[it]},color=C.Accent)
            if(template.themeCount>0)Text("主题权重 · ${template.themeCount} 条",style=MaterialTheme.typography.bodyMedium)
            template.giftWarning?.let{Text(it,style=MaterialTheme.typography.bodyMedium,color=C.Muted)}
            if(active)Text("请在巡航结束后应用策略",color=C.Error)
            if(paste) {
                OutlinedTextField(code,{code=it;error=null},singleLine=true,label={Text("游戏编队码")},isError=error!=null)
                error?.let{Text(it,color=C.Error)}
                if(choices.isEmpty())TextButton(sync,enabled=canEdit){Text("从游戏同步队伍")}
            } else {
                LazyColumn(Modifier.heightIn(max=220.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                    items(choices,key={it.id}) {team->
                        val selected=team.id==id
                        Surface(onClick={id=team.id},color=if(selected)C.AccentSoft else C.Panel,shape=RoundedCornerShape(14.dp)) {
                            Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=Alignment.CenterVertically,
                                horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                if(template.matches(team))Text("第 ${template.number} 队",color=C.Accent)
                                Text(team.displayName,Modifier.weight(1f),maxLines=2,overflow=TextOverflow.Ellipsis)
                                if(selected)CruiseGlyph(CruiseIcon.Check,C.Accent,Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
            if(choices.isNotEmpty())TextButton({paste=!paste},enabled=canEdit){Text(if(paste)"选择已有队伍" else "改用游戏编队码")}
        }
    },confirmButton={
        CruiseActionPair("取消",if(paste)"预览队伍" else "应用策略",dismiss,{
            if(paste)runCatching{template.withCode(code)}.onSuccess(withCode).onFailure{error=it.message}
            else target?.let(apply)
        },enabled=canEdit && (if(paste)code.isNotBlank() else target!=null),secondaryEnabled=!busy)
    })
}

@Composable internal fun SaveTeamTaskDialog(teams:List<AutomationProfile>,draft:CruisePresetSelection.Draft,
    dismiss:()->Unit,save:(String)->Unit) {
    val choices=remember(teams,draft.profile){teams.filter(CruiseTeamBinding::real).sortedByDescending{it.id==draft.profile}}
    var id by remember{mutableStateOf(draft.profile)}
    val target=choices.firstOrNull{it.id==id}
    BybusDialog(guide="team-task", onDismissRequest=dismiss,title={Text("保存任务到队伍",Modifier.guideTarget("保存任务到队伍"))},text={
        Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text(remember(draft){draft.plan.summary()},maxLines=3,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodyMedium)
            LazyColumn(Modifier.heightIn(max=280.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                items(choices,key={it.id}) { team->
                    val selected=id==team.id
                    Surface(onClick={id=team.id},color=if(selected)C.AccentSoft else C.Panel,shape=RoundedCornerShape(14.dp)) {
                        Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            Text(team.displayName,Modifier.weight(1f),maxLines=2,overflow=TextOverflow.Ellipsis)
                            if(CruiseTeams.hasTask(team))Text("已保存",color=C.Muted,style=MaterialTheme.typography.labelMedium)
                            if(selected)CruiseGlyph(CruiseIcon.Check,C.Accent,Modifier.size(18.dp))
                        }
                    }
                }
            }
            if(id!=draft.profile)Text("保留目标队伍的策略和 E.G.O 规则。",style=MaterialTheme.typography.bodyMedium)
        }
    }, confirmButton = {
        CruiseActionPair("取消", if (target != null && CruiseTeams.hasTask(target)) "确认覆盖" else "保存任务",
            dismiss, { target?.let { save(it.id) } }, enabled = target != null)
    })
}
