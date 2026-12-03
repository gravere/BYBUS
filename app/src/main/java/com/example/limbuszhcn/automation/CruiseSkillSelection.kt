package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Explicit personality IDs never fall back to another identity of the same sinner. */
internal class CruiseSkillSelection(team:JSONObject?,rule:CruiseShopOptions) {
    private val identities=rule.skillPersonalities
    private val sinners=if(identities!=null||team==null)emptyList() else
        (CruiseSinners.order(team) ?: (FormationCode.read(CruiseTeams.displayCode(team)) as? FormationRead.Known)
            ?.formation?.active?.sortedBy{it.order}?.mapNotNull{CruiseSinners.index(it.identity)}.orEmpty())
            .take(rule.skillSinnerCount)
    fun rank(identity:Int):Int = if(identities!=null)identities.indexOf(identity)
        else sinners.indexOf(CruiseSinners.index(identity))
    fun accepts(identity:Int)=identity>0&&rank(identity)>=0
    fun allUsed(used:Set<Int>)=identities?.all{it in used}
        ?:sinners.all{it in used.mapNotNull(CruiseSinners::index)}
}
