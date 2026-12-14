package com.example.limbuszhcn.mods

/** Exact qualification for a complete, audited three-edit portrait, never a generic prefab hot load. */
internal object DetailPortraitProfile {
    private const val bundle = "6fcedd077873cdc4d02e2d004da38936"
    private const val stock = "b2e212abd682378e07d5659a01bee792747bdc0660f2d945a0a68f825dde31b9"
    private const val logicalStock = "2ba35e2a9c330b688a211a9bdf5b697ee6c1d23eda47415c10d924f17a99baa8"
    private const val texture = -8643250838165729073L
    const val rgbaSize = 1920 * 1080 * 4
    const val rgbaSha = "0ea38ad054cdb2d2a72452f2331c06f766aa217086e667b07d3e63827cfad840"
    private val exact = mapOf(
        236430797812512476L to (5 to "3f39b0bf51e4f0c1c02fdfcba2621d0269c161019014049365f969056e30a351"),
        428286783597089026L to (41 to "2be8490d52931db0ed4abe5ffbaefaee800a198d90fc2e819c0682a263703c79"),
        texture to (13 to "66b00e33be96a0c82e7e7346ec03cd4e5f4af0065764bbd6d9a83ed7a5fc4dfd"),
    )
    fun prepare(patches: List<UnityArchive.Patch>, target: String, sourceHash: String, readLogical: () -> String): ByteArray? {
        if (target.substringAfterLast('/') != bundle || patches.size != exact.size ||
            patches.map { it.pathId }.toSet() != exact.keys) return null
        if (!patches.all { p -> (p.typeIndex to ModStore.sha256(p.bytes)) == exact[p.pathId] }) return null
        if (sourceHash != stock && runCatching(readLogical).getOrNull() != logicalStock) return null
        // Byte offset is valid only for the byte-exact, type-checked Android Texture2D above.
        return patches.single { it.pathId == texture }.bytes.copyOfRange(116, 116 + rgbaSize)
            .takeIf { ModStore.sha256(it) == rgbaSha }
    }
}
