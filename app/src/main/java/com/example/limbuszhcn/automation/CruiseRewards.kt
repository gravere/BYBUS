package com.example.limbuszhcn.automation

import org.json.JSONObject

internal object CruiseRewards {
    private const val MAIL_PANEL="MainUI.MailUIPopup"

    private fun mailPanel(f:CruiseFrame):JSONObject? {
        val panels=CruisePlanRunner.data(f,MAIL_PANEL)
        return panels.singleOrNull() ?: panels.singleOrNull{CruisePlanRunner.button(f,it,"close")!=null}
    }

    internal fun ownsMailClose(f:CruiseFrame,c:CruiseControl)=
        mailPanel(f)?.let{CruisePlanRunner.button(f,it,"close")}==c

    private fun lobbyEntry(f:CruiseFrame,mail:Boolean)=f.controls.singleOrNull {
        if(mail) it.path.endsWith("/[Button]Mail")||it.path.endsWith("/Button_Mail")
        else it.path.contains("Prefab_MainLobbyBannerUI")&&it.path.endsWith("/[Script]FirstBanner")
    }

    // A selected Lobby tab is deliberately not a navigation target. Resume only
    // the matching job from the same unique entry used by normal execution.
    fun needsLobby(job:AutomationJob?)=job==AutomationJob.ClaimMail||
        job==AutomationJob.ClaimMissions||job==AutomationJob.ClaimPass

    fun atLobby(f:CruiseFrame,job:AutomationJob?):Boolean =
        needsLobby(job) &&
            CruiseEntranceTargets.selected(f,"Lobby") && lobbyEntry(f,job==AutomationJob.ClaimMail)!=null

