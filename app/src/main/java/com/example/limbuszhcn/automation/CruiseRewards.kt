package com.example.limbuszhcn.automation

import org.json.JSONObject

internal object CruiseRewards {
    fun next(s:JSONObject,f:CruiseFrame,step:AutomationStep,now:Long):CruiseBattle.Action? {
        val mail=step.job==AutomationJob.ClaimMail
        val panel=CruisePlanRunner.data(f,if(mail)"MainUI.MailUIPopup" else "MainUI.BattlePassUIPopup").singleOrNull()
        val acquired=f.controls.filter {
            // The current reward sheet is ElementListPopup, not ElementListUIPopup.
            // Match its observed hierarchy, never another popup's generic OK button.
            it.path == "[Canvas]RatioMainUI/[Rect]PopupRoot/ElementListPopup(Clone)/MainPanel/Button_TypeA_Ok" ||
                (it.path.split('/').any { part -> part == "ElementListUIPopup" || part == "ElementListUIPopup(Clone)" } &&
                    listOf("/[Button]Confirm","/btn_confirm","/Button_Confirm","/[Button]OK").any(it.path::endsWith))
        }.singleOrNull()
        if(acquired!=null&&s.optBoolean("claimSent")) {
            s.put("claimObserved",true)
            return CruisePlanRunner.send(s,f,acquired,"确认已领取奖励",now)
        }
        if(panel!=null) {
            if(!mail) {
                val section=if(step.job==AutomationJob.ClaimPass)"pass" else "missions"
                if(!panel.has(section+"Visible"))return CruisePlanRunner.stop(s,"无法确认奖励页面，未领取")
                if(!panel.optBoolean(section+"Visible"))
                    return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,panel,section),"打开${step.job.title}",now)
                if(step.job==AutomationJob.ClaimMissions)return missions(s,f,step,panel,now)
            }
            val claim=CruisePlanRunner.button(f,panel,"claim")
            if(claim!=null) {
                if(s.optBoolean("claimSent"))return CruisePlanRunner.waitOrPause(s,now,"等待领取结果")
                s.put("claimSent",true)
                return CruisePlanRunner.send(s,f,claim,step.job.title,now,"plan_reward")
            }
            if(s.optBoolean("claimSent")&&!s.optBoolean("claimObserved"))
                return CruisePlanRunner.waitOrPause(s,now,"等待领取结果")
            CruisePlanRunner.finishStep(s,step);return null
        }
        val entry=f.controls.filter{if(mail)it.path.endsWith("/[Button]Mail")||it.path.endsWith("/Button_Mail")
            else it.path.contains("Prefab_MainLobbyBannerUI")&&it.path.endsWith("/[Script]FirstBanner")}.singleOrNull()
        return if(entry!=null)CruisePlanRunner.send(s,f,entry,"打开${if(mail)"邮件" else "通行证"}",now)
            else CruisePlanRunner.goHome(s,f,now)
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
