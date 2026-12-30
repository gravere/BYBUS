package com.example.limbuszhcn.container

import com.example.limbuszhcn.translation.TranslationSources
import com.lody.virtual.client.automation.LimbusResolutionPolicy
import java.nio.file.Files
import java.nio.file.Path

internal data class GameResolution(val percent:Int=100,val backgroundPercent:Int=0)

internal class GameResolutionStore(files:Path) {
    val directory:Path=files.resolve("game-display")
    private val file=directory.resolve("resolution")
    fun read():GameResolution=runCatching {
        if(!Files.isRegularFile(file)||Files.size(file) !in 1..32)return GameResolution()
        val values=LimbusResolutionPolicy.parse(String(Files.readAllBytes(file),Charsets.US_ASCII))
        GameResolution(values[0],values[1])
    }.getOrDefault(GameResolution())
    fun write(value:GameResolution) {
        require(LimbusResolutionPolicy.valid(value.percent))
        require(value.backgroundPercent==0||LimbusResolutionPolicy.valid(value.backgroundPercent))
        Files.createDirectories(directory)
        TranslationSources.writeAtomic(file,"${value.percent}:${value.backgroundPercent}")
    }
}

/** 0 leaves the game UI untouched. Modes 1/2 select full screen or the landscape controls. 3 is a one-shot portrait request. */
internal class GameWindowStore(files: Path) {
    private val file = files.resolve("game-display/window-mode")
    fun read(): Int = runCatching {
        if (!Files.isRegularFile(file) || Files.size(file) != 1L) 0
        else Files.readAllBytes(file).single().toInt() - '0'.code
    }.getOrDefault(0).takeIf { it in 0..3 } ?: 0

    // Mode 3 is consumed by the guest. Never use it as the saved choice for a later launch.
    fun prepareLaunch(embedded:Boolean) {
        if(embedded)write(3) else if(read()==3)write(1)
    }

    // Called on the session worker only after moveToFront succeeded. A failed,
    // stale or cold lookup must never arm the next player, nor override split.
    fun restoreDesktopPortrait(moved:Boolean, portrait:Boolean, current:()->Boolean):Boolean {
        if(!moved || !portrait || !current() || read()!=1 || !current())return false
        prepareLaunch(true)
        return true
    }

    /** A one-shot request for this player, never a persistent startup preference. */
    fun requestSystemWindow(pid:Int) {
        require(pid>0)
        Files.createDirectories(file.parent)
        val command=org.json.JSONObject().put("pid",pid).put("at",android.os.SystemClock.elapsedRealtime())
        TranslationSources.writeAtomic(file.resolveSibling("system-window"),command.toString())
    }

    fun write(mode: Int) {
        require(mode in 0..3)
        Files.createDirectories(file.parent)
        TranslationSources.writeAtomic(file, mode.toString())
    }
}
