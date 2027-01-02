package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** A paid redraw has its own receipt. Never infer a price from a previous floor. */
internal object CruisePackObservation {
    const val KEY="packObservationTx"
    const val LIST="MainUI.MirrorDungeonThemeListUIPopup"
    const val REVIEW="MirrorDungeonSelectThemeTextOkUIPopup"
    private const val AMOUNT="(?:[0-9]{1,7}|[0-9]{1,3}(?:,[0-9]{3}){1,2})"
    private val amount=Regex(AMOUNT)
    private val left=Regex("""($AMOUNT)(?:\s*[-−－]\s*($AMOUNT))?""")
    private val markup=Regex("<[^>]+>")
    private fun displayed(row:JSONObject,key:String)=row.optString(key).replace(markup,"")
        .replace('\u00a0',' ').replace('\u202f',' ').trim()
    private fun number(s:String)=s.replace(",","").toIntOrNull()
    private data class Price(val initial:Int?,val debit:Int?,val remaining:Int?) {
        val cost:Int? get()=if(initial!=null&&remaining!=null)initial-remaining else null
        fun status(balance:Int,budget:Int):String=when {
            budget<=0->"no_budget"
            balance<0||initial==null||remaining==null||initial==remaining->"pending"
            initial!=balance->"balance_changed"
            initial<remaining->"invalid_balance"
            debit!=null&&debit!=cost->"debit_mismatch"
            initial-remaining>budget->"over_budget"
            else->"ok"
        }
    }
    // Both the list and the final dialog may render "3,187<color=...>-20</color>" in one TMP label.
    // Never infer the debit from an isolated number or from the configured limit.
    private fun price(row:JSONObject):Price {
        val lhs=left.matchEntire(displayed(row,"before"))
        val rhs=displayed(row,"after").takeIf(amount::matches)
        return Price(lhs?.let{number(it.groupValues[1])},lhs?.let{number(it.groupValues[2])},rhs?.let(::number))
    }
    internal fun quote(row:JSONObject,balance:Int,budget:Int):Int? =
        price(row).takeIf{it.status(balance,budget)=="ok"}?.cost
    private fun balance(f:CruiseFrame)=CruisePlanRunner.data(f,"Cruise.MirrorSave").singleOrNull()
        ?.takeIf{it.optBoolean("running")}?.optInt("totalStarlight",-1)?:-1

    // _selectedItem and IsSelected are independent signals. Some layouts omit
    // one of them. Accept one unique selection, never contradictory IDs.
    internal fun selected(list:JSONObject,target:Int):Boolean {
        if(target<=0)return false
        val rows=list.optJSONArray("offers")?:return false
        if(rows.length() !in 1..240)return false
        val offers=(0 until rows.length()).mapNotNull(rows::optJSONObject)
        val row=offers.singleOrNull{it.optInt("theme")==target}?:return false
        val selected=list.optInt("selected")
        val instance=list.optInt("selectedInstance")
        if(selected!=0&&selected!=target||instance!=0&&instance!=row.optInt("instance")||
            offers.any{it!==row&&it.optBoolean("chosen")})return false
        if(instance!=0&&offers.count{it.optInt("instance")==instance}!=1)return false
        return row.optBoolean("chosen")||instance!=0&&selected==target||
            !row.has("chosen")&&selected==target
    }

