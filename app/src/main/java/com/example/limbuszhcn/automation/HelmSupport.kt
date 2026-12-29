package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusEgoInput
import org.json.JSONObject

/** Recovery is opt-in. Registering an equipped skill requests observation only.
 * The actual decision belongs to the final hand, after manual and fixed orders. */
internal object HelmSupport {
    private val teamHealth=setOf(20202,21205)
    // Awakening effects with an ally heal, including Lantern and the
    // scissors. Exclude kill-only and resource-conditional effects.
    private val pairHealth=setOf(20503,20905,20209,20807,20907,20908,20909,21004,21109)
    private val sanity=setOf(20201,20704,20805,21009,21105,21206)
    private val ids=teamHealth+pairHealth+sanity
    private fun rows(o:JSONObject,k:String)=SmartPlanner.rows(o.optJSONArray(k))
    private fun rule(b:JSONObject,p:SmartPolicy):SmartRule? {
        if(!p.enabled||p.scripted||!SmartVenue.Mapping.accepts(b)||b.opt("focused")!=true ||
            !b.optBoolean("tactics")||!b.optBoolean("turnKnown"))return null
        return p.rules.firstOrNull{it.family==SmartFamily.Response&&it.enabled}
            ?.takeIf{it.recoveryEgo && it.venue.accepts(b) && it.move==SmartMove.Adaptive &&
                it.target==SmartTarget.Game && it.encounter!=CruiseEgoEncounter.Normal &&
                b.optInt("round") in it.from..it.to}
    }
    fun observe(s:JSONObject,b:JSONObject,opts:CruiseBattleOptions):Boolean {
        val rule=rule(b,opts.smart)?:return false
        val team=rows(b,"defenseSlots")
        if(!rule.appliesTo(team.mapTo(mutableSetOf()){it.optInt("identity")}))return false
        val n=opts.egoRules.size
        val added=s.optInt("smartGenerated").coerceIn(0,n)
        val user=opts.egoRules.take(n-added)
        if(user.isNotEmpty()||n>=24)return false
        val new=mutableListOf<CruiseEgoRule>()
        for(row in team.distinctBy{it.optInt("identity")}) {
            val id=row.optInt("identity")
            val list=row.optJSONArray("egos")?:continue
            if(id/100 !in 101..112||id%100==0 || list.length() !in 1..10)continue
            for(i in 0 until list.length()){
                val ego=list.optInt(i)
                if(ego !in ids||ego/100%100!=id/100%100||opts.egoRules.any{it.ego==ego}||
                    new.any{it.ego==ego}||new.size+n>=24)continue
                new+=CruiseEgoRule(id,ego,encounter=CruiseEgoEncounter.Focused,fromTurn=rule.from,
                    toTurn=rule.to,maxUses=3,minSanityAfter=10)
            }
        }
        if(new.isEmpty())return false
        s.put("battleOptions",opts.copy(egoRules=opts.egoRules+new).json()).put("smartGenerated",added+new.size)
        return true
    }

