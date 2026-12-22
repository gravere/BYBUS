package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Match a paid, free or refunded refresh before the shop can send another input. */
internal object CruiseShopRefresh {
    const val ITEM="Dungeon.Shop.MirrorDungeonShopItemSlot"
    const val SHOP="Dungeon.Shop.MirrorDungeonShopUIController"
    private const val WINDOW="refreshWindow"
    private val panels=listOf(CruiseKeywordRefresh.TYPE,"Dungeon.Shop.EgoGiftPurchasePopupUI",
        "EGOGift.EgoGiftCombinePanelUI","EGOGift.EgoGiftCombineConfirmUI")
    // New Release Pamphlet can return the entire fee after a paid restock.
    private const val REFUND_GIFT=9186
    enum class Result { WAIT, SETTLING, CONFIRMED, REFUNDED }

    fun eligible(shop:JSONObject)=CruiseShop.checkedStock(shop.optJSONArray("inventory"))?.containsKey(REFUND_GIFT)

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

    fun inspect(s:JSONObject,f:CruiseFrame,tx:JSONObject,shop:JSONObject?):Result {
        fun reset():Result { tx.remove(WINDOW);return Result.WAIT }
        if(tx.optBoolean("inspectAfterRestart")&&f.generation==tx.optLong("generation")&&
            f.elapsed-tx.optLong("readbackAt") in 0..5000)return Result.SETTLING
        if(shop==null||f.generation<=tx.optLong("generation")||s.has("pending")||shop.has("confirm")||
            f.raw.optBoolean("truncated")||f.raw.optBoolean("displayTransition")||f.raw.optBoolean("touchActive")||
            CruisePopups.present(f)||CruiseShopServices.present(f)||panels.any{f.models(it).isNotEmpty()})return reset()
        val exact=CruiseKeywordRefresh.receipt(shop,tx)
        val sent=delivered(s,f,tx)
        // Existing exact receipts remain usable when the old delivery log has expired.
        if(sent==null&&!tx.optBoolean("inspectAfterRestart"))return if(exact)Result.CONFIRMED else reset()
        val at=when(val time=f.raw.opt("capturedElapsed")){
            null->f.elapsed;is Long->time;is Int->time.toLong();else->return reset()
        }
        if(at<=(sent?:0)||at>f.elapsed)return reset()
        val items=f.models(ITEM)
        val quote=items.singleOrNull{it.optString("kind")==tx.optString("kind")}
        val stock=stock(items)
        if(!exact&&(!refundCandidate(shop,tx,items)||shop.opt("itemsVisible")!=true||shop.opt("shopMode")!=true||
            !CruiseShop.leaveMain(shop)||CruisePlanRunner.button(f,shop,"main")==null||s.has("unconfirmedInput")||
            f.raw.optJSONObject("lastUserInput")?.optLong("at")?.let{it>=tx.optLong("at")}==true))return reset()
        // Require independent captures after a possible refund. A balance that has
        // not caught up with the counter yet must not be booked as a refund.
        val key=listOf(f.pid,shop.opt("instance"),f.raw.opt("displayEpoch"),shop.opt("cost"),
            shop.opt("refreshCount"),stock,quote?.opt("price"),quote?.opt("clickable"),exact).joinToString("|")
        val settle=if(!exact||tx.optInt("price")>0&&eligible(shop)==true)1500L else 350L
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
        return if(exact)Result.CONFIRMED else Result.REFUNDED
    }
}
