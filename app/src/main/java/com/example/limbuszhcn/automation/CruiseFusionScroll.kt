package com.example.limbuszhcn.automation

import org.json.JSONObject
import kotlin.math.abs

internal object CruiseFusionScroll {
    data class Step(val action:CruiseBattle.Action?)
    fun reveal(s:JSONObject,f:CruiseFrame,tx:JSONObject,panel:JSONObject,material:JSONObject,now:Long):Step? {
        val left=panel.optDouble("scrollLeft");val right=panel.optDouble("scrollRight")
        val top=panel.optDouble("scrollTop");val bottom=panel.optDouble("scrollBottom")
        val x=material.optDouble("centerX");val y=material.optDouble("centerY")
        val position=panel.optDouble("scrollPosition")
        val view=CruisePlanRunner.button(f,panel,"scroll")
        if(view?.role!="fusion_scroll"||listOf(left,right,top,bottom,x,y,position).any{!it.isFinite()}||
            left<0||right>f.width||top<0||bottom>f.height||right-left<20||bottom-top<20||
            x !in left..right||view.x !in left..right||view.y !in top..bottom)
            return Step(CruisePlanRunner.waitOrPause(s,now,"等待合成列表就绪"))
        val margin=(bottom-top)*.08
        if(y in top+margin..bottom-margin) {tx.remove("materialScroll");return null}
        val direction=if(y>bottom-margin)-1 else 1
        if(direction<0&&position<=.001||direction>0&&position>=.999)
            return Step(CruisePlanRunner.stop(s,"材料尚未显示在列表内，未继续合成"))
        val previous=tx.optJSONObject("materialScroll")
        val target=material.optInt("gift")
        val moved=previous?.optInt("gift")!=target||abs(previous.optDouble("position",-2.0)-position)>.002
        val attempts=if(previous?.optInt("gift")==target)previous.optInt("attempts") else 0
        if(attempts>=12)return Step(CruisePlanRunner.stop(s,"未能滚动到合成材料，进度已保留"))
        if(moved)s.remove("planNavigation")
        val distance=minOf((bottom-top)*.35,if(direction<0)view.y-top-margin else bottom-margin-view.y)
        if(distance<4)return Step(CruisePlanRunner.waitOrPause(s,now,"等待合成列表布局"))
        val action=CruisePlanRunner.send(s,f,view,"查看合成材料",now,"plan_scroll_fusion")
            ?.copy(dragY=(direction*distance/f.height).coerceIn(-.35,.35))
        if(action!=null)tx.put("materialScroll",JSONObject().put("gift",target).put("position",position).put("attempts",attempts+1)).put("at",now)
        return Step(action)
    }
}
