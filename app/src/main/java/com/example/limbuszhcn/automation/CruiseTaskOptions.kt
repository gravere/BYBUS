package com.example.limbuszhcn.automation

import com.example.limbuszhcn.ControlText
import com.example.limbuszhcn.guideTarget

import com.example.limbuszhcn.ui.theme.rowPress
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.*
import com.example.limbuszhcn.ui.theme.LauncherColors as C

internal fun LazyGridScope.cruiseTaskOptions(value:CruisePlanSettings, editable:Boolean,
    catalog:org.json.JSONObject?=null,onReadCatalog:()->Unit={},
    settlementLimit:Int=0,onLimit:((Int)->Unit)?=null,onCheckRewards:(()->Unit)?=null,
    smartMembers:List<FormationMember> = emptyList(),teamHelm:CruiseBattleOptions?=null,
    teamSkips:Set<Int> = emptySet(),openMirrorPage:(MirrorPage)->Unit,observations:()->Unit,
    onChange:(CruisePlanSettings)->Unit) {
    val daily:@Composable ()->Unit={
        TaskOption(CruiseIcon.Daily,"每日采光",value.daily,editable,{onChange(value.copy(daily=it))},
            value.dailyAttempts.let { when { it>0 -> "$it 次";value.mirror -> "0 次，跳过";else -> "设置次数" } }) {
            var exp by rememberSaveable {mutableStateOf(value.exp>0 || value.thread==0)}
            SourceTabs(listOf(true,false),exp,{ if(it)"经验采光" else "纺锤采光" },"采光种类",{exp=it})
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(if(exp)"经验关卡" else "纺锤关卡",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall,color=C.Accent)
                TextButton(onReadCatalog,enabled=editable,contentPadding=PaddingValues(horizontal=8.dp)) {
                    CruiseGlyph(CruiseIcon.Sync,C.Accent,Modifier.size(16.dp));Spacer(Modifier.width(5.dp));Text("读取关卡",Modifier.guideTarget("读取关卡"),style=MaterialTheme.typography.labelMedium)
                }
            }
            if(exp) {
            DailyStagePicker(CruiseDailyCatalog.choices(catalog,true),value.expStage,editable){onChange(value.copy(expStage=it))}
            CountOption("战斗次数",value.exp,0..99,editable){onChange(value.copy(exp=it))}
            CountOption("跳过次数 · 0 为不跳过",value.expSkip,0..99,editable){onChange(value.copy(expSkip=it))}
            val expLimit=CruiseDailyCatalog.choices(catalog,true).firstOrNull{it.number==value.expStage}?.maximum?:0
            ToggleOption("连续运行",value.expContinuous,editable&&value.exp>0){onChange(value.copy(expContinuous=it))}
            if(value.expContinuous&&expLimit>0&&value.exp>0)CountOption("每批次数",(value.expBatch.takeIf{it>0}?:value.exp).coerceIn(1,expLimit),1..expLimit,editable){onChange(value.copy(expBatch=it))}
            } else {
            DailyStagePicker(CruiseDailyCatalog.choices(catalog,false),value.threadStage,editable){onChange(value.copy(threadStage=it))}
            CountOption("战斗次数",value.thread,0..99,editable){onChange(value.copy(thread=it))}
            CountOption("跳过次数 · 0 为不跳过",value.threadSkip,0..99,editable){onChange(value.copy(threadSkip=it))}
            val threadLimit=CruiseDailyCatalog.choices(catalog,false).firstOrNull{it.number==value.threadStage}?.maximum?:0
            ToggleOption("连续运行",value.threadContinuous,editable&&value.thread>0){onChange(value.copy(threadContinuous=it))}
            if(value.threadContinuous&&threadLimit>0&&value.thread>0)CountOption("每批次数",(value.threadBatch.takeIf{it>0}?:value.thread).coerceIn(1,threadLimit),1..threadLimit,editable){onChange(value.copy(threadBatch=it))}
            }
            if(value.daily && !value.mirror && value.dailyAttempts==0)
                Text("请先设置经验或纺锤次数。",style=MaterialTheme.typography.bodySmall,color=C.Error)
        }
    }
    val mirror:@Composable ()->Unit={
        TaskOption(CruiseIcon.Maze,"镜像迷宫",value.mirror,editable,{onChange(value.copy(mirror=it))},
            "${value.difficultyLabel()} ${value.endFloor} 层") {
            var selected by rememberSaveable {mutableIntStateOf(0)}
            val step=com.example.limbuszhcn.guideStep("mirror")
            val section=if(step in 0..2)step else selected
            DeckTabs(listOf("挑战","路线","结算"),section){selected=it}
            if(section==1) {
                ImportedGuideSettings(value,smartMembers,editable,teamHelm?.helmMode==HelmMode.Follow,onChange)
                CruiseGiftLockOption(value.strategy.protectedGifts,editable) {
                    onChange(value.copy(strategy=value.strategy.copy(protectedGifts=it)))
                }
                MirrorPickOptions(value.strategy,editable,CruiseFloorThemes.maximum(value.hard),teamSkips,
                    {openMirrorPage(MirrorPage.Shop)}){onChange(value.copy(strategy=it))}
                OutlinedButton({openMirrorPage(MirrorPage.Packs)},Modifier.fillMaxWidth().guideTarget("逐层卡包与通用备选"),enabled=editable){Text("逐层卡包与通用备选")}
                OutlinedButton({openMirrorPage(MirrorPage.Events)},Modifier.fillMaxWidth(),enabled=editable){Text("卡包事件")}
            } else if(section==0) {
            SourceTabs(listOf(false,true),value.hard,{if(it)"困难" else "普通"},"镜像迷宫难度",{if(editable)onChange(value.withMirrorFloors(hard=it))})
            CountOption("结束层数",value.endFloor,1..CruiseFloorThemes.maximum(value.hard),editable){onChange(value.withMirrorFloors(endFloor=it))}
            if(!value.hard&&value.endFloor>=2) {
                ToggleOption("中途转困难",value.hardFromFloor>0,editable) { onChange(value.withHardFrom(if(it)value.endFloor else 0)) }
                if(value.hardFromFloor>0) {
                    CountOption("从第几层开始困难",value.hardFromFloor,2..value.endFloor,editable){onChange(value.withHardFrom(it))}
                    Text("转为困难后保持到结束。普通开局最多 5 层，每轮最多 1 次周常加成。",style=MaterialTheme.typography.bodyMedium)
                }
            }
            if(CruiseAdversity.available(value.hard,value.endFloor)) {
                val maximum=CruiseAdversity.maximum(value.hard,value.endFloor)
                var showChoices by rememberSaveable{mutableStateOf(false)}
                SourceTabs(listOf(false,true),value.floorConstraints!=null,{if(it)"逐层选择" else "按目标分数"},"制约选择方式",
                    {if(editable)onChange(value.withFloorConstraints(if(it)emptyMap() else null))})
                if(value.floorConstraints==null)
                    NumberOption("目标分数 · 上限 $maximum",value.constraints,0..maximum,editable){onChange(value.copy(constraints=it))}
                else FilledTonalButton({showChoices=true},Modifier.fillMaxWidth(),enabled=editable,shape=RoundedCornerShape(14.dp),contentPadding=PaddingValues(14.dp)) {
                    Text("选择每层制约",Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                    Text("${value.constraintTarget()} 分",style=MaterialTheme.typography.labelLarge)
                }
                if(showChoices)CruiseAdversityPicker(value,{showChoices=false},onChange)
            }
            CountOption("运行轮次",value.mirrorRuns,0..99,editable&&!value.saveRewards){onChange(value.copy(mirrorRuns=it))}
            if(!value.saveRewards)Text(if(value.unlimitedMirror())"无法领奖时停止" else "0 为持续运行",style=MaterialTheme.typography.bodySmall,color=C.Muted)
            CountOption("完成几层后暂停 · 0 不停",value.floorLimit,0..CruiseFloorThemes.maximum(value.hard),editable){onChange(value.copy(floorLimit=it))}
            } else {
            ToggleOption("保留奖励，不结算",value.saveRewards,editable){onChange(value.copy(saveRewards=it,mirrorRuns=if(it)1 else value.mirrorRuns))}
            if(!value.saveRewards) {
                ToggleOption("使用每周加成",value.weeklyBonus>0,editable){onChange(value.copy(weeklyBonus=if(it)1 else 0))}
                if(value.weeklyBonus>0&&value.hard)CountOption("每轮使用次数",value.weeklyBonus,1..3,editable){onChange(value.copy(weeklyBonus=it))}
                HorizontalDivider(color=C.Line.copy(alpha=.35f))
                val supply=value.mirrorSupply
                ToggleOption("玩家升级后制作模块",supply.levelModules,editable){
                    onChange(value.copy(mirrorSupply=supply.copy(levelModules=it)))
                }
                if(supply.levelModules)Text("结算后把现有脑啡肽尽量制成模块。不会开盒或兑换狂气。",
                    style=MaterialTheme.typography.bodySmall,color=C.Muted)
                HorizontalDivider(color=C.Line.copy(alpha=.35f))
                Text("领奖模块不足时",style=MaterialTheme.typography.titleSmall)
                ToggleOption("使用脑啡肽盒子",supply.boxes,editable){onChange(value.copy(mirrorSupply=supply.copy(boxes=it)))}
                if(supply.boxes)NumberOption("盒子上限 · 0 不限",supply.boxLimit,0..10000,editable){onChange(value.copy(mirrorSupply=supply.copy(boxLimit=it)))}
                ToggleOption("使用狂气补充",supply.lunacy,editable){onChange(value.copy(mirrorSupply=supply.copy(lunacy=it)))}
                if(supply.lunacy)NumberOption("兑换次数 · 0 不限",supply.refillLimit,0..10000,editable){onChange(value.copy(mirrorSupply=supply.copy(refillLimit=it)))}
                if(supply.boxes&&supply.lunacy)SourceTabs(listOf(true,false),supply.boxesFirst,{if(it)"优先盒子" else "优先狂气"},"补给顺序",
                    {if(editable)onChange(value.copy(mirrorSupply=supply.copy(boxesFirst=it)))})
            }

            var advanced by rememberSaveable { mutableStateOf(false) }
            HorizontalDivider(color=C.Line.copy(alpha=.35f))
            RuleDisclosure(CruiseIcon.Maze,"高级选项","已有探索与结算额度",advanced){advanced=!advanced}
            AnimatedVisibility(advanced) { Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Text("启动前发现未完成探索",style=MaterialTheme.typography.titleSmall)
                ExistingMirrorPicker(value.existingMirror,editable){onChange(value.copy(existingMirror=it))}
                ExistingMirrorSummary(value.existingMirror)
                if(onLimit!=null && onCheckRewards!=null) {
                    HorizontalDivider(color=C.Line.copy(alpha=.35f))
                    Text("领奖与星芒",style=MaterialTheme.typography.titleSmall,color=C.Accent)
                    if(!value.saveRewards || value.existingMirror==ExistingMirrorAction.Claim) {
                        NumberOption("本次领奖最多扣除",settlementLimit,0..CruiseSettlementConsent.MAX,editable,onLimit)
                        Text(when {
                            settlementLimit==0 -> "0 表示只接受已核实的开局和观测费用。"
                            value.saveRewards -> "仅限领取上次探索的奖励，最多扣 $settlementLimit 星芒。"
                            else -> "本次巡航所有轮次合计最多扣 $settlementLimit 星芒，超出会暂停。"
                        },style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                    }
                    OutlinedButton(onCheckRewards,enabled=editable,modifier=Modifier.fillMaxWidth()) {
                        Text("查看当前结算的星芒和模块")
                    }
                    Text("在游戏结算页使用。只查看费用，不领奖，也不执行其他任务。",style=MaterialTheme.typography.bodySmall,color=C.Muted)
                }
            }}
            }
        }
    }
    val energy:@Composable ()->Unit={
        val configured=listOfNotNull(if(value.boxes)"盒子" else null, if(value.refill)"狂气" else null,
            if(value.modules)"模块" else null)
        OptionalTasks(CruiseIcon.Energy,"补给",configured) {
            ToggleOption("使用脑啡肽盒子",value.boxes,editable){onChange(value.copy(boxes=it))}
            if(value.boxes)CountOption("使用数量",value.boxCount,1..99,editable){onChange(value.copy(boxCount=it))}
            ToggleOption("狂气兑换体力",value.refill,editable){onChange(value.copy(refill=it))}
            AnimatedVisibility(value.refill) {Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                CountOption("今日最多兑换",value.refillTarget,1..10,editable){onChange(value.withRefillTarget(it))}
                ToggleOption("按兑换次数计算预算",value.automaticLunacy,editable){onChange(value.copy(automaticLunacy=it,lunacyLimit=if(it)CruisePlanSettings.refillBudget(value.refillTarget) else value.lunacyLimit))}
                if(value.automaticLunacy)Text("最多 ${value.lunacyLimit} 狂气",style=MaterialTheme.typography.bodyMedium,color=C.Accent)
                else NumberOption("本次狂气上限",value.lunacyLimit,0..10000,editable){onChange(value.copy(lunacyLimit=it))}
            }}
            HorizontalDivider(color=C.Line.copy(alpha=.35f))
            ToggleOption("制作模块",value.modules,editable){onChange(value.copy(modules=it))}
            AnimatedVisibility(value.modules) {Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                val mode=when {value.makeAllModules->2;value.fillModuleStock->0;else->1}
                SourceTabs(listOf(0,1,2),mode,{when(it){0->"按需补足";1->"指定数量";else->"全部兑换"}},"制作模块方式",
                    {if(editable)onChange(value.copy(makeAllModules=it==2,fillModuleStock=it==0))})
                when(mode){
                    0-> Text("目标库存 ${if(value.unlimitedMirror())value.requiredModules() else value.moduleBudget()} 个",style=MaterialTheme.typography.bodyMedium,color=C.Accent)
                    1-> CountOption("最多制作",value.moduleCount,1..99,editable){onChange(value.copy(moduleCount=it))}
                    else-> Text("按游戏显示的最大数量，用当前体力一次兑换。",style=MaterialTheme.typography.bodyMedium,color=C.Accent)
                }
            }}
        }
    }
    val rewards:@Composable ()->Unit={
        val configured=listOfNotNull(if(value.missions)"任务" else null,if(value.pass)"通行证" else null,
            if(value.mail)"邮件" else null)
        OptionalTasks(CruiseIcon.Rewards,"收取奖励",configured) {
            ToggleOption("日常、周常与赛季任务",value.missions,editable){onChange(value.copy(missions=it))}
            ToggleOption("通行证奖励",value.pass,editable){onChange(value.copy(pass=it))}
            ToggleOption("游戏邮件",value.mail,editable){onChange(value.copy(mail=it))}
            if(value.mirror && configured.isNotEmpty())
                ToggleOption("镜像迷宫前先领奖",value.rewardsBeforeMirror,editable){onChange(value.copy(rewardsBeforeMirror=it))}
        }
    }
    item("jobs",contentType="jobs") {
        DeckGroup {
            daily()
            DeckLine()
            mirror()
            DeckLine()
            CruiseDestinations(editable,openMirrorPage,observations)
        }
    }
    item("provisions",contentType="provisions") {
        DeckGroup {
            energy()
            DeckLine()
            rewards()
            if(!value.daily&&!value.mirror&&!value.modules&&!value.refill&&!value.boxes&&!value.missions&&!value.pass&&!value.mail) {
                DeckLine()
                DeckSwitch(CruiseIcon.Compass,"仅协助当前战斗",value.battle,editable){onChange(value.copy(battle=it))}
            }
            if(value.daily||value.mirror) {
                DeckLine()
                var expanded by rememberSaveable {mutableStateOf(false)}
                DeckRow(CruiseIcon.Signal,"模块预算",if(value.unlimitedMirror())"用尽即停" else "最多 ${value.moduleBudget()} 个",expanded=expanded){expanded=!expanded}
                DeckDetail(expanded){
                    ToggleOption("随任务调整",value.automaticModules,editable){onChange(value.copy(automaticModules=it,maxModules=value.moduleBudget()))}
                    if(!value.automaticModules)NumberOption("模块使用上限",value.maxModules,0..1000,editable){onChange(value.copy(maxModules=it))}
                }
            }
        }
    }
}

