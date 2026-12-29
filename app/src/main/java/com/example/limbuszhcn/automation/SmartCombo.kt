package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusEgoInput
import org.json.JSONObject
import kotlin.math.min

/** Automatic orders are candidates. Re-price them on the selected hand, not
 * when loading a team or opening the app. Explicit E.G.O orders never enter here. */
internal object SmartCombo {
    data class Pick(val index:Int, val action:Int, val rule:CruiseEgoRule, val gain:Double)
    private fun rows(o:JSONObject,key:String)=SmartPlanner.rows(o.optJSONArray(key))
    private val clash=CruiseSmartClash

    // A conservative preflight only. resolveMode re-prices the actual card
    // with the actual field (including assistants) before every touch.
    fun singleStarter(m:JSONObject,faust:JSONObject,opts:CruiseBattleOptions):Boolean {
        // GetHpRatioInt returns basis points (full HP is 10000 on b509).
        // A raw 100 is critical health, not 100%. Never guess a second unit.
        if(!opts.smart.enabled||opts.smart.scripted||m.opt("hasBoss")!=false||!m.optBoolean("ordinaryNode")||
            m.optInt("waveCount")!=1||faust.optInt("identity")!=10212||faust.opt("blocked")!=false||
            m.optInt("rabbitHp") !in 8500..10000||opts.egoRules.any{it.identity==10212})return false
        val r=opts.smart.rules.singleOrNull{it.family==SmartFamily.Rabbit}?:return false
        if(!r.enabled||!r.rabbitSprint||!r.soloBurst||r.venue==SmartVenue.Outside||r.from!=1||
            r.encounter==CruiseEgoEncounter.Focused||!r.appliesTo(setOf(10212))||
            m.optInt("rabbitSp",-100) !in (38+r.threshold)..45)return false
        val stock=m.optJSONArray("hollowStock")?:return false
        val equipped=faust.optJSONArray("egos")?:return false
        return stock.length()==3&&stock.optInt(0)>=3&&stock.optInt(1)>=6&&stock.optInt(2)>=3&&
            (0 until equipped.length()).any{equipped.optInt(it)==20211}
    }

    private fun enemyCount(b:JSONObject,team:List<JSONObject>):Int {
        val observed=b.optInt("enemyCount")
        if(observed in 1..64)return observed
        // Multiple speed slots do not imply multiple enemies. In a focused
        // fight even distinct target units may be parts of a single enemy.
        if(b.optBoolean("focused",true))return 0
        val bodies=team.map{it.optInt("targetUnit")}+
            team.flatMap{SmartEncounter.incoming(it)}.map{it.optInt("actor")}
        return bodies.filter{it!=0}.distinct().size
    }

    fun choose(b:JSONObject,opts:CruiseBattleOptions,first:Int,uses:JSONObject,done:JSONObject,hand:JSONObject?):Pick? =
        CruiseSmartClash.decide { evaluate(b,opts,first,uses,done,hand) }