    fun next(s:JSONObject,f:CruiseFrame,step:AutomationStep,now:Long):CruiseBattle.Action? {
        val mail=step.job==AutomationJob.ClaimMail
        val panel=if(mail)mailPanel(f) else CruisePlanRunner.data(f,"MainUI.BattlePassUIPopup").singleOrNull()
        val acquired=CruiseMirrorRewardNotices.dismissal(f) ?: when {
            panel==null || !s.optBoolean("claimSent") || s.has("pending")->null
            !mail->CruiseMirrorRewardNotices.passDismissal(f,panel)
            mailProof(s,f,panel)!=null->CruiseMirrorRewardNotices.receiptOver(f,panel,"mailRoot")
            else->null
        }
        if(acquired!=null&&s.optBoolean("claimSent")) {
            s.put("claimObserved",true)
            return CruiseMirrorRewardNotices.acknowledge(s,f,acquired,now,"确认已领取奖励")
        }
        if(s.optBoolean("claimSent") && f.models("ElementListUIPopup").isNotEmpty())
            return CruisePlanRunner.waitOrPause(s,now,"等待奖励确认按钮可用")
        CruiseMirrorRewardNotices.clear(s)
        if(panel!=null) {
            if(!mail) {
                val section=if(step.job==AutomationJob.ClaimPass)"pass" else "missions"
                if(!panel.has(section+"Visible"))return CruisePlanRunner.stop(s,"无法确认奖励页面，未领取")
                if(!panel.optBoolean(section+"Visible"))
                    return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,panel,section),"打开${step.job.title}",now)
                if(step.job==AutomationJob.ClaimMissions)return missions(s,f,step,panel,now)
            }
            val claim=CruisePlanRunner.button(f,panel,"claim")
            if(mail) {
                // Native only emits the typed empty-mailbox text when its TMP component
                // is visible. An unavailable claim button alone could mean loading,
                // an obscured panel, or a transition after a sent action.
                val empty=panel.optString("empty").isNotBlank()
                if(s.optBoolean("claimSent") && !s.optBoolean("claimObserved")) {
                    val proof=mailProof(s,f,panel)
                    if(proof!=null && empty && claim==null && panel.opt("closeReachable")==true &&
                        CruisePlanRunner.button(f,panel,"close")!=null && f.models(MAIL_PANEL).size==1 &&
                        !f.raw.optBoolean("truncated") && !f.raw.optBoolean("displayTransition") &&
                        !f.raw.optBoolean("touchActive") && !CruisePopups.present(f)) {
                        if(!proof.has("emptySince"))proof.put("emptySince",f.elapsed)
                        if(f.elapsed-proof.getLong("emptySince")>=900)s.put("claimObserved",true)
                    } else s.optJSONObject("mailClaim")?.remove("emptySince")
                }
                if(empty||(claim==null&&s.optBoolean("claimObserved"))) {
                    if(s.optBoolean("claimSent")&&!s.optBoolean("claimObserved"))
                        return CruisePlanRunner.waitOrPause(s,now,"等待邮件领取回执")
                    val claimed=s.optBoolean("claimObserved")
                    CruisePlanRunner.finishStep(s,step)
                    s.put("label",if(claimed)"邮件已领取" else "已跳过空邮箱")
                    return null
                }
                if(claim==null)return CruisePlanRunner.waitOrPause(s,now,
                    if(s.optBoolean("claimSent"))"等待邮件领取回执" else "等待邮箱确认可领取状态")
            }
            if(!mail) {
                if(panel.optBoolean("waitingExtraReward"))
                    return CruisePlanRunner.waitOrPause(s,now,"等待通行证额外奖励显示")
                if(s.optBoolean("claimSent")) {
                    // A claim-all button can remain enabled after the item sheet
                    // closes. Never use it as an invitation to repeat a claim.
                    if(s.optBoolean("claimObserved") || passConsumed(s,f,panel)) {
                        CruisePlanRunner.finishStep(s,step)
                        return null
                    }
                    return CruisePlanRunner.waitOrPause(s,now,"等待通行证领取结果")
                }
                if(claim==null && panel.optBoolean("claimEnabled"))
                    return CruisePlanRunner.waitOrPause(s,now,"等待通行证领取按钮可用")
            }
            if(claim!=null) {
                if(s.optBoolean("claimSent"))return CruisePlanRunner.waitOrPause(s,now,"等待领取结果")
                val action=CruisePlanRunner.send(s,f,claim,step.job.title,now,"plan_reward") ?: return null
                s.put("claimSent",true)
                if(mail && panel.optInt("instance")!=0)
                    s.put("mailClaim",JSONObject().put("pid",f.pid).put("panel",panel.getInt("instance"))
                        .put("button",claim.id).put("sentFrame",f.elapsed))
                if(!mail && panel.optBoolean("claimEnabled") && panel.optInt("instance")!=0)
                    s.put("passClaim",JSONObject().put("pid",f.pid).put("panel",panel.getInt("instance"))
                        .put("button",claim.id).put("sentFrame",f.elapsed))
                return action
            }
            if(s.optBoolean("claimSent")&&!s.optBoolean("claimObserved"))
                return CruisePlanRunner.waitOrPause(s,now,"等待领取结果")
            CruisePlanRunner.finishStep(s,step);return null
        }
        // Multiple visible pooled instances without a unique reachable Close
        // are not proof that the mailbox is absent or should be dismissed.
        if(mail&&CruisePlanRunner.data(f,MAIL_PANEL).isNotEmpty())
            return CruisePlanRunner.waitOrPause(s,now,"等待邮箱前台页面就绪")
        val entry=lobbyEntry(f,mail)
        return if(entry!=null)CruisePlanRunner.send(s,f,entry,"打开${if(mail)"邮件" else "通行证"}",now)
            else CruisePlanRunner.goHome(s,f,now)
    }

    // Empty text alone cannot acknowledge mail. Tie it to the exact claim
    // and mailbox on a subsequent capture from the same game process.
    private fun mailProof(s:JSONObject,f:CruiseFrame,panel:JSONObject):JSONObject? {
        val proof=s.optJSONObject("mailClaim")?:return null
        val last=s.optJSONObject("lastInput")?:return null
        return proof.takeIf{!s.has("pending") && f.pid==it.optInt("pid") &&
            panel.optInt("instance")==it.optInt("panel") && panel.optInt("claim")==it.optInt("button") &&
            f.elapsed>it.optLong("sentFrame") && last.opt("delivered")==true &&
            last.optString("purpose")=="plan_reward" && last.optInt("pid")==f.pid &&
            last.optLong("at") in it.optLong("sentFrame")..f.elapsed}
    }

    // Some pass levels post no item sheet. Require an enabled -> disabled
    // transition of the very same button after delivery, on two fresh frames.
    private fun passConsumed(s:JSONObject,f:CruiseFrame,panel:JSONObject):Boolean {
        val proof=s.optJSONObject("passClaim") ?: return false
        if(s.has("pending") || f.pid!=proof.optInt("pid") || panel.optInt("instance")!=proof.optInt("panel") ||
            panel.optInt("claim")!=proof.optInt("button") || f.elapsed<=proof.optLong("sentFrame") ||
            f.raw.optBoolean("truncated") || panel.opt("claimEnabled")!=false ||
            panel.opt("waitingExtraReward")!=false || panel.optBoolean("usingReceiveAll") ||
            f.controls.any { it.id==proof.optInt("button") || it.path.startsWith(CruiseMirrorRewardNotices.POPUP_ROOT) &&
                !it.path.removePrefix(CruiseMirrorRewardNotices.POPUP_ROOT).substringBefore('/').contains("BattlePassUIPopup") }) {
            proof.remove("disabledSince")
            return false
        }
        if(!proof.has("disabledSince"))proof.put("disabledSince",f.elapsed)
        return f.elapsed-proof.getLong("disabledSince")>=900
    }

    private fun missions(s:JSONObject,f:CruiseFrame,step:AutomationStep,panel:JSONObject,now:Long):CruiseBattle.Action? {
        val tabs=listOf("daily","weekly","season")
        val tab=tabs.getOrNull(s.optInt("rewardTab"))
        if(tab==null) {CruisePlanRunner.finishStep(s,step);return null}
        if(!panel.optString("missionTab").equals(tab,true))
            return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,panel,tab),"检查${when(tab){"daily"->"日常";"weekly"->"周常";else->"赛季"}}任务",now)
        val items=CruisePlanRunner.data(f,"MainUI.BattlePassUIMissionSlot")
        if(items.isEmpty()||items.any{!it.has("ready")||!it.has("claimed")||!it.has("mission")})
            return CruisePlanRunner.stop(s,"任务奖励数据未识别，未领取")
        val pending=s.optInt("rewardMission",-1)
        if(pending>=0) {
            val changed=items.singleOrNull{it.optInt("mission")==pending}
            if(changed?.optBoolean("claimed")==true) {
                s.remove("rewardMission");s.remove("planNavigation");s.remove("claimSent");s.remove("claimObserved")
            } else return CruisePlanRunner.waitOrPause(s,now,"等待任务奖励到账")
        }
        val ready=items.filter{it.optBoolean("ready")&&!it.optBoolean("claimed")}
        val visible=ready.firstOrNull{CruisePlanRunner.button(f,it,"claim")!=null}
        if(visible!=null) {
            s.put("rewardMission",visible.getInt("mission")).put("claimSent",true)
            return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,visible,"claim"),"领取任务奖励",now,"plan_reward")
        }
        if(ready.isNotEmpty()) {
            // Scroll from a known mission card, never a fixed screen coordinate.
            val anchor=items.mapNotNull{CruisePlanRunner.button(f,it,"claim")}.maxByOrNull{it.y}
                ?:return CruisePlanRunner.stop(s,"未找到可滚动的任务列表")
            val viewport=items.mapNotNull{m->CruisePlanRunner.button(f,m,"claim")?.let{m.optInt("mission")}}.sorted().joinToString(",")
            if(s.optString("rewardViewport")!=viewport) {s.put("rewardViewport",viewport);s.remove("planNavigation")}
            return CruisePlanRunner.send(s,f,anchor,"查看下一页任务",now,"plan_scroll_missions")?.copy(dragY=-.30)
        }
        s.put("rewardTab",s.optInt("rewardTab")+1);s.remove("planNavigation");s.remove("rewardViewport")
        return null
    }
}
