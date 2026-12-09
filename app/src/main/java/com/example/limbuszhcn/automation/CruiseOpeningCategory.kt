package com.example.limbuszhcn.automation

import org.json.JSONObject
import kotlin.math.abs

/** Never select a category through a clipped row or try a different category. */
internal object CruiseOpeningCategory {
    private const val STATE = "openingCategoryScroll"
    private const val PURPOSE = "plan_scroll_opening_category"
    private const val ROLE = "opening_category_scroll"

    fun select(s:JSONObject,f:CruiseFrame,panel:JSONObject,keyword:String,label:String,now:Long):CruiseBattle.Action? {
        val wait = { CruisePlanRunner.waitOrPause(s,now,"等待开局饰品体系列表就绪") }
        val panelId=panel.optInt("instance")
        val list=panel.optJSONArray("categories")?:return wait()
        val rows=(0 until list.length()).mapNotNull(list::optJSONObject)
        val matches=rows.filter{it.optString("keyword")==keyword}
        if(panelId==0||matches.size>1)return wait()
        val row=matches.singleOrNull()
        val scroll=CruisePlanRunner.button(f,panel,"scroll")
        val left=panel.optDouble("scrollLeft");val right=panel.optDouble("scrollRight")
        val top=panel.optDouble("scrollTop");val bottom=panel.optDouble("scrollBottom")
        val position=panel.optDouble("scrollPosition")
        val control=CruisePlanRunner.button(f,row,"select")
        // Without a proved viewport we still allow the exact owned, currently
        // located row to enter the guest's fresh raycast. No guessing or scrolling.
        if(scroll==null || scroll.role!=ROLE ||
            listOf(left,right,top,bottom,position).any{!it.isFinite()} ||
            left<0||right>f.width||top<0||bottom>f.height||right-left<20||bottom-top<20||
            scroll.x !in left..right||scroll.y !in top..bottom) {
            if(s.has(STATE)||panel.optInt("scroll")!=0||control==null)return wait()
            return CruisePlanRunner.send(s,f,control,"选择"+label+"开局饰品",now)
        }
        val previous=s.optJSONObject(STATE)?.takeIf{it.optInt("pid")==f.pid&&it.optInt("panel")==panelId&&
            it.optString("keyword")==keyword&&it.optInt("scroll")==scroll.id}
        if(previous==null)s.remove(STATE)
        val sent=s.optJSONObject("lastInput")
        if(previous!=null&&(f.generation<=previous.optLong("generation") || f.elapsed<=previous.optLong("frameAt")||
            sent?.optString("purpose")!=PURPOSE||!sent.optBoolean("delivered")||sent.optInt("pid")!=f.pid||
            sent.optLong("generation")!=previous.optLong("generation")||sent.optLong("at")<previous.optLong("sentAt")))
            return CruisePlanRunner.waitOrPause(s,now,"等待开局饰品列表滚动确认")

        val margin=((bottom-top)*.04).coerceIn(3.0,14.0)
        val y=row?.optDouble("centerY")?:Double.NaN
        val centerX=row?.optDouble("centerX")?:Double.NaN
        if(centerX in left..right && y in top+margin..bottom-margin && control!=null &&
            control.x in left..right && control.y in top+margin..bottom-margin) {
            s.remove(STATE)
            return CruisePlanRunner.send(s,f,control,"选择"+label+"开局饰品",now)
        }

        // When a recycled list does not expose the target yet, search the lower
        // side first and then the upper side from the bottom, at most one sweep.
        val attempts=previous?.optInt("attempts")?:0
        if(attempts>=20)return CruisePlanRunner.stop(s,"未能定位"+label+"开局饰品，未改选其他体系")
        val moved=previous==null||abs(previous.optDouble("position",position)-position)>.002||
            (y.isFinite()&&abs(previous.optDouble("targetY",y)-y)>2)
        var stalled=0
        if(!moved) {
            if(now-sent!!.optLong("at")<1800)return CruisePlanRunner.waitOrPause(s,now,"等待开局饰品列表移动")
            stalled=previous!!.optInt("stalled")+1
            if(stalled>2)return CruisePlanRunner.stop(s,"开局饰品列表未响应滑动，未改选其他体系")
        }
        val atBottom=position<=.002
        val atTop=position>=.998
        val upward=(previous?.optBoolean("searchUp")==true)||atBottom
        val direction=when {
            y.isFinite()&&y>bottom-margin -> -1
            y.isFinite()&&y<top+margin -> 1
            row==null -> if(upward) 1 else -1
            else -> return wait()
        }
        if((direction<0&&atBottom)||(direction>0&&atTop))
            return CruisePlanRunner.stop(s,"列表已到边界，未找到可点击的"+label+"开局饰品")
        val distance=minOf((bottom-top)*.38,if(direction<0)scroll.y-top-margin else bottom-margin-scroll.y,
            f.height*.35)
        if(distance<4)return wait()
        s.remove("planNavigation")
        val action=CruisePlanRunner.send(s,f,scroll,"滚动查找"+label+"开局饰品",now,PURPOSE)
            ?.copy(dragY=direction*distance/f.height)
        if(action!=null)s.put(STATE,JSONObject().put("pid",f.pid).put("panel",panelId)
            .put("keyword",keyword).put("scroll",scroll.id).put("position",position).put("attempts",attempts+1)
            .put("searchUp",upward).put("stalled",stalled).put("sentAt",now).put("frameAt",f.elapsed)
            .put("generation",f.generation).apply{if(y.isFinite())put("targetY",y)})
        return action
    }
}
