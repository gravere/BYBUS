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
    internal fun enhancementLevel(strategy:MirrorStrategy,item:JSONObject,balance:Int,spent:Int):Int {
        val gift=item.optInt("gift")
        val target=minOf(strategy.shop.enhancementTarget(gift),item.optInt("maximum"))
        if(strategy.guide==MirrorGuide.Rabbit&&gift in setOf(9070,9065)&&target==2&&
            item.optInt("upgrade",-1)==0&&!affordable(strategy,300,balance,spent))return 1
        return target
    }
    internal fun enhancement(items:List<JSONObject>,strategy:MirrorStrategy)=items.filter {m->
        m.optBoolean("allowed")&&m.has("upgrade")&&m.has("maximum")&&m.optInt("gift")>0&&
            m.optInt("upgrade")<minOf(m.optInt("maximum"),strategy.shop.enhancementTarget(m.optInt("gift")))&&
            (strategy.shop.enhancements.any{it.gift==m.optInt("gift")}||m.optInt("gift") in strategy.preferredGifts || m.optString("keyword") in strategy.keywords)
    }.sortedWith(compareBy<JSONObject>{m->strategy.shop.enhancements.indexOfFirst{it.gift==m.optInt("gift")}.takeIf{it>=0}?:Int.MAX_VALUE}
        .thenByDescending{it.optInt("gift") in strategy.preferredGifts}.thenByDescending{it.optInt("tier")}).firstOrNull()
    internal fun sale(items:List<JSONObject>,strategy:MirrorStrategy)=items.filter {m->
        m.optBoolean("allowed")&&m.has("price")&&m.optInt("price")>=0&&m.optInt("gift")>0&&
            strategy.fusionGoals.isEmpty()&&m.optInt("gift") !in strategy.preferredGifts&&m.optInt("gift") !in strategy.protectedGifts&&m.optInt("gift") !in strategy.purchasePriority&&
            m.has("upgrade")&&m.optInt("upgrade")==0&&m.optInt("tier") in 1..2&&(!m.has("stack")||m.optInt("stack")<=1)&&
            m.has("constraint")&&!m.optBoolean("constraint")&&m.has("hardship")&&!m.optBoolean("hardship")&&
            strategy.selectedSystems.isNotEmpty()&&m.optString("keyword") !in strategy.keywords+setOf("","None","Random")
    }.minByOrNull{it.optInt("tier")}
    private fun wanted(s:JSONObject,rule:CruiseShopOptions)=CruiseSkillSelection(s.optJSONObject("teamSnapshot"),rule)
    internal fun skillChoice(choices:List<JSONObject>,rule:CruiseShopOptions)=choices.filter {
        it.optBoolean("allowed")&&it.has("price")&&it.optInt("price")>=0&&
            rule.skillExchange.priority(it.optInt("from"),it.optInt("to"))!=Int.MAX_VALUE
    }.minWithOrNull(compareBy<JSONObject>{rule.skillExchange.priority(it.optInt("from"),it.optInt("to"))}.thenBy{it.optInt("price")})
    private fun wait(s:JSONObject,tx:JSONObject,now:Long,label:String):Step {
        if(CruiseWaitClock.expired(s,tx.optLong("at"),now))return Step(CruisePlanRunner.stop(s,"$label，进度已保留"))
        s.put("label",label);return Step(null)
    }
    private fun send(s:JSONObject,f:CruiseFrame,m:JSONObject?,key:String,label:String,now:Long,purpose:String="plan_navigate")=
        Step(CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,m,key),label,now,purpose))
    // A blocked quote is not a payment. Never retry or discard a sent
    // transaction here, even if the player has since left the panel.
    internal fun discardOnMap(s:JSONObject) {
        val tx=s.optJSONObject("shopTransaction")?:return
        if(tx.optString("kind") !in setOf("enhance","sell")||
            tx.optString("phase") !in setOf("enter","select","selected","cancel","closing")||
            s.has("pending")||CruiseShop.saleMayHaveBeenSubmitted(tx))return
        s.remove("shopTransaction")
        s.remove("planNavigation")
    }
    // Unity registers btn_ok before the scale-in animation finishes. Android's
    // delivered receipt only confirms delivery to the window, not an actual sale.
    // Re-read the seller, quote and button on a fresh, stationary frame.
    private fun saleReady(tx:JSONObject,f:CruiseFrame,modal:JSONObject,button:CruiseControl,price:Int):Boolean {
        val sample=tx.optJSONObject("saleWindow")
        val owner=modal.optInt("instance")
        if(owner==0||!button.x.isFinite()||!button.y.isFinite()||f.raw.optBoolean("truncated")) {
            tx.remove("saleWindow")
            return false
        }
        if(sample==null||sample.optInt("pid")!=f.pid||sample.optInt("owner")!=owner||
            sample.optInt("gift")!=tx.optInt("gift")||sample.optInt("price")!=price||
            sample.optInt("button")!=button.id||sample.optInt("width")!=f.width||sample.optInt("height")!=f.height||
            kotlin.math.abs(sample.optDouble("x")-button.x)>1.0||kotlin.math.abs(sample.optDouble("y")-button.y)>1.0||
            f.elapsed<sample.optLong("last")||f.elapsed-sample.optLong("last")>2000) {
            tx.put("saleWindow",JSONObject().put("pid",f.pid).put("owner",owner).put("button",button.id)
                .put("gift",tx.getInt("gift")).put("price",price).put("width",f.width).put("height",f.height)
                .put("x",button.x).put("y",button.y).put("generation",f.generation).put("first",f.elapsed).put("last",f.elapsed))
            return false
        }
        if(f.generation<=sample.optLong("generation")||f.elapsed<=sample.optLong("last"))return false
        sample.put("last",f.elapsed).put("generation",f.generation)
        return f.elapsed-sample.getLong("first")>=350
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
        return send(s,f,panel,"close","返回商店",now)
    }
    fun pending(s:JSONObject,f:CruiseFrame,strategy:MirrorStrategy,p:JSONObject,shop:JSONObject?,tx:JSONObject,now:Long):Step {
        val kind=tx.optString("kind");val phase=tx.optString("phase")
        val panel=data(f,when(kind){"enhance"->UPGRADE;"sell"->SELL;else->SKILL})
        val confirmation=data(f,if(kind=="enhance")UPGRADE_CONFIRM else SELL_CONFIRM)
        if(kind=="sell"&&phase!="sent"&&(phase!="selected"||panel==null||shop==null||
                confirmation==null||CruisePlanRunner.button(f,confirmation,"confirm")==null))
            tx.remove("saleWindow")
        if(phase=="closing") {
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
                return send(s,f,panel,"close","返回商店",now)
            return wait(s,tx,now,"等待返回商店")
        }
        if(kind.endsWith("Refresh")||kind=="refresh") {
            if(kind=="keywordRefresh"&&phase!="sent")return Step(CruiseKeywordRefresh.next(s,f,strategy,shop,tx,now))
            if(shop!=null&&f.generation>tx.optLong("generation")&&CruiseKeywordRefresh.receipt(shop,tx)&&
                (kind!="keywordRefresh"||CruisePlanRunner.data(f,CruiseKeywordRefresh.TYPE).isEmpty())) {
                p.put(kind,p.optInt(kind)+1).put("spent",p.optInt("spent")+tx.getInt("price"))
                listOf("enhanceDone","sellDone","skillSearchDone","fusionDone","searchUsed","skillScroll","productScroll").forEach(p::remove)
                p.keys().asSequence().filter{it.startsWith("skillDone_")}.toList().forEach(p::remove)
                clear(s,"商品已刷新");return Step(null)
            }
            return wait(s,tx,now,"等待刷新结果，未重复消费")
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
            if(received&&shop.getInt("cost")==expected&&fresh) {
                val counter=when(kind){"enhance"->"enhanced";"sell"->"sold";else->"exchanged"}
                p.put(counter,p.optInt(counter)+1)
                if(kind=="sell")RabbitWorkbench.trace(p,shop,strategy,"sold",tx)
                else p.put("spent",p.optInt("spent")+tx.getInt("price"))
                if(kind in setOf("skill","skillSearch"))return finish(s,f,p,tx,panel,now)
                tx.put("phase","select").put("at",now);tx.remove("gift");s.remove("planNavigation");return Step(null)
            }
            if(kind=="enhance"&&tx.optBoolean("inspectAfterRestart")&&panel==null&&confirmation==null&&
                shop.getInt("cost")==expected) {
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
            val available=items.filter{item->
                (kind!="sell"||item.optInt("gift")!=p.optInt("blockedSaleGift",-1))&&
                    (CruisePlanRunner.button(f,item,"select")!=null||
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
                else sale(offers,strategy)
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
            if(kind=="enhance"&&!alreadySelected) {
                CruiseShopScroll.reveal(s,f,tx,panel,chosen,now,upgrade=true)?.let{return Step(it.action)}
                if(CruisePlanRunner.button(f,chosen,"select")==null)return wait(s,tx,now,"等待强化饰品按钮")
            }
            for(key in listOf("price","target","generation","inspectAfterRestart","saleSelectionRejected"))tx.remove(key)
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
        if(selected==null)return wait(s,tx,now,"正在核对所选饰品")
        val elapsed=CruiseWaitClock.elapsed(s,tx.optLong("at"),now)
        if(confirmation!=null) {
            if(confirmation.optInt("gift")!=tx.optInt("gift"))return Step(CruisePlanRunner.stop(s,"饰品已变化，未确认"))
            val goalLevel=if(kind=="enhance")enhancementLevel(strategy,selected,shop.getInt("cost"),p.optInt("spent")) else 0
            // A disabled confirm and a missing result amount can be the
            // actual insufficient-funds view. Never interpret it as zero cost.
            if(kind=="enhance"&&elapsed>=2500&&confirmation.has("close")&&
                (CruisePlanRunner.button(f,confirmation,"confirm")==null||
                    !confirmation.has("afterCost")||!confirmation.has("beforeCost"))&&
                (confirmation.optInt("target")==goalLevel||
                    array(confirmation.optJSONArray("levels")).none{CruisePlanRunner.button(f,it,"select")!=null})) {
                tx.put("phase","cancel").put("at",now);s.remove("planNavigation")
                return send(s,f,confirmation,"close","跳过无法报价的强化",now)
            }
            // Verify the currently displayed quote before trying a higher level. A disabled
            // higher-level button is a game decision, not a page that is still loading.
            if(kind=="enhance"&&confirmation.has("beforeCost")&&confirmation.has("afterCost")&&
                confirmation.optInt("beforeCost")==shop.optInt("cost")&&
                confirmation.optInt("upgrade",-1)==selected.optInt("upgrade",-2)&&
                confirmation.optInt("target",-1)==selected.optInt("upgrade")+1) {
                val minimumPrice=confirmation.getInt("beforeCost")-confirmation.getInt("afterCost")
                if(minimumPrice>=0&&!affordable(strategy,minimumPrice,shop.getInt("cost"),p.optInt("spent"))) {
                    tx.put("phase","cancel").put("at",now);s.remove("planNavigation")
                    return send(s,f,confirmation,"close","保留预算，返回商店",now)
                }
            }
            if(kind=="enhance"&&confirmation.has("target")&&selected.has("maximum")) {
                val target=goalLevel
                if(confirmation.getInt("target")!=target) {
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
                if(!confirmation.has("beforeCost")||!confirmation.has("afterCost")||!confirmation.has("target")||
                    confirmation.optInt("beforeCost")!=shop.optInt("cost")||confirmation.optInt("upgrade")!=selected.optInt("upgrade")||
                    confirmation.optInt("target") !in (selected.optInt("upgrade")+1)..goalLevel)
                    return wait(s,tx,now,"正在核对强化等级与费用")
                confirmation.getInt("beforeCost")-confirmation.getInt("afterCost")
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
                    else sale(listOf(check),strategy)!=null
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
            if(kind=="sell"&&!saleReady(tx,f,confirmation,button,price))
                return wait(s,tx,now,"核对出售报价和确认按钮")
            s.remove("planNavigation")
            val action=CruisePlanRunner.send(s,f,button,if(kind=="enhance")"强化体系饰品" else "出售低阶副体系饰品",now,"plan_shop_service")
                ?:return Step(null)
            tx.put("phase","sent").put("before",shop.getInt("cost")).put("price",price).put("target",confirmation.optInt("target"))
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
        val choice=skillChoice(usable,strategy.shop)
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
                    (strategy.guide!=MirrorGuide.Rabbit||RabbitWorkbench.shortfall(s,strategy,p,shop)!=null)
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
            if(refreshing&&(!entry.optBoolean("usesCost")||!entry.has("price")||!shop.has("refreshCount")||
                !affordable(strategy,entry.getInt("price"),shop.getInt("cost"),p.optInt("spent"))))continue
            if(refreshing&&rules.freeRefreshOnly&&entry.getInt("price")!=0)continue
            if(kind=="refresh"&&strategy.guide==MirrorGuide.Rabbit&&entry.getInt("price")>0&&
                !CruiseShop.rabbitRestock(strategy,shop,p,entry.getInt("price")))continue
            val tx=JSONObject().put("kind",kind).put("phase","enter").put("entry",entry.getInt("instance")).put("at",now)
            if(kind=="skill")tx.put("personality",entry.getInt("personality"))
            if(refreshing)tx.put("phase","sent").put("price",entry.getInt("price")).put("before",shop.getInt("cost"))
                .put("refreshCount",shop.getInt("refreshCount")).put("generation",f.generation)
            if(refreshing)for(key in listOf("freeRefreshCount","freeKeywordRefreshCount"))if(shop.has(key))tx.put(key,shop.getInt(key))
            if(kind=="keywordRefresh")tx.put("phase","open").put("keywordFlow",1)
            s.put("shopTransaction",tx)
            return send(s,f,entry,"select",when(kind){"sell"->"整理副体系饰品";"enhance"->"打开饰品强化";"skill","skillSearch"->"查看技能替换";else->"刷新商店"},now,
                if(refreshing)"plan_shop_service" else "plan_navigate")
        }
        return null
    }
}
