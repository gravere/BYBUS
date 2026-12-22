package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Opening the picker is not the refresh payment. Only its own confirm submits it. */
internal object CruiseKeywordRefresh {
    const val TYPE="MirrorDungeoShopKeywordRefreshPopup"
    fun migrateOpening(tx:JSONObject?) {
        // Before this protocol the only keyword-refresh input was the storefront
        // entry. No keyword or confirmation handler existed, despite the name sent.
        if(tx?.optString("kind")=="keywordRefresh"&&!tx.has("keywordFlow")&&tx.optString("phase")=="sent")
            tx.put("keywordFlow",1).put("phase","open")
    }
    fun next(s:JSONObject,f:CruiseFrame,strategy:MirrorStrategy,shop:JSONObject?,tx:JSONObject,now:Long):CruiseBattle.Action? {
        val panel=CruisePlanRunner.data(f,TYPE).singleOrNull()
            ?:return CruisePlanRunner.waitOrPause(s,now,"等待关键词刷新选项")
        if(shop==null||!shop.has("cost")||!panel.has("cost")||!panel.has("price")||!panel.has("selectedIndex"))
            return CruisePlanRunner.waitOrPause(s,now,"正在核对刷新报价")
        if(panel.getInt("price")!=tx.getInt("price")||panel.getInt("cost")!=tx.getInt("before")||shop.getInt("cost")!=tx.getInt("before"))
            return CruisePlanRunner.stop(s,"刷新报价已变化，未确认")
        val root=panel.optJSONArray("root")?.let{a->(0 until a.length()).joinToString("/"){a.optString(it)}}.orEmpty()
        if(root.isBlank())return CruisePlanRunner.waitOrPause(s,now,"读取刷新页面")
        val choices=CruisePlanRunner.data(f,"MirrorDungeonKeywordButton").filter {m->
            m.has("index")&&CruisePlanRunner.button(f,m,"select")?.path?.startsWith("$root/")==true
        }
        val targets=strategy.selectedSystems.toList()
        val selected=targets.getOrNull((s.optJSONObject("shopProgress")?.optInt("keywordRefresh")?:0) % targets.size.coerceAtLeast(1))?:strategy.system
        val choice=choices.singleOrNull{it.optString("keyword")==selected.keyword}
            ?:return CruisePlanRunner.stop(s,"当前商店没有所选体系的刷新选项")
        if(panel.getInt("selectedIndex")!=choice.getInt("index"))
            return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,choice,"select"),"选择${selected.title}刷新",now)
        val confirm=CruisePlanRunner.button(f,panel,"confirm")?.takeIf{it.path.startsWith("$root/")}
            ?:return CruisePlanRunner.waitOrPause(s,now,"等待刷新确认")
        val action=CruisePlanRunner.send(s,f,confirm,"确认关键词刷新",now,"plan_shop_service")?:return null
        tx.put("phase","sent").put("generation",f.generation).put("at",now)
        return action
    }
    fun receipt(shop:JSONObject,tx:JSONObject):Boolean {
        val count=shop.opt("refreshCount") as? Int?:return false
        val old=tx.opt("refreshCount") as? Int?:return false
        val before=tx.opt("before") as? Int?:return false
        val price=tx.opt("price") as? Int?:return false
        if(price !in 0..before||shop.opt("cost")!=before-price||old<0||count<0)return false
        if(count.toLong()==old+1L)return true
        val free=if(tx.optString("kind")=="keywordRefresh")"freeKeywordRefreshCount" else "freeRefreshCount"
        val left=tx.opt(free) as? Int?:return false
        return count==old&&price==0&&left>0&&shop.opt(free)==left-1
    }
}
