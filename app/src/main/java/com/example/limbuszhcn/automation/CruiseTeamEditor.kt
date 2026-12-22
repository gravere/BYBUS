package com.example.limbuszhcn.automation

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
    private val originalParts = FormationNameCatalog.parts(profile.configuration.optJSONArray("_pendingGameNameParts")
        ?:profile.configuration.optJSONArray("_gameNameParts"))
    private val originalOrder: List<Int> = CruiseSinners.order(original)
        ?: CruiseTeamChanges.known(CruiseTeams.displayCode(original))?.active?.sortedBy{it.order}?.map{it.sinner-1}.orEmpty()
    val remark = mutableStateOf(profile.remark)
    val team = mutableStateOf(original)
    val nameParts = mutableStateOf(originalParts)
    val plan = mutableStateOf(initial)
    val order = mutableStateOf(originalOrder)
    val picked = mutableIntStateOf(-1)
    val error = mutableStateOf<String?>(null)
    val mirrorPage = mutableStateOf<MirrorPage?>(null)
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
    var picked by draft.picked
    var error by draft.error
    var mirrorPage by draft.mirrorPage
    var pickingBench by remember(draft){mutableStateOf(false)}
    var discarding by remember(draft){mutableStateOf(false)}
    fun back() {
        if(!busy) { if(draft.changed()) discarding=true else onDismiss() }
    }
    val identities=remember(profile.id){
        (FormationCode.read(CruiseTeams.displayCode(team)) as? FormationRead.Known)?.formation?.members
            ?.map{it.identity}?.associateBy{CruiseSinners.index(it)}.orEmpty()
    }
    fun put(key:String,value:Any){team=JSONObject(team.toString()).put(key,value)}
    fun save() {
        runCatching {
            val final=CruiseTeams.writeOptions(CruiseSinners.set(team,order),plan)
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
                val columns=if(maxWidth>=840.dp)6 else if(maxWidth>=520.dp)4 else 3
                Column(Modifier.fillMaxHeight().widthIn(max=1040.dp).fillMaxWidth()) {
                    Box(Modifier.padding(horizontal=20.dp)){CruiseHeader("队伍配置",::back){
                        FilledTonalButton(::save,enabled=!busy){Text("保存")}
                    }}
                    error?.let{Text(it,Modifier.padding(horizontal=24.dp),color=C.Error,style=MaterialTheme.typography.bodyMedium)}
                    LazyColumn(Modifier.weight(1f).fillMaxWidth(),contentPadding=PaddingValues(20.dp,12.dp,20.dp,28.dp),
                        verticalArrangement=Arrangement.spacedBy(16.dp)) {
                        item("name"){CruisePanel {
                            CruiseRemarkField(remark){remark=it}
                            CruiseNameChoices(catalog,nameParts){nameParts=it}
                        }}
                        item("crew-title"){Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)){SectionTitle(CruiseIcon.Crew,"参战罪人")
                                Text(if(order.isEmpty())"沿用编队码或当前游戏编队" else "已选 ${order.size} 人 · 按角标顺序上场",style=MaterialTheme.typography.labelMedium,color=C.Muted)}
                            TextButton({order=emptyList();picked=-1}){Text("重选")}
                        }}
                        item("starlight"){CruiseStarlightSummary(plan.strategy)}
                        (0..11).toList().chunked(columns).forEach {row->item("sinners-${row.first()}") {
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                row.forEach {i->val rank=order.indexOf(i)+1
                                    Surface(Modifier.weight(1f),shape=RoundedCornerShape(18.dp),color=if(rank>0)C.AccentSoft else C.Panel,
                                        border=BorderStroke(if(rank>0)2.dp else 1.dp,if(rank>0)C.Accent else C.Line)) {
                                        Column(Modifier.rowPress{order=if(i in order)order-i else order+i;picked=i}.padding(7.dp),
                                            verticalArrangement=Arrangement.spacedBy(6.dp)) {
                                            Box(Modifier.fillMaxWidth().heightIn(max=170.dp).aspectRatio(1.15f)) {
                                                TeamPortrait(identities[i]?:((101+i)*100+1),Modifier.fillMaxSize())
                                                if(rank>0)Surface(Modifier.align(Alignment.TopEnd).padding(5.dp),color=C.Accent,shape=RoundedCornerShape(8.dp)) {
                                                    Text(rank.toString(),Modifier.padding(horizontal=8.dp,vertical=3.dp),color=C.OnPrimary,style=MaterialTheme.typography.labelMedium)
                                                }
                                            }
                                            Text(CruiseSinners.names[i],Modifier.fillMaxWidth(),textAlign=TextAlign.Center,style=MaterialTheme.typography.labelLarge)
                                            CruisePersonalityPoints(identities[i]?:((101+i)*100+1))
                                        }
                                    }
                                }
                            }
                        }}
                        if(order.isNotEmpty())item("order") {CruisePanel {
                            if(plan.mirror&&order.size>7)Text("七人战斗 · 首发 7 人 · 待命 ${order.size-7} 人",color=C.Accent,style=MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                order.forEachIndexed {rank,i->FilterChip(picked==i,{picked=i},label={Text((if(plan.mirror&&rank>=7)"待命 " else "")+"${rank+1} ${CruiseSinners.names[i]}")})}
                            }
                            val at=order.indexOf(picked)
                            CruiseActionPair({m->OutlinedButton({order=order.toMutableList().apply{add(at-1,removeAt(at))}},m,enabled=at>0){Text("提前")}},
                                {m->OutlinedButton({order=order.toMutableList().apply{add(at+1,removeAt(at))}},m,enabled=at>=0&&at<order.lastIndex){Text("后移")}})
                        }}
                        item("bench"){
                            CruiseBenchPanel(team,order){pickingBench=true}
                        }
                        item("strategy"){CruisePanel {
                            SectionTitle(CruiseIcon.Maze,"路线与饰品")
                            MirrorStrategyOptions(plan.strategy,true,identities.values.filter{it>0},{mirrorPage=MirrorPage.Events}){plan=plan.copy(strategy=it)}
                            MirrorPickOptions(plan.strategy,true,CruiseFloorThemes.maximum(plan.hard),
                                CruiseTeamChoices.skippedShops(team),{mirrorPage=MirrorPage.Shop}){plan=plan.copy(strategy=it)}
                            FilledTonalButton({mirrorPage=MirrorPage.Packs},Modifier.fillMaxWidth()) {
                                Text("逐层卡包与通用备选",style=MaterialTheme.typography.bodyMedium)
                            }
                        }}
                        item("battle"){CruisePanel {
                            SectionTitle(CruiseIcon.Start,"战斗策略")
                            TeamHelmEditor(plan.battleOptions,
                                (FormationCode.read(CruiseTeams.displayCode(team)) as? FormationRead.Known)?.formation?.members.orEmpty(),
                                remember(profile){CruiseTeams.importedHelm(profile)}){plan=plan.copy(battleOptions=it)}
                            CruiseEgoOptions(plan.battleOptions,(FormationCode.read(CruiseTeams.displayCode(team)) as? FormationRead.Known)?.formation?.members.orEmpty()){plan=plan.copy(battleOptions=it)}
                        }}
                        item("opening"){CruisePanel {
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
    Text(title,style=MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){choices.forEachIndexed{i,label->FilterChip(value==i,{change(i)},label={Text(label)})}}
}
