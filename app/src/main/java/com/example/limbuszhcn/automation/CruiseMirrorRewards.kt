package com.example.limbuszhcn.automation

import org.json.JSONObject

/** A weekly bonus is an explicit per-run choice, not whatever the game last selected. */
internal object CruiseMirrorRewards {
    private const val TYPE="MainUI.MirrorDungeonRewardPopup_Season4"
    private const val RESTART="mirrorRewardReviewRestart"
    fun present(s:JSONObject,f:CruiseFrame)=s.has("mirrorRewardTx")||CruisePlanRunner.data(f,TYPE).isNotEmpty()

    /** Only the review-opening tap may be re-created; a submitted claim keeps its journal. */
    fun restartUnsubmittedReview(s:JSONObject,newPid:Int) {
        val tx=s.optJSONObject("mirrorRewardTx")?:return
        val last=s.optJSONObject("lastInput")?:return
        if(tx.optInt("pid")==newPid||tx.optString("phase")!="review"||s.has("pending")||
            last.optInt("pid")!=tx.optInt("pid")||last.optString("purpose")!="plan_mirror_review"||
            !last.optBoolean("delivered")||s.optInt("mirrorFloor",-1)<0||
            s.optInt("mirrorClearedFloor",-1)!=s.optInt("mirrorFloor"))return
        s.put(RESTART,JSONObject(tx.toString()).put("floor",s.getInt("mirrorFloor")))
        s.remove("mirrorRewardTx")
    }

    fun validRestart(s:JSONObject,f:CruiseFrame,step:AutomationStep,now:Long):Boolean {
        val old=s.optJSONObject(RESTART)?:return true
        // The lobby's empty singleton is not a server answer. Opening the dungeon
        // fetches the saved run; validate only on its typed entrance/result surface.
        val surfaces=CruisePlanRunner.data(f,"MainUI.MirrorDungeonEntranceScrollUIPanel")+
            CruisePlanRunner.data(f,"Dungeon.Mirror.MirrorDungeonUIManager")+CruisePlanRunner.data(f,TYPE)
        if(surfaces.isEmpty())return true
        val run=surfaces.firstOrNull{it.has("running")&&it.has("hard")}?:
            CruisePlanRunner.data(f,"Cruise.MirrorSave").singleOrNull()
        val resources=CruisePlanRunner.data(f,"Cruise.UserResources").singleOrNull()
        if(run==null||!run.has("floor")||!run.has("clearedFloor")||resources?.has("modules")!=true) {
            CruisePlanRunner.waitOrPause(s,now,"正在核对待领取的奖励");return false
        }
        if(!run.optBoolean("running")||!run.optBoolean("cleared")||!run.optBoolean("ended")||
            !run.has("hard")||run.getBoolean("hard")!=step.options.optBoolean("hard")||
            run.optInt("floor",-1)!=old.getInt("floor")||run.optInt("clearedFloor",-1)!=old.getInt("floor")||
            resources.getInt("modules")!=old.getInt("before")) {
            CruisePlanRunner.stop(s,"原探索或奖励余额已变化，请核对后继续");return false
        }
        return true
    }

    /** Read-only: no input actions and no claim transaction even with a valid quote. */
    fun preview(s:JSONObject,f:CruiseFrame,step:AutomationStep,now:Long):CruiseBattle.Action? {
        val panel=CruisePlanRunner.data(f,TYPE).singleOrNull()
            ?:return CruisePlanRunner.waitOrPause(s,now,"请打开游戏的结算报价页")
        val stars=panel.optLong("starlightCost",Long.MIN_VALUE)
        val modules=panel.optInt("moduleCost",-1)
        if(modules<0||stars !in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong())
            return CruisePlanRunner.waitOrPause(s,now,"读取本轮星芒和模块报价")
        val held=CruisePlanRunner.data(f,"Cruise.UserResources").singleOrNull()?.optInt("modules",-1)
        if(held==null||held<0)return CruisePlanRunner.waitOrPause(s,now,"读取模块余额")
        val checked=CruiseRewardStarlight.verify(s,f,panel,step)
        if(checked==CruiseRewardStarlight.Quote.AwaitingBalance)
            return CruisePlanRunner.waitOrPause(s,now,"刷新结算星芒余额")
        val result=if(checked==CruiseRewardStarlight.Quote.Verified&&held>=modules&&panel.optBoolean("confirmable"))
            "报价核对通过" else "报价未通过核对"
        val change=if(stars>0)"净扣 $stars 星芒" else if(stars<0)"净得 ${-stars} 星芒" else "星芒消耗 0"
        return CruisePlanRunner.stop(s,"$result：$change、$modules 模块，未领取")
    }

