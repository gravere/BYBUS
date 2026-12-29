package com.example.limbuszhcn.mods

/** Immutable read lease for one validated generation. ModReadRoutes
 * publishes a new lease on user selection and does not mutate an old one. */
internal class VoiceBankLaunchPin(private val startup: ModRuntime?) {
    fun needsRestart(current: ModRuntime?): Boolean =
        startup?.voiceBankIdentity.orEmpty() != current?.voiceBankIdentity.orEmpty()

    fun read(path: String): String? = startup?.resolve(path, "bank")
}
