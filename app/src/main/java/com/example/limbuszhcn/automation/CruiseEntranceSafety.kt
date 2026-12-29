package com.example.limbuszhcn.automation

/** Destination navigation is not authority to leave a run, spend, or acknowledge a dialog. */
internal object CruiseEntranceSafety {
    private const val THREAD_PICKER = "MainUI.ThreadDungeonCheckPopup"
    private const val DAILY_ROOT = "[Canvas]RatioMainUI/[Rect]PanelRoot/[UIPanel]RewardDungeonUIPanel(Clone)/"
    private val protected = setOf(
        "MainUI.MirrorDungeonRewardPopup_Season4", CruiseMirrorSummary.TYPE, "MirrorDungeonExitPopup",
        "MirrorDungeonAskPopup", "MirrorDungeonProgressPopup", "InfinityFloorCheckModal", "InfinityExtremeFloorCheckModal",
        "MainUI.BattleResultUIPanel", "AskAfterDefeatBattlePopup", "ElementListUIPopup",
        "MainUI.TextOkUIPopup", "MainUI.MinimalTextOkUIPopup",
        THREAD_PICKER, "MainUI.RewardDungeon.RewardDungeonCheckSkipPopup",
        "MainUI.ChargeEnkephalinByLunacyPanel", "MainUI.ChargeEnkephalinByEnkephalinBoxPanel",
        "MainUI.PurchaseEnkephalinModulePanel"
    )
    private val protectedPath = setOf(
        "MirrorDungeonRewardPopup_Season4", "MirrorDungeonFinishedPanel", "MirrorDungeonExitPopup",
        "MirrorDungeonAskPopup", "MirrorDungeonProgressPopup", "InfinityFloorCheckModal", "InfinityExtremeFloorCheckModal",
        "TextOkUIPopup", "MinimalTextOkUIPopup", "BattleResultPanel_renewal", "ElementListUIPopup",
        "AskAfterDefeatBattlePopup", "PurchaseEnkephalinUIPopup", "TitleLogin"
    )
    private val inspectOnly = setOf("MainUI.MailUIPopup", "MainUI.BattlePassUIPopup", "MainUI.EgoGiftPopup",
        "Manual.ManualPanelBase")

    // Native GameObject names need not equal their managed type. In particular,
    // MD7/MD8 still emit the Season4 model while their reward prefab has a newer
    // suffix. Keep this path guard even when a frame cannot read that model.
    internal fun protectedNavigationPath(path: String): Boolean = protectedPath(path,false)
    private fun protectedPath(path:String,allowEnergy:Boolean) = path.split('/').any {
        val name=it.substringAfterLast(']').removeSuffix("(Clone)")
        name in protectedPath && !(allowEnergy && name=="PurchaseEnkephalinUIPopup") || name.startsWith("MirrorDungeonRewardPopup") ||
            name.startsWith("TextOkPopup") || name.startsWith("MinimalTextOkPopup")
    }

    internal fun onlyEnergyPanel(f:CruiseFrame,expected:String):Boolean =
        !activeBattle(f) && !CruiseLogin.present(f) && !CruisePopups.present(f) &&
            !CruiseMirrorScenes.eventPresent(f) && !knownInspection(f) &&
            f.models(expected).size==1 && protected.none { it!=expected && f.models(it).isNotEmpty() } &&
            f.controls.none{protectedPath(it.path,true)} &&
            listOf("MainUI.ChargeEnkephalinSuccessPanel","MainUI.ChargeEnkephalinBoxSuccessPanel",
                "MainUI.FormationUIPanel").none{f.models(it).isNotEmpty()}

    fun activeBattle(f:CruiseFrame):Boolean =
        f.raw.optJSONObject("battle")?.let { it.optBoolean("active") || it.optInt("egoAnimation") != 0 } == true

    fun protectedSurface(f: CruiseFrame): Boolean = protectedSurface(f,false)

    private fun protectedSurface(f: CruiseFrame, pickerExit: Boolean): Boolean = activeBattle(f) ||
        CruiseLogin.present(f) || protected.any { (!pickerExit || it!=THREAD_PICKER) && f.models(it).isNotEmpty() } ||
            f.controls.any { protectedNavigationPath(it.path) }

