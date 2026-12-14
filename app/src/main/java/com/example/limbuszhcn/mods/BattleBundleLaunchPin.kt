package com.example.limbuszhcn.mods

/**
 * Complete battle bundles supply related Unity objects together. Once Unity has cached
 * one, changing the file underneath it cannot refresh the objects already in a scene,
 * and later reads can create a mixture of two incompatible resource generations.
 * Pin only the prequalified complete-bundle fixture to the guest launch selection.
 * Preserve live behavior of independent object patches, portraits, texts and banks.
 */
internal class BattleBundleLaunchPin(
    private val startup: ModRuntime?,
    private val allowed: Boolean,
) {
    private val launch = startup?.takeIf { allowed && it.battleBundleIdentity.isNotEmpty() }

    fun needsRestart(current: ModRuntime?): Boolean =
        allowed && launch?.battleBundleIdentity.orEmpty() !=
            current?.battleBundleIdentity.orEmpty()

    fun cacheRead(path: String, current: ModRuntime?): String? {
        if (!allowed) return current?.resolveCacheRead(path, allowCompleteQa = false)
        // If booted with a complete version, only the original exact bound path
        // may keep serving it. If enabled since boot, do not intercept it until
        // restart. Either case falls back to stock on failed source validation.
        if (launch?.hasBattleBundleAt(path) == true)
            return launch.resolveCacheRead(path, allowCompleteQa = true)
        if (current?.hasBattleBundleAt(path) == true)
            return startup?.resolveCacheRead(path, allowCompleteQa = false)
        return current?.resolveCacheRead(path, allowCompleteQa = false)
    }
}
