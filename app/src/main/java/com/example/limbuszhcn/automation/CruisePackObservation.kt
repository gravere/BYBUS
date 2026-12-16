package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** A paid redraw has its own receipt. Never infer a price from a previous floor. */
internal object CruisePackObservation {
    const val KEY="packObservationTx"
    const val LIST="MainUI.MirrorDungeonThemeListUIPopup"
    const val REVIEW="MirrorDungeonSelectThemeTextOkUIPopup"
    private val amount=Regex("(?:[0-9]{1,7}|[0-9]{1,3}(?:,[0-9]{3}){1,2})")
    private fun number(s:String)=s.replace(Regex("<[^>]+>"),"").trim()
        .takeIf(amount::matches)?.replace(",","")?.toIntOrNull()
    internal fun quote(row:JSONObject,balance:Int,budget:Int):Int? {
        val before=number(row.optString("before"))?:return null
        val after=number(row.optString("after"))?:return null
        return (before-after).takeIf{before==balance&&it in 1..budget&&after>=0}
    }
    private fun balance(f:CruiseFrame)=CruisePlanRunner.data(f,"Cruise.MirrorSave").singleOrNull()
        ?.takeIf{it.optBoolean("running")}?.optInt("totalStarlight",-1)?:-1

    fun begin(s:JSONObject,f:CruiseFrame,visit:String,panel:JSONObject,ids:List<Int>,limit:Int,now:Long):CruiseBattle.Action? {
        val button=CruisePlanRunner.button(f,panel,"detect")
        if(button==null||panel.opt("detecting")!=false||balance(f)<=0||limit<=s.optInt("packSpent")||ids.isEmpty()){
            s.put("packFallback",visit)
            return null
        }
        return CruisePlanRunner.send(s,f,button,"开启主题观测",now)?.also {
            s.put(KEY,JSONObject().put("pid",f.pid).put("visit",visit).put("panel",panel.optInt("instance"))
                .put("at",now).put("generation",f.generation).put("order",JSONArray(ids)).put("phase","opening"))
            MirrorDispatch.mark(s.getJSONObject(KEY),f,it,"begin")
        }
    }
    fun next(s:JSONObject,f:CruiseFrame,panel:JSONObject?,cards:List<JSONObject>,visit:String?,limit:Int,now:Long):CruiseBattle.Action? {
        val tx=s.getJSONObject(KEY)
        val id=tx.getString("visit")
        val phase=tx.getString("phase")
        if(f.pid!=tx.optInt("pid")||visit!=null&&id!=visit)
            return CruisePlanRunner.stop(s,"主题观测现场已变化，未重复扣费")
        if(f.generation<=tx.optLong("generation")||f.raw.optBoolean("truncated"))
            return CruisePlanRunner.waitOrPause(s,now,"等待主题观测刷新")
        val list=CruisePlanRunner.data(f,LIST).singleOrNull{it.optBoolean("change")}
        val review=CruisePlanRunner.data(f,REVIEW).singleOrNull()
        fun wait():CruiseBattle.Action?=CruisePlanRunner.waitOrPause(s,now,"等待主题观测结果")
        fun send(owner:JSONObject?,key:String,label:String,next:String):CruiseBattle.Action? {
            val button=CruisePlanRunner.button(f,owner,key)?:return wait()
            return CruisePlanRunner.send(s,f,button,label,now)?.also{
                MirrorDispatch.mark(tx,f,it,phase)
                tx.put("phase",next).put("generation",f.generation).put("at",now)
            }
        }
        fun cancel():CruiseBattle.Action? {
            s.put("packFallback",id)
            return when {
                review!=null->send(review,"cancel","取消主题观测报价","closing")
                list!=null->send(list,"cancel","返回本层备选卡包","closing")
                else->{tx.put("phase","closing");null}
            }
        }
        val target=tx.optInt("target")
        val balance=balance(f)
        val budget=limit-s.optInt("packSpent")
        if(phase=="sent"||phase=="review") {
            val cost=tx.optInt("cost")
            if(review!=null) {
                if(phase=="sent")return wait()
                if(balance!=tx.optInt("before")||quote(review,balance,budget)!=cost||cost<=0||
                    list!=null&&list.optInt("selected")!=target)return cancel()
                return send(review,"confirm","确认主题观测 · $cost 星芒","sent")
            }
            if(list!=null||cards.none{it.optInt("theme")==target}||balance<0)return wait()
            if(balance!=tx.optInt("before")-cost)return wait()
            s.put("packSpent",s.optInt("packSpent")+cost)
            tx.put("phase","closing")
            return null
        }
        if(phase=="closing"||phase=="closed") {
            if(review!=null)return wait()
            if(list!=null)return send(list,"cancel","关闭观测列表","closing")
            if(panel==null||cards.isEmpty())return wait()
            if(panel.optBoolean("detecting"))return if(phase=="closed")wait() else
                send(panel,"detect","退出主题观测","closed")
            if(!panel.has("detecting"))return wait()
            s.remove(KEY);s.remove("planNavigation")
            return null
        }
        if(review!=null)return CruisePlanRunner.stop(s,"出现未申请的观测报价，未确认")
        if(list==null) {
            if(phase!="opening"||panel==null||!panel.optBoolean("detecting")||
                panel.optInt("instance")!=tx.optInt("panel"))return wait()
            val card=cards.firstOrNull{CruisePlanRunner.button(f,it,"changePack")!=null}?:return wait()
            return send(card,"changePack","查看本层可观测卡包","listing")
        }
        val rows=list.optJSONArray("offers")?:return wait()
        if(rows.length() !in 1..240)return wait()
        val offers=(0 until rows.length()).mapNotNull(rows::optJSONObject)
        val order=tx.getJSONArray("order")
        val pick=(0 until order.length()).firstNotNullOfOrNull {i->
            offers.singleOrNull{it.optInt("theme")==order.getInt(i)&&it.optBoolean("available")}
        }?:return cancel()
        val chosen=pick.optInt("theme")
        if(target>0&&target!=chosen)return cancel()
        tx.put("target",chosen)
        if(!pick.optBoolean("chosen")||list.optInt("selected")!=chosen) {
            if(phase=="selecting")return wait()
            val button=CruisePlanRunner.button(f,pick,"choose")
            val top=list.optDouble("scrollTop");val bottom=list.optDouble("scrollBottom")
            if(button!=null&&top.isFinite()&&bottom.isFinite()&&button.y>top+4&&button.y<bottom-4)
                return send(pick,"choose","选择优先主题","selecting")
            val scroll=CruisePlanRunner.button(f,list,"scroll")?:return cancel()
            val y=f.height-pick.optDouble("centerY")
            if(scroll.role!="theme_observe_scroll"||!y.isFinite()||!top.isFinite()||!bottom.isFinite()||
                bottom-top<40||tx.optInt("scrolls")>=14||f.height<=0)return cancel()
            val direction=if(y<=top+4)1 else if(y>=bottom-4)-1 else return cancel()
            val amount=minOf((bottom-top)*.34,f.height*.32)
            s.remove("planNavigation")
            return CruisePlanRunner.send(s,f,scroll,"查找可观测卡包",now,"plan_scroll_theme")
                ?.copy(dragY=direction*amount/f.height)?.also{
                    tx.put("scrolls",tx.optInt("scrolls")+1).put("generation",f.generation)
                }
        }
        val cost=quote(list,balance,budget)?:return cancel()
        // Require two observations of the same target and live quote before opening review.
        if(tx.optInt("cost")!=cost||tx.optInt("before")!=balance) {
            tx.put("cost",cost).put("before",balance).put("generation",f.generation)
            return null
        }
        return send(list,"review","核对主题观测 · $cost 星芒","review")
    }
}
