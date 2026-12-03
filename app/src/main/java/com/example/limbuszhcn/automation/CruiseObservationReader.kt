package com.example.limbuszhcn.automation

import org.json.JSONObject
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

/** One immutable observation. Atomic file replacement invalidates it even at equal size/time. */
internal class CruiseObservationReader(private val path:Path,
    private val attributes:(Path)->BasicFileAttributes={Files.readAttributes(it,BasicFileAttributes::class.java)}) {
    private var signature:Stamp?=null
    private var cached:JSONObject?=null
    private data class Stamp(val key:Any?,val size:Long,val modified:java.nio.file.attribute.FileTime)
    private fun stamp():Stamp?=try {
        attributes(path).let {if(it.isRegularFile)Stamp(it.fileKey(),it.size(),it.lastModifiedTime()) else null}
    }catch(_:java.nio.file.NoSuchFileException){null}
    fun read():JSONObject? {
        val before=stamp()
        if(before==null){signature=null;cached=null;return null}
        require(before.size<=4L*AalcImport.MAX_BYTES){"运行快照过大"}
        if(before.key!=null&&before==signature)return cached
        val next=JSONObject(path.toFile().readText(Charsets.UTF_8))
        require(next.optInt("schema")==1){"运行快照版本不支持"}
        if(before!=stamp()){signature=null;cached=null;return null}
        signature=before;cached=next;return next
    }
}
