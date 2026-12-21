package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** Keep the last accepted formation until the player resolves an observed edit. */
internal object CruiseTeamChanges {
    const val SAVED = "_gameChange"
    const val RESTORE = "_gameRestoreExpected"
    const val TASK = "teamChanged"
    fun known(code:String) = (FormationCode.read(code) as? FormationRead.Known)?.formation
        ?.takeIf { it.usable }
    fun row(rows:JSONArray?,slot:Int):JSONObject? = (0 until (rows?.length() ?: 0))
        .mapNotNull { rows!!.optJSONObject(it) }.singleOrNull { it.optInt("id",-1)==slot && known(it.optString("code"))!=null }

    // The game serializes the most recent deployment, including stage-limited
    // teams. An ordered prefix of our saved lineup is not a new loadout.
    fun deploymentOnly(team:JSONObject,current:String):Boolean {
        val saved=known(savedCode(team))?:return false
        val observed=known(current)?:return false
        if(CruiseBench.variant(team,saved,observed))return true
        val actual=observed.active.sortedBy{it.order}.map{it.sinner-1}
        val explicit=CruiseSinners.order(team)
        val priority=explicit ?: saved.active.sortedBy{it.order}.map{it.sinner-1}
        // Preserve unranked game teams and unrelated manual edits. Only a
        // deliberately ordered roster can define reserves.
        if(actual.isEmpty() || actual.size>priority.size || actual!=priority.take(actual.size))return false
        if(explicit==null && priority.size!=12)return false
        return saved.members.zip(observed.members).all{(a,b)->
            a.sinner==b.sinner && a.identity==b.identity && a.egos==b.egos
        }
    }

    fun capture(config:JSONObject, old:AutomationProfile?, current:String, now:Long) {
        if(old==null)return
        if(config.has(RESTORE)) {
            if(CruiseTeamBinding.sameCode(config.optString(RESTORE),current)||
                CruiseTeamBinding.sameCode(CruiseTeams.resolve(old).optString("team_code"),current))return
            config.put(SAVED,JSONObject().put("savedTeam",CruiseTeams.resolve(old)).put("previous",config.getString(RESTORE))
                .put("current",current).put("at",now))
            config.remove(RESTORE);return
        }
        val pending=config.optJSONObject(SAVED)?.optJSONObject("savedTeam")
        if(pending!=null&&deploymentOnly(pending,current)) {
            restoreTeam(CruiseTeams.source(config,old.kind),pending)
            config.remove(SAVED)
            return
        }
        val previous=config.optString("_gameCode")
        if(known(previous)==null || CruiseTeamBinding.sameCode(previous,current))return
        // Applying this preset through BYBUS is the player's intended change.
        // Do not report that completed application as an outside edit.
        if(!config.has(SAVED)) {
            val intended=CruiseTeams.resolve(old)
            if(CruiseTeamBinding.sameCode(intended.optString("team_code"),current)||deploymentOnly(intended,current))return
        }
        val change=config.optJSONObject(SAVED) ?: JSONObject()
            .put("savedTeam",CruiseTeams.resolve(old)).put("previous",previous).put("at",now)
        if(CruiseTeamBinding.sameCode(change.optString("previous"),current))config.remove(SAVED)
        else config.put(SAVED,change.put("current",current))
    }
    fun putCode(team:JSONObject,code:String) {
        val formation=requireNotNull(known(code)){"编队尚未完整读取"}
        team.put("team_code",code).put("use_team_code",true)
        // A saved explicit order must follow the accepted game edit as well as its code.
        if(team.has("chosen_sinners")||team.has("sinner_order")) {
            val order=formation.active.sortedBy{it.order}.map{it.sinner-1}
            val updated=CruiseSinners.set(team,order)
            for(key in listOf("chosen_sinners","sinner_order","sinners_be_select"))team.put(key,updated.get(key))
        }
    }
    // A slot-only preset has no explicit code. Use its frozen pre-edit snapshot,
    // never the current code of the destination slot.
    fun savedCode(saved:JSONObject)=saved.optString("team_code").ifBlank{saved.optString("_gameCode")}

