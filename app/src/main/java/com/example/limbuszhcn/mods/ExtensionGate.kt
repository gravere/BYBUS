package com.example.limbuszhcn.mods

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.LinkOption.NOFOLLOW_LINKS

/** Host and guest run in different processes. A missing opt-in is always off.
 * Marker existence is atomic, and independent of any imported file or selection. */
internal enum class ExtensionGate(val label:String, private val marker:String) {
    MODS("Mod","game-mods.enabled"),
    MUSIC("背景音乐","game-music.enabled");

    fun enabled(files:Path):Boolean = Files.isRegularFile(files.resolve(marker), NOFOLLOW_LINKS)
    fun set(files:Path, on:Boolean) {
        if (on) {
            if (!enabled(files)) Files.createFile(files.resolve(marker))
        } else Files.deleteIfExists(files.resolve(marker))
        check(enabled(files)==on)
        if (this==MODS && !on)runCatching { GameFonts.clearOverride(files.resolve("translation-cache/runtime-font")) }
        ExtensionRefresh.notify(files)
    }
}
