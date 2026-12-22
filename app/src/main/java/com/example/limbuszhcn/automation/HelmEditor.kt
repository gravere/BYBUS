package com.example.limbuszhcn.automation

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C

@Composable internal fun FloorPlans(p:SmartPolicy,members:List<FormationMember>,change:(SmartPolicy)->Unit) {
    var open by remember { mutableStateOf(false) }
    var selected by remember { mutableIntStateOf(1) }
    RuleDisclosure(CruiseIcon.Maze,"分层打法",
        if(p.floors.isEmpty()) "未指定的楼层沿用主规则" else "已单独设置 ${p.floors.size} 层",open) { open=!open }
    if(!open)return
    if(!p.enabled) Text("领航已关闭。开启后分层设置才会生效。",color=C.Muted)
    for(row in 0..2) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        for (n in 1+row*5..5+row*5) {
            Surface(onClick={selected=n},Modifier.weight(1f).heightIn(min=44.dp),shape=MaterialTheme.shapes.medium,
                color=when{selected==n->C.Accent; n in p.floors->C.AccentSoft; else->C.Background}) {
                Box(contentAlignment=Alignment.Center) {
                    Text(if(n in p.floors)"$n ·" else "$n", color=if(selected==n)MaterialTheme.colorScheme.onPrimary else C.Ink)
                }
            }
        }
    }
    val current=p.floors[selected]
    val summary=when {
        current==null -> "跟随主规则"
        current.guardTurns!=0 -> current.guardLabel()
        current.rules.isEmpty() -> "只用游戏选招"
        else -> "自定义 · ${current.rules.count{it.enabled}} 条启用"
    }
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text("第 ${selected} 层 · $summary",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
        if(current!=null)TextButton({change(p.copy(floors=p.floors-selected))}) { Text("恢复跟随") }
    }
    fun update(next:SmartPolicy) {
        change(p.copy(floors=p.floors+(selected to next.plain().copy(enabled=true))))
    }
    val basic=SmartPolicy(enabled=true,rules=emptyList())
    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        for((label,turns) in listOf("只选招" to 0,"首轮守备" to 1,"全程守备" to -1)){
            val candidate=basic.copy(guardTurns=turns)
            FilterChip(current==candidate,{ update(candidate) },label={ Text(label,style=MaterialTheme.typography.labelMedium) })
        }
    }
    key(selected){
        val initial=current?:p.plain().copy(enabled=true)
        SmartOptions(CruiseBattleOptions(smart=initial),members,layer=true){ update(it.smart) }
    }
    Text("带点的楼层单独选招。固定防御与指定 E.G.O 仍按本队设置执行，守备时跳过 E.G.O。",style=MaterialTheme.typography.bodySmall,color=C.Muted)
}