    fun restoreTeam(target:JSONObject,saved:JSONObject) {
        putCode(target,savedCode(saved))
        target.remove("_requestedCode")
        for(key in listOf("chosen_sinners","sinner_order","sinners_be_select"))
            if(saved.has(key))target.put(key,saved.get(key))else target.remove(key)
    }
    fun differences(saved:JSONObject,current:String):List<String> {
        val a=known(savedCode(saved))?:return listOf("编队内容已变更")
        val b=known(current)?:return listOf("等待读取游戏编队")
        val pairs=a.members.zip(b.members)
        return buildList {
            val identities=pairs.count{(x,y)->x.identity!=y.identity}
            val egos=pairs.sumOf{(x,y)->x.egos.zip(y.egos).count{it.first!=it.second}}
            if(identities>0)add("人格 $identities 位")
            if(egos>0)add("E.G.O $egos 项")
            if(a.active.sortedBy{it.order}.map{it.sinner}!=b.active.sortedBy{it.order}.map{it.sinner})add("出战顺序")
        }.ifEmpty { listOf("编队内容已变更") }
    }

    /** Only check on task entry / explicit resume. Ordinary formation taps belong to the task. */
    fun checkTask(state:JSONObject,frame:CruiseFrame):Boolean {
        if(state.has(TASK))return true
        if(!state.optBoolean("checkTeamChange")||state.has("pending")||state.optBoolean("prepareTeams")||CruiseLogin.present(frame))return false
        val team=state.optJSONObject("teamSnapshot")?:return false
        if(team.optBoolean("_gameCreatePending")){state.remove("checkTeamChange");return false}
        val slot=team.optInt("_gameFormationId",-1)
        if(slot !in 0..39){state.remove("checkTeamChange");return false}
        val actual=row(frame.raw.optJSONArray("formations"),slot)?:run {
            if(!state.has("teamChangeWaitAt"))state.put("teamChangeWaitAt",frame.elapsed)
            state.put("label","正在核对游戏编队")
            if(frame.elapsed-state.optLong("teamChangeWaitAt")>60_000)state.put("status","paused").put("label","游戏编队尚未读完，进度已保留")
            return true
        }
        if(state.has("teamChangeWaitAt")&&state.optString("status")=="recovering")state.put("resumeStartedAt",frame.elapsed)
        state.remove("teamChangeWaitAt")
        val code=actual.getString("code")
        if(known(team.optString("_gameCode"))==null || CruiseTeamBinding.sameCode(team.optString("_gameCode"),code) ||
            CruiseTeamBinding.sameCode(team.optString("team_code"),code)||deploymentOnly(team,code)) {
            state.remove("checkTeamChange");return false
        }
        state.put(TASK,JSONObject().put("slot",actual.getInt("id")).put("current",code)
            .put("savedTeam",JSONObject(team.toString())))
            .put("status","paused").put("label","游戏编队已变更，请选择使用或恢复")
        return true
    }
    fun chooseTask(state:JSONObject,expected:String,restore:Boolean) {
        val change=requireNotNull(state.optJSONObject(TASK)){"编队提醒已处理"}
        require(state.optString("status")=="paused"&&!state.has("pending")&&change.getString("current")==expected){"编队已变化，请重新查看"}
        val team=state.getJSONObject("teamSnapshot")
        if(!restore) {
            putCode(team,expected);team.remove("_requestedCode");state.remove("executionSession")
        }
        team.put("_gameCode",expected)
        state.remove(TASK);state.remove("teamChangePromptShown");state.remove("checkTeamChange")
        listOf("teamApplyWait","teamCodeInput","appliedTeamCode","verifiedGameSlot","teamReveal").forEach(state::remove)
        state.put("label",if(restore)"已选择恢复编队，回到游戏后继续" else "已使用游戏内编队，回到游戏后继续")
    }
}
