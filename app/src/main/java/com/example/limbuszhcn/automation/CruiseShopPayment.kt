package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.json.JSONArray

/** Reconcile paid, free and refunded shop operations before the shop can send another input. */
internal object CruiseShopPayment {
    const val ITEM="Dungeon.Shop.MirrorDungeonShopItemSlot"
    const val SHOP="Dungeon.Shop.MirrorDungeonShopUIController"
    private const val WINDOW="feeWindow"
    private val panels=listOf(CruiseKeywordRefresh.TYPE,"Dungeon.Shop.EgoGiftPurchasePopupUI",
        "EGOGift.EgoGiftCombinePanelUI","EGOGift.EgoGiftCombineConfirmUI")
    // New Release Pamphlet can return the entire fee after a paid restock.
    private const val UPGRADE_REFUND=9185
    private const val REFRESH_REFUND=9186
    private const val UPGRADE_DISCOUNT=9189
    private const val PURCHASE_DISCOUNT=9191
    enum class Result { WAIT, SETTLING, CONFIRMED, REFUNDED, SKIP_UNCHANGED_FREE }

    // Only estimates for future purchases use catalog rates. The live quote
    // already includes discounts, including those from other sources.
    private fun estimate(inventory:JSONArray?,base:Int,voucher:Int):Int =
        if(CruiseShop.checkedStock(inventory)?.containsKey(voucher)==true)(base*7+9)/10 else base
    fun upgradeBudget(inventory:JSONArray?,base:Int)=estimate(inventory,base,UPGRADE_DISCOUNT)
    fun purchaseBudget(inventory:JSONArray?,base:Int)=estimate(inventory,base,PURCHASE_DISCOUNT)

    fun eligible(shop:JSONObject,upgrade:Boolean=false)=CruiseShop.checkedStock(shop.optJSONArray("inventory"))
        ?.containsKey(if(upgrade)UPGRADE_REFUND else REFRESH_REFUND)

    // Never apply the catalog discount a second time. A lower final quote is
    // usable only for the same bound, unique offer, never for a changed product.
    fun purchasePrice(shop:JSONObject,tx:JSONObject,product:JSONObject,popup:JSONObject):Int? {
        val before=tx.opt("before") as? Int?:return null
        val cap=tx.opt("price") as? Int?:return null
        val listed=product.opt("price") as? Int?:return null
        val after=popup.opt("afterCost") as? Int?:return null
        if(before !in 0..1_000_000||cap !in 0..before||listed !in 0..cap||after !in 0..before||
            popup.opt("gift")!=tx.opt("gift")||product.opt("gift")!=tx.opt("gift")||
            shop.opt("cost")!=before||popup.opt("beforeCost")!=before||
            product.opt("priceVerified")==false||product.opt("sold")!=false||product.opt("clickable")!=true)return null
        val price=before-after
        if(price==cap&&listed==cap)return price
        if(price !in 1..listed||product.opt("priceVerified")!=true||product.opt("usesCost")!=true||
            tx.optInt("entry")==0||product.opt("instance")!=tx.opt("entry")||
            popup.opt("bindingMatches")!=1||popup.opt("productSlot")!=tx.opt("entry"))return null
        if(price!=listed) {
            val expected=purchaseBudget(shop.optJSONArray("inventory"),listed)
            if(expected==listed||price !in (expected-1)..expected)return null
        }
        return price
    }

    fun upgradeRefund(shop:JSONObject,tx:JSONObject,slot:JSONObject?=null):Boolean {
        val before=tx.opt("before") as? Int?:return false
        val price=tx.opt("price") as? Int?:return false
        val target=tx.opt("target") as? Int?:return false
        val id=tx.opt("gift") as? Int?:return false
        val offer=tx.optJSONObject("enhancementWindow")?:return false
        val from=offer.opt("upgrade") as? Int?:return false
        if(id<=0||price !in 1..before||target !in 1..2||from !in 0 until target||
            offer.opt("gift")!=id||offer.opt("target")!=target||offer.opt("before")!=before||
            offer.opt("after")!=before-price||shop.opt("cost")!=before||tx.opt("refundEligible")==false)return false
        val inventory=shop.optJSONArray("inventory")
        if(inventory==null)return tx.opt("refundEligible")==true&&slot?.opt("gift")==id&&slot.opt("upgrade")==target
        if(eligible(shop,true)!=true)return false
        val owned=(0 until inventory.length()).mapNotNull(inventory::optJSONObject).singleOrNull{it.opt("gift")==id}
        return owned?.opt("upgrade")==target&&(slot==null||slot.opt("gift")==id&&slot.opt("upgrade")==target)
    }

