package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Defense never falls back to attack when required data or the requested evade is missing. */
internal object CruiseDefense {
    data class Decision(val handled:Boolean,val action:CruiseBattle.Action?=null)
    fun next(s:JSONObject,f:CruiseFrame,now:Long):Decision {
        val settings=s.optJSONObject("battleOptions")?:return Decision(false)
        if(!settings.optBoolean("firstRoundDefense")&&settings.optInt("soloDefenseTurns")<=0)return Decision(false)
        val options=CruiseBattleOptions.parse(settings)
        if(options.smart.scripted||!options.fixedGuard)return Decision(false)
        val b=f.raw.optJSONObject("battle")?:return Decision(false)
        if(!b.optBoolean("active")||f.controls.none{it.role=="battle_winrate"})return Decision(false)
        fun pause(text:String):Decision{s.put("status","paused").put("label",text);return Decision(true)}
        if(!b.optBoolean("turnKnown"))return pause("无法核对防御回合，已暂停")
        val scope="${s.optInt("planStep")}:${s.optInt("completedInStep")}"
        if(s.optString("defenseRunScope")!=scope) {
            s.put("defenseRunScope",scope).put("soloDefenseUsed",0);s.remove("defenseRound")
        }
        var limited=s.optInt("soloDefenseUsed")<options.soloDefenseTurns
        if(!limited&&!(options.firstRoundDefense&&b.optBoolean("firstRound")))return Decision(false)
        if(!b.optBoolean("defenseComplete"))return pause("当前战斗暂不支持自动防御，已暂停")
        val raw=b.optJSONArray("defenseSlots")?:return pause("未读到防御技能，已暂停")
        val slots=(0 until raw.length()).map{raw.getJSONObject(it)}
        if(slots.isEmpty()||slots.size!=b.optInt("slotCount")||slots.map{it.optInt("action")}.distinct().size!=slots.size)
            return pause("防御槽位尚未完整，已暂停")
        if(limited&&(slots.any{it.optInt("unit")==0}||slots.map{it.optInt("unit")}.distinct().size!=1)) {
            if(!options.smart.enabled)return pause("连续防御需要单人参战，请核对队伍")
            // A mixed deployment cannot spend the single-unit quota. Keep a
            // separately requested first-round guard, otherwise yield this turn.
            limited=false
            if(!(options.firstRoundDefense&&b.optBoolean("firstRound")))return Decision(false)
        }
        val round="$scope:${f.pid}:${b.optInt("controllerId")}:${b.optInt("round")}:"+
            slots.map{it.optInt("action")}.sorted().joinToString(",")
        if(s.optString("defenseRound")!=round){
            s.put("defenseRound",round);s.remove("defenseWaiting");s.remove("defenseStarted");s.remove("defenseReadySince")
            s.remove("defenseTargets");s.remove("defenseAim");s.remove("defenseControlSince")
        }
        // Establish normal target assignments once. Portrait/defense controls then replace the
        // actual selected skill; the observer must confirm every slot before starting the turn.
        if(!b.optBoolean("selectedAll")&&!slots.any{it.optBoolean("equipped")}) {
            if(s.optString("battlePhase")=="selecting") {
                if(CruiseBattleWait.expired(s, f, now, 8000))return pause("防御前选招尚未完成，已暂停")
                s.put("label","准备防御目标");return Decision(true)
            }
            val auto=CruiseNavigation.battleControl(f,s.optString("policy","winrate"),false)
            if(auto!=null)return Decision(true,CruiseBattle.Action(auto,"select"))
        }
        val missing=slots.firstOrNull{!it.optBoolean("selectedDefense")}
        if(missing!=null) {
            s.remove("defenseReadySince")
            val key=if(missing.optBoolean("equipped"))"defense" else "portrait"
            val identity="$round:${missing.optInt("action")}:$key"
            val targetIdentity="$round:${missing.optInt("action")}:target"
            val waiting=s.optString("defenseWaiting")
            if(waiting==identity||waiting==targetIdentity) {
                // A clash counter opens target selection instead of immediately replacing the
                // attack. Keep the game's original assignment; never re-run auto-select here.
                val aim=s.optJSONObject("defenseAim")?.takeIf{it.optString("key")==identity}
                    ?:JSONObject().put("key",identity).also{s.put("defenseAim",it)}
                val retry=waiting==targetIdentity&&b.optBoolean("focused")&&!b.optBoolean("selectedAll")&&
                    missing===FocusedGuard.missing(slots)&&aim.optInt("attempts") in 1..2&&
                    (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:-1)<s.optLong("defenseWaitingAt")
                val age=now-s.optLong("defenseWaitingAt")
                if(key=="defense"&&(waiting==identity||retry)&&age>=(if(retry)500 else 260)&&
                    f.generation>s.optLong("defenseWaitingGeneration")) {
                    val assigned=s.optJSONObject("defenseTargets")?.optInt(missing.optInt("action").toString())?:0
                    val targets=FocusedGuard.targets(f,b)
                    val selected=if(b.optBoolean("focused"))FocusedGuard.target(targets,assigned,missing)
                        else targets.singleOrNull{assigned!=0&&it.optInt("action")==assigned}
                    val targetControl=selected?.optInt("control")?.let{id->
                        f.controls.singleOrNull{it.id==id&&it.role=="battle_defense_target"}}
                    if(targetControl!=null&&(!retry||aim.optInt("target")==selected.optInt("action"))) {
                        if(FocusedGuard.moving(aim,f,targetControl)&&age<1100)return Decision(true)
                        aim.put("attempts",aim.optInt("attempts")+1).put("target",selected.optInt("action"))
                        s.put("defenseWaiting",targetIdentity).put("defenseWaitingAt",now)
                            .put("defenseWaitingGeneration",f.generation).put("label","确认防御目标")
                        return Decision(true,CruiseBattle.Action(targetControl,"battle_defense"))
                    }
                }
                if(CruiseWaitClock.elapsed(s,s.optLong("defenseWaitingAt"),now)>8000)return pause("防御选择尚未生效，已暂停")
                s.put("label","等待防御选择");return Decision(true)
            }
            // Lookup the underlying control only for a new click. A pending
            // selector may cover it while the original target is still valid.
            val control=FocusedGuard.control(f,missing)
            if(control==null) {
                if(!s.has("defenseControlSince"))s.put("defenseControlSince",now)
                if(CruiseWaitClock.elapsed(s,s.getLong("defenseControlSince"),now)>=3500)
                    return pause("守备栏未就绪，已保留当前连线")
                s.put("label","等待守备栏归位")
                return Decision(true)
            }
            s.remove("defenseControlSince")
            if(missing.optInt("targetAction")!=0) {
                val targets=s.optJSONObject("defenseTargets")?:JSONObject().also{s.put("defenseTargets",it)}
                targets.put(missing.optInt("action").toString(),missing.optInt("targetAction"))
            }
            s.put("defenseWaiting",identity).put("defenseWaitingAt",now).put("defenseWaitingGeneration",f.generation)
                .put("label","选择防御 · ${slots.count{it.optBoolean("selectedDefense")}}/${slots.size}")
            return Decision(true,CruiseBattle.Action(control,"battle_defense"))
        }
        s.remove("defenseControlSince")
        if(options.requireEvade&&slots.any{!it.optBoolean("evade")})return pause("所选防御包含非闪避技能，已暂停")
        val start=CruiseNavigation.battleControl(f,s.optString("policy","winrate"),true)
        if(start==null) {
            if(!s.has("defenseReadySince"))s.put("defenseReadySince",now)
            if(CruiseWaitClock.elapsed(s,s.optLong("defenseReadySince"),now)>8000)return pause("防御选招尚未就绪，已暂停")
            s.put("label","等待防御选招完成");return Decision(true)
        }
        s.remove("defenseReadySince")
        s.put("defenseStarted",round).put("defenseLimited",limited).put("label","防御已就绪")
        return Decision(true,CruiseBattle.Action(start,"start"))
    }
    fun resumed(s:JSONObject,now:Long,generation:Long) {
        if(s.has("defenseWaitingAt"))s.put("defenseWaitingAt",now).put("defenseWaitingGeneration",generation)
        if(s.has("defenseControlSince"))s.put("defenseControlSince",now)
        if(s.has("defenseReadySince"))s.put("defenseReadySince",now)
    }
    fun transitioned(s:JSONObject) {
        val round=s.optString("defenseStarted")
        if(round.isNotEmpty()&&round!=s.optString("defenseCredited")) {
            if(s.optBoolean("defenseLimited"))s.put("soloDefenseUsed",s.optInt("soloDefenseUsed")+1)
            s.put("defenseCredited",round)
        }
        s.remove("defenseStarted");s.remove("defenseWaiting");s.remove("defenseControlSince")
    }
}
