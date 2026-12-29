package com.example.limbuszhcn.mods

import java.nio.file.Files
import java.nio.file.Path

/** Invalidate on an explicit user edit. The game's existing display observer
 * carries no path, content or command; the guest rechecks its own opt-ins. */
internal object ExtensionRefresh {
    fun notify(files:Path?) {
        if(files==null)return
        runCatching {
            val dir=files.resolve("game-display")
            if(Files.isDirectory(dir,java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                val file=dir.resolve("extensions")
                if(!Files.isSymbolicLink(file)) Files.write(file,byteArrayOf(1))
            }
        }
    }
}
