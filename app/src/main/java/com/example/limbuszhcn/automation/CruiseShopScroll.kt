package com.example.limbuszhcn.automation

import org.json.JSONObject
import kotlin.math.abs

/** A product may be active and on screen, yet clipped by its ScrollRect. */
internal object CruiseShopScroll {
    /** Product and skill lists can be separate or share a ScrollRect. Only steer a
     * skill by its own content coordinates. For fixed services, return the product
     * list to its top before leaving the buying phase. Never scroll a review. */
    fun prepareSkill(s:JSONObject,f:CruiseFrame,p:JSONObject,shop:JSONObject,item:JSONObject,now:Long):CruiseFusionScroll.Step? {
        val entry=item.optInt("instance")
        if(entry==0||s.has("shopTransaction")||shop.has("confirm"))return null
        val skill=shop.optJSONObject("skillViewport")
        val ids=skill?.optJSONArray("entries")
        val owned=ids!=null&&(0 until ids.length()).any{ids.optInt(it)==entry}
        val viewport=if(owned)skill!! else shop
        val pos=viewport.optDouble("scrollPosition")
        val top=viewport.optDouble("scrollTop")
        val bottom=viewport.optDouble("scrollBottom")
        val height=bottom-top
        val y=item.optDouble("centerY")
        val target=CruisePlanRunner.button(f,item,"select")
        fun skip():CruiseFusionScroll.Step {
            p.put("skillDone_"+entry,true);p.remove("skillScroll")
            s.remove("planNavigation");s.put("label","技能入口暂不可用，继续整理商店")
            return CruiseFusionScroll.Step(null)
        }
        val previous=p.optJSONObject("skillScroll")?.takeIf{it.optInt("entry")==entry}
        val count=previous?.optInt("attempts")?:0
        val view=CruisePlanRunner.button(f,viewport,"scroll")?.takeIf{it.role=="shop_scroll"}
        val valid=view!=null&&pos.isFinite()&&height>24&&top>=0&&bottom<=f.height&&
            view.y>top&&view.y<bottom&&view.x>viewport.optDouble("scrollLeft")&&view.x<viewport.optDouble("scrollRight")
        if(!valid||view==null||owned&&!y.isFinite())return if(owned||target==null)skip() else null
        if(previous!=null) {
            if(f.elapsed<=previous.optLong("frameAt"))return CruiseFusionScroll.Step(null)
            val moved=abs(previous.optDouble("position")-pos)>.002||owned&&abs(previous.optDouble("y")-y)>2
            if(!moved&&CruiseWaitClock.elapsed(s,previous.optLong("at"),now)<1400)
                return CruiseFusionScroll.Step(null)
            if(!moved&&previous.optInt("stalled")>=2)return skip()
            s.remove("planNavigation")
        }
        val edge=height*.06
        val direction=when {
            !owned -> if(pos<.985)1 else 0
            y<top+edge&&pos<.995 -> 1
            y>bottom-edge&&pos>.005 -> -1
            else -> 0
        }
        if(direction==0) {
            p.remove("skillScroll")
            return if(target==null||owned&&(y<=top||y>=bottom))skip() else null
        }
        if(count>=9)return skip()
        val travel=if(direction>0)bottom-view.y-edge else view.y-top-edge
        val distance=minOf(travel,height*.34,if(owned)abs(y-(top+bottom)/2) else height)
        if(distance<4)return skip()
        val action=CruisePlanRunner.send(s,f,view,if(owned)"定位技能替换" else "返回商店顶部",now,"plan_scroll_shop")
            ?.copy(dragY=direction*distance/f.height)
        if(action!=null) {
            val stalled=if(previous==null||abs(previous.optDouble("position")-pos)>.002||owned&&abs(previous.optDouble("y")-y)>2)0 else previous.optInt("stalled")+1
            p.put("skillScroll",JSONObject().put("entry",entry).put("position",pos).put("attempts",count+1)
                .put("y",if(owned)y else 0.0).put("at",now).put("frameAt",f.elapsed).put("stalled",stalled))
        }
        return CruiseFusionScroll.Step(action)
    }

    fun reveal(s:JSONObject,f:CruiseFrame,p:JSONObject,shop:JSONObject,item:JSONObject,now:Long,upgrade:Boolean=false,sale:Boolean=false):CruiseFusionScroll.Step? {
        if(!sale&&!shop.optBoolean(if(upgrade)"upgradeViewportRequired" else "productViewportRequired"))return null // Older recorded frame format.
        val left=shop.optDouble("scrollLeft");val right=shop.optDouble("scrollRight")
        val top=shop.optDouble("scrollTop");val bottom=shop.optDouble("scrollBottom")
        val x=item.optDouble("centerX");val y=item.optDouble("centerY");val pos=shop.optDouble("scrollPosition")
        val view=CruisePlanRunner.button(f,shop,"scroll")
        val role=if(sale)"shop_sell_scroll" else if(upgrade)"shop_upgrade_scroll" else "shop_scroll"
        val label=if(sale)"定位待出售饰品" else if(upgrade)"查看指定强化饰品" else "查看目标商品"
        if(listOf(left,right,top,bottom,x,y,pos).any{!it.isFinite()}||left<0||right>f.width||top<0||bottom>f.height||
            right-left<20||bottom-top<20||x !in left..right||view?.role!=role||
            view.x !in left..right||view.y !in top..bottom)
            return CruiseFusionScroll.Step(CruisePlanRunner.waitOrPause(s,now,"等待商品列表布局"))
        val margin=(bottom-top)*.08
        if(y in top+margin..bottom-margin || sale && y>top && y<bottom &&
            (pos>=.995&&y<top+margin || pos<=.005&&y>bottom-margin)) {p.remove("productScroll");return null}
        val id=item.optInt(if(sale)"gift" else "instance");val previous=p.optJSONObject("productScroll")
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
