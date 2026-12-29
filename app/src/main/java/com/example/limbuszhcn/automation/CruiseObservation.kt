package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/** Choice and quote are read back. A submitted payment is never replayed. */
internal object CruiseObservation {
    const val PANEL="MainUI.ObservationEgoGiftUI"
    fun present(s:JSONObject,f:CruiseFrame)=s.has("observationTx")||CruisePlanRunner.data(f,PANEL).isNotEmpty()
    private fun rows(o:JSONObject,key:String)=o.optJSONArray(key)?.let{a->
        if(a.length()>2000)null else (0 until a.length()).mapNotNull(a::optJSONObject)}
    private fun ids(o:JSONObject,key:String)=rows(o,key)?.map{it.optInt("gift")}
        ?.takeIf{it.all{n->n>0}&&it.size==it.distinct().size}?.toSet()
    // Some game layouts embed the currency sprite in the owned-label. The quote's
    // numeric cost + remaining is independently checked against the live dungeon ledger.
    private fun quotedBalance(p:JSONObject):Int? {
        if(p.has("starlight"))return p.optInt("starlight",-1).takeIf{it>=0}
        if(!p.has("cost")||!p.has("remaining"))return null
        val cost=p.optLong("cost",-1);val remaining=p.optLong("remaining",-1)
        return if(cost>=0&&remaining>=0&&cost+remaining<=Int.MAX_VALUE)(cost+remaining).toInt() else null
    }
    private fun available(f:CruiseFrame):Int? {
        val ledger=CruisePlanRunner.data(f,"Cruise.MirrorSave").singleOrNull()
        // The dungeon includes provisional gains/debits that are settled to the
        // account only after exploration. Never invent a fixed offset from inventory.
        if(ledger?.optBoolean("running")==true&&ledger.has("totalStarlight"))
            return ledger.optInt("totalStarlight",-1).takeIf{it>=0}
        return CruiseStarlight.balance(f.raw.optJSONObject("inventory"))
    }
    private fun ledgerReceipt(f:CruiseFrame,tx:JSONObject):Boolean {
        val m=CruisePlanRunner.data(f,"Cruise.MirrorSave").singleOrNull()?:return false
        if(!m.optBoolean("running")||!m.has("observationConsumed"))return false
        val before=tx.optInt("ledgerBefore",0)
        if(before<0||m.optInt("observationConsumed",-1)-before!=tx.optInt("cost",-1))return false
        val owned=ids(m,"inventory")?:return false
        val wanted=tx.optJSONArray("ids")?:return false
        return wanted.length() in 1..16&&(0 until wanted.length()).all{wanted.optInt(it,-1) in owned}
    }
    private fun agrees(f:CruiseFrame,p:JSONObject,tx:JSONObject):Boolean {
        val wanted=tx.getJSONArray("ids")
        return ids(p,"selected")== (0 until wanted.length()).map{wanted.getInt(it)}.toSet() &&
            quotedBalance(p)==tx.getInt("before") && available(f)==tx.getInt("before") &&
            CruiseStarlight.fresh(f) && p.optInt("cost",-1)==tx.getInt("cost") &&
            p.optInt("remaining",-1)==tx.getInt("before")-tx.getInt("cost") && p.optBoolean("canObserve")
    }

