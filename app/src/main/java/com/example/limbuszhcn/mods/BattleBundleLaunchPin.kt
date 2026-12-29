package com.example.limbuszhcn.mods

/** Immutable read lease for one validated generation. ModReadRoutes
 * publishes a new lease on user selection and does not mutate an old one. */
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
        // the next lease. Either case falls back to stock on failed source validation.
        if (launch?.hasBattleBundleAt(path) == true)
            return launch.resolveCacheRead(path, allowCompleteQa = true)
        if (current?.hasBattleBundleAt(path) == true)
            return startup?.resolveCacheRead(path, allowCompleteQa = false)
        return current?.resolveCacheRead(path, allowCompleteQa = false)
    }
}
