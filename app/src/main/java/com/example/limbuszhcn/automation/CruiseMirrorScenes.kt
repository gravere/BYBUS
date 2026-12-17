package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Decisions use the visible event's typed state; game handlers are never invoked. */
internal object CruiseMirrorScenes {
    fun giftNoticePresent(f:CruiseFrame)=CruisePlanRunner.data(f,"MainUI.EgoGiftPopup").isNotEmpty()
    fun giftNotice(s:JSONObject,f:CruiseFrame,now:Long):CruiseBattle.Action? {
        val models=CruisePlanRunner.data(f,"MainUI.EgoGiftPopup")
        val popup=models.filter{it.optBoolean("closeReachable")}.singleOrNull()
            ?:models.singleOrNull()?.takeIf{!it.has("closeReachable")||it.optBoolean("closeReachable")}
            ?:return CruisePlanRunner.waitOrPause(s,now,"等待饰品提示就绪")
        if(!popup.has("acquired")||!popup.has("index"))
            return CruisePlanRunner.waitOrPause(s,now,"等待饰品提示就绪")
        if(!popup.getBoolean("acquired"))
            return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,popup,"close"),"关闭饰品详情",now,"plan_notice")

        s.optJSONObject("observationTx")?.let{if(it.optInt("pid")==f.pid)it.put("acquired",true)}
        val signature="${f.pid}:${popup.optInt("instance")}:${popup.getInt("index")}:${popup.optString("name")}"
        val previous=s.optJSONObject("giftNoticeState")
        if(previous?.optString("signature")!=signature) {
            s.put("giftNoticeState",JSONObject().put("signature",signature).put("at",now).put("frameAt",f.elapsed).put("generation",f.generation))
            s.remove("planWait");s.remove("planNavigation");s.remove("giftNotices");return null
        }
        if(f.elapsed<=previous.optLong("frameAt",previous.optLong("at"))&&f.generation<=previous.optLong("generation")||!CruisePacing.settled(f,previous.optLong("generation"),previous.optLong("at"),now))return null
        val sent=previous.optLong("sentAt")
        if(sent!=0L&&(now-sent<8000||f.elapsed<=previous.optLong("sentFrameAt")&&f.generation<=previous.optLong("sentGeneration")))return null
        if(previous.optInt("attempts")>=3)return CruisePlanRunner.stop(s,"同一饰品提示连续三次未关闭，已暂停")
        val button=CruisePlanRunner.button(f,popup,"close")
            ?:return CruisePlanRunner.waitOrPause(s,now,"等待饰品提示确认按钮")
        // Only retire navigation for our own previous tap. The service's normal
        // pending-input and generation gates still apply to sends from this scene.
        val navigation=s.optJSONObject("planNavigation")
        if(sent!=0L&&navigation?.optLong("at")==sent&&navigation.optInt("id")==button.id)
            s.remove("planNavigation")
        val action=CruisePlanRunner.send(s,f,button,"确认获得饰品",now,"plan_notice")
        if(action!=null)previous.put("attempts",previous.optInt("attempts")+1)
            .put("sentAt",now).put("sentFrameAt",f.elapsed).put("sentGeneration",f.generation)
        return action
    }
    fun startingGiftKeywordClose(f:CruiseFrame):CruiseControl? {
        // Only the native, typed keyword popup can expose this EventTrigger role.
        // The service still requires a fresh first-hit probe on the trigger itself.
        val triggers=f.controls.filter{it.role=="mirror_gift_keyword_dismiss"}
        if(triggers.isNotEmpty())return triggers.singleOrNull()
        val controls=f.raw.optJSONArray("controls")?:return null
        val reachable=(0 until controls.length()).mapNotNull(controls::optJSONObject)
            .filter{it.optBoolean("navigationReachable")}.map{it.optInt("id")}.toSet()
        return f.controls.singleOrNull { control ->
            control.id in reachable && CruiseNavigation.closePath(control.path) &&
                control.path.substringBeforeLast('/').split('/').any { name ->
                    name.contains("Keyword",true) &&
                        listOf("Popup","ToolTip","Description").any{ name.contains(it,true) }
                }
        }
    }

    fun eventPresent(f:CruiseFrame)=CruisePlanRunner.data(f,"ChoiceEvent.ChoiceEventController").any{it.optBoolean("active")}

    fun event(s:JSONObject,f:CruiseFrame,now:Long,eventChoices:List<CruisePackEventChoice> = emptyList()):CruiseBattle.Action? {
        val controllers=CruisePlanRunner.data(f,"ChoiceEvent.ChoiceEventController").filter{it.optBoolean("active")}
        val controller=controllers.singleOrNull()?:return CruisePlanRunner.waitOrPause(s,now,"等待事件画面就绪")
        if(CruisePlanRunner.data(f,"TutorialUIManager").any{it.optBoolean("blocksEvent")})
            return CruisePlanRunner.waitOrPause(s,now,"等待事件引导结束")
        val choices=CruisePlanRunner.data(f,"ActionChoiceButton")
        val people=CruisePlanRunner.data(f,"ChoiceEvent.PersonalityChoiceButton")
        val confirms=CruisePlanRunner.data(f,"ChoiceEvent.ChoiceConfirmButton").filter{it.optBoolean("opened")}
            .mapNotNull{CruisePlanRunner.button(f,it,"confirm")}.distinctBy{it.id}
        val skip=skipControl(f,controller)
        val root=controller.optJSONArray("root")?.let { p->(0 until p.length()).joinToString("/"){p.optString(it)} }.orEmpty()
        val resultSections=CruisePlanRunner.data(f,"ChoiceEvent.ResultSectionUI")
        val section=resultSections.singleOrNull()
        val resultText=dialogue(f,controller,"event_result_dialogue")
        val resultPhase=controller.optBoolean("resultVisible")||resultText!=null
        val options=choices.filter{CruisePlanRunner.button(f,it,"select")!=null}.sortedBy{it.optInt("index")}
        val judging=!resultPhase && controller.optString("eventType")=="COIN_EVENT" &&
            controller.optBoolean("judgementVisible") && options.isEmpty()
        // A branch receipt only owns its option confirmation. A later roll on
        // the same event id belongs to the judgement controller.
        val restricted=!judging && CruisePackEventChoices.restricted(eventChoices,controller)
        val packChoiceTx=CruisePackEventChoices.current(s,f,controller)
        fun waitForConfiguredChoice():CruiseBattle.Action? {
            s.put("label","等待核对卡包指定事件选项")
            return if(CruiseWaitClock.expired(s,packChoiceTx?.optLong("at",now)?:s.optLong("eventSince",now),now))
                CruisePlanRunner.stop(s,"无法核对卡包指定事件选项，未替选，进度已保留") else null
        }
        val signature=controller.optInt("event").toString()+":"+controller.optInt("mirrorPack")+":"+
            choices.joinToString("|"){it.optInt("index",-1).toString()+":"+it.optInt("select")+":"+it.optString("text")}+
            ":"+controller.optInt("instance")+":"+controller.optString("eventType")+":"+controller.optBoolean("judgementVisible")+
            ":"+controller.optBoolean("canSelectPersonality")+":"+people.joinToString(","){
                it.optInt("select").toString()+"."+it.optBoolean("selected")+"."+it.optBoolean("blocked",true)
            }+
            ":"+controller.optInt("selectedPeople",-1)+":"+controller.optBoolean("judgementReady")+
            ":"+controller.optBoolean("participantsVisible")+
            ":"+confirms.joinToString(","){it.id.toString()}+
            ":"+controller.optBoolean("resultVisible")+":"+section?.opt("blocked")+":"+(skip?.id?:0)+
            ":"+f.controls.filter{it.role in setOf("event_continue","event_dialogue","event_result_dialogue")}.joinToString("|"){it.id.toString()+it.role+it.labels.joinToString()}
        if(s.optString("eventState")!=signature) {
            s.put("eventState",signature).put("eventSince",now).put("eventGeneration",f.generation).put("eventFrameAt",f.elapsed)
            s.remove("planWait")
            s.remove("planNavigation");return null
        }
        if(f.elapsed<=s.optLong("eventFrameAt",s.optLong("eventSince"))&&f.generation<=s.optLong("eventGeneration")||!CruisePacing.settled(f,s.optLong("eventGeneration"),s.optLong("eventSince"),now))return null
        f.controls.singleOrNull{it.role=="event_continue"}?.let {
            return CruisePlanRunner.send(s,f,it,"继续事件结果",now)
        }
        if(resultPhase) {
            if(resultSections.size>1 || section?.optBoolean("blocked",true)==true)
                return CruisePlanRunner.waitOrPause(s,now,"等待事件结果显示")
            // An empty result has no dialogue surface. Require a live, unblocked result,
            // an opened confirm and ownership by this controller even in that case.
            val confirm=confirms.singleOrNull()?.takeIf {
                root.isNotBlank() && it.path.startsWith("$root/") && section?.opt("blocked")==false
            }
            if(confirm!=null)return CruisePlanRunner.send(s,f,confirm,"继续事件结果",now)
            if(resultText==null)return CruisePlanRunner.waitOrPause(s,now,"等待事件结果就绪")
            if(skip!=null)return CruisePlanRunner.send(s,f,skip,"跳过结果说明",now)
            return advanceText(s,f,resultText,section,"继续判定结果说明",now)
        }
        if(restricted && confirms.isNotEmpty()) {
            val confirm=confirms.singleOrNull()
            if(confirm!=null && CruisePackEventChoices.canConfirm(packChoiceTx,f,confirm,controller))
                return CruisePlanRunner.send(s,f,confirm,"确认卡包指定事件选项",now,CruisePackEventChoices.CONFIRM)
                    ?.also { packChoiceTx!!.put("phase","confirm").put("confirmId",confirm.id)
                        .put("confirmGeneration",f.generation).put("confirmPath",confirm.path) }
            return waitForConfiguredChoice()
        }
        if(restricted && packChoiceTx!=null && packChoiceTx.optString("phase")!="retry") {
            if(options.isEmpty() && packChoiceTx.optString("phase") in setOf("selected","confirmed") &&
                f.generation>packChoiceTx.optLong("generation") && f.elapsed>packChoiceTx.optLong("elapsed")) {
                dialogue(f,controller)?.let { return advanceText(s,f,it,
                    CruisePlanRunner.data(f,"ChoiceEvent.ChoiceSectionUI").singleOrNull(),"继续事件说明",now) }
                if(skip!=null)return CruisePlanRunner.send(s,f,skip,"跳过事件说明",now)
            }
            return waitForConfiguredChoice()
        }
        val available=options.mapNotNull { row -> CruisePlanRunner.button(f,row,"select")?.let { row to it } }
        when(val override=CruisePackEventChoices.resolve(eventChoices,controller,available)) {
            is CruisePackEventChoices.Decision.Select -> {
                if(packChoiceTx!=null && !CruisePackEventChoices.sameRetry(packChoiceTx,f,override.control))
                    return waitForConfiguredChoice()
                return CruisePlanRunner.send(s,f,override.control,"选择卡包指定事件选项",now,CruisePackEventChoices.SELECT)
                    ?.also { CruisePackEventChoices.markSelection(s,f,controller,override.control,now) }
            }
            CruisePackEventChoices.Decision.Unavailable -> return waitForConfiguredChoice()
            CruisePackEventChoices.Decision.Default -> Unit
        }
        // Player overrides win. Guide choices require a matching visible event and complete options.
        if(options.isNotEmpty()) {
            val guide=MirrorGuide.active(s)?.takeIf{choices.size==available.size}
            val button=CruisePackEventChoices.fallback(controller,available,guide)
                ?:return CruisePlanRunner.waitOrPause(s,now,"等待当前事件的可读选项")
            if(guide!=null) s.put("guideChoice",JSONObject().put("event",controller.optInt("event"))
                .put("pack",controller.optInt("mirrorPack")).put("floor",s.optInt("mirrorFloor",-1))
                .put("index",available.singleOrNull{it.second.id==button.id}?.first?.optInt("index")))
            return CruisePlanRunner.send(s,f,button,if(guide==null)"选择首个可读事件选项" else "选择速刷事件选项",now)
        }
        // Portraits remain alive and clickable during dialogue. They are not judgement choices then.
        if(judging) {
            if(controller.optBoolean("judgementReady") && controller.optInt("selectedPeople")>0 && confirms.size==1)
                return CruisePlanRunner.send(s,f,confirms.single(),"开始事件判定",now)
            val selectable=people.filter{controller.optBoolean("canSelectPersonality")&&it.has("success")&&it.has("selected")&&!it.optBoolean("blocked",true)&&!it.optBoolean("selected")}
                .filter{it.optDouble("success").isFinite()&&CruisePlanRunner.button(f,it,"select")!=null}
            selectable.maxByOrNull{it.getDouble("success")}?.let {
                return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,it,"select"),"选择判定成功率最高的罪人",now)
            }
            if(people.none{CruisePlanRunner.button(f,it,"select")!=null} &&
                controller.has("participantsVisible") && !controller.getBoolean("participantsVisible")) {
                // Battle events may expose only their bound Skip control while the
                // narrative scroll box has no tappable surface. Skip does not depend
                // on a separately captured dialogue rectangle.
                if(skip!=null)return CruisePlanRunner.send(s,f,skip,"跳过事件说明",now)
                dialogue(f,controller)?.let { return advanceText(s,f,it,
                    CruisePlanRunner.data(f,"ChoiceEvent.ChoiceSectionUI").singleOrNull(),"展开事件判定",now) }
            }
            s.put("label","等待事件判定就绪")
            return if(now-s.optLong("eventSince",now)>CruiseWaitClock.RESPONSE_LIMIT)CruisePlanRunner.stop(s,"判定选项尚未就绪，进度已保留") else null
        }
        if(confirms.size==1)return CruisePlanRunner.send(s,f,confirms.single(),"继续事件",now)
        if(options.isEmpty()&&skip!=null)return CruisePlanRunner.send(s,f,skip,"跳过事件说明",now)
        dialogue(f,controller)?.let {
            return advanceText(s,f,it,CruisePlanRunner.data(f,"ChoiceEvent.ChoiceSectionUI").singleOrNull(),"继续事件说明",now)
        }
        s.put("label","等待事件继续")
        return if(now-s.optLong("eventSince",now)>CruiseWaitClock.RESPONSE_LIMIT)CruisePlanRunner.stop(s,"事件暂时无法继续，进度已保留") else null
    }

    // Successive pages can reuse the exact same button, path and label.
    // Only a typed narrative surface is repeatable. Never re-arm a choice or confirm.
    private fun advanceText(s:JSONObject,f:CruiseFrame,button:CruiseControl,section:JSONObject?,
                            label:String,now:Long):CruiseBattle.Action? {
        val boxes=listOf("scenario","judgement","result").mapNotNull { section?.optJSONObject(it) }
            .filter { it.optBoolean("visible") && it.optBoolean("textVisible",true) }
        if(boxes.any{it.optBoolean("blocked")})return CruisePlanRunner.waitOrPause(s,now,"等待事件文字显示")
        val page=boxes.joinToString("/") {
            val text=it.optString("text")
            text.length.toString()+"."+text.hashCode()
        }
        val last=s.optJSONObject("planNavigation")
        val touch=f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0L
        var repeats=0
        if(last!=null && last.optString("scene")==f.scene && last.optInt("id")==button.id &&
            last.optString("dialogue")==button.role && last.optInt("pid")==f.pid &&
            !s.has("pending") && !f.raw.optBoolean("touchActive") && !f.raw.optBoolean("displayTransition") &&
            f.generation>last.optLong("generation") && f.elapsed>last.optLong("elapsed") &&
            touch==last.optLong("touch") && boxes.isNotEmpty() && boxes.all{it.opt("blocked")==false}) {
            val changed=page!=last.optString("page")
            repeats=if(changed)0 else last.optInt("repeats")+1
            if(repeats<=2 && now-last.optLong("at") >= (if(changed)350L else 1600L)) s.remove("planNavigation")
        }
        return CruisePlanRunner.send(s,f,button,label,now)?.also {
            s.getJSONObject("planNavigation").put("dialogue",button.role).put("page",page).put("repeats",repeats)
                .put("generation",f.generation).put("elapsed",f.elapsed).put("touch",touch).put("pid",f.pid)
        }
    }

    private fun skipControl(f:CruiseFrame,controller:JSONObject):CruiseControl? {
        val root=controller.optJSONArray("root")?.let { p -> (0 until p.length()).joinToString("/"){p.optString(it)} }.orEmpty()
        if(root.isBlank())return null
        return CruisePlanRunner.data(f,"ChoiceEvent.ChoiceSectionUI").mapNotNull{CruisePlanRunner.button(f,it,"skip")}
                .filter{it.path.startsWith("$root/")}.singleOrNull()
                ?:f.controls.singleOrNull{it.path=="$root/active/[Script]SkipButton/[Button]ButtonPanel"}
    }

    private fun dialogue(f:CruiseFrame,controller:JSONObject,role:String="event_dialogue"):CruiseControl? {
        if(CruisePlanRunner.data(f,"TutorialUIManager").any{it.optBoolean("blocksEvent")})return null
        val root=controller.optJSONArray("root")?.let {p->(0 until p.length()).joinToString("/"){p.optString(it)}}.orEmpty()
        if(root.isBlank())return null
        return f.controls.filter{it.role==role&&it.path.startsWith("$root/")}.singleOrNull()
    }

    fun floorRewardPresent(f:CruiseFrame)=CruisePlanRunner.data(f,"MainUI.SelectEgoGiftWithEnemyBuffPanel").isNotEmpty()
    fun floorReward(s:JSONObject,f:CruiseFrame,now:Long,strategy:MirrorStrategy=MirrorStrategy()):CruiseBattle.Action? {
        val panel=CruisePlanRunner.data(f,"MainUI.SelectEgoGiftWithEnemyBuffPanel").singleOrNull()
            ?:return CruisePlanRunner.stop(s,"层间奖励页面尚未稳定")
        val count=Regex("(\\d{1,2})\\s*/\\s*(\\d{1,2})").matchEntire(panel.optString("countText").replace(Regex("<[^>]+>"),"").trim())
            ?:return CruisePlanRunner.stop(s,"无法核对层间奖励数量")
        val selected=count.groupValues[1].toInt();val maximum=count.groupValues[2].toInt()
        val items=CruisePlanRunner.data(f,"MainUI.SelectEgoGiftWithEnemyBuffScrollViewItem")
        if(maximum !in 1..12||selected !in 0..maximum||items.size !in maximum..16||
            items.any{!it.has("selected")||!it.has("enemyLevels")||it.optInt("enemyLevels") !in 0..100}||
            items.count{it.optBoolean("selected")}!=selected)
            return CruisePlanRunner.waitOrPause(s,now,"等待层间奖励选择状态")
        if(selected==maximum)return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,panel,"confirm"),"确认层间奖励",now)
        val item=items.filter{!it.optBoolean("selected")&&CruisePlanRunner.button(f,it,"select")!=null}
            .sortedWith(CruiseEnemyBuffRisk.rewardOrder(strategy)).firstOrNull()
        item?.let {s.put("floorRewardChoice",JSONObject().put("floor",s.optInt("mirrorFloor",-1)).put("gift",it.optInt("gift")).put("tier",it.optInt("tier"))
            .put("enemyBuff",it.optInt("enemyBuff")).put("enemyLevels",it.optInt("enemyLevels"))
            .put("risk",org.json.JSONArray(CruiseEnemyBuffRisk.risk(it))))}
        return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,item,"select"),"选择层间饰品 · $selected/$maximum",now)
    }
    fun rewardPresent(f:CruiseFrame)=CruisePlanRunner.data(f,"MirrorDungeonBattleRewardPopup").isNotEmpty()
    fun reward(s:JSONObject,f:CruiseFrame,now:Long):CruiseBattle.Action? {
        val panel=CruisePlanRunner.data(f,"MirrorDungeonBattleRewardPopup").singleOrNull()
            ?:return CruisePlanRunner.stop(s,"战斗奖励页面尚未稳定")
        if(!panel.has("selectedCount")||!panel.has("maximum"))return CruisePlanRunner.stop(s,"无法核对战斗奖励数量")
        if(panel.getInt("selectedCount")>=panel.getInt("maximum"))
            return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,panel,"confirm"),"确认局内奖励",now)
        val items=CruisePlanRunner.data(f,"MirrorDungeonBattleRewardCardUI")
        if(items.any{!it.has("selected")})return CruisePlanRunner.stop(s,"无法核对奖励选择状态")
        val team=s.optJSONObject("teamSnapshot")?:JSONObject()
        val types=panel.optJSONArray("rewardTypes")
        if(team.optBoolean("reward_cards")&&(types==null||items.any{CruiseTeamChoices.rewardRank(types.optString(it.optInt("index",-1)),team.optInt("reward_cards_select"))==99}))
            return CruisePlanRunner.stop(s,"未能核对奖励类别，未改变选择")
        val guide=MirrorGuide.active(s)
        val floor=s.optInt("mirrorFloor",-1)+1
        val preference=team.optInt("reward_cards_select")
        val supply=if(team.optBoolean("reward_cards"))CruiseTeamChoices.hollowSupply(panel,guide,floor,preference) else null
        val card=items.filter{!it.optBoolean("selected")&&CruisePlanRunner.button(f,it,"select")!=null}
            .minWithOrNull(compareBy<JSONObject>{
                val index=it.optInt("index",-1)
                when {
                    !team.optBoolean("reward_cards") -> 0
                    // Keep guaranteed early crafting material. Near the Knight
                    // a second cast takes precedence over further stockpiling.
                    supply?.index==index -> if(floor>=3)-1 else 1
                    else -> 2*CruiseTeamChoices.guideRank(types!!.optString(index),preference,guide,floor)
                }
            }.thenBy{it.optInt("index")})
        if(card!=null&&guide!=null&&types!=null&&team.optBoolean("reward_cards")){
            val index=card.optInt("index")
            s.put("guideReward",JSONObject().put("floor",floor).put("index",index)
                .put("kind",types.optString(index)).put("selected",panel.optInt("selectedCount")).apply {
                    supply?.let {
                        put("supplyIndex",it.index).put("kinds",it.kinds).put("gain",it.gain)
                        put("azure",it.stock[0]).put("indigo",it.stock[1]).put("violet",it.stock[2])
                    }
                })
        }
        return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,card,"select"),"选择局内奖励",now)
    }
}