    fun next(s:JSONObject,f:CruiseFrame,step:AutomationStep,now:Long):CruiseBattle.Action? {
        if(!validRestart(s,f,step,now))return null
        val panels=CruisePlanRunner.data(f,TYPE)
        if(panels.size>1)return CruisePlanRunner.stop(s,"奖励页面尚未稳定，未结算")
        val panel=panels.singleOrNull()
        val tx=s.optJSONObject("mirrorRewardTx")
        if(!s.has("mirrorEarlyExit")&&CruiseAdversity.target(step.options)>s.optInt("verifiedConstraintScore"))
            return CruisePlanRunner.stop(s,"尚未核对通关制约分数，奖励已保留")
        if(tx==null&&step.options.optBoolean("saveRewards",true)) {
            CruisePlanRunner.finishStep(s,step);s.put("label","探索完成，奖励已保留");return null
        }
        if(!step.options.has("weeklyBonus"))return CruisePlanRunner.stop(s,"本轮已通关，请选择周常次数后结算")
        val wanted=step.options.optInt("weeklyBonus",-1)
        if(wanted !in 0..if(step.options.optBoolean("hard"))3 else 1)
            return CruisePlanRunner.stop(s,"每周加成设置无效，奖励已保留")
        val resources=CruisePlanRunner.data(f,"Cruise.UserResources").singleOrNull()
        if(tx!=null) {
            val run=CruisePlanRunner.data(f,"Cruise.MirrorSave").singleOrNull()
                ?:CruisePlanRunner.data(f,"MainUI.MirrorDungeonEntranceScrollUIPanel").singleOrNull()
                ?:CruisePlanRunner.data(f,"Dungeon.Mirror.MirrorDungeonUIManager").singleOrNull()
            val cost=tx.getInt("cost")
            if(tx.optInt("pid")!=f.pid) {
                if(tx.optString("phase")!="sent"||!tx.optBoolean("observed"))
                    return CruisePlanRunner.stop(s,"游戏已重启，请核对本轮奖励；不会重复领取")
                if(!CruiseStarlight.fresh(f)||run?.has("running")!=true||resources?.has("modules")!=true)
                    return CruisePlanRunner.waitOrPause(s,now,"刷新已到账的奖励")
                if(run.getBoolean("running")||tx.getInt("before")-resources.getInt("modules")!=cost)
                    return CruisePlanRunner.stop(s,"已领取奖励的余额发生变化，不会重复领取")
                // Read-only reconciliation of an already observed server result. Keep
                // phase=sent so this branch can never reopen or resubmit the claim.
                tx.put("previousPid",tx.getInt("pid")).put("pid",f.pid).put("at",now)
                for(key in listOf("clearSince","clearGeneration","clearFrameAt","starSample","starWaitAt"))tx.remove(key)
            }
            if(tx.optString("phase")=="sent"&&run?.has("running")==true&&!run.getBoolean("running")&&resources?.has("modules")==true&&
                tx.getInt("before")-resources.getInt("modules")==cost) {
                tx.put("observed",true)
            }
            val received = tx.optString("phase")=="sent" && tx.optBoolean("observed")
            // Some receipts are modal: the server balance / save models refresh only
            // after the user closes them. A delivered, same-attempt claim may dismiss
            // this exact one-button presentation without marking settlement as observed.
            val mayDismiss = received || deliveredClaim(s, f, tx)
            val notice = if(mayDismiss) CruiseMirrorRewardNotices.dismissal(f) else null
            if(notice!=null) {
                tx.remove("clearSince")
                return CruiseMirrorRewardNotices.acknowledge(s,f,notice,now)
            }
            CruiseMirrorRewardNotices.clear(s)
            if(received&&panel==null) {
                if(CruiseNotices.present(f))return CruiseNotices.next(s,f,now)
                if(f.controls.any{CruiseMirrorRewardNotices.rootSegment(it.path)!=null}) {
                    tx.remove("clearSince")
                    return CruisePlanRunner.waitOrPause(s,now,"奖励已到账，等待关闭未识别提示，不会重复领取")
                }
                // The pass-level animation is queued after the reward receipt. Keep
                // observing fresh frames before ending the task and its input service.
                if(!tx.has("clearSince"))tx.put("clearSince",now).put("clearGeneration",f.generation).put("clearFrameAt",f.elapsed)
                    .put("starSample",f.raw.optJSONObject("inventory")?.optLong("sampledAt",-1)?:-1).put("starWaitAt",now)
                if(now-tx.getLong("clearSince")<3000||f.elapsed<=tx.optLong("clearFrameAt")) {
                    s.put("label","完成奖励收尾");return null
                }
                val charged=tx.optLong("starlightCost").coerceAtLeast(0)
                val limited=CruiseSettlementConsent.hasLimit(step)&&charged>0
                if((!step.options.optBoolean("settleExisting")||limited)&&!CruiseStarlight.settleRound(s,f,tx,now))return null
                if(limited)s.put(CruiseSettlementConsent.SPENT,s.optLong(CruiseSettlementConsent.SPENT)+charged)
                s.put("modulesUsed",s.optInt("modulesUsed")+cost).put("mirrorLastCost",cost)
                s.put("weeklyBonusesUsed",s.optInt("weeklyBonusesUsed")+wanted)
                s.put("mirrorBonusRemaining",tx.optInt("remainingBonus",wanted)-wanted)
                s.put("settledObservationSpent",s.optLong("observationSpent"))
                CruiseMirrorEarnings.settle(s,tx,
                    CruisePlanRunner.data(f,"MainUI.MirrorDungeonEntranceScrollUIPanel").singleOrNull())
                s.remove("mirrorRewardTx")
                if(step.options.optBoolean("settleExisting"))CruiseExistingMirror.finish(s) else CruisePlanRunner.finishStep(s,step)
                return null
            }
            if(CruiseWaitClock.expired(s,tx.optLong("at"),now))return CruisePlanRunner.stop(s,"等待镜像迷宫结算结果，未重复领取")
            if(tx.optString("phase")=="review"&&panel!=null) {
                val receive=receiveControl(f,panel)?:reviewPopupControl(s,f,panel,tx)
                if(receive!=null) {
                    val stars=CruiseRewardStarlight.verify(s,f,panel,step)
                    if(!matches(panel,wanted,cost)||stars==CruiseRewardStarlight.Quote.Rejected||
                        panel.optLong("starlightCost",Long.MIN_VALUE)!=tx.optLong("starlightCost",0)||
                        resources?.optInt("modules",-1)!=tx.getInt("before"))
                        return CruisePlanRunner.stop(s,"结算信息已变化，未确认领取")
                    if(stars==CruiseRewardStarlight.Quote.AwaitingBalance)
                        return CruisePlanRunner.waitOrPause(s,now,"刷新结算星芒余额")
                    if(tx.has("starBefore")&&CruiseStarlight.balance(f.raw.optJSONObject("inventory"))!=tx.getInt("starBefore"))
                        return CruisePlanRunner.stop(s,"结算信息已变化，未确认领取")
                    return CruisePlanRunner.send(s,f,receive,"领取镜像迷宫奖励",now,"plan_mirror_receive")?.also {
                        CruiseMirrorEarnings.capture(tx,panel)
                        tx.put("phase","sent").put("at",now).put("claimGeneration",f.generation)
                            .put("claimTouch", f.raw.optJSONObject("lastUserInput")?.optLong("at") ?: 0L)
                    }
                }
                if(CruisePlanRunner.data(f,"MainUI.TextOkUIPopup").isNotEmpty())
                    return CruisePlanRunner.waitOrPause(s,now,"无法核对领奖确认框，奖励已保留")
            }
            s.put("label","等待镜像迷宫奖励到账");return null
        }
        if(panel==null)return CruisePlanRunner.waitOrPause(s,now,"等待镜像迷宫奖励页面")
        if(!panel.has("selectedBonus")||!panel.has("remainingBonus")||!panel.has("hard")||
            panel.getBoolean("hard")!=step.options.optBoolean("hard"))
            return CruisePlanRunner.stop(s,"无法核对周常次数，奖励已保留")
        if(panel.getInt("remainingBonus")<wanted)return if(step.options.optBoolean("repeatUntilNoReward"))CruisePlanRunner.stopRepeating(s,"每周加成次数不足，探索奖励已保留",true) else CruisePlanRunner.stop(s,"周常次数不足，奖励已保留")
        val current=panel.getInt("selectedBonus")
        if(current!=wanted) {
            val choices=CruisePlanRunner.data(f,"MirrorDungeonRewardCheckChanceButtonUI")
            val exact=choices.singleOrNull{it.has("count")&&it.getInt("count")==wanted&&it.optBoolean("clickable")}
            val target=exact?:if(wanted==0)choices.singleOrNull{it.optInt("count",-1)==current&&it.optBoolean("selected")&&it.optBoolean("clickable")}else null
            val signature="$current:$wanted"
            if(s.optString("mirrorBonusSelection")!=signature){s.put("mirrorBonusSelection",signature);s.remove("planNavigation")}
            return if(target!=null)CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,target,"select"),
                if(wanted==0)"保留每周加成" else "选择 $wanted 次周常加成",now)
            else CruisePlanRunner.stop(s,"无法选择指定周常次数，奖励已保留")
        }
        val cost=panel.optInt("moduleCost",-1)
        val stars=CruiseRewardStarlight.verify(s,f,panel,step)
        if(cost>0&&resources?.has("modules")==true&&resources.optInt("modules")<cost) {
            if(stars==CruiseRewardStarlight.Quote.Rejected)return stopUnverifiedStarlight(s,panel)
            if(panel.optInt("selectedBonus",-1)!=wanted||panel.optInt("rewardBonus",-1)!=wanted)
                return CruisePlanRunner.stop(s,"无法核对结算费用，奖励已保留")
            if(stars==CruiseRewardStarlight.Quote.AwaitingBalance)
                return CruisePlanRunner.waitOrPause(s,now,"刷新结算星芒余额")
            if(CruiseSupply.begin(s,cost,step.options,now))return CruiseSupply.next(s,f,now)
            return null
        }
        if(step.options.optBoolean("repeatUntilNoReward")&&cost>=0&&panel.has("confirmable")&&!panel.optBoolean("confirmable")&&resources?.has("modules")==true) {
            val signature="${f.pid}:$cost:$wanted:${panel.optInt("rewardBonus",-1)}:${resources.optInt("modules")}:${panel.optInt("starlightCost",-1)}"
            val old=s.optJSONObject("mirrorIneligible")
            if(old?.optString("key")!=signature)s.put("mirrorIneligible",JSONObject().put("key",signature).put("at",now).put("generation",f.generation))
            else if(now-old.optLong("at")>=5000&&f.generation>old.optLong("generation"))
                return CruisePlanRunner.stopRepeating(s,"游戏当前无法领取奖励，探索已保留",true)
            s.put("label","核对奖励是否可领取");return null
        }
        s.remove("mirrorIneligible")
        if(cost<0||!matches(panel,wanted,cost)||resources?.has("modules")!=true)
            return CruisePlanRunner.stop(s,"无法核对结算费用，奖励已保留")
        if(stars==CruiseRewardStarlight.Quote.Rejected)return stopUnverifiedStarlight(s,panel)
        if(stars==CruiseRewardStarlight.Quote.AwaitingBalance)
            return CruisePlanRunner.waitOrPause(s,now,"刷新结算星芒余额")
        val plan=AutomationPlan.parse(s.getJSONObject("plan"))
        if(cost>resources.getInt("modules")||(!step.options.optBoolean("useRemainingStock")&&cost>plan.budget.maxModules-s.optInt("modulesUsed")))
            return if(step.options.optBoolean("repeatUntilNoReward"))CruisePlanRunner.stopRepeating(s,"已达到模块上限，探索奖励已保留",true) else CruisePlanRunner.stop(s,"结算所需模块超出本次预算，奖励已保留")
        val confirm=CruisePlanRunner.button(f,panel,"confirm")?:return CruisePlanRunner.waitOrPause(s,now,"等待结算按钮")
        s.optJSONObject(RESTART)?.let {old->
            if(cost!=old.getInt("cost")||wanted!=old.getInt("bonus")||
                panel.getInt("starlightCost")!=old.optInt("starlightCost")||
                (old.has("starBefore")&&CruiseStarlight.balance(f.raw.optJSONObject("inventory"))!=old.getInt("starBefore")))
                return CruisePlanRunner.stop(s,"结算报价已变化，奖励已保留")
            s.put("previousMirrorRewardReview",old);s.remove(RESTART)
        }
        s.put("mirrorRewardTx",JSONObject().put("pid",f.pid).put("at",now).put("cost",cost)
            .put("before",resources.getInt("modules")).put("bonus",wanted).put("remainingBonus",panel.getInt("remainingBonus")).put("phase","review")
            .put("starlightCost",panel.getInt("starlightCost"))
            .put("reviewPanel",panel.optInt("instance")).put("reviewGeneration",f.generation)
            .put("reviewLastTouch",f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0L)
            .put("reviewWithoutPopup",CruisePlanRunner.data(f,"MainUI.TextOkUIPopup").isEmpty()).apply {
                if(CruiseStarlight.fresh(f))CruiseStarlight.balance(f.raw.optJSONObject("inventory"))?.let{put("starBefore",it)}
            })
        return CruisePlanRunner.send(s,f,confirm,"核对镜像迷宫结算",now,"plan_mirror_review").also {
            if(it==null)s.remove("mirrorRewardTx")
        }
    }
    internal fun deliveredClaim(s:JSONObject,f:CruiseFrame,tx:JSONObject):Boolean {
        val generation=tx.optLong("claimGeneration",-1)
        if(tx.optString("phase")!="sent"||tx.optInt("pid")!=f.pid||generation<=0||generation>=f.generation||
            (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0L)>tx.optLong("claimTouch"))return false
        val sent=s.optJSONObject("lastInput")
        if(sent!=null&&sent.optLong("generation",-1)==generation&&sent.optString("purpose")=="plan_mirror_receive"&&
            sent.optInt("pid")==f.pid&&sent.optBoolean("delivered")&&sent.optLong("at",-1)>=tx.optLong("at")&&
            f.elapsed>=sent.getLong("at"))tx.put("claimDeliveredAt",sent.getLong("at"))
        val at=tx.optLong("claimDeliveredAt",-1)
        return at>=tx.optLong("at")&&f.elapsed-at in 0..CruiseWaitClock.RESPONSE_LIMIT
    }

    internal fun receiveControl(f:CruiseFrame,panel:JSONObject):CruiseControl? {
        CruisePlanRunner.button(f,panel,"receive")?.let{return it}
        val expected=panel.optString("receiveExpectedText")
        if(expected.isBlank()||expected.length>1024)return null
        val matching=CruisePlanRunner.data(f,"MainUI.TextOkUIPopup").filter {
            it.optString("description")==expected && panel.optInt("instance")!=0 &&
                it.optInt("confirmationOwner")==panel.getInt("instance")
        }
        val popup=matching.singleOrNull()?:return null
        return CruisePlanRunner.button(f,popup,"receive")
    }
    /**
     * A freshly delivered review can be bound by its actual callback owner. Its rendered
     * description may have passed through localization after the model generated the offer.
     * If ownership is unavailable, retain the exact-text fallback. Both paths still require
     * the same review, unique live controls and the unchanged costs checked by the caller.
     */
    private fun reviewPopupControl(s:JSONObject,f:CruiseFrame,panel:JSONObject,tx:JSONObject):CruiseControl? {
        if(!reviewContext(s,f,panel,tx)||panel.optInt("remainingBonus",-1)!=tx.optInt("remainingBonus",-2))return null
        val popup=CruisePlanRunner.data(f,"MainUI.TextOkUIPopup").singleOrNull()?:return null
        val expected=panel.optString("receiveExpectedText")
        val owner=popup.optInt("confirmationOwner")
        val owned=owner!=0&&owner==panel.optInt("instance")
        if((!owned&&(owner!=0||expected.isBlank()||expected.length>1024||popup.optString("description")!=expected))||
            !popup.optBoolean("hasConfirmAction")||
            !popup.optBoolean("confirmReachable")||!popup.optBoolean("cancelReachable")||
            popup.optInt("confirm")==0||popup.optInt("cancel")==0||
            popup.optInt("receive")!=popup.optInt("confirm")||popup.optInt("confirm")==popup.optInt("cancel"))return null
        val ok=CruisePlanRunner.button(f,popup,"confirm")?:return null
        val cancel=CruisePlanRunner.button(f,popup,"cancel")?:return null
        if(!ok.path.endsWith("/[Button]Ok")||!cancel.path.endsWith("/[Button]Cancel"))return null
        val root=ok.path.substringBeforeLast('/')
        if(cancel.path.substringBeforeLast('/')!=root || !root.contains("/TextOkPopup") ||
            !(root.startsWith("[Canvas]RatioMainUI/[Rect]PopupRoot/")||root.startsWith("[Canvas]MirrorDungeonPanels/")))return null
        return ok
    }

    private fun reviewContext(s:JSONObject,f:CruiseFrame,panel:JSONObject,tx:JSONObject):Boolean {
        val sent=s.optJSONObject("lastInput")?:return false
        val at=sent.optLong("at",-1)
        val review=tx.optLong("reviewGeneration",-1)
        return tx.optString("phase")=="review"&&tx.optBoolean("reviewWithoutPopup")&&
            tx.optInt("pid")==f.pid&&tx.optInt("reviewPanel")!=0&&tx.optInt("reviewPanel")==panel.optInt("instance")&&
            review>0&&sent.optLong("generation",-2)==review&&f.generation>review&&
            sent.optInt("pid")==f.pid&&sent.optString("purpose")=="plan_mirror_review"&&sent.optBoolean("delivered")&&
            at>=tx.optLong("at")&&f.elapsed-at in 0..CruiseWaitClock.RESPONSE_LIMIT&&
            (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0L)<=tx.optLong("reviewLastTouch",0)
    }

    /** Don't let the generic popup worker cancel the review before the reward worker checks it. */
    fun reservesReviewPopup(s:JSONObject,f:CruiseFrame,popup:JSONObject):Boolean {
        val tx=s.optJSONObject("mirrorRewardTx")?:return false
        val panel=CruisePlanRunner.data(f,TYPE).singleOrNull()?:return false
        if(!reviewContext(s,f,panel,tx)||CruisePlanRunner.data(f,"MainUI.TextOkUIPopup").size!=1||
            !popup.optBoolean("hasConfirmAction")||popup.optInt("confirmationOwner")!=0)return false
        val expected=panel.optString("receiveExpectedText")
        val described=popup.optString("description")
        // A verified mismatch remains an ordinary interruption. If either read is missing,
        // wait safely in the review path instead of treating it as an unowned cancel.
        return expected.isBlank()||described.isBlank()||described==expected
    }

    private fun stopUnverifiedStarlight(s:JSONObject,panel:JSONObject):CruiseBattle.Action? {
        val cost=panel.optLong("starlightCost",0)
        return CruisePlanRunner.stop(s,if(cost in 1..Int.MAX_VALUE.toLong())
            "结算将净扣 $cost 星芒，授权不足或余额无法核对；奖励已保留"
            else "无法核对结算星芒，奖励已保留")
    }
    private fun matches(panel:JSONObject,bonus:Int,cost:Int)=panel.optBoolean("confirmable")&&
        panel.optInt("selectedBonus",-1)==bonus&&panel.optInt("rewardBonus",-1)==bonus&&
        panel.optInt("moduleCost",-1)==cost
}
