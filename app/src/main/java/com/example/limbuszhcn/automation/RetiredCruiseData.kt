package com.example.limbuszhcn.automation

import java.io.File
import java.io.IOException
import java.nio.file.*
import java.nio.file.attribute.BasicFileAttributes

/** Upgrade cleanup for the removed analysis feature. Never follow links into other app data. */
internal object RetiredCruiseData {
    @Synchronized fun clear(filesDir:File) {
        val root=filesDir.canonicalFile.toPath()
        val target=root.resolve("automation-analysis")
        check(target.parent==root)
        if(!Files.exists(target,LinkOption.NOFOLLOW_LINKS))return
        Files.walkFileTree(target,object:SimpleFileVisitor<Path>() {
            override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult {
                Files.deleteIfExists(file);return FileVisitResult.CONTINUE
            }
            override fun postVisitDirectory(dir:Path,error:IOException?):FileVisitResult {
                if(error!=null)throw error
                Files.deleteIfExists(dir);return FileVisitResult.CONTINUE
            }
        })
    }
}
