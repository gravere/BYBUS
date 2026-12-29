package com.example.limbuszhcn.automation

import org.json.JSONObject
import kotlin.math.max

/** Works on actions, not personality or enemy IDs. A missing observation is
 * different from a confirmed zero. An unknown encounter keeps the game plan. */
internal object SmartEncounter {
    data class Choice(val card:JSONObject?=null,val defend:Boolean=false,val target:Int=0)
    private val clash=CruiseSmartClash
    fun incoming(row:JSONObject)=SmartPlanner.rows(row.optJSONArray("threats"))
    fun area(t:JSONObject)=t.optInt("weight")>1||t.optBoolean("area")||t.optBoolean("multi")
    private fun usable(c:JSONObject)=!clash.forbidden(c)&&c.optInt("id")!=0
    private fun health(row:JSONObject)=row.optInt("hp")+row.optInt("shield").coerceAtLeast(0)
    private fun expected(t:JSONObject)=clash.damage(t,clash.enemySanity(t))
    private fun severe(t:JSONObject)=area(t)||clash.green(t)||clash.red(t)||!clash.canClash(t)
    private fun incomingRisk(t:JSONObject):Double {
        val raw=expected(t)?:return 0.0
        val weight=if(area(t))t.optInt("weight").coerceIn(2,7) else 1
        return raw*(1+.18*(weight-1))*(if(clash.green(t))1.35 else if(clash.red(t))1.15 else 1.0)
    }

    private fun guardHelps(row:JSONObject,enemy:JSONObject,sp:Int,hit:Double):Boolean {
        val defense=row.optJSONObject("guardCard")?:return false
        val block=clash.damage(defense,sp)?:return false
        // A counter does not block the hit. Don't invent an evade if the
        // portrait's defense has not been read or if its roll is inadequate.
        return when(defense.optString("kind")) {
            "GUARD"->block>0&&health(row)+block>hit
            "EVADE"->block>=hit/enemy.optInt("coins").coerceAtLeast(1)
            else->false
        }
    }

    fun response(row:JSONObject,hand:List<JSONObject>,picked:JSONObject?,onlyDanger:Boolean):Choice? {
        if(picked==null||!usable(picked)||!row.has("sanity")||health(row)<=0)return null
        val sp=row.optInt("sanity")
        val threats=incoming(row)
        if(threats.isEmpty()||threats.size!=row.optInt("incoming")||threats.any{clash.forbidden(it)})return null
        val direct=threats.singleOrNull{it.optInt("action")==row.optInt("targetAction")}
        val most=threats.maxByOrNull(::incomingRisk)?:return null
        val raw=threats.sumOf{expected(it)?:return null}
        val dangerous=threats.any(::severe)||threats.size>1||raw>=health(row)*.70
        if(onlyDanger&&!dangerous)return null
        // No mathematical clash when the move cannot be contested or when
        // this slot is attacking somebody else.
        if(direct==null||!clash.canClash(direct)||!direct.optBoolean("clashing",true)) {
            if(raw>=health(row)*.50&&guardHelps(row,most,sp,raw))return Choice(defend=true)
            return if(dangerous)Choice(picked) else null
        }
        val extra=(raw-(expected(direct)?:return null)).coerceAtLeast(0.0)
        val values=hand.filter(::usable).mapNotNull{c->clash.forecast(c,sp,direct)?.let{c to it}}
        val current=values.singleOrNull{it.first===picked}?.second?:return null
        if(values.size!=hand.size)return null
        fun utility(f:CruiseSmartClash.Forecast):Double {
            val left=health(row)-extra-f.incoming
            val survival=if(left<=0) -120.0 else 0.0
            return f.win*(if(area(direct))180.0 else 95.0)+.22*f.outgoing-
                (if(clash.green(direct)||health(row)<raw)2.0 else 1.0)*f.incoming+survival
        }
        val (best,forecast)=values.maxByOrNull{utility(it.second)}?:return null
        val receive=forecast.incoming+extra
        // Even a winning clash may leave a lethal cracked coin. Prefer a real
        // guard or evade when this is a single-target attack. Don't drop an
        // area clash just to shield one unit.
        if(threats.none(::area)&&receive>=health(row)*.72&&guardHelps(row,most,sp,receive))
            return Choice(defend=true)
        if(best!==picked&&utility(forecast)>utility(current)+2.0)return Choice(best)
        // Protect the original favorable clash from a lower-priority combo.
        return Choice(picked)
    }

    /** No duel: compare the damage on the actual target, not raw skill tier.
     * Never assume another target shares this target's resistances. */
    fun damageChoice(row:JSONObject,hand:List<JSONObject>,picked:JSONObject?):JSONObject? {
        if(picked==null||!usable(picked)||row.optInt("targetAction")==0||row.optInt("incoming",-1)!=0||
            !row.has("sanity")||row.optBoolean("targetDefense")||row.optString("targetKind") in setOf("GUARD","COUNTER","EVADE")||
            row.optInt("targetHp")<=0||hand.any{it.optInt("weight")>1||it.optBoolean("area")})return null
        val hits=hand.filter(::usable).mapNotNull{c->clash.damage(c,row.getInt("sanity"))?.let{c to it}}
        if(hits.size!=hand.size)return null
        val original=hits.singleOrNull{it.first===picked}?.second?:return null
        val best=hits.maxByOrNull{it.second}?:return null
        val hp=row.optInt("targetHp")+row.optInt("targetShield")
        if(original>=hp||best.first===picked)return null
        return best.first.takeIf{best.second>=hp||best.second>original*1.20+1}
    }

