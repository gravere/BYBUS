package com.example.limbuszhcn.automation

import org.json.JSONObject

/** A delivered input is not a scene transition. A repeat is allowed only for
 * a verified zero-cost node, never for daily entry, settlement or a modal. */
internal object CruiseMirrorEntry {
    private fun signature(f:CruiseFrame,m:JSONObject):String? {
        if(m.opt("battle")!=true||m.opt("mirrorFormation")!=true||m.opt("canStart")!=true||
            m.opt("showDeck")!=false||m.optInt("stage")<=0||m.optInt("instance")==0||
            m.optInt("start")==0||m.optInt("cost",-1)!=0)return null
        val portraits=CruisePlanRunner.data(f,"MainUI.FormationPersonalityUI").filter{it.optBoolean("hasData")}
        val people=portraits.filter{it.optBoolean("selected")}.sortedBy{it.optInt("order")}
        if(people.size !in 1..12||people.size!=m.optInt("dataSelectedCount")||
            people.any{it.optInt("identity")<=0||it.opt("blocked")!=false||!it.has("order")}||
            people.map{it.optInt("order")}.distinct().size!=people.size)return null
        return listOf(f.pid,f.scene,m.getInt("instance"),m.getInt("stage"),m.getInt("start"),
            people.map{it.getInt("identity")}).joinToString("/")
    }
    fun begin(s:JSONObject,f:CruiseFrame,m:JSONObject,start:CruiseControl,now:Long):CruiseBattle.Action? {
        val action=CruisePlanRunner.send(s,f,start,"开始镜像迷宫战斗",now,"plan_battle_entry")?:return null
        s.put("expectedBattleEntry",JSONObject().put("pid",f.pid).put("at",now)
            .put("signature",signature(f,m)).put("generation",f.generation)
            .put("touch",f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0L))
        return action
    }
    fun retry(s:JSONObject,f:CruiseFrame,tx:JSONObject,now:Long):CruiseBattle.Action? {
        if(!tx.optBoolean("delivered")||!tx.has("signature")||s.has("pending")||tx.optInt("pid")!=f.pid||
            f.generation<=tx.optLong("generation")||f.raw.optBoolean("truncated")||
            f.raw.optBoolean("displayTransition")||CruisePopups.present(f)||
            f.raw.optJSONObject("battle")?.optBoolean("active")==true||
            (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0L)!=tx.optLong("touch")||
            tx.optInt("retries")>=2||CruiseWaitClock.elapsed(s,tx.optLong("retryAt",tx.getLong("at")),now)<10000L)return null
        val form=CruisePlanRunner.data(f,"MainUI.FormationUIPanel").singleOrNull()
        val start=CruisePlanRunner.button(f,form,"start")
        if(form==null||start==null||signature(f,form)!=tx.getString("signature")||!CruiseFormation.ready(s,f,form)) {
            tx.remove("seenAt");return null
        }
        if(!tx.has("seenAt")){tx.put("seenAt",now).put("seenGeneration",f.generation);return null}
        if(now-tx.getLong("seenAt")<800L||f.generation<=tx.getLong("seenGeneration"))return null
        s.remove("planNavigation")
        val action=CruisePlanRunner.send(s,f,start,"重新确认当前战斗",now,"plan_battle_entry")?:return null
        tx.remove("seenAt")
        tx.put("retryAt",now).put("generation",f.generation).put("delivered",false).put("retries",tx.optInt("retries")+1)
        return action
    }
}
