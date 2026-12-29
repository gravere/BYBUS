package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Volatile evidence for this command phase only. Never aim by name, screen coordinates,
 * the saved roster order or an action ID from an earlier hand. */
internal class HelmMapping private constructor(
    val phase:Phase,
    private val mark:List<JSONObject>,
    private val order:List<JSONObject>,
    private val reserved:Set<Int>
) {
    enum class Phase { Opening, Mark, Shield, Duel, Second }
    val label get()=when(phase){
        Phase.Mark->"映射 · 捕蛇"
        Phase.Opening->"映射 · 傲慢与呼吸法"
        Phase.Shield->"映射 · 破盾"
        Phase.Duel->"映射 · 支援惜春"
        Phase.Second->"映射 · 暴食与破裂"
    }
    companion object {
        // Only mechanic codes, phase and aggregate evidence. Never include a
        // formation, actor instance, text, or account identifier in diagnostics.
        fun receipt(b:JSONObject,order:List<JSONObject>,applied:Int):String {
            if(!SmartVenue.Mapping.accepts(b))return ""
            val targets=SmartPlanner.rows(b.optJSONArray("defenseTargets"))
            val phase=read(b,targets,order,emptySet())?.phase?.name?:"unresolved"
            val moves=targets.map{it.optInt("targetSkill")}.filter{it in 1..9_999_999}.distinct().take(10)
            return " mapping="+phase+" turn="+b.optInt("round")+" targets="+targets.size+
                " skills="+moves.joinToString(",")+" recipients="+targets.count{it.optInt("recipient")!=0}+
                " free="+order.count{it.optInt("incoming",-1)==0&&it.optBoolean("playable")}+
                " planned="+applied
        }

        fun read(b:JSONObject,targets:List<JSONObject>,order:List<JSONObject>,reserved:Set<Int>):HelmMapping? {
            if(!SmartVenue.Mapping.accepts(b) || !b.optBoolean("focused") || b.opt("tacticsDetail")==false ||
                targets.isEmpty() || targets.size>24 || targets.any{it.optInt("action")==0} ||
                targets.distinctBy{it.optInt("action")}.size!=targets.size)return null
            val first=targets.filter {it.optInt("targetSkill") in 502101..502107}
            val second=targets.filter {it.optInt("targetSkill") in 502301..502307}
            fun buff(key:String)=order.any { row->SmartPlanner.rows(row.optJSONArray("effects")).any{it.optString("key")==key} }
            val a=first.isNotEmpty()||buff("FavorBuff5021AllyOne")
            val z=second.isNotEmpty()||buff("FavorBuff5021AllyTwo")
            if(a==z)return null
            if(z) {
                val phase=when {
                    second.any{it.optInt("targetSkill")==502305}->Phase.Duel
                    second.any{it.optInt("targetSkill")==502306||it.optInt("shield")>0}->Phase.Shield
                    else->Phase.Second
                }
                return HelmMapping(phase,emptyList(),order,reserved)
            }
            // The boss's support target is authoritative. Only if its pointer
            // isn't exposed may a unique, already observed five-stack mark stand in.
            val snakes=targets.filter {t->t.optInt("enemyActor")!=0 && t.optInt("hp")>0 &&
                (t.optInt("targetSkill") in 502201..502205 || t.optInt("enemyUnit")==5022)}
            val recipients=first.filter{it.optInt("targetSkill")==502107}.mapNotNull{it.optInt("recipient").takeIf{n->n!=0}}.distinct()
            val marked=snakes.filter {target->SmartPlanner.rows(target.optJSONArray("effects")).any {
                it.optString("key")=="Vulnerable" && it.optInt("stack")>=5
            }}.map{it.optInt("enemyActor")}.distinct()
            val id=if(recipients.isEmpty())marked.singleOrNull() else recipients.singleOrNull()
            val aim=snakes.filter{it.optInt("enemyActor")==id}
            return HelmMapping(if(aim.isEmpty())Phase.Opening else Phase.Mark,aim,order,reserved)
        }
    }

    fun pick(row:JSONObject,hand:List<JSONObject>,chosen:JSONObject?,book:SmartSkillBook.Book):SmartEncounter.Choice? {
        if(chosen==null || row.optInt("action") in reserved || row.optInt("incoming",-1)<0 ||
            row.optInt("targetAction")==0 || row.optInt("hp")<=0 || !row.has("sanity") ||
            hand.any{it.optBoolean("ordered") || CruiseSmartClash.forbidden(it)})return null
        val id=row.optInt("identity")
        val current=row.optInt("targetAction")
        val danger=order.any{ally->ally!==row && SmartEncounter.incoming(ally).any{
            it.optInt("action")==current && it.optBoolean("clashing")
        }}
        // A nominally idle card may already be covering an ally. Never steal its clash.
        if(danger)return null
        val opening=phase==Phase.Opening||phase==Phase.Mark
        fun score(card:JSONObject):Double {
            val skill=card.optInt("skill")
            if(skill/100!=id || !SmartAllies.safeCost(skill,row,order))return -1.0
            val trait=book.skills[skill]
            if(trait?.unknown==true)return -1.0
            val damage=CruiseSmartClash.damage(card,row.getInt("sanity"))?:return -1.0
            val rupture=((trait?.applies?:if(!book.synced)SmartSkillLinks.applies(skill)else 0) and 2)!=0
            val favored=if(opening)card.optInt("color")==6||trait?.poise==true
                else card.optInt("color")==4||rupture
            return damage*(if(favored)1.30 else 1.0)
        }
        val baseline=score(chosen)
        if(baseline<0)return null
        if(row.optInt("incoming")!=0) {
            // Against the follow-up cuts keep the target fixed. Never trade a
            // winning clash for the damage bonus, or sacrifice the last safe
            // response when a red coin can still finish the acting unit.
            if(row.optInt("incoming")!=1)return null
            val attack=SmartEncounter.incoming(row).singleOrNull()?.takeIf{
                it.optInt("action")==current && it.opt("clashing")==true && !SmartEncounter.area(it) &&
                    !CruiseSmartClash.green(it)
            }?:return null
            val sp=row.getInt("sanity")
            val hp=row.optInt("hp")+row.optInt("shield").coerceAtLeast(0)
            val reference=CruiseSmartClash.forecast(chosen,sp,attack)?:return null
            if(reference.incoming>hp*.45||reference.win<.65)return null
            val better=hand.asSequence().filter{it!==chosen && score(it)>baseline*1.12}.mapNotNull{card->
                val forecast=CruiseSmartClash.forecast(card,sp,attack)?:return@mapNotNull null
                if(forecast.win+1e-6<reference.win || forecast.incoming>reference.incoming+.01 ||
                    forecast.outgoing+1e-6<reference.outgoing)return@mapNotNull null
                card
            }.maxByOrNull(::score)?:return null
            return SmartEncounter.Choice(card=better)
        }
        val alternative=hand.maxByOrNull(::score)?:return null
        val best=if(score(alternative)>baseline*1.05)alternative else chosen
        var target=0
        if(phase==Phase.Mark && mark.none{it.optInt("action")==current}) {
            val markedActions=mark.mapTo(mutableSetOf()){it.optInt("action")}
            // Enough commitments to finish a wounded target? Leave remaining
            // unopposed attacks on the boss. Do not retarget any guarded link.
            val coverage=order.filter{it.optInt("targetAction") in markedActions && !it.optBoolean("selectedDefense")}
                .sumOf { ally->
                    val card=SmartPlanner.rows(ally.optJSONArray("hand")).singleOrNull{it.optInt("id")==ally.optInt("picked")}
                    if(card==null||!ally.has("sanity"))0.0 else CruiseSmartClash.damage(card,ally.optInt("sanity"))?:0.0
                }
            val hp=mark.maxOf{it.optInt("hp")+it.optInt("shield")}
            val free=order.filter { it.optInt("action") !in reserved && it.optInt("incoming",-1)==0 &&
                it.optInt("targetAction") !in markedActions && it.optBoolean("playable") && !it.optBoolean("selectedDefense") }
            val rank=free.indexOfFirst{it.optInt("action")==row.optInt("action")}
            if(coverage<hp && rank in 0..1) {
                val protected=order.flatMap { SmartEncounter.incoming(it) }.filter{it.optBoolean("clashing")}
                    .mapTo(mutableSetOf()){it.optInt("action")}
                val safe=mark.filter{it.optInt("action") !in protected}
                target=safe.getOrNull(rank)?.optInt("action")?:safe.firstOrNull()?.optInt("action")?:0
            }
        }
        // On the duel turn every connecting attack matters. A matching card
        // is also a positive keep decision: don't replace it with setup defense.
        if(target==0 && best===chosen && phase!=Phase.Duel && phase!=Phase.Shield)return null
        return SmartEncounter.Choice(card=best,target=target)
    }
}
