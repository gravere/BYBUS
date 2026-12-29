package com.example.limbuszhcn.mods

/** Immutable read lease for one validated generation. ModReadRoutes
 * publishes a new lease on user selection and does not mutate an old one. */
internal class SceneBundleLaunchPin(private val startup: ModRuntime?) {
    fun needsRestart(current: ModRuntime?): Boolean =
        startup?.sceneBundleIdentity.orEmpty() != current?.sceneBundleIdentity.orEmpty()

    fun protects(path: String, current: ModRuntime?): Boolean =
        startup?.hasSceneBundleAt(path) == true || current?.hasSceneBundleAt(path) == true

    fun managedRead(path: String, current: ModRuntime?): String? {
        val pinned = startup?.hasSceneBundleForRequest(path) == true ||
            current?.hasSceneBundleForRequest(path) == true
        return (if (pinned) startup else current)?.resolve(path, "bundle")
    }

    fun read(path: String, current: ModRuntime?, liveRead: () -> String?): String? {
        // Check the exact bound path, including when a texture-only version of
        // that same resource was already selected at launch.
        if (protects(path, current))
            return startup?.resolveCacheRead(path, allowCompleteQa = com.example.limbuszhcn.BuildConfig.LOCAL_COMPLETE_BUNDLE_QA)
        return liveRead()
    }
}
