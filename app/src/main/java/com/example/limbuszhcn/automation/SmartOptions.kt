package com.example.limbuszhcn.automation

import com.example.limbuszhcn.LocalGuideReview

import com.example.limbuszhcn.ui.theme.rowPress
import com.example.limbuszhcn.BybusDialog
import com.example.limbuszhcn.guideTarget
import com.example.limbuszhcn.ControlText
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun SmartOptions(value:CruiseBattleOptions,members:List<FormationMember>,
                                     editable:Boolean=true,teamEditor:Boolean=false,layer:Boolean=false,global:Boolean=false,scene:SmartVenue?=null,manageRecognition:Boolean=true,entryTitle:String?=null,onChange:(CruiseBattleOptions)->Unit) {
    var show by remember{mutableStateOf(false)}
    val saved=value.smart
    val summary=when {
        saved.enabled && saved.scenes.isNotEmpty() -> "已设置 ${saved.scenes.size} 个场景" +
            if(saved.floors.isNotEmpty())" · ${saved.floors.size} 层" else ""
        saved.enabled && saved.floors.isNotEmpty() -> "已按楼层调整 · ${saved.floors.size} 层"
        saved.scripted -> saved.guardLabel()
        value.fixedGuard -> if(saved.enabled)"固定防御优先" else "仅固定防御"
        !saved.enabled -> "未启用"
        saved.rules.isEmpty() -> if(value.egoRules.isEmpty())"沿用游戏选招" else "游戏选招 · 指定 E.G.O"
        else -> saved.rules.count { it.enabled && it.family == SmartFamily.Personal }.let {
            if (it > 0) "智能选招 · $it 条自定义规则" else "智能选招 · ${saved.rules.count { r -> r.enabled }} 条规则"
        }
    }
    if(entryTitle!=null) {
        DeckRow(CruiseIcon.Plans,entryTitle,if(saved.scripted)"守备计划" else "${saved.rules.count{it.enabled}} 条",editable){show=true}
    } else Surface(onClick={show=true},enabled=editable,modifier=Modifier.fillMaxWidth(),
        shape=MaterialTheme.shapes.large,color=C.AccentSoft,contentColor=C.OnAccentSoft) {
        Row(Modifier.padding(horizontal=14.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            CruiseGlyph(CruiseIcon.Compass)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                Text(if(scene!=null)"编辑${scene.title}打法" else if(layer)"编辑本层打法" else if(global)"全局战斗领航" else "战斗领航",style=MaterialTheme.typography.titleSmall)
                Text(summary,style=MaterialTheme.typography.bodyMedium)
            }
            if(editable)CruiseGlyph(CruiseIcon.Edit,modifier=Modifier.size(20.dp))
        }
    }
    if(show) HelmWorkshop(value,members,teamEditor,layer,global,scene,manageRecognition,entryTitle,
        close={show=false},onChange=onChange)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun HelmWorkshop(value:CruiseBattleOptions,members:List<FormationMember>,
    teamEditor:Boolean=false,layer:Boolean=false,global:Boolean=false,scene:SmartVenue?=null,
    manageRecognition:Boolean=false,entryTitle:String?=null,initial:Int=0,close:()->Unit,
    onChange:(CruiseBattleOptions)->Unit) {
    val saved=value.smart
    val cache=LocalContext.current.applicationContext
    var skillBook by remember(cache) { mutableStateOf(SmartSkillBook.current) }
    val statuses by produceState(SmartStatusIndex.common, cache, skillBook) {
        this.value = withContext(Dispatchers.IO) { SmartStatusIndex.read(cache.filesDir.toPath().resolve("translation-cache")) }
    }
    val book = remember(skillBook, statuses) { skillBook.copy(statuses = statuses) }
    LaunchedEffect(cache) {
        val before=skillBook
        val initial=withContext(Dispatchers.IO){CruiseIdentityIndex.read(cache,false)}
        if (skillBook === before) skillBook=initial
    }
    var draft by remember{mutableStateOf(saved)}
    var automatic by remember(cache){mutableStateOf(global && HelmRecognition.enabled(cache))}
    var battle by remember{mutableStateOf(value)}
    val actors = remember(members) { SmartRuleGuide.actors(members) }
    var overview by remember{mutableIntStateOf(initial)}
    var showAll by remember{mutableStateOf(false)}
    var section by remember{mutableIntStateOf(0)}
    var activeRule by remember{mutableStateOf<SmartFamily?>(null)}
    var discard by remember{mutableStateOf(false)}
    val review=LocalGuideReview.current?.topic
    val example=remember(review){if(review=="rule")SmartRuleGuide.opener(0) else null}
    var startRule by remember{mutableStateOf<SmartRule?>(example)}
    val recognitionAtOpen=remember{automatic}
    val scope = rememberCoroutineScope()
    var index by remember{mutableIntStateOf(-1)}
    var editing by remember{mutableStateOf<SmartRule?>(example)}
    val list=rememberLazyListState()
    val defenseList=rememberLazyListState()
    val moreList=rememberLazyListState()
    val branchList=rememberLazyListState()
    fun editRule(i: Int, r: SmartRule) { index=i;startRule=r;editing=r }
    fun saveRule(i: Int, r: SmartRule) {
        draft = if (i < 0) SmartRuleGuide.prioritize(draft, r)
            else draft.copy(rules = draft.rules.toMutableList().apply { set(i, r) })
        editing = null
        if(i<0) { if(r.family==SmartFamily.Personal)showAll=false
            scope.launch { list.scrollToItem(0) }
        }
    }
    fun back(){
        val changed=if(editing!=null)editing!=startRule else draft!=saved || battle!=value || automatic!=recognitionAtOpen
        if(changed)discard=true else if(editing!=null)editing=null else close()
    }
    CruiseFullScreenDialog(::back) {
        Surface(Modifier.fillMaxSize(),color=C.Background,contentColor=C.Ink) {
            Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(),contentAlignment=Alignment.TopCenter) {
                Column(Modifier.widthIn(max=840.dp).fillMaxSize()) {
                    val edit=editing
                    Box(Modifier.padding(horizontal=20.dp)){
                        CruiseHeader(when {
                            edit!=null && index<0 -> "新建规则"
                            edit!=null -> "修改规则"
                            scene!=null -> scene.title
                            layer -> "本层规则"
                            global -> "全局规则"
                            teamEditor -> "本队规则"
                            else -> entryTitle?:"战斗领航"
                        },::back,when{
                            edit!=null->"rule"
                            overview==3->"branches"
                            overview==1->"guard-plan"
                            overview==2->"helm-advanced"
                            scene!=null||layer->"scene"
                            global||teamEditor->"team-helm"
                            else->"helm"
                        }) {
                            CruiseAction(if(edit!=null)"保存" else "完成",CruiseIcon.Check,primary=true,
                                enabled=edit == null || !SmartRuleGuide.contradictory(edit)) {
                                if(edit!=null) {
                                    saveRule(index,edit)
                                } else {
                                    onChange(battle.copy(smart=draft))
                                    if(global && manageRecognition)HelmRecognition.save(cache,automatic)
                                    close()
                                }
                            }
                        }
                    }
                    if (edit != null) {
                        SmartRuleEditor(edit, members, battle, book,
                            scene=scene ?: SmartVenue.Mirror.takeIf{layer}) { editing = it }
                    } else {
                        Box(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=4.dp)) {
                            val ids=if(layer)listOf(0,1,3) else listOf(0,1,3,2)
                            val titles=listOf("选招规则","守备","进阶","金枝")
                            HelmRail(ids.map{titles[it]},ids.indexOf(overview),anchor="打法分类") { overview=ids[it] }
                        }
                        val scroll=when(overview){1->defenseList;2->moreList;3->branchList;else->list}
                        val topic=when(overview) {
                            1->"guard-plan"
                            2->if(review=="rule-share")"rule-share" else "helm-advanced"
                            3->"branches"
                            else->if(layer || scene!=null)"scene" else "team-helm"
                        }
                        val step=com.example.limbuszhcn.guideStep(topic)
                        LaunchedEffect(step,topic) {
                            if(step<0)return@LaunchedEffect
                            // The catalog and exchange are the last two lazy items.
                            if(overview==2 && !layer) {
                                val count=scroll.layoutInfo.totalItemsCount
                                scroll.scrollToItem((count-if(step==0 && topic=="helm-advanced")2 else 1).coerceAtLeast(0))
                            } else if(step==0 || overview==0 && step==1)scroll.scrollToItem(0)
                        }
                        key(overview) {
                            LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=scroll,
                                contentPadding=PaddingValues(16.dp,10.dp,16.dp,26.dp),
                                verticalArrangement=Arrangement.spacedBy(10.dp)) {
                                when(overview) {
                                    0 -> {
                                        val personal=draft.rules.count{it.family==SmartFamily.Personal}
                                        val builtin=draft.rules.filterNot{it.family==SmartFamily.Personal}
                                        if(draft.guardTurns!=0 || battle.fixedGuard)item("priority") {
                                            TextButton({overview=1},Modifier.guideTarget("守备优先")) {
                                                Text("守备优先 · "+if(draft.guardTurns!=0)draft.guardLabel() else "固定防御")
                                            }
                                        }
                                        item("filters") {
                                            Row(verticalAlignment=Alignment.CenterVertically) {
                                                Text(if(showAll)"全部规则" else "自定义 · $personal",Modifier.weight(1f),
                                                    style=MaterialTheme.typography.titleLarge,color=C.Ink)
                                                Button({editRule(-1,SmartRule(identity=actors.singleOrNull()?:0))},
                                                    modifier=Modifier.guideTarget("新建规则").heightIn(min=48.dp),
                                                    enabled=draft.rules.size<64) {
                                                    CruiseGlyph(CruiseIcon.Edit,C.OnPrimary,Modifier.size(17.dp))
                                                    Spacer(Modifier.width(7.dp));Text(if(draft.rules.size>=64)"已达上限" else "新建规则")
                                                }
                                            }
                                            Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.fillMaxWidth()) {
                                                TextButton({showAll=!showAll},Modifier.guideTarget("内置规则")) {
                                                    Text(if(showAll)"只看自定义" else "显示内置规则 · ${builtin.size}")
                                                }
                                                Spacer(Modifier.weight(1f))
                                                if(!layer && entryTitle!="全局规则" && entryTitle!="本队规则")Switch(draft.enabled,{ draft=draft.copy(enabled=it) },
                                                    Modifier.guideTarget("自动选招并开战").semantics{contentDescription="自动选招并开战"})
                                            }
                                            if(showAll) {
                                                HelmRail(listOf("通用","队伍","人格","完整顺序"),section,"规则分类") {
                                                    section=it;activeRule=null
                                                }
                                                if(section!=3) {
                                                    val matching=builtin.filter{HelmStudioModel.group(it.family)==section}
                                                    val current=matching.firstOrNull{it.family==activeRule}?:matching.firstOrNull()
                                                    FlowRow(Modifier.fillMaxWidth().padding(top=8.dp),
                                                        horizontalArrangement=Arrangement.spacedBy(7.dp),
                                                        verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                                        matching.forEach { rule->
                                                            val title=rule.family.title.removePrefix("通用 · ")
                                                            FilterChip(current===rule,{activeRule=rule.family},
                                                                label={ControlText(title)},
                                                                modifier=Modifier.guideTarget(rule.family.title),
                                                                leadingIcon={
                                                                    Box(Modifier.size(8.dp).clip(CircleShape)
                                                                        .background(if(rule.enabled)C.Accent else C.Line))
                                                                })
                                                        }
                                                    }
                                                    if(matching.isEmpty())Text("这里还没有规则。",color=C.Muted)
                                                }
                                            }
                                            if(!showAll && personal==0) Text(
                                                if (builtin.any{it.enabled})"还没有自定义规则，将按已启用的内置规则选招。"
                                                else "未配置规则时，沿用游戏选招。",
                                                color=C.Muted,style=MaterialTheme.typography.bodyMedium)
                                        }
                                        val inSection=builtin.filter{HelmStudioModel.group(it.family)==section}
                                        val focus=inSection.firstOrNull{it.family==activeRule}?:inSection.firstOrNull()
                                        draft.rules.forEachIndexed { i,r->
                                            if(if(showAll)section==3 || r===focus else r.family==SmartFamily.Personal)item("rule-$i") {
                                                SmartRuleCard(i,r,draft,book,actors,battle,::editRule) { draft=draft.copy(rules=it) }
                                            }
                                        }
                                        if(builtin.isEmpty() && draft.rules.size+standardRules.size<=64)item("restore") {
                                            OutlinedButton({
                                                draft=draft.copy(rules=draft.rules+standardRules)
                                                showAll=true
                                            },Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("添加内置规则")}
                                        }
                                    }
                                    3 -> item("boughs") {
                                        BoughSettings(draft.boughs,initiallyOpen=true){draft=draft.copy(boughs=it)}
                                    }
                                    1 -> {
                                        if(draft.guardTurns!=0 || battle.fixedGuard)item("priority") {
                                            SmartOverrideNotice(draft,battle) {
                                                draft=SmartRuleGuide.automatic(draft)
                                                battle=battle.copy(firstRoundDefense=false,soloDefenseTurns=0,requireEvade=false)
                                            }
                                        }
                                        item("plan"){CruisePanel {
                                            SectionTitle(CruiseIcon.Compass,"守备计划")
                                            GuardSchedule(draft,members){draft=it}
                                        }}
                                        if(draft.guardTurns==0 && !layer && !global)item("fixed") {
                                            CruisePanel {
                                                SectionTitle(CruiseIcon.Crew,"固定防御")
                                                CruiseDefenseOptions(battle,true){battle=it}
                                                if(battle.fixedGuard)Text("固定防御跳过选招和 E.G.O，关闭领航后仍生效。",
                                                    color=C.Muted,style=MaterialTheme.typography.bodyMedium)
                                            }
                                        }
                                    }
                                    else -> {
                                        if(!layer && entryTitle==null)item("scope"){
                                            CruisePanel {
                                                ScenePlans(draft,members){draft=it}
                                                DeckLine()
                                                FloorPlans(draft,members){draft=it}
                                            }
                                        }
                                        if(global&&manageRecognition)item("detect"){DeckGroup{
                                            DeckSwitch(CruiseIcon.Search,"单独领航时识别队伍",automatic,true){automatic=it}
                                        }}
                                        if(!layer && !global)item("speed"){DeckGroup {
                                            DeckSwitch(CruiseIcon.Energy,"长按加速 E.G.O 动画",battle.accelerateEgo,true) {
                                                battle=battle.copy(accelerateEgo=it)
                                            }
                                        }}
                                        if(!layer)item("catalog"){CruisePanel { RefreshIdentityIndex(skillBook){skillBook=it} }}
                                        if(!layer)item("exchange"){SmartRuleExchange(draft) {
                                            draft=it;showAll=false;overview=0;scope.launch{list.scrollToItem(0)}
                                        }}
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if(discard) BybusDialog({discard=false},title={Text("放弃未保存的修改？")},
            confirmButton={TextButton({discard=false;if(editing!=null)editing=null else close()}){Text("放弃修改",color=C.Error)}},
            dismissButton={TextButton({discard=false}){Text("继续编辑")}})
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun GuardSchedule(p:SmartPolicy,members:List<FormationMember>,change:(SmartPolicy)->Unit) {
    val modes=listOf(0,1,-1)
    CruiseSegments(listOf("智能选招","回合守备","全程守备"),modes.indexOf(p.guardTurns.coerceAtMost(1))) { index ->
        val mode=modes[index]
        change(p.copy(enabled=p.enabled || mode!=0,guardTurns=if(mode==1)p.guardTurns.takeIf{it>0}?:2 else mode,
            guardIdentity=if(mode==0)0 else p.guardIdentity,guardFirstTurn=if(mode==1)p.guardFirstTurn else 1,
            guardFloor=if(mode==0)0 else p.guardFloor,guardLastFloor=if(mode==0)0 else p.guardLastFloor,
            guardGift=if(mode==0)0 else p.guardGift,guardOpeningBattle=mode!=0&&p.guardOpeningBattle))
    }
    if(p.guardTurns==0) {
        Text("按实际出战、关卡和来袭逐槽选招。指定 E.G.O 优先于自动搭配。",color=C.Muted,style=MaterialTheme.typography.bodyMedium)
        return
    }
    if(p.guardTurns>0) {
        CountOption("起始回合",p.guardFirstTurn,1..30,true){
            change(p.copy(guardFirstTurn=it,guardTurns=maxOf(it,p.guardTurns)))}
        CountOption("结束回合",p.guardTurns,p.guardFirstTurn..30,true){change(p.copy(guardTurns=it))}
    }
    val ids=(members.map{it.identity}+p.guardIdentity).filter{it/100 in 101..112 && it%100>0}.distinct()
    Text("守备对象",Modifier.guideTarget("守备对象"),style=MaterialTheme.typography.labelLarge)
    LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
        item{FilterChip(p.guardIdentity==0,{change(p.copy(guardIdentity=0))},label={Text("全队")})}
        items(ids,key={it}){id->
            val chosen=p.guardIdentity==id
            Surface(onClick={change(p.copy(guardIdentity=if(chosen)0 else id))},shape=MaterialTheme.shapes.medium,
                color=if(chosen)C.AccentSoft else C.Background) {
                Column(Modifier.padding(6.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    TeamPortrait(id,Modifier.size(56.dp))
                    Text((if(chosen)"✓ " else "")+CruiseSinners.names[id/100-101],color=if(chosen)C.Accent else C.Ink,
                        style=MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
    ToggleOption("仅镜像迷宫首战",p.guardOpeningBattle,true){
        change(p.copy(guardOpeningBattle=it,guardFloor=0,guardLastFloor=0))}
    if(p.guardOpeningBattle) {
        Text("只在第一层的第一场战斗执行。前面的商店和非战斗事件不计。",color=C.Muted,style=MaterialTheme.typography.bodyMedium)
        if(p.guardTurns!=5||p.guardFirstTurn!=1) OutlinedButton({change(p.copy(guardTurns=5,guardFirstTurn=1))}){
            Text("设为首战前 5 回合")}
    } else ToggleOption("限定镜像迷宫楼层",p.guardFloor>0,true){
        change(p.copy(guardFloor=if(it)1 else 0,guardLastFloor=if(it)5 else 0))}
    if(p.guardFloor>0) {
        CountOption("起始楼层",p.guardFloor,1..15,true){change(p.copy(guardFloor=it,guardLastFloor=maxOf(it,p.guardLastFloor)))}
        CountOption("结束楼层",p.guardLastFloor,p.guardFloor..15,true){change(p.copy(guardLastFloor=it))}
    }
    val context=LocalContext.current.applicationContext
    var pick by remember { mutableStateOf(false) }
    val name by produceState("",p.guardGift) {
        value=if(p.guardGift==0)"" else withContext(Dispatchers.IO) {
            runCatching { CruiseGiftCatalog.load(context,CruiseGiftCatalog.saved(context),includeUnobserved=true)
                .firstOrNull{it.id==p.guardGift}?.name }.getOrNull().orEmpty()
        }
    }
    if(p.guardGift!=0) Text("触发饰品 · "+name.ifBlank{"#${p.guardGift}"},style=MaterialTheme.typography.bodyMedium)
    Row(verticalAlignment=Alignment.CenterVertically) {
        CruiseAction(if(p.guardGift==0)"指定触发饰品" else "更换饰品",
            CruiseIcon.Fusion,Modifier.weight(1f)){pick=true}
        if(p.guardGift!=0)TextButton({change(p.copy(guardGift=0))}){Text("移除")}
    }
    if(pick)CruiseGiftLockPicker(setOfNotNull(p.guardGift.takeIf{it>0}),{pick=false},trigger=true){
        change(p.copy(guardGift=it.singleOrNull()?:0));pick=false}
    CruiseCatalogStatus(p.guardLabel()+if(p.guardTurns>0||p.guardGift!=0||p.guardFloor>0)"，条件外恢复胜率或伤害选招。" else "。",false)
    Text("守备回合不放 E.G.O，其他人格照常攻击。"+if(p.guardIdentity!=0&&members.none{it.identity==p.guardIdentity})"当前队伍没有指定人格。" else "",
        color=C.Muted,style=MaterialTheme.typography.bodyMedium)
}

internal fun ruleSummary(r:SmartRule)=buildList {
    if(r.family!=SmartFamily.Personal)add("已微调")
    if(r.missing>0)add(SmartRuleGuide.condition(r))
    if(r.soloUnstable)add("单人可不稳定超频")
    if(r.specificSkill!=0)add("手牌出现时使用 · "+(SmartSkillBook.current.skills[r.specificSkill]?.label?:"指定招式"))
    if(r.guardOn!=0)add((if(r.guardIfInHand)"当前槽有" else "选中")+
        (SmartRuleGuide.skills.getOrNull(r.guardOn)?:SmartSkillBook.current.skills[r.guardOn]?.label?:"指定招式")+"转守备")
    if(r.venue!=SmartVenue.Any)add(r.venue.title)
    if(r.atLeast>0)add("指定阵容 ≥ ${r.atLeast} 人")
    if(r.from!=1||r.to!=99)add("第 ${r.from}–${r.to} 回合")
    when(r.family) {
        SmartFamily.Allies->add("联携拼点 ≥ ${r.threshold}%")
        SmartFamily.Middle->add("共鸣 ≥ ${r.threshold} · 反击 ≤ ${r.limit}")
        SmartFamily.Response->add(if(r.cover)"援护胜率 ≥ ${r.threshold}%" else "只处理自身来招")
        SmartFamily.Rabbit->add("空洞 ≤ ${r.limit} 次 · 理智 ≥ ${r.threshold}")
        SmartFamily.Clash,SmartFamily.Index->add("胜率 ≥ ${r.threshold}%")
        else->if(r.family!=SmartFamily.Personal)add(r.move.title)
    }
    if(r.threat!=SmartThreat.Any)add(r.threat.title)
    if(r.wave!=SmartWave.Any)add(r.wave.title)
    if(r.targetEffect.isNotEmpty())add("目标状态已限定")
    if(r.move==SmartMove.Affinity)add(smartColors[r.color])
    if(r.target!=SmartTarget.Game||isEmpty())add(r.target.title)
}.joinToString("  ·  ")

@Composable internal fun SmartRuleForm(r:SmartRule,members:List<FormationMember>,fixedGuard:Boolean,
                                      book:SmartSkillBook.Book,scope:SmartVenue?,update:(SmartRule)->Unit) {
    val actors=remember(members){SmartRuleGuide.actors(members)}
    var section by remember {mutableStateOf("")}
    fun toggle(key:String){section=if(section==key)"" else key}
    val list=rememberLazyListState()
    val step=com.example.limbuszhcn.guideStep("rule")
    LaunchedEffect(step){
        if(step in 0..1)list.scrollToItem(if(step==0)0 else
            if(r.family==SmartFamily.Personal || r.family==SmartFamily.Rabbit)1 else 2)
    }
    LazyColumn(state=list,contentPadding=PaddingValues(16.dp,10.dp,16.dp,24.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        if(r.family==SmartFamily.Personal)item("sentence") {
            DeckGroup {
                RuleActor(r,actors,book,update)
                if(!HelmStudioModel.includes(scope,r.venue)){
                    Text("这条规则限于${r.venue.title}，在${scope?.title}不会触发。",color=C.Error)
                    TextButton({update(r.copy(venue=SmartVenue.Any))}){Text("改为适用当前场景")}
                }
                DeckLine()
                Text(SmartRuleGuide.sentence(r,book),style=MaterialTheme.typography.bodyLarge,
                    color=if(SmartRuleGuide.contradictory(r))C.Error else C.Accent,modifier=Modifier.padding(vertical=12.dp))
                if(!r.enabled)Text("规则已停用",color=C.Muted,style=MaterialTheme.typography.bodyMedium)
            }
        }
        val rabbit=r.family==SmartFamily.Rabbit
        val joint=r.family==SmartFamily.Allies
        if(r.family!=SmartFamily.Personal)item{CruisePanel {
            Text(r.family.title,style=MaterialTheme.typography.titleMedium)
            Text(r.family.tip,color=C.Muted)
            when(r.family) {
                SmartFamily.Allies->{
                    ToggleOption("事务所联携",r.offices,true){update(r.copy(offices=it))}
                    ToggleOption("红派与黑派",r.houses,true){update(r.copy(houses=it))}
                    ToggleOption("其他阵营共鸣与支援",r.resonance,true){update(r.copy(resonance=it))}
                    ToggleOption("同目标状态接力",r.relay,true){update(r.copy(relay=it))}
                    ToggleOption("人格启动与守备转技",r.techniques,true){update(r.copy(techniques=it))}
                    if(r.techniques&&r.resonance)
                        ToggleOption("有后备时允许主动换下",r.retreat,true){update(r.copy(retreat=it))}
                    ToggleOption("保留破裂与沉沦层数",r.conserveStacks,true){update(r.copy(conserveStacks=it))}
                    ToggleOption("避开沉沦泛滥",r.avoidSurge,true){update(r.copy(avoidSurge=it))}
                    ToggleOption("避开震颤引爆",r.avoidExplosion,true){update(r.copy(avoidExplosion=it))}
                    CountOption("换牌胜率下限 %",r.threshold,0..100,true){update(r.copy(threshold=it))}
                }
                SmartFamily.Response->{
                    ToggleOption("识别映射战斗机制",r.raidMechanics,true){update(r.copy(raidMechanics=it))}
                    ToggleOption("映射危急时用恢复 E.G.O",r.recoveryEgo,true){update(r.copy(recoveryEgo=it))}
                    Text("少人连闪",style=MaterialTheme.typography.titleSmall)
                    com.example.limbuszhcn.SourceTabs(listOf(0,1,2,3),r.smallEvade,
                        {listOf("关闭","单人","≤2人","≤3人")[it]},"连闪人数",{update(r.copy(smallEvade=it))})
                    if(r.smallEvade>0)ToggleOption("首回合优先闪避",r.evadeOpening,true){update(r.copy(evadeOpening=it))}
                    ToggleOption("集中战斗替队友接招",r.cover,true){update(r.copy(cover=it))}
                    if(r.cover)CountOption("接招胜率下限 %",r.threshold,0..100,true){update(r.copy(threshold=it))}
                    Text("只分配空闲且速度更快的行动槽。实际效果还会受被动和关卡机制影响。",color=C.Muted)
                }
                SmartFamily.Rabbit->{
                    ToggleOption("迷宫单通稳定超频",r.soloBurst,true){update(r.copy(soloBurst=it,soloUnstable=it&&r.soloUnstable))}
                    ToggleOption("单人允许不稳定超频",r.soloUnstable,r.soloBurst){update(r.copy(soloUnstable=it))}
                    Text("空洞优先稳定超频。场上有其他友军或助战时禁用单人超频。不稳定超频会透支罪孽资源。",color=C.Muted)
                    ToggleOption("普通战自动单通",r.rabbitSprint,r.soloBurst){update(r.copy(rabbitSprint=it))}
                    Text("仅迷宫。卯魁首先发、空洞已装备且状态充足时单人出战。首领、异常节点或资源不足时使用原阵容。",color=C.Muted)
                    CountOption("空洞最多使用",r.limit,1..12,true){update(r.copy(limit=it))}
                    CountOption("释放后保留理智",r.threshold,0..45,true){update(r.copy(threshold=it))}
                }
                SmartFamily.Middle->{
                    CountOption("完全共鸣点数",r.threshold,3..12,true){update(r.copy(threshold=it))}
                    CountOption("每人反击槽上限",r.limit,1..12,true){update(r.copy(limit=it))}
                }
                SmartFamily.Index,SmartFamily.Clash->{
                    if(r.family==SmartFamily.Index)ToggleOption("优先解放技能",r.release,true){update(r.copy(release=it))}
                    CountOption("拼点胜率门槛 %",r.threshold,0..100,true){update(r.copy(threshold=it))}
                }
                SmartFamily.Spider->{
                    if(r.move==SmartMove.Adaptive) {
                        ToggleOption("普通镜牢自动变招",r.spiderVideo,true){update(r.copy(spiderVideo=it))}
                        if(r.spiderVideo)Text("根据存活队友和行动槽切换守备与攻击。第二层遇到地狱鸡时按手牌选招，关底集火鸡爸。",color=C.Muted)
                    }
                    Text("断缘设为 0 层时，开局即可使用。",style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                    CountOption("断缘下限",r.threshold,0..maxOf(4,r.threshold),true){update(r.copy(threshold=it))}
                    CountOption("每回合残像步",r.limit.coerceAtMost(2),1..2,true){update(r.copy(limit=it))}
                }
                SmartFamily.Solo->{
                    if(fixedGuard)Text("开局由固定防御统一安排。",color=C.Accent)
                    else CountOption("开局闪避回合",r.threshold,0..12,true){update(r.copy(threshold=it))}
                    ToggleOption("单人允许不稳定超频",r.soloUnstable,true){update(r.copy(soloUnstable=it))}
                    if(r.soloUnstable) {
                        CountOption("每场最多超频",r.limit,1..12,true){update(r.copy(limit=it))}
                        Text("从已装备的 E.G.O 中择优，稳定优先。保留闪避和空间斩·残，释放后理智至少为 0。不稳定超频可透支资源。",color=C.Muted)
                    }
                }
                SmartFamily.Hunt->CountOption("乘骑后理智至少",r.threshold,0..45,true){update(r.copy(threshold=it))}
                else->Unit
            }
        }}
        if(!rabbit && r.family!=SmartFamily.Personal)item("actor") {
            DeckGroup {RuleActor(r,actors,book,update)}
        }
        item("when"){Column(Modifier.fillMaxWidth().guideTarget("回合").padding(horizontal=4.dp),
            verticalArrangement=Arrangement.spacedBy(8.dp)) {RuleWhen(r,update)}}
        if(!joint&&!rabbit)item("then"){Column(Modifier.fillMaxWidth().guideTarget("执行动作").padding(horizontal=4.dp),
            verticalArrangement=Arrangement.spacedBy(8.dp)) {RuleThen(r,book,update)}}
        item("advanced") {
            val parts=buildList {
                add("scene" to "关卡与敌人")
                add("lineup" to "阵容与槽位")
                if(!rabbit) { add("resources" to "罪孽与数值");add("status" to "自身状态") }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal=3.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                val configured=r.venue!=SmartVenue.Any || r.encounter!=CruiseEgoEncounter.Any ||
                    r.wave!=SmartWave.Any || r.threat!=SmartThreat.Any || r.targetEffect.isNotEmpty() ||
                    r.slot!=0 || r.solo || r.lineup.isNotEmpty() || r.need>0 || r.color>0 ||
                    r.minSanity!= -45 || r.maxSanity!=45 || r.hpAtMost!=100 || r.effect.isNotEmpty()
                Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text("进阶条件",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                    TextButton({toggle(if(section.isEmpty())"scene" else section)},Modifier.guideTarget("进阶条件")) {
                        Text(if(section.isNotEmpty())"收起" else if(configured)"已设置 · 查看" else "添加条件")
                    }
                }
                if(section.isNotEmpty()) HelmRail(parts.map{it.second},parts.indexOfFirst{it.first==section},"条件分类"){
                    section=parts[it].first
                }
            }
        }
        if(section=="scene")item("scene"){DeckGroup {
            DeckRow(CruiseIcon.Maze,"关卡与敌人",listOfNotNull(
                r.venue.title.takeIf{r.venue!=SmartVenue.Any},
                r.encounter.title.takeIf{r.encounter!=CruiseEgoEncounter.Any},
                r.wave.title.takeIf{r.wave!=SmartWave.Any},
                r.threat.title.takeIf{r.threat!=SmartThreat.Any},
                "目标状态".takeIf{r.targetEffect.isNotBlank()}
            ).joinToString(" · ").ifEmpty{"不限"},expanded=section=="scene"){toggle("scene")}
            DeckDetail(section=="scene") {
                BattleConditions(r,scope,book,update)
            }
        }}
        val pool=(actors+r.lineup).filter{CruiseSinners.index(it)!=null}.distinct()
        if(section=="lineup")item("lineup"){DeckGroup {
            DeckRow(CruiseIcon.Crew,"阵容与行动槽",listOfNotNull(
                "单通".takeIf{r.solo},"至少 ${r.atLeast} 人".takeIf{r.atLeast>0},"第 ${r.slot} 槽".takeIf{r.slot>0}
            ).joinToString(" · ").ifEmpty{"不限"},expanded=section=="lineup"){toggle("lineup")}
            DeckDetail(section=="lineup"){
                if(!joint)ToggleOption("只在单通时触发",r.solo,true){update(r.copy(solo=it))}
                if(!rabbit)CountOption("行动槽（0 全部）",r.slot,0..12,true){update(r.copy(slot=it))}
                if(pool.isNotEmpty())Text("上场组合",style=MaterialTheme.typography.titleSmall)
                LazyRow(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    items(pool){id->
                        val chosen=id in r.lineup
                        Column(horizontalAlignment=Alignment.CenterHorizontally,modifier=Modifier.rowPress(enabled=chosen||r.lineup.size<12){
                            val next=if(chosen)r.lineup-id else r.lineup+id
                            val n=next.distinctBy{it/100}.size
                            update(r.copy(lineup=next,atLeast=if(n==0)0 else r.atLeast.coerceIn(1,n)))
                        }) {
                            TeamPortrait(id,Modifier.size(64.dp))
                            Text((if(chosen)"✓ " else "")+CruiseSinners.names[id/100-101],
                                color=if(chosen)C.Accent else C.Ink)
                        }
                    }
                }
                if(r.atLeast>0)CountOption("至少同时上场",r.atLeast,1..r.lineup.distinctBy{it/100}.size,true){
                    update(r.copy(atLeast=it))
                }
            }
        }}
        if(!rabbit && section=="resources")item("resources"){DeckGroup {
            val limited=r.need>0 || r.minSanity!= -45 || r.maxSanity!=45 || r.hpAtMost<100
            DeckRow(CruiseIcon.Energy,"罪孽、理智与生命",if(limited)"已设置" else "不限",expanded=section=="resources"){toggle("resources")}
            DeckDetail(section=="resources"){
                val required=r.move==SmartMove.Affinity
                val offset=if(required)1 else 0
                ChoiceChips("罪孽",smartColors.drop(offset),r.color-offset) {
                    update(r.copy(color=it+offset,need=if(it+offset==0)0 else r.need))
                }
                if(r.color!=0)CountOption("全队槽位下限",r.need,0..12,true){update(r.copy(need=it))}
                Text("理智 ${r.minSanity} 至 ${r.maxSanity}")
                RangeSlider(value=r.minSanity.toFloat()..r.maxSanity.toFloat(),onValueChange={
                    update(r.copy(minSanity=it.start.toInt(),maxSanity=it.endInclusive.toInt()))
                },valueRange=-45f..45f,steps=89)
                Text("生命不高于 ${r.hpAtMost}%")
                Slider(r.hpAtMost.toFloat(),{update(r.copy(hpAtMost=it.toInt()))},valueRange=1f..100f,steps=98)
            }
        }}
        if(!rabbit && section=="status")item("status"){DeckGroup {
            DeckRow(CruiseIcon.Signal,"自身状态",if(r.effect.isEmpty())"不限" else SmartStatusIndex.label(r,book.statuses),
                expanded=section=="status"){toggle("status")}
            DeckDetail(section=="status"){
                SmartStatusField(r,book.statuses,update)
                if(r.effect.isNotEmpty()){
                    NumberOption("强度至少",r.minStacks,0..999,true){update(r.copy(minStacks=it))}
                    NumberOption("层数至少",r.minCount,0..999,true){update(r.copy(minCount=it))}
                }
            }
        }}
    }
}
