package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusSkillQuote
import org.json.JSONArray
import org.json.JSONObject

/** Advanced shop operations use the same persisted transaction and budget as gift purchases. */
internal object CruiseShopServices {
    const val UPGRADE="EGOGift.EgoGiftUpgradePanelUI"
    const val UPGRADE_SLOT="EGOGift.EgoGiftUpgradeSlot"
    const val UPGRADE_CONFIRM="EGOGift.EgoGiftUpgradeConfirmUI"
    const val SELL="EGOGift.EgoGiftSellPanelUI"
    const val SELL_SLOT="EGOGift.EgoGiftSellSlot"
    const val SELL_CONFIRM="EGOGift.EgoGiftSellConfirmUI"
    const val SKILL="Dungeon.Shop.MirrorDungeonShopSkillChangePopupUI"
    const val SKILL_CHOICE="Dungeon.Shop.MirrorDungeonShopChangeSkillSelectionButton"
    private const val PERSON="MainUI.DungeonShopPersonalityChoiceButtonUI"
    private val kinds=setOf("enhance","sell","skill","skillSearch","refresh","keywordRefresh")
    data class Step(val action:CruiseBattle.Action?)
    fun present(f:CruiseFrame)=listOf(UPGRADE,UPGRADE_CONFIRM,SELL,SELL_CONFIRM,SKILL).any{data(f,it)!=null}
    fun handles(tx:JSONObject)=tx.optString("kind") in kinds
    private fun data(f:CruiseFrame,type:String)=CruisePlanRunner.data(f,type).singleOrNull()
    private fun array(a:JSONArray?)=a?.let{(0 until it.length()).mapNotNull(it::optJSONObject)}.orEmpty()
    internal fun affordable(strategy:MirrorStrategy,price:Int,balance:Int,spent:Int)=
        price>=0&&balance>=0&&spent>=0&&price.toLong()+strategy.reserve<=balance&&spent.toLong()+price<=strategy.spendLimit
    // Leave the first + quote selected when the shop cannot fund both grades.
    // The transaction below still verifies the actual price of the selected grade.
    internal fun enhancementLevel(strategy:MirrorStrategy,item:JSONObject,balance:Int,spent:Int):Int =
        enhancementLevel(strategy,item,balance,spent,300)
    private fun enhancementLevel(strategy:MirrorStrategy,item:JSONObject,balance:Int,spent:Int,bothGrades:Int):Int {
        val gift=item.optInt("gift")
        val target=minOf(strategy.shop.enhancementTarget(gift),item.optInt("maximum"))
        if(strategy.guide==MirrorGuide.Rabbit&&gift in setOf(9070,9065)&&target==2&&
            item.optInt("upgrade",-1)==0&&!affordable(strategy,bothGrades,balance,spent))return 1
        return target
    }
    internal fun enhancement(items:List<JSONObject>,strategy:MirrorStrategy)=items.filter {m->
        m.optBoolean("allowed")&&m.has("upgrade")&&m.has("maximum")&&m.optInt("gift")>0&&
            m.optInt("upgrade")<minOf(m.optInt("maximum"),strategy.shop.enhancementTarget(m.optInt("gift")))&&
            (strategy.shop.enhancements.any{it.gift==m.optInt("gift")}||m.optInt("gift") in strategy.preferredGifts || m.optString("keyword") in strategy.keywords)
    }.sortedWith(compareBy<JSONObject>{m->strategy.shop.enhancements.indexOfFirst{it.gift==m.optInt("gift")}.takeIf{it>=0}?:Int.MAX_VALUE}
        .thenByDescending{it.optInt("gift") in strategy.preferredGifts}.thenByDescending{it.optInt("tier")}).firstOrNull()
    // The sale panel contains visible offers, not proof that every target has
    // been crafted. Only the complete, indexed shop inventory can release that lock.
    internal fun saleReady(strategy:MirrorStrategy,shop:JSONObject?):Boolean {
        if(strategy.selectedSystems.isEmpty())return false
        if(strategy.fusionGoals.isEmpty())return true
        if(!strategy.shop.customSale())return false
        val inventory=shop?.optJSONArray("inventory")?:return false
        if(inventory.length() !in 1..300)return false
        val owned=List(inventory.length()){i->
            val row=inventory.optJSONObject(i)?:return false
            if(row.optInt("slot",-1)!=i||row.optInt("gift")<=0)return false
            row.getInt("gift")
        }
        return strategy.fusionGoals.all{it.gift in owned}
    }
    internal fun sale(items:List<JSONObject>,strategy:MirrorStrategy,shop:JSONObject?=null):JSONObject? {
        if(!saleReady(strategy,shop))return null
        val rules=strategy.shop
        val keepMaterials=rules.buyFusionMaterials && rules.sellTierLimit>=3 &&
            CruiseShop.checkedStock(shop?.optJSONArray("inventory"))?.containsValue(4)!=true
        val protected=strategy.protectedGifts+strategy.preferredGifts+strategy.purchasePriority+
            strategy.fusionGoals.map{it.gift}+rules.enhancements.map{it.gift}+
            strategy.observedGifts+strategy.possibilityGifts+CruiseGiftCatalog.fusionMaterialsOnly
        val outside=MirrorSystem.entries.filter{it!=MirrorSystem.Any&&it !in strategy.selectedSystems}.map{it.keyword}.toSet()
        return items.filter { m->
            val key=CruiseGiftCatalog.fusionKeyword(m.optString("keyword"))
            val id=m.optInt("gift")
            m.opt("allowed")==true&&m.optInt("price",-1)>0&&id>0&&id !in protected&&
                m.optInt("upgrade",-1)==0&&m.optInt("tier") in 1..rules.sellTierLimit&&
                !(keepMaterials&&m.optInt("tier")==3)&&
                (!m.has("stack")||m.optInt("stack",-1) in 0..1)&&
                m.opt("constraint")==false&&m.opt("hardship")==false&&
                (key in outside||rules.sellKeywordless&&key=="None")
        }.minByOrNull{it.optInt("tier")}
    }
    private fun wanted(s:JSONObject,rule:CruiseShopOptions)=CruiseSkillSelection(s.optJSONObject("teamSnapshot"),rule)
    internal fun skillChoice(choices:List<JSONObject>,rule:CruiseShopOptions)=choices.filter {
        it.optBoolean("allowed")&&it.has("price")&&it.optInt("price")>=0&&
            rule.skillExchange.priority(it.optInt("from"),it.optInt("to"))!=Int.MAX_VALUE
    }.minWithOrNull(compareBy<JSONObject>{rule.skillExchange.priority(it.optInt("from"),it.optInt("to"))}.thenBy{it.optInt("price")})
    private fun wait(s:JSONObject,tx:JSONObject,now:Long,label:String):Step {
        if(CruiseWaitClock.expired(s,tx.optLong("at"),now))return Step(CruisePlanRunner.stop(s,"$label，进度已保留"))
        s.put("label",label);return Step(null)
    }
    const val LAST_ENHANCEMENT_READBACK="lastShopEnhancementReadback"
    // Remember only the last typed match after the existing reconciliation gate.
    // A delivered input or quote does not produce this diagnostic record.
    private fun noteEnhancementReadback(s:JSONObject,f:CruiseFrame,tx:JSONObject,shop:JSONObject,
        inventory:List<JSONObject>,slot:JSONObject?,now:Long) {
        val gift=tx.opt("gift") as? Int?:return
        val target=tx.opt("target") as? Int?:return
        val before=tx.opt("before") as? Int?:return
        val after=shop.opt("cost") as? Int?:return
        val request=when(val generation=tx.opt("generation")) {
            is Int->generation.toLong();is Long->generation;else->return
        }
        if(gift<=0||target<=0||before<after||after<0||request<0)return
        val inventoryTarget=inventory.any{it.opt("gift")==gift&&it.opt("upgrade")==target}
        val slotTarget=slot!=null&&slot.opt("gift")==gift&&slot.opt("upgrade")==target
        if(!inventoryTarget&&!slotTarget)return
        s.put(LAST_ENHANCEMENT_READBACK,JSONObject().put("gift",gift).put("target",target)
            .put("beforeCost",before).put("afterCost",after).put("pid",f.pid).put("at",now)
            .put("requestGeneration",request).put("observedGeneration",f.generation)
            .put("inventoryTarget",inventoryTarget).put("slotTarget",slotTarget))
    }
    private fun send(s:JSONObject,f:CruiseFrame,m:JSONObject?,key:String,label:String,now:Long,purpose:String="plan_navigate")=
        Step(CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,m,key),label,now,purpose))
    // The service panel continues selecting more items after a settlement.
    // Do not let the last quote keep owning the next panel or shop visit.
    private fun closeQuote(tx:JSONObject,balance:Int) {
        for(field in listOf("gift","generation","price","target","inspectAfterRestart","enhancementWindow",
            "saleWindow","feeWindow","readbackAt","priorTouch","shopLoadingAt","refundEligible","singleGrade",
            "saleQuote","salePick","saleSelectionRejected","tryAlternateSale"))tx.remove(field)
        tx.put("before",balance)
    }

    /** Older tasks persisted the quote after a confirmed upgrade. A later
     * resume can advance tx.at, but it cannot change the originating request.
     * Match the exact request and both typed grade records, never money alone. */
    internal fun retireConfirmedQuote(s:JSONObject) {
        val tx=s.optJSONObject("shopTransaction")?:return
        if(tx.optString("kind")!="enhance" || tx.optString("phase")!="select" || tx.has("gift") ||
            s.has("pending") || s.has("unconfirmedInput"))return
        val receipt=s.optJSONObject(LAST_ENHANCEMENT_READBACK)?:return
        val window=tx.optJSONObject("enhancementWindow")?:return
        val before=tx.optInt("before",-1)
        val after=receipt.optInt("afterCost",-1)
        val paid=tx.optInt("price",-1)
        val generation=tx.optLong("generation",-1)
        val target=tx.optInt("target",-1)
        if(generation<1 || paid<=0 || after<0 || before-after!=paid || target !in 1..2 ||
            receipt.opt("inventoryTarget")!=true || receipt.opt("slotTarget")!=true ||
            receipt.optLong("requestGeneration",-1)!=generation || receipt.optLong("observedGeneration",-1)<=generation ||
            receipt.optInt("gift")<=0 || receipt.optInt("pid")<=0 || receipt.optInt("beforeCost",-1)!=before ||
            receipt.optInt("target",-1)!=target || receipt.optLong("at") !in 1..tx.optLong("at") ||
            window.optInt("pid",-1)!=receipt.optInt("pid") || window.optInt("gift",-1)!=receipt.optInt("gift") ||
            window.optInt("target",-1)!=target || window.optInt("before",-1)!=before ||
            window.optInt("after",-1)!=after || window.optInt("price",-1)!=paid ||
            window.optLong("generation",-1)!=generation)return
        closeQuote(tx,after)
    }
    // A blocked quote is not a payment. Never retry or discard a sent
    // transaction here, even if the player has since left the panel.
    internal fun discardOnMap(s:JSONObject) {
        retireConfirmedQuote(s)
        val tx=s.optJSONObject("shopTransaction")?:return
        if(tx.optString("kind") !in setOf("enhance","sell")||
            tx.optString("phase") !in setOf("enter","select","selected","cancel","closing")||
            s.has("pending")||CruiseShop.saleMayHaveBeenSubmitted(tx))return
        s.remove("shopTransaction")
        s.remove("planNavigation")
    }
    private data class EnhancementQuote(val upgrade:Int,val target:Int,val before:Int,val after:Int) {
        val price get()=before.toLong()-after
    }
    private fun enhancementQuote(modal:JSONObject,slot:JSONObject,shop:JSONObject):EnhancementQuote? {
        // The native bridge writes numeric JSON. optInt/getInt can coerce a
        // string, truncate a fraction, or turn a missing base grade into zero.
        val gift=modal.opt("gift") as? Int?:return null
        val upgrade=modal.opt("upgrade") as? Int?:return null
        val target=modal.opt("target") as? Int?:return null
        val before=modal.opt("beforeCost") as? Int?:return null
        val after=modal.opt("afterCost") as? Int?:return null
        val maximum=slot.opt("maximum") as? Int?:return null
        if(gift<=0||gift!=slot.opt("gift")||upgrade<0||upgrade!=slot.opt("upgrade")||
            target<=upgrade||target>maximum||before<0||before!=shop.opt("cost")||after>before)return null
        // A negative projected balance is a real insufficient-funds quote, not
        // proof of affordability; price stays wide until it has been validated.
        return EnhancementQuote(upgrade,target,before,after)
    }
    // Unity registers btn_ok before the scale-in animation finishes. Android's
    // delivered receipt only confirms delivery to the window, not a payment.
    // Re-read the same gift, grade, quote and button on a fresh, stationary frame.
    private fun paymentReady(tx:JSONObject,f:CruiseFrame,modal:JSONObject,button:CruiseControl,price:Int,quote:EnhancementQuote?):Boolean {
        val key=if(quote!=null)"enhancementWindow" else "saleWindow"
        val sample=tx.optJSONObject(key)
        val owner=modal.opt("instance") as? Int?:0
        val epoch=f.raw.optLong("displayEpoch",-1)
        val capture=f.raw.opt("capturedElapsed")
        // Legacy fixtures/frames did not carry capturedElapsed. A present but
        // malformed value must not fall back to the envelope's receive time.
        val observedAt=when(capture){null->f.elapsed;is Int->capture.toLong();is Long->capture;else->-1L}
        if(owner==0||button.id==0||modal.opt("confirm")!=button.id||!button.x.isFinite()||!button.y.isFinite()||
            observedAt !in 1L..f.elapsed||f.raw.optBoolean("truncated")||f.raw.optBoolean("displayTransition")) {
            tx.remove(key)
            return false
        }
        // A window envelope can be republished across display changes without
        // a new native capture. It is not a first observation of the new epoch.
        if(sample!=null&&sample.optInt("pid")==f.pid&&capture!=null&&sample.optBoolean("nativeCapture")&&
            observedAt<=sample.optLong("last"))return false
        if(sample==null||sample.optInt("pid")!=f.pid||sample.optInt("owner")!=owner||
            sample.optLong("displayEpoch",Long.MIN_VALUE)!=epoch||sample.optBoolean("nativeCapture")!=(capture!=null)||
            sample.optInt("gift")!=tx.optInt("gift")||sample.optInt("price")!=price||
            quote!=null&&(sample.optInt("upgrade",-1)!=quote.upgrade||sample.optInt("target",-1)!=quote.target||
                sample.optInt("before",-1)!=quote.before||sample.optInt("after",-1)!=quote.after)||
            sample.optInt("button")!=button.id||sample.optInt("width")!=f.width||sample.optInt("height")!=f.height||
            kotlin.math.abs(sample.optDouble("x")-button.x)>1.0||kotlin.math.abs(sample.optDouble("y")-button.y)>1.0||
            observedAt<sample.optLong("last")||observedAt-sample.optLong("last")>2000) {
            val fresh=JSONObject().put("pid",f.pid).put("owner",owner).put("button",button.id)
                .put("gift",tx.getInt("gift")).put("price",price).put("width",f.width).put("height",f.height)
                .put("x",button.x).put("y",button.y).put("generation",f.generation).put("first",observedAt).put("last",observedAt)
                .put("displayEpoch",epoch).put("nativeCapture",capture!=null)
            if(quote!=null)fresh.put("upgrade",quote.upgrade).put("target",quote.target)
                .put("before",quote.before).put("after",quote.after)
            tx.put(key,fresh)
            return false
        }
        if(f.generation<=sample.optLong("generation")||observedAt<=sample.optLong("last"))return false
        sample.put("last",observedAt).put("generation",f.generation)
        return observedAt-sample.getLong("first")>=350
    }
    internal fun stalledEnhancement(tx:JSONObject,shop:JSONObject,dialog:JSONObject?,slot:JSONObject?,f:CruiseFrame):Boolean {
        val last=tx.optJSONObject("enhancementWindow")?:return false
        val current=dialog?:return false
        val quote=enhancementQuote(current,slot?:return false,shop)?:return false
        val captured=f.raw.optLong("capturedElapsed",-1)
        return tx.opt("phase")=="sent"&&tx.opt("kind")=="enhance"&&last.opt("pid")==f.pid&&
            current.optInt("instance")!=0&&last.opt("owner")==current.opt("instance")&&
            last.optLong("displayEpoch",-1)==f.raw.optLong("displayEpoch",-2)&&
            captured>tx.optLong("at") && captured<=f.elapsed && f.elapsed-captured<2500 &&
            current.opt("gift")==tx.opt("gift")&&quote.before==tx.opt("before")&&
            quote.upgrade==last.opt("upgrade")&&quote.target==tx.opt("target")&&
            quote.after==last.opt("after")&&quote.before-quote.after==tx.opt("price")&&
            CruisePlanRunner.button(f,current,"confirm")!=null
    }

    private fun skipEnhancement(s:JSONObject,tx:JSONObject,now:Long):Step {
        val skipped=tx.optJSONArray("skippedEnhancements")?:JSONArray().also{tx.put("skippedEnhancements",it)}
        val id=tx.optInt("gift")
        if(id>0 && (0 until skipped.length()).none{skipped.optInt(it)==id})skipped.put(id)
        tx.put("phase","select").put("at",now);tx.remove("gift")
        s.remove("planNavigation")
        return Step(null)
    }
    private fun clear(s:JSONObject,label:String){s.remove("shopTransaction");s.remove("planNavigation");s.put("label",label)}
    private fun finish(s:JSONObject,f:CruiseFrame,p:JSONObject,tx:JSONObject,panel:JSONObject?,now:Long):Step {
        val kind=tx.optString("kind")
        if(kind=="skill")p.put("skillDone_${tx.optInt("entry")}",true)
        else if(kind=="skillSearch"&&(panel?.optInt("personality")?:tx.optInt("personality"))>0) {
            val done=p.optJSONArray("searchUsed")?:JSONArray().also{p.put("searchUsed",it)}
            val id=panel?.optInt("personality")?:tx.optInt("personality")
            if((0 until done.length()).none{done.optInt(it)==id})done.put(id)
        } else p.put(kind+"Done",true)
        if(panel==null&&kind!="skillSearch"){clear(s,"继续整理商店");return Step(null)}
        tx.put("phase","closing").put("at",now)
        if(panel==null){s.remove("planNavigation");return Step(null)}
        return closePanel(s,f,tx,panel,now)
    }

    // The shop can consume Close during its level-up effect. A delivered
    // gesture is not proof of dismissal. Retry only this non-financial button,
    // never the preceding offer, and only on fresh, unchanged observations.
    private fun closePanel(s:JSONObject,f:CruiseFrame,tx:JSONObject,panel:JSONObject,now:Long):Step {
        val kind=tx.optString("kind")
        if(kind!="enhance"&&kind!="sell")return send(s,f,panel,"close","返回商店",now)
        fun waiting()=wait(s,tx,now,"等待返回商店")
        val ctl=CruisePlanRunner.button(f,panel,"close")?:return waiting()
        if(ctl.id==panel.optInt("upgrade")||ctl.id==panel.optInt("sell")||ctl.id==panel.optInt("confirm")||
            f.raw.optBoolean("truncated")||f.raw.optBoolean("touchActive")||f.raw.optBoolean("displayTransition")||
            s.has("pending")||s.has("unconfirmedInput"))return waiting()
        val last=tx.optJSONObject("panelExit")
        val shop=f.models("Dungeon.Shop.MirrorDungeonShopUIController").singleOrNull()
        val touch=f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0L
        val epoch=f.raw.optLong("displayEpoch",-1)
        val count=last?.optInt("count")?:0
        if(last!=null) {
            if(panel.optInt("instance")==0||panel.optInt("instance")!=last.optInt("panel")||
                shop==null||shop.has("confirm")||shop.optInt("instance")==0||
                shop.optInt("instance")!=last.optInt("shop")||shop.optInt("cost",-1)<0||shop.opt("cost")!=last.opt("cost")||
                epoch<0||epoch!=last.optLong("epoch")||touch!=last.optLong("touch")||f.pid!=last.optInt("pid")||
                ctl.id!=last.optInt("id")||ctl.path!=last.optString("path")||f.scene!=last.optString("scene"))
                return waiting()
            val receipt=s.optJSONObject("lastInput")?:return waiting()
            val sent=receipt.optLong("at")
            val shot=f.raw.optLong("capturedElapsed")
            if(receipt.optString("purpose")!="plan_navigate"||receipt.optInt("pid")!=f.pid||
                receipt.optLong("generation")!=last.optLong("generation")||receipt.opt("attempted")!=true||
                receipt.opt("delivered")!=true||sent<last.optLong("at")||shot<=sent||shot>f.elapsed||
                now-shot !in 0..2500||f.generation<=last.optLong("generation"))return waiting()
            val seen=last.optLong("seen")
            if(seen==0L){last.put("seen",f.generation);return waiting()}
            if(f.generation<=seen||shot-sent<1600L)return waiting()
            if(count>=3)return Step(CruisePlanRunner.stop(s,"饰品面板仍未关闭，请手动返回商店"))
            val nav=s.optJSONObject("planNavigation")
            if(nav!=null&&(nav.optInt("id")!=ctl.id||nav.optString("scene")!=f.scene||nav.optLong("at")!=last.optLong("at")))
                return waiting()
            s.remove("planNavigation")
        }
        val next=send(s,f,panel,"close","返回商店",now)
        if(next.action!=null)tx.put("panelExit",JSONObject().put("count",count+1).put("pid",f.pid)
            .put("generation",f.generation).put("scene",f.scene).put("id",ctl.id).put("path",ctl.path)
            .put("at",now).put("epoch",epoch).put("touch",touch).put("panel",panel.optInt("instance"))
            .put("shop",shop?.optInt("instance")).put("cost",shop?.opt("cost")))
        return next
    }
    fun pending(s:JSONObject,f:CruiseFrame,strategy:MirrorStrategy,p:JSONObject,shop:JSONObject?,tx:JSONObject,now:Long):Step {
        val kind=tx.optString("kind");val phase=tx.optString("phase")
        val panel=data(f,when(kind){"enhance"->UPGRADE;"sell"->SELL;else->SKILL})
        val confirmation=data(f,if(kind=="enhance")UPGRADE_CONFIRM else SELL_CONFIRM)
        if(kind in setOf("enhance","sell")&&phase!="sent"&&(phase!="selected"||panel==null||shop==null||
                confirmation==null||CruisePlanRunner.button(f,confirmation,"confirm")==null))
            tx.remove(if(kind=="enhance")"enhancementWindow" else "saleWindow")
        if(phase=="closing") {
            if(kind=="enhance"||kind=="sell"){
                val own=if(kind=="enhance")UPGRADE else SELL
                val other=if(kind=="enhance")SELL else UPGRADE
                if(f.raw.optBoolean("truncated")||f.raw.optBoolean("displayTransition")||
                    f.models(own).size>1||f.models(other).isNotEmpty()||f.models(UPGRADE_CONFIRM).isNotEmpty()||
                    f.models(SELL_CONFIRM).isNotEmpty()||shop?.has("confirm")==true)
                    return wait(s,tx,now,"等待饰品面板切换")
            }
            if(kind=="skillSearch"&&panel==null&&confirmation==null) {
                if(shop==null||shop.has("confirm")||present(f)||CruisePlanRunner.data(f,SKILL).isNotEmpty())
                    return wait(s,tx,now,"等待技能页面关闭")
                if(shop.optBoolean("itemsVisible")&&CruiseShop.leaveMain(shop)) {
                    clear(s,"继续整理商店");return Step(null)
                }
                // The personality picker can outlive the payment popup. Only leave via Back.
                if(shop.opt("itemsVisible")==false&&CruiseTreatment.isReturn(shop)&&
                    CruisePlanRunner.data(f,PERSON).isNotEmpty()&&CruisePlanRunner.button(f,shop,"main")!=null&&
                    CruiseWaitClock.elapsed(s,tx.optLong("at"),now)<=20_000)
                    return send(s,f,shop,"main","退出技能搜索，返回商店",now)
                return wait(s,tx,now,"等待返回商店")
            }
            if(panel==null&&confirmation==null){clear(s,"继续整理商店");return Step(null)}
            if(panel!=null&&confirmation==null&&CruiseWaitClock.elapsed(s,tx.optLong("at"),now)<=20_000)
                return closePanel(s,f,tx,panel,now)
            return wait(s,tx,now,"等待返回商店")
        }
        if(kind.endsWith("Refresh")||kind=="refresh") {
            if(kind=="keywordRefresh"&&phase!="sent")return Step(CruiseKeywordRefresh.next(s,f,strategy,shop,tx,now))
            val price=tx.optInt("price")
            val result=CruiseShopPayment.inspect(s,f,tx,shop)
            when(result) {
                CruiseShopPayment.Result.WAIT->return wait(s,tx,now,"等待刷新结果，未重复消费")
                CruiseShopPayment.Result.SETTLING->{s.put("label","核对刷新后的商品和经费");return Step(null)}
                CruiseShopPayment.Result.SKIP_UNCHANGED_FREE->{
                    p.put("refreshDone",true)
                    clear(s,"免费刷新未生效，本店跳过刷新")
                    s.remove("planWait")
                    return Step(null)
                }
                CruiseShopPayment.Result.REFUNDED->p.put("refreshRefund",p.optInt("refreshRefund")+price)
                CruiseShopPayment.Result.CONFIRMED->p.put("spent",p.optInt("spent")+price)
            }
            p.put(kind,p.optInt(kind)+1)
            listOf("enhanceDone","sellDone","skillSearchDone","fusionDone","searchUsed","skillScroll","productScroll").forEach(p::remove)
            p.keys().asSequence().filter{it.startsWith("skillDone_")}.toList().forEach(p::remove)
            clear(s,if(result==CruiseShopPayment.Result.REFUNDED)"商品已刷新，已返还 $price 经费" else "商品已刷新");return Step(null)
        }
        if(shop==null||!shop.has("cost"))return wait(s,tx,now,"正在核对商店余额")
        if(phase=="sent") {
            val inventory=array(shop.optJSONArray("inventory"))
            // The upgrade page exposes its owned slots even when a game version changes
            // the shop model's collection type. Read the same gift's actual new level.
            val upgradedSlot=CruisePlanRunner.data(f,UPGRADE_SLOT).singleOrNull {
                it.optInt("gift")==tx.optInt("gift")
            }
            if(kind=="skillSearch") {
                val review=tx.optJSONObject("review")
                val stars=shop.optInt("skillStarlightConsumed",-1)
                if(review!=null&&stars>=0&&review.has("stars")&&stars!=review.optInt("stars"))
                    return Step(CruisePlanRunner.stop(s,"技能搜索的星芒消耗发生变化，已停止消费"))
                if(review==null||!sameSearch(review,f,shop))return wait(s,tx,now,"核对技能搜索余额和星芒")
                if(panel==null) return searchResult(s,f,shop,p,tx,review,now)
            }
            val received=when(kind) {
                "enhance"->confirmation==null&&(inventory.any{it.optInt("gift")==tx.optInt("gift")&&it.optInt("upgrade")==tx.optInt("target")}||
                    panel!=null&&upgradedSlot?.optInt("upgrade",-1)==tx.optInt("target"))
                "sell"->confirmation==null&&shop.has("inventory")&&inventory.none{it.optInt("gift")==tx.optInt("gift")}
                else->if(panel!=null)panel.optInt("personality")==tx.optInt("personality")&&skillReceipt(tx,panel)
                    else CruisePlanRunner.data(f,"Dungeon.Shop.MirrorDungeonShopItemSlot").any{it.optInt("instance")==tx.optInt("entry")&&it.optBoolean("sold")&&
                        tx.optInt("personality")>0&&it.optInt("personality")==tx.optInt("personality")}
            }
            val expected=tx.optInt("before")+(if(kind=="sell")tx.optInt("price") else -tx.optInt("price"))
            val fresh=f.generation>tx.optLong("generation")||
                (kind in setOf("skill","skillSearch")&&tx.has("frameAt")&&f.elapsed>tx.optLong("frameAt"))
            if(kind=="enhance"&&received&&!fresh&&tx.optBoolean("inspectAfterRestart")&&
                f.generation==tx.optLong("generation")&&f.elapsed-tx.optLong("readbackAt") in 0..5000)
                return Step(null)
            val upgradeResult=if(kind=="enhance"&&received&&fresh&&
                (shop.opt("cost")!=expected||tx.opt("refundEligible")==true||CruiseShopPayment.eligible(shop,true)==true)) {
                CruiseShopPayment.inspect(s,f,tx,shop,upgradedSlot.takeIf{panel!=null})
            } else null
            if(kind=="enhance"&&!received)tx.remove("feeWindow")
            if(upgradeResult==CruiseShopPayment.Result.SETTLING) {
                s.put("label","核对强化等级和经费")
                return Step(null)
            }
            val refunded=upgradeResult==CruiseShopPayment.Result.REFUNDED
            if(received&&fresh&&(refunded||shop.opt("cost")==expected&&upgradeResult!=CruiseShopPayment.Result.WAIT)) {
                val counter=when(kind){"enhance"->"enhanced";"sell"->"sold";else->"exchanged"}
                p.put(counter,p.optInt(counter)+1)
                if(kind=="sell")RabbitWorkbench.trace(p,shop,strategy,"sold",tx)
                else if(refunded) {
                    p.put("enhanceRefund",p.optInt("enhanceRefund")+tx.getInt("price"))
                    s.put("label","饰品已强化，已返还 ${tx.getInt("price")} 经费")
                } else p.put("spent",p.optInt("spent")+tx.getInt("price"))
                if(kind in setOf("skill","skillSearch"))return finish(s,f,p,tx,panel,now)
                if(kind=="enhance")noteEnhancementReadback(s,f,tx,shop,inventory,upgradedSlot.takeIf{panel!=null},now)
                closeQuote(tx,shop.getInt("cost"))
                tx.put("phase","select").put("at",now);s.remove("planNavigation");return Step(null)
            }
            // A swallowed confirm can leave the original dialog on top indefinitely.
            // Do not retry a debit. Cancel only the same unchanged offer, then stop
            // spending for this visit until a later inventory resolves the outcome.
            if(kind=="enhance" && fresh && panel!=null && !f.raw.optBoolean("displayTransition") &&
                !f.raw.optBoolean("truncated") && CruiseWaitClock.elapsed(s,tx.optLong("at"),now)>=15_000 &&
                stalledEnhancement(tx,shop,confirmation,upgradedSlot,f)) {
                val close=CruisePlanRunner.button(f,confirmation,"close")
                if(close!=null && close.id!=confirmation?.optInt("confirm")) {
                    s.remove("planNavigation")
                    val cancel=CruisePlanRunner.send(s,f,close,"关闭未生效的强化确认，本店不再消费",now)
                    if(cancel!=null) {
                        p.put("recoverLeaveOnly",true).put("unresolvedEnhancement",tx.getInt("gift"))
                        tx.put("phase","dismissUnpaid").put("at",now)
                    }
                    return Step(cancel)
                }
            }
            // A debit is not by itself a receipt. If the main inventory is missing,
            // open only the read page to inspect the same gift, even without a restart.
            if(kind=="enhance"&&panel==null&&confirmation==null&&
                (tx.optBoolean("inspectAfterRestart")||CruiseWaitClock.elapsed(s,tx.optLong("at"),now)>=1200)&&
                !CruiseWaitClock.expired(s,tx.optLong("at"),now)&&
                (shop.getInt("cost")==expected||tx.opt("refundEligible")==true&&shop.opt("cost")==tx.opt("before")&&
                    !shop.has("inventory"))) {
                val entry=CruisePlanRunner.data(f,"Dungeon.Shop.MirrorDungeonShopItemSlot").singleOrNull {
                    it.optString("kind")=="enhance"&&it.optBoolean("clickable")
                }
                if(entry!=null)return send(s,f,entry,"select","核对已强化饰品",now)
            }
            if(kind=="sell"&&confirmation!=null&&confirmation.optInt("gift")==tx.optInt("gift")&&
                shop.optInt("cost")==tx.optInt("before")&&CruiseWaitClock.elapsed(s,tx.optLong("at"),now)>=8_000)
                return Step(CruisePlanRunner.stop(s,"出售确认仍在，核对同一饰品后手动确认再继续"))
            return wait(s,tx,now,"等待商店结果，未重复提交")
        }
        if(phase=="dismissUnpaid"&&kind=="enhance") {
            if(confirmation!=null)return wait(s,tx,now,"等待原强化弹窗关闭，未重复付款")
            if(panel!=null)return send(s,f,panel,"close","返回商店，保留未确认记录",now)
            if(shop.opt("shopMode")!=true)return wait(s,tx,now,"等待返回本店")
            clear(s,"跳过未核销的强化，本店不再消费")
            return Step(null)
        }
        if(phase=="cancel") {
            if(confirmation!=null)return if(CruiseWaitClock.elapsed(s,tx.optLong("at"),now)<=20_000)send(s,f,confirmation,"close","保留预算，返回商店",now)
                else wait(s,tx,now,"等待取消确认")
            if(kind=="enhance"&&panel!=null) {
                // A rejected quote is not the end of this shop. Do not revisit the same
                // unavailable gift at the same budget; let later priorities be considered.
                return skipEnhancement(s,tx,now)
            }
            return finish(s,f,p,tx,panel,now)
        }
        if(kind in setOf("skill","skillSearch"))return skill(s,f,strategy,p,shop,tx,panel,now)
        if(panel==null)return wait(s,tx,now,"正在打开饰品管理")
        val items=CruisePlanRunner.data(f,if(kind=="enhance")UPGRADE_SLOT else SELL_SLOT)
        if(phase=="enter"||phase=="select") {
            if(confirmation!=null)return Step(CruisePlanRunner.stop(s,"出现未核对的饰品确认，请先关闭"))
            val limit=if(kind=="enhance")p.optInt("enhanced")>=strategy.shop.maxEnhancements else p.optInt("sold")>=strategy.shop.maxSales
            // A selected sale slot can hide its select handler. A price may
            // exist only in the single-item preview. Bind both by gift ID.
            // A live sale slot can be masked by the scroll viewport. Keep its
            // model eligible; move only the list that owns this panel.
            val scrollSale=kind=="sell" && panel.optInt("scroll")!=0 && panel.has("scrollPosition") &&
                CruisePlanRunner.button(f,panel,"scroll")?.role=="shop_sell_scroll"
            val available=items.filter{item->
                (kind!="sell"||item.optInt("gift")!=p.optInt("blockedSaleGift",-1))&&
                    (CruisePlanRunner.button(f,item,"select")!=null||
                        scrollSale && item.has("centerX") && item.has("centerY") && item.optInt("select")!=0||
                        kind=="sell"&&item.optBoolean("selected")&&item.optInt("gift")==panel.optInt("gift"))
            }
            if(kind=="enhance"&&!affordable(strategy,0,shop.getInt("cost"),p.optInt("spent")))
                return finish(s,f,p,tx,panel,now)
            if(!limit&&items.isEmpty()&&CruiseWaitClock.elapsed(s,tx.optLong("at"),now)<1600)
                return wait(s,tx,now,"正在读取饰品列表")
            val skipped=tx.optJSONArray("skippedEnhancements")
            val candidates=if(kind=="enhance"&&panel.optBoolean("upgradeViewportRequired"))items else available
            val chosen=if(limit)null else if(kind=="enhance")enhancement(candidates.filter { slot ->
                (0 until (skipped?.length()?:0)).none{ skipped?.optInt(it)==slot.optInt("gift") }
            },strategy) else available.filter { item ->
                items.count{it.optInt("gift")==item.optInt("gift")}==1
            }.map { item ->
                if(!item.has("price")&&item.optBoolean("selected")&&item.optInt("gift")==panel.optInt("gift")&&panel.has("price"))
                    JSONObject(item.toString()).put("price",panel.getInt("price")) else item
            }.let { offers ->
                if(strategy.guide==MirrorGuide.Rabbit)RabbitWorkbench.sale(offers,RabbitWorkbench.shortfall(s,strategy,p,shop))
                else sale(offers,strategy,shop)
            }
            if(chosen==null){
                if(kind=="sell")RabbitWorkbench.trace(p,shop,strategy,"saleEnd")
                return finish(s,f,p,tx,panel,now)
            }
            // The game can select a gift when opening the panel. Its selected slot
            // may not expose a selectable control. Require unique matching slot data
            // and the panel's exact current level before proceeding to the quote.
            val alreadySelected=kind=="enhance"&&panel.optInt("gift")==chosen.getInt("gift")&&
                panel.optInt("upgradeLevel",-1)==chosen.getInt("upgrade")&&
                items.count{it.optInt("gift")==chosen.getInt("gift")}==1
            if(scrollSale&&!chosen.optBoolean("selected")&&chosen.has("centerX")&&chosen.has("centerY")){
                CruiseShopScroll.reveal(s,f,tx,panel,chosen,now,sale=true)?.let{return Step(it.action)}
                if(CruisePlanRunner.button(f,chosen,"select")==null)return wait(s,tx,now,"等待出售饰品按钮")
            }
            if(kind=="enhance"&&!alreadySelected) {
                CruiseShopScroll.reveal(s,f,tx,panel,chosen,now,upgrade=true)?.let{return Step(it.action)}
                if(CruisePlanRunner.button(f,chosen,"select")==null)return wait(s,tx,now,"等待强化饰品按钮")
            }
            for(key in listOf("price","target","generation","inspectAfterRestart","saleSelectionRejected","enhancementWindow",
                "feeWindow","readbackAt","priorTouch","shopLoadingAt","refundEligible","singleGrade"))tx.remove(key)
            tx.put("gift",chosen.getInt("gift")).put("phase","selected").put("at",now).put("before",shop.getInt("cost"))
            s.remove("planNavigation")
            if(kind=="sell"&&strategy.guide==MirrorGuide.Rabbit)tx.put("saleQuote",chosen.getInt("price"))
            if(alreadySelected) {
                if(CruisePlanRunner.button(f,panel,"upgrade")==null)return Step(null)
                return send(s,f,panel,"upgrade","查看饰品确认",now)
            }
            tx.remove("salePick");tx.remove("tryAlternateSale")
            if(kind=="sell"&&chosen.optBoolean("selected")&&panel.optInt("gift")==chosen.getInt("gift"))
                return send(s,f,panel,"sell","查看饰品确认",now)
            val step=send(s,f,chosen,"select",if(kind=="enhance")"选择强化饰品" else "选择出售饰品",now)
            if(kind=="sell"&&strategy.guide==MirrorGuide.Rabbit&&step.action!=null&&p.optString("key").isNotBlank())
                tx.put("salePick",JSONObject().put("key",p.getString("key")).put("pid",f.pid)
                    .put("generation",f.generation).put("control",step.action.control.id))
            return step
        }
        // A restored selection may predate the current lock set.
        if(kind=="sell"&&(tx.optInt("gift") in strategy.protectedGifts||
                confirmation!=null&&panel.optInt("gift") in strategy.protectedGifts||
                (confirmation?.optInt("gift")?:0) in strategy.protectedGifts))
            return Step(CruisePlanRunner.stop(s,"所选饰品已锁定，未出售"))
        val selected=items.singleOrNull{it.optInt("gift")==tx.optInt("gift")}
        if(selected==null) {
            if(kind=="enhance")tx.remove("enhancementWindow")
            return wait(s,tx,now,"正在核对所选饰品")
        }
        val elapsed=CruiseWaitClock.elapsed(s,tx.optLong("at"),now)
        if(confirmation!=null) {
            if(confirmation.optInt("gift")!=tx.optInt("gift"))return Step(CruisePlanRunner.stop(s,"饰品已变化，未确认"))
            val quote=if(kind=="enhance")enhancementQuote(confirmation,selected,shop) else null
            val quotedTarget=confirmation.opt("target") as? Int
            // A discount changes the Rabbit budget for ++. Only the final, selected
            // grade's own before/after quote can authorize a payment.
            val goalLevel=if(kind=="enhance") {
                val both=when {
                    tx.optBoolean("singleGrade")->Int.MAX_VALUE
                    quote?.target==2->quote.price.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                    quote?.upgrade==0&&quote.target==1&&quote.price in 1L..99L->(quote.price*3).toInt()
                    else->CruiseShopPayment.upgradeBudget(shop.optJSONArray("inventory"),300)
                }
                enhancementLevel(strategy,selected,shop.optInt("cost",-1),p.optInt("spent"),both).also {
                    if(it==1&&quotedTarget==2)tx.put("singleGrade",true)
                }
            } else 0
            if(kind=="enhance"&&(quote==null||quote.target!=goalLevel))tx.remove("enhancementWindow")
            // A disabled confirm and a missing result amount can be the
            // actual insufficient-funds view. Never interpret it as zero cost.
            if(kind=="enhance"&&elapsed>=2500&&confirmation.has("close")&&
                (CruisePlanRunner.button(f,confirmation,"confirm")==null||quote==null)&&
                (quotedTarget==goalLevel||
                    array(confirmation.optJSONArray("levels")).none{CruisePlanRunner.button(f,it,"select")!=null})) {
                tx.put("phase","cancel").put("at",now);s.remove("planNavigation")
                return send(s,f,confirmation,"close","跳过无法报价的强化",now)
            }
            // Verify the currently displayed quote before trying a higher level. A disabled
            // higher-level button is a game decision, not a page that is still loading.
            if(quote!=null&&quote.target==quote.upgrade+1) {
                if(quote.price>Int.MAX_VALUE||!affordable(strategy,quote.price.toInt(),quote.before,p.optInt("spent"))) {
                    tx.put("phase","cancel").put("at",now);s.remove("planNavigation")
                    return send(s,f,confirmation,"close","保留预算，返回商店",now)
                }
            }
            if(kind=="enhance"&&quotedTarget!=null&&selected.has("maximum")) {
                val target=goalLevel
                if(quotedTarget!=target) {
                    val level=array(confirmation.optJSONArray("levels")).singleOrNull{it.optInt("level")==target}
                    if(level!=null&&CruisePlanRunner.button(f,level,"select")!=null)
                        return send(s,f,level,"select","设置强化等级",now)
                    val disabled=level?.let { choice -> array(f.raw.optJSONArray("controls")).singleOrNull {
                        it.optInt("id")==choice.optInt("select")&&it.has("enabled")
                    }?.let { !it.getBoolean("enabled") } }==true
                    if(disabled||elapsed>=3500) {
                        tx.put("phase","cancel").put("at",now);s.remove("planNavigation")
                        return send(s,f,confirmation,"close","跳过当前不可用的强化",now)
                    }
                    return wait(s,tx,now,"正在核对可选强化等级")
                }
            }
            val price=if(kind=="enhance") {
                if(quote==null||quote.target!=goalLevel)
                    return wait(s,tx,now,"正在核对强化等级与费用")
                quote.price.takeIf{it<=Int.MAX_VALUE}?.toInt()?:-1
            } else {
                val preview=panel.optInt("price",-1).takeIf{panel.optInt("gift")==tx.optInt("gift")}
                val value=selected.optInt("price",preview?:-1)
                val check=JSONObject(selected.toString()).put("price",value)
                val valid=if(strategy.guide==MirrorGuide.Rabbit)
                    preview==value&&value==tx.optInt("saleQuote",-1)&&
                        // The modal can disable the buttons behind it. Recheck
                        // the inventory and quotes, not their touchability.
                        RabbitWorkbench.sale(items.filter{row->row.optInt("gift")!=p.optInt("blockedSaleGift",-1)&&
                            items.count{it.optInt("gift")==row.optInt("gift")}==1}
                            .map{if(it===selected)check else it},RabbitWorkbench.shortfall(s,strategy,p,shop))===check
                    else sale(listOf(check),strategy,shop)!=null
                if(!strategy.shop.sellSpare||p.optInt("sold")>=strategy.shop.maxSales||
                    !valid||preview!=null&&preview>=0&&preview!=value||
                    shop.optInt("cost")!=tx.optInt("before",-1)) {
                    tx.put("phase","cancel").put("at",now);s.remove("planNavigation")
                    return send(s,f,confirmation,"close","出售条件有变，取消出售",now)
                }
                value
            }
            if(price<0||kind!="sell"&&!affordable(strategy,price,shop.getInt("cost"),p.optInt("spent"))) {
                tx.put("phase","cancel").put("at",now);s.remove("planNavigation")
                return send(s,f,confirmation,"close","保留预算，返回商店",now)
            }
            val button=CruisePlanRunner.button(f,confirmation,"confirm")?:return wait(s,tx,now,"等待确认按钮")
            if(!paymentReady(tx,f,confirmation,button,price,quote))
                return wait(s,tx,now,if(kind=="enhance")"核对强化报价和确认按钮" else "核对出售报价和确认按钮")
            s.remove("planNavigation")
            val action=CruisePlanRunner.send(s,f,button,if(kind=="enhance")"强化体系饰品" else "出售闲置饰品",now,"plan_shop_service")
                ?:return Step(null)
            if(kind=="enhance") {
                tx.remove("feeWindow");tx.remove("readbackAt")
                tx.put("refundEligible",CruiseShopPayment.eligible(shop,true))
            }
            tx.put("phase","sent").put("before",quote?.before?:shop.getInt("cost")).put("price",price).put("target",quote?.target?:confirmation.optInt("target"))
                .put("generation",f.generation).put("at",now)
            return Step(action)
        }
        if(panel.optInt("gift")!=tx.optInt("gift"))return wait(s,tx,now,"等待饰品选中")
        if(kind=="enhance") {
            val open=CruisePlanRunner.button(f,panel,"upgrade")
            val prior=s.optJSONObject("planNavigation")
            val blocked=open!=null&&prior!=null&&prior.optInt("id")==open.id&&
                prior.optString("scene")==f.scene&&CruiseWaitClock.elapsed(s,prior.optLong("at"),now)>=5000
            if((open==null&&elapsed>=2500||blocked)&&shop.optInt("cost")==tx.optInt("before",-1))
                return skipEnhancement(s,tx,now)
        }
        return send(s,f,panel,if(kind=="enhance")"upgrade" else "sell","查看饰品确认",now)
    }
    // A search item is shared by every personality, so its sold flag cannot
    // certify an exchange. When the popup closes, bind the receipt to the
    // same saved unit and debit. Never submit a second order to investigate.
    private fun searchResult(s:JSONObject,f:CruiseFrame,shop:JSONObject,p:JSONObject,tx:JSONObject,review:JSONObject,now:Long):Step {
        val id=tx.optInt("personality")
        val price=tx.optInt("price")
        val balance=shop.optInt("cost",-1)
        val valid=id>0&&id==review.optInt("personality")&&price>0&&price==review.optInt("price")&&
            tx.optInt("before")==review.optInt("balance")&&balance>=0&&balance.toLong()+price==tx.optInt("before").toLong()&&
            f.generation>tx.optLong("generation")&&f.elapsed>=tx.optLong("frameAt")&&
            (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:-1)<tx.optLong("frameAt")&&
            !s.has("pending")&&!shop.has("confirm")&&!present(f)&&CruisePlanRunner.data(f,SKILL).isEmpty()&&
            (shop.optBoolean("itemsVisible")&&CruiseShop.leaveMain(shop)||
                shop.opt("itemsVisible")==false&&CruiseTreatment.isReturn(shop)&&CruisePlanRunner.data(f,PERSON).isNotEmpty())
        if(!valid){
            tx.remove("debitFrame")
            return wait(s,tx,now,"等待技能搜索结果，未重复提交")
        }
        val saved=savedPool(shop,id)
        val confirmed=saved!=null&&review.optJSONArray("saved")?.toString()==tx.optJSONArray("pool")?.toString()&&
            skillReceipt(tx,JSONObject().put("skillPool",saved))
        if(!confirmed) {
            if(!tx.has("debitFrame"))tx.put("debitFrame",f.generation)
            if(f.generation<=tx.optLong("debitFrame")||CruiseWaitClock.elapsed(s,tx.optLong("at"),now)<1800)
                return wait(s,tx,now,"核对经费到账与技能变化")
            // Debit is certain, contents are not. Reserve that cost and leave this
            // visit without claiming the exchange succeeded or buying anything else.
            p.put("recoverLeaveOnly",true).put("searchDebitOnly",true)
        } else p.put("exchanged",p.optInt("exchanged")+1)
        p.put("spent",p.optInt("spent")+price)
        return finish(s,f,p,tx,null,now)
    }

    private fun sameSearch(review:JSONObject,f:CruiseFrame,shop:JSONObject)=
        review.optInt("pid")==f.pid&&review.optInt("shop")!=0&&review.optInt("shop")==shop.optInt("instance")&&
            review.optInt("stock",-1)>=0&&review.optInt("stock")==shop.optInt("refreshCount",-1)&&
            review.optInt("stars",-1)>=0&&review.optInt("stars")==shop.optInt("skillStarlightConsumed",-1)

    private fun savedPool(shop:JSONObject,personality:Int):JSONArray? =
        array(shop.optJSONArray("savedSkills")).singleOrNull { it.optInt("personality")==personality }
            ?.optJSONArray("values")?.takeIf { values -> values.length()==3&&(0..2).all { values.opt(it) is Int && values.optInt(it) in 0..99 } }

    internal fun skillReceipt(tx:JSONObject,panel:JSONObject):Boolean {
        val before=tx.optJSONArray("pool")?:return false;val after=panel.optJSONArray("skillPool")?:return false
        if(before.length()!=3||after.length()!=3)return false
        val from=tx.optInt("from")-1;val to=tx.optInt("to")-1
        if(from !in 0..2||to !in 0..2||from==to)return false
        return (0..2).all{after.optInt(it,-999)==before.optInt(it,-999)+(if(it==from)-1 else if(it==to)1 else 0)}
    }
    private fun skill(s:JSONObject,f:CruiseFrame,strategy:MirrorStrategy,p:JSONObject,shop:JSONObject,tx:JSONObject,panel:JSONObject?,now:Long):Step {
        val targets=wanted(s,strategy.shop)
        if(panel==null) {
            if(tx.optString("kind")=="skillSearch") {
                val used=p.optJSONArray("searchUsed")?:JSONArray()
                val people=CruisePlanRunner.data(f,PERSON)
                val choice=people.filter{m->!m.optBoolean("blocked")&&targets.accepts(m.optInt("personality"))&&
                    (!tx.has("personality")||tx.optInt("personality")==m.optInt("personality"))&&
                    (0 until used.length()).none{used.optInt(it)==m.optInt("personality")}&&CruisePlanRunner.button(f,m,"select")!=null}
                    .minByOrNull{targets.rank(it.optInt("personality"))}
                if(choice!=null) {
                    val identity=choice.getInt("personality")
                    // Some managers open the choice immediately. Others explicitly ask for the
                    // selected portrait first. Do not toggle a selected portrait back off.
                    if(choice.optBoolean("selected")) {
                        if(tx.optInt("personality")==identity&&shop.optBoolean("treatmentUsesConfirm")&&
                            shop.optInt("treatmentSelectedIdentity")==identity&&people.count{it.optBoolean("selected")}==1&&
                            !shop.has("confirm")&&!tx.has("selectionSent")&&shop.optBoolean("itemsVisible",true)==false&&
                            CruisePlanRunner.button(f,shop,"treatmentConfirm")!=null) {
                            tx.put("selectionSent",true)
                            return send(s,f,shop,"treatmentConfirm","确认替换技能的人格",now)
                        }
                        return wait(s,tx,now,"等待人格技能选项")
                    }
                    tx.put("personality",identity).put("portraitChosen",true)
                    return send(s,f,choice,"select","选择替换技能的人格",now)
                }
            }
            return wait(s,tx,now,"等待技能替换选项")
        }
        if(panel.optInt("personality")<=0)return wait(s,tx,now,"核对技能替换人格")
        if(tx.has("personality")&&panel.optInt("personality")!=tx.getInt("personality"))
            return Step(CruisePlanRunner.stop(s,"技能替换人格已变化，未确认"))
        if(!targets.accepts(panel.optInt("personality")))return finish(s,f,p,tx,panel,now)
        if(!panel.has("usesCost"))return wait(s,tx,now,"核对技能替换币种")
        if(!panel.optBoolean("usesCost")) {
            // Only Cost is authorized by the shop budget. Switch once, then read
            // back the currency and fresh quote before selecting or confirming.
            if(tx.has("currencySwitchAt"))return if(CruiseWaitClock.elapsed(s,tx.optLong("currencySwitchAt"),now)>6500)
                finish(s,f,p,tx,panel,now) else wait(s,tx,now,"等待切换为经费替换")
            val toggle=CruisePlanRunner.button(f,panel,"currencyToggle")
            if(toggle==null||panel.optBoolean("confirming"))return finish(s,f,p,tx,panel,now)
            return Step(CruisePlanRunner.send(s,f,toggle,"切换为经费替换",now)?.also {
                tx.put("currencySwitchAt",now)
            })
        }
        if(tx.has("currencySwitchAt")){tx.remove("currencySwitchAt");s.remove("planNavigation")}
        val balance=shop.getInt("cost")
        if(panel.has("cost")&&panel.optInt("cost",-1)!=balance)return wait(s,tx,now,"刷新技能替换余额")
        val search=tx.optString("kind")=="skillSearch"
        if(search&&(panel.optInt("cost",-1)!=balance||panel.optInt("instance")==0||
                shop.optInt("instance")==0||shop.optInt("skillStarlightConsumed",-1)<0||
                shop.optInt("refreshCount",-1)<0))
            return finish(s,f,p,tx,panel,now)
        val pool=panel.optJSONArray("skillPool")
        if(pool==null||pool.length()!=3||(0..2).any{pool.opt(it) !is Int||pool.optInt(it)<0})
            return wait(s,tx,now,"正在核对技能数量")
        val available=array(panel.optJSONArray("choices"))
        if(available.isEmpty()||!panel.has("confirming"))return wait(s,tx,now,"等待技能替换选项")
        val usable=available.filter { row->
            val from=row.optInt("from")-1
            (!search||LimbusSkillQuote.costOption(row))&&
                from in 0..2&&pool.getInt(from)>0&&row.optInt("index",-1)>=0&&
                affordable(strategy,row.optInt("price",-1),balance,p.optInt("spent"))
        }
        val choice=skillChoice(usable,strategy.shop.copy(skillExchange=strategy.shop.exchangeFor(panel.getInt("personality"))))
        val confirming=panel.optBoolean("confirming")
        if(confirming) {
            // Pin the exact review, rather than treating any selected option as consent.
            val review=tx.optJSONObject("review")
            if(tx.optString("phase")!="review"||review==null||choice==null||
                review.optInt("personality")!=panel.optInt("personality")||review.optInt("balance")!=balance||
                review.optInt("panel")!=panel.optInt("instance")||
                search&&!sameSearch(review,f,shop)||
                review.optString("pool")!=pool.toString()||panel.optInt("selected",-1)!=choice.optInt("index")||
                listOf("from","to","index","price").any{review.optInt(it,-1)!=choice.optInt(it,-2)})
                return finish(s,f,p,tx,panel,now)
        } else {
            if(tx.optString("phase")=="review")return wait(s,tx,now,"等待技能替换确认")
            if(choice==null)return finish(s,f,p,tx,panel,now)
            if(panel.optInt("selected",-1)!=choice.optInt("index")) {
                val button=CruisePlanRunner.data(f,SKILL_CHOICE).singleOrNull{
                    it.optInt("index",-1)==choice.getInt("index")&&CruisePlanRunner.button(f,it,"select")!=null}
                if(button==null)return wait(s,tx,now,"定位可用技能档位")
                tx.put("phase","select")
                return send(s,f,button,"select","选择技能替换方式",now)
            }
        }
        val button=CruisePlanRunner.button(f,panel,"confirm")?:return wait(s,tx,now,"等待技能替换确认")
        if(!confirming) {
            val review=JSONObject().put("personality",panel.getInt("personality")).put("balance",balance)
                .put("pool",pool.toString()).put("panel",panel.optInt("instance"))
            if(search) {
                review.put("pid",f.pid).put("shop",shop.getInt("instance")).put("stock",shop.getInt("refreshCount"))
                    .put("stars",shop.getInt("skillStarlightConsumed"))
                savedPool(shop,panel.getInt("personality"))?.let { review.put("saved",it) }
            }
            for(key in listOf("from","to","index","price"))review.put(key,choice.getInt(key))
            val action=CruisePlanRunner.send(s,f,button,"查看技能替换确认",now)
            if(action!=null)tx.put("phase","review").put("review",review).put("at",now)
            return Step(action)
        }
        tx.put("phase","sent").put("before",shop.getInt("cost")).put("price",choice.getInt("price"))
            .put("personality",panel.getInt("personality")).put("from",choice.getInt("from")).put("to",choice.getInt("to"))
            .put("pool",JSONArray(pool.toString())).put("frameAt",f.elapsed).put("generation",f.generation).put("at",now)
        s.remove("planNavigation")
        return Step(CruisePlanRunner.send(s,f,button,"确认技能替换",now,"plan_shop_service"))
    }
    enum class Stage { Sell, Restock, Finish }
    /** Each visit buys all selected refreshes before spending time on fusion/upgrades. */
    fun begin(s:JSONObject,f:CruiseFrame,strategy:MirrorStrategy,p:JSONObject,shop:JSONObject?,items:List<JSONObject>,now:Long,stage:Stage=Stage.Restock):Step? {
        if(present(f))return Step(CruisePlanRunner.stop(s,"商店有手动打开的面板，请先返回商店"))
        if(shop==null||!shop.has("cost"))return null
        val rules=strategy.shop
        val order=when(stage) {
            Stage.Sell->listOf("sell")
            // Skill offers rotate with the inventory. Check each stock before
            // paying for another refresh. A confirmed refresh clears only per-stock marks.
            Stage.Restock->listOf("skill","skillSearch","keywordRefresh","refresh")
            Stage.Finish->listOf("enhance")
        }
        for(kind in order) {
            val enabled=when(kind){
                "sell"->rules.sellSpare&&p.optInt("sold")<rules.maxSales&&
                    (if(strategy.guide==MirrorGuide.Rabbit)RabbitWorkbench.shortfall(s,strategy,p,shop)!=null else saleReady(strategy,shop))
                "enhance"->rules.enhance&&p.optInt("enhanced")<rules.maxEnhancements&&
                    affordable(strategy,0,shop.getInt("cost"),p.optInt("spent"))
                "skill","skillSearch"->rules.skillExchange!=SkillExchange.Off&&p.optInt("exchanged")<rules.maxExchanges
                "keywordRefresh"->strategy.system!=MirrorSystem.Any&&p.optInt(kind)<rules.keywordRefreshLimit
                else->p.optInt(kind)<rules.refreshLimit
            }
            if(!enabled||p.optBoolean(kind+"Done"))continue
            if(kind=="skillSearch") {
                val used=p.optJSONArray("searchUsed")?:JSONArray()
                if(wanted(s,rules).allUsed((0 until used.length()).map{used.optInt(it)}.toSet()))continue
            }
            val skillEntry=kind=="skill"||kind=="skillSearch"
            val entry=items.filter{it.optString("kind")==kind&&it.optBoolean("clickable")&&!it.optBoolean("sold")&&
                !p.optBoolean("skillDone_${it.optInt("instance")}")&&(CruisePlanRunner.button(f,it,"select")!=null||
                    skillEntry&&shop.has("skillViewport"))}
                .filter{kind!="skill"||wanted(s,rules).accepts(it.optInt("personality"))}
                .minByOrNull{if(kind=="skill")wanted(s,rules).rank(it.optInt("personality"))else 0}?:continue
            if(skillEntry)CruiseShopScroll.prepareSkill(s,f,p,shop,entry,now)?.let{return Step(it.action)}
            val refreshing=kind in setOf("keywordRefresh","refresh")
            if(refreshing&&(entry.opt("usesCost")!=true||entry.opt("priceVerified")==false||
                entry.opt("price") !is Int||shop.opt("cost") !is Int||shop.opt("refreshCount") !is Int||
                shop.getInt("refreshCount") !in 0 until Int.MAX_VALUE||
                !affordable(strategy,entry.getInt("price"),shop.getInt("cost"),p.optInt("spent"))))continue
            if(refreshing&&rules.freeRefreshOnly&&entry.getInt("price")!=0)continue
            if(kind=="refresh"&&strategy.guide==MirrorGuide.Rabbit&&entry.getInt("price")>0&&
                !CruiseShop.rabbitRestock(strategy,shop,p,entry.getInt("price")))continue
            val tx=JSONObject().put("kind",kind).put("phase","enter").put("entry",entry.getInt("instance")).put("at",now)
            if(kind=="skill")tx.put("personality",entry.getInt("personality"))
            if(refreshing)tx.put("phase","sent").put("price",entry.getInt("price")).put("before",shop.getInt("cost"))
                .put("refreshCount",shop.getInt("refreshCount")).put("generation",f.generation)
            if(refreshing)for(key in listOf("freeRefreshCount","freeKeywordRefreshCount"))if(shop.has(key))tx.put(key,shop.getInt(key))
            if(kind=="refresh"&&entry.getInt("price")==0&&shop.optInt("freeRefreshCount")>0) {
                tx.put("stock",CruiseShopPayment.stock(items)).put("shopInstance",shop.optInt("instance"))
            }
            if(kind=="keywordRefresh")tx.put("phase","open").put("keywordFlow",1)
            if(refreshing&&entry.getInt("price")>0) {
                tx.put("refundEligible",CruiseShopPayment.eligible(shop))
                if(tx.opt("refundEligible")!=false)tx.put("stock",CruiseShopPayment.stock(items))
            }
            val step=send(s,f,entry,"select",when(kind){"sell"->"整理闲置饰品";"enhance"->"打开饰品强化";"skill","skillSearch"->"查看技能替换";else->"刷新商店"},now,
                if(refreshing)"plan_shop_service" else "plan_navigate")
            if(step.action!=null||!refreshing)s.put("shopTransaction",tx)
            return step
        }
        return null
    }
}
