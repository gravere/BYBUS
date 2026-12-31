package com.example.limbuszhcn.automation

import com.example.limbuszhcn.guideTarget

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.BybusDialog
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class NextTask(
    val draft:CruisePresetSelection.Draft,
    val teams:List<AutomationProfile>,
    val presets:List<CruisePreset>
)
private data class QuickEdit(val draft:CruisePresetSelection.Draft,val preset:CruisePreset?)

/** Changes to "next" must remain independent of the currently executing task. */
@Composable internal fun GameTaskPane(
    running:Boolean, back:()->Unit, workspace:(tab:Int,edit:String?)->Unit
) {
    val app=LocalContext.current.applicationContext
    val store=remember { AutomationStore(File(app.filesDir,"automation")) }
    val presets=remember { CruisePresets(store) }
    val scope=rememberCoroutineScope()
    var data by remember { mutableStateOf<NextTask?>(null) }
    var edit by remember { mutableStateOf<QuickEdit?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf<String?>(null) }
    fun load(message:String?=null,write:()->Unit={}) {
        if(busy)return
        busy=true
        scope.launch {
            try {
                data=withContext(Dispatchers.IO) {
                    write()
                    NextTask(CruisePresetSelection.load(app),store.profiles().filter(CruiseTeamBinding::real),presets.list())
                }
                edit=null
                saved=message
            } catch(e:CancellationException){throw e}
            catch(e:Exception){failure=e.message?:"无法读取任务"}
            finally{busy=false}
        }
    }
    LaunchedEffect(Unit){load()}
    val model=data
    val current=edit
    val goBack={ if(!busy){ if(edit==null)back() else edit=null } }
    BackHandler(onBack=goBack)
    Column(Modifier.fillMaxSize()) {
        CruiseHeader(when { current==null->"快捷任务";current.preset!=null->"修改快捷任务";else->"下一次任务" },goBack)
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        if(model==null) {
            if(!busy)OutlinedButton({load()},Modifier.fillMaxWidth()){Text("重新读取",Modifier.guideTarget("重新读取"))}
        } else if(current!=null) {
            NextTaskEditor(current,model.teams,busy) { value,save ->
                val old=current.preset
                load(if(save)"已保存快捷任务" else "已设为下一次") {
                    val teams=store.profiles()
                    val team=teams.singleOrNull{it.id==value.profile&&CruiseTeamBinding.real(it)}?:error("请先选择可用的编队")
                    val plan=CruiseTeams.effective(team,value.plan)
                    plan.plan(team.id)
                    if(save) {
                        if(old!=null)check(presets.list().singleOrNull{it.id==old.id}?.updatedAt==old.updatedAt){"快捷任务已变化，请重新打开"}
                        val name=old?.name?:"${team.displayName} · ${plan.summary()}".take(40)
                        val result=presets.save(name,team.id,value.policy,plan,System.currentTimeMillis(),old?.id)
                        if(old!=null&&CruisePresetSelection.load(app).presetId==old.id)
                            CruisePresetSelection.apply(app,result,teams)
                    } else CruisePresetSelection.saveDraft(app,value.copy(plan=plan))
                }
            }
        } else {
            val team=model.teams.firstOrNull{it.id==model.draft.profile}
            LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(bottom=20.dp),
                verticalArrangement=Arrangement.spacedBy(12.dp)) {
                item {
                    DeckGroup {
                        DeckRow(CruiseIcon.Edit,if(team==null)"选择编队与任务" else "下一次任务",team?.displayName.orEmpty(),!busy) {
                            edit=QuickEdit(model.draft.copy(plan=CruiseTeams.effective(team,model.draft.plan)),null)
                        }
                        Text(model.draft.plan.summary(),color=C.Muted,style=MaterialTheme.typography.bodyMedium,
                            modifier=Modifier.padding(bottom=10.dp))
                        DeckLine()
                        DeckActions {
                            DeckTool(CruiseIcon.Crew,"队伍配置",!busy){workspace(1,team?.id?.takeUnless{running})}
                            DeckTool(CruiseIcon.Plans,"任务配置",!busy){workspace(0,null)}
                            DeckTool(CruiseIcon.Compass,"领航规则",!busy){workspace(3,null)}
                        }
                    }
                }
                item {
                    Text(saved?:if(running)"当前巡航不变，下次生效" else "已保存的任务",
                        style=MaterialTheme.typography.titleSmall,color=if(saved==null)C.Muted else C.Accent)
                }
                if(model.presets.isEmpty())item {Text("暂无快捷任务",color=C.Muted)}
                items(model.presets,key={it.id}) { preset->
                    val bound=model.teams.firstOrNull{it.id==preset.profile}
                    val applied=CruisePresetSelection.isApplied(model.draft,preset,bound)
                    DeckGroup {
                        Row(Modifier.fillMaxWidth().padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
                            Text(preset.name,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,
                                maxLines=2,overflow=TextOverflow.Ellipsis)
                            if(applied)CruiseGlyph(CruiseIcon.Check,C.Accent)
                        }
                        Text(bound?.displayName?:"未绑定可用编队",color=if(bound==null)C.Error else C.Accent)
                        Text(preset.plan.summary(),style=MaterialTheme.typography.bodyMedium,color=C.Muted,
                            modifier=Modifier.padding(vertical=6.dp))
                        CruiseActionPair({ m->FilledTonalButton({
                            load("已设为下一次") {
                                val fresh=presets.list().singleOrNull{it.id==preset.id}?:error("快捷任务已被删除")
                                CruisePresetSelection.apply(app,fresh,store.profiles())
                            }
                        },m,enabled=!busy && !applied && bound!=null){Text(if(applied)"已选用" else "设为下一次")} },
                        {m->OutlinedButton({
                            edit=QuickEdit(CruisePresetSelection.Draft(preset.profile,preset.policy,
                                CruiseTeams.effective(bound,preset.plan)),preset)
                        },m,enabled=!busy){Text("修改")} })
                    }
                }
            }
        }
    }
    failure?.let{msg->BybusDialog(guide="start",onDismissRequest={failure=null},confirmButton={TextButton({failure=null}){Text("知道了")}},
        title={Text("请核对任务")},text={Text(msg)})}
}

