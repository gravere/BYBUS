package com.example.limbuszhcn.automation

import org.json.JSONObject

/** The first-floor bonus and later lockers share a panel. Never modify the
 * paid observation, the starting category or an already selected gift. */
internal object PossibilityGifts {
    const val PANEL="MainUI.SelectEgoGiftPanel"
    const val ITEM="MainUI.SelectEgoGiftScrollViewItem"
    const val CLOSED="firstFloorGiftsClosed"

    fun active(s:JSONObject,f:CruiseFrame,strategy:MirrorStrategy):Boolean {
        if(strategy.possibilityGifts.isEmpty() || 109 !in strategy.startBuffs ||
            strategy.manualStartBuffs || s.optBoolean(CLOSED))return false
        val saves=CruisePlanRunner.data(f,"Dungeon.Mirror.MirrorDungeonUIManager")+
            CruisePlanRunner.data(f,"Cruise.MirrorSave")
        if(saves.any{it.optInt("floor",0)>0 || it.optInt("clearedFloor",-1)>=0 ||
                it.optBoolean("cleared") || it.optBoolean("ended")})return false
        if(saves.any{it.optInt("floor",-1)==0})return true
        if(s.optInt("mirrorFloor",-1)>0 || s.optBoolean("mirrorProgressStale"))return false
        return s.optInt("mirrorFloor",-1)==0 ||
            s.optJSONObject("startBuffConfirm")?.let{it.optInt("pid")==f.pid && it.optString("phase")=="sent"}==true ||
            s.optJSONObject("startBuffObservation")?.let{it.optInt("pid")==f.pid && it.optString("decision")=="exactSelection"}==true
    }

    fun next(s:JSONObject,f:CruiseFrame,panel:JSONObject,strategy:MirrorStrategy,now:Long):CruiseBattle.Action? {
        CruiseMirrorScenes.startingGiftKeywordClose(f)?.let {
            return CruisePlanRunner.send(s,f,it,"关闭饰品关键词说明",now,"plan_notice")
        }
        val maximum=panel.optInt("maximum",-1)
        val count=panel.optInt("selectedCount",-1)
        val items=CruisePlanRunner.data(f,ITEM)
        if(f.raw.optBoolean("truncated")||maximum !in 1..12||count !in 0..maximum||
            items.size !in maximum..64||items.any{it.optInt("gift")<=0||it.opt("selected") !is Boolean}||
            items.count{it.getBoolean("selected")}!=count)
            return CruisePlanRunner.waitOrPause(s,now,"核对随机饰品和可选数量")
        if(count==maximum) {
            val confirm=CruisePlanRunner.button(f,panel,"confirm")
                ?:return CruisePlanRunner.waitOrPause(s,now,"等待确认饰品")
            return CruisePlanRunner.send(s,f,confirm,"确认饰品",now)
        }
        val ranks=strategy.possibilityGifts.withIndex().associate{it.value to it.index}
        val choices=items.filterNot{it.getBoolean("selected")}
            .sortedWith(compareBy<JSONObject>{ranks[it.getInt("gift")]?:Int.MAX_VALUE}
                .then(CruiseEnemyBuffRisk.giftOrder(strategy)))
        val first=choices.first()
        val rank=ranks[first.getInt("gift")]
        // A top choice can bind one frame before its button is ready. Don't
        // throw it away in favour of an unrelated item during that frame.
        val control=if(rank!=null)CruisePlanRunner.button(f,first,"select")
            else choices.firstNotNullOfOrNull{CruisePlanRunner.button(f,it,"select")}
        if(control==null)return CruisePlanRunner.waitOrPause(s,now,"等待随机饰品就绪")
        val label=if(rank==null)"全面的可能性 · 按本轮规则选取" else "全面的可能性 · 第 ${rank+1} 优先"
        return CruisePlanRunner.send(s,f,control,label,now)
    }
}