@Composable internal fun TeamHelmEditor(options:CruiseBattleOptions,members:List<FormationMember>,imported:SmartPolicy?,save:(CruiseBattleOptions)->Unit) {
    val context=LocalContext.current
    val global=remember{ HelmDefaults.read(context)?:SmartPolicy() }
    val mode=options.scope
    val current=remember(options,global){options.inherit(global)}
    if(imported!=null) {
        val follow=mode==HelmMode.Follow
        val edited=options.smart!=imported
        Text("本队领航来源",style=MaterialTheme.typography.titleSmall)
        CruiseSegments(listOf(if(edited) "本队自定" else "导入规则", "跟随全局"),if(follow)1 else 0) { index ->
            if((index==1)!=follow)save(HelmDefaults.chooseSource(options,index==1))
        }
        Text(when {
            follow -> "使用「战斗策略」里的全局规则。切回左侧可恢复这支队伍的打法。"
            mode==HelmMode.Tune -> "本队原有的微调仍在生效。恢复导入规则后，将不再跟随全局变化。"
            edited -> "仅使用本队改过的规则，不影响其他队伍。"
            else -> "使用编队码自带的规则，全局调整不会改变这支队伍。"
        },color=C.Muted,style=MaterialTheme.typography.bodyMedium)
        if(edited || mode==HelmMode.Tune)TextButton({save(CruiseTeams.useImported(options,imported))}) {
            Text("恢复导入规则")
        }
        SmartOptions(current,members,teamEditor=true) { next ->
            save(if(next.smart==current.smart) next.copy(smart=options.smart,helmMode=options.helmMode,adjustedFrom=options.adjustedFrom)
                else next.copy(helmMode=HelmMode.Local,adjustedFrom=null))
        }
        Text("在这里编辑会另存为本队规则。固定守备与指定 E.G.O 始终按本队执行。",color=C.Muted,style=MaterialTheme.typography.bodySmall)
        return
    }
    val choices=listOf(HelmMode.Follow,HelmMode.Tune,HelmMode.Local)
    CruiseSegments(choices.map{it.label},choices.indexOf(mode)) { i->
        val choice=choices[i]
        if(choice!=mode)save(current.copy(helmMode=choice,
            smart=if(choice==HelmMode.Follow)global else current.smart,
            adjustedFrom=global.takeIf{choice==HelmMode.Tune}))
    }
    Text(when(mode) {
        HelmMode.Follow -> "使用「战斗策略」里的全局领航。要只改这支队，选择本队微调。"
        HelmMode.Tune -> "本队改过的内置策略、守备计划和楼层单独保留。自定义规则按列表保存，其余跟随全局。"
        else -> "只用本队领航，全局修改不会影响这支队。"
    },color=C.Muted,style=MaterialTheme.typography.bodyMedium)
    SmartOptions(current,members,teamEditor=true) { next ->
        save(if(mode==HelmMode.Follow && next.smart!=current.smart)
            next.copy(helmMode=HelmMode.Tune,adjustedFrom=global) else next)
    }
    if(mode==HelmMode.Follow) Text("在此编辑领航会切到本队微调。",color=C.Muted,style=MaterialTheme.typography.bodySmall)
    if(mode==HelmMode.Tune) TextButton({ save(current.copy(smart=global,helmMode=HelmMode.Follow,adjustedFrom=null)) }){Text("清除微调，跟随全局")}
}

@Composable internal fun GlobalHelm(value:CruiseBattleOptions,team:CruiseBattleOptions?,members:List<FormationMember>,
    editable:Boolean,editTeam:(()->Unit)?,change:(CruiseBattleOptions)->Unit) {
    val context=LocalContext.current
    var saved by remember { mutableStateOf(HelmDefaults.read(context)) }
    val master=saved ?: if(team==null && value.helmMode==HelmMode.Legacy)value.smart else SmartPolicy()
    val current=team?:value
    val mode=current.scope
    SmartOptions(CruiseBattleOptions(smart=master),members,editable,global=true) {
        HelmDefaults.save(context,it.smart)
        saved=it.smart
        if(team==null && (mode==HelmMode.Follow || value.helmMode==HelmMode.Legacy))
            change(value.copy(smart=it.smart,helmMode=HelmMode.Follow,adjustedFrom=null))
    }
    Text("单独开启领航时使用全局规则。导入的队伍默认使用随队规则，可在「编辑队伍」中切换。",
        color=C.Muted,style=MaterialTheme.typography.bodySmall)
    val actual=current.inherit(saved).smart
    Row(verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("当前队伍 · "+mode.label,color=C.Accent,style=MaterialTheme.typography.titleSmall)
            Text(when{current.fixedGuard && !actual.scripted -> "固定防御优先"
                !actual.enabled -> "领航未启用"
                actual.floors.isNotEmpty() -> "已设置 ${actual.floors.size} 层打法"
                actual.scripted -> actual.guardLabel()
                else -> "启用 ${actual.rules.count{it.enabled}} 条规则"},style=MaterialTheme.typography.bodyMedium)
        }
        if(editTeam!=null) TextButton(editTeam,enabled=editable){Text("编辑队伍")}
    }
}
