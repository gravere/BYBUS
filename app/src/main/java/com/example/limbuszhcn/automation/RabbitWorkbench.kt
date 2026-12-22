package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** Read inventory and budget again at confirmation. The planned shortfall
 * never authorizes either a sale or the purchase it aims to fund. */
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
            CruiseShopPayment.upgradeBudget(rows,first+if(level<2&&target==2)200 else 0)
        }
    }

    data class Shortfall(val need:Int,val spares:Set<Int>,val tiers:Map<Int,Int> = emptyMap(),val left:Int=1,
                         val limits:List<Pair<Int,Int>> = listOf(1 to 1))

    // Incomplete builds used to be excluded from selling altogether. Only
    // open a sale for a concrete purchase, restock or enhancement shortfall.
    // The product list is hidden in the sale panel. Pin the funding cap to
    // this visit, never a price for authorizing the subsequent purchase.
    fun funding(strategy:MirrorStrategy,progress:JSONObject,shop:JSONObject,items:List<JSONObject>) {
        progress.remove("rabbitFund")
        if(!strategy.buy||!strategy.shop.sellSpare||progress.optBoolean("sellDone")||
            progress.optInt("sold")>=strategy.shop.maxSales||strategy.fusionGoals.map{it.gift}.toSet()!=goalIds)return
        val inventory=shop.optJSONArray("inventory")?:return
        if(inventory.length() !in 1..300)return
        val gifts=List(inventory.length()){inventory.optJSONObject(it)?:return}
        if(goalIds.all{id->gifts.any{it.optInt("gift")==id}})return
        val balance=shop.optInt("cost",-1)
        val spent=progress.optInt("spent")
        if(balance<0||spent !in 0..strategy.spendLimit)return
        var needed=0
        if(progress.optInt("bought")<strategy.maxPurchases){
            val keep=maxOf(strategy.reserve,CruiseShop.rabbitBudget(inventory,strategy).first)
            val wanted=CruiseShop.purchase(items,strategy,1000000,spent,inventory)
            if(wanted!=null){
                needed=wanted.getInt("price")+CruiseShop.purchaseReserve(strategy,wanted,keep)
            }else if(progress.optInt("refresh")<strategy.shop.refreshLimit&&
                !strategy.shop.freeRefreshOnly&&shop.has("refreshCount")){
                val refresh=items.singleOrNull{it.optString("kind")=="refresh"&&it.optBoolean("clickable")&&
                    it.optBoolean("usesCost")&&!it.optBoolean("sold")&&it.optInt("price") in 1..100000}
                if(refresh!=null){
                    val price=refresh.getInt("price")
                    val tiers=CruiseShop.rabbitBudget(inventory,strategy).second
                    if(tiers.isNotEmpty()&&CruiseShop.rabbitRestock(strategy,JSONObject().put("inventory",inventory)
                        .put("cost",1000000),progress,price))needed=price+keep+CruiseShopPayment.purchaseBudget(inventory,if(2 in tiers)140 else 200)
                }
            }
        }
        if(needed==0&&progress.optBoolean("fusionDone")&&strategy.shop.enhance&&!progress.optBoolean("enhanceDone")&&
            progress.optInt("enhanced")<strategy.shop.maxEnhancements){
            for(id in upgrades){
                val level=gifts.singleOrNull{it.optInt("gift")==id}?.optInt("upgrade",-1)?:continue
                if(level in 0 until strategy.shop.enhancementTarget(id)){
                    needed=strategy.reserve+CruiseShopPayment.upgradeBudget(inventory,if(level==0)100 else 200)
                    break
                }
            }
        }
        if(needed>balance&&needed-strategy.reserve+spent<=strategy.spendLimit)
            progress.put("rabbitFund",needed)
    }

    private fun stockShortfall(s:JSONObject,strategy:MirrorStrategy,p:JSONObject,shop:JSONObject):Shortfall? {
        val rules=strategy.shop
        if(MirrorGuide.active(s)!=MirrorGuide.Rabbit||strategy.guide!=MirrorGuide.Rabbit||
            s.optInt("mirrorFloor",-1) !in 1..4||!rules.sellSpare||p.optInt("sold")>=rules.maxSales||
            p.optBoolean("sellDone")||!strategy.buy||strategy.fusionGoals.map{it.gift}.toSet()!=goalIds)return null
        val balance=shop.optInt("cost",-1)
        val fund=p.optInt("rabbitFund")
        if(balance<0||fund<=balance||fund>strategy.reserve+strategy.spendLimit-p.optInt("spent"))return null
        val stock=shop.optJSONArray("inventory")?:return null
        if(stock.length() !in 1..300)return null
        val rows=List(stock.length()){i->
            val row=stock.optJSONObject(i)?:return null
            if(row.optInt("slot",-1)!=i||row.optInt("gift")<=0||row.optInt("tier",-1) !in 0..5||
                row.optInt("upgrade",-1) !in 0..10)return null
            row
        }
        val missing=goalIds.count{id->rows.none{it.optInt("gift")==id}}
        if(missing==0)return null
        val protect=goalIds+strategy.protectedGifts+strategy.preferredGifts+strategy.purchasePriority+
            strategy.shop.enhancements.map{it.gift}
        val free=rows.filter{it.optInt("gift") !in protect&&it.optInt("upgrade")==0&&
            it.opt("constraint")==false&&it.opt("hardship")==false&&it.opt("noCombine")==false}
        val limits=RabbitMaterials.saleLimits(free.map{it.getInt("tier")},missing)
        val ids=free.filter{row->
            val id=row.getInt("gift");val tier=row.getInt("tier")
            val keyword=row.optString("keyword")
            val spare=spares[id]==tier||keyword in setOf("Combustion","Laceration","Vibration","Burst","Charge","Slash","Hit")
            spare&&keyword !in strategy.keywords&&rows.count{it.optInt("gift")==id}==1&&
                (tier==1&&limits.any{it.first>0}||tier==2&&limits.any{it.second>0})
        }.associate{it.getInt("gift") to it.getInt("tier")}
        if(ids.isEmpty())return null
        return Shortfall(fund-balance,ids.keys,ids,rules.maxSales-p.optInt("sold"),limits)
    }

    fun trace(p:JSONObject,shop:JSONObject?,strategy:MirrorStrategy,why:String,tx:JSONObject?=null,panel:JSONObject?=null){
        if(strategy.guide!=MirrorGuide.Rabbit)return
        val stock=shop?.optJSONArray("inventory")?:return
        if(stock.length() !in 1..300)return
        val rows=List(stock.length()){stock.optJSONObject(it)?:return}
        val missing=goalIds.filter{id->rows.none{it.optInt("gift")==id}}
        val tiers=(1..5).map{t->rows.count{it.optInt("tier")==t&&it.opt("noCombine")==false&&
            it.opt("hardship")==false&&it.opt("constraint")==false&&it.optInt("upgrade",-1)==0&&
            it.optInt("gift") !in strategy.protectedGifts&&it.optInt("gift") !in strategy.preferredGifts}}
        val stamp="$why/$missing/$tiers/"+shop.optInt("cost")
        if(p.optString("rabbitTrace")==stamp)return
        p.put("rabbitTrace",stamp)
        val limited=rows.take(64).joinToString(","){it.optInt("gift").toString()+":"+it.optInt("tier")+"+"+it.optInt("upgrade")}
        runCatching{com.example.limbuszhcn.PersistentDiagnosticLog.info("BybusCruise",
            "RabbitBench phase=$why missing=$missing free=$tiers cost="+shop.optInt("cost")+
                " budget="+p.optInt("rabbitFund")+" sold="+p.optInt("sold")+" ingredient="+(tx?.optJSONArray("gifts")?:tx?.optInt("gift"))+
                " tier="+tx?.optInt("targetTier")+" max="+panel?.optInt("maximum")+" inventory="+limited)}
    }


    fun shortfall(s:JSONObject,strategy:MirrorStrategy,progress:JSONObject,shop:JSONObject):Shortfall? {
        val rules=strategy.shop
        stockShortfall(s,strategy,progress,shop)?.let{return it}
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
        if(gap==null||gap.need<=0||gap.left<=0)return null
        val offers=items.filter { row ->
            val id=row.optInt("gift")
            id in gap.spares&&row.opt("allowed")==true&&row.optInt("tier")== (gap.tiers[id]?:spares[id])&&
                row.optInt("price",-1) in 1..1000000&&row.optInt("upgrade",-1)==0&&
                row.optInt("stack",-1) in 0..1&&row.opt("constraint")==false&&row.opt("hardship")==false
        }.distinctBy{it.getInt("gift")}
        val byValue=compareByDescending<JSONObject>{it.getInt("price")}.thenBy{it.getInt("gift")}
        val ones=offers.filter{it.getInt("tier")==1}.sortedWith(byValue)
        val twos=offers.filter{it.getInt("tier")==2}.sortedWith(byValue)
        // Never start a partial liquidation that cannot cover the intended
        // shortfall. Compare the cheapest mix in number of items, then tier.
        for(n in 1..minOf(gap.left,offers.size))for(two in 0..minOf(n,twos.size)){
            val one=n-two
            if(one>ones.size||gap.limits.none{(lo,hi)->one<=lo&&two<=hi})continue
            val batch=ones.take(one)+twos.take(two)
            if(batch.sumOf{it.getInt("price")}>=gap.need)return batch.minWithOrNull(
                compareBy<JSONObject>{if(it.getInt("gift") in spares)0 else 1}.thenBy{it.getInt("tier")}.then(byValue))
        }
        return null
    }
}
