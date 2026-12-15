package com.example.limbuszhcn.automation

import androidx.compose.foundation.clickable
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun SmartOptions(value:CruiseBattleOptions,members:List<FormationMember>,
                                     editable:Boolean=true,teamEditor:Boolean=false,onChange:(CruiseBattleOptions)->Unit) {
    var show by remember{mutableStateOf(false)}
    val saved=value.smart
    val summary=when {
        saved.scripted -> saved.guardLabel()
        value.fixedGuard -> if(saved.enabled)"固定防御优先" else "仅固定防御"
        !saved.enabled -> "未启用"
        else -> "智能选招 · ${saved.rules.count{it.enabled}} 条规则"
    }
    Surface(onClick={show=true},enabled=editable,modifier=Modifier.fillMaxWidth(),
        shape=MaterialTheme.shapes.large,color=C.AccentSoft,contentColor=C.OnAccentSoft) {
        Row(Modifier.padding(horizontal=14.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            CruiseGlyph(CruiseIcon.Compass)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                Text("战斗领航",style=MaterialTheme.typography.titleSmall)
                Text(summary,style=MaterialTheme.typography.bodyMedium)
            }
            if(editable)CruiseGlyph(CruiseIcon.Edit,modifier=Modifier.size(20.dp))
        }
    }
    if(!show)return
    val cache=LocalContext.current.filesDir
    val book by produceState(SmartSkillBook.current,cache) {
        this.value=withContext(Dispatchers.IO){SmartSkillBook.load(cache.toPath().resolve("translation-cache"))}
    }
    var draft by remember{mutableStateOf(saved)}
    var battle by remember{mutableStateOf(value)}
    var expand by remember{mutableStateOf(value.fixedGuard)}
    var index by remember{mutableIntStateOf(-1)}
    var editing by remember{mutableStateOf<SmartRule?>(null)}
    val list=rememberLazyListState()
    fun back(){if(editing!=null)editing=null else show=false}
    CruiseFullScreenDialog(::back) {
        Surface(Modifier.fillMaxSize(),color=C.Background,contentColor=C.Ink) {
            Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(),contentAlignment=Alignment.TopCenter) {
                Column(Modifier.widthIn(max=840.dp).fillMaxSize()) {
                    val edit=editing
                    Box(Modifier.padding(horizontal=20.dp)){
                        CruiseHeader(if(edit==null)"战斗领航" else "选招规则",::back) {
                            CruiseAction(if(edit!=null)"保存规则" else "完成",CruiseIcon.Check,primary=true) {
                                if(edit!=null) {
                                    val rules=draft.rules.toMutableList()
                                    if(index<0)rules.add(0,edit) else rules[index]=edit
                                    draft=draft.copy(rules=rules)
                                    editing=null
                                } else {onChange(battle.copy(smart=draft));show=false}
                            }
                        }
                    }
                    if(edit!=null)SmartRuleForm(edit,members,battle.fixedGuard,book){editing=it}
                    else LazyColumn(state=list,contentPadding=PaddingValues(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                        item{CruisePanel {
                            ToggleOption("自动选招并开战",draft.enabled,true){draft=draft.copy(enabled=it)}
                            if(teamEditor)Text("开启后，这支队伍的领航设置优先于巡航任务。",color=C.Muted,style=MaterialTheme.typography.bodyMedium)
                            GuardSchedule(draft,members){draft=it}
                            ToggleOption("长按加速 E.G.O 动画",battle.accelerateEgo,true){battle=battle.copy(accelerateEgo=it)}
                            SmartRuleExchange(draft) { draft = it }
                        }}
                        if(!draft.scripted)item{CruisePanel {
                            Row(Modifier.fillMaxWidth().clickable{expand=!expand},verticalAlignment=Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("固定防御",style=MaterialTheme.typography.titleSmall)
                                    val mode=buildList {
                                        if(battle.firstRoundDefense)add("首回合")
                                        if(battle.soloDefenseTurns>0)add("单通 "+battle.soloDefenseTurns+" 回合")
                                    }
                                    Text(if(mode.isEmpty())"未指定" else mode.joinToString(" · "),color=C.Accent,style=MaterialTheme.typography.bodyMedium)
                                }
                                TextButton({expand=!expand}){Text(if(expand)"收起" else "设置")}
                            }
                            if(expand){
                                Text("指定回合全员防御，跳过 E.G.O 和领航选招。关闭领航后固定防御仍然有效。",color=C.Muted)
                                CruiseDefenseOptions(battle,true){battle=it}
                            }
                        }}
                        if(draft.guardTurns==0){
                        item{Row(verticalAlignment=Alignment.CenterVertically){
                            Text("规则顺序",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                            TextButton({index=-1;editing=SmartRule()},enabled=draft.rules.size<64){Text("＋ 添加规则")}
                        }}
                        items(draft.rules.withIndex().toList()){(i,r)->CruisePanel {
                            val preset=standardRules.firstOrNull{it.family==r.family}
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                if(r.identity!=0)TeamPortrait(r.identity,Modifier.size(44.dp))
                                Column(Modifier.weight(1f).clickable{index=i;editing=r}) {
                                    val title=if(preset==null)(if(r.identity==0)"全队" else CruiseSinners.names[r.identity/100-101])+" · "+(if(r.specificSkill==0)r.move.title else
                                        book.skills[r.specificSkill]?.label?.takeIf{it.isNotBlank()}?:"指定招式") else r.family.title
                                    Text("${i+1}   $title",style=MaterialTheme.typography.titleSmall)
                                    Text(if(preset!=null&&preset==r)r.family.tip else ruleSummary(r),
                                        style=MaterialTheme.typography.bodyMedium,color=C.Muted)
                                }
                                Switch(r.enabled,{on->draft=draft.copy(rules=draft.rules.toMutableList().apply{set(i,r.copy(enabled=on))})})
                            }
                            FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                                fun move(to:Int){draft=draft.copy(rules=draft.rules.toMutableList().apply{add(to,removeAt(i))})}
                                TextButton({move(i-1)},enabled=i>0){Text("上移")}
                                TextButton({move(i+1)},enabled=i<draft.rules.lastIndex){Text("下移")}
                                if(preset==null)TextButton({draft=draft.copy(rules=draft.rules.filterIndexed{j,_->j!=i})}){Text("删除")}
                                else if(preset!=r)TextButton({draft=draft.copy(rules=draft.rules.toMutableList().apply{set(i,preset)})}){Text("还原")}
                                TextButton({index=i;editing=r}){Text("微调")}
                            }
                        }}
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun GuardSchedule(p:SmartPolicy,members:List<FormationMember>,change:(SmartPolicy)->Unit) {
    val modes=listOf(0,1,-1)
    CruiseSegments(listOf("智能选招","回合守备","全程守备"),modes.indexOf(p.guardTurns.coerceAtMost(1))) { index ->
        val mode=modes[index]
        change(p.copy(enabled=true,guardTurns=if(mode==1)p.guardTurns.takeIf{it>0}?:2 else mode,
            guardIdentity=if(mode==0)0 else p.guardIdentity,guardFirstTurn=if(mode==1)p.guardFirstTurn else 1,
            guardFloor=if(mode==0)0 else p.guardFloor,guardLastFloor=if(mode==0)0 else p.guardLastFloor,
            guardGift=if(mode==0)0 else p.guardGift))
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
    Text("守备对象",style=MaterialTheme.typography.labelLarge)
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
    ToggleOption("限定镜像迷宫楼层",p.guardFloor>0,true){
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

private fun ruleSummary(r:SmartRule)=buildList {
    if(r.family!=SmartFamily.Personal)add("已微调")
    if(r.soloUnstable)add("单人可不稳定超频")
    if(r.specificSkill!=0)add("手牌出现时使用 · "+r.specificSkill)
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
    if(r.move==SmartMove.Affinity)add(smartColors[r.color])
    if(r.target!=SmartTarget.Game||isEmpty())add(r.target.title)
}.joinToString("  ·  ")

@Composable private fun SmartRuleForm(r:SmartRule,members:List<FormationMember>,fixedGuard:Boolean,book:SmartSkillBook.Book,update:(SmartRule)->Unit) {
    LazyColumn(contentPadding=PaddingValues(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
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
                    CountOption("换牌胜率下限 %",r.threshold,0..100,true){update(r.copy(threshold=it))}
                }
                SmartFamily.Response->{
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
        if(!rabbit)item{CruisePanel {
            Text("适用人格",style=MaterialTheme.typography.titleSmall)
            LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                item{FilterChip(r.identity==0,{update(r.copy(identity=0,specificSkill=0))},{Text("全队")})}
                items((members.map{it.identity}+r.identity).filter{it>0}.distinct()){id->
                    Column(horizontalAlignment=Alignment.CenterHorizontally,modifier=Modifier.clickable{update(r.copy(identity=id,specificSkill=if(id==r.identity)r.specificSkill else 0))}) {
                        TeamPortrait(id,Modifier.size(64.dp))
                        Text((if(r.identity==id)"✓ " else "")+CruiseSinners.names[id/100-101],
                            color=if(r.identity==id)C.Accent else C.Ink)
                    }
                }
            }
            if(r.family==SmartFamily.Personal&&r.identity!=0) {
                val ids=(book.skills.keys.filter{it/100==r.identity&&it%100>0}+r.specificSkill)
                    .filter{it>0}.distinct().sorted()
                if(ids.isNotEmpty()) {
                    Text("指定招式",style=MaterialTheme.typography.titleSmall)
                    Text("只在当前手牌出现时使用，缺牌时继续向下判断。",color=C.Muted)
                    LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        item{FilterChip(r.specificSkill==0,{update(r.copy(specificSkill=0))},{Text("按动作")})}
                        items(ids){id->
                            FilterChip(r.specificSkill==id,{update(r.copy(move=SmartMove.Keep,specificSkill=id))},{
                                Text("＃"+id%100+" "+(book.skills[id]?.label?.take(20)?:"已保存招式"))
                            })
                        }
                    }
                }
            }
            if(!joint) {
            if(r.specificSkill==0) {
            val moves=SmartMove.values().filter{it!=SmartMove.Adaptive||r.family!=SmartFamily.Personal}
            ChoiceChips("优先动作",moves.map{it.title},moves.indexOf(r.move)){
                val move=moves[it]
                update(r.copy(move=move,color=if(move==SmartMove.Affinity&&r.color==0)7 else r.color))
            }
            }
            ChoiceChips("集中战斗目标",SmartTarget.values().map{it.title},r.target.ordinal){
                update(r.copy(target=SmartTarget.values()[it]))
            }
            }
        }}
        val pool=(members.map{it.identity}+r.lineup).filter{it>0}.distinct()
        if(pool.isNotEmpty())item{CruisePanel {
            Text("上场组合",style=MaterialTheme.typography.titleSmall)
            Text(if(r.atLeast==0)"不限阵容" else "选中 ${r.lineup.size} 个人格 · 多个行动槽只计一人",color=C.Muted)
            LazyRow(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                items(pool){id->
                    val chosen=id in r.lineup
                    Column(horizontalAlignment=Alignment.CenterHorizontally,modifier=Modifier.clickable(enabled=chosen||r.lineup.size<12){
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
        }}
        item{CruisePanel {
            ChoiceChips("适用关卡",SmartVenue.values().map{it.title},r.venue.ordinal){
                update(r.copy(venue=SmartVenue.values()[it]))
            }
            ChoiceChips("战斗类型",CruiseEgoEncounter.values().map{it.title},r.encounter.ordinal){
                update(r.copy(encounter=CruiseEgoEncounter.values()[it]))
            }
            if(rabbit)ToggleOption("仅单人上场时启用",r.solo,true){update(r.copy(solo=it))}
            if(!rabbit){
            ChoiceChips("敌方行动",SmartThreat.values().map{it.title},r.threat.ordinal){update(r.copy(threat=SmartThreat.values()[it]))}
            if(!joint)ToggleOption("只在单通时触发",r.solo,true){update(r.copy(solo=it))}
            CountOption("行动槽（0 全部）",r.slot,0..12,true){update(r.copy(slot=it))}
            }
            RangeSlider(value=r.from.toFloat()..r.to.toFloat(),onValueChange={
                update(r.copy(from=it.start.roundToInt(),to=it.endInclusive.roundToInt()))
            },valueRange=1f..99f,steps=97)
            CountOption("起始回合",r.from,1..r.to,true){update(r.copy(from=it))}
            CountOption("结束回合",r.to,r.from..99,true){update(r.copy(to=it))}
            if(!rabbit) {
                Text("每 ${r.every} 回合执行一次")
                Slider(r.every.toFloat(),{update(r.copy(every=it.roundToInt()))},valueRange=1f..99f,steps=97)
            }
            if(!rabbit)ChoiceChips("手牌中缺少",listOf("不限","一技能","二技能","三技能"),r.missing){update(r.copy(missing=it))}
        }}
        if(!rabbit)item{CruisePanel {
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
            OutlinedTextField(r.effect,{if(it.matches(Regex("[A-Za-z0-9_]{0,72}")))update(r.copy(effect=it))},
                Modifier.fillMaxWidth(),label={Text("自身状态 ID · 可选")},singleLine=true)
            if(r.effect.isNotEmpty()){
                NumberOption("强度至少",r.minStacks,0..999,true){update(r.copy(minStacks=it))}
                NumberOption("层数至少",r.minCount,0..999,true){update(r.copy(minCount=it))}
            }
        }}
    }
}
