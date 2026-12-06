package com.example.limbuszhcn.container

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

/** Root-relative counts only; diagnostic exports must not contain paths or game text. */
internal fun containerLocalizeEvidence(root:File):String {
    fun size(file:File):Long = runCatching {
        val path=file.toPath()
        if(Files.isRegularFile(path,NOFOLLOW_LINKS))Files.size(path) else -1L
    }.getOrDefault(-1L)
    fun count(directory:File):Int = runCatching {
        val path=directory.toPath()
        if(!Files.isDirectory(path,NOFOLLOW_LINKS))-1
        else Files.list(path).use{it.limit(5001).count().toInt()}
    }.getOrDefault(-1)
    val locales=listOf("jp","en","kr").joinToString(" "){locale->
        "$locale.zipBytes="+size(root.resolve("localize_$locale.zip"))+
            " $locale.dirEntries="+count(root.resolve(locale))+
            " $locale.pendingEntries="+count(root.resolve("Temp/LocalizeTemp_$locale/LocalizeTemp_$locale"))
    }
    return "rootExists="+Files.isDirectory(root.toPath(),NOFOLLOW_LINKS)+
        " remoteListBytes="+size(root.resolve("RemoteLocalizeFileList.json"))+" "+locales
}
