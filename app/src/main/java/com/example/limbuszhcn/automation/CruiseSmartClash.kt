package com.example.limbuszhcn.automation

import org.json.JSONObject
import kotlin.math.max
import java.util.IdentityHashMap

/** Forecast the observable part of a clash, not skill scripts. One failed roll
 * takes one die out of the clash. Cracked dice can still contribute to damage.
 * A tie goes back to the same state, so it is conditioned out analytically. */
internal object CruiseSmartClash {
    data class Forecast(val win:Double,val incoming:Double,val outgoing:Double)

    // Two sorted runs (tails and heads) merge in O(k), even for negative
    // scales. Collapse equal powers, never the coin count or the unclamped value.
    private class Roll(val power:IntArray,val mass:DoubleArray,val size:Int) {
        fun add(scale:Int,p:Double):Roll? {
            val capacity=minOf(size*2,96)
            val values=IntArray(capacity)
            val weights=DoubleArray(capacity)
            var tails=0
            var heads=0
            var n=0
            while(tails<size || heads<size) {
                if(n==capacity)return null
                val a=if(tails<size)power[tails] else Int.MAX_VALUE
                val b=if(heads<size)power[heads]+scale else Int.MAX_VALUE
                values[n]=minOf(a,b)
                if(a<=b)weights[n]+=mass[tails++]*(1-p)
                if(b<=a)weights[n]+=mass[heads++]*p
                n++
            }
            return Roll(values,weights,n)
        }

        // P(A > B). Strict comparison leaves ties out, including distinct
        // negative powers that both resolve to zero. Reverse for P(B > A).
        fun beats(other:Roll,modifier:Int):Double {
            var below=0.0
            var win=0.0
            var j=0
            for(i in 0 until size) {
                val score=power[i].coerceAtLeast(0)+modifier
                while(j<other.size && other.power[j].coerceAtLeast(0)<score)below+=other.mass[j++]
                win+=mass[i]*below
            }
            return win
        }
    }

    private class Side(
        val rolls:List<Roll>,
        val damage:DoubleArray,
        val level:Int?
    )
    fun forbidden(skill:JSONObject) = skill.optBoolean("support") || skill.optBoolean("allyRisk") ||
        skill.optBoolean("special")
    fun canClash(skill:JSONObject) = !forbidden(skill) && !skill.optBoolean("noDuel") && skill.optBoolean("duel",true)
    fun green(skill:JSONObject)=hasGrade(skill,99)
    fun red(skill:JSONObject)=hasGrade(skill,2)||(skill.optBoolean("red")&&!green(skill)&&!skill.has("grades"))
    private fun hasGrade(card:JSONObject,grade:Int):Boolean {
        val a=card.optJSONArray("grades")?:return false
        return a.length() in 1..12 && a.length()==card.optInt("coins")&&(0 until a.length()).any{a.optInt(it)==grade}
    }

    // Rules, cover and ally planning can ask for the same distribution.
    // Only share immutable observations during this synchronous decision.
    private class Entry(val sanity:Int,val green:Boolean,val value:Side?)
    private val current=ThreadLocal<IdentityHashMap<JSONObject,Entry>>()
    fun <T> decide(block:()->T):T {
        if(current.get()!=null)return block()
        current.set(IdentityHashMap())
        return try { block() } finally { current.remove() }
    }

    private fun side(card:JSONObject,sanity:Int,opposedByGreen:Boolean):Side? {
        val memo=current.get()?:return build(card,sanity,opposedByGreen)
        val previous=memo[card]
        if(previous!=null&&previous.sanity==sanity&&previous.green==opposedByGreen)return previous.value
        val value=build(card,sanity,opposedByGreen)
        if(memo.size<128)memo[card]=Entry(sanity,opposedByGreen,value)
        return value
    }

    private fun build(card:JSONObject,sanity:Int,opposedByGreen:Boolean):Side? {
        val n=card.optInt("coins")
        val base=card.optInt("power",-1)
        val scales=card.optJSONArray("scales")
        val grades=card.optJSONArray("grades")
        if(n !in 1..12||sanity !in -45..45||base !in 0..200||
            (scales!=null&&scales.length()!=n)||(grades!=null&&grades.length()!=n))return null
        val p=(50+sanity)*.01
        val mass=ArrayList<Roll>(n+1)
        mass+=Roll(intArrayOf(base),doubleArrayOf(1.0),1)
        val hits=DoubleArray(n+1)
        var expected=base.toDouble()
        var residual=0
        for(i in 1..n) {
            val sign=scales?.optInt(i-1,101)?:card.optInt("scale",101)
            val grade=grades?.optInt(i-1,-1)?:if(i==1&&card.optBoolean("red"))2 else 1
            if(sign !in -100..100||grade!=1&&grade!=2&&grade!=99)return null
            mass+=mass.last().add(sign,p)?:return null
            expected+=p*sign
            hits[i]=hits[i-1]+expected.coerceAtLeast(0.0)
            if(grade==99||grade==2&&!opposedByGreen)residual++
        }
        // Deal only residual hits on clash loss. No damage credit for red coins
        // against Excision. Mixed grades and on-hit effects are estimates.
        hits[0]=residual*base+p*residual*(residual+1)/2.0
        val resist=listOf("physicalResist","sinResist").sumOf {
            val d=card.optDouble(it,1.0).takeIf{v->v.isFinite()&&v in 0.0..10.0}?:1.0
            if(d<1)(d-1)*.5 else d-1
        }
        for(i in hits.indices)hits[i]*=max(.05,1+resist)
        return Side(mass,hits,card.optInt("offense",-1).takeIf{it in 0..1500})
    }

    fun damage(skill:JSONObject,sanity:Int):Double?=side(skill,sanity,false)?.damage?.last()
    fun enemySanity(skill:JSONObject)=if(skill.optBoolean("hasSanity",true))skill.optInt("sanity",-100) else 0

    fun forecast(card:JSONObject,sanity:Int,enemy:JSONObject):Forecast? {
        if(!canClash(card)||!canClash(enemy))return null
        val a=side(card,sanity,green(enemy))?:return null
        val b=side(enemy,enemySanity(enemy),green(card))?:return null
        val modifier=if(a.level!=null&&b.level!=null)(a.level-b.level)/3 else 0
        val n=a.rolls.lastIndex
        val m=b.rolls.lastIndex
        val odds=Array(n+1){DoubleArray(m+1)}
        odds[n][m]=1.0
        // Iterate downwards so both successor states still include every
        // possible predecessor. Avoid recursion and bounded-retry bias.
        for(i in n downTo 1)for(j in m downTo 1) {
            val path=odds[i][j]
            if(path==0.0)continue
            val win=a.rolls[i].beats(b.rolls[j],modifier)
            val loss=b.rolls[j].beats(a.rolls[i],-modifier)
            if(win+loss<1e-10)return null
            odds[i][j-1]+=path*win/(win+loss)
            odds[i-1][j]+=path*loss/(win+loss)
        }
        val wins=(1..n).sumOf{odds[it][0]}.coerceIn(0.0,1.0)
        val received=(0..m).sumOf{j->if(j==0)wins*b.damage[0] else odds[0][j]*b.damage[j]}
        val dealt=(1..n).sumOf{i->odds[i][0]*a.damage[i]}+(1-wins)*a.damage[0]
        return Forecast(wins,received,dealt)
    }

    fun estimate(card:JSONObject,sanity:Int,enemy:JSONObject)=forecast(card,sanity,enemy)?.win
}
