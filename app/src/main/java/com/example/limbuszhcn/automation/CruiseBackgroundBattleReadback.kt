package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusBattleSlots
import com.lody.virtual.client.automation.LimbusBackgroundBattleStart
import org.json.JSONObject

/** A resumed background renderer can be alive while the same battle is still
 * animating with no Start receipt. Wait for evidence; do not credit or send input. */
internal object CruiseBackgroundBattleReadback {
    private const val KEY = LimbusBackgroundBattleStart.HOLD
    private const val MAX_AGE = 120_000L
    private const val MAX_HOLD = 75_000L
    private const val MIN_PAIR = 400L
    private const val MAX_PAIR = 2_500L

    fun defer(s:JSONObject, f:CruiseFrame, now:Long):Boolean {
        val check=s.optJSONObject(CruiseBattleWait.KEY)?:return false
        val b=f.raw.optJSONObject("battle")?:return false
        val controller=check.optInt("controller")
        val round=check.optInt("round",-1)
        val oldEpoch=check.optLong("requestEpoch",-1)
        val after=check.optLong("after")
        val raw=f.raw
        val epoch=raw.optLong("displayEpoch",-1)
        val wave=b.optInt("waveIndex",-1)
        val phase=s.optLong("phaseSince")
        if(s.optString("status")!="running" || !SmartBattle.enabled(s) ||
            s.has("pending") || s.has("egoIntent") || s.has(CruiseBattleReceipt.KEY) ||
            check.opt("start")!=false || check.optInt("pid")!=f.pid || f.generation<check.optLong("generation") ||
            controller==0 || b.optInt("controllerId")!=controller || round<1 || b.opt("turnKnown")!=true ||
            b.optInt("round",-1)!=round || b.opt("active")!=true || b.opt("supported")!=true ||
            (check.has("requestWave") && wave!=check.optInt("requestWave",-2)) ||
            after<=0L || now<after || oldEpoch<=0L || epoch<=0L) {
            check.remove(KEY);return false
        }
        val held=check.optJSONObject(KEY)?.takeIf { it.optInt("wave",-2)==wave && it.optLong("phase")==phase }
        if(held==null)check.remove(KEY)
        val at=raw.optLong("capturedElapsed")
        val privateDisplay=raw.optBoolean("privateDisplay")
        val frames=raw.optLong("displayFrames")
        val rendered=raw.optLong("displayLastFrameElapsed")
        val current=CruiseFrame.current(raw,now) && at>after && !raw.optBoolean("touchActive") &&
            !raw.optBoolean("displayTransition") && (raw.optBoolean("focused")||privateDisplay) &&
            (!privateDisplay || frames>0 && rendered>after && now-rendered in 0..MAX_PAIR)
        val modal=CruisePopups.present(f)||b.optJSONObject("ego")?.optBoolean("open")==true||
            b.optInt("egoAnimation")!=0
        fun stamp()=JSONObject().put("epoch",epoch).put("at",at).put("frames",frames)
            .put("rendered",rendered).put("generation",f.generation)
            .put("manual",raw.optJSONObject("lastUserInput")?.optLong("at")?:0L)
            .put("private",privateDisplay)
        fun sameSurface(p:JSONObject)=p.optLong("epoch")==epoch && p.optBoolean("private")==privateDisplay &&
            p.optLong("manual")== (raw.optJSONObject("lastUserInput")?.optLong("at")?:0L)
        fun later(p:JSONObject)=sameSurface(p) && at-p.optLong("at") in MIN_PAIR..MAX_PAIR &&
            f.generation>=p.optLong("generation") &&
            (!privateDisplay || frames>p.optLong("frames") && rendered>p.optLong("rendered"))
        fun waitForReadback():Boolean {
            s.put("label","等待后台战斗界面恢复")
            return true
        }
        val deadline=if(held!=null)minOf(after+MAX_AGE,held.optLong("first")+MAX_HOLD) else after+MAX_AGE
        if(now>=deadline) {
            if(held?.optBoolean("confirmed")!=true)return false
            check.put("limit","background_hidden_bar")
            s.put("status","paused").put("label","后台战斗界面长时间未恢复，已保留当前选招")
            return true
        }
        if(held?.optBoolean("confirmed")!=true) {
            val hidden=current && !modal && privateDisplay && raw.optString("displayState")=="background" &&
                oldEpoch!=epoch && b.optInt("liveControllers")==1 && b.opt("selectedAll")==true && b.opt("endEnabled")==true &&
                f.controls.isNotEmpty() && (raw.optJSONArray("controls")?.length()?:0)>0 &&
                CruiseMixedStart.transition(f,controller,round)=="battle_animation"
            if(!hidden){held?.remove("sample");return false}
            val witness=held?:JSONObject().put("first",now).put("wave",wave).put("phase",phase).also{check.put(KEY,it)}
            val sample=witness.optJSONObject("sample")
            if(sample==null || !sameSurface(sample) || at-sample.optLong("at")>MAX_PAIR) {
                witness.put("sample",stamp())
            } else if(later(sample)) {
                witness.put("confirmed",true).remove("sample")
            }
            return waitForReadback()
        }
        // This exact recovered select has already been offered one Start.
        // A rejected or interrupted receipt stays with the existing service;
        // the passive reader cannot authorize a second request.
        if(held.has(LimbusBackgroundBattleStart.ISSUED))return waitForReadback()
        held.remove(LimbusBackgroundBattleStart.PROOF)
        // A briefly returning, duplicate, or disabled operation bar must not
        // turn the earlier unconfirmed select into a Start. Only release the
        // regular planner on two independent reads of the complete hand.
        val start=if(current&&!modal)CruiseNavigation.battleControl(f,s.optString("policy","winrate"),true) else null
        val hand=if(start!=null)LimbusBattleSlots.selections(b) else null
        val rawControls=raw.optJSONArray("controls")
        val startRows=if(rawControls==null)0 else (0 until rawControls.length()).count {
            rawControls.optJSONObject(it)?.optString("role")=="battle_start"
        }
        if(start==null || hand==null || startRows!=1) {
            held.remove("ready");return waitForReadback()
        }
        val ready=held.optJSONObject("ready")
        val key="${start.id}:${start.path}:$hand"
        if(ready==null || ready.optString("key")!=key || !sameSurface(ready) || at-ready.optLong("at")>MAX_PAIR) {
            held.put("ready",stamp().put("key",key))
            return waitForReadback()
        }
        if(!later(ready))return waitForReadback()
        val live=stamp()
        if(live.optLong("manual") !in 0..at)return waitForReadback()
        // Preserve the second, final observation until enqueue and actual
        // touch. Topology alone cannot identify a focused attack's target.
        held.put("ready",JSONObject(live.toString()).put("key",key))
        held.put(LimbusBackgroundBattleStart.PROOF,live.put("pid",f.pid)
            .put("controller",controller).put("round",round).put("wave",wave)
            .put("control",start.id).put("path",start.path).put("selections",hand)
            .put("until",minOf(deadline,at+MAX_PAIR)))
        return false
    }
}
