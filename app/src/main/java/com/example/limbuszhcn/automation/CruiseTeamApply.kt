package com.example.limbuszhcn.automation

import org.json.JSONObject

internal object CruiseTeamApply {
    private const val POPUP="LimbusCompany.Formation.DeckCode.FormationDeckCodeUIPopup"
    fun activeEditor(f:CruiseFrame):JSONObject? {
        if(!f.raw.optBoolean("teamCodeEditor"))return null
        return CruisePlanRunner.data(f,POPUP).singleOrNull()?.takeIf{it.optBoolean("pasting")}
    }
    // Once the editor owns focus, an input failure is not page navigation.
    // Don't use Back or re-open the popup, even if the keyboard hides the activity.
    fun editorFailure(s:JSONObject,p:JSONObject,r:JSONObject,now:Long):Boolean {
        if(p.optString("purpose")!="plan_team_input"||r.optBoolean("delivered")||
            p.optString("id").isEmpty()||p.optString("id")!=r.optString("id")||
            !r.optString("reason").startsWith("team_code_"))return false
        val input=s.optJSONObject("teamCodeInput")?:return false
        val failures=input.optInt("failures")+1
        input.put("failures",failures)
        val reason=r.optString("reason")
        if(failures<2 && reason in setOf("team_code_editor_changed","team_code_write_failed","team_code_target_mismatch")) {
            input.remove("sent")
            // The keyboard can remain in the same scene with the same field.
            // Release only this request's navigation marker after its receipt.
            if(p.optInt("control")!=0 && s.optJSONObject("planNavigation")?.optInt("id")==p.optInt("control"))
                s.remove("planNavigation")
            input.put("failedAt",r.optLong("at",now))
            s.put("label","重新核对编队输入框").put("nextActionAt",now)
        } else {
            CruisePlanRunner.stop(s,when(reason) {
                "team_code_occupied" -> "输入框已有其他内容，未覆盖编队"
                "team_code_readback_failed" -> "编队码写入不完整，未应用"
                "team_code_done_failed" -> "键盘未确认编队码，请检查输入框"
                else -> "编队码未能填入，已保留当前队伍"
            })
        }
        return true
    }

