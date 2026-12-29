package com.example.limbuszhcn.automation

import com.example.limbuszhcn.guideTarget

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.limbuszhcn.BybusDialog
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

/** Choosing a template is a preview. Only Apply replaces the draft. All editing stays on Tasks. */
@Composable internal fun CruiseQuickSetup(onDismiss:()->Unit,onApply:(CruisePlanSettings)->Unit,
    initial:CruisePlanSettings,recovered:CruisePlanSettings?) {
    var chosen by rememberSaveable { mutableIntStateOf(if(recovered!=null)3 else if(initial.mirror)if(initial.hard)2 else 1 else 0) }
    val choices=listOf("每日","普通镜像迷宫","困难镜像迷宫")
    val draft=remember(initial,chosen,recovered){
        if(chosen==3 && recovered!=null)recovered else quickTemplate(choices[chosen.coerceIn(0,2)],initial)
    }
    BybusDialog(guide="preset", onDismissRequest=onDismiss,title={Text("选择任务模板")},text={
        Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
            val names=listOf("每日采光","普通镜像迷宫","困难镜像迷宫")+listOfNotNull(recovered?.let{"上次未保存的草稿"})
            names.forEachIndexed { index,name ->
                Surface(onClick={chosen=index},modifier=Modifier.then(if(index==chosen)Modifier.guideTarget("任务模板") else Modifier),shape=RoundedCornerShape(16.dp),
                    color=if(chosen==index)C.AccentSoft else C.Background) {
                    Row(Modifier.fillMaxWidth().heightIn(min=52.dp).padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically) {
                        CruiseGlyph(if(index==0)CruiseIcon.Daily else if(index==3)CruiseIcon.Plans else CruiseIcon.Maze,C.Accent,Modifier.size(20.dp))
                        Text(name,Modifier.weight(1f).padding(horizontal=10.dp),style=MaterialTheme.typography.titleSmall)
                        RadioButton(index==chosen,null)
                    }
                }
            }
            Text("将执行",Modifier.guideTarget("执行清单"),style=MaterialTheme.typography.labelLarge,color=C.Accent)
            CruisePlanSummary(draft)
            Text(if(chosen==3)"恢复草稿后可继续调整。" else "替换任务与预算，保留队伍、迷宫偏好和领航规则。应用后可再调整。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
        }
    },confirmButton={TextButton({onApply(draft)},Modifier.guideTarget("应用到下次任务")){Text("应用到下次任务")}},
      dismissButton={TextButton(onDismiss){Text("取消")}})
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
