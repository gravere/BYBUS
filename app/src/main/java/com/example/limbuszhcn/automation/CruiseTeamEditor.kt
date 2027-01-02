package com.example.limbuszhcn.automation

import com.example.limbuszhcn.guideTarget

import com.example.limbuszhcn.ui.theme.rowPress
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.example.limbuszhcn.BybusDialog
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.limbuszhcn.DetailDisclosure
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import org.json.JSONArray
import org.json.JSONObject

// Retain one draft across Activity recreation. Never serialize a team or a plan into
// savedInstanceState: an imported strategy can exceed Android's transaction limit.
internal class CruiseTeamEdits : androidx.lifecycle.ViewModel() {
    var current by mutableStateOf<CruiseTeamDraft?>(null)
        private set
    fun open(profile:AutomationProfile, plan:CruisePlanSettings) {
        if (current == null) current = CruiseTeamDraft(profile,plan)
    }
    fun close(draft:CruiseTeamDraft) {
        if(current === draft) current = null
    }
}

internal class CruiseTeamDraft(val profile:AutomationProfile, private val initial:CruisePlanSettings) {
    private val original = CruiseTeams.resolve(profile)
    val startingCode=CruiseTeams.displayCode(original)
    val creating=profile.id.startsWith(CruiseLoadouts.NEW)
    var page by mutableIntStateOf(0)
    var openEgo by mutableStateOf(false)
    private val originalParts = FormationNameCatalog.parts(profile.configuration.optJSONArray("_pendingGameNameParts")
        ?:profile.configuration.optJSONArray("_gameNameParts"))
    private val originalOrder: List<Int> = CruiseSinners.order(original)
        ?: CruiseTeamChanges.known(CruiseTeams.displayCode(original))?.active?.sortedBy{it.order}?.map{it.sinner-1}.orEmpty()
    val remark = mutableStateOf(profile.remark)
    val team = mutableStateOf(original)
    val nameParts = mutableStateOf(originalParts)
    val plan = mutableStateOf(initial)
    val order = mutableStateOf(originalOrder)
    val error = mutableStateOf<String?>(null)
    val mirrorPage = mutableStateOf<MirrorPage?>(null)
    // A save can run from a header composed before the last picker closed.
    // Read the current draft here; never rebuild a code from a rendered portrait list.
    fun savedTeam():JSONObject {
        val current=team.value
        val selected=order.value.toList()
        val result=CruiseTeams.writeOptions(CruiseSinners.set(current,selected),plan.value)
        val code=CruiseTeams.displayCode(current)
        // Order is part of the native formation code even when all equipment is unchanged.
        // Clearing a local deployment constraint must not empty a game formation.
        if(creating || code!=startingCode || (selected.isNotEmpty() && selected!=originalOrder && code.isNotBlank())) {
            val roster=requireNotNull(CruiseTeamChanges.known(code)){"请先同步完整编队"}
            val staged=if(selected.isEmpty())roster else roster.copy(members=roster.members.map { m->
                m.copy(order=selected.indexOf(m.sinner-1)+1)
            })
            require(staged.usable){"出战列表有未配置的人格"}
            result.remove("_requestedCode")
            result.put("team_code",FormationCode.write(staged)).put("use_team_code",true)
        }
        return result
    }
    fun changed() = remark.value != profile.remark || nameParts.value != originalParts ||
        order.value != originalOrder || plan.value != initial ||
        (team.value !== original && team.value.toString() != original.toString())
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun CruiseTeamEditor(draft:CruiseTeamDraft,busy:Boolean,
    onDismiss:()->Unit,catalog:FormationNameCatalog?=null,onSave:(String,JSONObject,CruisePlanSettings)->Unit) {
    val profile=draft.profile
    val name=profile.name
    var remark by draft.remark
    var team by draft.team
    var nameParts by draft.nameParts
    var plan by draft.plan
    var order by draft.order
    var sorting by remember(draft){mutableStateOf(false)}
    var error by draft.error
    var mirrorPage by draft.mirrorPage
    var pickingBench by remember(draft){mutableStateOf(false)}
    var discarding by remember(draft){mutableStateOf(false)}
    fun back() {
        if(!busy) { if(draft.changed()) discarding=true else onDismiss() }
    }
    val context=androidx.compose.ui.platform.LocalContext.current
    var gear by remember { mutableStateOf<GearCatalogue?>(null) }
    var editingSinner by remember { mutableIntStateOf(0) }
    LaunchedEffect(draft) {
        runCatching {kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){GearCatalogue.load(context.applicationContext)}}
            .onSuccess {gear=it}.onFailure {error="未能读取人格与 E.G.O 目录"}
    }
    val formation=remember(team){CruiseTeamChanges.known(CruiseTeams.displayCode(team))}
    val identities=remember(team){
        (FormationCode.read(CruiseTeams.displayCode(team)) as? FormationRead.Known)?.formation?.members
            ?.map{it.identity}?.associateBy{CruiseSinners.index(it)}.orEmpty()
    }
    fun put(key:String,value:Any){team=JSONObject(team.toString()).put(key,value)}
    fun save() {
        runCatching {
            val final=draft.savedTeam()
            // Keep the explicit empty value so Store.update can clear a prior remark.
            final.put(CruiseTeamLabels.KEY,CruiseTeamLabels.normalize(remark))
            if(nameParts!=FormationNameCatalog.parts(profile.configuration.optJSONArray("_gameNameParts"))) {
                requireNotNull(catalog){"请先同步游戏名称词条"}.validate(nameParts)
                final.put("_pendingGameNameParts",FormationNameCatalog.json(nameParts))
                    .put("_pendingNameDisplay",catalog.display(nameParts))
            } else {final.remove("_pendingGameNameParts");final.remove("_pendingNameDisplay")}
            CruiseSinners.order(final)
            CruiseBench.validate(final)
            onSave(name,final,plan)
        }.onFailure{error=it.message?:"无法保存配置"}
    }
    CruiseFullScreenDialog(::back) {
        Surface(Modifier.fillMaxSize(),color=C.Background,contentColor=C.Ink) {
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding(),contentAlignment=Alignment.TopCenter) {
                val usableWidth=minOf(maxWidth,1040.dp)/androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
                val columns=when {
                    usableWidth>=810.dp -> 6
                    usableWidth>=490.dp -> 4
                    usableWidth>=300.dp -> 3
                    else -> 2
                }
                Column(Modifier.fillMaxHeight().widthIn(max=1040.dp).fillMaxWidth()) {
                    Box(Modifier.padding(horizontal=20.dp)){CruiseHeader(if(draft.creating)"新建队伍" else "队伍配置",::back,
                        when(draft.page){1->"mirror";2->"team-helm";3->"opening";else->"team-edit"}){
                        FilledTonalButton(::save,Modifier.guideTarget("保存"),enabled=!busy){Text("保存")}
                    }}
                    Box(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=6.dp)) {
                        DeckTabs(listOf("阵容","迷宫","战斗","奖励"),draft.page){draft.page=it}
                    }
                    error?.let{Text(it,Modifier.padding(horizontal=24.dp),color=C.Error,style=MaterialTheme.typography.bodyMedium)}
                    val listState=androidx.compose.foundation.lazy.rememberLazyListState()
                    LaunchedEffect(draft.page){listState.scrollToItem(0)}
                    LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=listState,contentPadding=PaddingValues(20.dp,12.dp,20.dp,28.dp),
                        verticalArrangement=Arrangement.spacedBy(16.dp)) {
                        if(draft.page==0) {
                        item("name"){DeckGroup {
                            if(draft.creating) {
                                CruiseRemarkField(remark,"本地队伍名"){remark=it}
                                Text("先保存在本机。同步此队或使用它巡航时，会核对游戏空栏。",style=MaterialTheme.typography.bodyMedium,
                                    color=C.Muted,modifier=Modifier.padding(vertical=8.dp))
                            }
                            DetailDisclosure(if(draft.creating)"游戏编队名称" else "备注与游戏名称") {
                                if(!draft.creating)CruiseRemarkField(remark){remark=it}
                                CruiseNameChoices(catalog,nameParts){nameParts=it}
                            }
                        }}
                        item("crew-title"){Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                            Text(if(order.isEmpty())"点头像选人" else "已选 ${order.size} 人",Modifier.weight(1f),
                                style=MaterialTheme.typography.titleMedium)
                            TextButton({sorting=true},enabled=!busy && order.size>1){Text("排序",Modifier.guideTarget("排序"))}
                            TextButton({order=emptyList()},enabled=!busy && order.isNotEmpty()){Text("重选")}
                        }}
                        (0..11).toList().chunked(columns).forEach {row->item("sinners-${row.first()}") {
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                row.forEach { i->
                                    val rank=order.indexOf(i)+1
                                    val id=identities[i]?:((101+i)*100+1)
                                    val sinner=CruiseSinners.names[i]
                                    Surface(Modifier.weight(1f),shape=RoundedCornerShape(16.dp),color=if(rank>0)C.AccentSoft else C.Panel,
                                        border=if(rank>0)BorderStroke(1.5.dp,C.Accent)else null) {
                                        Column(Modifier.padding(6.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                                            Column(Modifier.fillMaxWidth().semantics{
                                                stateDescription=if(rank>0)"第 $rank 位" else "未选择"
                                            }.rowPress(enabled=!busy,role=androidx.compose.ui.semantics.Role.Checkbox,
                                                checked=rank>0,onClickLabel=if(rank>0)"移出阵容" else "加入阵容"){
                                                order=if(i in order)order-i else order+i
                                            },horizontalAlignment=Alignment.CenterHorizontally,
                                                verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                                Box(Modifier.fillMaxWidth().heightIn(max=164.dp).aspectRatio(1.12f)) {
                                                    TeamPortrait(id,Modifier.fillMaxSize(),trainingOverlay=false,detail=true)
                                                    if(rank>0)Surface(Modifier.align(Alignment.TopEnd).padding(4.dp),color=C.Accent,border=BorderStroke(1.dp,C.Panel),
                                                        shape=androidx.compose.foundation.shape.CircleShape) {
                                                        Text(rank.toString(),Modifier.padding(horizontal=7.dp,vertical=2.dp),
                                                            color=C.OnPrimary,style=MaterialTheme.typography.titleSmall)
                                                    }
                                                }
                                                Text(sinner,Modifier.fillMaxWidth(),textAlign=TextAlign.Center,style=MaterialTheme.typography.titleSmall)
                                                Text(gear?.title(id)?:"…",Modifier.fillMaxWidth(),
                                                    style=MaterialTheme.typography.bodyMedium,color=C.Muted,minLines=2,maxLines=2,
                                                    overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,textAlign=TextAlign.Center)
                                                if(LocalCruiseInventory.current!=null)CruisePersonalityPoints(id,portraitHasBadge=false)
                                            }
                                            TextButton({editingSinner=i+1},
                                                modifier=Modifier.fillMaxWidth().heightIn(min=48.dp).semantics{contentDescription="修改$sinner"},
                                                enabled=!busy&&formation!=null&&gear!=null,contentPadding=PaddingValues(2.dp)) {
                                                Text("修改",style=MaterialTheme.typography.labelLarge)
                                            }
                                        }
                                    }
                                }
                            }
                        }}
                        item("bench"){
                            CruiseBenchPanel(team,order){pickingBench=true}
                        }
                        }
                        if(draft.page==1)item("starlight"){CruiseStarlightSummary(plan.strategy)}
                        if(draft.page==1)item("strategy"){CruisePanel {
                            SectionTitle(CruiseIcon.Maze,"路线与饰品")
                            MirrorStrategyOptions(plan.strategy,true,identities.values.filter{it>0},{mirrorPage=MirrorPage.Events}){plan=plan.copy(strategy=it)}
                            MirrorPickOptions(plan.strategy,true,CruiseFloorThemes.maximum(plan.hard),
                                CruiseTeamChoices.skippedShops(team),{mirrorPage=MirrorPage.Shop}){plan=plan.copy(strategy=it)}
                            FilledTonalButton({mirrorPage=MirrorPage.Packs},Modifier.fillMaxWidth()) {
                                Text("逐层卡包与通用备选",style=MaterialTheme.typography.bodyMedium)
                            }
                        }}
                        if(draft.page==2)item("battle"){Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                            val inactive=plan.battleOptions.egoRules.count {rule->
                                formation?.members?.none{it.identity==rule.identity && rule.ego in it.egos}==true
                            }
                            if(inactive>0)Text("$inactive 条规则所需的人格或 E.G.O 未装备。规则保留，换回后生效。",color=C.Muted)
                            TeamHelmEditor(plan.battleOptions,
                                (FormationCode.read(CruiseTeams.displayCode(team)) as? FormationRead.Known)?.formation?.members.orEmpty(),
                                remember(profile){CruiseTeams.importedHelm(profile)},draft.openEgo,{draft.openEgo=false}){plan=plan.copy(battleOptions=it)}
                        }}
                        if(draft.page==3)item("opening"){CruisePanel {
                            SectionTitle(CruiseIcon.Rewards,"开局与奖励")
                            ToggleOption("自定义开局饰品",team.optBoolean("opening_items"),true){put("opening_items",it)}
                            if(team.optBoolean("opening_items")) {
                                ChoiceChips("开局体系",MirrorSystem.entries.filter{it!=MirrorSystem.Any}.map{it.title},
                                    MirrorSystem.entries.filter{it!=MirrorSystem.Any}.indexOfFirst{it.aalc==team.optInt("opening_items_system")}) {
                                    put("opening_items_system",MirrorSystem.entries.filter{it!=MirrorSystem.Any}[it].aalc)
                                }
                                ChoiceChips("选择优先级",listOf("1→2→3","1→3→2","2→1→3","2→3→1","3→1→2","3→2→1"),team.optInt("opening_items_select")){put("opening_items_select",it)}
                            }
                            ToggleOption("自定义战斗奖励",team.optBoolean("reward_cards"),true){put("reward_cards",it)}
                            if(team.optBoolean("reward_cards"))ChoiceChips("优先获取",listOf("星光 → 饰品 → 费用","星光 → 费用 → 饰品","费用 → 饰品 → 星光","饰品 → 费用 → 星光"),team.optInt("reward_cards_select")){put("reward_cards_select",it)}
                        }}

                    }
                }
            }
        }
    }
    if(sorting)OrderSheet(order,{sorting=false}) { reordered->order=reordered;sorting=false }
    if(editingSinner in 1..12 && gear!=null && formation!=null) {
        val book=requireNotNull(gear)
        CruiseGearPicker(formation.members[editingSinner-1],book,{editingSinner=0}) { member->
            runCatching { CruiseLoadouts.equip(team,member,book) }.onSuccess {
                team=it;error=null;editingSinner=0
            }.onFailure {error=it.message;editingSinner=0}
        }
    }
    if(pickingBench) {
        CruiseBenchPicker(team,order,false,{pickingBench=false}) {pool->
            team=CruiseBench.withPool(CruiseSinners.set(team,order),pool)
            error=null;pickingBench=false
        }
    }
    if(discarding) BybusDialog(onDismissRequest={discarding=false},
        title={Text("放弃本次修改？")},
        confirmButton={TextButton(onDismiss,enabled=!busy){Text("放弃修改",color=C.Error)}},
        dismissButton={TextButton({discarding=false}){Text("继续编辑")}})
    MirrorEditorPage(mirrorPage,plan,CruiseTeamChoices.skippedShops(team),{mirrorPage=null},
        {skips->put("ignore_shop",JSONArray((1..15).map{if(it in skips)1 else 0}))}){plan=it}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun ChoiceChips(title:String,choices:List<String>,value:Int,change:(Int)->Unit) {
    Text(title,modifier=Modifier.guideTarget(title),style=MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){choices.forEachIndexed{i,label->FilterChip(value==i,{change(i)},label={Text(label)})}}
}

