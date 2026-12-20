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
        s.put(KEY,JSONObject(p.toString()).put("checkedAt",now).put("receiptAt",r.optLong("at")).put("reason",r.optString("reason")))
            .put("label","正在核对回合状态")
        return true // Receipt remains cancelled; no operation is replayed or counted yet.
    }

    fun next(s:JSONObject,f:CruiseFrame,now:Long):CruiseBattle.Action? {
        val p=s.optJSONObject(KEY)?:return null
        fun pause() {s.put("status","paused").put("label","回合启动结果尚未确认，已暂停")}
        if(!sameContext(p,f)){pause();return null}
        val mixed=p.has("selectionChain")
        val captured=f.raw.optLong("capturedElapsed",f.elapsed)
        val fresh=f.generation>p.optLong("generation")&&f.elapsed>=p.optLong("receiptAt")&&!f.raw.optBoolean("truncated")&&
            (!mixed||captured>p.optLong("receiptAt")&&now-captured in 0..1500)
        if(fresh) {
            val b=f.raw.optJSONObject("battle")
            val active=b?.optBoolean("active")==true
            val sameBattle=active&&b!!.optInt("controllerId")==p.optInt("battleController")&&b.optBoolean("turnKnown")
            val nextRound=sameBattle&&b!!.optInt("round")>p.optInt("battleRound")
            val mixedTransition=if(mixed)CruiseMixedStart.transition(f,p.optInt("battleController"),p.optInt("battleRound")) else null
            val ended=if(mixed)mixedTransition=="battle_ended" else !active&&f.controls.any {
                it.path.startsWith("Map Canvas/MirrorDungeonFloorUI_ScrollRect/")&&it.path.contains("MirrorDungeonNodeUI")||
                    it.path.contains("[UIPanel]BattleResultUIPanel")
            }
            val drawAt=f.raw.optLong("displayLastFrameElapsed")
            val draws=f.raw.optLong("displayFrames")
            val liveDraw=!f.raw.optBoolean("privateDisplay")||draws>0&&drawAt>p.optLong("receiptAt")&&now-drawAt in 0..1500
            val animating=if(mixed)mixedTransition=="battle_animation"&&liveDraw else
                sameBattle&&b!!.optInt("round")==p.optInt("battleRound")&&
                    f.controls.none{it.role in setOf("battle_start","battle_winrate","battle_damage")}&&f.controls.none{it.path.contains("Popup(Clone)")}
            val sample=if(mixed)captured else now
            if(!animating){p.remove("transitionGeneration");p.remove("transitionAt")}
            else if(!p.has("transitionGeneration")||mixed&&(sample-p.optLong("transitionAt")>1600||
                    p.optLong("transitionEpoch")!=f.raw.optLong("displayEpoch"))) {
                p.put("transitionGeneration",f.generation).put("transitionAt",sample)
                    .put("transitionEpoch",f.raw.optLong("displayEpoch")).put("transitionDraws",draws)
            }
            val confirmedAnimation=animating&&f.generation>p.optLong("transitionGeneration")&&sample-p.optLong("transitionAt")>=500&&
                (!mixed||!f.raw.optBoolean("privateDisplay")||draws>p.optLong("transitionDraws")&&drawAt>p.optLong("transitionAt"))
            if(nextRound||ended||confirmedAnimation) {
                s.put("battleStartEvidence",JSONObject().put("input",p.optString("id"))
                    .put("pid",f.pid).put("generation",f.generation)
                    .put("result",if(ended)"battle_ended" else if(nextRound)"next_round" else "battle_animation"))
                s.put("turns",s.optInt("turns")+if(p.optBoolean("guardStartRetry"))0 else 1).put("selected",false).put("battlePhase","ready")
                    .put("phaseSince",now).put("label","回合状态已确认")
                CruiseDefense.transitioned(s)
                CruiseEgo.transitioned(s);SmartBattle.clear(s)
                s.remove(KEY)
                return null
            }
            if (p.optString("reason") == "game_frames_stalled") {
                retryReadyRound(s, p, f, sameBattle && b!!.optInt("round") == p.optInt("battleRound"), now)?.let { return it }
            }
        }
        val recoveredFrameWindow = if (p.optString("reason") == "game_frames_stalled") 35_000L else 8_000L
        if(CruiseWaitClock.elapsed(s,p.optLong("checkedAt"),now)>recoveredFrameWindow)pause()
        else s.put("label","正在核对回合状态")
        return null
    }

    /** A delivered Start can be swallowed by the final card transition. Re-plan
     * once only if the game is still showing precisely that linked hand. */
    fun linkedStart(s:JSONObject,f:CruiseFrame,now:Long,changed:Boolean):CruiseBattle.Action? {
        val check=s.optJSONObject(CruiseBattleWait.KEY)?:return null
        val p=check.optJSONObject("linkedStart")?:return null
        fun discard():CruiseBattle.Action? {check.remove("linkedStart");return null}
        val b=f.raw.optJSONObject("battle")?:return discard()
        if(changed||!sameContext(p,f)||f.raw.optBoolean("truncated")||!b.optBoolean("turnKnown")||
            p.optInt("battleController")==0||p.optInt("battleController")!=b.optInt("controllerId")||
            p.optInt("battleRound",-1)!=b.optInt("round")||s.has("egoIntent")||
            b.optJSONObject("ego")?.optBoolean("open")==true||
            f.controls.any{it.path.contains("Popup(Clone)")||it.role=="battle_description"})return discard()
        val sameHand=if(p.has("selectionChain")) SmartBattle.canSubmit(s,b)&&
            com.lody.virtual.client.automation.LimbusBattleStartEvidence.mixedChain(b)==p.optString("selectionChain")
            else OrdinaryGuard.startKey(s,b)==p.optString("guardChain")
        if(!sameHand)return discard()
        val start=CruiseNavigation.battleControl(f,s.optString("policy","winrate"),true)
            ?.takeIf{it.id==p.optInt("control")&&it.path==p.optString("path")}?:return discard()
        val key=listOf(f.pid,p.optInt("battleController"),p.optInt("battleRound")).joinToString(":")
        if(s.optString("battleStartReplannedRound")==key)return discard()
        val sample=f.raw.optLong("capturedElapsed",f.elapsed)
        if(f.generation<=check.optLong("generation")||sample<=check.optLong("after")||
            now-sample !in 0..1500||now-check.optLong("after")>8000)return null
        val draws=f.raw.optLong("displayFrames")
        if(f.raw.optBoolean("privateDisplay")&&(draws<=p.optLong("draws")||
            f.raw.optLong("displayLastFrameElapsed")<=p.optLong("last",check.optLong("after"))))return null
        if(sample<=p.optLong("last"))return null
        if(sample-p.optLong("last")>1600||!p.has("first"))p.put("first",sample).put("samples",0)
        p.put("last",sample).put("draws",draws).put("samples",p.optInt("samples")+1)
        if(p.optInt("samples")<3||sample-p.optLong("first")<900||sample-check.optLong("after")<1500)return null
        check.remove("linkedStart")
        s.put("battleStartReplannedRound",key).put("battleStartReplanOriginalAt",p.optLong("createdAt"))
            .put("label",if(p.has("selectionChain"))"已核对选招，再次开始回合" else "已核对守备，再次开始回合")
        runCatching{com.example.limbuszhcn.PersistentDiagnosticLog.info("BybusCruise",
            if(p.has("selectionChain"))"MixedQueue start-recheck" else "GuardQueue start-recheck")}
        return CruiseBattle.Action(start,"start")
    }

    // Do not replay the interrupted touch. Only replan on two fresh renders
    // proving the original round is still in selection and the same Start is ready.
    private fun retryReadyRound(s: JSONObject, p: JSONObject, f: CruiseFrame, sameRound: Boolean, now: Long): CruiseBattle.Action? {
        val frames = f.raw.optLong("displayFrames")
        val drawAt = f.raw.optLong("displayLastFrameElapsed")
        val withinWindow = CruiseWaitClock.elapsed(s, p.optLong("checkedAt"), now) <= 35_000L
        val start = if (withinWindow && sameRound && f.raw.optJSONObject("battle")?.let{SmartBattle.canSubmit(s,it)}==true && frames > 0 && drawAt > p.optLong("receiptAt") &&
            drawAt in (now - 2_500)..now &&
            f.controls.none { it.path.contains("Popup(Clone)") || it.role == "battle_description" }) {
            CruiseNavigation.battleControl(f, s.optString("policy", "winrate"), true)
                ?.takeIf { it.id == p.optInt("control") && it.path == p.optString("path") }
        } else null
        if (start == null) {
            p.remove("readyFrame")
            return null
        }
        val key = listOf(f.pid, p.optInt("battleController"), p.optInt("battleRound")).joinToString(":")
        if (s.optString("battleStartReplannedRound") == key) return null
        val first = p.optJSONObject("readyFrame")
        if (first == null || now - first.optLong("at") > 4_000) {
            p.put("readyFrame", JSONObject().put("generation", f.generation).put("frames", frames).put("at", now))
            return null
        }
        if (f.generation <= first.optLong("generation") || frames <= first.optLong("frames") ||
            now - first.optLong("at") < 700) return null
        s.put("battleStartReplannedRound", key)
            .put("battleStartEvidence", JSONObject().put("pid", f.pid).put("generation", f.generation)
                .put("result", "ready_round_replan"))
            .put("label", "画面已恢复，重新开始当前回合")
        s.remove(KEY)
        return CruiseBattle.Action(start, "start")
    }

    private fun sameContext(p:JSONObject,f:CruiseFrame)=f.pid==p.optInt("pid")&&
        f.raw.optLong("displayEpoch")==p.optLong("displayEpoch")&&
        (f.raw.optBoolean("focused")||f.raw.optBoolean("privateDisplay"))&&
        !f.raw.optBoolean("touchActive")&&!f.raw.optBoolean("displayTransition")&&
        (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0)<p.optLong("createdAt")
}