@Composable internal fun ExistingMirrorPicker(selected:ExistingMirrorAction,enabled:Boolean,change:(ExistingMirrorAction)->Unit) {
    var open by remember{mutableStateOf(false)}
    Box(Modifier.fillMaxWidth()) {
        OutlinedButton({open=true},Modifier.fillMaxWidth().heightIn(min=48.dp),enabled=enabled,shape=RoundedCornerShape(14.dp)){
            Text(selected.title,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
            CruiseGlyph(CruiseIcon.More,C.Accent,Modifier.size(18.dp))
        }
        CruiseMenu(open,{open=false}){ExistingMirrorAction.entries.forEach{mode->DropdownMenuItem(text={Text(mode.title,
            color=if(mode==ExistingMirrorAction.Discard)C.Error else C.Ink)},onClick={open=false;change(mode)},
            leadingIcon={if(mode==selected)CruiseGlyph(CruiseIcon.Check,C.Accent,Modifier.size(18.dp)) else Spacer(Modifier.size(18.dp))})}}
    }
}

@Composable private fun ExistingMirrorSummary(action:ExistingMirrorAction) {
    val warning=action==ExistingMirrorAction.Discard
    Surface(color=(if(warning)C.Error else C.Accent).copy(alpha=.06f),shape=RoundedCornerShape(14.dp)) {
        Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            CruiseGlyph(if(warning)CruiseIcon.End else CruiseIcon.Check,if(warning)C.Error else C.Accent,Modifier.size(20.dp))
            Text(when(action){
                ExistingMirrorAction.Continue->"沿用原探索进度"
                ExistingMirrorAction.Claim->"保留周常次数 · 模块计入预算"
                ExistingMirrorAction.Discard->"将放弃原探索和未领取奖励"
            },style=MaterialTheme.typography.bodyMedium,color=if(warning)C.Error else C.Ink)
        }
    }
}


