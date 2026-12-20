package com.example.limbuszhcn.mods

import com.example.limbuszhcn.mods.UnityArchive.FileEntry
import com.example.limbuszhcn.mods.UnityArchive.ObjectInfo
import com.example.limbuszhcn.mods.UnityArchive.Source
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.security.DigestOutputStream
import java.security.MessageDigest

/** File-backed, intentionally narrow parity path for a same-schema Android UnityFS pair.
 * No foreign script/shader, dependency reorder, cross-version graph rewrite, or partial output.
 * Disk holds all object bodies; heap holds bounded metadata and texture work buffers.
 */
internal object UnityArchiveFileAdapt {
    private const val CHUNK = 128 * 1024
    private const val RESERVE = 8L * 1024 * 1024
    private const val DISK_LIMIT = ModStore.MAX_PACKAGE
    private val ZERO = ByteArray(8)

    enum class Reason { ENGINE, DEPENDENCY_TABLE, SCRIPT_TABLE, TYPE_LAYOUT, OBJECT_GRAPH, STREAM, MEMORY, SPACE, READBACK }
    class Blocked(val reason:Reason,message:String):IllegalArgumentException(message)
    private inline fun check(ok:Boolean,reason:Reason,description:()->String) {
        if(!ok)throw Blocked(reason,description())
    }

    private data class Body(val source:Source,val row:ObjectInfo,val type:Int,val texture:Boolean)
    private data class Entry(val source:Source,val info:FileEntry)
    private data class Snapshot(val size:Long,val modified:java.nio.file.attribute.FileTime,val key:Any?)

    /** Guard the exact logical bytes emitted by the writer, not just the entry lengths and table offsets. */
    private class EntryReadback {
        private val expected=linkedMapOf<FileEntry,ByteArray>()
        fun emit(info:FileEntry,sink:OutputStream,write:(OutputStream)->Unit) {
            require(info !in expected)
            val hash=MessageDigest.getInstance("SHA-256")
            write(DigestOutputStream(sink,hash)) // The enclosing writer owns the shared sink.
            expected[info]=hash.digest()
        }

        fun requireExact(source:Source,transfer:ByteArray) {
            check(source.entries()==expected.keys.toList(),Reason.READBACK) { "转换结果的资源条目组合已变，未启用" }
            for((entry,digest) in expected) {
                val hash=MessageDigest.getInstance("SHA-256")
                var offset=0L
                while(offset<entry.length) {
                    val count=minOf(transfer.size.toLong(),entry.length-offset).toInt()
                    source.readEntry(entry.name,offset,transfer,count)
                    hash.update(transfer,0,count)
                    offset+=count
                }
                check(hash.digest().contentEquals(digest),Reason.READBACK) {
                    "转换结果的完整资源字节读回不一致，未启用"
                }
            }
        }
    }
    private fun snapshot(file:Path):Snapshot {
        val a=Files.readAttributes(file,BasicFileAttributes::class.java,NOFOLLOW_LINKS)
        require(a.isRegularFile && !a.isSymbolicLink)
        return Snapshot(a.size(),a.lastModifiedTime(),a.fileKey())
    }

    fun adapt(original:Path,incoming:Path,destination:Path) =
        adapt(original,incoming,destination) { Files.newOutputStream(it).buffered(CHUNK) }