    fun begin(s:JSONObject,f:CruiseFrame,visit:String,panel:JSONObject,ids:List<Int>,limit:Int,now:Long):CruiseBattle.Action? {
        val decision=s.optJSONObject("themeDecision")
        val stars=balance(f)
        // The cards, switch and save arrive independently during the reveal. Only a
        // known lack of funds or authority can close this visit before the first tap.
        fun pending(reason:String):CruiseBattle.Action? {
            decision?.put("reason",reason)
            return CruisePlanRunner.waitOrPause(s,now,"等待主题观测入口就绪")
        }
        if(f.raw.optBoolean("touchActive")||f.raw.optBoolean("displayTransition")||
            f.raw.optBoolean("truncated")||s.has("pending")||s.has("unconfirmedInput"))return pending("wait_input")
        if(panel.optBoolean("detecting")||CruisePlanRunner.data(f,LIST).isNotEmpty()||
            CruisePlanRunner.data(f,REVIEW).isNotEmpty())return pending("wait_panel")
        if(limit<=s.optInt("packSpent")||ids.isEmpty()||stars==0) {
            decision?.put("reason",if(stars==0)"no_stars" else "no_budget")
            s.put("packFallback",visit)
            return null
        }
        if(stars<0)return pending("wait_balance")
        if(panel.opt("detecting")!=false)return pending("wait_panel")
        val button=CruisePlanRunner.button(f,panel,"detect")?:return pending("wait_button")
        return CruisePlanRunner.send(s,f,button,"开启主题观测",now)?.also {
            decision?.put("reason","opening")
            s.put(KEY,JSONObject().put("pid",f.pid).put("visit",visit).put("panel",panel.optInt("instance"))
                .put("at",now).put("generation",f.generation).put("order",JSONArray(ids)).put("phase","opening")
                .put("openingBalance",stars).put("floor",visit.substringAfterLast(':').toIntOrNull()?:0)
                .put("offered",JSONArray(CruisePlanRunner.data(f,"MirrorDungeonSelectThemeItemUI").map{it.optInt("theme")})))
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
        val lists=CruisePlanRunner.data(f,LIST).filter{it.optBoolean("change")}
        val reviews=CruisePlanRunner.data(f,REVIEW)
        if(lists.size>1||reviews.size>1)return CruisePlanRunner.waitOrPause(s,now,"等待唯一观测窗口")
        val list=lists.singleOrNull()
        val review=reviews.singleOrNull()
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
        fun readPrice(row:JSONObject):Int? {
            val price=price(row)
            val status=price.status(balance,budget)
            tx.put("quoteState",status).put("shownBefore",price.initial).put("shownAfter",price.remaining)
                .put("shownDebit",price.debit).put("quoteBudget",budget).put("quoteBalance",balance)
            if(status!="ok")return null
            tx.remove("quoteSince")
            return price.cost
        }
        fun missingPrice():CruiseBattle.Action? {
            if(tx.optString("quoteState")!="pending")return cancel()
            // A selected row can be published before TMP refreshes. Only retry reads, never taps.
            if(!tx.has("quoteSince"))tx.put("quoteSince",now)
            if(now-tx.optLong("quoteSince")>=2500L) {
                tx.put("quoteState","timeout")
                return cancel()
            }
            if(phase!="review"){tx.remove("cost");tx.remove("before")}
            tx.put("generation",f.generation)
            return wait()
        }
        val saved=CruisePlanRunner.data(f,"Cruise.MirrorSave").singleOrNull()
        val onMap=target>0&&panel==null&&cards.isEmpty()&&list==null&&review==null&&
            saved?.optBoolean("running")==true&&saved.optInt("theme")==target&&
            saved.optInt("floor",-1)+1==tx.optInt("floor")&&tx.optInt("floor")>0
        // A manual confirmation during pause may have advanced past the picker.
        // Only accept the same new pack and the exact debit. No input is sent.
        if(phase in setOf("selecting","review","sent")&&list==null&&review==null&&balance>=0&&target>0&&
            (onMap||cards.count{it.optInt("theme")==target}==1)) {
            val initial=tx.optJSONArray("offered")
            val newlyOffered=initial!=null&&initial.length()>0&&(0 until initial.length()).none{initial.optInt(it)==target}
            val before=tx.optInt("before",tx.optInt("openingBalance",-1))
            val cost=before-balance
            val quoted=tx.has("cost")&&tx.optInt("cost")==cost
            if(cost in 1..budget&&(quoted||!tx.has("cost")&&phase=="selecting"&&newlyOffered)) {
                s.put("packSpent",s.optInt("packSpent")+cost)
                // packSpent resets every dungeon. Preserve only confirmed debits across restarts.
                s.put("packObservationTotal",s.optLong("packObservationTotal")+cost)
                // PID changes must not reopen a paid floor before the new card settles.
                s.put("packPaidThrough",maxOf(s.optInt("packPaidThrough"),tx.optInt("floor")))
                tx.put("phase","closing").put("paid",true)
                if(onMap){s.remove(KEY);s.remove("planNavigation");s.remove("planWait")}
                return null
            }
            return wait()
        }
        if(phase=="sent"||phase=="review") {
            val cost=tx.optInt("cost")
            if(review!=null) {
                if(phase=="sent")return wait()
                if(cost<=0||list!=null&&!selected(list,target))return cancel()
                if(balance>=0&&balance!=tx.optInt("before"))return cancel()
                val confirmed=readPrice(review)?:return missingPrice()
                if(confirmed!=cost){tx.put("quoteState","price_changed");return cancel()}
                return send(review,"confirm","确认主题观测 · $cost 星芒","sent")
            }
            // Re-open a lost preview once. Never repeat the payment.
            if(phase=="review"&&list!=null&&now-tx.optLong("at")>=3000&&balance==tx.optInt("before")&&
                selected(list,target)&&cost>0&&quote(list,balance,budget)==cost) {
                if(tx.optBoolean("reopened"))return cancel()
                s.remove("planNavigation")
                return send(list,"review","重新核对主题观测","review")?.also{tx.put("reopened",true)}
            }
            return wait()
        }
        if(phase=="closing"||phase=="closed") {
            if(review!=null)return wait()
            if(onMap&&tx.optBoolean("paid")) {
                s.remove(KEY);s.remove("planNavigation");s.remove("planWait")
                return null
            }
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
            if(phase !in setOf("opening","listing") || panel==null ||
                panel.optInt("instance")!=tx.optInt("panel"))return wait()
            val detecting=panel.opt("detecting") as? Boolean?:return wait()
            val card=cards.firstOrNull { CruisePlanRunner.button(f,it,"changePack")!=null }
            if(phase=="opening" && detecting && card!=null)
                return send(card,"changePack","查看本层可观测卡包","listing")

            // These are two non-billing transitions (enable the picker, show its list).
            // A delivered touch during the reveal animation can be ignored by Unity.
            // Never replay the selection, the price review, or the payment here.
            val receipt=s.optJSONObject("lastInput")?:return wait()
            val original=tx.optJSONArray("offered")?:return wait()
            val sent=receipt.optLong("at")
            val captured=f.raw.optLong("capturedElapsed",f.elapsed)
            val fresh=visit==id && panel.optInt("instance")!=0 && cards.isNotEmpty() &&
                cards.size==original.length() && cards.indices.all { cards[it].optInt("theme")==original.optInt(it) } &&
                balance>0 && balance==tx.optInt("openingBalance") && budget>0 && target==0 && !tx.has("cost") &&
                !s.has("pending") && !s.has("unconfirmedInput") && !f.raw.optBoolean("touchActive") &&
                !f.raw.optBoolean("displayTransition") && !CruisePopups.present(f) &&
                (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0)<tx.optLong("at") &&
                receipt.optInt("pid")==f.pid && receipt.optString("purpose")=="plan_navigate" &&
                receipt.optLong("generation")==tx.optLong("generation") &&
                receipt.opt("attempted")==true && receipt.opt("delivered")==true &&
                sent>=tx.optLong("at") && captured>sent && captured<=f.elapsed
            if(!fresh) {tx.remove("stableSince");return wait()}
            if(tx.opt("stableDetecting")!=detecting) {
                tx.put("stableDetecting",detecting).remove("stableSince")
            }
            if(!tx.has("stableSince")){
                tx.put("stableSince",captured).put("stableGeneration",f.generation)
                return wait()
            }
            if(f.generation<=tx.optLong("stableGeneration") || captured-tx.optLong("stableSince")<1500L ||
                captured-sent<3000L)return wait()
            val retried=phase+"Retried"
            if(!tx.optBoolean(retried) && (phase=="opening"&&!detecting || phase=="listing"&&detecting&&card!=null)) {
                s.remove("planNavigation")
                val action=if(phase=="opening")send(panel,"detect","重新打开主题观测","opening")
                    else send(card,"changePack","重新打开观测列表","listing")
                if(action!=null){tx.put(retried,true);tx.remove("stableSince")}
                return action
            }
            // Still the original board and no possible debit. Fall back only for this visit.
            s.put("packFallback",id)
            s.remove("planNavigation")
            if(detecting)return send(panel,"detect","退出未响应的主题观测","closed")
            s.remove(KEY);s.remove("planWait")
            s.put("label","观测未打开，改选本层卡包")
            return null
        }
        val rows=list.optJSONArray("offers")?:return wait()
        if(rows.length() !in 1..240)return wait()
        val offers=(0 until rows.length()).mapNotNull(rows::optJSONObject)
        val order=tx.getJSONArray("order")
        // Rows are attached before their theme and selectable state. A partial
        // catalogue must not select a lower priority entry or cancel the visit.
        fun pendingOffer():CruiseBattle.Action? {
            if(!tx.has("offerSince"))tx.put("offerSince",now)
            if(now-tx.optLong("offerSince")>=2500L)return cancel()
            tx.put("generation",f.generation)
            return wait()
        }
        if(offers.size!=rows.length()||offers.any{it.optInt("theme")<=0}||
            offers.map{it.optInt("theme")}.distinct().size!=offers.size)return pendingOffer()
        val pick=if(target>0)offers.singleOrNull{it.optInt("theme")==target}
            else (0 until order.length()).firstNotNullOfOrNull {i->
                offers.singleOrNull{it.optInt("theme")==order.getInt(i)&&it.optBoolean("available")}
            }
        if(pick==null)return pendingOffer()
        val chosen=pick.optInt("theme")
        if(target>0&&target!=chosen)return cancel()
        if(target==0 && chosen!=order.optInt(0)) {
            val higher=(0 until order.length()).map{order.optInt(it)}.takeWhile{it!=chosen}
            if(higher.any { id -> offers.none { it.optInt("theme")==id && it.opt("available")==false } }) {
                // A complete list need not contain every priority. Give missing
                // rows a short read-only grace period before using a lower rank.
                if(!tx.has("offerSince"))tx.put("offerSince",now)
                if(now-tx.optLong("offerSince")<1000L)return pendingOffer()
            }
        }
        tx.put("target",chosen)
        if(!selected(list,chosen)) {
            if(phase=="selecting") {
                if(now-tx.optLong("at")<3000)return wait()
                // Selection may have failed while the list was settling. Do
                // not toggle an already marked or conflicting row.
                if(tx.optBoolean("reselected")||list.optInt("selected")!=0||
                    list.optInt("selectedInstance")!=0||offers.any{it.optBoolean("chosen")})return cancel()
                tx.put("reselected",true)
                s.remove("planNavigation")
            }
            if(pick.opt("available")!=true)return pendingOffer()
            val button=CruisePlanRunner.button(f,pick,"choose")
            val top=list.optDouble("scrollTop");val bottom=list.optDouble("scrollBottom")
            if(button!=null&&top.isFinite()&&bottom.isFinite()&&button.y>top+4&&button.y<bottom-4)
                return send(pick,"choose","选择优先主题","selecting")
            val scroll=CruisePlanRunner.button(f,list,"scroll")?:return pendingOffer()
            val y=f.height-pick.optDouble("centerY")
            if(scroll.role!="theme_observe_scroll"||tx.optInt("scrolls")>=14)return cancel()
            if(!y.isFinite()||!top.isFinite()||!bottom.isFinite()||bottom-top<40||f.height<=0)return pendingOffer()
            val direction=if(y<=top+4)1 else if(y>=bottom-4)-1 else return pendingOffer()
            val amount=minOf((bottom-top)*.34,f.height*.32)
            s.remove("planNavigation")
            return CruisePlanRunner.send(s,f,scroll,"查找可观测卡包",now,"plan_scroll_theme")
                ?.copy(dragY=direction*amount/f.height)?.also{
                    tx.put("scrolls",tx.optInt("scrolls")+1).put("generation",f.generation)
                }
        }
        if(balance>=0&&tx.has("openingBalance")&&tx.optInt("openingBalance")!=balance) {
            tx.put("quoteState","balance_changed")
            return cancel()
        }
        val cost=readPrice(list)?:return missingPrice()
        // Require two observations of the same target and live quote before opening review.
        if(tx.optInt("cost")!=cost||tx.optInt("before")!=balance) {
            tx.put("cost",cost).put("before",balance).put("generation",f.generation)
            return null
        }
        return send(list,"review","核对主题观测 · $cost 星芒","review")
    }
}
