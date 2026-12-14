package com.example.limbuszhcn.container

import android.content.Context
import com.example.limbuszhcn.translation.TranslationSources
import java.nio.file.Files
import java.nio.file.Path

/** Atomic preference passed to the guest; 0 returns control to the game. */
internal class GameFrameRateStore(files: Path) {
    private val file = files.resolve("game-display").resolve("frame-limit")

    fun read(legacy: Int = 0): Int = runCatching {
        if (!Files.exists(file)) return legacy.takeIf { it in choices } ?: 0
        if (!Files.isRegularFile(file) || Files.size(file) !in 1..8) return 0
        String(Files.readAllBytes(file), Charsets.US_ASCII).trim().toIntOrNull()?.takeIf { it in choices } ?: 0
    }.getOrDefault(0)

    fun write(value: Int) {
        require(value in choices)
        Files.createDirectories(file.parent)
        TranslationSources.writeAtomic(file, value.toString())
    }

    companion object {
        val choices = listOf(0, 30, 60, 90, 120)
        fun read(context: Context): Int = GameFrameRateStore(context.filesDir.toPath()).read(
            context.getSharedPreferences("mods", Context.MODE_PRIVATE).getInt("frame_limit", 0)
        )
    }
}
