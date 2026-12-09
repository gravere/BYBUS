package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** Stock can be rebuilt after purchase; require the full exact inventory delta if its slot disappears. */
internal object CruisePurchaseReceipt {
    private data class Gift(val id:Int,val level:Int)

    private fun inventory(rows:JSONArray?):List<Gift>? {
        if(rows==null||rows.length()>300)return null
        return (0 until rows.length()).map { i->
            val row=rows.optJSONObject(i)?:return null
            val id=row.optInt("gift",-1);val level=row.optInt("upgrade",-1)
            if(row.optInt("slot",-1)!=i||id<=0||level !in 0..10)return null
            Gift(id,level)
        }
    }

    fun capture(tx:JSONObject,shop:JSONObject,generation:Long) {
        val gifts=inventory(shop.optJSONArray("inventory"))?:return
        val refresh=shop.optInt("refreshCount",-1)
        if(shop.optBoolean("shopMode")&&refresh>=0) {
            tx.put("beforePurchaseInventory",JSONArray(gifts.mapIndexed{i,gift->
                JSONObject().put("slot",i).put("gift",gift.id).put("upgrade",gift.level)
            }))
                .put("purchaseRefreshCount",refresh).put("purchaseGeneration",generation)
        }
    }

    fun added(tx:JSONObject,shop:JSONObject,generation:Long):Boolean {
        if(!tx.has("purchaseGeneration")||generation<=tx.optLong("purchaseGeneration")||
            !shop.optBoolean("shopMode")||shop.optInt("refreshCount",-1)!=tx.optInt("purchaseRefreshCount",-2))return false
        val before=inventory(tx.optJSONArray("beforePurchaseInventory"))?:return false
        val remaining=inventory(shop.optJSONArray("inventory"))?.toMutableList()?:return false
        if(before.any{!remaining.remove(it)})return false
        return remaining.singleOrNull()==Gift(tx.optInt("gift"),0)
    }
}