@Composable private fun NextTaskEditor(
    current:QuickEdit, teams:List<AutomationProfile>, busy:Boolean,
    commit:(CruisePresetSelection.Draft,Boolean)->Unit
) {
    var draft by remember(current) { mutableStateOf(current.draft) }
    var picking by remember { mutableStateOf(false) }
    val team=teams.firstOrNull{it.id==draft.profile}
    val plan=draft.plan
    val enabled=!busy
    fun update(next:CruisePlanSettings){draft=draft.copy(plan=next)}
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            DeckGroup {
                DeckRow(CruiseIcon.Crew,"编队",team?.displayName?:"请选择",enabled,picking){picking=!picking}
                DeckDetail(picking) {
                    if(teams.isEmpty())Text("请先在队伍配置里添加编队")
                    for(option in teams)TextButton({
                        draft=CruisePresetSelection.withTeam(draft,option)
                        picking=false
                    },Modifier.fillMaxWidth()) { Text(option.displayName,Modifier.weight(1f))
                        if(option.id==team?.id)CruiseGlyph(CruiseIcon.Check) }
                }
                DeckLine()
                DeckSwitch(CruiseIcon.Compass,"伤害优先",draft.policy=="damage",enabled) {
                    draft=draft.copy(policy=if(it)"damage" else "winrate")
                }
                if(draft.policy!="damage")Text("当前按胜率选招",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
            }
            DeckGroup {
                DeckSwitch(CruiseIcon.Maze,"镜像迷宫",plan.mirror,enabled){update(plan.copy(mirror=it))}
                if(plan.mirror) {
                    DeckLine()
                    ToggleOption("困难开局",plan.hard,enabled){update(plan.withMirrorFloors(hard=it))}
                    CountOption("结束层数",plan.endFloor,1..CruiseFloorThemes.maximum(plan.hard),enabled){update(plan.withMirrorFloors(endFloor=it))}
                    if(!plan.hard && plan.endFloor>=2) {
                        ToggleOption("中途转困难",plan.hardFromFloor>0,enabled){update(plan.withHardFrom(if(it)2 else 0))}
                        if(plan.hardFromFloor>=2)CountOption("转困难层数",plan.hardFromFloor,2..plan.endFloor,enabled){update(plan.withHardFrom(it))}
                    }
                    ToggleOption("保留奖励，不结算",plan.saveRewards,enabled){update(plan.copy(saveRewards=it,mirrorRuns=if(it)1 else plan.mirrorRuns))}
                    if(!plan.saveRewards)NumberOption("轮次（0 不限）",plan.mirrorRuns,0..99,enabled){update(plan.copy(mirrorRuns=it))}
                }
            }
            DeckGroup {
                DeckSwitch(CruiseIcon.Daily,"每日采光",plan.daily,enabled){update(plan.copy(daily=it))}
                if(plan.daily) {
                    NumberOption("经验次数",plan.exp,0..99,enabled){update(plan.copy(exp=it))}
                    NumberOption("纽结次数",plan.thread,0..99,enabled){update(plan.copy(thread=it))}
                }
                DeckLine()
                DeckSwitch(CruiseIcon.Start,"当前战斗",plan.battle,enabled){update(plan.copy(battle=it))}
                DeckLine()
                ToggleOption("任务领奖",plan.missions,enabled){update(plan.copy(missions=it))}
                ToggleOption("通行证领奖",plan.pass,enabled){update(plan.copy(pass=it))}
                ToggleOption("邮箱领奖",plan.mail,enabled){update(plan.copy(mail=it))}
                if(plan.mirror && (plan.missions||plan.pass||plan.mail))
                    ToggleOption("镜像迷宫前先领奖",plan.rewardsBeforeMirror,enabled){update(plan.copy(rewardsBeforeMirror=it))}
            }
        }
        Spacer(Modifier.height(8.dp))
        if(current.preset==null)CruiseActionPair(
            {m->Button({commit(draft,false)},m,enabled=enabled && team!=null){Text("设为下一次")}},
            {m->OutlinedButton({commit(draft,true)},m,enabled=enabled && team!=null){Text("另存为快捷任务")}})
        else Button({commit(draft,true)},Modifier.fillMaxWidth(),enabled=enabled && team!=null){Text("保存修改")}
    }
}
