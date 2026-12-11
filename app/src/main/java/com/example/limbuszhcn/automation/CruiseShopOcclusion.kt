package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Stop a recovery loop after independent rejections of the same shop navigation. */
internal object CruiseShopOcclusion {
    const val KEY = "shopOcclusion"
    private const val LIMIT = 3
    private const val RESET_AFTER_MS = 30_000L

    /** Close only a known leftover management panel, never a payment confirmation
     * or a panel that owns the saved transaction. The touch still needs a fresh raycast. */
    internal fun coveringPanel(frame:CruiseFrame, tx:JSONObject?, evidence:JSONObject?):JSONObject? {
        if(tx?.optString("phase")!="enter")return null
        val ancestors=evidence?.optJSONArray("centreAncestors")?:return null
        val owners=(0 until minOf(ancestors.length(),20)).mapNotNull {
            (ancestors.opt(it) as? Int)?.takeIf{value->value!=0}
        }.toSet()
        val expected=when(tx.optString("kind")) {
            "skill","skillSearch"->CruiseShopServices.SKILL
            "enhance"->CruiseShopServices.UPGRADE
            "sell"->CruiseShopServices.SELL
            else->return null
        }
        if(listOf(CruiseShopServices.UPGRADE_CONFIRM,CruiseShopServices.SELL_CONFIRM,
                "EGOGift.EgoGiftCombineConfirmUI","Dungeon.Shop.EgoGiftPurchasePopupUI")
            .any{CruisePlanRunner.data(frame,it).isNotEmpty()})return null
        val panels=listOf(CruiseShopServices.UPGRADE,CruiseShopServices.SELL,CruiseShopServices.SKILL)
            .flatMap{CruisePlanRunner.data(frame,it)}
        return panels.singleOrNull()?.takeIf {
            it.optString("type")!=expected && !it.optBoolean("confirming") &&
                it.optInt("hitOwner") in owners &&
                CruisePlanRunner.button(frame,it,"close")!=null
        }
    }

    fun recover(state:JSONObject, frame:CruiseFrame, now:Long):CruiseBattle.Action? {
        val rejected=state.optJSONObject(KEY)?:return null
        if(rejected.optInt("pid")!=frame.pid || rejected.optLong("displayEpoch")!=frame.raw.optLong("displayEpoch") ||
            now-rejected.optLong("at") !in 0..15_000 || frame.raw.optBoolean("displayTransition") ||
            frame.raw.optBoolean("touchActive"))return null
        val panel=coveringPanel(frame,state.optJSONObject("shopTransaction"),rejected.optJSONObject("evidence"))?:return null
        val visit="${frame.pid}:${frame.raw.optLong("displayEpoch")}:${rejected.optString("visit")}:${panel.optInt("hitOwner")}"
        val previous=state.optJSONObject("shopOcclusionClose")
        val attempts=if(previous?.optString("visit")==visit)previous.optInt("attempts") else 0
        if(attempts>=2)return CruisePlanRunner.stop(state,"商店面板未能关闭，进度已保留")
        return CruisePlanRunner.send(state,frame,CruisePlanRunner.button(frame,panel,"close"),
            "关闭已结束的商店面板",now,"plan_shop_clear_layer")?.also {
            state.put("shopOcclusionClose",JSONObject().put("visit",visit).put("attempts",attempts+1))
        }
    }

    fun rejected(
        state: JSONObject, frame: CruiseFrame, pending: JSONObject, receipt: JSONObject, now: Long
    ): Boolean {
        val id = pending.optString("id")
        if (id.isEmpty() || id != receipt.optString("id")) return false
        if (receipt.optBoolean("delivered")) {
            state.remove(KEY)
            return false
        }
        val path = pending.optString("path")
        val generation = pending.optLong("generation", -1)
        val display = pending.optLong("displayEpoch", -1)
        if (pending.optString("purpose") !in setOf("plan_navigate","plan_shop_clear_layer") ||
            receipt.optString("reason") != "occluded" ||
            receipt.opt("attempted") != false || receipt.opt("delivered") != false ||
            pending.optInt("pid") != frame.pid || generation <= 0 || frame.generation < generation ||
            display < 0 || display != frame.raw.optLong("displayEpoch", -1) ||
            frame.raw.optBoolean("truncated") || frame.raw.optBoolean("displayTransition") ||
            frame.raw.optBoolean("touchActive") || (frame.raw.optJSONObject("lastUserInput")?.optLong("at") ?: 0) > pending.optLong("createdAt") ||
            path.isBlank() || path.length > 2048 || !CruiseShop.present(frame) ||
            frame.raw.optJSONObject("battle")?.optBoolean("active") == true) return false

        val visit = "${state.optInt("planStep")}:${state.optInt("completedInStep")}:${state.optString("shopVisit").take(48)}"
        val previous = state.optJSONObject(KEY)
        if (previous?.optString("id") == id) return false
        val same = previous != null && previous.optString("path") == path &&
            previous.optInt("pid") == frame.pid && previous.optLong("displayEpoch") == display &&
            previous.optString("visit") == visit && now - previous.optLong("at") in 0..RESET_AFTER_MS
        if (same && generation <= previous!!.optLong("generation")) return false
        val count = if (same) previous!!.optInt("attempts").coerceIn(0, LIMIT) + 1 else 1
        val record = JSONObject().put("id",id).put("path",path).put("visit",visit)
            .put("pid",frame.pid).put("displayEpoch",display).put("generation",generation).put("at",now)
            .put("attempts",count.coerceAtMost(LIMIT))
        receipt.optJSONObject("occlusionEvidence")?.let { record.put("evidence",it) }
        state.put(KEY,record)
        if (count < LIMIT) return false
        // The raycast rejected DOWN. Preserve spend/receipt journals for ordinary resumption.
        state.put("status","paused").put("label","商店控件反复被遮挡，已暂停")
        state.remove("takeoverRequested")
        return true
    }
}
