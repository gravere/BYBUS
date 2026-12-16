package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** The fourth shop can fund the final upgrades after, never before, crafting.
 * Read the complete shop inventory again at confirmation. No saved estimates
 * can authorize a sale or an upgrade. Prices below are planning thresholds. */
internal object RabbitWorkbench {
    private val goalIds=setOf(9070,9126,9065,9131)
    private val upgrades=listOf(9070,9065)
    // Disposable shadows I/II and the tutorial's spare Echo. Other off-system
    // gifts can still be valuable for energy, damage, or the last synthesis.
    private val spares=mapOf(9991 to 1,9992 to 2,9086 to 2)

    private fun complete(strategy:MirrorStrategy,rows:JSONArray?):List<JSONObject>? {
        if(strategy.guide!=MirrorGuide.Rabbit||strategy.fusion!=FusionPolicy.Off||
            strategy.fusionGoals.size!=goalIds.size||strategy.fusionGoals.map{it.gift}.toSet()!=goalIds||
            rows==null||rows.length() !in 4..300)return null
        val gifts=List(rows.length()){i->
            val row=rows.optJSONObject(i)?:return null
            if(row.optInt("slot",-1)!=i||row.optInt("gift")<=0||row.optInt("upgrade",-1) !in 0..10)return null
            row
        }
        if(goalIds.any{id->gifts.singleOrNull{it.optInt("gift")==id}?.optInt("tier")!=4})return null
        return gifts
    }

    fun reserve(strategy:MirrorStrategy,rows:JSONArray?):Int? {
        val gifts=complete(strategy,rows)?:return null
        if(!strategy.shop.enhance)return 0
        return upgrades.sumOf { id->
            val level=gifts.single{it.optInt("gift")==id}.getInt("upgrade")
            val target=strategy.shop.enhancementTarget(id)
            val first=if(level==0&&target>=1)100 else 0
            first+if(level<2&&target==2)200 else 0
        }
    }

    data class Shortfall(val need:Int,val spares:Set<Int>)

    fun shortfall(s:JSONObject,strategy:MirrorStrategy,progress:JSONObject,shop:JSONObject):Shortfall? {
        val rules=strategy.shop
        if(MirrorGuide.active(s)!=MirrorGuide.Rabbit||s.optInt("mirrorFloor",-1)!=3||
            !rules.sellSpare||rules.maxSales<1||progress.optInt("sold")!=0||progress.optBoolean("sellDone")||
            progress.optBoolean("enhanceDone")||progress.optInt("enhanced")>=rules.maxEnhancements)return null
        val rows=shop.optJSONArray("inventory")
        val budget=reserve(strategy,rows)?:return null
        val balance=shop.optInt("cost",-1)
        if(budget<=0||balance<0||budget.toLong()+progress.optInt("spent")>strategy.spendLimit)return null
        val gap=budget+strategy.reserve-balance
        if(gap<=0)return null
        val gifts=complete(strategy,rows)?:return null
        val allowed=spares.keys.filterTo(mutableSetOf()){id->
            val row=gifts.singleOrNull{it.optInt("gift")==id}?:return@filterTo false
            id !in strategy.protectedGifts&&id !in strategy.preferredGifts&&id !in strategy.purchasePriority&&
                row.optInt("upgrade")==0&&row.optInt("tier")==spares[id]&&
                row.opt("constraint")==false&&row.opt("hardship")==false
        }
        return if(allowed.isEmpty())null else Shortfall(gap,allowed)
    }

    fun sale(items:List<JSONObject>,gap:Shortfall?):JSONObject? {
        if(gap==null)return null
        return items.filter { row ->
            val id=row.optInt("gift")
            id in gap.spares&&row.opt("allowed")==true&&row.optInt("tier")==spares[id]&&
                row.optInt("price",-1) in gap.need..1000000&&row.optInt("upgrade",-1)==0&&
                row.optInt("stack",-1) in 0..1&&row.opt("constraint")==false&&row.opt("hardship")==false
        }.minByOrNull{if(it.getInt("gift")==9086)3 else it.getInt("tier")}
    }
}
