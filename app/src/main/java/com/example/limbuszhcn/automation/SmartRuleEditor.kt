package com.example.limbuszhcn.automation

import com.example.limbuszhcn.LocalGuideReview

import com.example.limbuszhcn.guideTarget

import com.example.limbuszhcn.ui.theme.rowPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C

@Composable
internal fun SmartRuleEditor(r: SmartRule, members: List<FormationMember>, battle: CruiseBattleOptions,
                            book: SmartSkillBook.Book, scene:SmartVenue?, update: (SmartRule) -> Unit) {
    SmartRuleForm(r,members,battle.fixedGuard,book,scene,update)
}

@Composable internal fun RuleWhen(r:SmartRule,change:(SmartRule)->Unit) {
    val ranges=listOf(1 to 1,1 to 2,1 to 3,1 to 99)
    val selection=ranges.indexOf(r.from to r.to)
    var custom by rememberSaveable { mutableStateOf(selection<0 || r.every!=1) }
    ChoiceChips("回合",listOf("首回合","前两回合","前三回合","每回合","自定"),
        if(custom)4 else selection) { choice->
        custom=choice==4
        if(!custom)change(r.copy(from=ranges[choice].first,to=ranges[choice].second,every=1))
    }
    if(custom) {
        RangeSlider(value=r.from.toFloat()..r.to.toFloat(),onValueChange={
            change(r.copy(from=it.start.toInt().coerceAtLeast(1),to=it.endInclusive.toInt().coerceIn(1,99)))
        },valueRange=1f..99f,steps=97)
        CountOption("从第几回合",r.from,1..99,true){change(r.copy(from=it,to=maxOf(it,r.to)))}
        CountOption("到第几回合",r.to,r.from..99,true){change(r.copy(to=it))}
        if(r.family!=SmartFamily.Rabbit)CountOption("每隔几回合执行",r.every,1..99,true){change(r.copy(every=it))}
    }
    if(r.family!=SmartFamily.Rabbit) {
        HorizontalDivider(color=C.Line)
        MissingSkillOptions(r,change)
    }
}

@Composable internal fun RuleThen(r:SmartRule,book:SmartSkillBook.Book,change:(SmartRule)->Unit) {
    val moves=SmartRuleGuide.basicMoves.take(4)
    val others=SmartMove.values().filter{it !in moves && (it!=SmartMove.Adaptive||r.family!=SmartFamily.Personal)}
    val skillOptions=remember(r.identity,r.specificSkill,r.guardOn,book){
        if(r.family!=SmartFamily.Personal || r.identity==0)emptyList()
        else (book.skills.keys.filter{it/100==r.identity&&it%100>0}+r.specificSkill+r.guardOn).filter{it>3}.distinct().sorted()
    }
    var more by rememberSaveable{mutableStateOf(r.move !in moves || r.specificSkill!=0 || r.target!=SmartTarget.Game)}
    fun move(m:SmartMove) {
        change(r.copy(move=m,specificSkill=0,color=if(m==SmartMove.Affinity && r.color==0)7 else r.color,
            guardOn=if(m==SmartMove.Defense)r.guardOn else 0,guardIfInHand=m==SmartMove.Defense&&r.guardIfInHand))
    }
    Text("执行动作",style=MaterialTheme.typography.titleMedium)
    CruiseSegments(moves.map{it.title},if(r.specificSkill==0)moves.indexOf(r.move)else -1){ move(moves[it]) }
    val conditional=r.family==SmartFamily.Personal && r.move==SmartMove.Defense
    if(conditional){
        Text("哪些技能转守备",style=MaterialTheme.typography.titleSmall)
        CruiseSegments(listOf("不限","一技能","二技能","三技能"),if(r.guardOn<=3)r.guardOn else -1){tier->
            change(r.copy(guardOn=tier,guardIfInHand=tier!=0&&r.guardIfInHand))
        }
        if(r.guardOn!=0){
            CruiseSegments(listOf("只看已选技能","槽中有牌就守备"),if(r.guardIfInHand)1 else 0){
                change(r.copy(guardIfInHand=it==1))
            }
        }
        if(skillOptions.isNotEmpty()){
            var exact by rememberSaveable(r.identity){mutableStateOf(r.guardOn>3)}
            RuleDisclosure(CruiseIcon.More,"指定招式",if(r.guardOn>3)book.skills[r.guardOn]?.label?:"已选招式" else "",exact){exact=!exact}
            if(exact)LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                items(skillOptions){id->
                    FilterChip(r.guardOn==id,{change(r.copy(guardOn=id))},{
                        Text(book.skills[id]?.label?.takeIf(String::isNotBlank)?.take(20)?:"招式 "+id%100)
                    })
                }
            }
        }
    }
    if(SmartRuleGuide.contradictory(r))Text("手牌里缺少这张牌，请更换动作或调整手牌条件。",color=C.Error)
    RuleDisclosure(CruiseIcon.More,"更多动作与目标",when {
        r.specificSkill>0 -> book.skills[r.specificSkill]?.label?:"指定招式"
        r.move in others -> r.move.title
        r.target!=SmartTarget.Game -> r.target.title
        else -> ""
    },more){more=!more}
    if(!more)return
    ChoiceChips("选招依据",others.map{it.title},if(r.specificSkill==0)others.indexOf(r.move)else -1){move(others[it])}
    if(r.move==SmartMove.Affinity)ChoiceChips("优先罪孽",smartColors.drop(1),r.color-1){change(r.copy(color=it+1))}
    if(!conditional && skillOptions.isNotEmpty()){
        Text("指定招式",style=MaterialTheme.typography.titleSmall)
        LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            item{FilterChip(r.specificSkill==0,{change(r.copy(specificSkill=0))},{Text("按动作")})}
            items(skillOptions){id->
                FilterChip(r.specificSkill==id,{change(r.copy(move=SmartMove.Keep,specificSkill=id,guardOn=0,guardIfInHand=false))},{
                    Text("＃"+id%100+" "+(book.skills[id]?.label?.take(20)?:"已保存招式"))
                })
            }
        }
    }
    ChoiceChips("集中战斗目标",SmartTarget.values().map{it.title},r.target.ordinal){
        change(r.copy(target=SmartTarget.values()[it]))
    }
}

