package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** Inventory is authoritative; pooled UI slots and newly available recipes are not receipts. */
internal object CruiseFusionReceipt {
    private data class Gift(val id:Int,val grade:Int)
    private fun inventory(a:JSONArray?):List<Gift>? {
        if(a==null||a.length() !in 1..300)return null
        return (0 until a.length()).map { i->
            val item=a.optJSONObject(i)?:return null
            if(!item.has("gift")||!item.has("upgrade"))return null
            val id=item.optInt("gift",-1);val grade=item.optInt("upgrade",-1)
            if(id<=0||grade !in 0..10)return null
            Gift(id,grade)
        }
    }
    private fun encode(items:List<Gift>)=JSONArray(items.map{JSONObject().put("gift",it.id).put("upgrade",it.grade)})
    private fun same(a:List<Gift>,b:List<Gift>)=a.groupingBy{it}.eachCount()==b.groupingBy{it}.eachCount()

    fun capture(tx:JSONObject,shop:JSONObject?,chosen:List<JSONObject>):Boolean {
        val before=inventory(shop?.optJSONArray("inventory"))?:return false
        val materials=inventory(JSONArray(chosen))?:return false
        if(materials.size !in 2..5||shop==null||shop.optInt("cost",-1)<0)return false
        val remaining=before.toMutableList()
        if(materials.any{!remaining.remove(it)})return false
        tx.put("beforeInventory",encode(before)).put("materials",encode(materials))
        return true
    }
    fun unchanged(tx:JSONObject,shop:JSONObject?):Boolean {
        val before=inventory(tx.optJSONArray("beforeInventory"))?:return false
        val current=inventory(shop?.optJSONArray("inventory"))?:return false
        return shop!=null&&shop.optInt("cost",-1)==tx.optInt("beforeCost",-2)&&same(before,current)
    }
    private fun fullReceipt(tx:JSONObject,after:List<Gift>):Boolean {
        val before=inventory(tx.optJSONArray("beforeInventory"))?:return false
        val materials=inventory(tx.optJSONArray("materials"))?:return false
        if(materials.size !in 2..5)return false
        val ids=tx.optJSONArray("gifts")?:return false
        if((0 until ids.length()).map{ids.optInt(it)}.sorted()!=materials.map{it.id}.sorted())return false
        val kept=before.toMutableList()
        if(materials.any{!kept.remove(it)})return false
        val added=after.toMutableList()
        if(kept.any{!added.remove(it)}||added.size!=1)return false
        return added.single().grade==0&&(!tx.has("expectedResult")||added.single().id==tx.optInt("expectedResult"))
    }
    fun inspectable(tx:JSONObject,shop:JSONObject?):Boolean {
        if(tx.optString("kind")!="fusion"||tx.optString("phase")!="sent"||shop==null||
            tx.optInt("beforeCost",-1)<0||shop.optInt("cost",-2)!=tx.getInt("beforeCost"))return false
        val after=inventory(shop.optJSONArray("inventory"))?:return false
        if(tx.has("beforeInventory"))return fullReceipt(tx,after)
        val ids=tx.optJSONArray("gifts")?:return false
        val wanted=(0 until ids.length()).map{ids.optInt(it)}
        return wanted.size in 2..5&&wanted.all{it>0}&&wanted.distinct().size==wanted.size&&
            tx.optInt("beforeCount")>=wanted.size&&wanted.none{id->after.any{it.id==id}}&&
            (!tx.has("expectedResult")||after.any{it.id==tx.optInt("expectedResult")})
    }
    fun received(tx:JSONObject,shop:JSONObject?,owned:List<JSONObject>,panel:JSONObject?,
                 confirmation:JSONObject?,generation:Long):Boolean {
        if(confirmation!=null||!inspectable(tx,shop)||generation<=tx.optLong("generation",-1))return false
        if(tx.has("beforeInventory"))return panel==null||panel.optInt("selectedCount",-1)==0
        // Old journals lack a full before snapshot. Never fabricate one from today's
        // inventory: reconcile only the original count and the now-empty material table.
        if(panel?.optInt("selectedCount",-1)!=0)return false
        val current=owned.filter{it.optBoolean("owned")&&it.has("empty")&&!it.optBoolean("empty")}
        val ids=tx.getJSONArray("gifts")
        if(current.size!=tx.getInt("beforeCount")-ids.length()+1||current.isEmpty())return false
        val actual=inventory(shop?.optJSONArray("inventory"))?:return false
        val visible=inventory(JSONArray(current))?:return false
        val remaining=actual.toMutableList()
        return visible.none{!remaining.remove(it)}
    }
}
