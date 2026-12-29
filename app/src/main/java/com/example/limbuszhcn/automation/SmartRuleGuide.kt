package com.example.limbuszhcn.automation

/** Both editors work on the same rule. Presets only supply an initial value. */
internal object SmartRuleGuide {
    const val NOIR_DON = 10315
    val basicMoves = listOf(SmartMove.Defense, SmartMove.First, SmartMove.Second, SmartMove.Third,
        SmartMove.Keep, SmartMove.Power, SmartMove.Clash, SmartMove.Response)
    val skills = listOf("不限手牌", "一技能", "二技能", "三技能")

    fun actors(members: List<FormationMember>): List<Int> = members
        .sortedBy { if (it.order > 0) it.order else Int.MAX_VALUE }
        .map { it.identity }.filter { CruiseSinners.index(it) != null && it % 100 > 0 }.distinct()

    fun opener(id: Int) = SmartRule(identity = id, move = SmartMove.Defense, to = 1,
        missing = 3, wholeHand = true)

    fun scope(id: Int, book: SmartSkillBook.Book): String {
        if (id == 0) return "全队"
        val name = CruiseSinners.names[CruiseSinners.index(id) ?: return "#$id"]
        if (id == NOIR_DON) return "黑派 · $name"
        val title = book.titles[id]?.takeIf { it.isNotBlank() }
        return if (title == null) "$name · #$id" else "$name · $title"
    }

    fun time(r: SmartRule): String = when {
        r.from == 1 && r.to == 1 -> "首回合"
        r.from == 1 && r.to == 99 -> "每回合"
        r.from == r.to -> "第 ${r.to} 回合"
        r.from == 1 -> "前 ${r.to} 回合"
        r.to == 99 -> "第 ${r.from} 回合起"
        else -> "第 ${r.from} 至 ${r.to} 回合"
    }

    fun sameConditions(a: SmartRule,b:SmartRule):Boolean {
        if(a.family!=SmartFamily.Personal || b.family!=SmartFamily.Personal ||
            a.guardOn!=b.guardOn || a.guardIfInHand!=b.guardIfInHand)return false
        fun condition(r:SmartRule)=r.copy(enabled=true,move=SmartMove.Keep,specificSkill=0,guardOn=0,guardIfInHand=false,
            target=SmartTarget.Game,color=if(r.need==0)0 else r.color)
        return condition(a)==condition(b)
    }

    fun contradictory(r: SmartRule) = r.family == SmartFamily.Personal && r.missing > 0 &&
        (r.guardOn==r.missing ||
            r.move == listOf(SmartMove.Keep, SmartMove.First, SmartMove.Second, SmartMove.Third)[r.missing])

    fun condition(r: SmartRule) = when {
        r.missing == 0 -> skills.first()
        r.wholeHand -> "所有槽都没有" + skills[r.missing]
        else -> "当前槽没有" + skills[r.missing]
    }

    fun sentence(r: SmartRule, book: SmartSkillBook.Book): String {
        if (r.missing > 0 && r.wholeHand && r.move == SmartMove.Defense &&
            r.copy(enabled = true) == opener(r.identity).copy(missing = r.missing)) {
            return "首回合没抽到${skills[r.missing]}就守备"
        }
        val whenTo = buildList {
            if (r.venue != SmartVenue.Any) add(r.venue.title)
            if (r.encounter != CruiseEgoEncounter.Any) add(r.encounter.title)
            add(time(r))
            if (r.every > 1) add("每 ${r.every} 回合一次")
            if (r.solo) add("单通")
            if (r.slot > 0) add("第 ${r.slot} 个槽")
            if (r.missing > 0) add(condition(r))
            if(r.guardOn!=0){
                val card=skills.getOrNull(r.guardOn) ?: book.skills[r.guardOn]?.label?.takeIf(String::isNotBlank)
                    ?: "指定招式 "+(r.guardOn%100)
                add((if(r.guardIfInHand)"当前槽有" else "已选中")+card)
            }
            if (r.threat != SmartThreat.Any) add(r.threat.title)
            if (r.wave != SmartWave.Any) add(r.wave.title)
            if (r.targetEffect.isNotEmpty()) add("当前目标有" + (book.statuses[r.targetEffect]?.name ?: r.targetEffect) +
                if(r.targetStacks>0)"强度至少 ${r.targetStacks}" else "")
            if (r.atLeast > 0) add("指定阵容至少 ${r.atLeast} 人")
            if (r.minSanity > -45 || r.maxSanity < 45) add("理智 ${r.minSanity} 至 ${r.maxSanity}")
            if (r.hpAtMost < 100) add("生命不超过 ${r.hpAtMost}%")
            if (r.effect.isNotBlank()) add(SmartStatusIndex.label(r, book.statuses))
            if (r.need > 0) add(smartColors[r.color] + "至少 ${r.need} 槽")
        }.joinToString("，")
        val then = when {
            r.specificSkill > 0 -> book.skills[r.specificSkill]?.label?.takeIf(String::isNotBlank)
                ?: "指定招式 #${r.specificSkill}"
            r.move == SmartMove.Affinity -> "优先" + smartColors[r.color]
            r.move == SmartMove.Keep -> "保留原选招"
            else -> r.move.title
        }
        val target = if (r.target == SmartTarget.Game) "" else " · " + r.target.title
        return "$whenTo → $then$target"
    }

    fun simple(r: SmartRule) = r.family == SmartFamily.Personal && r.guardOn==0 && r.move in basicMoves &&
        r.copy(identity = 0, from = 1, to = 99, enabled = true, missing = 0, wholeHand = false,
            move = SmartMove.Third, specificSkill = 0, venue = SmartVenue.Any,
            encounter = CruiseEgoEncounter.Any, threat = SmartThreat.Any,
            wave = SmartWave.Any, targetEffect = "", targetStacks = 0) == SmartRule() &&
        r.specificSkill == 0

    fun indexOf(p: SmartPolicy, r: SmartRule) = p.rules.indexOfFirst { it.copy(enabled = r.enabled) == r }

    // Keep existing complex plans disabled until the owner explicitly enables them.
    fun starter(p: SmartPolicy) = !p.enabled && p.guardTurns == 0 && p.rules == standardRules

    fun prioritize(p: SmartPolicy, r: SmartRule): SmartPolicy {
        val index = indexOf(p, r)
        if (index < 0 && p.rules.size >= 64) return p
        return p.copy(rules = listOf(r) + p.rules.filterIndexed { i, _ -> i != index })
    }

    fun automatic(p: SmartPolicy) = p.copy(guardTurns = 0, guardIdentity = 0,
        guardFirstTurn = 1, guardFloor = 0, guardLastFloor = 0, guardGift = 0, guardOpeningBattle = false)
}
