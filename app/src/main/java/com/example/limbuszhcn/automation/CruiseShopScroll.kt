package com.example.limbuszhcn.automation

import org.json.JSONObject
import kotlin.math.abs

/** A product may be active and on screen, yet clipped by its ScrollRect. */
internal object CruiseShopScroll {
    fun reveal(s:JSONObject,f:CruiseFrame,p:JSONObject,shop:JSONObject,item:JSONObject,now:Long,upgrade:Boolean=false):CruiseFusionScroll.Step? {
        if(!shop.optBoolean(if(upgrade)"upgradeViewportRequired" else "productViewportRequired"))return null // Older recorded frame format.
        val left=shop.optDouble("scrollLeft");val right=shop.optDouble("scrollRight")
        val top=shop.optDouble("scrollTop");val bottom=shop.optDouble("scrollBottom")
        val x=item.optDouble("centerX");val y=item.optDouble("centerY");val pos=shop.optDouble("scrollPosition")
        val view=CruisePlanRunner.button(f,shop,"scroll")
        val role=if(upgrade)"shop_upgrade_scroll" else "shop_scroll"
        val label=if(upgrade)"查看指定强化饰品" else "查看目标商品"
        if(listOf(left,right,top,bottom,x,y,pos).any{!it.isFinite()}||left<0||right>f.width||top<0||bottom>f.height||
            right-left<20||bottom-top<20||x !in left..right||view?.role!=role||
            view.x !in left..right||view.y !in top..bottom)
            return CruiseFusionScroll.Step(CruisePlanRunner.waitOrPause(s,now,"等待商品列表布局"))
        val margin=(bottom-top)*.08
        if(y in top+margin..bottom-margin) {p.remove("productScroll");return null}
        val id=item.optInt("instance");val previous=p.optJSONObject("productScroll")
        val attempts=if(previous?.optInt("item")==id)previous.optInt("attempts") else 0
        if(attempts>=12)return CruiseFusionScroll.Step(CruisePlanRunner.stop(s,"未能滚动到商品，进度已保留"))
        val moved=previous?.optInt("item")!=id||abs(previous.optDouble("position",-2.0)-pos)>.002||
            abs(previous.optDouble("targetY",y)-y)>2
        var stalled=0
        if(moved)s.remove("planNavigation") else {
            val sent=s.optJSONObject("lastInput")
            if(sent?.optString("purpose")!="plan_scroll_shop"||!sent.optBoolean("delivered")||
                sent.optLong("at")<previous!!.optLong("at")||f.elapsed<=previous.optLong("frameAt")||
                now-sent.optLong("at")<1800)return CruiseFusionScroll.Step(CruisePlanRunner.waitOrPause(s,now,"等待商品列表滚动"))
            stalled=previous.optInt("stalled")+1
            if(stalled>2)return CruiseFusionScroll.Step(CruisePlanRunner.stop(s,"商品列表未响应滑动，进度已保留"))
            s.remove("planNavigation")
        }
        val direction=if(y>bottom-margin)-1 else 1
        val distance=minOf((bottom-top)*.35,if(direction<0)view.y-top-margin else bottom-margin-view.y)
        if(distance<4)return CruiseFusionScroll.Step(CruisePlanRunner.waitOrPause(s,now,"等待商品列表布局"))
        val action=CruisePlanRunner.send(s,f,view,label,now,"plan_scroll_shop")
            ?.copy(dragY=(direction*distance/f.height).coerceIn(-.35,.35))
        if(action!=null)p.put("productScroll",JSONObject().put("item",id).put("position",pos).put("targetY",y)
            .put("attempts",attempts+1).put("stalled",stalled).put("at",now).put("frameAt",f.elapsed))
        return CruiseFusionScroll.Step(action)
    }
}
