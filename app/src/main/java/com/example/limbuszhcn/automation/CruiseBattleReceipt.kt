package com.example.limbuszhcn.automation

import org.json.JSONObject

/** DOWN may start a turn before scene loading cancels the rest of the gesture. */
internal object CruiseBattleReceipt {
    const val KEY="battleStartCheck"

    fun begin(s:JSONObject,f:CruiseFrame,r:JSONObject,now:Long):Boolean {
        val p=s.optJSONObject("pending")?:return false
        if(p.optString("purpose")!="start"||r.optString("id")!=p.optString("id")||
            r.optBoolean("delivered")||!r.optBoolean("attempted")||
            r.optString("reason") !in setOf("touch_cancelled","game_frames_stalled")||
            p.optInt("battleController")==0||!p.has("battleRound")||!sameContext(p,f)||
            now-p.optLong("createdAt") !in 0..10_000)return false
        s.put(KEY,JSONObject(p.toString()).put("checkedAt",now).put("receiptAt",r.optLong("at")))
            .put("label","正在核对回合状态")
        return true // Receipt remains cancelled; no operation is replayed or counted yet.
    }

    fun next(s:JSONObject,f:CruiseFrame,now:Long) {
        val p=s.optJSONObject(KEY)?:return
        fun pause() {s.put("status","paused").put("label","回合启动结果尚未确认，已暂停")}
        if(!sameContext(p,f)){pause();return}
        val fresh=f.generation>p.optLong("generation")&&f.elapsed>=p.optLong("receiptAt")&&!f.raw.optBoolean("truncated")
        if(fresh) {
            val b=f.raw.optJSONObject("battle")
            val active=b?.optBoolean("active")==true
            val sameBattle=active&&b!!.optInt("controllerId")==p.optInt("battleController")&&b.optBoolean("turnKnown")
            val nextRound=sameBattle&&b!!.optInt("round")>p.optInt("battleRound")
            val ended=!active&&f.controls.any {
                it.path.startsWith("Map Canvas/MirrorDungeonFloorUI_ScrollRect/")&&it.path.contains("MirrorDungeonNodeUI")||
                    it.path.contains("[UIPanel]BattleResultUIPanel")
            }
            val animating=sameBattle&&b!!.optInt("round")==p.optInt("battleRound")&&
                f.controls.none{it.role in setOf("battle_start","battle_winrate","battle_damage")}&&f.controls.none{it.path.contains("Popup(Clone)")}
            if(!animating){p.remove("transitionGeneration");p.remove("transitionAt")}
            else if(!p.has("transitionGeneration"))p.put("transitionGeneration",f.generation).put("transitionAt",now)
            val confirmedAnimation=animating&&f.generation>p.optLong("transitionGeneration")&&now-p.optLong("transitionAt")>=500
            if(nextRound||ended||confirmedAnimation) {
                s.put("battleStartEvidence",JSONObject().put("input",p.optString("id"))
                    .put("pid",f.pid).put("generation",f.generation)
                    .put("result",if(ended)"battle_ended" else if(nextRound)"next_round" else "battle_animation"))
                s.put("turns",s.optInt("turns")+1).put("selected",false).put("battlePhase","ready")
                    .put("phaseSince",now).put("label","回合状态已确认")
                CruiseDefense.transitioned(s)
                CruiseEgo.transitioned(s)
                s.remove(KEY)
                return
            }
        }
        if(CruiseWaitClock.elapsed(s,p.optLong("checkedAt"),now)>8000)pause() else s.put("label","正在核对回合状态")
    }

    private fun sameContext(p:JSONObject,f:CruiseFrame)=f.pid==p.optInt("pid")&&
        f.raw.optLong("displayEpoch")==p.optLong("displayEpoch")&&
        (f.raw.optBoolean("focused")||f.raw.optBoolean("privateDisplay"))&&
        !f.raw.optBoolean("touchActive")&&!f.raw.optBoolean("displayTransition")&&
        (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0)<p.optLong("createdAt")
}
