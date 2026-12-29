package com.example.limbuszhcn.mods

import com.example.limbuszhcn.storage.AtomicFiles
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/** One cold-start selection. Neither the shipped face nor a running guest's atlas is rewritten. */
internal object GameFonts {
    const val BODY=1
    const val TITLE=2
    const val BOTH=BODY or TITLE
    val formats=setOf("ttf","otf","ttc")
    private val stagedName=Regex("bybus-[0-9a-f]{64}[.](ttf|otf|ttc)")
    private const val POINTER="bybus-fonts.txt"

    fun validate(target:String,path:Path) {
        require(target in formats.map { "font.$it" } && Files.size(path) in 100L..(64L shl 20)) {
            "独立字体无效或超过 64 MB"
        }
        val supported=runCatching {
            FileChannel.open(path,StandardOpenOption.READ).use { file ->
                // Read just the table directory and cmap. Mapping the entire import keeps
                // it open during the atomic package move on some file systems.
                val prefix=file.block(0,16)
                val collection=prefix.getInt(0)==0x74746366 // ttcf
                require(collection==target.endsWith(".ttc"))
                val offset=if(collection) {
                    require(prefix.getInt(8) in 1..256)
                    prefix.getInt(12).also { require(it>=16) }
                } else 0
                val header=file.block(offset,12)
                val sig=header.getInt(0)
                require(sig==0x00010000 || sig==0x4f54544f)
                val count=header.u16(4)
                require(count in 4..256)
                val data=file.block(offset+12,16*count)
                val tables=(0 until count).associate { index ->
                    val pos=index*16
                    val start=data.getInt(pos+8)
                    val length=data.getInt(pos+12)
                    require(start>=0 && length>=0 && start.toLong()+length<=file.size())
                    data.getInt(pos) to (start to length)
                }
                require(tables.size==count && (0x676c7966 in tables || 0x43464620 in tables || 0x43464632 in tables))
                val (head,headSize)=tables.getValue(0x68656164)
                require(headSize>=54 && file.block(head+12,4).getInt(0)==0x5f0f3cf5)
                val (maxp,maxSize)=tables.getValue(0x6d617870)
                require(maxSize>=6)
                val glyphs=file.block(maxp+4,2).u16(0)
                val (start,size)=tables.getValue(0x636d6170)
                require(size in 4..(8 shl 20))
                val cmap=file.block(start,size)
                val entries=cmap.u16(2)
                require(entries in 1..256)
                (0 until entries).any { i ->
                    val p=4+8*i
                    val platform=cmap.u16(p)
                    val encoding=cmap.u16(p+2)
                    if(platform!=0 && !(platform==3 && (encoding==1 || encoding==10)))return@any false
                    val sub=cmap.getInt(p+4)
                    val map=cmap.duplicate().apply { position(sub) }.slice()
                    "中文汉译边狱巴士".count { map.glyph(it.code) in 1 until glyphs } >= 2
                }
            }
        }.getOrDefault(false)
        require(supported) { "独立字体损坏、格式不匹配或缺少常用汉字。TTC 使用首个字面。" }
    }

    private fun FileChannel.block(start:Int,length:Int):ByteBuffer {
        require(start>=0 && length>0 && start.toLong()+length<=size())
        val bytes=ByteBuffer.allocate(length)
        while(bytes.hasRemaining())require(read(bytes,start.toLong()+bytes.position())>0)
        bytes.flip()
        return bytes
    }

    private fun ByteBuffer.u16(at:Int)=getShort(at).toInt() and 0xffff
    // Unicode BMP segments and UCS-4 groups. Check the actual glyph, not just the range.
    private fun ByteBuffer.glyph(code:Int):Int {
        when(u16(0)) {
            4 -> {
                limit(u16(2))
                val n=u16(6)/2
                require(n>0 && 16+8*n<=limit())
                for(i in 0 until n) {
                    if(code>u16(14+2*i))continue
                    val start=u16(16+2*n+2*i)
                    if(code<start)return 0
                    val delta=u16(16+4*n+2*i)
                    val at=16+6*n+2*i
                    val shift=u16(at)
                    val raw=if(shift==0)code else u16(at+shift+2*(code-start))
                    return if(raw==0)0 else (raw+delta) and 0xffff
                }
            }
            12 -> {
                limit(getInt(4))
                val groups=getInt(12)
                require(groups in 1..((limit()-16)/12))
                var low=0
                var high=groups-1
                while(low<=high) {
                    val mid=(low+high) ushr 1
                    val at=16+mid*12
                    val first=getInt(at)
                    if(code<first)high=mid-1
                    else if(code>getInt(at+4))low=mid+1
                    else return getInt(at+8)+(code-first)
                }
            }
        }
        return 0
    }

    // A live guest can retain an existing font file. Reclaim unused files only
    // while staging the next cold launch, after the old guest has stopped.
    fun clearOverride(directory:Path) {
        if(Files.isRegularFile(directory.resolve(POINTER),NOFOLLOW_LINKS)) Files.deleteIfExists(directory.resolve(POINTER))
    }
    fun stageLive(store:ModStore) {
        val files=store.root.parent
        check(ExtensionGate.MODS.enabled(files)) { "请先启用 Mod" }
        check(prepare(store,files.resolve("translation-cache/runtime-font"),live=true)) {
            "字体校验失败，已保留之前的字体"
        }
        ExtensionRefresh.notify(files)
    }
    fun prepare(store:ModStore,directory:Path,live:Boolean=false):Boolean {
        val pointer=directory.resolve(POINTER)
        if(!live)Files.deleteIfExists(pointer)
        val names=mutableMapOf<Int,String>()
        var complete=true
        val items=store.list().filter { it.font!=null && it.enabled }
        if(items.isNotEmpty())Files.createDirectories(directory)
        for(item in items) {
            val asset=requireNotNull(item.font)
            val name=runCatching {
                val file=store.assetPath(item,asset)
                validate(asset.target,file)
                val base="bybus-${asset.sha256}."+asset.target.substringAfterLast('.')
                require(stagedName.matches(base))
                val dest=directory.resolve(base)
                if(!Files.isRegularFile(dest,NOFOLLOW_LINKS) || ModStore.digest(dest)!=asset.sha256) {
                    val temp=Files.createTempFile(directory,".bybus-",".tmp")
                    try {
                        Files.copy(file,temp,java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                        require(ModStore.digest(temp)==asset.sha256)
                        AtomicFiles.move(temp,dest,true)
                    } finally { Files.deleteIfExists(temp) }
                }
                base
            }.getOrElse { complete=false; "" }
            if(name.isEmpty())continue
            if(item.fontRoles and BODY!=0)names[BODY]=name
            if(item.fontRoles and TITLE!=0)names[TITLE]=name
        }
        if(!complete && live)return false
        if(names.isEmpty() && live)clearOverride(directory)
        if(names.isNotEmpty()) {
            val temp=Files.createTempFile(directory,".bybus-",".tmp")
            try {
                Files.write(temp,listOf(names[BODY]?:"-",names[TITLE]?:"-"),Charsets.US_ASCII)
                AtomicFiles.move(temp,pointer,true)
            } finally { Files.deleteIfExists(temp) }
        }
        if(!live && Files.isDirectory(directory))Files.newDirectoryStream(directory).use { stream ->
            for(file in stream) {
                val name=file.fileName.toString()
                if(stagedName.matches(name) && name !in names.values && Files.isRegularFile(file,NOFOLLOW_LINKS))
                    Files.deleteIfExists(file)
            }
        }
        return complete
    }
}