@Composable internal fun DailyStagePicker(choices:List<CruiseDailyChoice>,selected:Int,enabled:Boolean,choose:(Int)->Unit) {
    var open by remember {mutableStateOf(false)}
    val choice=choices.firstOrNull{it.number==selected}
    Box(Modifier.fillMaxWidth()) {
        FilledTonalButton({open=true},Modifier.fillMaxWidth().heightIn(min=48.dp),enabled=enabled&&choices.isNotEmpty(),
            shape=RoundedCornerShape(14.dp),contentPadding=PaddingValues(horizontal=14.dp,vertical=10.dp)) {
            Text(choice?.title?:if(choices.isEmpty())"先读取游戏关卡" else "请选择已解锁关卡",Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
            CruiseGlyph(CruiseIcon.More,C.Accent,Modifier.size(18.dp))
        }
        CruiseMenu(open,{open=false}) {
            choices.forEach {stage->DropdownMenuItem(text={Text(stage.title)},enabled=stage.unlocked,
                onClick={open=false;choose(stage.number)},leadingIcon={
                    if(stage.number==selected)CruiseGlyph(CruiseIcon.Check,C.Accent,Modifier.size(18.dp))
                    else Spacer(Modifier.size(18.dp))
                },trailingIcon={if(!stage.unlocked)Text("未解锁",style=MaterialTheme.typography.labelSmall,color=C.Muted)})}
        }
    }
}

@Composable private fun TaskOption(icon:CruiseIcon,title:String,checked:Boolean,enabled:Boolean,onCheck:(Boolean)->Unit,
    summary:String,content:@Composable ColumnScope.()->Unit) {
    val topic=if(icon==CruiseIcon.Daily)"daily" else "mirror"
    var expanded by rememberSaveable { mutableStateOf(false) }
    val revealed=expanded || com.example.limbuszhcn.guideStep(topic)>=0
    Row(Modifier.fillMaxWidth().guideTarget(title).heightIn(min=60.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(14.dp)) {
        Row(Modifier.weight(1f).rowPress{expanded=!expanded}.heightIn(min=52.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            CruiseGlyph(icon,C.Accent,Modifier.size(21.dp))
            ControlText(title,Modifier.weight(1f,fill=false),style=MaterialTheme.typography.titleMedium)
            Box(Modifier.weight(1f),contentAlignment=Alignment.CenterEnd) {
                if(checked)ControlText(summary,style=MaterialTheme.typography.bodyMedium,color=C.Muted,
                    textAlign=androidx.compose.ui.text.style.TextAlign.End)
            }
            ActionChevron(revealed)
        }
        Switch(checked,{expanded=it;onCheck(it)},enabled=enabled,
            modifier=Modifier.semantics{contentDescription=title+"开关"})
    }
    DeckDetail(revealed){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text("配置$title",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall,color=C.Accent)
            com.example.limbuszhcn.GuideButton(if(icon==CruiseIcon.Daily)"daily" else "mirror")
        }
        content()
    }
}

@Composable private fun ActionChevron(expanded:Boolean) {
    val angle by androidx.compose.animation.core.animateFloatAsState(if(expanded)270f else 90f,label="展开")
    LauncherGlyph(Glyph.Chevron,C.Muted,Modifier.size(16.dp).graphicsLayer { rotationZ=angle },
        if(expanded)"收起" else "展开")
}

@Composable private fun OptionalTasks(icon:CruiseIcon,title:String,configured:List<String>,content:@Composable ColumnScope.()->Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val topic=if(icon==CruiseIcon.Energy)"energy" else "rewards"
    val revealed=expanded || com.example.limbuszhcn.guideStep(topic)>=0
    DeckRow(icon,title,when(configured.size){0->"未开启";1->configured.first();else->"${configured.size} 项"},expanded=revealed){expanded=!expanded}
    DeckDetail(revealed){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text(if(icon==CruiseIcon.Energy)"体力与模块" else "日常奖励",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall,color=C.Accent)
            com.example.limbuszhcn.GuideButton(if(icon==CruiseIcon.Energy)"energy" else "rewards")
        }
        content()
    }
}

@Composable internal fun ToggleOption(title:String,value:Boolean,enabled:Boolean,change:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().guideTarget(title).rowPress(enabled, panelRow = true,
            role = androidx.compose.ui.semantics.Role.Switch, checked = value) { change(!value) }
            .heightIn(min=42.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        ControlText(title,style=MaterialTheme.typography.bodyMedium,modifier=Modifier.weight(1f).guideTarget(title))
        Switch(value,null,enabled=enabled)
    }
}
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun CountOption(title:String,value:Int,range:IntRange,enabled:Boolean,change:(Int)->Unit) {
    // Keep the stepper together. A narrow screen or large font can use a second row.
    FlowRow(Modifier.fillMaxWidth().guideTarget(title),horizontalArrangement=Arrangement.SpaceBetween) {
        ControlText(title,style=MaterialTheme.typography.bodyMedium,modifier=Modifier.align(Alignment.CenterVertically).padding(end=8.dp))
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            IconButton({change(value-1)},enabled=enabled&&value>range.first){Text("−",style=MaterialTheme.typography.titleLarge)}
            Text(value.toString(),style=MaterialTheme.typography.titleSmall)
            IconButton({change(value+1)},enabled=enabled&&value<range.last){Text("+",style=MaterialTheme.typography.titleLarge)}
        }
    }
}
@Composable internal fun NumberOption(title:String,value:Int,range:IntRange,enabled:Boolean,change:(Int)->Unit) {
    var input by rememberSaveable(title) { mutableStateOf(value.toString()) }
    LaunchedEffect(value) {
        if (input.toIntOrNull()!=value && !(input.isEmpty()&&value==0)) input=value.toString()
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        ControlText(title,style=MaterialTheme.typography.bodyMedium,modifier=Modifier.weight(1f).guideTarget(title))
        OutlinedTextField(input,{s->
            if(s.isEmpty()){input=s;change(0)}
            else if(s.all(Char::isDigit))s.toIntOrNull()?.takeIf{it in range}?.let{input=s;change(it)}
        },
            Modifier.width(112.dp),enabled=enabled,singleLine=true,textStyle=MaterialTheme.typography.bodyMedium,
            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),shape=RoundedCornerShape(14.dp))
    }
}
