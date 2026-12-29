package com.example.limbuszhcn.automation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import com.example.limbuszhcn.ControlText
import com.example.limbuszhcn.guideTarget
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C

@Composable private fun SceneEditor(p:SmartPolicy,scene:SmartVenue,members:List<FormationMember>,change:(SmartPolicy)->Unit) {
    val current=p.scenes[scene]
    val initial=current?:p.plain().copy(enabled=true)
    Row(verticalAlignment=Alignment.CenterVertically){
        Text(when{
            current==null->"跟随通用规则"
            current.scripted->current.guardLabel()
            else->"单独设置 · ${current.rules.count{it.enabled}} 条启用"
        },Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
        if(current!=null)TextButton({change(p.copy(scenes=p.scenes-scene))}){Text("恢复跟随")}
    }
    SmartOptions(CruiseBattleOptions(smart=initial),members,layer=true,scene=scene){
        change(p.copy(scenes=p.scenes+(scene to it.smart.plain().copy(enabled=true))))
    }
    if(scene==SmartVenue.Mirror)Text("已单独设置的楼层优先。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
}

@Composable internal fun ScenePlans(p:SmartPolicy,members:List<FormationMember>,change:(SmartPolicy)->Unit){
    var open by remember{mutableStateOf(false)}
    var selected by remember{mutableIntStateOf(0)}
    val choices=HelmScene.choices
    RuleDisclosure(CruiseIcon.Compass,"按战斗场景切换",
        if(p.scenes.isEmpty())"未单独设置时用通用规则" else choices.filter{it in p.scenes}.joinToString(" · "){it.title},
        open){open=!open}
    if(!open)return
    ChoiceChips("选择场景",choices.map{it.title+if(it in p.scenes)" ·" else ""},selected){selected=it}
    key(selected){SceneEditor(p,choices[selected],members,change)}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun FloorPlans(p:SmartPolicy,members:List<FormationMember>,direct:Boolean=false,change:(SmartPolicy)->Unit) {
    var open by remember { mutableStateOf(false) }
    var selected by remember { mutableIntStateOf(1) }
    if(!direct) {
        RuleDisclosure(CruiseIcon.Maze,"分层打法",
            if(p.floors.isEmpty()) "" else "已设置 ${p.floors.size} 层",open) { open=!open }
        if(!open)return
    }
    if(!p.enabled) Text("领航已关闭。开启后分层设置才会生效。",color=C.Muted)
    for(row in 0..2) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        for (n in 1+row*5..5+row*5) {
            Surface(onClick={selected=n},Modifier.weight(1f).heightIn(min=48.dp),shape=MaterialTheme.shapes.medium,
                color=when{selected==n->C.Accent; n in p.floors->C.AccentSoft; else->C.Background}) {
                Box(contentAlignment=Alignment.Center) {
                    Text(if(n in p.floors)"$n ·" else "$n", color=if(selected==n)MaterialTheme.colorScheme.onPrimary else C.Ink)
                }
            }
        }
    }
    val current=p.floors[selected]
    val summary=when {
        current==null -> if(SmartVenue.Mirror in p.scenes)"跟随镜牢打法" else "跟随通用规则"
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
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        for((label,turns) in listOf("只选招" to 0,"首轮守备" to 1,"全程守备" to -1)){
            val candidate=basic.copy(guardTurns=turns)
            FilterChip(current==candidate,{ update(candidate) },label={ Text(label,style=MaterialTheme.typography.labelMedium) })
        }
    }
    key(selected){
        val initial=current?:p.scenes[SmartVenue.Mirror]?:p.plain().copy(enabled=true)
        SmartOptions(CruiseBattleOptions(smart=initial),members,layer=true){ update(it.smart) }
    }
    Text("带点的楼层单独选招，固定守备优先于 E.G.O。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
}

@Composable internal fun TeamHelmEditor(options:CruiseBattleOptions,members:List<FormationMember>,imported:SmartPolicy?,openEgo:Boolean=false,consumeEgo:()->Unit={},save:(CruiseBattleOptions)->Unit) {
    val context=LocalContext.current
    val global=remember{ HelmDefaults.read(context)?:SmartPolicy() }
    val mode=options.scope
    val current=remember(options,global){options.inherit(global)}
    var ego by remember{mutableStateOf(false)}
    LaunchedEffect(openEgo) {if(openEgo){ego=true;consumeEgo()}}
    val follow=mode==HelmMode.Follow
    val edited=imported!=null && options.smart!=imported
    val choices=listOf(HelmMode.Follow,HelmMode.Tune,HelmMode.Local)
    fun commit(next:CruiseBattleOptions) {
        if(next==current)return
        save(when {
            next.smart==current.smart->next.copy(smart=options.smart,helmMode=options.helmMode,
                adjustedFrom=options.adjustedFrom)
            imported!=null->next.copy(helmMode=HelmMode.Local,adjustedFrom=null)
            follow->next.copy(helmMode=HelmMode.Tune,adjustedFrom=global)
            else->next
        })
    }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        if(imported!=null) HelmRail(listOf(if(edited)"本队自定" else "导入规则","跟随全局"),
            if(follow)1 else 0,"本队领航来源") { index->
            if((index==1)!=follow)save(HelmDefaults.chooseSource(options,index==1))
        } else HelmRail(choices.map{it.label},choices.indexOf(mode),"本队领航来源") { i->
            val choice=choices[i]
            if(choice!=mode)save(current.copy(helmMode=choice,smart=if(choice==HelmMode.Follow)global else current.smart,
                adjustedFrom=global.takeIf{choice==HelmMode.Tune}))
        }
        if(follow)Text(if(imported==null)"修改后转为本队微调。" else "跟随全局，修改后只用于本队。",
            color=C.Muted,style=MaterialTheme.typography.bodyMedium)
        HelmStudio(current,members,true,false,ego={ego=true},change=::commit)
        if(imported!=null && (edited||mode==HelmMode.Tune))
            TextButton({save(CruiseTeams.useImported(options,imported))}){Text("恢复导入规则")}
        if(imported==null && mode==HelmMode.Tune)
            TextButton({save(current.copy(smart=global,helmMode=HelmMode.Follow,adjustedFrom=null))}) {
                Text("清除微调，跟随全局")
            }
        if(ego)CruiseEgoEditor(current,members,{ego=false},::commit)
    }
}

@Composable internal fun GlobalHelm(value:CruiseBattleOptions,team:CruiseBattleOptions?,members:List<FormationMember>,
    editable:Boolean,policy:String,changePolicy:(String)->Unit,teamName:String?,editTeam:((Boolean)->Unit)?,detected:SmartVenue?=null,change:(CruiseBattleOptions)->Unit) {
    val context=LocalContext.current
    var saved by remember { mutableStateOf(HelmDefaults.read(context)) }
    val master=saved ?: if(team==null && value.helmMode==HelmMode.Legacy)value.smart else SmartPolicy()
    val current=team?:value
    val mode=current.scope
    fun update(policy:SmartPolicy) {
        HelmDefaults.save(context,policy)
        saved=policy
        if(team==null && (mode==HelmMode.Follow || value.helmMode==HelmMode.Legacy))
            change(value.copy(smart=policy,helmMode=HelmMode.Follow,adjustedFrom=null))
    }
    var automatic by remember { mutableStateOf(HelmRecognition.enabled(context)) }
    var ego by remember{mutableStateOf(false)}
    val openEgo:()->Unit={if(team==null)ego=true else editTeam?.invoke(true)}
    val openTeam=editTeam
    HelmStudio(CruiseBattleOptions(smart=master),members,editable,true,team={
        if(teamName!=null && openTeam!=null) {
            Row(Modifier.fillMaxWidth().guideTarget("随队规则").clickable(enabled=editable,role=Role.Button,onClick={openTeam(false)})
                .padding(vertical=8.dp,horizontal=5.dp),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                val id=members.firstOrNull{it.order==1}?.identity
                if(id!=null)TeamPortrait(id,Modifier.size(46.dp),trainingOverlay=false)
                else CruiseGlyph(CruiseIcon.Crew)
                Column(Modifier.weight(1f)) {
                    ControlText(teamName,style=MaterialTheme.typography.titleMedium,color=C.Ink)
                    ControlText("随队规则 · "+mode.label,style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                }
                CruiseGlyph(CruiseIcon.Edit,C.Accent,Modifier.size(20.dp))
            }
        }
    },extras={
        ToggleOption("单独领航时识别队伍",automatic,editable) {
            HelmRecognition.save(context,it);automatic=it
        }
        if(automatic)Text("只匹配到一队时跟随该队，其余使用全局。",color=C.Muted,style=MaterialTheme.typography.bodyMedium)
        ChoiceChips("未命中规则时",listOf("胜率优先","伤害优先"),if(policy=="winrate")0 else 1) {
            if(editable)changePolicy(if(it==0)"winrate" else "damage")
        }
    },ego=openEgo,detected=detected){update(it.smart)}
    if(ego && editable && team==null)CruiseEgoEditor(value,members,{ego=false},change)
}