    // DeckCode's buttons exist before its opening animation stops intercepting touches.
    // A pre-DOWN rejection on our own sheet must not run Back and reopen it indefinitely.
    fun waitForPopup(s:JSONObject,f:CruiseFrame,p:JSONObject,r:JSONObject,now:Long):Boolean {
        if(r.optString("reason") !in setOf("occluded","hit_test_pending","target_not_ready") ||
            f.raw.optBoolean("truncated") || now-p.optLong("createdAt") !in 0..10_000)return false
        val input=s.optJSONObject("teamCodeInput")?:return false
        val popup=CruisePlanRunner.data(f,POPUP).singleOrNull()?:return false
        val control=CruisePlanRunner.button(f,popup,"paste")?:return false
        if(control.id!=p.optInt("control") || control.path!=p.optString("path") ||
            !input.optString("key").startsWith("${f.pid}:${popup.optInt("instance")}:"))return false
        val blocks=input.optInt("blocked")+1
        input.put("blocked",blocks)
        s.put("nextActionAt",now+when(blocks){1->240L;2->480L;else->850L})
        return true
    }
    private fun team(s:JSONObject)=s.optJSONObject("teamSnapshot")
    private fun code(s:JSONObject)=team(s)?.optString("team_code").orEmpty()
    private fun expected(s:JSONObject)=(FormationCode.read(code(s)) as? FormationRead.Known)?.formation
    private fun slotId(slot:JSONObject)=CruiseTeamSelection.id(slot)
    private fun selectedSlot(f:CruiseFrame)=CruiseTeamSelection.selected(f)
    private fun lockedMirror(f:CruiseFrame):Boolean {
        val panel=CruisePlanRunner.data(f,"MainUI.FormationUIPanel").singleOrNull()?:return false
        return panel.optBoolean("battle")&&panel.optBoolean("mirrorFormation")&&panel.has("showDeck")&&!panel.getBoolean("showDeck")&&
            CruisePlanRunner.data(f,"Dungeon.Mirror.MirrorDungeonUIManager").singleOrNull()?.optBoolean("running")==true&&
            CruisePlanRunner.data(f,"MainUI.FormationUIDeckToggle").isEmpty()
    }
    fun matches(s:JSONObject,f:CruiseFrame):Boolean {
        if(CruisePlanRunner.data(f,POPUP).isNotEmpty())return false
        val wanted=team(s)?:return false
        if(wanted.has("_gameFormationId")&&!lockedMirror(f)) {
            if(selectedSlot(f)!=wanted.optInt("_gameFormationId",-2))return false
        }
        val code=code(s)
        if(code.isEmpty()) {
            val slots=CruisePlanRunner.data(f,"MainUI.FormationUIDeckToggle")
            return slots.count{it.optBoolean("selected")}==1&&
                slots.any{slotId(it)==wanted.optInt("team_number")-1&&it.optBoolean("selected")}
        }
        if(s.has(CruiseBench.ROUND)&&!lockedMirror(f)) {
            val row=CruiseTeamChanges.row(f.raw.optJSONArray("formations"),wanted.optInt("_gameFormationId",-1))
            if(row==null||!CruiseTeamBinding.sameCode(code,row.optString("code")))return false
        }
        val formation=expected(s)?:return false
        val actual=CruisePlanRunner.data(f,"MainUI.FormationPersonalityUI").filter{it.optBoolean("hasData")}
        // A new task may be resuming an already locked expedition. Only explicitly
        // eligible supports can differ. Once a roster has been frozen, require it exactly.
        val compatible=if(wanted.has(CruiseBench.KEY)&&!s.has(CruiseBench.ROUND)&&lockedMirror(f))
            runCatching{CruiseBench.validate(wanted).toSet()}.getOrDefault(emptySet()) else emptySet()
        return formation.members.filter{it.identity>0}.all {member->
            val unit=actual.singleOrNull{
                val id=it.optInt("identity")
                id==member.identity || id in compatible && id/100==100+member.sinner
            }?:return@all false
            val egos=unit.optJSONArray("egos")
            member.egos.none{it>0}||egos!=null&&member.egos.filter{it>0}.all{wanted->(0 until egos.length()).any{egos.optInt(it)==wanted}}
        }
    }
    fun next(s:JSONObject,f:CruiseFrame,m:JSONObject,now:Long,transfer:JSONObject?=null):CruiseBattle.Action? {
        val wanted=transfer?:team(s)?:return CruisePlanRunner.stop(s,"请结束任务并选择队伍后再开始")
        if(lockedMirror(f))return CruisePlanRunner.stop(s,"镜像迷宫已锁定队伍，当前人格或 E.G.O 与所选配置不符")
        val code=wanted.optString("team_code")
        val rotating=transfer==null && s.has(CruiseBench.ROUND)
        val key="${f.pid}:${m.optInt("instance")}:${wanted.optString("profileId")}:$code"
        val waiting=s.optJSONObject("teamApplyWait")
        if(waiting!=null && waiting.optString("key")==key) {
            val elapsed=CruiseWaitClock.elapsed(s,waiting.optLong("at"),now)
            // Require a fresh observation, including captures that reuse a control generation.
            // Selection state is verified from the live formation model below.
            if(f.elapsed<=waiting.optLong("observedAt",waiting.optLong("at")) || elapsed<500) {
                s.put("label","正在核对所选队伍");return null
            }
            if(waiting.optString("phase")=="confirm") {
                if(elapsed<CruiseWaitClock.RESPONSE_LIMIT){s.put("label","等待游戏应用编队");return null}
                return CruisePlanRunner.stop(s,"所选人格或 E.G.O 尚未应用，请检查持有情况")
            }
            if(waiting.optString("phase")=="select" && selectedSlot(f)!=wanted.optInt("_gameFormationId",-2)) {
                if(elapsed<CruiseWaitClock.RESPONSE_LIMIT){s.put("label","等待游戏切换队伍");return null}
                return CruisePlanRunner.stop(s,"游戏尚未切到所选队伍，未开始战斗")
            }
            s.remove("teamApplyWait");s.remove("planNavigation")
        }
        if(wanted.has("_gameFormationId") && selectedSlot(f)!=wanted.optInt("_gameFormationId") && CruisePlanRunner.data(f,POPUP).isEmpty()) {
            val slot=CruisePlanRunner.data(f,"MainUI.FormationUIDeckToggle").singleOrNull{
                slotId(it)==wanted.optInt("_gameFormationId",-2)
            }?:return CruiseTeamSelection.reveal(s,f,wanted.optInt("_gameFormationId"),now)
            if(!slot.optBoolean("selected")) {
                val control=CruiseTeamSelection.control(f,wanted.optInt("_gameFormationId"))
                    ?:return CruiseTeamSelection.reveal(s,f,wanted.optInt("_gameFormationId"),now)
                s.remove("teamReveal")
                val action=CruisePlanRunner.send(s,f,control,"切换到所选游戏队伍",now,"plan_team_select")
                if(action!=null)s.put("teamApplyWait",JSONObject().put("key",key).put("at",now).put("observedAt",f.elapsed).put("generation",f.generation).put("phase","select"))
                return action
            }
            // A toggle can change before the panel's formation data finishes updating.
            // Never open an import dialog in that interval or overwrite the previous team.
            return CruisePlanRunner.waitOrPause(s,now,"等待游戏切换队伍")
        }
        if(code.isEmpty()) {
            val slots=CruisePlanRunner.data(f,"MainUI.FormationUIDeckToggle")
            val slot=slots.singleOrNull{slotId(it)==wanted.optInt("team_number")-1}
                ?:return CruisePlanRunner.stop(s,"游戏中没有所选队伍，请重新选择")
            val control=CruiseTeamSelection.control(f,slotId(slot))
                ?:return CruiseTeamSelection.reveal(s,f,slotId(slot),now)
            return CruisePlanRunner.send(s,f,control,"切换到第 ${wanted.optInt("team_number")} 队",now,"plan_team_select")
        }
        val popup=CruisePlanRunner.data(f,POPUP).singleOrNull()
        if(popup!=null) {
            if(wanted.has("_gameFormationId") && s.optString("verifiedGameSlot")!="${f.pid}:${wanted.optInt("_gameFormationId")}")
                return CruisePlanRunner.stop(s,"请关闭编队码窗口后继续，以核对目标队伍")
            if(popup.optString("code")!=code) {
                val inputKey="${f.pid}:${popup.optInt("instance")}:$code"
                val input=s.optJSONObject("teamCodeInput")?.takeIf{it.optString("key")==inputKey}
                    ?:JSONObject().put("key",inputKey).put("at",now).also{s.put("teamCodeInput",it)}
                if(CruiseWaitClock.elapsed(s,input.optLong("at"),now)>20_000)return CruisePlanRunner.stop(s,"编队码尚未填入，进度已保留")
                if(input.has("failedAt") && f.raw.optLong("capturedElapsed",f.elapsed)<=input.optLong("failedAt")) {
                    s.put("label","重新核对编队输入框");return null
                }
                if(popup.optBoolean("pasting")) {
                    if(input.optBoolean("sent")){s.put("label","核对编队码");return null}
                    val field=CruisePlanRunner.button(f,popup,"input")?.takeIf { it.role=="formation_code_input" }
                    if(!f.raw.optBoolean("teamCodeEditor")){
                        // A display handoff can close the Android dialog after Unity
                        // has entered paste mode. A delivered tap can still lose
                        // the race with the old IME. Retry only on a fresh, empty field.
                        val focusAt=input.optLong("refocused",input.optLong("at"))
                        val receipt=s.optJSONObject("lastInput")
                        val again=input.optInt("focusAttempts",1)<2 &&
                            receipt?.optString("purpose")=="plan_team_focus" && receipt.opt("delivered")==true &&
                            receipt.optInt("pid")==f.pid && receipt.optLong("at")>=focusAt &&
                            f.generation>receipt.optLong("generation") && f.elapsed-receipt.optLong("at")>=2400
                        if(f.raw.optBoolean("privateDisplay")&&!f.raw.optBoolean("displayTransition")&&
                            popup.opt("code")=="" && field!=null && (!input.has("refocused") || again) &&
                            f.elapsed>input.optLong("at") && now-input.optLong("at")>=1200) {
                            // The previous tap may have arrived before the editor was
                            // attached. A retry must not be suppressed by page deduplication.
                            if(again && s.optJSONObject("planNavigation")?.optInt("id")==field.id)
                                s.remove("planNavigation")
                            val action=CruisePlanRunner.send(s,f,field,"重新打开游戏编队输入框",now,"plan_team_focus")
                            if(action!=null)input.put("refocused",f.elapsed).put("focusAttempts",input.optInt("focusAttempts")+1)
                            return action
                        }
                        s.put("label",if(rotating)"正在切换星光替补" else "等待编队输入框");return null
                    }
                    if(input.has("refocused")){
                        if(f.elapsed<=input.optLong("refocused"))return null
                        if(s.optJSONObject("planNavigation")?.optInt("id")==field?.id)s.remove("planNavigation")
                    }
                    val action=CruisePlanRunner.send(s,f,field,if(rotating)"正在切换星光替补" else "填入所选编队码",now,"plan_team_input")
                    if(action!=null)input.put("sent",true)
                    return action
                }
                if(input.optInt("blocked")>3)return CruisePlanRunner.stop(s,"编队码窗口仍被遮挡，未改动队伍，请检查后继续")
                return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,popup,"paste"),"打开编队输入框",now,"plan_team_paste")
            }
            s.remove("teamCodeInput")
            if(f.raw.optBoolean("teamCodeEditor")){s.put("label","等待编队输入完成");return null}
            if(s.optString("appliedTeamCode")==code)return CruisePlanRunner.waitOrPause(s,now,"等待游戏应用编队")
            val confirm=CruisePlanRunner.button(f,popup,"confirm")?:return CruisePlanRunner.waitOrPause(s,now,"等待编队确认")
            s.put("appliedTeamCode",code);s.remove("planNavigation")
            s.put("teamApplyWait",JSONObject().put("key",key).put("at",now).put("observedAt",f.elapsed).put("generation",f.generation).put("phase","confirm")
                .put("rosterAt",f.raw.optLong("formationsAt")))
            return CruisePlanRunner.send(s,f,confirm,"应用所选队伍",now,"plan_team_confirm")
        }
        val rows=f.raw.optJSONArray("formations")
        val bound=(0 until (rows?.length()?:0)).mapNotNull{rows!!.optJSONObject(it)}
            .singleOrNull{it.optInt("id",-1)==wanted.optInt("_gameFormationId",-2)}
        if(rotating&&bound==null)return CruisePlanRunner.waitOrPause(s,now,"正在核对星光替补所在的编队")
        if(bound!=null&&CruiseTeamBinding.sameCode(code,bound.optString("code")))
            return CruisePlanRunner.waitOrPause(s,now,"编队已应用，等待角色信息加载")
        if(s.optString("appliedTeamCode")==code)return CruisePlanRunner.stop(s,"未核对到所选人格与 E.G.O，请检查持有情况后继续")
        val import=CruisePlanRunner.button(f,m,"deckCode") ?: run {
            // The panel and its controls arrive separately on a cold open. Only a
            // positively editable deck may wait; never infer editability from a missing button.
            if(m.opt("showDeck")==true && m.opt("battle")==false)
                return CruisePlanRunner.waitOrPause(s,now,"等待编队码按钮就绪")
            return CruisePlanRunner.stop(s,"当前页面无法确认编队可编辑，未覆盖队伍")
        }
        if(wanted.has("_gameFormationId"))s.put("verifiedGameSlot","${f.pid}:${wanted.optInt("_gameFormationId")}")
        return CruisePlanRunner.send(s,f,import,if(rotating)"更新游戏编队中的星光替补" else "打开编队导入",now)
    }
}