@Composable internal fun OrderSheet(current:List<Int>,dismiss:()->Unit,save:(List<Int>)->Unit) {
    var next by remember(current){mutableStateOf(current)}
    CruiseFullScreenDialog(dismiss) {
        Surface(Modifier.fillMaxSize(),color=C.Background,contentColor=C.Ink) {
            Box(Modifier.fillMaxSize().safeDrawingPadding(),contentAlignment=Alignment.TopCenter) {
                Column(Modifier.widthIn(max=540.dp).fillMaxSize().padding(horizontal=18.dp)) {
                    CruiseHeader("出战顺序",dismiss){TextButton({save(next)},Modifier.guideTarget("完成")){Text("完成")}}
                    LazyColumn(Modifier.fillMaxWidth()) {
                        items(next.size,key={next[it]}){index->
                            val name=CruiseSinners.names[next[index]]
                            Row(Modifier.fillMaxWidth().then(if(index==0)Modifier.guideTarget("队首") else Modifier)
                                .heightIn(min=60.dp),verticalAlignment=Alignment.CenterVertically) {
                                Text((index+1).toString(),Modifier.width(34.dp),color=C.Accent,style=MaterialTheme.typography.titleMedium)
                                Text(name,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                                TextButton({next=CruiseLoadouts.move(next,index,index-1)},enabled=index>0,
                                    modifier=Modifier.semantics{contentDescription="${name}提前"}){Text("提前",Modifier.guideTarget("提前"))}
                                TextButton({next=CruiseLoadouts.move(next,index,index+1)},enabled=index<next.lastIndex,
                                    modifier=Modifier.then(if(index==0)Modifier.guideTarget("后移首位")else Modifier).semantics{contentDescription="${name}后移"}){Text("后移",Modifier.guideTarget("后移"))}
                            }
                            HorizontalDivider(color=C.Line)
                        }
                    }
                }
            }
        }
    }
}
