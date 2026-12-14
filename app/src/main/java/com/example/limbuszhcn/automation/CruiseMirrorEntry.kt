package com.example.limbuszhcn.automation

import org.json.JSONObject

/** A delivered input is not a scene transition. A repeat is allowed only for
 * a verified zero-cost node, never for daily entry, settlement or a modal. */
internal object CruiseMirrorEntry {
    private const val KEY="expectedBattleEntry"
    private const val MAX_RETRIES=2

    private fun freeStage(m:JSONObject):Int? = m.optInt("stage").takeIf {
        it>0 && m.opt("cost") is Number && m.optDouble("cost")==0.0 && !m.has("dailyKind") &&
            m.opt("battle")==true && m.opt("mirrorFormation")==true && m.opt("showDeck")==false
    }

    fun begin(s:JSONObject,f:CruiseFrame,m:JSONObject,start:CruiseControl,now:Long):CruiseBattle.Action? {
        val action=CruisePlanRunner.send(s,f,start,"开始镜像迷宫战斗",now,"plan_battle_entry")?:return null
        val tx=JSONObject().put("pid",f.pid).put("at",now).put("generation",f.generation)
        freeStage(m)?.let { stage->
            tx.put("freeStage",stage).put("formationId",m.optInt("formationId",-1))
            // Re-forming after a rejected start must not create a fresh retry budget.
            s.optJSONObject("entryRepair")?.takeIf { it.optInt("stage")==stage && it.optInt("pid")==f.pid }
                ?.let{tx.put("retries",it.optInt("retries"))}
        }
        s.put(KEY,tx)
        return action
    }

    private fun current(s:JSONObject,f:CruiseFrame,tx:JSONObject):JSONObject? {
        if(s.has("pending")||s.has("planTransaction")||tx.optInt("pid")!=f.pid||
            f.generation<=tx.optLong("generation")||f.raw.optBoolean("truncated")||
            f.raw.optBoolean("displayTransition")||CruisePopups.present(f)||
            f.raw.optJSONObject("battle")?.let{it.optBoolean("active")||it.optInt("egoAnimation")!=0}==true)
            return null
        val form=CruisePlanRunner.data(f,"MainUI.FormationUIPanel").singleOrNull()?:return null
        val stage=freeStage(form)?:return null
        // A previous build only recorded the cost proof in its complete signature.
        val original=tx.optInt("freeStage").takeIf{it>0} ?: tx.optString("signature")
            .split('/').takeIf{it.size==6 && it.first()==f.pid.toString()}?.get(3)?.toIntOrNull()
        if(stage!=original||form.optInt("instance")==0||form.optInt("start")==0||
            !form.has("canStart")||tx.optInt("formationId",-1)!=-1&&tx.optInt("formationId")!=form.optInt("formationId",-1)||
            !CruiseTeamApply.matches(s,f))return null
        return form
    }

    fun resume(s:JSONObject,f:CruiseFrame,now:Long) {
        val tx=s.optJSONObject(KEY)?:return
        if(current(s,f,tx)==null)return
        // An explicit Continue is a new observation window, never a replay.
        s.remove("entryRepair")
        tx.remove("seen");tx.remove("retryAt")
        tx.put("at",now).put("retries",0).put("generation",f.generation).put("recheck",true)
    }

    fun retry(s:JSONObject,f:CruiseFrame,tx:JSONObject,now:Long):CruiseBattle.Action? {
        if((!tx.optBoolean("delivered")&&!tx.optBoolean("recheck"))||tx.optInt("retries")>=MAX_RETRIES||
            CruiseWaitClock.elapsed(s,tx.optLong("retryAt",tx.getLong("at")),now)<if(tx.optBoolean("recheck"))1200L else 10000L)return null
        val form=current(s,f,tx)
        if(form==null){tx.remove("seen");return null}
        val items=CruisePlanRunner.data(f,"MainUI.FormationPersonalityUI").filter{it.optBoolean("hasData")}
        if(items.size!=12 || items.mapNotNull{CruiseSinners.index(it.optInt("identity"))}.distinct().size!=12||
            items.any{it.opt("selected") !is Boolean||it.opt("blocked") !is Boolean}||
            CruiseFormation.verifiedCount(form,items)!=form.optInt("dataSelectedCount",-1)) {
            tx.remove("seen");return null
        }
        val start=CruisePlanRunner.button(f,form,"start")
        val key=listOf(f.scene,form.optInt("instance"),form.optInt("start"),form.optBoolean("canStart"),start!=null,
            form.optInt("maximum"),form.optInt("activeMaximum"),f.raw.optJSONObject("lastUserInput")?.optLong("at"),
            items.sortedBy{it.optInt("identity")}.map{listOf(it.optInt("identity"),it.optBoolean("blocked"),
                it.optBoolean("selected"),it.optInt("order"))}).joinToString("/")
        if(tx.optString("seen")!=key || now-tx.optLong("seenAt")>5000L) {
            tx.put("seen",key).put("seenAt",now).put("seenGeneration",f.generation)
            return null
        }
        if(now-tx.getLong("seenAt")<800L||f.generation<=tx.getLong("seenGeneration"))return null
        val count=tx.optInt("retries")+1
        if(!CruiseFormation.ready(s,f,form)) {
            // Return control to ordered selection. Blocked members, opt-in reserves
            // and deliberate single deployments use exactly the ordinary policy.
            s.put("entryRepair",JSONObject().put("stage",form.getInt("stage")).put("pid",f.pid).put("retries",count))
            for(k in listOf(KEY,"planNavigation","planWait","formationRefresh"))s.remove(k)
            s.put("label","重新核对可出战队员")
            return null
        }
        if(start==null)return null
        s.remove("planNavigation")
        val action=CruisePlanRunner.send(s,f,start,"重新确认当前战斗",now,"plan_battle_entry")?:return null
        tx.remove("seen");tx.remove("recheck")
        tx.put("retryAt",now).put("generation",f.generation).put("delivered",false).put("retries",count)
        return action
    }
}
