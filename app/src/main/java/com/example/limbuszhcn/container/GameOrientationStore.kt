package com.example.limbuszhcn.container

import com.example.limbuszhcn.translation.TranslationSources
import java.nio.file.Files
import java.nio.file.Path

internal enum class GameScreenOrientation(val key: String, val title: String, val androidValue: Int) {
    Game("game", "跟随游戏", -1),
    SensorLandscape("sensor-landscape", "自动横屏", 6),
    Landscape("landscape", "横屏", 0),
    ReverseLandscape("reverse-landscape", "反向横屏", 8);
}

/** Read once per guest process; host and guest never share a cached preferences instance. */
internal class GameOrientationStore(files: Path) {
    private val file = files.resolve("game-orientation")

    fun read(): GameScreenOrientation = runCatching {
        if (!Files.isRegularFile(file) || Files.size(file) !in 1..32) return GameScreenOrientation.Game
        val key = String(Files.readAllBytes(file), Charsets.US_ASCII).trim()
        GameScreenOrientation.entries.firstOrNull { it.key == key } ?: GameScreenOrientation.Game
    }.getOrDefault(GameScreenOrientation.Game)

    fun write(value: GameScreenOrientation) = TranslationSources.writeAtomic(file, value.key)
}
