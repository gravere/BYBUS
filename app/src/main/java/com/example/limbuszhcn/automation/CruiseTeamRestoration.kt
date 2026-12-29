package com.example.limbuszhcn.automation

import org.json.JSONObject

/** A Restore click authorizes one known slot. It never resumes the paused
 * itinerary, processes another pending import, or creates a new slot. */
internal object CruiseTeamRestoration {
    const val KEY="restoreTaskTeam"
    const val COMPLETED="已恢复编队，巡航仍暂停"

    fun request(s:JSONObject,expected:String,session:String,wall:Long,now:Long) {
        val change=requireNotNull(s.optJSONObject(CruiseTeamChanges.TASK)){"编队提醒已处理"}
        val team=s.getJSONObject("teamSnapshot")
        val slot=change.getInt("slot")
        require(!s.has(KEY)&&!s.has("teamTransfer")&&s.optJSONObject("teamApplyWait")?.optString("phase")!="confirm") {
            "上次编队操作仍在核对中"
        }
        require(slot==team.optInt("_gameFormationId",-1)&&!team.optBoolean("_gameCreatePending")){"编队位置已变化"}
        val saved=change.getJSONObject("savedTeam")
        val intended=CruiseTeamChanges.savedCode(saved)
        val frozen=JSONObject(team.toString())
        if(frozen.optString("team_code").isBlank())CruiseTeamChanges.putCode(frozen,intended)
        require(CruiseTeamBinding.sameCode(intended,frozen.optString("team_code"))){"待恢复编队已变化，请重新核对"}
        val restore=target(s.optString("profileId"),slot,expected,frozen,now)
        CruiseTeamChanges.chooseTask(s,expected,true)
        s.put("teamSnapshot",frozen.put("_gameCode",expected))
        listOf("takeoverRequested","planNavigation","navigationRetry","planWait","failureReason",
            "blockedNavigation",CruiseNotificationResume.KEY).forEach(s::remove)
        s.put(KEY,restore).put("hostSession",session).put("waitingAt",wall).put("prepareTeams",true)
            .put("status","waiting").put("label","正在打开游戏恢复编队")
    }

    fun standalone(s:JSONObject,profile:AutomationProfile,now:Long) {
        val config=profile.configuration
        val team=CruiseTeams.resolve(profile)
        val restore=target(profile.id,config.optInt("_gameFormationId",-1),
            config.optString(CruiseTeamChanges.RESTORE),team,now)
        s.put(KEY,restore).put("teamRestoreOnly",true).put("profileId",profile.id).put("teamSnapshot",team).put("label","正在打开游戏恢复编队")
    }

    private fun target(id:String,slot:Int,expected:String,team:JSONObject,now:Long):JSONObject {
        require(id.isNotBlank()&&slot in 0..39&&CruiseTeamChanges.known(expected)!=null&&
            CruiseTeamChanges.known(team.optString("team_code"))!=null){"编队尚未完整读取，请先同步"}
        return JSONObject().put("profile",id).put("slot",slot).put("expected",expected).put("at",now)
    }

    // Unity gives focus to its EditText dialog while pasting. Only a previously
    // opened, verified code editor can take over from the focused game window.
    private fun ownsEditor(s:JSONObject,f:CruiseFrame,request:JSONObject):Boolean {
        val popup=CruiseTeamApply.activeEditor(f)?:return false
        val slot=request.optInt("slot",-1)
        val tx=s.optJSONObject("teamTransfer")?:return false
        val code=tx.optJSONObject("teamSnapshot")?.optString("team_code")?.takeIf{it.isNotBlank()}?:return false
        if(s.optJSONObject("transferTeamSnapshot")?.optString("team_code")!=code||
            slot !in 0..39||tx.optInt("slot",-1)!=slot||tx.optString("profile")!=request.optString("profile")||
            s.optString("verifiedGameSlot")!="${f.pid}:$slot"||CruiseTeamSelection.selected(f)!=slot||
            f.raw.optJSONObject("battle")?.optBoolean("active")==true||
            CruisePlanRunner.data(f,"MainUI.FormationUIPanel").singleOrNull()?.optBoolean("battle",true)!=false||
            CruisePlanRunner.data(f,"MainUI.PurchaseEnkephalinModulePanel").isNotEmpty())return false
        val row=CruiseTeamChanges.row(f.raw.optJSONArray("formations"),slot)?:return false
        return CruiseTeamBinding.sameCode(request.optString("expected"),row.getString("code"))&&
            CruisePlanRunner.button(f,popup,"input")?.role=="formation_code_input"
    }

    // Embedded Unity deliberately has no Android focus. A real frame delivered
    // into the live BYBUS surface is different from the parked background reader.
    private fun embedded(f:CruiseFrame,request:JSONObject):Boolean {
        val raw=f.raw
        val rendered=raw.optLong("displayLastFrameElapsed",-1)
        return raw.opt("privateDisplay")==true && raw.optString("displayState")=="embedded" &&
            raw.optInt("pid")==f.pid && f.pid>0 && raw.optLong("displayEpoch")>0 &&
            raw.optLong("displayFrames")>0 && rendered>request.optLong("at") &&
            f.elapsed-rendered in 0..1500L && f.elapsed-raw.optLong("capturedElapsed",-1) in 0..2500L
    }

