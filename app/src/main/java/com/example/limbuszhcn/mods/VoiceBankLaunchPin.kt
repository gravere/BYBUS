package com.example.limbuszhcn.mods

/**
 * Keep the complete voice selection fixed for the lifetime of this game process.
 * FMOD can load metadata and sample data independently, and reusing a cached event
 * is not a fresh file read. Never switch these routes mid-process or unload a bank
 * owned by the game; the next startup consumes the saved selection instead.
 */
internal class VoiceBankLaunchPin(private val startup: ModRuntime?) {
    fun needsRestart(current: ModRuntime?): Boolean =
        startup?.voiceBankIdentity.orEmpty() != current?.voiceBankIdentity.orEmpty()

    fun read(path: String): String? = startup?.resolve(path, "bank")
}
