package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** Inventory is authoritative; pooled UI slots and newly available recipes are not receipts. */
internal object CruiseFusionReceipt {
    private const val RUN="Dungeon.Mirror.MirrorDungeonUIManager"
    private const val NODE="Dungeon.Mirror.Map.UI.MirrorDungeonNodeUI"
    const val DEPARTED="departedFusion"

    // A dispatched fusion belongs to the shop where it was made. After the
    // player has left, inventory can contain unrelated rewards, so do not
    // reconcile the old payment against a later shop or replay it there.
    internal fun retireDeparted(s:JSONObject,f:CruiseFrame,now:Long,shop:JSONObject?=null):Boolean {
        val tx=s.optJSONObject("shopTransaction")?:return false
        if(tx.optString("kind")!="fusion" || tx.optString("phase")!="sent" ||
            s.optString("status") !in setOf("running","recovering") ||
            s.has("pending") || s.has("unconfirmedInput") || s.has("mirrorRewardTx") ||
            f.pid<=0 || f.generation<=0 || now-f.elapsed !in 0..2500L ||
            f.raw.optBoolean("truncated") || f.raw.optBoolean("displayTransition") ||
            f.raw.optBoolean("touchActive") || f.raw.optJSONObject("battle")?.optBoolean("active")==true ||
            f.models("EGOGift.EgoGiftCombinePanelUI").isNotEmpty() ||
            f.models("EGOGift.EgoGiftCombineConfirmUI").isNotEmpty())return false
        val progress=s.optJSONObject("shopProgress")?:return false
        val old=progress.optString("key").split(':').map { it.toIntOrNull()?:return false }
        val live=s.optString("shopVisit").split(':').map { it.toIntOrNull()?:return false }
        val sent=tx.optLong("generation",-1)
        if(old.size!=6 || live.size!=4 || old[0]<=0 || old[5]==0 || old[1] !in 0..14 ||
            old[2]<0 || old[3]<0 || old[4]<0 || live[3]!=old[4] || live[3]!=s.optInt("completedInStep") ||
            sent<=0 || old[0]==f.pid && f.generation<=sent)return false
        val run=f.models(RUN).singleOrNull()?:return false
        val floor=run.optInt("floor",-1)
        if(floor !in 0..14 || run.opt("running")!=true || run.opt("ended")!=false ||
            run.opt("cleared")!=false || run.optInt("dungeon")<=0)return false
        val nodes=f.models(NODE)
        if(shop==null) {
            if(CruiseShop.present(f) || live!=old.subList(1,5))return false
            // A reachable, bound map button plus a changed floor or a spent
            // shop node. A panel disappearing by itself proves nothing.
            if(nodes.none{it.opt("next")==true && it.opt("interactable")==true && it.opt("shown")==true &&
                    CruisePlanRunner.button(f,it,"enter")!=null})return false
            if(floor==old[1] && nodes.count{it.optInt("sector",-1)==old[2] && it.optInt("room",-1)==old[3] &&
                    it.optString("encounterName")=="MIRROR_SHOP" && it.opt("visited")==true && it.opt("next")==false}!=1)return false
        } else {
            // A saved task may first be resumed directly in a new shop. A
            // new PID/controller never establishes a new visit on its own.
            if(live==old.subList(1,5) || live[0]!=floor || live[1]<0 || live[2]<0 ||
                shop.opt("shopMode")!=true || shop.optInt("instance")==0 || shop.optInt("cost",-1)<0 ||
                shop.has("confirm") || CruiseShopServices.present(f) ||
                f.models("Dungeon.Shop.EgoGiftPurchasePopupUI").isNotEmpty())return false
            if(floor==old[1] && nodes.count{it.optInt("sector",-1)==live[1] && it.optInt("room",-1)==live[2] &&
                    it.optString("encounterName")=="MIRROR_SHOP" && it.opt("visited")==true && it.opt("next")==true}!=1)return false
        }
        // Count the reserved attempt once. Never credit a result or release
        // the stars held at dispatch in the absence of a verified receipt.
        CruiseTargetFusion.reserveAttempt(s,tx)
        s.put(DEPARTED,JSONObject().put("generation",sent).put("observedGeneration",f.generation)
            .put("fromFloor",old[1]).put("floor",floor).put("shop",shop!=null)
            .put("reserved",s.optInt("fusionStarsSpent")).put("materials",tx.optJSONArray("gifts")?.length()?:0))
        s.remove("shopTransaction")
        s.remove("fusionKeywordState")
        s.remove("planNavigation")
        s.remove(CruiseShopWatchdog.KEY)
        return true
    }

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
