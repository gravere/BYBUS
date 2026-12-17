package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusEgoInput
import org.json.JSONObject

/** Resolve the temporary form of one explicit Hollow order. Other E.G.O
 * slots, floor rules, guard settings and animation preferences stay intact. */
internal object HelmHollow {
    val cast=CruiseEgoRule(10212,20211,toTurn=9,maxUses=3,mode=CruiseEgoMode.StableOverclock,
        soloUnstable=true,ignoreSanityThreshold=true,shortage=CruiseEgoShortage.SafeAwakening)
    private val shot=cast.copy(mode=CruiseEgoMode.Awakening,soloUnstable=false,shortage=CruiseEgoShortage.Skip)
    private val old=setOf(cast,cast.copy(toTurn=4),cast.copy(shortage=CruiseEgoShortage.Retry),
        cast.copy(toTurn=4,shortage=CruiseEgoShortage.Retry))
    private fun rows(a:org.json.JSONArray?)=SmartPlanner.rows(a)
    fun tracks(s:JSONObject)=MirrorGuide.active(s)==MirrorGuide.Rabbit && SmartBattle.enabled(s)
    fun ordered(s:JSONObject,f:CruiseFrame,rule:CruiseEgoRule,candidates:List<JSONObject>) =
        if(rule.ego==20211 && MirrorGuide.active(s)==MirrorGuide.Rabbit)
                candidates.sortedBy{row->f.controls.singleOrNull{it.id==row.optInt("portrait")&&it.role=="battle_defense_portrait"}
                    ?.x?:Double.POSITIVE_INFINITY}
                else candidates

    fun clear(s:JSONObject) {
        s.remove("rabbitLoadedShot");s.remove("rabbitLoadController")
        s.remove("rabbitLoadStage");s.remove("rabbitLoadIndex")
    }

    fun skipRepeat(s:JSONObject,battle:JSONObject,rule:CruiseEgoRule,used:Int):Boolean {
        if(used<=0||rule !in old||MirrorGuide.active(s)!=MirrorGuide.Rabbit)return false
        val enemies=battle.optInt("enemyCount")
        if(enemies in 2..64)return false
        // The Knight's second phase can expose one body while a guest is present.
        // This only permits another check. The live card still decides the form.
        val lineup=s.optJSONObject("rabbitLineup")
        if(rule!=cast||enemies!=1||battle.optInt("round") !in 2..3||
            lineup?.optInt("verified")!=1)return true
        val ego=battle.optJSONObject("ego")?:return true
        if(lineup.optInt("stage")==2068201&&ego.optInt("theme")==1119)return false
        // A lone survivor at the final boss still needs a clash. The old
        // single-target shortcut used a normal skill even with full stock.
        // Only reconsider an explicitly affordable, stable cast while solo.
        if(s.optInt("mirrorFloor",-1)!=4||lineup.optInt("stage")<=0||
            lineup.opt("ordinary")!=false||lineup.opt("elite")!=false||
            ego.opt("encounterKnown")!=true||ego.opt("focused")!=true)return true
        return rows(ego.optJSONArray("slots")).none { slot->
            val over=rows(slot.optJSONArray("candidates")).singleOrNull{it.optInt("id")==20211}
                ?.optJSONObject("overclock")
            slot.optInt("identity")==10212&&!LimbusEgoInput.isForcedSlot(slot)&&
                over?.opt("confirmedSolo")==true&&over.opt("stable")==true&&
                over.opt("resourceAvailable")==true&&over.opt("available")==true
        }
    }

