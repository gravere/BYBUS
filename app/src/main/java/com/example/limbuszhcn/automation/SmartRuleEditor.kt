package com.example.limbuszhcn.automation

import com.example.limbuszhcn.ui.theme.rowPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C

@Composable
internal fun SmartRuleEditor(r: SmartRule, members: List<FormationMember>, battle: CruiseBattleOptions,
                            book: SmartSkillBook.Book, update: (SmartRule) -> Unit) {
    val personal = r.family == SmartFamily.Personal
    var basic by remember { mutableStateOf(SmartRuleGuide.simple(r)) }
    val actors = remember(members) { SmartRuleGuide.actors(members) }
    val headline: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CruiseSegments(listOf("快速搭配", "高级编辑"), if (basic) 0 else 1) { basic = it == 0 }
            Surface(color = C.AccentSoft, contentColor = C.OnAccentSoft, shape = MaterialTheme.shapes.large) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(SmartRuleGuide.scope(r.identity, book), style = MaterialTheme.typography.titleSmall)
                    Text(SmartRuleGuide.sentence(r, book), style = MaterialTheme.typography.bodyLarge)
                    if (SmartRuleGuide.contradictory(r)) Text("既要求缺这张牌，又要使用它。请换一个动作或取消缺牌条件。", color = C.Error)
                    if (basic && !SmartRuleGuide.simple(r)) Text("未展开的高级条件仍然生效。", style = MaterialTheme.typography.bodySmall)
                    if (!r.enabled) Text("这条规则已停用，保存后可在列表里开启。", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
    if (!basic) {
        SmartRuleForm(r, members, battle.fixedGuard, book, if (personal) headline else null, update)
        return
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { headline() }
        item { CruisePanel {
            RuleActor(r, actors, book, update)
            HorizontalDivider(color = C.Line)
            MissingSkillOptions(r, update)
            HorizontalDivider(color = C.Line)
            val ranges = listOf(1 to 1, 1 to 2, 1 to 3, 1 to 99)
            val range = ranges.indexOf(r.from to r.to)
            var custom by remember { mutableStateOf(range < 0) }
            ChoiceChips("什么时候", listOf("首回合", "前两回合", "前三回合", "每回合", "自定"),
                if (custom) 4 else range) { i ->
                custom = i == 4
                if (!custom) update(r.copy(from = ranges[i].first, to = ranges[i].second))
            }
            if (custom) {
                CountOption("从第几回合", r.from, 1..99, true) { update(r.copy(from = it, to = maxOf(it, r.to))) }
                CountOption("到第几回合", r.to, r.from..99, true) { update(r.copy(to = it)) }
            }
        } }
        item { CruisePanel {
            val moves = SmartRuleGuide.basicMoves
            ChoiceChips("满足条件就用", moves.map { it.title },
                if (r.specificSkill == 0) moves.indexOf(r.move) else -1) {
                update(r.copy(move = moves[it], specificSkill = 0))
            }
            if (SmartRuleGuide.contradictory(r)) Text("不能使用缺少的招式。请选择其他动作。", color = C.Error)
            else Text("条件不符或招式不可用时，继续判断下一条。", color = C.Muted, style = MaterialTheme.typography.bodyMedium)
        } }
        item { CruisePanel {
            var filters by remember { mutableStateOf(r.venue != SmartVenue.Any ||
                r.encounter != CruiseEgoEncounter.Any || r.threat != SmartThreat.Any) }
            RuleDisclosure(CruiseIcon.Maze, "限定战斗场景", listOf(r.venue.title, r.encounter.title,
                r.threat.title.takeUnless { r.threat == SmartThreat.Any }).filterNotNull().joinToString(" · "),
                filters) { filters = !filters }
            if (filters) {
                ChoiceChips("关卡", SmartVenue.values().map { it.title }, r.venue.ordinal) {
                    update(r.copy(venue = SmartVenue.values()[it]))
                }
                ChoiceChips("战斗类型", CruiseEgoEncounter.values().map { it.title }, r.encounter.ordinal) {
                    update(r.copy(encounter = CruiseEgoEncounter.values()[it]))
                }
                ChoiceChips("敌方行动", SmartThreat.values().map { it.title }, r.threat.ordinal) {
                    update(r.copy(threat = SmartThreat.values()[it]))
                }
            }
        } }
        item {
            CruiseAction("高级条件与指定招式", CruiseIcon.Edit, Modifier.fillMaxWidth()) { basic = false }
        }
    }
}

@Composable
internal fun MissingSkillOptions(r: SmartRule, change: (SmartRule) -> Unit) {
    Text("没抽到哪个技能时才执行？", style = MaterialTheme.typography.titleSmall)
    CruiseSegments(listOf("不限", "一技能", "二技能", "三技能"), r.missing) {
        change(r.copy(missing = it, wholeHand = it != 0 && (r.wholeHand || r.missing == 0)))
    }
    if (r.missing == 0) {
        Text("可选。选「不限」就不检查手牌。", style = MaterialTheme.typography.bodyMedium, color = C.Muted)
        return
    }
    CruiseSegments(listOf("看全部行动槽", "只看当前槽"), if (r.wholeHand) 0 else 1) { change(r.copy(wholeHand = it == 0)) }
    val skill = SmartRuleGuide.skills[r.missing]
    Text(if (r.wholeHand) "这个人格的所有行动槽都没抽到${skill}，才执行下面的动作。"
        else "当前槽没抽到${skill}就执行，其他槽有这张牌也不影响。",
        style = MaterialTheme.typography.bodyMedium, color = C.Muted)
}

@Composable
internal fun RuleActor(r: SmartRule, actors: List<Int>, book: SmartSkillBook.Book, change: (SmartRule) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().rowPress(panelRow = true) { open = true }.heightIn(min = 50.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (r.identity != 0) TeamPortrait(r.identity, Modifier.size(44.dp)) else CruiseGlyph(CruiseIcon.Crew)
        Column(Modifier.weight(1f)) {
            Text("谁来执行", style = MaterialTheme.typography.labelMedium, color = C.Muted)
            Text(SmartRuleGuide.scope(r.identity, book), style = MaterialTheme.typography.titleSmall)
        }
        Text("更换", color = C.Accent, style = MaterialTheme.typography.labelLarge)
    }
    if (!open) return
    var query by remember { mutableStateOf("") }
    val ids = remember(actors, book, r.identity) {
        (listOf(0) + actors + r.identity + SmartRuleGuide.NOIR_DON + book.titles.keys.sorted()).distinct()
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
                OutlinedTextField(query, { query = it.take(64) }, Modifier.fillMaxWidth(),
                    label = { Text("搜罪人、人格名或编号") }, singleLine = true)
                LazyColumn(contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (shown.isEmpty()) item { Text("没有匹配的人格，请试试罪人名或编号。", color = C.Muted) }
                    items(shown, key = { it }) { id ->
                        Surface(onClick = {
                            change(r.copy(identity = id, specificSkill = if (r.identity == id) r.specificSkill else 0))
                            open = false
                        }, color = if (r.identity == id) C.AccentSoft else C.Panel, shape = MaterialTheme.shapes.medium) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (id == 0) CruiseGlyph(CruiseIcon.Crew) else TeamPortrait(id, Modifier.size(44.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(SmartRuleGuide.scope(id, book).removeSuffix(" · #$id"),
                                        style = MaterialTheme.typography.titleSmall)
                                    if (id > 0) Text(if (id in actors) "当前队伍 · #$id" else "#$id", color = C.Muted,
                                        style = MaterialTheme.typography.labelMedium)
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