    /** One assistant per exposed enemy action and one action per assistant.
     * Match all eligible pairs jointly. Slots already in a clash never move. */
    fun cover(all:List<JSONObject>,targets:List<JSONObject>,helpers:List<JSONObject>,threshold:Int,
              reopened:Set<Int>?=null,keepIncoming:Set<Int> = emptySet()):Map<Int,Choice> {
        if(helpers.isEmpty()||helpers.size>12||all.size>24)return emptyMap()
        val covered=all.map{it.optInt("targetAction")}.toSet()
        val attacks=all.flatMap{owner->incoming(owner).map{owner to it}}
        val open=attacks.filter{(owner,t)->
            val id=t.optInt("action")
            val guard=owner.optJSONObject("guardCard")?.optString("kind")
            id!=0&&(reopened?.contains(id) ?: (id !in covered))&&owner.optInt("action") !in keepIncoming&&
                (!owner.optBoolean("selectedDefense")||guard=="GUARD")&&
                health(owner)>0&&t.optBoolean("duel")&&clash.canClash(t)&&t.optBoolean("redirect")&&
                !t.optBoolean("random")&&!t.optBoolean("clashing")&&t.has("speed")&&!clash.forbidden(t)&&
                attacks.count{it.second.optInt("action")==id}==1&&
                targets.singleOrNull{it.optInt("action")==id}?.optInt("control")?.let{it!=0}==true
        }.sortedByDescending{(_,t)->incomingRisk(t)}.take(12)
        if(open.isEmpty())return emptyMap()
        data class Edge(val column:Int,val action:Int,val card:JSONObject,val target:Int,val score:Double)
        // The same card is compared against several targets. Project it once.
        val neutralCards=java.util.IdentityHashMap<JSONObject,JSONObject>()
        fun neutral(s:JSONObject)=neutralCards.getOrPut(s){JSONObject().apply{
            for(key in listOf("coins","grades","scales","power","scale","offense","red","sanity","hasSanity"))
                if(s.has(key))put(key,s.get(key))
        }}
        val protected=attacks.mapTo(mutableSetOf()){it.second.optInt("action")}
        val edges=helpers.map{helper->
            val id=helper.optInt("action")
            val card=SmartPlanner.rows(helper.optJSONArray("hand")).singleOrNull{it.optInt("id")==helper.optInt("picked")}
            if(card==null||!usable(card)||card.optBoolean("noDuel")||!helper.has("sanity")||helper.optInt("incoming",-1)!=0||
                !helper.optBoolean("playable")||helper.optBoolean("selectedDefense")||health(helper)<=0||
                helper.optInt("targetAction")==0||helper.optInt("targetAction") in protected||card.optInt("weight")>1||card.optBoolean("area"))return@map emptyList()
            open.mapIndexedNotNull{index,(owner,t)->
                val target=t.getInt("action")
                val allowed=targets.single{it.optInt("action")==target}.optJSONArray("helpers")?:return@mapIndexedNotNull null
                if(allowed.length()>24||(0 until allowed.length()).none{allowed.optInt(it)==id}||
                    helper.optInt("speed")<=t.optInt("speed")||helper.optInt("unit")==owner.optInt("unit"))return@mapIndexedNotNull null
                // The native pair test was for the currently selected card. Use
                // that card, and discard resistance readings for the old pair.
                val f=clash.forecast(neutral(card),helper.optInt("sanity"),neutral(t))?:return@mapIndexedNotNull null
                if(f.win*100<threshold||f.incoming>=health(helper)*.65)return@mapIndexedNotNull null
                val value=incomingRisk(t)*f.win*(1+minOf(1.0,incomingRisk(t)/max(1,health(owner))))-f.incoming
                if(value<=0.0)null else Edge(index,id,card,target,value)
            }
        }
        if(edges.all{it.isEmpty()})return emptyMap()
        val states=1 shl open.size
        val values=DoubleArray(states){Double.NEGATIVE_INFINITY}
        values[0]=0.0
        val choices=Array(edges.size){IntArray(states){-1}}
        for((i,options) in edges.withIndex())for(mask in states-1 downTo 0) {
            if(!values[mask].isFinite())continue
            for((j,e) in options.withIndex()) {
                val next=mask or (1 shl e.column)
                if(next==mask||values[next]>=values[mask]+e.score)continue
                values[next]=values[mask]+e.score
                choices[i][next]=j
            }
        }
        var mask=values.indices.maxByOrNull{values[it]}?:return emptyMap()
        val result=mutableMapOf<Int,Choice>()
        for(i in edges.indices.reversed()){
            val edge=edges[i].getOrNull(choices[i][mask])?:continue
            result[edge.action]=Choice(edge.card,target=edge.target)
            mask=mask xor (1 shl edge.column)
        }
        return result
    }
}
