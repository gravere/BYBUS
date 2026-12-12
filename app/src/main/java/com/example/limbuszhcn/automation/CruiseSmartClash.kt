package com.example.limbuszhcn.automation

import org.json.JSONObject

/** One clash roll at the observed sanity, with independent heads. Does not
 * invent conditional effects or model special re-used coins. */
internal object CruiseSmartClash {
    private fun roll(card:JSONObject,sanity:Int):Map<Int,Double>? {
        if(sanity !in -45..45||!card.has("power")||!card.has("scale"))return null
        val n=card.optInt("coins")
        if(n !in 1..20)return null
        val sign=card.optInt("scale")
        val base=card.optInt("power")
        if(sign !in -100..100||base !in 0..200)return null
        val p=(50+sanity)*.01
        val mass=mutableMapOf(base to 1.0)
        repeat(n) {
            val prior=mass.toMap()
            mass.clear()
            for((power,probability) in prior) {
                mass[power]=(mass[power]?:0.0)+probability*(1-p)
                mass[power+sign]=(mass[power+sign]?:0.0)+probability*p
            }
        }
        return mass
    }

    fun estimate(card:JSONObject,sanity:Int,enemy:JSONObject):Double? {
        val ours=roll(card,sanity)?:return null
        val theirs=roll(enemy,enemy.optInt("sanity",-100))?:return null
        var win=0.0;var loss=0.0
        for((a,p) in ours)for((b,q) in theirs) {
            if(a>b)win+=p*q else if(a<b)loss+=p*q
        }
        return if(win+loss<1e-8)null else win/(win+loss)
    }
}