    private fun refundCandidate(shop:JSONObject,tx:JSONObject,items:List<JSONObject>):Boolean {
        val price=tx.opt("price") as? Int?:return false
        val before=tx.opt("before") as? Int?:return false
        val count=tx.opt("refreshCount") as? Int?:return false
        if(price !in 1..before||shop.opt("cost")!=before||count !in 0 until Int.MAX_VALUE||
            shop.opt("refreshCount")!=count+1||tx.opt("refundEligible")==false||eligible(shop)!=true)return false
        val kind=tx.optString("kind")
        val free=if(kind=="refresh")"freeRefreshCount" else "freeKeywordRefreshCount"
        if(tx.has(free)&&tx.opt(free)!=shop.opt(free))return false
        val entry=items.singleOrNull{it.optString("kind")==kind}
        val higherQuote=entry?.opt("priceVerified")==true&&entry.opt("usesCost")==true&&
            (entry.opt("price") as? Int?:0)>price
        val old=tx.optString("stock")
        val current=stock(items)?:return false
        return higherQuote||(old.isNotEmpty()&&old!=current&&old.count{it==','}==current.count{it==','})
    }

    fun canReconcile(f:CruiseFrame,shop:JSONObject,tx:JSONObject):Boolean =
        tx.optString("kind") in setOf("refresh","keywordRefresh")&&tx.optString("phase")=="sent"&&
            (CruiseKeywordRefresh.receipt(shop,tx)||refundCandidate(shop,tx,f.models(ITEM)))

    // Stable across Unity object reuse and row reordering. Never export the gift IDs.
    fun stock(items:List<JSONObject>):String? {
        val gifts=items.filter{it.optString("kind")=="gift"}
        if(gifts.size !in 1..64)return null
        return gifts.map {
            val id=it.opt("gift") as? Int?:return null
            val sold=it.opt("sold") as? Boolean?:return null
            if(id<=0)return null
            if(sold)-id else id
        }.sorted().joinToString(",")
    }

    private fun delivered(s:JSONObject,f:CruiseFrame,tx:JSONObject):Long? {
        val input=s.optJSONObject("lastInput")?:return null
        if(input.optString("purpose")!="plan_shop_service"||input.optInt("pid")!=f.pid||
            input.optLong("generation",-1)!=tx.optLong("generation")||input.opt("attempted")!=true||
            input.opt("delivered")!=true||s.has("pending")||s.has("unconfirmedInput"))return null
        return input.optLong("at").takeIf{it>0&&it>=tx.optLong("at")}
    }

    // A title/menu touch in the new process predates explicit recovery. It must
    // already be the resume baseline when the *same saved shop* is reidentified.
    // Never move this boundary forward as subsequent touches are observed.
    fun rebind(s:JSONObject,f:CruiseFrame,tx:JSONObject,previousPid:Int?) {
        tx.remove(WINDOW)
        tx.remove("priorTouch")
        tx.put("readbackAt",f.elapsed)
        val touch=f.raw.optJSONObject("lastUserInput")?.optLong("at")?:return
        val epoch=s.optLong("inputEpochStartedAt")
        if(previousPid!=null&&previousPid>0&&previousPid!=f.pid&&f.pid>0&&
            touch>0&&touch==s.optLong("resumeTouchAt")&&touch<epoch&&epoch<=f.elapsed&&!f.raw.optBoolean("touchActive"))
            tx.put("priorTouch",touch)
    }

