package com.example.limbuszhcn.container

import com.example.limbuszhcn.storage.AtomicFiles
import com.example.limbuszhcn.storage.reliableFileChangeStamp
import com.example.limbuszhcn.update.sha256
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap

/** Private cache of already measured bytes. Never supplies a manifest or authorizes a release.
 * The stamp includes device, inode, length, nanosecond ctime AND mtime. Unreliable
 * filesystems and explicit repairs always read the contents. */
internal class TranslationDigestMemo(
    private val file:Path,
    private val stamp:(Path)->String? = ::reliableFileChangeStamp,
    private val hash:(Path)->String = { it.sha256() }
) {
    private val entries by lazy {
        runCatching {
            if(!Files.isRegularFile(file) || Files.size(file) !in 1L..8_388_608L) return@runCatching Properties()
            AtomicFiles.readProperties(file).also { require(it.size<=32768) }
        }.getOrElse { Properties() }
    }
    private val seen=ConcurrentHashMap<String,String>()
    fun digest(path:Path):String {
        val before=stamp(path) ?: return hash(path)
        (seen[before] ?: entries.getProperty(before))?.takeIf { valid.matches(it) }?.let {
            seen[before]=it
            return it
        }
        val value=hash(path)
        check(before==stamp(path)) { "校验期间资源发生变化，请重新启动" }
        seen[before]=value
        return value
    }
    fun commit() {
        if(seen.isEmpty() || seen.size>32768 || seen.all { entries.getProperty(it.key)==it.value })return
        // A cache write failure only costs an extra read on the next launch.
        runCatching {
            val next=Properties().apply { putAll(seen) }
            Files.createDirectories(file.parent)
            AtomicFiles.properties(file,next)
        }
    }
    private companion object { val valid=Regex("[0-9a-f]{64}") }
}