    /** The output sink is injectable only for byte-transport regression fixtures. */
    internal fun adapt(original:Path,incoming:Path,destination:Path,writeCandidate:(Path)->OutputStream) {
        val output=destination.toAbsolutePath().normalize()
        val directory=requireNotNull(output.parent)
        require(Files.isDirectory(directory,NOFOLLOW_LINKS) && Files.notExists(output,NOFOLLOW_LINKS))
        val preBase=snapshot(original);val preMod=snapshot(incoming)
        val heap=Runtime.getRuntime().maxMemory()
        val blockLimit=minOf(16L*1024*1024,heap/16).toInt()
        val textureBudget=minOf(64L*1024*1024,heap/5)
        RandomAccessFile(original.toFile(),"r").use { old ->
            RandomAccessFile(incoming.toFile(),"r").use { next ->
                val base=Source(old,blockLimit);val mod=Source(next,blockLimit)
                val a=base.table;val b=mod.table
                check(base.fileEngine==mod.fileEngine && a.engine==b.engine && a.version==22 && b.version==22 &&
                    a.platform==13 && b.platform==13 && a.little && b.little,Reason.ENGINE) {
                    "大包流式转换需要同版本 Android Unity 资源"
                }
                check(a.externalTable().contentEquals(b.externalTable()),Reason.DEPENDENCY_TABLE) {
                    "完整资源的外部 CAB 引用表与 Android 原包不一致，未转换或替换"
                }
                check(a.scriptReferences()==b.scriptReferences(),Reason.SCRIPT_TABLE) {
                    "完整资源的脚本引用表与 Android 原包不一致，未转换或替换"
                }
                check(a.classes==b.classes && a.classes.indices.all { b.sameTypeAt(a,it) },Reason.TYPE_LAYOUT) {
                    "完整资源的序列化类型定义与 Android 原包不一致，未转换或替换"
                }
                check(base.cabName==mod.cabName,Reason.OBJECT_GRAPH) { "完整资源的主 CAB 标识不一致" }
                checkGraph(base);checkGraph(mod)
                val oldEntries=base.entries();val newEntries=mod.entries()
                check((base.singleCab||base.hasTextureStream) && (mod.singleCab||mod.hasTextureStream),Reason.STREAM) {
                    "大包流式转换只支持与主 CAB 唯一配对的 .resS"
                }
                val compat=UnityArchive.AdaptCompatibility(a,b) { was,item ->
                    val before=base.prefix(was,28);val after=mod.prefix(item,28)
                    (16 until 28).all { before[it]==after[it] }
                }
                val patches=compat.patches(rejectDroppedShader=true).associate { (obj,type) -> obj.pathId to (obj to type) }
                val copy=ByteArray(CHUNK);val compare=ByteArray(CHUNK)
                val originalStream=oldEntries.singleOrNull { it.name==base.cabName+".resS" }
                val incomingStream=newEntries.singleOrNull { it.name==mod.cabName+".resS" }
                val sameStream by lazy {
                    incomingStream==null || originalStream!=null && originalStream.length==incomingStream.length &&
                        sameEntry(base,mod,incomingStream,copy,compare)
                }
                val contents=ArrayList<Body>(a.objects.size+patches.size)
                for (o in a.objects) {
                    if(o.classId==48)mod.objects[o.pathId]?.let { shader ->
                        // The older small conversion intentionally restores Android
                        // shaders. Do not newly enable a partial large Android pack
                        // when its author actually changed an existing shader.
                        check(shader.classId==48 && shader.type==o.type && shader.size==o.size &&
                            sameObject(base,o,mod,shader,copy,compare),Reason.OBJECT_GRAPH) {
                            "整包改动了现有 Android 着色器，未截取其他部分启用"
                        }
                    }
                    val patch=patches[o.pathId]
                    if(patch==null)contents+=Body(base,o,o.type,false)
                    else {
                        val (h,type)=patch
                        check(type==o.type && h.type==type,Reason.TYPE_LAYOUT) { "现有对象的 Android 类型布局发生变化" }
                        if(o.classId==114) {
                            val was=base.prefix(o,28);val now=mod.prefix(h,28)
                            check(was.size==28 && now.size==28 && (0 until 12).all { was[it]==now[it] } &&
                                (16 until 28).all { was[it]==now[it] },Reason.OBJECT_GRAPH) { "现有组件的所属对象或脚本引用发生变化" }
                        }
                        // Existing Android textures with identical serialized and stream
                        // bytes do not need conversion. This includes native format 65;
                        // a modified 65 object is still rejected by the normalizer.
                        if(o.classId==28 && o.size==h.size && sameStream && sameObject(base,o,mod,h,copy,compare))
                            contents+=Body(base,o,type,false)
                        else contents+=Body(mod,h,type,h.classId==28)
                    }
                }
                for ((id,pair) in patches) if (id !in base.objects) {
                    val (o,type)=pair
                    check(o.type==type,Reason.TYPE_LAYOUT) { "新增对象的 Android 类型布局不一致" }
                    if(o.classId==48) {
                        // Only an exact alias of current original Android bytes is allowed.
                        val exact=a.objects.firstOrNull { it.classId==48 && it.type==type && it.size==o.size && o.size>0 &&
                            sameObject(base,it,mod,o,copy,compare) }
                        check(exact!=null,Reason.OBJECT_GRAPH) { "新增着色器与 Android 原包没有逐字节匹配项" }
                        contents+=Body(base,requireNotNull(exact).copy(pathId=id),type,false)
                    } else contents+=Body(mod,o,type,o.classId==28)
                }
                check(contents.size in 1..100000,Reason.OBJECT_GRAPH) { "转换后的对象数量超出上限" }
                val entries=linkedMapOf<String,Entry>()
                oldEntries.forEach { entries[it.name]=Entry(base,it) }
                newEntries.filter{it.name!=mod.cabName}.forEach { entry ->
                    val before=entries[entry.name]
                    // A partial incoming CAB cannot replace an old sidecar that a
                    // retained object may still index at its old byte offsets.
                    if(before!=null && contents.any{it.source===base})
                        check(sameStream,Reason.STREAM) {
                            "保留对象还可能引用原纹理流，不能替换不同的 .resS"
                        }
                    entries[entry.name]=Entry(mod,entry)
                }
                val roughBody=contents.sumOf { align8(it.row.size.toLong()) }
                val sidecars=entries.values.filter { it.info.name!=base.cabName }.sumOf { it.info.length }
                // Upper estimate is not a permission to allocate: writing is bounded again
                // after every normalized row and after the final length is known.
                check(roughBody>0 && roughBody+sidecars<=DISK_LIMIT,Reason.SPACE) { "整包转换超过磁盘处理上限" }
                space(directory,roughBody*2+sidecars)
                var spool:Path?=null;var pending:Path?=null
                try {
                    val body=Files.createTempFile(directory,"unity-adapt-body-",".tmp").also { spool=it }
                    var bodySize=0L
                    val probe=StreamMarker()
                    val rows=ArrayList<ObjectInfo>(contents.size)
                    Files.newOutputStream(body).buffered(CHUNK).use { raw ->
                        val sink=object:OutputStream(){
                            override fun write(n:Int){probe.write(n);raw.write(n)}
                            override fun write(b:ByteArray,off:Int,len:Int){probe.write(b,off,len);raw.write(b,off,len)}
                        }
                        for(part in contents) {
                            val row=part.row
                            check(row.size>0,Reason.OBJECT_GRAPH) { "完整资源包含空对象" }
                            fun reserve(count:Int) {
                                val needed=align8(bodySize+count)-bodySize
                                check(bodySize+needed<=DISK_LIMIT,Reason.SPACE) { "转换后的对象数据超过磁盘写入限额" }
                                if(part.texture) space(directory,needed)
                            }
                            val count=if(part.texture) {
                                check(row.size<=minOf(16L*1024*1024,textureBudget),Reason.MEMORY) { "单张纹理超过转换内存预算" }
                                UnityTexture.writeNormalizedBounded(part.source.bytes(row),a.trees[part.type],true,
                                    part.source::resolveStream,textureBudget,::reserve,sink)
                            } else {
                                reserve(row.size)
                                copyObject(part.source,row,sink,copy)
                                row.size
                            }
                            val aligned=align8(bodySize+count)
                            // Preserve original table ordering and 8-byte alignment.
                            rows+=row.copy(type=part.type,start=bodySize.toInt(),size=count)
                            sink.write(ZERO,0,(aligned-bodySize-count).toInt())
                            bodySize=aligned
                        }
                    }
                    require(Files.size(body)==bodySize)
                    val cabHeader=a.filePatchPrefix(rows,bodySize)
                    val headerProbe=StreamMarker();headerProbe.write(cabHeader)
                    // As in the in-memory path, do not prune an original resource stream
                    // until all final serialized objects have stopped naming a .resS.
                    if(base.hasTextureStream && mod.singleCab && !probe.found && !headerProbe.found)
                        entries.remove(base.cabName+".resS")
                    val main=entries.getValue(base.cabName)
                    val finalEntries=entries.values.map { if (it.info.name==base.cabName)
                        main.info.copy(length=cabHeader.size+bodySize) else it.info }
                    val prefix=UnityArchive.fileBundlePrefix(base.fileVersion,base.filePlayer,base.fileEngine,finalEntries)
                    val length=prefix.size+finalEntries.sumOf { it.length }
                    space(directory,length)
                    val out=Files.createTempFile(directory,"unity-adapt-output-",".tmp").also { pending=it }
                    val readback=EntryReadback()
                    writeCandidate(out).use { sink ->
                        sink.write(prefix)
                        for(info in finalEntries)readback.emit(info,sink){ entry ->
                            if(info.name==base.cabName) {
                                entry.write(cabHeader)
                                Files.newInputStream(body).use { input ->
                                    while(true) {
                                        val n=input.read(copy)
                                        if(n<0)break
                                        entry.write(copy,0,n)
                                    }
                                }
                            } else entries.getValue(info.name).source.copyEntry(info.name,entry,copy)
                        }
                    }
                    require(Files.size(out)==length)
                    RandomAccessFile(out.toFile(),"r").use { f ->
                        val checked=Source(f,blockLimit)
                        require(checked.entries()==finalEntries && checked.table.platform==13 &&
                            checked.table.externalTable().contentEquals(a.externalTable()) &&
                            checked.table.scriptReferences()==a.scriptReferences())
                        require(rows.size==checked.table.objects.size && rows.zip(checked.table.objects).all { (expected,observed) ->
                            expected.copy(start=expected.start+cabHeader.size)==observed
                        })
                        readback.requireExact(checked,copy)
                    }
                    require(snapshot(original)==preBase && snapshot(incoming)==preMod) { "转换期间原包发生变化" }
                    Files.move(out,output) // no replace; the activation's private generation is committed separately
                } finally {
                    try { pending?.let { Files.deleteIfExists(it) } }
                    finally { spool?.let { Files.deleteIfExists(it) } }
                }
            }
        }
    }

