package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Loading a different tab or rebinding a panel in place does not necessarily
 * change its list of control paths. These are navigation facts, never proof of
 * payment, task completion or ownership of an existing exploration. */
internal object CruiseLocation {
    private const val READ="driveDirectoryRead"
    private const val VISIT="driveDirectoryRetry"
    private val blocked=listOf("pending","unconfirmedInput","expectedBattleEntry","planTransaction",
        "dailySkipTx","teamTransfer","shopTransaction","mirrorRewardTx","mirrorEarlyExit",
        "existingMirrorTx","supplyTransaction","startBuffConfirm","themeRefreshTx","observationTx",
        CruisePackObservation.KEY,"failedMirror","egoIntent",HelmBough.INTENT,"teamApplyWait","battleStartCheck")
    private val panels=listOf("MainUI.FormationUIPanel","MainUI.ExpDungeonItem","MainUI.ThreadDungeonItem",
        "MainUI.ThreadDungeonSelectStageButton","MainUI.MirrorDungeonEntranceScrollUIPanel",
        "Dungeon.Mirror.MirrorDungeonUIManager","MainUI.BattleResultUIPanel",
        "MainUI.MirrorDungeonFinishedPanel","Dungeon.Shop.MirrorDungeonShopUIController")
    fun stamp(f:CruiseFrame):String {
        if(!CruiseEntranceTargets.hasTypedTabs(f))return f.scene
        return buildString {
            append(f.scene);append('/');append(f.pid);append('/');append(f.raw.optLong("displayEpoch"))
            if(CruiseEntranceTargets.selected(f,"Lobby"))append('L')
            if(CruiseEntranceTargets.selected(f,"Stage"))append('S')
            if(CruiseEntranceTargets.stageEntry(f,true)!=null)append('M')
            if(CruiseEntranceTargets.stageEntry(f,false)!=null)append('D')
            if(CruiseEntranceSafety.activeBattle(f))append('B')
            panels.forEachIndexed{i,k->if(f.models(k).isNotEmpty()){append('/');append(i)}}
        }
    }

    /** The drive tab can remain selected without its directory after a return
     * or failed load. One trip through the actual Lobby tab is reversible. */
    fun resetTab(s:JSONObject,f:CruiseFrame,target:String,now:Long):CruiseControl? {
        fun reset():CruiseControl?{s.remove(READ);return null}
        if(s.opt("status")!="running" || !CruisePlanRunner.hasPlan(s) || f.pid<=0 ||
            f.generation<=0||now-f.elapsed !in 0..2500||f.raw.optBoolean("touchActive")||
            f.raw.optBoolean("displayTransition")||f.raw.optBoolean("truncated")||
            !CruiseEntranceTargets.selected(f,"Stage")||CruiseEntranceTargets.selected(f,"Lobby")||
            CruiseEntranceTargets.stageEntry(f,target=="mirror")!=null||CruiseEntranceTargets.stageMapBack(f)!=null||
            s.optBoolean("seenBattle")||s.has("takeoverRequested")||blocked.any(s::has)||
            CruiseEntranceSafety.protectedSurface(f)||CruiseEntranceSafety.knownInspection(f)||
            CruisePopups.present(f)||CruiseMirrorScenes.eventPresent(f)||CruiseResume.battleRecoveryPending(s)||
            panels.any{f.models(it).isNotEmpty()}||
            f.controls.any{it.path.contains("Popup",true)||it.path.contains("Modal",true)||it.path.contains("Dialog",true)})
            return reset()
        val step=runCatching{AutomationPlan.parse(s.getJSONObject("plan")).steps.getOrNull(s.optInt("planStep"))}.getOrNull()
            ?:return reset()
        val correct=when(target){
            "mirror"->step.job==AutomationJob.Mirror||CruiseExistingMirror.pending(s)
            "exp"->step.job==AutomationJob.Experience
            "thread"->step.job==AutomationJob.Thread
            else->false
        }
        if(!correct)return reset()
        val tab=CruiseEntranceTargets.bottomTab(f,"Lobby")?:return reset()
        val key=listOf(f.pid,s.optInt("planStep"),s.optInt("completedInStep"),target).joinToString("/")
        if(s.optString(VISIT)==key)return reset()
        val captured=f.raw.optLong("capturedElapsed",-1)
        if(captured<=0L||captured>f.elapsed||now-captured !in 0..2500)return reset()
        val draws=f.raw.optLong("displayFrames")
        val touch=f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0L
        val page=stamp(f)
        val last=s.optJSONObject(READ)
        if(last==null||last.optString("page")!=page||last.optString("key")!=key||last.optInt("tab")!=tab.id||
            last.optLong("touch")!=touch||captured<last.optLong("at")||captured-last.optLong("last")>3000){
            s.put(READ,JSONObject().put("page",page).put("at",captured).put("last",captured)
                .put("draws",draws).put("touch",touch).put("key",key).put("tab",tab.id).put("count",1))
            return null
        }
        if(captured<=last.optLong("last")||f.raw.optBoolean("privateDisplay")&&
            (draws<=last.optLong("draws")||f.raw.optLong("displayLastFrameElapsed")<=last.optLong("last")))return null
        last.put("last",captured).put("draws",draws).put("count",last.optInt("count")+1)
        if(last.optInt("count")<3||captured-last.optLong("at")<2800)return null
        s.put(VISIT,key);s.remove(READ)
        return tab
    }
    fun clearRead(s:JSONObject){s.remove(READ)}
    fun reached(s:JSONObject){s.remove(READ);s.remove(VISIT)}
}
