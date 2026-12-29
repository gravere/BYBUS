package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** Purchase/fusion intents survive pause and restart. A dispatched touch is never a receipt. */
internal object CruiseShop {
    private const val ITEM="Dungeon.Shop.MirrorDungeonShopItemSlot"
    private const val FUSION="EGOGift.EgoGiftCombinePanelUI"
    private const val OWNED="EGOGift.EgoGiftCombineSlot_Owned"
    private const val CONFIRM="EGOGift.EgoGiftCombineConfirmUI"
    fun present(f:CruiseFrame)=CruisePlanRunner.data(f,FUSION).isNotEmpty()||CruisePlanRunner.data(f,CONFIRM).isNotEmpty()||
        CruisePlanRunner.data(f,"Dungeon.Shop.MirrorDungeonShopUIController").isNotEmpty()||CruiseShopServices.present(f)
    // In the Thrill route, the next shop needs money for two III materials.
    // Do not fill each visit's budget with surplus II copies before the first attempt.
    private fun thrillTierLimit(inventory:JSONArray?,strategy:MirrorStrategy):Set<Int> {
        if(strategy.guide!=MirrorGuide.Thrill||inventory==null||inventory.length()>300)return setOf(2,3)
        val rows=(0 until inventory.length()).mapNotNull(inventory::optJSONObject)
        if(rows.any{it.optInt("gift")==9060})return emptySet()
        val tiers=rows.filter { it.optInt("gift")>0&&it.optInt("gift") !in strategy.protectedGifts&&
            it.optInt("upgrade",-1)==0&&it.opt("noCombine")==false&&it.opt("constraint")==false&&
            it.opt("hardship")==false }.map{it.optInt("tier")}
        val twos=tiers.count{it==2}
        return buildSet {
            if(twos<(if(4 in tiers)2 else 1))add(2)
            if(tiers.count{it==3}<2&&(4 !in tiers||twos<2))add(3)
        }
    }