@Composable
internal fun MissingSkillOptions(r: SmartRule, change: (SmartRule) -> Unit) {
    Text("手牌条件",modifier=Modifier.guideTarget("手牌条件"),style=MaterialTheme.typography.titleSmall)
    CruiseSegments(listOf("不限","缺一技能","缺二技能","缺三技能"),r.missing) {
        change(r.copy(missing=it,wholeHand=it!=0&&(r.wholeHand||r.missing==0)))
    }
    if(r.missing>0) {
        CruiseSegments(listOf("所有槽都缺","当前槽缺"),if(r.wholeHand)0 else 1) {change(r.copy(wholeHand=it==0))}
    }
}

@Composable
internal fun RuleActor(r: SmartRule, actors: List<Int>, book: SmartSkillBook.Book, change: (SmartRule) -> Unit) {
    val reviewing=LocalGuideReview.current?.topic=="actor"
    var open by remember { mutableStateOf(reviewing) }
    Row(Modifier.fillMaxWidth().guideTarget("执行者").rowPress(panelRow = true) { open = true }.heightIn(min = 50.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (r.identity != 0) TeamPortrait(r.identity, Modifier.size(44.dp)) else CruiseGlyph(CruiseIcon.Crew)
        Column(Modifier.weight(1f)) {
            Text("执行者", style = MaterialTheme.typography.titleSmall, color = C.Accent)
            Text(SmartRuleGuide.scope(r.identity, book), style = MaterialTheme.typography.titleSmall)
        }
        Text("更换", color = C.Accent, style = MaterialTheme.typography.labelLarge)
    }
    if (!open) return
    var query by remember { mutableStateOf("") }
    val ids = remember(actors, book, r.identity) {
        (listOf(0) + actors + r.identity + book.titles.keys.sorted()).distinct()
    }
    val shown = remember(ids, query, book) {
        ids.filter { id -> val key = query.trim()
            key.isEmpty() || id.toString().contains(key) || SmartRuleGuide.scope(id, book)
                .replace(" · ", "").contains(key.replace("唐吉诃德","堂吉诃德"), ignoreCase = true) ||
                book.titles[id]?.contains(key, ignoreCase = true) == true }
    }
    CruiseFullScreenDialog({ open = false }) {
        Surface(Modifier.fillMaxSize(), color = C.Background, contentColor = C.Ink) {
            Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 16.dp)) {
                CruiseHeader("选择人格", { open = false })
                OutlinedTextField(query, { query = it.take(64) }, Modifier.fillMaxWidth().guideTarget("搜索人格"),
                    label = { Text("搜罪人、人格名或编号") }, singleLine = true)
                LazyColumn(contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (shown.isEmpty()) item { Text("没有匹配的人格，请试试罪人名或编号。", color = C.Muted) }
                    items(shown, key = { it }) { id ->
                        val mark=when(id){
                            0->Modifier.guideTarget("所有人格")
                            shown.firstOrNull{it!=0}->Modifier.guideTarget("指定人格")
                            else->Modifier
                        }
                        Surface(modifier=mark,onClick = {
                            val keep=r.identity==id || r.guardOn<=3
                            change(r.copy(identity=id,specificSkill=if(r.identity==id)r.specificSkill else 0,
                                guardOn=if(keep)r.guardOn else 0,guardIfInHand=keep&&r.guardIfInHand))
                            open = false
                        }, color = if (r.identity == id) C.AccentSoft else C.Panel, shape = MaterialTheme.shapes.medium) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (id == 0) CruiseGlyph(CruiseIcon.Crew) else TeamPortrait(id, Modifier.size(44.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(SmartRuleGuide.scope(id, book).removeSuffix(" · #$id"),
                                        style = MaterialTheme.typography.titleSmall)
                                    if (id in actors) Text("当前队伍",Modifier.guideTarget("当前队伍"), color = C.Accent,
                                        style = MaterialTheme.typography.bodyMedium)
                                }
                                if (r.identity == id) CruiseGlyph(CruiseIcon.Check)
                            }
                        }
                    }
                }
            }
        }
    }
}