    // Only the initial, non-paying review button can be retried. A delivered
    // tap can be swallowed by the last frame of the selection animation.
    private fun reopen(s:JSONObject,f:CruiseFrame,p:JSONObject,tx:JSONObject,now:Long):CruiseBattle.Action? {
        val last=s.optJSONObject("lastInput")?:return null
        val ledger=f.models("Cruise.MirrorSave").singleOrNull()
        val button=CruisePlanRunner.button(f,p,"confirm")
        val stamp=last.optLong("at")
        if(button==null || tx.optBoolean("acquired") || tx.optBoolean("retried") || s.has("pending") ||
            tx.optInt("panel")==0 || tx.optInt("panel")!=p.optInt("instance") || button.id!=tx.optInt("button") ||
            last.optString("purpose")!="plan_observation_review" || last.optInt("pid")!=f.pid ||
            last.opt("delivered")!=true || stamp<tx.optLong("at") || f.elapsed-stamp !in 1800L..12_000L ||
            (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0)>tx.optLong("at") ||
            f.raw.optBoolean("touchActive") || f.raw.optBoolean("displayTransition") || f.raw.optBoolean("truncated") ||
            p.opt("reviewReachable")!=true || p.has("purchaseConfirm") || p.has("cancelConfirm") ||
            ledger?.opt("running")!=true || !ledger.has("observationConsumed") || !tx.has("ledgerBefore") ||
            ledger.optInt("observationConsumed",-1)!=tx.optInt("ledgerBefore") || !agrees(f,p,tx)) {
            tx.remove("stillAt")
            return null
        }
        val since=tx.optLong("stillAt")
        if(since==0L || f.elapsed-since>2500) {tx.put("stillAt",f.elapsed);return null}
        if(f.elapsed-since<240)return null
        tx.put("retried",true)
        s.remove("planNavigation")
        return CruisePlanRunner.send(s,f,button,"重新打开观测费用核对",now,"plan_observation_review")
    }