    // Buy toward complete 3+3+2 batches. The live preview still decides
    // whether the ingredients are usable. A missing snapshot cannot prove a surplus.
    internal fun rabbitBudget(stock:JSONArray?,strategy:MirrorStrategy):Pair<Int,List<Int>> {
        val gifts=stock?.takeIf { it.length()<=300 }?.let { rows->
            (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
        }.orEmpty()
        val belt=gifts.firstOrNull{it.optInt("gift")==9145}
        val keep=when {
            !strategy.shop.enhance->0
            belt!=null&&belt.optInt("upgrade")<strategy.shop.enhancementTarget(9145)->
                if(belt.optInt("upgrade")==0)180 else 120
            strategy.shop.enhancementTarget(9070)>0&&strategy.fusionGoals.any{it.gift==9070}&&
                gifts.none{it.optInt("gift")==9070&&it.optInt("upgrade")>=1}->100
            else->0
        }
        val free=gifts.filter{it.optInt("gift")>0&&it.optInt("gift") !in strategy.protectedGifts&&
            it.optInt("gift") !in strategy.preferredGifts&&it.optInt("upgrade",-1)==0&&
            it.opt("noCombine")==false&&it.opt("constraint")==false&&it.opt("hardship")==false}
        val needed=if(strategy.fusionGoals.isEmpty())2 else
            strategy.fusionGoals.count{goal->gifts.none{it.optInt("gift")==goal.gift}}.coerceAtMost(2)
        val wanted=RabbitMaterials.restock(free.map{it.optInt("tier")},needed)
        return maxOf(CruiseShopPayment.upgradeBudget(stock,keep),RabbitWorkbench.reserve(strategy,stock)?:0) to wanted
    }

    // A paid normal reroll is useful only while we can still buy a missing tier.
    // Do not spend the enhancement reserve or reroll a finished workbench.
    internal fun rabbitRestock(strategy:MirrorStrategy,shop:JSONObject,progress:JSONObject,price:Int):Boolean {
        val stock=shop.optJSONArray("inventory")?:return false
        if(stock.length() !in 1..300||!strategy.buy||progress.optInt("bought")>=strategy.maxPurchases||
            progress.optBoolean("fusionDone")&&progress.optInt("fused")==0||
            progress.optInt("fused")>=strategy.maxFusions||price<=0)return false
        for(i in 0 until stock.length()){
            val row=stock.optJSONObject(i)?:return false
            if(row.optInt("slot",-1)!=i||row.optInt("gift")<=0||row.optInt("tier",-1) !in 0..5||
                row.optInt("upgrade",-1) !in 0..10||row.opt("constraint") !is Boolean||
                row.opt("noCombine") !is Boolean||row.opt("hardship") !is Boolean)return false
        }
        val (keep,tiers)=rabbitBudget(stock,strategy)
        if(tiers.isEmpty())return false
        // Material prices vary. This is only a planning threshold. Actual purchases
        // require a fresh item quote and the usual spending/receipt checks.
        val material=CruiseShopPayment.purchaseBudget(stock,if(2 in tiers)140 else 200)
        val next=price.toLong()+material
        return next+maxOf(keep,strategy.reserve)<=shop.optInt("cost",-1)&&
            next+progress.optInt("spent")<=strategy.spendLimit
    }

    // Do not miss the core itself because we earmarked money to upgrade it.
    // A user-configured reserve is always binding, even in the preset.
    internal fun purchaseReserve(strategy:MirrorStrategy,item:JSONObject,keep:Int):Int =
        if(strategy.guide==MirrorGuide.Rabbit&&strategy.fusionGoals.any{it.gift==item.optInt("gift")})
            strategy.reserve else keep

    // Native shop inventory is indexed. A partial list cannot prove either
    // that a tier IV is absent (buy) or that it is safe to sell a material.
    internal fun checkedStock(stock:JSONArray?):Map<Int,Int>? {
        if(stock==null || stock.length()>300)return null
        val owned=mutableMapOf<Int,Int>()
        for(i in 0 until stock.length()) {
            val row=stock.optJSONObject(i)?:return null
            val id=row.opt("gift") as? Int?:return null
            val tier=row.opt("tier") as? Int?:return null
            if(row.opt("slot")!=i || id<=0 || tier !in 0..5)return null
            owned[id]=tier
        }
        return owned
    }

    internal fun purchase(items:List<JSONObject>,strategy:MirrorStrategy,balance:Int,spent:Int,inventory:JSONArray?=null):JSONObject? {
        val rabbit=if(strategy.guide==MirrorGuide.Rabbit)rabbitBudget(inventory,strategy)else null
        val tiers=if(strategy.guide==MirrorGuide.Thrill)thrillTierLimit(inventory,strategy)else rabbit?.second
        val keep=maxOf(strategy.reserve,if(strategy.guide==MirrorGuide.Thrill)CruiseShopPayment.purchaseBudget(inventory,480) else rabbit?.first?:0)
        val stock=if(strategy.shop.buyFusionMaterials && strategy.buy)checkedStock(inventory) else null
        val gathering=stock!=null && 4 !in stock.values
        fun material(item:JSONObject):Boolean = gathering && item.opt("tier")==3 &&
            stock?.containsKey(item.optInt("gift"))==false && item.optInt("gift") !in strategy.protectedGifts &&
            item.opt("noCombine")==false && item.opt("hardship")==false && item.opt("constraint")==false &&
            (!item.has("upgrade") || item.opt("upgrade")==0)
        return items
        .filter {it.optString("kind")=="gift"&&it.has("sold")&&!it.getBoolean("sold")&&it.optBoolean("clickable")&&
            it.opt("priceVerified")!=false&&it.opt("price") is Int&&it.optInt("price")>=0&&it.optInt("gift")>0&&
            it.optInt("price").toLong()+purchaseReserve(strategy,it,keep)<=balance.toLong()&&
            spent.toLong()+it.optInt("price")<=strategy.spendLimit&&
            (material(it)||it.optInt("gift") in strategy.purchasePriority||it.optInt("gift") in strategy.preferredGifts||
                ((rabbit==null||it.opt("noCombine")==false&&it.opt("hardship")==false&&it.opt("constraint")==false&&
                    (!it.has("upgrade")||it.optInt("upgrade",-1)==0)&&it.optInt("gift") !in strategy.protectedGifts)&&
                    (tiers?.contains(it.optInt("tier"))?:strategy.guide?.wantsTier(it.optInt("tier"))?:strategy.accepts(it.optString("keyword")))))}
        .sortedWith(compareByDescending<JSONObject>{item->(rabbit!=null||gathering)&&strategy.fusionGoals.any{it.gift==item.optInt("gift")}}
        .thenByDescending{material(it)}
            .thenBy{strategy.purchasePriority.indexOf(it.optInt("gift")).takeIf{rank->rank>=0}?:Int.MAX_VALUE}
            .thenByDescending{it.optInt("gift") in strategy.preferredGifts}
            .thenBy{rabbit?.second?.indexOf(it.optInt("tier"))?:0}.thenByDescending{it.optInt("tier")}.thenBy{it.optInt("price")}).firstOrNull()
    }

    internal fun ingredients(items:List<JSONObject>,recipes:JSONArray?,strategy:MirrorStrategy,maximum:Int):List<JSONObject> {
        if(maximum !in 2..5)return emptyList()
        val eligible=items.filter{it.optBoolean("owned")&&it.optBoolean("allowed")&&!it.optBoolean("empty")&&it.optInt("gift")>0&&
            it.has("noCombine")&&!it.optBoolean("noCombine")&&it.has("constraint")&&!it.optBoolean("constraint")&&
            it.has("hardship")&&!it.optBoolean("hardship")&&it.optInt("gift") !in strategy.protectedGifts&&
            it.optInt("gift") !in strategy.preferredGifts&&it.has("upgrade")&&(!strategy.protectUpgraded||it.optInt("upgrade")==0)}
        if(strategy.fusion in setOf(FusionPolicy.System,FusionPolicy.Fixed)) {
            if(recipes!=null&&recipes.length()>300)return emptyList()
            for(i in 0 until (recipes?.length()?:0)) {
                val recipe=recipes?.optJSONObject(i)?:continue
                val ids=recipe.optJSONArray("ingredients")?:continue
                if(ids.length() !in 2..maximum||recipe.optInt("result")<=0)continue
                val needed=(0 until ids.length()).map{ids.optInt(it)}
                val chosen=mutableListOf<JSONObject>()
                for(id in needed){val slot=eligible.firstOrNull{it.optInt("gift")==id&&it !in chosen&&
                    (strategy.selectedSystems.isEmpty()||it.optString("keyword") in strategy.keywords+"None")}?:break;chosen+=slot}
                if(chosen.size==needed.size)return chosen
            }
            if(strategy.fusion==FusionPolicy.Fixed)return emptyList()
        }
        if(strategy.fusion==FusionPolicy.Off)return emptyList()
        return eligible.filter {it.optInt("tier") in 1..2&&
            (strategy.fusion==FusionPolicy.Aggressive||it.has("keyword")&&(strategy.selectedSystems.isEmpty()||it.optString("keyword") !in strategy.keywords))}
            .sortedBy{it.optInt("tier")}.take(minOf(3,maximum)).takeIf{it.size>=2 && (!strategy.fusionTriplesOnly || it.size==3)}.orEmpty()
    }

    fun next(s:JSONObject,f:CruiseFrame,strategy:MirrorStrategy,now:Long):CruiseBattle.Action? {
        CruiseShopOcclusion.recover(s,f,now)?.let{return it}
        if(s.optString("status")=="paused")return null
        val shop=CruisePlanRunner.data(f,"Dungeon.Shop.MirrorDungeonShopUIController").singleOrNull()
        val fusion=CruisePlanRunner.data(f,FUSION).singleOrNull()
        val confirm=CruisePlanRunner.data(f,CONFIRM).singleOrNull()
        val items=CruisePlanRunner.data(f,ITEM)
        val key="${f.pid}:${s.optString("shopVisit")}:${shop?.optInt("instance")?:s.optJSONObject("shopProgress")?.optInt("instance")}"
        val previous=s.optJSONObject("shopProgress")
        if(previous!=null && previous.optString("key")!=key && shop!=null && shop.optBoolean("shopMode") &&
            shop.has("cost") && shop.has("instance") && !shop.has("confirm") && !s.has("pending") &&
            !s.has("unconfirmedInput") && !f.raw.optBoolean("truncated") &&
            !f.raw.optBoolean("touchActive") && !f.raw.optBoolean("displayTransition")) {
            if(CruiseFusionReceipt.retireDeparted(s,f,now,shop)) {
                s.put("label","已离开原商店，未重复合成")
                return null
            }
            // Also support opening the next shop directly from a saved map.
            val tx=s.optJSONObject("shopTransaction")
            if(tx?.optString("kind")=="enhance" && tx.optString("phase")=="select" && !tx.has("gift") &&
                CruisePlanRunner.data(f,CruiseShopServices.UPGRADE_CONFIRM).isEmpty() &&
                CruisePlanRunner.data(f,CruiseShopServices.UPGRADE).isEmpty()) {
                CruiseShopServices.retireConfirmedQuote(s)
                if(!saleMayHaveBeenSubmitted(tx) && !sameSavedVisit(s,f,previous) &&
                    savedVisitChanged(s,previous)) {
                    s.remove("shopTransaction")
                    s.remove("planNavigation")
                }
            }
        }
        var pending=s.optJSONObject("shopTransaction")
        // A dismissed sell panel can strand its unsubmitted selection and mask the
        // shop exit. A sent sale still owns the flow until its receipt is reconciled.
        val sameKey=previous?.optString("key")==key
        val sameVisit=sameKey||(previous!=null&&sameSavedVisit(s,f,previous))
        val abandonedSale=pending!=null&&shop!=null&&canAbandonSale(f,shop,pending,sameVisit,now)
        val rejectedSale=pending?.let{it.optBoolean("saleSelectionRejected")||it.has("gift")}==true
        val alternateSale=abandonedSale&&sameKey&&strategy.guide==MirrorGuide.Rabbit&&pending!=null&&
            pending.optInt("tryAlternateSale")>0&&pending.optInt("tryAlternateSale")==previous?.optInt("blockedSaleGift")&&
            shop!=null&&pending.optInt("before",-1)==shop.optInt("cost")&&!shop.has("confirm")&&!saleMayHaveBeenSubmitted(pending)
        if(abandonedSale) {
            s.remove("shopTransaction");s.remove("planNavigation");pending=null
        }
        CruiseKeywordRefresh.migrateOpening(pending)
        if(previous!=null&&previous.optString("key")!=key&&pending==null&&
            shop?.optBoolean("shopMode")==true&&shop.has("cost")&&sameSavedVisit(s,f,previous)) {
            // A new process/UI instance is not a new shop visit. Keep settled spending,
            // purchases and refresh counters even if the last rejected input had no journal.
            previous.put("key",key).put("instance",shop.getInt("instance"))
            previous.remove("skillScroll");previous.remove("productScroll");s.remove("planNavigation")
        } else if(previous!=null&&previous.optString("key")!=key&&pending!=null&&
            (canInspectUpgrade(s,f,previous,shop,pending)||canInspectFusion(s,f,previous,shop,pending)||
                shop?.opt("shopMode")==true&&shop.has("instance")&&CruiseShopPayment.canReconcile(f,shop,pending)&&
                    sameSavedVisit(s,f,previous))) {
            // A process/window identity is not the saved shop visit. Reopen only its read
            // page; a new payment is never issued for this already-sent transaction.
            if(pending.optString("kind") in setOf("refresh","keywordRefresh","enhance")) {
                val previousPid=previous.optString("key").substringBefore(':').toIntOrNull()
                CruiseShopPayment.rebind(s,f,pending,previousPid)
            }
            previous.put("key",key).put("instance",shop!!.getInt("instance"))
            pending.put("inspectAfterRestart",true).put("generation",f.generation)
            if(pending.optLong("at") !in 1..now)pending.put("at",now)
            s.remove("planNavigation")
        } else if(previous!=null&&previous.optString("key")!=key&&pending!=null&&
            (canRestartFusionSelection(s,f,previous,shop,pending)||canRestartPurchase(s,f,previous,shop,pending)||
                canRestartKeyword(s,f,previous,shop,pending)||canRestartServiceSelection(s,f,previous,shop,pending))) {
            // Only an unsubmitted material selection can be rebuilt. Already-sent
            // purchases/fusions remain receipts and must never be replayed.
            previous.put("key",key).put("instance",shop!!.getInt("instance"))
            s.remove("shopTransaction");s.remove("planNavigation");s.remove("fusionKeywordState")
        }
        // Inventory and prices can arrive after the shop controller. During
        // recovery allow a bounded read-only interval, never another payment.
        if(previous!=null&&previous.optString("key")!=key&&sameVisit&&pending!=null&&pending.optString("phase")=="sent"&&
            pending.optString("kind") in setOf("refresh","keywordRefresh","enhance")) {
            if(!pending.has("shopLoadingAt"))pending.put("shopLoadingAt",f.elapsed)
            if(f.elapsed-pending.optLong("shopLoadingAt") in 0..5000) {
                s.put("label","正在核对原商店的商品和经费")
                return null
            }
        }
        val progress=previous?.takeIf{it.optString("key")==key}?:JSONObject().put("key",key).put("instance",shop?.optInt("instance")?:0).also{
            if(s.has("shopTransaction"))return CruisePlanRunner.stop(s,"商店已变化，上一笔结果需要确认")
            s.put("shopProgress",it)
        }
        if(abandonedSale&&!alternateSale) {
            progress.put("sellDone",true)
            // After an interrupted sale, or an older task with the wrong visit key,
            // recover the exit only. Do not risk any other payment on this visit.
            if(!sameVisit||rejectedSale)progress.put("recoverLeaveOnly",true)
        }
        val tx=s.optJSONObject("shopTransaction")
        if(tx==null&&shop!=null&&progress.optBoolean("recoverLeaveOnly"))return leave(s,f,shop,now)
        if(fusion!=null&&tx==null&&confirm==null&&fusion.optInt("selectedCount",-1)==0&&
            owned(f).none{it.optBoolean("selected")}&&(definitelyTooFewMaterials(shop,strategy)||
                CruiseTargetFusion.belowEveryGoal(fusion,shop,owned(f),strategy))) {
            // The keyword dialog blocks the workbench close button. Dismiss only
            // its own cancel control; never confirm a keyword just to leave.
            val dialogs=CruisePlanRunner.data(f,"EGOGift.EgoGiftCombineKeywordSelectUI")
            if(dialogs.isNotEmpty()) {
                val cancel=CruisePlanRunner.button(f,dialogs.singleOrNull(),"close")
                    ?:return CruisePlanRunner.waitOrPause(s,now,"等待关闭合成关键词弹窗")
                return CruisePlanRunner.send(s,f,cancel,"材料不足，关闭合成关键词弹窗",now)
            }
            return closeFusion(s,f,fusion,progress,now)
        }
        if(fusion!=null&&tx==null&&strategy.guide==MirrorGuide.Rabbit&&
            progress.optInt("fused")>=strategy.maxFusions)return closeFusion(s,f,fusion,progress,now)
        val excluded=progress.optJSONArray("unavailableGoals")?.let{a->(0 until a.length()).map{a.optInt(it)}.toSet()}.orEmpty()
        val target=if(fusion!=null&&tx==null)CruiseTargetFusion.nextGoal(s,owned(f),strategy,excluded)else null
        val keyword=tx?.optString("targetKeyword")?.takeIf{it.isNotEmpty()}?:target?.let{CruiseTargetFusion.keyword(it)}?:CruiseFusionKeyword.expected(strategy)
        if(fusion!=null&&tx==null&&strategy.fusionGoals.isNotEmpty()&&target==null)return closeFusion(s,f,fusion,progress,now)
        if(fusion!=null&&confirm==null&&tx?.optString("phase")!="sent")
            CruiseFusionKeyword.next(s,f,fusion,strategy,now,keyword)?.let{return it.action}
        val goal=if(fusion!=null&&tx==null&&target!=null)CruiseTargetFusion.choose(s,fusion,owned(f),strategy,target)else null
        if(fusion!=null&&tx==null&&target!=null&&goal==null) {
            val inventory=owned(f)
            if(strategy.guide!=null) {
                val key="${fusion.optInt("instance")}:${target.gift}"
                if(awaitMaterials(progress,key,f.elapsed,inventory,fusion)) {
                    s.put("label","正在核对合成材料");return null
                }
                val pool=fusion.optJSONArray("poolIds")
                if(strategy.guide==MirrorGuide.Rabbit)RabbitWorkbench.trace(progress,shop,strategy,"noBatch",panel=fusion)
                progress.put("fusionTarget",target.gift)
                    .put("fusionPool",pool?.length()?:0)
                    .put("fusionInPool",(0 until (pool?.length()?:0)).any{pool?.optInt(it)==target.gift})
                    .put("fusionScores",fusion.optJSONArray("fusionScores")?.length()?:0)
                    .put("fusionTiers",fusion.optJSONArray("fusionTiers")?.length()?:0)
                    .put("fusionSlots",inventory.size)
                    .put("fusionAllowed",inventory.count{it.optBoolean("allowed")&&!it.optBoolean("empty")})
            }
            progress.put("unavailableGoals",JSONArray((excluded+target.gift).toList()));s.remove("planNavigation")
            s.put("label","当前材料不足，保留目标至下一家商店");return null
        }
        if(tx!=null) {
            if(tx.optString("kind")=="heal")return CruiseTreatment.pending(s,f,strategy,progress,shop,tx,now)
            if(CruiseShopServices.handles(tx))return CruiseShopServices.pending(s,f,strategy,progress,shop,tx,now).action
            if(tx.optString("kind")=="buy") {
                if(shop==null||!shop.has("cost"))return CruisePlanRunner.waitOrPause(s,now,"等待购买结果")
                val products=items.filter{it.optString("kind")=="gift"&&it.optInt("gift")==tx.optInt("gift")&&
                    (!tx.has("entry")||it.optInt("instance")==tx.optInt("entry"))}
                val product=products.singleOrNull()
                val popups=CruisePlanRunner.data(f,"Dungeon.Shop.EgoGiftPurchasePopupUI")
                val popup=popups.singleOrNull()
                if(tx.optString("phase")=="open") {
                    if(popup==null)return wait(s,tx,now,"等待商品确认")
                    if(!popup.has("gift")||!popup.has("beforeCost")||!popup.has("afterCost")||product==null||!product.has("price"))
                        return wait(s,tx,now,"正在核对商品与报价")
                    val amount=CruiseShopPayment.purchasePrice(shop,tx,product,popup)
                        ?:return CruisePlanRunner.stop(s,"商品或价格已改变，未付款")
                    val button=CruisePlanRunner.button(f,popup,"confirm")?:return wait(s,tx,now,"等待购买按钮")
                    if(amount!=tx.getInt("price")) {
                        // The quote may still be animating. Recheck on a new frame.
                        val at=f.raw.optLong("capturedElapsed",f.elapsed)
                        if(at !in 1..f.elapsed||f.raw.optBoolean("truncated")||f.raw.optBoolean("displayTransition"))
                            return wait(s,tx,now,"等待折后价显示完整")
                        if(tx.opt("discount")!=amount||tx.optInt("discountButton")!=button.id||
                            at-tx.optLong("discountAt") !in 0..2500) {
                            tx.put("discount",amount).put("discountAt",at)
                                .put("discountGen",f.generation).put("discountButton",button.id)
                            return wait(s,tx,now,"核对折后价格")
                        }
                        if(f.generation<=tx.optLong("discountGen")||at-tx.optLong("discountAt")<350)
                            return wait(s,tx,now,"核对折后价格")
                        tx.put("price",amount)
                    }
                    CruisePurchaseReceipt.capture(tx,shop,f.generation)
                    tx.put("phase","sent").put("at",now);s.remove("planNavigation")
                    return CruisePlanRunner.send(s,f,button,"购买饰品",now,"plan_shop_buy")
                }
                if(tx.optString("phase")=="sent"&&popups.isEmpty()&&shop.getInt("cost")==tx.getInt("before")-tx.getInt("price")&&
                    (product?.optBoolean("sold")==true||
                        products.isEmpty()&&CruisePurchaseReceipt.added(tx,shop,f.generation))) {
                    progress.put("spent",progress.optInt("spent")+tx.getInt("price")).put("bought",progress.optInt("bought")+1)
                    if(strategy.guide==MirrorGuide.Rabbit){
                        for(k in listOf("unavailableGoals","fusionDone","fusionCheck","sellDone","rabbitFund"))progress.remove(k)
                    }
                    s.remove("shopTransaction");s.remove("planNavigation");s.put("label","饰品购买完成");return null
                }
                return wait(s,tx,now,"等待购买到账，未重复付款")
            }
            return fusion(s,f,strategy,progress,tx,fusion,confirm,shop,now)
        }
        if(fusion!=null||confirm!=null) {
            if(fusion==null)return CruisePlanRunner.stop(s,"存在未由巡航发起的合成确认，请先处理")
            if(strategy.fusionGoals.isNotEmpty()&&goal==null||strategy.fusionGoals.isEmpty()&&
                (progress.optInt("fused")>=strategy.maxFusions||strategy.fusion==FusionPolicy.Off))
                return closeFusion(s,f,fusion,progress,now)
            val owned=owned(f)
            if(owned.any{it.optBoolean("selected")}||fusion.optInt("selectedCount")!=0)
                return CruisePlanRunner.stop(s,"合成台已有材料，请清空后继续，未改变你的选择")
            val chosen=goal?.items?:ingredients(owned,fusion.optJSONArray("recipes"),strategy,fusion.optInt("maximum"))
            if(chosen.isEmpty())return closeFusion(s,f,fusion,progress,now)
            val created=JSONObject().put("kind","fusion").put("phase","select").put("at",now)
                .put("slots",JSONArray(chosen.map{it.getInt("instance")})).put("gifts",JSONArray(chosen.map{it.getInt("gift")}))
                .put("beforeCount",owned.count{!it.optBoolean("empty")}).put("beforeCost",shop?.optInt("cost",-1)?:-1)
            if(!CruiseFusionReceipt.capture(created,shop,chosen))
                return CruisePlanRunner.waitOrPause(s,now,"正在核对合成库存")
            if(goal!=null) {
                if(goal.resultTier!=goal.goal.tier)created.put("preparingMaterial",true)
                created.put("fusionGoal",goal.goal.gift).put("targetTier",goal.resultTier).put("targetKeyword",CruiseTargetFusion.keyword(goal.goal))
                if(goal.fixed)created.put("expectedResult",goal.goal.gift)
            } else if(strategy.fusion in setOf(FusionPolicy.System,FusionPolicy.Fixed)) {
                val recipes=fusion.optJSONArray("recipes")?:JSONArray()
                val chosenIds=chosen.map{it.getInt("gift")}.sorted()
                val recipe=(0 until recipes.length()).mapNotNull(recipes::optJSONObject).firstOrNull {r->
                    r.optJSONArray("ingredients")?.let{a->(0 until a.length()).map{a.optInt(it)}.sorted()}==chosenIds
                }
                if(recipe!=null)created.put("expectedResult",recipe.getInt("result"))
                else if(strategy.fusion==FusionPolicy.Fixed)return CruisePlanRunner.stop(s,"配方已变化，未合成")
            }
            s.put("shopTransaction",created)
            return fusion(s,f,strategy,progress,created,fusion,confirm,shop,now)
        }
        if(shop==null)return CruisePlanRunner.waitOrPause(s,now,"等待商店就绪")
        if(shop.has("confirm"))return leave(s,f,shop,now)
        if(!shop.has("cost"))return CruisePlanRunner.stop(s,"未读到商店余额，未花费费用")
        if(strategy.buy&&items.any{it.optString("kind")=="gift"&&it.optBoolean("clickable")&&
                !it.optBoolean("sold")&&!it.has("price")})
            return CruisePlanRunner.waitOrPause(s,now,"正在核对商店报价")
        CruiseTreatment.begin(s,f,strategy,progress,items,now)?.let{return it.action}
        if(strategy.guide==MirrorGuide.Rabbit)RabbitWorkbench.funding(strategy,progress,shop,items)
        CruiseShopServices.begin(s,f,strategy,progress,shop,items,now,CruiseShopServices.Stage.Sell)?.let{return it.action}
        val complete=strategy.guide==MirrorGuide.Rabbit&&RabbitWorkbench.reserve(strategy,shop.optJSONArray("inventory"))!=null
        if(!complete&&strategy.buy&&progress.optInt("bought")<strategy.maxPurchases) {
            val candidate=purchase(items,strategy,shop.getInt("cost"),progress.optInt("spent"),shop.optJSONArray("inventory"))
            if(candidate!=null) {
                CruiseShopScroll.reveal(s,f,progress,shop,candidate,now)?.let{return it.action}
                val select=CruisePlanRunner.button(f,candidate,"select")
                    ?:return CruisePlanRunner.waitOrPause(s,now,"等待商品按钮就绪")
                s.put("shopTransaction",JSONObject().put("kind","buy").put("phase","open").put("gift",candidate.getInt("gift"))
                    .put("price",candidate.getInt("price")).put("before",shop.getInt("cost")).put("at",now))
                candidate.optInt("instance").takeIf{it!=0}?.let{s.getJSONObject("shopTransaction").put("entry",it)}
                return CruisePlanRunner.send(s,f,select,"查看饰品",now)
            }
        }
        // Pending purchases/refreshes above must have their actual receipts before we
        // can reach here. Re-enter buying after each refresh; visit the workbench once.
        if(!complete)CruiseShopServices.begin(s,f,strategy,progress,shop,items,now,CruiseShopServices.Stage.Restock)?.let{return it.action}
        if((strategy.fusion!=FusionPolicy.Off||strategy.fusionGoals.isNotEmpty())&&!progress.optBoolean("fusionDone")) {
            val entry=items.singleOrNull{it.optString("kind")=="fusion"&&it.optBoolean("clickable")}
            if(RabbitWorkbench.reserve(strategy,shop.optJSONArray("inventory"))!=null||
                definitelyTooFewMaterials(shop,strategy)) {
                progress.put("fusionDone",true)
            } else {
                if(entry!=null){
                    if(strategy.guide==MirrorGuide.Rabbit)RabbitWorkbench.trace(progress,shop,strategy,"before")
                    return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,entry,"select"),"整理合成材料",now)
                }
                // An unsupported entry is not treated as a successful synthesis.
                s.put("label","此商店没有可用的合成入口")
            }
        }
        CruiseShopServices.begin(s,f,strategy,progress,shop,items,now,CruiseShopServices.Stage.Finish)?.let{return it.action}
        return leave(s,f,shop,now)
    }
    internal fun canInspectUpgrade(s:JSONObject,f:CruiseFrame,p:JSONObject,shop:JSONObject?,tx:JSONObject):Boolean {
        if(shop?.optBoolean("shopMode")!=true||!shop.has("instance")||!shop.has("cost")||
            tx.optString("kind")!="enhance"||tx.optString("phase")!="sent"||
            !tx.has("before")||!tx.has("price")||tx.optInt("price",-1)<0||tx.optInt("gift")<=0||
            tx.optInt("target") !in 1..2||shop.getInt("cost")!=tx.getInt("before")-tx.getInt("price")&&
                !CruiseShopPayment.upgradeRefund(shop,tx))return false
        return sameSavedVisit(s,f,p)
    }
    internal fun canRestartFusionSelection(s:JSONObject,f:CruiseFrame,p:JSONObject,shop:JSONObject?,tx:JSONObject):Boolean {
        if(shop?.optBoolean("shopMode")!=true||!shop.has("instance")||!shop.has("cost")||
            tx.optString("kind")!="fusion"||tx.optString("phase")!="select"||
            tx.optInt("beforeCost",-1)<0||shop.getInt("cost")!=tx.getInt("beforeCost"))return false
        val ids=tx.optJSONArray("gifts")?:return false
        val inventory=shop.optJSONArray("inventory")?:return false
        if(ids.length() !in 2..5||inventory.length() !in 1..300)return false
        val wanted=(0 until ids.length()).map{ids.optInt(it)}
        if(wanted.any{it<=0}||wanted.distinct().size!=wanted.size)return false
        val owned=(0 until inventory.length()).mapNotNull{inventory.optJSONObject(it)}
        if(wanted.any{id->owned.count{it.optInt("gift")==id}!=1})return false
        return sameSavedVisit(s,f,p)
    }
    internal fun canRestartPurchase(s:JSONObject,f:CruiseFrame,p:JSONObject,shop:JSONObject?,tx:JSONObject):Boolean {
        if(shop?.optBoolean("shopMode")!=true||!shop.has("instance")||!shop.has("cost")||
            tx.optString("kind")!="buy"||tx.optString("phase")!="open"||tx.optInt("gift")<=0||
            tx.optInt("price",-1)<0||tx.optInt("before",-1)<0||shop.getInt("cost")!=tx.getInt("before"))return false
        val item=CruisePlanRunner.data(f,ITEM).singleOrNull{it.optInt("gift")==tx.getInt("gift")}?:return false
        return item.optString("kind")=="gift"&&item.has("sold")&&!item.getBoolean("sold")&&item.optBoolean("clickable")&&
            item.has("price")&&item.getInt("price")==tx.getInt("price")&&sameSavedVisit(s,f,p)
    }
    internal fun canRestartServiceSelection(s:JSONObject,f:CruiseFrame,p:JSONObject,shop:JSONObject?,tx:JSONObject):Boolean {
        // These phases contain no outstanding confirmation. A verified prior receipt may
        // still leave its old quote fields in saved tasks from earlier builds.
        if(shop?.optBoolean("shopMode")!=true||!shop.has("instance")||!shop.has("cost")||
            tx.optString("kind") !in setOf("enhance","sell")||
            tx.optString("phase") !in setOf("enter","select","selected","cancel","closing"))return false
        return sameSavedVisit(s,f,p)
    }
    internal fun canRestartKeyword(s:JSONObject,f:CruiseFrame,p:JSONObject,shop:JSONObject?,tx:JSONObject):Boolean {
        if(shop?.optBoolean("shopMode")!=true||!shop.has("instance")||!shop.has("cost")||
            tx.optString("kind")!="keywordRefresh"||tx.optString("phase")!="open"||tx.optInt("keywordFlow")!=1||
            tx.optInt("price",-1)<0||tx.optInt("before",-1)<0||shop.getInt("cost")!=tx.getInt("before")||
            !shop.has("refreshCount")||shop.getInt("refreshCount")!=tx.optInt("refreshCount",-1))return false
        val entry=CruisePlanRunner.data(f,ITEM).singleOrNull{it.optString("kind")=="keywordRefresh"}?:return false
        return entry.optBoolean("usesCost")&&entry.optBoolean("clickable")&&!entry.optBoolean("sold",true)&&
            entry.optInt("price",-1)==tx.getInt("price")&&sameSavedVisit(s,f,p)
    }
    internal fun canInspectFusion(s:JSONObject,f:CruiseFrame,p:JSONObject,shop:JSONObject?,tx:JSONObject):Boolean =
        shop?.optBoolean("shopMode")==true&&shop.has("instance")&&CruiseFusionReceipt.inspectable(tx,shop)&&sameSavedVisit(s,f,p)

    private fun owned(f:CruiseFrame)=CruisePlanRunner.data(f,OWNED).filter{it.optBoolean("owned")}
    private fun savedVisitChanged(s:JSONObject,p:JSONObject):Boolean {
        val live=s.optString("shopVisit").split(':')
        val old=p.optString("key").split(':')
        if(live.size!=4 || old.size!=6 || (live+old.subList(1,5)).any{it.toIntOrNull()==null})return false
        return live.last().toInt()==s.optInt("completedInStep") && live!=old.subList(1,5)
    }

    private fun sameSavedVisit(s:JSONObject,f:CruiseFrame,p:JSONObject):Boolean {
        val visit=s.optString("shopVisit").split(':').mapNotNull{it.toIntOrNull()}
        val old=p.optString("key").split(':')
        if(visit.size!=4||old.size!=6||old.subList(1,5).mapNotNull{it.toIntOrNull()}!=visit||
            visit[3]!=s.optInt("completedInStep"))return false
        val run=CruisePlanRunner.data(f,"Dungeon.Mirror.MirrorDungeonUIManager").singleOrNull()?:return false
        if(!run.optBoolean("running")||run.optBoolean("cleared")||run.optBoolean("ended")||
            run.optInt("floor",-1)!=visit[0])return false
        return CruisePlanRunner.data(f,"Dungeon.Mirror.Map.UI.MirrorDungeonNodeUI").count {
            it.optInt("sector",-1)==visit[1]&&it.optInt("room",-1)==visit[2]&&it.optBoolean("visited")&&
                it.optBoolean("next")&&it.optString("encounterName")=="MIRROR_SHOP"
        }==1
    }
    private fun fusion(s:JSONObject,f:CruiseFrame,strategy:MirrorStrategy,p:JSONObject,tx:JSONObject,panel:JSONObject?,confirmation:JSONObject?,shop:JSONObject?,now:Long):CruiseBattle.Action? {
        val owned=owned(f)
        val slots=tx.getJSONArray("slots").let{a->(0 until a.length()).map{a.getInt(it)}.toSet()}
        val ids=tx.getJSONArray("gifts").let{a->(0 until a.length()).map{a.getInt(it)}}
        if(tx.optString("phase")=="sent") {
            if(CruiseFusionReceipt.received(tx,shop,owned,panel,confirmation,f.generation)) {
                CruiseTargetFusion.credited(s,tx,shop)
                if(strategy.guide==MirrorGuide.Rabbit){
                    // New inventory invalidates all previous material insufficiencies.
                    for(k in listOf("unavailableGoals","fusionDone","fusionCheck","sellDone","enhanceDone"))p.remove(k)
                    if(tx.optBoolean("preparingMaterial"))p.put("prepared",p.optInt("prepared")+1)
                    RabbitWorkbench.trace(p,shop,strategy,"fused",tx)
                }
                p.put("fused",p.optInt("fused")+1);s.remove("shopTransaction");s.remove("planNavigation");s.put("label","合成结果已收到");return null
            }
            if(tx.optBoolean("inspectAfterRestart")&&panel==null&&confirmation==null&&CruiseFusionReceipt.inspectable(tx,shop)) {
                val entry=CruisePlanRunner.data(f,ITEM).singleOrNull{it.optString("kind")=="fusion"&&it.optBoolean("clickable")}
                if(entry!=null)return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,entry,"select"),"核对已合成饰品",now)
            }
            return wait(s,tx,now,"等待合成结果，未重复提交")
        }
        // Recheck the saved intent before any selection or confirmation after resuming.
        // An already-sent operation above is receipt-only; it must never be replayed.
        if(ids.any{it in strategy.protectedGifts})
            return CruisePlanRunner.stop(s,"合成材料中有已锁定的饰品，未提交")
        if(panel==null)return wait(s,tx,now,"等待合成面板")
        if(!CruiseFusionReceipt.unchanged(tx,shop))
            return CruisePlanRunner.stop(s,"合成库存已变化，未继续消耗材料")
        if(!CruiseFusionKeyword.matches(panel,strategy,tx.optString("targetKeyword",CruiseFusionKeyword.expected(strategy))))
            return CruisePlanRunner.stop(s,"合成关键词与所选体系不符，材料已保留")
        val selected=owned.filter{it.optBoolean("selected")}
        if(selected.any{it.optInt("gift") in strategy.protectedGifts})
            return CruisePlanRunner.stop(s,"合成材料中有已锁定的饰品，未提交")
        if(selected.any{it.optInt("instance") !in slots})return CruisePlanRunner.stop(s,"合成材料发生变化，未确认")
        if(confirmation!=null) {
            if(selected.size!=slots.size||selected.map{it.optInt("gift")}.sorted()!=ids.sorted()||
                confirmation.opt("starlight")!=tx.has("starPrice"))
                return CruisePlanRunner.stop(s,"合成材料或额外消耗未能核对，未确认")
            if(tx.has("expectedResult")&&panel.optInt("resultId")!=tx.getInt("expectedResult"))
                return CruisePlanRunner.stop(s,"当前游戏未确认这份固定配方，未消耗材料")
            if(!CruiseTargetFusion.previewMatches(tx,panel)||tx.has("targetTier")&&confirmation.optInt("resultTier")!=tx.getInt("targetTier"))
                return CruisePlanRunner.stop(s,"合成预览与目标不符，材料未消耗")
            if(!tx.has("fusionGoal")&&tx.has("expectedResult")&&strategy.selectedSystems.isNotEmpty()&&panel.optString("resultKeyword") !in strategy.keywords)
                return CruisePlanRunner.stop(s,"固定配方结果与所选体系不符，材料已保留")
            val button=CruisePlanRunner.button(f,confirmation,"confirm")?:return wait(s,tx,now,"等待合成确认")
            if(!CruiseFusionStars.reserve(s,tx,panel,confirmation,strategy.fusionStars))
                return CruisePlanRunner.stop(s,"合成星芒报价已变化，未确认")
            tx.put("phase","sent").put("generation",f.generation).put("at",now);s.remove("planNavigation")
            return CruisePlanRunner.send(s,f,button,"确认饰品合成",now,"plan_shop_fuse")
        }
        val remaining=owned.firstOrNull{it.optInt("instance") in slots&&!it.optBoolean("selected")}
        if(remaining!=null) {
            if(!remaining.optBoolean("allowed")||remaining.optInt("gift") !in ids||remaining.optBoolean("noCombine")||
                strategy.protectUpgraded&&remaining.optInt("upgrade",-1)!=0)return CruisePlanRunner.stop(s,"材料已改变，未继续合成")
            CruiseFusionScroll.reveal(s,f,tx,panel,remaining,now)?.let{return it.action}
            val signature=selected.joinToString(","){it.optInt("instance").toString()}
            if(tx.optString("selection","-")!=signature){tx.put("selection",signature);s.remove("planNavigation")}
            return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,remaining,"select"),"选择合成材料 · ${selected.size+1}/${slots.size}",now)
        }
        if(selected.size!=slots.size||panel.optInt("selectedCount")!=slots.size)return wait(s,tx,now,"等待材料核对")
        if(panel.opt("starlight") !is Boolean)return wait(s,tx,now,"读取合成星芒开关")
        if(tx.has("expectedResult")&&panel.optInt("resultId")!=tx.getInt("expectedResult"))
            return CruisePlanRunner.stop(s,"当前游戏未确认这份固定配方，未消耗材料")
        if(!CruiseTargetFusion.previewMatches(tx,panel))return CruisePlanRunner.stop(s,"合成预览与目标不符，材料未消耗")
        if(!tx.has("fusionGoal")&&tx.has("expectedResult")&&strategy.selectedSystems.isNotEmpty()&&panel.optString("resultKeyword") !in strategy.keywords)
            return CruisePlanRunner.stop(s,"固定配方结果与所选体系不符，材料已保留")
        val hasPrompt=panel.optBoolean("starAskVisible") ||
            f.controls.any{ it.path.contains("/EgoGiftCombinePanel") && it.path.contains("/DefaultModal/") }
        if(hasPrompt) {
            if(tx.has("starAsked"))return wait(s,tx,now,"等待祈愿确认关闭")
            if(!tx.has("starPrice"))return CruisePlanRunner.stop(s,"合成台有未核对的祈愿确认，未消耗材料")
            if(!CruiseFusionStars.promptMatches(s,tx,panel,strategy.fusionStars)) {
                if(CruiseWaitClock.elapsed(s,tx.optLong("starAt"),now)<4000)return wait(s,tx,now,"核对祈愿报价")
                return CruisePlanRunner.stop(s,"祈愿弹窗与报价不一致，未确认")
            }
            val ok=CruisePlanRunner.button(f,panel,"starAskConfirm")
            val cancel=CruisePlanRunner.button(f,panel,"starAskCancel")
            if(ok==null || cancel==null || !ok.path.contains("/DefaultModal/") ||
                ok.path.substringBeforeLast('/')!=cancel.path.substringBeforeLast('/'))return wait(s,tx,now,"等待祈愿确认按钮")
            val action=CruisePlanRunner.send(s,f,ok,"确认祈愿 · "+tx.getInt("starPrice")+" 星芒",now)?:return null
            tx.put("starAsked",true).put("starAt",now)
            return action
        }
        if(tx.has("starPrice")) {
            if(!panel.optBoolean("starlight")) {
                if(CruiseWaitClock.elapsed(s,tx.optLong("starAt"),now)<3000)return wait(s,tx,now,"核对星芒加成")
                if(tx.has("starAsked"))return CruisePlanRunner.stop(s,"祈愿结果待核对，未重复确认")
                // E.g. an already guaranteed keyword. Never toggle twice.
                tx.remove("starPrice");tx.put("starRejected",true)
            } else if(!CruiseFusionStars.matches(s,tx,panel,strategy.fusionStars))
                return CruisePlanRunner.stop(s,"合成星芒报价已变化，未确认")
        } else if(panel.optBoolean("starlight"))return CruisePlanRunner.stop(s,"未授权这次合成星芒，未提交")
        else if(!tx.has("starRejected")) {
            val price=CruiseFusionStars.quote(s,tx,panel,strategy.fusionStars)
            val toggle=CruisePlanRunner.button(f,panel,"starToggle")
            if(price!=null&&toggle!=null) {
                val action=CruisePlanRunner.send(s,f,toggle,"提高合成概率 · $price 星芒",now)?:return null
                CruiseFusionStars.remember(tx,panel,price,now)
                return action
            }
        }
        return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,panel,"combine"),"查看合成确认",now)
    }
    // GetEgoGifts supplies a complete inventory, unlike the virtualized material
    // list. Missing or malformed snapshots never establish a shortage.
    private fun definitelyTooFewMaterials(shop:JSONObject?,strategy:MirrorStrategy):Boolean {
        if(shop?.optBoolean("shopMode")!=true)return false
        val inventory=shop.optJSONArray("inventory")?:return false
        if(inventory.length()>300)return false
        var possible=0
        for(i in 0 until inventory.length()) {
            val row=inventory.optJSONObject(i)?:return false
            val gift=row.optInt("gift",-1)
            val grade=row.optInt("upgrade",-1)
            if(row.optInt("slot",-1)!=i||gift<=0||grade !in 0..10)return false
            val forbidden=row.opt("noCombine")==true||row.opt("constraint")==true||row.opt("hardship")==true
            if(!forbidden&&gift !in strategy.protectedGifts&&(!strategy.protectUpgraded||grade==0))possible++
        }
        return possible<2
    }
    // Empty model lists during the keyword transition are not a negative recipe result.
    // Positive matches bypass this path. A fully populated miss needs one fresh snapshot.
    internal fun awaitMaterials(p:JSONObject,key:String,elapsed:Long,rows:List<JSONObject>,panel:JSONObject):Boolean {
        if(p.optString("fusionCheck")!=key||elapsed<p.optLong("fusionCheckAt")) {
            p.put("fusionCheck",key).put("fusionCheckAt",elapsed)
            return true
        }
        val age=elapsed-p.optLong("fusionCheckAt")
        if(age==0L)return true
        if(age>=1500L)return false
        return panel.optInt("maximum") !in 2..5 || (panel.optJSONArray("poolIds")?.length()?:0)==0 ||
            (panel.optJSONArray("fusionScores")?.length()?:0)==0 || (panel.optJSONArray("fusionTiers")?.length()?:0)==0 ||
            rows.none{it.optBoolean("allowed")&&!it.optBoolean("empty")&&it.optInt("gift")>0}
    }
    private fun closeFusion(s:JSONObject,f:CruiseFrame,m:JSONObject,p:JSONObject,now:Long):CruiseBattle.Action? {
        p.put("fusionDone",true);return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,m,"close"),"返回商店",now)
    }
    private fun wait(s:JSONObject,tx:JSONObject,now:Long,label:String):CruiseBattle.Action? {
        if(CruiseWaitClock.expired(s,tx.optLong("at"),now))return CruisePlanRunner.stop(s,"$label；请核对后继续")
        s.put("label",label);return null
    }
    private fun leaveQuestion(shop:JSONObject):Boolean {
        val question=shop.optString("confirmText").replace(Regex("<[^>]+>"),"").trim().trimEnd('？','?')
        return question in setOf("要离开商店吗","Leave the shop","상점을 나가시겠습니까","ショップを出ますか")&&shop.optBoolean("shopMode")
    }

    internal fun leaveMain(shop:JSONObject):Boolean {
        val text=shop.optString("mainText").replace(Regex("<[^>]+>"),"").trim()
        return text in setOf("离开","离开商店","退出商店","Leave","Leave Shop","Exit Shop","退出する","退出","出る","나가기","상점 나가기")
    }

    internal fun saleMayHaveBeenSubmitted(tx:JSONObject):Boolean =
        listOf("generation","price","target","inspectAfterRestart").any(tx::has)

    private fun canAbandonSale(f:CruiseFrame,shop:JSONObject,tx:JSONObject,sameVisit:Boolean,now:Long):Boolean {
        val phase=tx.optString("phase")
        if(tx.optString("kind")!="sell"||phase !in setOf("enter","select")||
            !shop.optBoolean("shopMode")||shop.optInt("cost",-1)<0)return false
        val unchanged=tx.has("before")&&tx.optInt("before")==shop.optInt("cost")
        // An older build rolled rejected selection back to "select" but kept the
        // provisional gift. When nothing was submitted and this shop still has the
        // exact before balance, the journal can be discarded only from a proven exit.
        if(tx.has("gift")&&(phase!="select"||saleMayHaveBeenSubmitted(tx)||!unchanged))return false
        if(listOf(FUSION,CONFIRM,CruiseShopServices.UPGRADE,CruiseShopServices.UPGRADE_CONFIRM,
            CruiseShopServices.SELL,CruiseShopServices.SELL_CONFIRM,CruiseShopServices.SKILL,
            "Dungeon.Shop.EgoGiftPurchasePopupUI").any{CruisePlanRunner.data(f,it).isNotEmpty()})return false
        if(shop.has("confirm"))return leaveQuestion(shop)&&CruisePlanRunner.button(f,shop,"confirm")!=null
        val at=tx.optLong("at",-1)
        return at>=0&&now-at>=5_000&&leaveMain(shop)&&CruisePlanRunner.button(f,shop,"main")!=null&&
            (unchanged||(sameVisit&&tx.optString("phase")=="enter"&&!tx.has("before")))
    }

    private fun leave(s:JSONObject,f:CruiseFrame,shop:JSONObject,now:Long):CruiseBattle.Action? {
        if(shop.has("confirm")) {
            if(leaveQuestion(shop))
                return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,shop,"confirm"),"离开商店",now,"plan_leave_shop")
            return CruisePlanRunner.stop(s,"商店出现了其他确认，请处理后继续")
        }
        if(leaveMain(shop)&&MirrorGuide.active(s)==MirrorGuide.Rabbit)runCatching {
            val stock=shop.optJSONArray("inventory")
            if(stock!=null&&stock.length()<=300){
                val core=(0 until stock.length()).mapNotNull{stock.optJSONObject(it)}
                    .filter{it.optInt("gift") in setOf(9070,9065,9126,9131,9145,9021,9037,9833)}
                    .joinToString(","){"${it.optInt("gift")}+${it.optInt("upgrade")}"}
                com.example.limbuszhcn.PersistentDiagnosticLog.info("BybusCruise","RabbitShop floor=${s.optInt("mirrorFloor")+1} balance=${shop.optInt("cost")} core=$core")
            }
        }
        if(leaveMain(shop))
            return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,shop,"main"),"离开商店",now,"plan_leave_shop")
        return CruisePlanRunner.waitOrPause(s,now,"等待商店出口")
    }
}
