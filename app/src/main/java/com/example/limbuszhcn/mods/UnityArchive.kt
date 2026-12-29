package com.example.limbuszhcn.mods

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Path
import java.io.RandomAccessFile
import java.io.OutputStream
import java.nio.file.Files
import org.apache.commons.compress.compressors.lz4.BlockLZ4CompressorInputStream
import org.tukaani.xz.LZMAInputStream

/** UnityFS and serialized-object adapter. Originals are always immutable inputs.
 * Format reference: UnityPy (MIT), BundleFile/SerializedFile/ObjectReader.
 * Versions outside the qualified format fail before an activation is committed.
 */
internal object UnityArchive {
    const val MAX_BYTES = 64 * 1024 * 1024
    // Logical address space on disk, not an allocation allowance. A .resS stream
    // can be much larger than its serialized object table or a rendering frame.
    private const val MAX_STREAM_BYTES = ModStore.MAX_PACKAGE
    private const val MAX_INFLATED_WORK = 1536L * 1024 * 1024
    fun rewriteByteBudget(): Long = minOf(MAX_BYTES.toLong(), Runtime.getRuntime().maxMemory()/6)
    internal class RewriteMemoryExceeded(message:String):IllegalArgumentException(message)
    data class Entry(val name: String, val flags: Int, val bytes: ByteArray)
    data class Bundle(val version: Int, val player: String, val engine: String, val entries: List<Entry>)
    data class Patch(val pathId: Long, val typeIndex: Int?, val bytes: ByteArray)

    internal class Reader(val bytes: ByteArray, var little: Boolean = false) {
        var pos = 0
        fun take(n: Int): ByteArray { require(pos in 0..bytes.size && n >= 0 && n <= bytes.size - pos) { "Mod 资源被截断" }; return bytes.copyOfRange(pos, pos + n).also { pos += n } }
        fun skip(n: Int) { require(pos in 0..bytes.size && n >= 0 && n <= bytes.size - pos); pos += n }
        fun align(n: Int = 4) { skip((n - pos % n) % n) }
        fun u8() = take(1)[0].toInt() and 255
        fun int() = ByteBuffer.wrap(take(4)).order(order()).int
        fun long() = ByteBuffer.wrap(take(8)).order(order()).long
        fun short() = ByteBuffer.wrap(take(2)).order(order()).short.toInt() and 65535
        fun order() = if (little) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
        fun cstr(): String { val start = pos; while (pos < bytes.size && bytes[pos] != 0.toByte()) { pos++; require(pos - start <= 4096) }; require(pos < bytes.size); return bytes.copyOfRange(start, pos++).toString(Charsets.UTF_8) }
        fun count(max: Int): Int = int().also { require(it in 0..max) { "Mod 资源表大小无效" } }
    }

    private data class Block(val size: Int, val packed: Int, val flags: Int)
    private data class Node(val offset: Long, val length: Long, val flags: Int, val name: String)
    private data class Layout(val version: Int, val player: String, val engine: String,
        val bodyStart: Long, val blocks: List<Block>, val total: Long, val nodes: List<Node>)

    private fun layout(length: Long, read: (Long, Int) -> ByteArray, totalLimit: Long): Layout {
        require(length >= 32)
        val r = Reader(read(0, minOf(length, 8320L).toInt()))
        require(r.cstr() == "UnityFS") { "Expected a UnityFS bundle" }
        val version = r.int(); require(version in 6..8) { "Unsupported UnityFS version: $version" }
        val player = r.cstr(); val engine = r.cstr()
        require(r.long() == length) { "UnityFS file length mismatch" }
        val metaLimit = minOf(16L * 1024 * 1024, Runtime.getRuntime().maxMemory()/16).toInt()
        val packedInfo = r.count(metaLimit); val infoSize = r.count(metaLimit)
        val flags = r.int(); require(flags and 0x40 != 0 && flags and 0x400 == 0)
        if (aligned(version, engine)) r.align(16)
        val tail = flags and 0x80 != 0
        val infoAt = if (tail) length - packedInfo else r.pos.toLong()
        require(infoAt >= r.pos && packedInfo.toLong() <= length - infoAt)
        val info = Reader(unpack(read(infoAt, packedInfo), infoSize, flags))
        var bodyStart = r.pos.toLong() + if (tail) 0 else packedInfo
        if (flags and 0x200 != 0) bodyStart = (bodyStart + 15) and -16L
        info.skip(16)
        val blocks = List(info.count(65536)) {
            val block = Block(info.count(Int.MAX_VALUE), info.count(Int.MAX_VALUE), info.short())
            require(block.size > 0 && block.packed > 0 && (block.flags and 63 != 0 || block.size == block.packed)) {
                "UnityFS 数据块长度无效"
            }
            block
        }
        val total = blocks.sumOf { it.size.toLong() }
        require(total in 1..totalLimit) {
            val operation = if (totalLimit == MAX_STREAM_BYTES) "分块读取" else "整包转换"
            "UnityFS 展开后约 ${(total+1048575)/1048576} MiB，${operation}上限为 ${totalLimit/1048576} MiB"
        }
        val dataEnd = if (tail) infoAt else length
        require(bodyStart <= dataEnd && blocks.sumOf { it.packed.toLong() } <= dataEnd - bodyStart)
        val nodes = List(info.count(16384)) { Node(info.long(), info.long(), info.int(), info.cstr()) }
        val padding = info.bytes.size - info.pos
        require(padding == 0 || (flags and 0x200 != 0 && padding in 1..15 && info.take(padding).all { it == 0.toByte() }))
        require(nodes.isNotEmpty() && nodes.map { it.name }.distinct().size == nodes.size)
        var lastEnd = 0L
        for (node in nodes.sortedBy { it.offset }) {
            require(node.offset in 0..total && node.length in 0..(total - node.offset))
            if (node.length > 0) {
                require(node.offset >= lastEnd)
                lastEnd = node.offset + node.length
            }
        }
        return Layout(version, player, engine, bodyStart, blocks, total, nodes)
    }

