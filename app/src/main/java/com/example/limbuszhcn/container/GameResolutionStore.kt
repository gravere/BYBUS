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
