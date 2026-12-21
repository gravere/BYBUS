package com.example.limbuszhcn.automation

/** Exact navigation owners, with positive foreground hit evidence from this capture. */
internal object CruiseEntranceTargets {
    private const val TYPE = "MainUI.LowerMenuButtonSlot"
    fun hasTypedTabs(f: CruiseFrame): Boolean = f.raw.opt("navigationSchema") == 1

    private fun matching(f: CruiseFrame, phase: String) =
        if (hasTypedTabs(f) && phase in setOf("Lobby", "Stage"))
            f.models(TYPE).filter { it.optString("navigationPhase") == phase }.singleOrNull()
        else null

    fun selected(f: CruiseFrame, phase: String): Boolean =
        matching(f, phase)?.opt("navigationSelected") == true

    fun bottomTab(f: CruiseFrame, phase: String): CruiseControl? {
        val model = matching(f, phase) ?: return null
        if (model.opt("navigationSelected") != false) return null
        val id = model.optInt("instance")
        if (id == 0) return null
        return reachableControl(f, id)
    }

    fun stageEntry(f: CruiseFrame, mirror: Boolean): CruiseControl? =
        stageRoute(f, if (mirror) "MirrorDirectory" else "MiningDirectory")

    fun stageMapBack(f: CruiseFrame): CruiseControl? = stageRoute(f, "StageMapBack")

    fun inspectionClose(f: CruiseFrame): CruiseControl? = stageRoute(f, "InspectionClose")

    fun threadPickerDismiss(f:CruiseFrame,owner:Int):CruiseControl? =
        stageRoute(f,"ThreadPickerDismiss",owner)

    internal fun qaAllows(f: CruiseFrame, c: CruiseControl): Boolean =
        !CruiseEntranceSafety.activeBattle(f) && !CruiseEntranceSafety.protectedSurface(f) &&
            listOf(bottomTab(f, "Lobby"), bottomTab(f, "Stage"), stageMapBack(f),
                stageEntry(f, true), stageEntry(f, false), CruiseEntranceSafety.verifiedClose(f))
                .any { it?.id == c.id && it.path == c.path }
    private fun stageRoute(f: CruiseFrame, route: String, owner:Int? = null): CruiseControl? {
        if (!hasTypedTabs(f)) return null
        val witness = rawControls(f).filter { it.optString("navigationStageRoute") == route }
            .singleOrNull() ?: return null
        if (owner!=null && witness.optInt("navigationOwner")!=owner) return null
        return reachableControl(f, witness.optInt("id"))
    }

    private fun rawControls(f: CruiseFrame): List<org.json.JSONObject> {
        val controls = f.raw.optJSONArray("controls") ?: return emptyList()
        return (0 until controls.length()).mapNotNull { controls.optJSONObject(it) }
    }

    fun reachableControl(f: CruiseFrame, id: Int): CruiseControl? {
        if (id == 0) return null
        val witness = rawControls(f).filter { it.optInt("id") == id }.singleOrNull() ?: return null
        if (witness.opt("navigationReachable") != true) return null
        return f.controls.singleOrNull { it.id == id }
    }
}
