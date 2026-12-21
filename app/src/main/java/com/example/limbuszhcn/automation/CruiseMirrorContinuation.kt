package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Restarting a stopped plan loses its entry receipt. Only an explicit Continue
 * on the bound team's live mirror can acquire this particular controller. */
internal object CruiseMirrorContinuation {
    const val VERIFY="verifyOpeningHand"
    private const val SAMPLE="openingHandSample"
    private const val DEFER="checkAfterBattle"

    fun clear(s:JSONObject) {
        s.remove(VERIFY)
        s.remove(SAMPLE)
        if(s.remove(DEFER)==true)s.put("checkTeamChange",true)
    }

    private fun proof(s:JSONObject,f:CruiseFrame):String? {
        if(s.optInt("turns")!=0 || s.optInt("planStep")!=0 || s.optInt("completedInStep")!=0 ||
            s.has("checkpoint") || s.has("pending") || s.has("battleRejoin") || s.has("failedMirror") ||
            s.has("expectedBattleEntry") || s.has("mirrorRewardTx") || s.has("existingMirrorTx") ||
            s.has(CruiseTeamChanges.TASK) || s.optBoolean("prepareTeams") || s.optBoolean("smartOnly") ||
            !CruiseEntranceTargets.hasTypedTabs(f) || CruiseLogin.present(f))return null
        val step=AutomationPlan.parse(s.getJSONObject("plan")).steps.firstOrNull()?:return null
        if(step.job!=AutomationJob.Mirror || step.options.optString("existingMirror")!=ExistingMirrorAction.Continue.name ||
            step.options.optBoolean(CruiseSettlementConsent.PREVIEW))return null
        val save=f.models("Cruise.MirrorSave").singleOrNull()?:return null
        val run=CruiseNavigation.mirrorRun(save)?:return null
        val limit=step.options.optInt("endFloor",5)
        if(save.optInt("dungeon")<=0 || save.optInt("floor")>=limit || !CruiseDifficulty.matches(step.options,save) ||
            save.optBoolean("infinity")!=(limit>5))return null
        val b=f.raw.optJSONObject("battle")?:return null
        val count=b.optInt("slotCount")
        if(b.optString("stageType")!="MIRROR_DUNGEON" || !b.optBoolean("active") ||
            b.optInt("controllerId")==0 || b.optInt("controllerCount")!=1 || b.optInt("liveControllers")!=1 ||
            !b.optBoolean("turnKnown") || b.optInt("round")<1 || b.optBoolean("outroPlaying") ||
            !b.optBoolean("defenseComplete") || count !in 1..12 || b.optInt("egoAnimation")!=0)return null
        val team=s.optJSONObject("teamSnapshot")?:return null
        val slot=team.optInt("_gameFormationId",-1)
        if(slot !in 0..39 || team.optBoolean("_gameCreatePending") || team.has(CruiseTeamChanges.SAVED))return null
        val bound=CruiseTeamChanges.known(team.optString("_gameCode"))?:return null
        val target=CruiseTeamChanges.known(team.optString("team_code"))?:bound
        val active=CruiseBench.active(team)
        val entries=b.optJSONArray("defenseSlots")?:return null
        if(entries.length()!=count)return null
        val units=mutableMapOf<Int,Int>()
        val actions=sortedMapOf<Int,Pair<Int,Int>>()
        for(i in 0 until count) {
            val row=entries.optJSONObject(i)?:return null
            val identity=row.optInt("identity")
            val unit=row.optInt("unit")
            val action=row.optInt("action")
            val index=CruiseSinners.index(identity)?:return null
            if(unit<=0 || action<=0 || index !in active || target.members[index].identity!=identity ||
                actions.put(action,unit to identity)!=null)return null
            val previous=units.put(unit,identity)
            if(previous!=null && previous!=identity)return null
        }
        if(units.values.toSet().size!=units.size)return null
        return listOf(f.pid,f.raw.optInt("displayEpoch"),slot,run,save.optInt("dungeon"),b.optInt("controllerId"),
            b.optInt("round"),b.optInt("waveIndex"),f.raw.optJSONObject("lastUserInput")?.optLong("at"),actions).joinToString("/")
    }

    /** Never synthesize a game roster. Re-arm the complete comparison after combat. */
    fun observe(s:JSONObject,f:CruiseFrame,now:Long) {
        val battle=CruiseEntranceSafety.activeBattle(f)
        if(!battle && s.optBoolean(DEFER) && !f.raw.optBoolean("battleRosterDeferred"))clear(s)
        if(s.optBoolean(VERIFY)) {
            if(s.optString("status")!="waiting" || now-s.optLong("startedElapsed") !in 0..CruiseWaitClock.RESPONSE_LIMIT) {
                clear(s)
            } else {
                val captured=f.raw.optLong("capturedElapsed",f.elapsed)
                val key=if(battle && f.pid>0 && f.generation>0 && captured>=s.optLong("startedElapsed") &&
                    now-captured in 0..2500 && now-f.elapsed in 0..2500 && !f.raw.optBoolean("touchActive") &&
                    !f.raw.optBoolean("displayTransition") && !f.raw.optBoolean("truncated"))
                    runCatching{proof(s,f)}.getOrNull() else null
                val sample=s.optJSONObject(SAMPLE)
                if(key==null)s.remove(SAMPLE)
                else if(sample==null || sample.optString("key")!=key || captured-sample.optLong("at") !in 0..2500) {
                    s.put(SAMPLE,JSONObject().put("key",key).put("at",captured).put("seq",f.generation))
                } else if(captured>sample.optLong("at") && f.generation>sample.optLong("seq")) {
                    clear(s)
                    s.put("seenBattle",true).put("checkpoint",f.checkpoint())
                    if(android.os.Build.VERSION.SDK_INT>0)android.util.Log.i("BybusCruise","mirror-owner verified from two live hands")
                }
            }
        }
        if(battle && s.optBoolean("checkTeamChange") && f.raw.optBoolean("battleRosterDeferred") &&
            f.raw.optJSONArray("formations").let{it==null || it.length()==0} &&
            CruisePlanRunner.ownsNavigationBattle(s,f) && f.raw.optJSONObject("battle")?.optString("stageType")=="MIRROR_DUNGEON" &&
            CruiseNavigation.mirrorRun(f)!=null) {
            s.remove("teamChangeWaitAt")
            s.remove("checkTeamChange")
            s.put(DEFER,true)
        }
    }
}