    fun ready(s:JSONObject,f:CruiseFrame):Boolean {
        val request=s.optJSONObject(KEY)?:return !s.has(KEY)
        val captured=f.raw.optLong("capturedElapsed",-1)
        return captured>request.optLong("at") && captured<=f.elapsed &&
            !f.raw.optBoolean("truncated") && !f.raw.optBoolean("displayTransition") &&
            !f.raw.optBoolean("touchActive") &&
            (if(f.raw.optBoolean("privateDisplay"))embedded(f,request)
             else f.raw.optBoolean("focused") || ownsEditor(s,f,request))
    }

    fun next(s:JSONObject,f:CruiseFrame,now:Long,store:AutomationStore):CruiseBattle.Action? {
        val request=s.getJSONObject(KEY)
        if(!ready(s,f))return CruisePlanRunner.waitOrPause(s,now,"等待游戏返回前台")
        if(s.optString("status")=="recovering")s.put("status","running")
        if(s.optString("status")!="running"||s.has("pending"))return null
        val id=request.getString("profile")
        val slot=request.getInt("slot")
        val expected=request.getString("expected")
        val profile=store.profiles().singleOrNull{it.id==id}
        val tx=s.optJSONObject("teamTransfer")
        if(profile==null||s.optString("profileId")!=id||slot !in 0..39||
            s.optJSONObject("teamSnapshot")?.optInt("_gameFormationId",-1)!=slot||
            profile.configuration.optInt("_gameFormationId",-1)!=slot||profile.configuration.optBoolean("_gameCreatePending")||
            tx!=null&&(tx.optString("profile")!=id||tx.optInt("slot",slot)!=slot))
            return CruisePlanRunner.stop(s,"编队位置已变化，未覆盖游戏编队")

        // The module sheet can cover a live lower-menu button. Only use its
        // own Cancel, never the purchase confirmation or a generic screen tap.
        if(CruisePlanRunner.data(f,"MainUI.PurchaseEnkephalinModulePanel").isNotEmpty()) {
            val cancel=f.controls.singleOrNull{it.path.contains("PurchaseEnkephalinUIPopup")&&it.path.endsWith("/[Button]Cancel")}
                ?:return CruisePlanRunner.waitOrPause(s,now,"等待关闭模块页面")
            return CruisePlanRunner.send(s,f,cancel,"关闭模块页面",now)
        }
        val scoped=profile.copy(configuration=JSONObject(profile.configuration.toString()).apply {
            put(CruiseTeamChanges.RESTORE,expected)
            remove("_pendingGameNameParts")
        })
        val row=CruiseTeamChanges.row(f.raw.optJSONArray("formations"),slot)
        if(row!=null&&!CruiseTeamBinding.sameCode(expected,row.getString("code"))&&
            !CruiseTeamBinding.sameCode(s.getJSONObject("teamSnapshot").optString("team_code"),row.getString("code"))&&
            !CruiseTeamBinding.sameCode(tx?.optJSONObject("teamSnapshot")?.optString("team_code").orEmpty(),row.getString("code"))) {
            // A second edit supersedes the prompt. Never carry approval to it.
            listOf(KEY,"prepareTeams","teamTransfer","transferTeamSnapshot","verifiedGameSlot",
                "teamApplyWait","teamCodeInput","appliedTeamCode","planNavigation","planWait").forEach(s::remove)
            if(s.optBoolean("teamSyncOnly")) {
                store.supersedeRestore(id,slot,expected,row.getString("code"))
                // A paused sync would hide the new library prompt as an unfinished job.
                s.put("status","ended").put("label","编队再次变动，请重新确认")
                return null
            }
            s.put("checkTeamChange",true)
            CruiseTeamChanges.checkTask(s,f)
            return CruisePlanRunner.stop(s,"游戏编队再次变化，未覆盖；请返回 BYBUS 重新确认")
        }
        var verified=false
        val action=CruiseTeamTransfer.next(s,f,now,listOf(scoped),
            {_,_,_->error("恢复编队不能新建编队栏")},
            {target,actual->
                check(target==id&&actual.getInt("id")==slot&&CruiseTeamBinding.sameCode(
                    s.getJSONObject("transferTeamSnapshot").getString("team_code"),actual.getString("code")))
                store.bind(target,actual,expected).also{verified=true}
            },id)
        if(!f.raw.optBoolean("focused")&&!embedded(f,request)&&action?.purpose!="plan_team_input")return null
        if(verified) {
            listOf(KEY,"prepareTeams","planWait","takeoverRequested","failureReason","checkTeamChange").forEach(s::remove)
            if(s.optBoolean("teamSyncOnly"))s.put("status","done").put("label","编队已同步到游戏")
            else s.put("status","paused").put("label",COMPLETED)
        }
        return action
    }
}
