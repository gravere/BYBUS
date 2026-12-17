package com.example.limbuszhcn.automation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.limbuszhcn.BybusDialog
import com.example.limbuszhcn.SourceTabs
import com.example.limbuszhcn.ui.theme.LauncherColors as C

internal fun quickCruisePlan(mode:String)=when(mode) {
    "每日"->CruisePlanSettings(daily=true,exp=1,thread=3,modules=true,missions=true,pass=true,battle=false)
    "普通镜牢","普通镜像迷宫"->CruisePlanSettings(mirror=true,hard=false,modules=true,constraints=0,battle=false,saveRewards=true)
    "困难镜牢","困难镜像迷宫"->CruisePlanSettings(mirror=true,hard=true,modules=true,constraints=0,battle=false,saveRewards=true)
    else->CruisePlanSettings()
}

internal fun quickTemplate(name:String,current:CruisePlanSettings)=quickCruisePlan(name).copy(
    strategy=current.strategy,battleOptions=current.battleOptions,expStage=current.expStage,threadStage=current.threadStage)
internal fun quickDraftPlan(current:CruisePlanSettings,hasSaved:Boolean)=if(hasSaved)current else quickTemplate("每日",current)

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun CruiseQuickSetup(onDismiss:()->Unit,onApply:(CruisePlanSettings)->Unit,
    initial:CruisePlanSettings=CruisePlanSettings(),catalog:org.json.JSONObject?=null,
    imported:Boolean=false,restored:Boolean=false,onReadCatalog:(CruisePlanSettings)->Unit={},
    members:List<FormationMember> = emptyList(),teamHelm:CruiseBattleOptions?=null,teamSkips:Set<Int> = emptySet()) {
    var draft by rememberSaveable(stateSaver=androidx.compose.runtime.saveable.Saver<CruisePlanSettings,String>(
        save={it.json().toString()},restore={CruisePlanSettings.parse(org.json.JSONObject(it))})) {
        mutableStateOf(quickDraftPlan(initial,imported||restored))
    }
    var error by remember {mutableStateOf<String?>(null)}
    var mirrorPage by rememberSaveable {mutableStateOf<MirrorPage?>(null)}
    CruiseFullScreenDialog(onDismiss) {
        Surface(Modifier.fillMaxSize(),color=C.Background,contentColor=C.Ink) {
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding(),contentAlignment=Alignment.TopCenter) {
                val wide=maxWidth>=840.dp&&maxWidth>maxHeight
                Column(Modifier.widthIn(max=1040.dp).fillMaxSize()) {
                    Box(Modifier.padding(horizontal=20.dp)){CruiseHeader(if(imported)"载入配置" else "快捷任务",onDismiss) {
                        FilledTonalButton({runCatching{draft.plan();onApply(draft)}.onFailure{error=it.message}}){Text("保存",maxLines=1,softWrap=false)}
                    }}
                    LazyVerticalStaggeredGrid(columns=StaggeredGridCells.Fixed(if(wide)2 else 1),modifier=Modifier.weight(1f),
                        contentPadding=PaddingValues(20.dp),horizontalArrangement=Arrangement.spacedBy(16.dp),verticalItemSpacing=16.dp) {
                        if(!imported)item("presets"){CruisePanel {
                            Text("套用模板",style=MaterialTheme.typography.titleSmall)
                            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                listOf("每日","普通镜像迷宫","困难镜像迷宫").forEach {preset->OutlinedButton({
                                    draft=quickTemplate(preset,draft);error=null
                                }){Text(preset,maxLines=1,softWrap=false)}}
                            }
                        }}
                        item("summary"){CruisePanel {
                            Text("本次执行",style=MaterialTheme.typography.titleSmall)
                            CruisePlanSummary(draft)
                            if(imported)Text("保存后替换任务、次数及消费上限，不会立即开始。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                            error?.let{Text(it,color=C.Error,style=MaterialTheme.typography.bodyMedium)}
                        }}
                        cruiseTaskOptions(draft,true,wide,catalog,{onReadCatalog(draft)},smartMembers=members,teamHelm=teamHelm,teamSkips=teamSkips,openMirrorPage={mirrorPage=it}){draft=it;error=null}
                    }
                }
            }
        }
    }
    MirrorEditorPage(mirrorPage,draft,teamSkips,{mirrorPage=null}){draft=it;error=null}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun CruisePlanSummary(plan:CruisePlanSettings) {
    val frozen=runCatching{plan.plan()}.getOrNull()
    if(frozen==null)Text("选择本次任务",style=MaterialTheme.typography.bodyMedium)
    else CruisePlanSummary(frozen)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun CruisePlanSummary(plan:AutomationPlan) {
    val steps=plan.steps
    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        steps.forEachIndexed {index,step->
            Row(Modifier.background(C.AccentSoft,RoundedCornerShape(12.dp)).padding(horizontal=12.dp,vertical=9.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Text("${index+1}",style=MaterialTheme.typography.labelMedium,color=C.Accent)
                Text(step.cruiseSummary(),style=MaterialTheme.typography.bodyMedium)
            }
        }
    }
    val mirror=steps.firstOrNull{it.job==AutomationJob.Mirror}
    val refill=steps.firstOrNull{it.job==AutomationJob.RefillEnergy&&it.options.optString("source")!="boxes"}
    val usesModules=steps.any{it.job in setOf(AutomationJob.Mirror,AutomationJob.Experience,AutomationJob.Thread)}
    if(mirror!=null)Text(if(mirror.options.has("hardFromFloor"))"第 ${mirror.options.getInt("hardFromFloor")} 层转困难 · ${mirror.options.optInt("endFloor",5)} 层" else CruiseAdversity.label(mirror.options.optBoolean("hard"),mirror.options.optInt("endFloor",5),mirror.options.optInt("constraints")),style=MaterialTheme.typography.labelLarge,color=C.Accent)
    if(usesModules||refill!=null)FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(24.dp)) {
        if(usesModules)Text(if(mirror?.options?.optBoolean("useRemainingStock")==true)"按剩余模块运行" else "模块上限  ${plan.budget.maxModules}",style=MaterialTheme.typography.labelMedium,color=C.Muted)
        if(refill!=null)Text("狂气上限  ${refill.options.optInt("maxLunacy")}",style=MaterialTheme.typography.labelMedium,color=C.Error)
    }
}

@Composable internal fun CruiseDefenseOptions(value:CruiseBattleOptions,editable:Boolean,onChange:(CruiseBattleOptions)->Unit) {
    Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
        ToggleOption("每场首回合防御",value.firstRoundDefense,editable){onChange(value.copy(firstRoundDefense=it))}
        ToggleOption("单通开局连续防御",value.soloDefenseTurns>0,editable){onChange(value.copy(soloDefenseTurns=if(it)5 else 0))}
        if(value.soloDefenseTurns>0) {
            CountOption("连续防御回合",value.soloDefenseTurns,1..30,editable){onChange(value.copy(soloDefenseTurns=it))}
            Text("镜像迷宫按整轮累计。领航遇到多人上场时自动跳过单通规则。",style=MaterialTheme.typography.bodySmall,color=C.Muted)
        }
        if(value.firstRoundDefense||value.soloDefenseTurns>0)
            ToggleOption("必须使用闪避",value.requireEvade,editable){onChange(value.copy(requireEvade=it))}
    }
}
