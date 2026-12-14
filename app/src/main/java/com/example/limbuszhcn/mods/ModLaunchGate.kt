package com.example.limbuszhcn.mods

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

/** Cheap checks only. A leftover selection, empty staging area or an old "off" receipt
 * is not an import. Validation of assets still belongs to ModActivation and ModRuntime. */
internal object ModLaunchGate {
    fun hasPackages(root: Path): Boolean {
        val dir = root.resolve("packages")
        if (!Files.isDirectory(dir, NOFOLLOW_LINKS)) return false
        return runCatching {
            Files.newDirectoryStream(dir).use { entries ->
                entries.any { Files.isDirectory(it, NOFOLLOW_LINKS) &&
                    Files.isRegularFile(it.resolve("package.json"), NOFOLLOW_LINKS) }
            }
        }.getOrDefault(false)
    }

    fun prepareRequired(root: Path, fontDir: Path): Boolean {
        if (hasPackages(root) || Files.isRegularFile(fontDir.resolve("bybus-fonts.txt"), NOFOLLOW_LINKS)) return true
        // Last package deleted or a previously interrupted write: retire stale overrides once.
        if (!Files.exists(root.resolve("active.json"), NOFOLLOW_LINKS)) return false
        val pointer = ModLivePointer.read(root)
        return !pointer.valid || pointer.generation != null
    }

    fun hasMusic(files: Path, slot: GameMusicSlot): Boolean =
        Files.isRegularFile(files.resolve(slot.directory).resolve("song.properties"), NOFOLLOW_LINKS)
}