    fun choose(b:JSONObject,opts:CruiseBattleOptions,first:Int,uses:JSONObject,done:JSONObject,hand:JSONObject?):SmartCombo.Pick? {
        if(first!=0 || !b.optBoolean("active") || !b.optBoolean("defenseComplete") ||
            !b.optBoolean("selectedAll") || b.optBoolean("guardDrawing") || b.optInt("egoAnimation")!=0)return null
        val mode=rule(b,opts.smart)?:return null
        val team=rows(b,"defenseSlots")
        val actors=team.filter{it.optInt("unit")!=0 && it.optInt("hp")>0}.distinctBy{it.optInt("unit")}
        if(team.size!=b.optInt("slotCount")||actors.size<2||!mode.appliesTo(actors.mapTo(mutableSetOf()){it.optInt("identity")}))return null
        val slots=rows(b.optJSONObject("ego")?:return null,"slots")
        if(slots.isEmpty()||slots.any{it.optInt("selected")!=0}||
            done.keys().asSequence().any{done.optString(it)=="selected"})return null
        fun low(actor:JSONObject,pct:Int)=actor.optInt("maxHp")>0&&actor.optInt("hp")*100L<=actor.optInt("maxHp")*pct.toLong()
        val critical=actors.count{low(it,50)}
        val injured=actors.count{low(it,76)}
        val distressed=actors.count{it.optBoolean("hasSanity",true)&&it.optInt("sanity",46) in -45..10}
        val bleeding=actors.count {row->rows(row,"effects").any {
            it.optString("key")=="Laceration" && it.optInt("stack")>=8 && it.optInt("turn")>0
        }}
        if(critical==0&&injured<3&&distressed<3&&(bleeding<2||injured<2))return null
        val moves=hand?.let{rows(it,"moves")}.orEmpty()
        var choice:SmartCombo.Pick?=null
        for((index,cast) in opts.egoRules.withIndex()){
            if(cast.ego !in ids||cast.mode!=CruiseEgoMode.Awakening||cast.allowFriendlyFire||cast.ignoreSanityThreshold||
                done.has(index.toString())||uses.optInt(index.toString())>=cast.maxUses||
                !cast.matches(b.getInt("round"),null,true))continue
            for(slot in slots) {
                val action=slot.optInt("action")
                if(action==0||slot.optInt("identity")!=cast.identity||LimbusEgoInput.isForcedSlot(slot))continue
                val row=team.singleOrNull{it.optInt("action")==action&&it.optInt("identity")==cast.identity}?:continue
                if(!row.optBoolean("playable")||row.optBoolean("selectedDefense")||row.optBoolean("erodedThisTurn")||
                    row.optInt("targetAction")==0 || row.optInt("picked")==0 || row.optInt("hp")<=0 ||
                    row.optBoolean("targetDefense")||row.optString("targetKind")=="COUNTER")continue
                val order=team.takeWhile{it!==row}.count{it.optInt("unit")==row.optInt("unit")}+1
                if(!SmartPlanner.matches(mode,row,b,order,false,team) || opts.smart.rules.any{
                    it.enabled && it.family==SmartFamily.Personal && SmartPlanner.matches(it,row,b,order,false,team)
                })continue
                if(moves.any{it.optInt("action")==action&&(it.optBoolean("ordered")||it.optBoolean("guard")||it.optBoolean("cover"))})continue
                val need=when(cast.ego){
                    in teamHealth->if(critical>0||injured>=3||bleeding>=2&&injured>=2||cast.ego==20202&&distressed>=3)
                        30+8*injured+critical*15+(if(cast.ego==20202)distressed*7 else 0) else 0
                    in pairHealth->if(actors.any{it.optInt("unit")!=row.optInt("unit")&&low(it,48)})40+critical*10 else 0
                    in sanity->if(distressed>=3)10+distressed*7 else 0
                    else->0
                }
                if(need==0)continue
                val card=rows(slot,"candidates").singleOrNull{it.optInt("id")==cast.ego}?:continue
                if(card.optBoolean("equipped")||!CruiseEgo.usable(card,cast))continue
                val live=card.optJSONObject("awakening")?:continue
                val after=live.optInt("sanityAfter",-100)
                if(after !in maxOf(10,cast.minSanityAfter)..45||live.opt("friendlyFire")!=false)continue
                val model=live.optJSONObject("roll")?:continue
                if(CruiseSmartClash.forbidden(model))continue
                val incoming=SmartEncounter.incoming(row)
                if(incoming.size!=row.optInt("incoming",-1))continue
                val original=rows(row,"hand").singleOrNull{it.optInt("id")==row.optInt("picked")}?:continue
                if(original.optBoolean("ordered"))continue
                val direct=incoming.singleOrNull{it.optInt("action")==row.optInt("targetAction")&&it.optBoolean("clashing")}
                if(direct!=null) {
                    val old=CruiseSmartClash.estimate(original,row.optInt("sanity",-100),direct)?:continue
                    val win=CruiseSmartClash.estimate(model,after,direct)?:continue
                    if(win<.55||win+.05<old)continue
                }else if(incoming.isNotEmpty())continue
                val gain=need+after/20.0
                if(gain>(choice?.gain?:0.0))choice=SmartCombo.Pick(index,action,cast,gain)
            }
        }
        return choice
    }
}