    // One enemy body, not one part. The boss can have several targetable parts.
    // An empty Awakening cannot hit. Do not start it late or on an unaffordable
    // opener. Only spend the following turn after the same fight credited it.
    private fun finalShot(s:JSONObject,battle:JSONObject,lineup:JSONObject,ego:JSONObject,ours:Boolean,index:Int):Boolean {
        if(s.optInt("mirrorFloor",-1)!=4||lineup.opt("ordinary")!=false||lineup.opt("elite")!=false||
            lineup.optInt("stage")<=0||ego.opt("encounterKnown")!=true||ego.opt("focused")!=true||
            ego.optInt("theme")<=0||battle.optInt("controllerId")==0)return false
        val same=ours&&s.optInt("rabbitLoadController")==battle.optInt("controllerId")&&
            s.optInt("rabbitLoadStage")==lineup.optInt("stage")
        if(battle.optInt("round")==2) {
            val ledger=s.optJSONObject("egoLedger")?:return false
            return same&&ledger.optInt("creditedRound")==1&&ledger.optJSONObject("uses")?.optInt(index.toString())==1
        }
        if(same)return true
        return rows(ego.optJSONArray("slots")).any { slot->
            val base=rows(slot.optJSONArray("candidates")).singleOrNull{it.optInt("id")==20211}
                ?.optJSONObject("awakening")
            slot.optInt("identity")==10212&&!LimbusEgoInput.isForcedSlot(slot)&&slot.optInt("selected")==0&&
                base?.opt("available")==true&&base.opt("resourceAvailable")==true&&
                base.opt("friendlyFire")==false&&(base.opt("sanityAfter") as? Int)?.let{it in 0..45}==true
        }
    }

    fun resolve(s:JSONObject,battle:JSONObject):CruiseBattleOptions {
        val current=CruiseBattleOptions.parse(s.optJSONObject("battleOptions"))
        // capture_defense omits enemyCount while P is still linking. This
        // intermediate hand cannot cancel a credited two-turn awakening.
        if(s.has("egoIntent")||!battle.optBoolean("active")||!battle.optBoolean("turnKnown")||
            battle.opt("selectedAll")==false)return current
        val rules=current.egoRules
        val previous=s.optInt("rabbitLoadIndex",0)
        val ours=s.optBoolean("rabbitLoadedShot")&&rules.getOrNull(previous)==shot
        if(!ours)clear(s)
        // Explicitly tuned casts are never rewritten. Multiple rules for the
        // same actor are user-scheduled and do not opt into the automatic pair.
        val index=if(ours)previous else rules.indexOf(cast)
        if(!ours && (index<0 || rules.count{it.identity==10212}!=1))return current
        val lineup=s.optJSONObject("rabbitLineup")
        val live=battle.optJSONObject("ego")
        val load=index>=0&&tracks(s)&&
            lineup?.optInt("verified")==1&&live!=null&&battle.optInt("round") in 1..2&&
            (battle.optInt("enemyCount")==1&&(lineup.optInt("stage")==2068201&&live.optInt("theme")==1119||
                finalShot(s,battle,lineup,live,ours,index))||
                // Roses can spawn on turn two. Keep the credited shot and
                // let the live target picker aim at the confirmed flesh part.
                battle.optInt("round")==2&&battle.optInt("enemyCount") in 2..64&&
                live.optInt("theme")==1109&&lineup.optInt("stage")==2067035&&finalShot(s,battle,lineup,live,ours,index))
        if(load)s.put("rabbitLoadedShot",true).put("rabbitLoadController",battle.optInt("controllerId"))
            .put("rabbitLoadStage",lineup?.optInt("stage")).put("rabbitLoadIndex",index) else clear(s)
        if(ours==load)return current
        return current.copy(egoRules=rules.toMutableList().apply{set(index,if(load)shot else cast)})
            .also{s.put("battleOptions",it.json())}
    }

    fun aimsAtCore(s:JSONObject,b:JSONObject,index:Int,rule:CruiseEgoRule):Boolean =
        tracks(s) && LimbusEgoInput.observeRoseParts(s) &&
            (b.optInt("enemyCount")==1&&rule==cast ||
             b.optInt("round")==2&&rule==shot&&s.optBoolean("rabbitLoadedShot")&&s.optInt("rabbitLoadIndex",0)==index)
}