    private fun checkGraph(source:Source) {
        var end=0L
        for(o in source.table.objects.sortedBy { it.start }) {
            check(o.pathId!=0L && o.start>=end && o.size>0,Reason.OBJECT_GRAPH) { "完整资源的对象边界无效" }
            end=o.start.toLong()+o.size
        }
    }
    private fun align8(n:Long)=(n+7) and -8L
    private fun space(root:Path,length:Long) = check(Files.getFileStore(root).usableSpace>=length+RESERVE,Reason.SPACE) {
        "可用磁盘空间不足以暂存完整资源"
    }
    private fun copyObject(source:Source,o:ObjectInfo,sink:OutputStream,buffer:ByteArray) {
        var at=0
        while(at<o.size) {
            val n=minOf(buffer.size,o.size-at)
            source.readObject(o,at,buffer,n);sink.write(buffer,0,n);at+=n
        }
    }
    private fun sameObject(base:Source,was:ObjectInfo,mod:Source,next:ObjectInfo,a:ByteArray,b:ByteArray):Boolean {
        var at=0
        while(at<was.size) {
            val n=minOf(a.size,was.size-at)
            base.readObject(was,at,a,n);mod.readObject(next,at,b,n)
            if((0 until n).any{a[it]!=b[it]})return false
            at+=n
        }
        return true
    }
    private fun sameEntry(base:Source,mod:Source,entry:FileEntry,a:ByteArray,b:ByteArray):Boolean {
        var at=0L
        while(at<entry.length) {
            val n=minOf(a.size.toLong(),entry.length-at).toInt()
            base.readEntry(entry.name,at,a,n);mod.readEntry(entry.name,at,b,n)
            if((0 until n).any{a[it]!=b[it]})return false
            at+=n
        }
        return true
    }
    private class StreamMarker:OutputStream() {
        private val suffix=".ress"
        private var match=0
        var found=false;private set
        override fun write(n:Int) {
            if(found)return
            val value=n and 0xff
            if ((if(match==0)value else value or 0x20)==suffix[match].code) {
                if(++match==suffix.length)found=true
            } else match=if(value=='.'.code)1 else 0
        }
        override fun write(b:ByteArray,off:Int,len:Int) {
            if(found)return
            for(i in off until off+len) { write(b[i].toInt());if(found)return }
        }
    }
}