    fun next(s:JSONObject,f:CruiseFrame,strategy:MirrorStrategy,now:Long):CruiseBattle.Action? {
        val p=CruisePlanRunner.data(f,PANEL).singleOrNull()
        val tx=s.optJSONObject("observationTx")
        if(tx!=null) {
            if(tx.optInt("pid")!=f.pid)return CruisePlanRunner.stop(s,"游戏已重启，请核对饰品观测结果；不会重复扣费")
            val inventory=f.raw.optJSONObject("inventory")
            val after=CruiseStarlight.balance(inventory)
            if(p==null&&CruiseStarlight.fresh(f)&&
                (ledgerReceipt(f,tx)||after!=null&&tx.getInt("before")-after==tx.getInt("cost"))&&
                (tx.optBoolean("acquired")||CruisePlanRunner.data(f,"MirrorDungeonSelectThemeUIPanel").isNotEmpty())) {
                s.put("observationSpent",s.optLong("observationSpent")+tx.getInt("cost"));s.remove("observationTx")
                s.remove("observationSelection");s.remove("planNavigation");s.put("label","饰品观测完成");return null
            }
            if(CruiseWaitClock.expired(s,tx.optLong("at"),now))return CruisePlanRunner.stop(s,"观测结果尚未确认，未重复消费星芒")
            if(tx.optString("phase")=="review"&&p!=null) {
                val confirm=CruisePlanRunner.button(f,p,"purchaseConfirm")
                if(confirm!=null) {
                    if(!agrees(f,p,tx))
                        return CruisePlanRunner.stop(s,"观测报价或选择发生变化，未确认扣费")
                    return CruisePlanRunner.send(s,f,confirm,"确认饰品观测",now,"plan_observation_confirm")?.also{tx.put("phase","sent")}
                }
                reopen(s,f,p,tx,now)?.let{return it}
            }
            s.put("label",if(tx.optString("phase")=="review")"等待观测费用确认窗口" else "等待饰品到账");return null
        }
        if(p==null)return CruisePlanRunner.waitOrPause(s,now,"等待饰品观测页面")
        val inv=f.raw.optJSONObject("inventory")
        s.put("observationCheck",JSONObject().put("selectedCount",p.optJSONArray("selected")?.length()?:-1)
            .put("wantedCount",strategy.observedGifts.size).put("maximum",p.optInt("maximum",-1))
            .put("cost",p.optInt("cost",-1)).put("remaining",p.optInt("remaining",Int.MIN_VALUE))
            .put("quotedBalance",quotedBalance(p)?:-1).put("inventoryBalance",CruiseStarlight.balance(inv)?:-1)
            .put("availableBalance",available(f)?:-1)
            .put("tableCost",CruiseStarlight.cost(inv,strategy.observedGifts.size)?:-1)
            .put("fresh",CruiseStarlight.fresh(f)).put("canObserve",p.optBoolean("canObserve"))
            .put("starlightReadable",p.has("starlight")).put("costReadable",p.has("cost"))
            .put("remainingReadable",p.has("remaining")))
        if(strategy.skipGiftObservation)return CruisePlanRunner.send(s,f,
            CruisePlanRunner.button(f,p,"cancelConfirm")?:CruisePlanRunner.button(f,p,"cancel"),"跳过饰品观测",now)
        if(strategy.observedGifts.isEmpty())return CruisePlanRunner.stop(s,"请配置饰品观测")
        val maximum=p.optInt("maximum",-1)
        if(maximum !in 1..16)return CruisePlanRunner.waitOrPause(s,now,"读取观测数量上限")
        if(strategy.observedGifts.size>maximum)return CruisePlanRunner.stop(s,"观测最多 $maximum 件，请重新配置任务")
        if(!CruiseStarlight.fresh(f))return CruisePlanRunner.waitOrPause(s,now,"刷新星芒余额")
        CruiseStarlight.issue(inv,strategy,maximum,available=available(f))?.let { error ->
            return if(error.startsWith("等待"))CruisePlanRunner.waitOrPause(s,now,error)else CruisePlanRunner.stop(s,error)
        }
        val selected=ids(p,"selected")?:return CruisePlanRunner.waitOrPause(s,now,"核对已选观测饰品")
        val wanted=strategy.observedGifts.toSet()
        val signature=selected.sorted().joinToString(",")
        if(s.optString("observationSelection","?")!=signature){s.put("observationSelection",signature);s.remove("planNavigation")}
        val slots=rows(p,"slots")?:return CruisePlanRunner.waitOrPause(s,now,"等待观测饰品列表")
        val catalog=rows(p,"catalog")?:return CruisePlanRunner.waitOrPause(s,now,"等待观测目录")
        if(!p.optBoolean("catalogComplete"))return CruisePlanRunner.waitOrPause(s,now,"等待观测目录")
        val target=(selected-wanted).firstOrNull()?:(wanted-selected).firstOrNull()
        if(target!=null) {
            val entry=catalog.singleOrNull{it.optInt("gift")==target}
            val slot=slots.singleOrNull{it.optInt("gift")==target}
            if(entry==null||slot==null) {
                // The current game's category buttons are not toggle-to-clear.
                // Resolve membership from its observation table, never button order
                // or translated labels, so imported cross-category plans work too.
                val filters=rows(p,"filters")
                val matching=filters?.filter {filter->
                    val gifts=filter.optJSONArray("gifts")
                    gifts!=null&&gifts.length()<=2000&&(0 until gifts.length()).any{gifts.optInt(it)==target}
                }.orEmpty()
                if(matching.any{it.optBoolean("selected")})
                    return CruisePlanRunner.waitOrPause(s,now,"等待指定观测饰品显示")
                matching.firstOrNull()?.let {filter->
                    return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,filter,"select"),"切换观测饰品分类",now)
                }
                if(filters?.any{!it.has("gifts")}==true)
                    return CruisePlanRunner.waitOrPause(s,now,"读取观测饰品分类")
                return CruisePlanRunner.stop(s,"当前观测目录没有饰品 #$target，请重新配置任务")
            }
            if(target !in selected&&entry.optBoolean("unobservable"))return CruisePlanRunner.stop(s,"饰品 #$target 当前不可观测，请重新配置任务")
            if(target !in selected&&entry.optBoolean("owned"))return CruisePlanRunner.stop(s,"已拥有饰品 #$target，请重新配置观测")
            val scrolling=scroll(s,f,p,slot,now)
            if(scrolling!=null)return scrolling.action
            return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,slot,"select"),"选择指定观测饰品",now)
        }
        if(listOf("remaining","cost","canObserve").any{!p.has(it)})
            return CruisePlanRunner.waitOrPause(s,now,"读取观测星芒报价")
        val balance=quotedBalance(p)?:return CruisePlanRunner.waitOrPause(s,now,"读取观测星芒报价")
        val cost=p.getInt("cost")
        if(cost<0||cost!=CruiseStarlight.cost(f.raw.optJSONObject("inventory"),wanted.size)||
            balance!=available(f))
            return CruisePlanRunner.waitOrPause(s,now,"核对观测星芒报价")
        if(cost>balance||p.getInt("remaining")<0)return CruisePlanRunner.stop(s,"星芒不足，请重新配置任务")
        if(cost>strategy.observationBudget)return CruisePlanRunner.stop(s,"观测超出星芒预算，请重新配置任务")
        if(p.getInt("remaining")!=balance-cost||!p.getBoolean("canObserve"))
            return CruisePlanRunner.waitOrPause(s,now,"等待观测选择生效")
        return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,p,"confirm"),"核对饰品观测费用",now,"plan_observation_review")?.also {
            s.put("observationTx",JSONObject().put("phase","review").put("pid",f.pid).put("at",now)
                .put("before",balance).put("cost",cost).put("ids",JSONArray(wanted.toList()))
                .put("panel",p.optInt("instance")).put("button",p.optInt("confirm"))
                .put("ledgerBefore",CruisePlanRunner.data(f,"Cruise.MirrorSave").singleOrNull()?.opt("observationConsumed")))
        }
    }
    private fun scroll(s:JSONObject,f:CruiseFrame,p:JSONObject,gift:JSONObject,now:Long):CruiseFusionScroll.Step? {
        val left=p.optDouble("scrollLeft");val right=p.optDouble("scrollRight")
        val top=p.optDouble("scrollTop");val bottom=p.optDouble("scrollBottom")
        val x=gift.optDouble("centerX");val y=gift.optDouble("centerY");val pos=p.optDouble("scrollPosition")
        val view=CruisePlanRunner.button(f,p,"scroll");val margin=(bottom-top)*.07
        if(listOf(left,right,top,bottom,x,y,pos).any{!it.isFinite()}||left<0||right>f.width||top<0||bottom>f.height||
            right-left<20||bottom-top<20||x !in left..right||view?.role!="observation_scroll")
            return CruiseFusionScroll.Step(CruisePlanRunner.waitOrPause(s,now,"等待观测列表布局"))
        if(y in top+margin..bottom-margin){s.remove("observationScroll");return null}
        val previous=s.optJSONObject("observationScroll");val id=gift.getInt("gift")
        val attempts=if(previous?.optInt("gift")==id)previous.optInt("attempts") else 0
        if(attempts>=30)return CruiseFusionScroll.Step(CruisePlanRunner.stop(s,"尚未滚动到指定饰品，选择已保留"))
        val moved=previous?.optInt("gift")!=id||abs(previous.optDouble("position",-2.0)-pos)>.002||
            abs(previous.optDouble("targetY",y)-y)>2
        var stalled=0
        if(moved)s.remove("planNavigation") else {
            // A dispatched swipe is not evidence of scroll movement. After fresh
            // geometry and its receipt, retry this reversible gesture at most twice.
            val sent=s.optJSONObject("lastInput")
            if(sent?.optString("purpose")!="plan_scroll_observation"||!sent.optBoolean("delivered")||
                sent.optLong("at")<previous!!.optLong("at")||f.generation<=previous.optLong("generation")||
                now-sent.optLong("at")<1800)return CruiseFusionScroll.Step(null)
            stalled=previous.optInt("stalled")+1
            if(stalled>2)return CruiseFusionScroll.Step(CruisePlanRunner.stop(s,"观测列表未响应滑动，选择已保留"))
            s.remove("planNavigation")
        }
        val direction=if(y>bottom-margin)-1 else 1
        val distance=minOf((bottom-top)*.35,if(direction<0)view.y-top-margin else bottom-margin-view.y)
        if(distance<4)return CruiseFusionScroll.Step(CruisePlanRunner.waitOrPause(s,now,"等待观测列表布局"))
        val action=CruisePlanRunner.send(s,f,view,"查看指定观测饰品",now,"plan_scroll_observation")
            ?.copy(dragY=(direction*distance/f.height).coerceIn(-.35,.35))
        if(action!=null)s.put("observationScroll",JSONObject().put("gift",id).put("position",pos).put("targetY",y)
            .put("attempts",attempts+1).put("stalled",stalled).put("at",now).put("generation",f.generation))
        return CruiseFusionScroll.Step(action)
    }
}