    private fun evaluate(b:JSONObject,opts:CruiseBattleOptions,first:Int,uses:JSONObject,done:JSONObject,hand:JSONObject?):Pick? {
        HelmSupport.choose(b,opts,first,uses,done,hand)?.let{return it}
        val policy=opts.smart
        val rules=opts.egoRules
        if(!policy.enabled||first !in rules.indices||!b.optBoolean("defenseComplete")||
            !b.optBoolean("turnKnown")||!b.has("focused")||!b.optBoolean("selectedAll"))return null
        val mirror=SmartVenue.Mirror.accepts(b)
        if(!mirror&&!SmartVenue.Outside.accepts(b))return null
        val team=rows(b,"defenseSlots")
        val round=b.optInt("round")
        val deployed=team.map{it.optInt("identity")}.toSet()
        val ryoshu=deployed==setOf(10415)
        val family=if(ryoshu)SmartFamily.Solo else SmartFamily.Rabbit
        val mode=policy.rules.singleOrNull{it.family==family&&it.enabled}?:return null
        if(ryoshu&&(!mode.soloUnstable||rules.indices.filter{it>=first&&rules[it].identity==10415}
                .sumOf{uses.optInt(it.toString())}>=mode.limit))return null
        if(!ryoshu&&10212 !in deployed||team.size!=b.optInt("slotCount")||!mode.venue.accepts(b)||
            !mode.appliesTo(deployed)||round !in mode.from..mode.to||!b.optBoolean("tactics"))return null
        val solo=team.all{it.optInt("unit")!=0&&it.optInt("unit")==team.first().optInt("unit")}
        if((mode.solo||ryoshu)&&!solo||mode.encounter!=CruiseEgoEncounter.Any&&
            b.optBoolean("focused")!=(mode.encounter==CruiseEgoEncounter.Focused))return null
        val ego=b.optJSONObject("ego")?:return null
        val slots=rows(ego,"slots")
        // The actual equipped E.G.O is necessary even when a partner has a
        // usable card. A manual order does not consent to a second automatic one.
        if(!ryoshu&&slots.none{it.optInt("identity")==10212&&rows(it,"candidates").any{c->c.optInt("id")==20211}}||
            slots.any{it.optInt("selected")!=0}||done.keys().asSequence().any{done.optString(it)=="selected"})return null
        val enemies=enemyCount(b,team)
        if(enemies==0)return null
        val waves=b.optInt("waves")
        val wave=b.optInt("waveIndex",-1)
        val reserve=waves>1&&(wave<0||wave<waves-1)
        val before=policy.rules.takeWhile{it.family!=family}.filter{
            it.enabled&&it.venue.accepts(b)&&it.appliesTo(deployed)
        }
        val moves=hand?.let{rows(it,"moves")}.orEmpty()
        var winner:Pick?=null
        for(index in first..rules.lastIndex) {
            val base=rules[index]
            if(done.has(index.toString())||uses.optInt(index.toString())>=base.maxUses||
                round !in base.fromTurn..base.toTurn)continue
            if(if(ryoshu)base.identity!=10415||!base.soloUnstable else base.ego !in setOf(20211,20510,20107))continue
            // Don't drain the colours for Hollow or play multiple long
            // animations on a routine wave. Focused fights keep partner tools.
            if(mode.rabbitSprint&&mirror&&!b.optBoolean("focused")&&base.ego!=20211)continue
            for(slot in slots) {
                val action=slot.optInt("action")
                if(action==0||slot.optInt("identity")!=base.identity||LimbusEgoInput.isForcedSlot(slot))continue
                val row=team.singleOrNull{it.optInt("action")==action&&it.optInt("identity")==base.identity}?:continue
                if(!row.optBoolean("playable")||row.optBoolean("selectedDefense")||row.optInt("hp")<=0||
                    row.optBoolean("targetDefense")||row.optString("targetKind")=="COUNTER")continue
                val ordinal=team.takeWhile{it!==row}.count{it.optInt("unit")==row.optInt("unit")}+1
                if(before.any{it.family==SmartFamily.Personal&&SmartPlanner.matches(it,row,b,ordinal,solo,team)})continue
                if(moves.any{m->m.optInt("action")==action&&(m.optBoolean("cover")||m.optBoolean("guard")||
                        before.any{it.family.title==m.optString("source")})})continue
                val threats=SmartEncounter.incoming(row)
                if(threats.size!=row.optInt("incoming",-1)||threats.any{clash.forbidden(it)||clash.green(it)||
                        clash.red(it)||!clash.canClash(it)||SmartEncounter.area(it)})continue
                val candidate=rows(slot,"candidates").singleOrNull{it.optInt("id")==base.ego}?:continue
                if(candidate.optBoolean("equipped"))continue
                val picked=rows(row,"hand").singleOrNull{it.optInt("id")==row.optInt("picked")}?:continue
                if(ryoshu&&(picked.optInt("skill")==1041507||rows(row,"hand").any{it.optInt("skill")==1041507}||
                    moves.any{it.optInt("action")==action&&it.optString("source")==SmartFamily.Solo.title}))continue
                val sp=row.optInt("sanity",-100)
                val normal=clash.damage(picked,sp)?:continue
                if(clash.forbidden(picked)||row.optInt("targetHp")<=0)continue
                val hp=row.optInt("targetHp")+row.optInt("targetShield")
                if(enemies==1&&normal>=hp)continue
                val normalTotal=min(normal,hp.toDouble())*min(enemies,picked.optInt("weight",1).coerceAtLeast(1))
                val awake=base.copy(mode=CruiseEgoMode.Awakening,soloOnly=false,soloUnstable=false,shortage=CruiseEgoShortage.Retry)
                val burst=mirror&&mode.soloBurst&&solo&&base.ego==20211&&enemies>=2&&!b.optBoolean("focused")
                val choices=if(ryoshu)listOf(base) else if(burst)listOf(awake,awake.copy(mode=CruiseEgoMode.StableOverclock,soloUnstable=mode.soloUnstable,
                    soloOnly=true,shortage=CruiseEgoShortage.Skip)) else listOf(awake)
                for(rule in choices) {
                    if(!CruiseEgo.usable(candidate,rule))continue
                    val live=candidate.optJSONObject(if(rule.soloOnly)"overclock" else "awakening")?:continue
                    val after=live.optInt("sanityAfter",-100)
                    if(after !in rule.minSanityAfter..45)continue
                    val model=live.optJSONObject("roll")?:continue
                    // Only after resolveMode has proved a single actor including
                    // assistants can the forecast discount the friendly-fire flag.
                    val card=if(rule.soloOnly)JSONObject(model.toString()).put("allyRisk",false) else model
                    if(clash.forbidden(card))continue
                    val raw=clash.damage(card,after)?:continue
                    val weight=card.optInt("weight")
                    if(weight<=0)continue
                    val direct=threats.singleOrNull{it.optInt("action")==row.optInt("targetAction")&&it.optBoolean("clashing")}
                    // Hollow's setup has no direct target. Don't sacrifice a
                    // clash for it and don't count the follow-up as immediate damage.
                    val setup=rule.ego==20211&&!rule.soloOnly&&card.optBoolean("noDuel")&&weight==1
                    if(setup&&(!mirror||enemies<3||threats.isNotEmpty()||reserve||round>=mode.to))continue
                    if(!mirror&&!ryoshu&&(enemies<3||reserve||b.optBoolean("focused")||after<15))continue
                    val clashDelta=if(direct!=null) {
                        val ordinary=clash.forecast(picked,sp,direct)?:continue
                        val special=clash.forecast(card,after,direct)?:continue
                        if(special.win+.05<ordinary.win||special.incoming>=row.optInt("hp")*.55)continue
                        (special.win-ordinary.win)*60
                    } else 0.0
                    if(enemies==1&&(direct==null||clashDelta<12))continue
                    // The opportunity cost rises before another wave and when
                    // outside a mirror run. Require a material gain over the
                    // selected ordinary skill, not simply a castable E.G.O.
                    val value=if(setup)raw*min(enemies,4)*.50 else min(raw,hp.toDouble())*min(enemies,weight)
                    val cost=(sp-after).coerceAtLeast(0)*(if(mirror).30 else .80)+
                        (if(reserve)18 else 0)+(if(rule.soloOnly)8 else 0)
                    val openingSweep=mode.rabbitSprint&&rule.soloOnly&&round==1&&weight>=enemies&&
                        enemies>=3&&raw>=normal&&clashDelta>=0
                    val gain=value+clashDelta-normalTotal-cost+(if(openingSweep)cost else 0.0)
                    if(gain>(if(mirror)3.0 else 15.0)&&gain>(winner?.gain?:0.0))
                        winner=Pick(index,action,rule,gain)
                }
            }
        }
        return winner
    }
}