    // A daily catalogue read can finish inside the thread picker. Navigation
    // to the mirror must unwind that exact picker before using the panel Back.
    // Neither control grants permission to select a stage or confirm a cost.
    fun dailyExitForMirror(s: org.json.JSONObject, f: CruiseFrame, now: Long): CruiseControl? {
        if (!CruiseEntranceTargets.hasTypedTabs(f) || f.pid<=0 || f.generation<=0 ||
            now-f.elapsed !in 0L..2500L || f.raw.optBoolean("truncated") ||
            f.raw.optBoolean("touchActive") || f.raw.optBoolean("displayTransition")) return null
        if (f.models("MainUI.ThreadDungeonItem").isEmpty() && f.models("MainUI.ExpDungeonItem").isEmpty()) return null
        if (listOf("pending","planTransaction","expectedBattleEntry","existingMirrorTx","failedMirror",
                "mirrorRewardTx","mirrorEarlyExit","supplyTransaction","dailySkipTx","shopTransaction",
                "observationTx","startBuffConfirm","themeRefreshTx",CruisePackObservation.KEY).any(s::has) ||
            protectedSurface(f,true) || CruiseMirrorScenes.eventPresent(f) ||
            f.models("MainUI.FormationUIPanel").isNotEmpty() ||
            f.models("Dungeon.Mirror.MirrorDungeonUIManager").isNotEmpty() ||
            f.models("MainUI.MirrorDungeonEntranceScrollUIPanel").isNotEmpty() ||
            f.raw.optJSONObject("battle")?.let { it.optBoolean("outroPlaying") || it.optBoolean("outroTouch") } == true)
            return null
        val pickers = f.models(THREAD_PICKER)
        val stages = f.models("MainUI.ThreadDungeonSelectStageButton")
        if (pickers.isEmpty()) {
            if (stages.isNotEmpty() || f.controls.any { it.path.startsWith(DAILY_ROOT+"[Script]CheckPopup/") }) return null
            val back = f.controls.singleOrNull { it.path==DAILY_ROOT+"[Button]Back" && it.role.isEmpty() } ?: return null
            return CruiseEntranceTargets.reachableControl(f,back.id)
        }
        val picker = pickers.singleOrNull() ?: return null
        val owner = picker.optInt("instance")
        val ids = picker.optJSONArray("stages") ?: return null
        if (owner==0 || ids.length()==0 || ids.length()!=stages.size || stages.any { it.opt("skip")!=false }) return null
        val assigned = (0 until ids.length()).map { ids.optInt(it) }.toSet()
        if (0 in assigned || assigned.size!=stages.size || assigned!=stages.map { it.optInt("instance") }.toSet()) return null
        return CruiseEntranceTargets.threadPickerDismiss(f,owner)?.takeIf {
            it.role.isEmpty() && it.path==DAILY_ROOT+"[Script]CheckPopup/Background" &&
                stages.none { stage -> stage.optInt("enter")==it.id }
        }
    }

    fun knownInspection(f: CruiseFrame): Boolean = inspectOnly.any { f.models(it).isNotEmpty() } ||
        CruisePlanRunner.informationalClose(f) != null || CruiseEntranceTargets.inspectionClose(f)!=null

    /** Only a positively reachable Close bound to a known non-spending foreground panel. */
    fun verifiedClose(f:CruiseFrame):CruiseControl? {
        if(protectedSurface(f))return null
        CruiseEntranceTargets.inspectionClose(f)?.let { return it }
        val exactNotice=CruisePlanRunner.informationalClose(f)
        // Explicitly typed manual/help controls, or the exact level-limit notice,
        // already have their own input guard in the planner. No generic OK/Cancel.
        if(exactNotice!=null)return exactNotice
        val overlay=inspectOnly.flatMap(f::models).singleOrNull()?:return null
        val c=CruisePlanRunner.button(f,overlay,"close")?.takeIf{CruiseNavigation.closePath(it.path)}?:return null
        if(!CruiseEntranceTargets.hasTypedTabs(f))return c
        val controls=f.raw.optJSONArray("controls")?:return null
        val witness=(0 until controls.length()).mapNotNull(controls::optJSONObject).filter{it.optInt("id")==c.id}
            .singleOrNull()?:return null
        return c.takeIf{witness.opt("navigationReachable")==true}
    }
}