    // The import check holds at most one compressed block and its decoded bytes.
    // Preparing a rewritten bundle still has a separate, lower heap budget.
    fun checkFile(path: Path) {
        RandomAccessFile(path.toFile(), "r").use { file ->
            fun read(at: Long, count: Int): ByteArray = ByteArray(count).also { file.seek(at); file.readFully(it) }
            val layout = layout(file.length(), ::read, MAX_STREAM_BYTES)
            val blockBudget = minOf(MAX_BYTES.toLong(), Runtime.getRuntime().maxMemory()/8)
            var pos = layout.bodyStart
            for (block in layout.blocks) {
                val compression = block.flags and 63
                if (compression == 0) {
                    require(block.size == block.packed)
                } else {
                    require(block.size <= blockBudget && block.packed <= blockBudget)
                    unpack(read(pos, block.packed), block.size, block.flags)
                }
                pos += block.packed
            }
        }
    }

    /** Canonical hash of logical entries, independent of cache compression and block placement. */
    fun entryContentDigest(path: Path): String = RandomAccessFile(path.toFile(), "r").use { file ->
        fun range(at: Long, count: Int) = ByteArray(count).also { file.seek(at); file.readFully(it) }
        val archive = layout(file.length(), ::range, MAX_STREAM_BYTES)
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        val starts = LongArray(archive.blocks.size + 1)
        val packed = LongArray(archive.blocks.size + 1)
        packed[0] = archive.bodyStart
        archive.blocks.forEachIndexed { i, b ->
            require(b.size > 0 && b.packed > 0)
            starts[i + 1] = starts[i] + b.size
            packed[i + 1] = packed[i] + b.packed
        }
        val budget = minOf(MAX_BYTES.toLong(), Runtime.getRuntime().maxMemory()/8)
        val buffer = ByteArray(64 * 1024)
        var decodedIndex = -1
        var bytes = ByteArray(0)
        for (node in archive.nodes.sortedBy { it.name }) {
            val name = node.name.toByteArray(Charsets.UTF_8)
            digest.update(ByteBuffer.allocate(4).putInt(name.size).array())
            digest.update(name)
            digest.update(ByteBuffer.allocate(8).putLong(node.length).array())
            var pos = node.offset
            val end = pos + node.length
            if (end == pos) continue
            var i = starts.binarySearch(pos).let { if (it < 0) -it - 2 else it }
            while (pos < end) {
                val block = archive.blocks[i]
                val offset = (pos - starts[i]).toInt()
                val count = (minOf(starts[i + 1], end) - pos).toInt()
                if (block.flags and 63 == 0) {
                    require(block.size == block.packed)
                    file.seek(packed[i] + offset)
                    var left = count
                    while (left > 0) {
                        val n = minOf(left, buffer.size)
                        file.readFully(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        left -= n
                    }
                } else {
                    if (decodedIndex != i) {
                        require(block.packed <= budget && block.size <= budget)
                        bytes = unpack(range(packed[i], block.packed), block.size, block.flags)
                        decodedIndex = i
                    }
                    digest.update(bytes, offset, count)
                }
                pos += count
                i++
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Only reads bounded archive metadata; an imported asset was fully checked by checkFile. */
    /** A desktop archive may expand to hundreds of MB. Keep only the metadata,
     * one UnityFS block and the currently requested object in memory. */
    internal class Source @JvmOverloads constructor(private val file: RandomAccessFile,
        private val blockLimit: Int = 16*1024*1024) {
        init { require(blockLimit in 1..16*1024*1024) }
        private fun read(at: Long, n: Int) = ByteArray(n).also { file.seek(at);file.readFully(it) }
        // Virtual address space only. Only requested bounded chunks will be
        // decoded, never an allocation the size of the entire desktop pack.
        private val archive = layout(file.length(), ::read, MAX_STREAM_BYTES)
        private val node = archive.nodes.single { !it.name.endsWith(".resS",true) && !it.name.endsWith(".resource",true) }
        private val offsets = LongArray(archive.blocks.size + 1)
        private val encoded = LongArray(archive.blocks.size + 1)
        private var cached = -1
        private var block = ByteArray(0)
        val table: Serialized
        val objects: Map<Long,ObjectInfo>
        private var expanded = 0L
        init {
            encoded[0] = archive.bodyStart
            archive.blocks.forEachIndexed { i, b ->
                require(b.size > 0 && b.packed > 0)
                offsets[i+1] = offsets[i] + b.size
                encoded[i+1] = encoded[i] + b.packed
            }
            val header = Reader(range(0,48))
            val legacySize = header.int()
            header.int()
            val version = header.int()
            require(version in 17..22)
            header.skip(8)
            val bytes = if (version >= 22) header.int() else legacySize
            require(bytes in 1..(12*1024*1024))
            table = Serialized(range(0,bytes + if (version >= 22) 48 else 20),node.length)
            require(table.objects.size <= 100000)
            objects = table.objects.associateBy { it.pathId }
        }
        val cabName get()=node.name
        val singleCab get()=archive.nodes.size==1
        fun prefix(o:ObjectInfo, limit:Int)=range(o.start,minOf(o.size,limit))
        fun sameStreams(other:Source):Boolean {
            val external=archive.nodes.filter { it!=node }
            val originals=other.archive.nodes.filter { it!=other.node }
            if(external.size!=originals.size || external.sumOf { it.length.toLong() }>64L*1024*1024)return false
            return external.all { stream ->
                val old=originals.singleOrNull { it.name==stream.name && it.length==stream.length } ?:return@all false
                (0 until stream.length.toInt() step 262144).all { pos ->
                    val count=minOf(262144,stream.length.toInt()-pos)
                    range(pos,count,stream).contentEquals(other.range(pos,count,old))
                }
            }
        }
        val hasTextureStream get()=archive.nodes.size==2 && archive.nodes.count{it.name==node.name+".resS"}==1
        fun validateTextureStream(path:String,offset:Long,size:Int) {
            val name=node.name+".resS"
            require(path=="archive:/$cabName/$name" || path==name)
            val stream=archive.nodes.single { it.name==name }
            require(size in 1..16*1024*1024 && offset>=0 && offset<=stream.length-size)
        }
        fun texture(path:String, offset:Long, size:Int):ByteArray {
            // Resolve only an embedded stream paired to this exact CAB.
            val name=node.name+".resS"
            require(path=="archive:/${node.name}/$name" || path==name)
            val stream=archive.nodes.single { it.name==name }
            require(offset in 0..Int.MAX_VALUE.toLong() && size in 1..(16*1024*1024))
            return range(offset.toInt(),size,stream)
        }
        private fun range(start:Int, count:Int, node:Node=this.node):ByteArray {
            require(count in 0..(16*1024*1024))
            return ByteArray(count).also { readRange(start.toLong(), it, count, node) }
        }
        private fun readRange(start:Long, out:ByteArray, count:Int, node:Node) {
            require(start >= 0 && start<=node.length && count in 0..out.size && count<=node.length-start)
            var done = 0
            while(done<count) {
                val pos=node.offset+start+done
                val i=offsets.binarySearch(pos).let { if(it>=0) it else -it-2 }
                val b=archive.blocks[i]
                val offset=(pos-offsets[i]).toInt()
                val n=minOf(count-done,b.size-offset)
                if (b.flags and 63 == 0) {
                    // Raw blocks can occupy almost the entire file. Seek straight
                    // to the requested bytes instead of materializing the block.
                    file.seek(encoded[i]+offset)
                    file.readFully(out,done,n)
                } else {
                    if(cached!=i) {
                        if(b.size>blockLimit || b.packed>blockLimit)
                            throw RewriteMemoryExceeded("UnityFS 数据块超出转换内存预算")
                        expanded += b.size
                        require(expanded<=MAX_INFLATED_WORK)
                        block = unpack(read(encoded[i],b.packed),b.size,b.flags)
                        cached=i
                    }
                    block.copyInto(out,done,offset,offset+n)
                }
                done+=n
            }
        }
        internal val fileVersion get() = archive.version
        internal val filePlayer get() = archive.player
        internal val fileEngine get() = archive.engine
        internal fun entries() = archive.nodes.map { FileEntry(it.name, it.flags, it.length) }
        internal fun readObject(o:ObjectInfo, offset:Int, sink:ByteArray, count:Int) {
            require(offset>=0 && offset<=o.size && count in 0..o.size-offset)
            readRange(o.start.toLong()+offset,sink,count,node)
        }
        internal fun resolveStream(path:String,offset:Long,count:Int):ByteArray {
            val sidecar=node.name+".resS"
            require(path==sidecar || path=="archive:/${node.name}/$sidecar") { "纹理未引用同一主 CAB 的 .resS" }
            val chosen=archive.nodes.singleOrNull { it.name==sidecar }
            requireNotNull(chosen) { "缺少纹理资源：$path" }
            require(count in 1..16*1024*1024)
            return ByteArray(count).also { readRange(offset,it,count,chosen) }
        }
        internal fun copyEntry(name:String,sink:OutputStream,buffer:ByteArray) {
            require(buffer.isNotEmpty())
            val chosen=archive.nodes.single { it.name==name }
            var at=0L
            while(at<chosen.length) {
                val n=minOf(buffer.size.toLong(),chosen.length-at).toInt()
                readRange(at,buffer,n,chosen)
                sink.write(buffer,0,n);at+=n
            }
        }
        internal fun readEntry(name:String,offset:Long,out:ByteArray,count:Int) =
            readRange(offset,out,count,archive.nodes.single{it.name==name})
        fun bytes(o:ObjectInfo):ByteArray {
            val payloadLimit=16*1024*1024
            if(o.size<=payloadLimit)return range(o.start,o.size)
            // Unity's 16 MiB pixel window and the small serialized Texture2D
            // header are separate budgets. Keep every other node and external
            // stream at its old bound; only a row owned by this exact CAB gets
            // the existing appearance preflight's 4 KiB header allowance.
            require(o.classId==28 && o.size<=payloadLimit+4096 && objects[o.pathId]==o)
            return ByteArray(o.size).also { readRange(o.start.toLong(),it,o.size,node) }
        }
        fun name(o:ObjectInfo):String {
            val raw=range(o.start,minOf(o.size,168))
            val length=Reader(raw,table.little).int()
            return if(length in 1..160 && length<=raw.size-4) String(raw,4,length,Charsets.UTF_8) else ""
        }
    }

    fun expandedSize(path: Path): Long = RandomAccessFile(path.toFile(), "r").use { file ->
        fun read(at: Long, count: Int) = ByteArray(count).also { file.seek(at); file.readFully(it) }
        layout(file.length(), ::read, MAX_STREAM_BYTES).total
    }

    /** Read only the bounded UnityFS directory, not the resource graph or shader bytes. */
    fun cabHeaders(path:Path):List<String> = RandomAccessFile(path.toFile(),"r").use { file ->
        fun read(at:Long,n:Int)=ByteArray(n).also{file.seek(at);file.readFully(it)}
        layout(file.length(),::read,MAX_STREAM_BYTES).nodes.map{it.name}
            .filter{it.matches(Regex("CAB-[a-fA-F0-9]{32}"))}
    }

    fun read(bytes: ByteArray): Bundle {
        require(bytes.size in 32..MAX_BYTES && bytes.size <= Runtime.getRuntime().maxMemory()/6)
        fun range(at: Long, count: Int) = bytes.copyOfRange(at.toInt(), at.toInt() + count)
        val layout = layout(bytes.size.toLong(), ::range, rewriteByteBudget())
        val data = ByteArray(layout.total.toInt())
        var src = layout.bodyStart
        var dst = 0
        for (block in layout.blocks) {
            val decoded = unpack(range(src, block.packed), block.size, block.flags)
            decoded.copyInto(data, dst)
            src += block.packed
            dst += block.size
        }
        return Bundle(layout.version, layout.player, layout.engine, layout.nodes.map {
            Entry(it.name, it.flags, data.copyOfRange(it.offset.toInt(), (it.offset + it.length).toInt()))
        })
    }

    private fun aligned(version: Int, engine: String): Boolean = version >= 7 ||
        Regex("2019\\.4\\.(\\d+)").find(engine)?.groupValues?.get(1)?.toIntOrNull()?.let { it >= 15 } == true

    private fun unpack(input: ByteArray, expected: Int, flags: Int): ByteArray {
        require(expected <= MAX_BYTES)
        if (flags and 63 == 0) { require(input.size == expected); return input }
        val stream = when (flags and 63) {
            1 -> { require(input.size >= 5); val dict = ByteBuffer.wrap(input, 1, 4).order(ByteOrder.LITTLE_ENDIAN).int
                require(dict.toLong() in 1L..minOf(MAX_BYTES.toLong(), Runtime.getRuntime().maxMemory()/8)); LZMAInputStream(ByteArrayInputStream(input, 5, input.size - 5), expected.toLong(), input[0], dict) }
            2, 3 -> BlockLZ4CompressorInputStream(ByteArrayInputStream(input))
            else -> error("不支持的 UnityFS 压缩类型：${flags and 63}")
        }
        return stream.use { val out = ByteArray(expected); var n = 0
            while (n < out.size) { val read = it.read(out, n, out.size - n); require(read > 0) { "资源解压不完整" }; n += read }
            require(it.read() == -1) { "资源解压长度超出声明" }; out }
    }

    fun write(bundle: Bundle): ByteArray {
        val total = bundle.entries.sumOf { it.bytes.size.toLong() }; require(total in 1..MAX_BYTES.toLong())
        val meta = ByteArrayOutputStream(); val m = DataOutputStream(meta)
        m.write(ByteArray(16)); val blocks = (total + 131071) / 131072; m.writeInt(blocks.toInt())
        var remaining = total.toInt()
        repeat(blocks.toInt()) { val count = minOf(remaining, 131072); m.writeInt(count); m.writeInt(count); m.writeShort(0); remaining -= count }
        m.writeInt(bundle.entries.size); var offset = 0L
        bundle.entries.forEach { m.writeLong(offset); m.writeLong(it.bytes.size.toLong()); m.writeInt(it.flags); m.write(it.name.toByteArray()); m.writeByte(0); offset += it.bytes.size }
        val out = ByteArrayOutputStream(); val w = DataOutputStream(out)
        fun text(s: String) { w.write(s.toByteArray(Charsets.UTF_8)); w.writeByte(0) }
        text("UnityFS"); w.writeInt(bundle.version); text(bundle.player); text(bundle.engine)
        val sizeAt = out.size(); w.writeLong(0); w.writeInt(meta.size()); w.writeInt(meta.size()); w.writeInt(64)
        if (aligned(bundle.version, bundle.engine)) while (out.size() % 16 != 0) w.writeByte(0)
        meta.writeTo(out)
        val bytes=ByteArray(Math.addExact(out.size(),total.toInt()))
        out.toByteArray().copyInto(bytes)
        var pos=out.size()
        bundle.entries.forEach { it.bytes.copyInto(bytes,pos);pos+=it.bytes.size }
        ByteBuffer.wrap(bytes).putLong(sizeAt,bytes.size.toLong())
        return bytes
    }

    internal data class FileEntry(val name:String,val flags:Int,val length:Long)
    internal data class ObjectInfo(val pathId: Long, val type: Int, val classId: Int, val start: Int, val size: Int)
    internal class Serialized(val input: ByteArray, serializedSize: Long = input.size.toLong()) {
        val version: Int
        val headerSize: Int
        val little: Boolean
        val engine: String
        val platform: Int
        val platformAt: Int
        val objects: List<ObjectInfo>
        val classes: List<Int>
        val trees: List<UnityTypeTree?>
        private val typeStarts = ArrayList<Int>()
        private val tableAt: Int
        private val tableEnd: Int
        private val metaEnd: Int
        init {
            val r = Reader(input); var metaSize = r.int(); var fileSize = r.int().toLong() and 0xffffffffL
            version = r.int(); var dataOffset = r.int().toLong() and 0xffffffffL
            require(version in 17..22) { "序列化资源版本未适配：$version" }
            val endian = r.u8(); require(endian in 0..1); little = endian == 0; r.skip(3)
            if (version >= 22) { metaSize = r.int(); fileSize = r.long(); dataOffset = r.long(); r.skip(8) }
            headerSize = r.pos; require(metaSize > 0 && metaSize <= input.size - headerSize); metaEnd = headerSize + metaSize
            require(fileSize == serializedSize && metaSize > 0 && dataOffset in metaEnd.toLong()..fileSize)
            r.little = little; engine = r.cstr(); platformAt = r.pos; platform = r.int()
            val typeTree = r.u8() != 0
            val parsedTrees = mutableListOf<UnityTypeTree?>()
            classes = List(r.count(4096)) {
                typeStarts.add(r.pos)
                val id = r.int(); r.skip(3); if (id == 114) r.skip(16); r.skip(16)
                if (typeTree) {
                    parsedTrees += UnityTypeTree.read(r, version)
                    if (version >= 21) r.skip(Math.multiplyExact(r.count(4096), 4))
                } else parsedTrees += null
                id
            }
            trees = parsedTrees
            tableAt = r.pos
            objects = List(r.count(1000000)) {
                r.align(); val id = r.long(); val relative = if (version >= 22) r.long() else r.int().toLong() and 0xffffffffL
                val size = r.count(MAX_BYTES); val type = r.int()
                require(type in classes.indices && relative >= 0 && relative <= fileSize - dataOffset && size <= fileSize - dataOffset - relative)
                ObjectInfo(id, type, classes[type], (dataOffset + relative).toInt(), size)
            }
            tableEnd = r.pos; require(tableEnd <= metaEnd && objects.map { it.pathId }.distinct().size == objects.size)
        }
        internal fun updateTypeDigest(digest:java.security.MessageDigest) {
            digest.update(input,headerSize,tableAt-headerSize)
        }
        fun sameTypeAt(base:Serialized,index:Int):Boolean {
            if(index !in typeStarts.indices || index !in base.typeStarts.indices)return false
            val start=typeStarts[index]
            val original=base.typeStarts[index]
            val size=(typeStarts.getOrNull(index+1)?:tableAt)-start
            return size==(base.typeStarts.getOrNull(index+1)?:base.tableAt)-original &&
                (0 until size).all{input[start+it]==base.input[original+it]}
        }
        fun typesExtend(base:Serialized):Boolean {
            if(classes.size !in base.classes.size..base.classes.size+1 || base.classes.isEmpty())return false
            val oldStart=base.typeStarts.first()
            val start=typeStarts.first()
            val len=base.tableAt-oldStart
            val end=typeStarts.getOrNull(base.classes.size)?:tableAt
            return end-start==len && (0 until len).all{input[start+it]==base.input[oldStart+it]}
        }
        // Some Unity exporters store the common "AABB" name in the local string
        // pool. Only art schemas may differ in how a field name is encoded.
        fun sameVisualSchema(base:Serialized):Boolean {
            if (version!=22 || base.version!=22 || !little || !base.little ||
                classes!=base.classes || classes.isEmpty()) return false
            return classes.indices.all { i ->
                if (sameTypeAt(base,i)) true
                else if (classes[i] !in setOf(43,74,213) || trees[i]==null || base.trees[i]==null) false
                else {
                    val x=input.copyOfRange(typeStarts[i],typeStarts.getOrNull(i+1) ?: tableAt)
                    val y=base.input.copyOfRange(base.typeStarts[i],base.typeStarts.getOrNull(i+1) ?: base.tableAt)
                    AndroidVisualPair.sameArtType(x,y)
                }
            }
        }
        fun scriptReferences():List<Long> {
            val r=Reader(input,little)
            r.skip(tableEnd)
            return List(r.count(4096)){require(r.int()==1);r.align();r.long().also{require(it!=0L)}}
        }
        fun isAudioEmitter(index:Int,script:Long):Boolean {
            if(classes[index]!=114)return false
            val r=Reader(input,little)
            r.skip(typeStarts[index]+5)
            val slot=r.short()
            // Unity script identity and serialized type hash, independent of
            // the mod name, appearance, game object path and texture hashes.
            return scriptReferences().getOrNull(slot)==script &&
                r.take(32).joinToString(""){"%02x".format(it)}==
                    "bf4695c6a8590dc068ce07c17e3342dce1864b6ff3aea5bfab6d48df65d508f7"
        }
        /** Compare serialized object dependencies including GUIDs, not only their labels. */
        fun externalTable():ByteArray {
            require(version==22)
            val r=Reader(input,little)
            r.skip(tableEnd)
            val scripts=r.count(4096)
            repeat(scripts) {
                // Asset bundles reference MonoScripts in shared dependencies; no embedded script.
                require(r.int()==1)
                r.align()
                require(r.long()!=0L)
            }
            val start=r.pos
            repeat(r.count(4096)){r.cstr();r.skip(20);r.cstr()}
            require(r.pos<=metaEnd)
            return input.copyOfRange(start,r.pos)
        }
        // Do not publish independent portrait overrides from an inseparable scene patch.
        // Existing texture and sprite substitutions retain their previous live behavior.
        fun patchesSceneGraph(patches: List<Patch>): Boolean {
            val byId = objects.associateBy { it.pathId }
            return patches.any { patch ->
                byId[patch.pathId]?.classId !in setOf(28, 213)
            }
        }

        /** Rebuild only the serialized header and metadata; rows use offsets into a disk body. */
        internal fun filePatchPrefix(rows:List<ObjectInfo>, bodySize:Long):ByteArray {
            require(rows.size in 1..100000 && bodySize in 1..MAX_STREAM_BYTES)
            val meta=ByteArrayOutputStream();meta.write(input,headerSize,tableAt-headerSize)
            val word=ByteBuffer.allocate(8).order(if(little)ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
            fun number(value:Long,bytes:Int=4) {
                if(bytes==8)word.putLong(0,value) else word.putInt(0,value.toInt())
                meta.write(word.array(),0,bytes)
            }
            number(rows.size.toLong())
            rows.forEach { row ->
                require(row.type in classes.indices && classes[row.type]==row.classId)
                require(row.start>=0 && row.size>=0 && row.start.toLong()+row.size<=bodySize)
                while((headerSize+meta.size())%4!=0)meta.write(0)
                number(row.pathId,8);number(row.start.toLong(),if(version>=22)8 else 4)
                number(row.size.toLong());number(row.type.toLong())
            }
            meta.write(input,tableEnd,metaEnd-tableEnd)
            require(meta.size()<=12*1024*1024) { "转换后的对象表过大" }
            val dataOffset=(headerSize+meta.size()+15) and -16
            val size=dataOffset+bodySize
            require(size<=MAX_STREAM_BYTES)
            val prefix=ByteArray(dataOffset);input.copyInto(prefix,0,0,headerSize)
            meta.toByteArray().copyInto(prefix,headerSize)
            val h=ByteBuffer.wrap(prefix)
            if(version>=22) { h.putInt(20,meta.size());h.putLong(24,size);h.putLong(32,dataOffset.toLong()) }
            else { h.putInt(0,meta.size());h.putInt(4,size.toInt());h.putInt(12,dataOffset) }
            return prefix
        }

        fun patch(patches: List<Patch>, normalize: (Int, ByteArray) -> ByteArray = { _, b -> b },
            external: (String, Long, Int) -> ByteArray = { _,_,_->error("外部纹理资源未随包导入") },
            portrait: ((ModPortraitImage.Image)->Unit)? = null): ByteArray {
            val map = patches.associateBy { it.pathId }; require(map.size == patches.size)
            val existing = objects.associateBy { it.pathId }
            val rows = objects + patches.filter { it.pathId !in existing }.map {
                val type = requireNotNull(it.typeIndex) { "新增对象缺少类型编号" }; require(type in classes.indices)
                if (classes[type] == 48) {
                    // Additional material references may alias an existing mobile shader.
                    // Only reuse bytes from the Android original. Never take shader code
                    // from a patch, even if its name and declared platform match.
                    val shader=objects.firstOrNull { old ->
                        old.type==type && old.size==it.bytes.size && old.size>0 &&
                            it.bytes.indices.all { i -> input[old.start+i]==it.bytes[i] }
                    }
                    requireNotNull(shader) { "新材质引用的着色器与 Android 原包不匹配" }.copy(pathId=it.pathId)
                } else ObjectInfo(it.pathId, type, classes[type], 0, 0)
            }
            val meta = ByteArrayOutputStream(); meta.write(input, headerSize, tableAt - headerSize)
            // Hold references to normalized objects until offsets are known.
            // Growing and cloning a second full CAB can exhaust the Android heap.
            val chunks=ArrayList<ByteArray>(rows.size)
            var dataSize=0
            fun number(value: Long, size: Int, target: ByteArrayOutputStream = meta) {
                val b = ByteBuffer.allocate(size).order(if (little) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
                if (size == 8) b.putLong(value) else b.putInt(value.toInt()); target.write(b.array())
            }
            number(rows.size.toLong(), 4)
            rows.forEach { row ->
                val patch = map[row.pathId]
                require(patch?.typeIndex == null || patch.typeIndex == row.type) { "资源对象类型发生变化：${row.pathId}" }
                // Android shaders must stay paired with the official Android renderer.
                val bytes = if (patch != null && row.classId != 48) normalize(row.classId,
                    if(row.classId == 28) UnityTexture.normalize(patch.bytes,trees[row.type],little,external) else patch.bytes)
                    else { require(row.size > 0); input.copyOfRange(row.start, row.start + row.size) }
                if (portrait!=null&&patch!=null&&row.classId==28&&row.size>0)
                    ModPortraitImage.prepare(input.copyOfRange(row.start,row.start+row.size),bytes,trees[row.type],little)?.let(portrait)
                while ((headerSize + meta.size()) % 4 != 0) meta.write(0)
                number(row.pathId, 8); number(dataSize.toLong(), if (version >= 22) 8 else 4)
                number(bytes.size.toLong(), 4); number(row.type.toLong(), 4)
                require(bytes.size<=MAX_BYTES-dataSize)
                chunks.add(bytes)
                dataSize=(dataSize+bytes.size+7) and -8
            }
            meta.write(input, tableEnd, metaEnd - tableEnd)
            val dataOffset = (headerSize + meta.size() + 15) / 16 * 16
            require(dataOffset.toLong() + dataSize <= MAX_BYTES)
            val output = ByteArray(dataOffset + dataSize); input.copyInto(output, 0, 0, headerSize)
            meta.toByteArray().copyInto(output, headerSize)
            var at=dataOffset
            for(chunk in chunks) {
                chunk.copyInto(output,at)
                at=(at+chunk.size+7) and -8
            }
            check(at==output.size)
            val h = ByteBuffer.wrap(output)
            if (version >= 22) { h.putInt(20, meta.size()); h.putLong(24, output.size.toLong()); h.putLong(32, dataOffset.toLong()) }
            else { h.putInt(0, meta.size()); h.putInt(4, output.size); h.putInt(12, dataOffset) }
            return output
        }
    }

    fun patch(bundle: Bundle, patches: List<Patch>, normalize: (Int, ByteArray) -> ByteArray = { _, b -> b },
        portrait: ((ModPortraitImage.Image)->Unit)? = null): Bundle {
        val serial = bundle.entries.mapIndexedNotNull { i, e -> runCatching { Serialized(e.bytes) }.getOrNull()?.let { i to it } }
        require(serial.size == 1) { "资源包没有唯一的对象表，不能猜测补丁目标" }
        val (index, file) = serial.single()
        require(file.platform == 13) { "原资源不是 Android 版本" }
        val output = file.patch(patches, normalize, portrait=portrait)
        return bundle.copy(entries = bundle.entries.mapIndexed { i, e -> if (i == index) e.copy(bytes = output) else e })
    }

    /**
     * File-backed object patching: only the serialized CAB and one UnityFS block are on heap.
     * Other entries, notably .resS, are copied byte-for-byte without interpreting them.
     */
    fun patchFile(original: Path, output: Path, patches: List<Patch>, portrait: ((ModPortraitImage.Image)->Unit)? = null): Boolean {
        RandomAccessFile(original.toFile(), "r").use { file ->
            fun read(at: Long, size: Int): ByteArray = ByteArray(size).also { file.seek(at); file.readFully(it) }
            val source = layout(file.length(), ::read, MAX_STREAM_BYTES)
            val oldBudget = minOf(MAX_BYTES.toLong(), Runtime.getRuntime().maxMemory()/6)
            if (source.total <= oldBudget && file.length() <= oldBudget) {
                val bundle = read(Files.readAllBytes(original))
                val serialized = bundle.entries.mapNotNull { runCatching { Serialized(it.bytes) }.getOrNull() }.single()
                val restart = serialized.patchesSceneGraph(patches)
                Files.write(output, write(patch(bundle, patches, portrait=portrait.takeUnless { restart })))
                return restart
            }
            val selected = source.nodes.filter { it.flags and 4 != 0 }.singleOrNull()
                ?: error("资源没有唯一的序列化对象文件")
            val budget = minOf(MAX_BYTES.toLong(), Runtime.getRuntime().maxMemory()/8)
            require(selected.length in 1..budget && patches.sumOf { it.bytes.size.toLong() } <= budget)
            val starts = LongArray(source.blocks.size + 1)
            val packed = LongArray(source.blocks.size + 1)
            packed[0] = source.bodyStart
            source.blocks.forEachIndexed { i, block ->
                require(block.size > 0 && block.packed > 0)
                starts[i + 1] = starts[i] + block.size
                packed[i + 1] = packed[i] + block.packed
            }
            val transfer = ByteArray(65536)
            fun copy(node: Node, sink: OutputStream) {
                var pos = node.offset
                val end = node.offset + node.length
                if (pos == end) return
                var i = starts.binarySearch(pos).let { if (it < 0) -it - 2 else it }
                while (pos < end) {
                    val block = source.blocks[i]
                    val count = (minOf(starts[i+1], end) - pos).toInt()
                    val offset = (pos - starts[i]).toInt()
                    if (block.flags and 63 == 0) {
                        require(block.size == block.packed)
                        file.seek(packed[i] + offset)
                        var remaining = count
                        while (remaining > 0) {
                            val n = minOf(remaining, transfer.size)
                            file.readFully(transfer, 0, n)
                            sink.write(transfer, 0, n)
                            remaining -= n
                        }
                    } else {
                        require(block.packed <= budget && block.size <= budget)
                        val decoded = unpack(read(packed[i], block.packed), block.size, block.flags)
                        sink.write(decoded, offset, count)
                    }
                    pos += count
                    i++
                }
            }
            val cab = ByteArrayOutputStream(selected.length.toInt())
            copy(selected,cab)
            val serialized = Serialized(cab.toByteArray())
            require(serialized.platform == 13) { "原资源不是 Android 版本" }
            val restart = serialized.patchesSceneGraph(patches)
            val updated = serialized.patch(patches,portrait=portrait.takeUnless { restart })
            val sizes = source.nodes.map { if (it == selected) updated.size.toLong() else it.length }
            val total = sizes.sum()
            require(total in 1..MAX_STREAM_BYTES)
            val info = ByteArrayOutputStream()
            val m = DataOutputStream(info)
            m.write(ByteArray(16))
            m.writeInt(((total + 131071) / 131072).toInt())
            var remaining = total
            while(remaining>0) {
                val size = minOf(remaining,131072).toInt()
                m.writeInt(size); m.writeInt(size); m.writeShort(0); remaining-=size
            }
            m.writeInt(source.nodes.size)
            var offset = 0L
            source.nodes.forEachIndexed { i, node ->
                m.writeLong(offset);m.writeLong(sizes[i]);m.writeInt(node.flags)
                m.write(node.name.toByteArray(Charsets.UTF_8)); m.writeByte(0)
                offset += sizes[i]
            }
            val header = ByteArrayOutputStream()
            val h = DataOutputStream(header)
            fun text(value: String) { h.write(value.toByteArray(Charsets.UTF_8)); h.writeByte(0) }
            text("UnityFS");h.writeInt(source.version);text(source.player);text(source.engine)
            val lengthAt=header.size()
            h.writeLong(0);h.writeInt(info.size());h.writeInt(info.size());h.writeInt(64)
            if (aligned(source.version,source.engine)) while(header.size()%16!=0)h.writeByte(0)
            val head=header.toByteArray()
            val length=head.size+info.size()+total
            ByteBuffer.wrap(head).putLong(lengthAt,length)
            require(output.parent.toFile().usableSpace > length + 8L*1024*1024) { "转换可用空间不足" }
            Files.newOutputStream(output).buffered().use { sink ->
                sink.write(head);info.writeTo(sink)
                source.nodes.forEach { if (it == selected) sink.write(updated) else copy(it,sink) }
            }
            require(Files.size(output) == length)
            return restart
        }
    }

    /** Writes the ordinary UnityFS layout used by [write], without allocating the body. */
    internal fun fileBundlePrefix(version:Int,player:String,engine:String,entries:List<FileEntry>):ByteArray {
        val total=entries.sumOf { it.length };require(total in 1..MAX_STREAM_BYTES && entries.size in 1..16384)
        val meta=ByteArrayOutputStream();val m=DataOutputStream(meta)
        m.write(ByteArray(16));m.writeInt(((total+131071)/131072).toInt())
        var left=total
        while(left>0) { val n=minOf(left,131072).toInt();m.writeInt(n);m.writeInt(n);m.writeShort(0);left-=n }
        m.writeInt(entries.size);var at=0L
        entries.forEach { e ->
            require(e.length>=0);m.writeLong(at);m.writeLong(e.length);m.writeInt(e.flags)
            m.write(e.name.toByteArray(Charsets.UTF_8));m.writeByte(0);at+=e.length
        }
        val out=ByteArrayOutputStream();val h=DataOutputStream(out)
        fun text(s:String){h.write(s.toByteArray(Charsets.UTF_8));h.writeByte(0)}
        text("UnityFS");h.writeInt(version);text(player);text(engine)
        val lengthAt=out.size();h.writeLong(0);h.writeInt(meta.size());h.writeInt(meta.size());h.writeInt(64)
        if(aligned(version,engine))while(out.size()%16!=0)h.writeByte(0)
        meta.writeTo(out)
        return out.toByteArray().also { ByteBuffer.wrap(it).putLong(lengthAt,it.size+total) }
    }

    private fun hasResourceStreamPath(bytes:ByteArray):Boolean {
        // Serialized Unity stream names use UTF-8. Avoid a second copy of a large CAB.
        val suffix=".ress"
        for (i in 0..bytes.size-suffix.length) {
            if(bytes[i]!='.'.code.toByte())continue
            if((1 until suffix.length).all { (bytes[i+it].toInt() or 0x20)==suffix[it].code })return true
        }
        return false
    }

    internal class AdaptCompatibility(private val target:Serialized,private val source:Serialized,
        private val sameScript:(ObjectInfo,ObjectInfo)->Boolean) {
        private val originals=target.objects.associateBy{it.pathId}
        // MonoBehaviour class 114 is not a script identity. Check the exact
        // serialized type definition and the ordered dependency tables.
        val sameDependencies by lazy {
            source.platform==target.platform && source.version==22 && source.engine==target.engine &&
                source.classes==target.classes && source.scriptReferences()==target.scriptReferences() &&
                source.externalTable().contentEquals(target.externalTable())
        }
        private val types=mutableMapOf<Int,Boolean>()
        private fun compatible(index:Int)=types.getOrPut(index){sameDependencies && source.sameTypeAt(target,index)}
        private val scripts by lazy { target.objects.filter { it.classId==114 && it.size>=28 }.groupBy { it.type } }
        fun patches(rejectDroppedShader:Boolean=false):List<Pair<ObjectInfo,Int>> =
            source.objects.mapNotNull { item ->
                val existing=originals[item.pathId]
                if(item.classId==48) {
                    if(existing!=null) return@mapNotNull null
                    if(!compatible(item.type)) {
                        require(!rejectDroppedShader) { "新增着色器没有原版 Android 类型，不会部分启用整包" }
                        return@mapNotNull null
                    }
                }
                val type=existing?.also { require(it.classId==item.classId) { "资源对象类型不匹配" } }?.type
                    ?: if(item.classId==114) {
                        require(compatible(item.type) && item.size>=28 && scripts[item.type].orEmpty().any { old ->
                            sameScript(old,item)
                        }) { "新增组件与 Android 原包的脚本引用不匹配" }
                        item.type
                    } else target.classes.indices.singleOrNull { target.classes[it]==item.classId }
                requireNotNull(type) { "新增资源对象的类型不唯一" }
                item to type
            }
    }

    fun adapt(original: Bundle, incoming: Bundle): Bundle {
        require(incoming.engine == original.engine) { "Mod 的 Unity 版本与当前游戏不符" }
        val base=original.entries.mapIndexedNotNull { i,e->runCatching{Serialized(e.bytes)}.getOrNull()?.let{i to it} }
        val patch=incoming.entries.mapIndexedNotNull { i,e->runCatching{Serialized(e.bytes)}.getOrNull()?.let{i to it} }
        require(base.size==1&&patch.size==1) { "完整资源包需要唯一的对象表" }
        val (baseAt,target)=base.single();val (patchAt,source)=patch.single()
        require(target.platform==13&&source.version==target.version&&source.little==target.little)
        val compat=AdaptCompatibility(target,source) { old,item ->
            (16 until 28).all { i -> target.input[old.start+i]==source.input[item.start+i] }
        }
        val patches=compat.patches().map { (item,type) ->
            Patch(item.pathId,type,source.input.copyOfRange(item.start,item.start+item.size))
        }
        val output=target.patch(patches,external={name,offset,length->
            val file=incoming.entries.singleOrNull{it.name==name||it.name==name.substringAfterLast('/')} ?: error("缺少纹理资源：$name")
            require(offset>=0&&offset<=file.bytes.size&&length<=file.bytes.size-offset)
            file.bytes.copyOfRange(offset.toInt(),offset.toInt()+length)
        })
        val main=original.entries[baseAt]
        val entries=linkedMapOf<String,Entry>();original.entries.forEach{entries[it.name]=it}
        incoming.entries.forEachIndexed{i,e->if(i!=patchAt)entries[e.name]=e}
        // Some Android repackers move all streams into the serialized file.
        // Keep an original sidecar if ANY object still names it, including a
        // retained object omitted by the mod. Scan the final bytes in place.
        val stream=main.name+".resS"
        if(original.entries.size==2 && entries.containsKey(stream) && incoming.entries.size==1 &&
            incoming.entries.single().name==main.name && compat.sameDependencies && !hasResourceStreamPath(output))
            entries.remove(stream)
        entries[main.name]=main.copy(bytes=output)
        return original.copy(entries=entries.values.toList())
    }
}
