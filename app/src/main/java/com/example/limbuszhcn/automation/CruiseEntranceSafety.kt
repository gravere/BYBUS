package com.example.limbuszhcn.automation

/** Destination navigation is not authority to leave a run, spend, or acknowledge a dialog. */
internal object CruiseEntranceSafety {
    private val protected = setOf(
        "MainUI.MirrorDungeonRewardPopup_Season4", CruiseMirrorSummary.TYPE, "MirrorDungeonExitPopup",
        "MirrorDungeonAskPopup", "MirrorDungeonProgressPopup", "InfinityFloorCheckModal", "InfinityExtremeFloorCheckModal",
        "MainUI.BattleResultUIPanel", "AskAfterDefeatBattlePopup", "ElementListUIPopup",
        "MainUI.TextOkUIPopup", "MainUI.MinimalTextOkUIPopup",
        "MainUI.ThreadDungeonCheckPopup", "MainUI.RewardDungeon.RewardDungeonCheckSkipPopup",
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
    internal fun protectedNavigationPath(path: String): Boolean = path.split('/').any {
        val name=it.substringAfterLast(']').removeSuffix("(Clone)")
        name in protectedPath || name.startsWith("MirrorDungeonRewardPopup") ||
            name.startsWith("TextOkPopup") || name.startsWith("MinimalTextOkPopup")
    }

    fun activeBattle(f:CruiseFrame):Boolean =
        f.raw.optJSONObject("battle")?.let { it.optBoolean("active") || it.optInt("egoAnimation") != 0 } == true

    fun protectedSurface(f: CruiseFrame): Boolean = activeBattle(f) ||
        CruiseLogin.present(f) || protected.any { f.models(it).isNotEmpty() } ||
            f.controls.any { protectedNavigationPath(it.path) }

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