    fun inspect(s:JSONObject,f:CruiseFrame,tx:JSONObject,shop:JSONObject?,slot:JSONObject?=null):Result {
        val upgrading=tx.optString("kind")=="enhance"
        fun reset():Result { tx.remove(WINDOW);return Result.WAIT }
        if(tx.optBoolean("inspectAfterRestart")&&f.generation==tx.optLong("generation")&&
            f.elapsed-tx.optLong("readbackAt") in 0..5000)return Result.SETTLING
        if(shop==null||f.generation<=tx.optLong("generation")||s.has("pending")||shop.has("confirm")||
            f.raw.optBoolean("truncated")||f.raw.optBoolean("displayTransition")||f.raw.optBoolean("touchActive")||
            CruisePopups.present(f)||(!upgrading&&CruiseShopServices.present(f))||
            panels.any{f.models(it).isNotEmpty()})return reset()
        // The enhancement caller has already matched the target gift and grade.
        val exact=if(upgrading)shop.opt("cost")==tx.optInt("before")-tx.optInt("price")
            else CruiseKeywordRefresh.receipt(shop,tx)
        val sent=delivered(s,f,tx)
        // Existing exact receipts remain usable when the old delivery log has expired.
        if(sent==null&&!tx.optBoolean("inspectAfterRestart"))return if(exact)Result.CONFIRMED else reset()
        val at=when(val time=f.raw.opt("capturedElapsed")){
            null->f.elapsed;is Long->time;is Int->time.toLong();else->return reset()
        }
        if(at<=(sent?:0)||at>f.elapsed)return reset()
        val items=if(upgrading)emptyList() else f.models(ITEM)
        val quote=items.singleOrNull{it.optString("kind")==tx.optString("kind")}
        val stock=if(upgrading)tx.opt("target") else stock(items)
        // A delivered zero-price button can leave every field unchanged. Abandon
        // this optional refresh only after observing the same shop and full stock.
        // A paid action or a quote change can never take this path.
        val unchangedFree = !exact && !upgrading && sent!=null && !tx.optBoolean("inspectAfterRestart") &&
            tx.optString("kind")=="refresh" && tx.opt("price")==0 && tx.optInt("freeRefreshCount")>0 &&
            tx.optInt("shopInstance")!=0 && shop.opt("instance")==tx.opt("shopInstance") &&
            shop.opt("cost")==tx.opt("before") && shop.opt("refreshCount")==tx.opt("refreshCount") &&
            shop.opt("freeRefreshCount")==tx.opt("freeRefreshCount") && stock!=null && tx.opt("stock")==stock &&
            quote!=null && quote.opt("instance")==tx.opt("entry") && quote.opt("price")==0 &&
            quote.opt("clickable")==true && quote.opt("priceVerified")==true && quote.opt("usesCost")==true &&
            quote.opt("sold")==false && CruisePlanRunner.button(f,quote,"select")!=null
        if(!exact) {
            val touch=f.raw.optJSONObject("lastUserInput")?.optLong("at")
            if(s.has("unconfirmedInput")||touch!=null&&touch>=tx.optLong("at")&&
                !(tx.optBoolean("inspectAfterRestart")&&touch==tx.optLong("priorTouch",-1)))return reset()
            if(upgrading) {
                if(!upgradeRefund(shop,tx,slot))return reset()
            } else if((!unchangedFree&&!refundCandidate(shop,tx,items))||shop.opt("itemsVisible")!=true||shop.opt("shopMode")!=true||
                !CruiseShop.leaveMain(shop)||CruisePlanRunner.button(f,shop,"main")==null)return reset()
        }
        // Require independent captures after a possible refund. A balance that has
        // not caught up with the counter yet must not be booked as a refund.
        val key=listOf(f.pid,shop.opt("instance"),f.raw.opt("displayEpoch"),shop.opt("cost"),
            shop.opt("refreshCount"),stock,quote?.opt("price"),quote?.opt("clickable"),exact).joinToString("|")
        val settle=if(unchangedFree) 6000L else if(!exact||tx.optInt("price")>0&&eligible(shop,upgrading)==true)1500L else 350L
        // A resumed legacy transaction may already be past the original deadline.
        // Allow one bounded readback, without renewing the transaction or sending input.
        val first=tx.optLong("readbackAt",at)
        if(!tx.has("readbackAt"))tx.put("readbackAt",at)
        val waiting=if(at-first in 0..5000)Result.SETTLING else Result.WAIT
        val window=tx.optJSONObject(WINDOW)
        if(window==null||window.optString("key")!=key||at-window.optLong("last") !in 0..2500) {
            tx.put(WINDOW,JSONObject().put("key",key).put("generation",f.generation).put("first",at).put("last",at))
            return waiting
        }
        if(f.generation<=window.optLong("generation")||at<=window.optLong("last"))return waiting
        window.put("last",at).put("generation",f.generation)
        if(CruiseWaitClock.elapsed(s,window.getLong("first"),at)<settle)return waiting
        if(unchangedFree)return Result.SKIP_UNCHANGED_FREE
        return if(exact)Result.CONFIRMED else Result.REFUNDED
    }
}
