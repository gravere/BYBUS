package com.example.limbuszhcn.mods

/** Local read-only load qualification. Never eligible for a catalog path. */
internal object BattleSidecarQaProfile {
    const val TARGET = "70e1766740fbeb0be1aede14be513c8f"
    const val SHA = "9b5034cbe8edc370181f572af263bc218bb7e7590ba31826cedbf682729176fd"
    const val SIZE = 50_719_115L
    const val FILE = "battle-11009-sidecar.bundle"

    fun reserved(asset: ModStore.Asset): Boolean = asset.kind == ModStore.Kind.BUNDLE && asset.target == TARGET

    fun matches(asset: ModStore.Asset, gameVersion: String): Boolean =
        LocalModQaFlags.battleSidecar && gameVersion == "506" && reserved(asset) &&
            asset.sha256 == SHA && asset.bytes == SIZE
}
