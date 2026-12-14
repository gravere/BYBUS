package com.example.limbuszhcn.container

import com.example.limbuszhcn.update.toLowerHex
import java.io.*
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.security.MessageDigest
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream

/** Cache only deterministic paired records; final conflict resolution still sees the complete corpus. */
internal class TranslationPairCache(private val root: Path, private val enabled: Boolean = true,
                                    private val maxDiskBytes: Long = 96L * 1024 * 1024) : Closeable {
    private val legacy = Regex("[a-f0-9]{64}(?:\\.(?:bin|tmp)|-[0-9]+\\.tmp)")
    private val path = root.resolve("pairs-v4.bin")
    private val offsets = HashMap<String,Long>()
    private val used = HashSet<String>()
    private var file:RandomAccessFile? = null
    private var failed = false
    private var legacyBytes=0L
    private var lock:java.nio.channels.FileLock?=null
    private var full=false

    // One handle per build instead of thousands of open/write/rename transactions.
    // Each frame is independent: length, key, checksum, then bounded row bytes.
    // A short final write or a corrupt frame never makes the source unavailable.
    private fun open():RandomAccessFile? {
        if (failed) return null
        file?.let { return it }
        return runCatching {
            Files.createDirectories(root)
            require(Files.isDirectory(root,NOFOLLOW_LINKS))
            legacyBytes=0
            Files.newDirectoryStream(root).use { stream -> for (p in stream) {
                if(legacy.matches(p.fileName.toString()) && Files.isRegularFile(p,NOFOLLOW_LINKS))
                    legacyBytes+=Files.size(p)
            } }
            require(!Files.exists(path,NOFOLLOW_LINKS)||Files.isRegularFile(path,NOFOLLOW_LINKS))
            val handle=RandomAccessFile(path.toFile(),"rw")
            file=handle
            lock=checkNotNull(handle.channel.tryLock())
            val end=handle.length()
            if (end>maxDiskBytes) handle.setLength(0)
            val key=ByteArray(32)
            var pos=0L
            val length=handle.length()
            while(pos<length) {
                if(length-pos<68)break
                handle.seek(pos)
                val size=handle.readInt()
                if(size !in 36..16*1024*1024 || size>length-pos-36 || offsets.size>=32_768)break
                handle.readFully(key)
                offsets[key.toLowerHex()]=pos
                pos+=36L+size
            }
            if(pos!=length) handle.setLength(pos)
            handle
        }.getOrElse {
            failed=true
            close()
            null
        }
    }

    private fun read(key:String):ByteArray {
        val handle=checkNotNull(open())
        val offset=offsets[key]
        if(offset==null) {
            require(legacyBytes>0)
            val old=root.resolve("$key.bin")
            require(Files.isRegularFile(old,NOFOLLOW_LINKS) && Files.size(old) in 36..16L*1024*1024)
            return Files.readAllBytes(old)
        }
        handle.seek(offset)
        val size=handle.readInt()
        require(size in 36..16*1024*1024)
        handle.seek(offset+36)
        return ByteArray(size).also(handle::readFully)
    }

    override fun close() {
        runCatching { lock?.release() }
        lock=null
        runCatching { file?.close() }
        file=null
        offsets.clear()
    }

    fun records(path: String, original: String, translated: String, build: () -> List<TranslationIndexRecord>): List<TranslationIndexRecord> {
        return use { records(path,original.toByteArray(),translated.toByteArray(),build) }
    }

    fun records(path:String, original:ByteArray, translated:ByteArray, build:()->List<TranslationIndexRecord>):List<TranslationIndexRecord> {
        val hash = MessageDigest.getInstance("SHA-256")
        for(bytes in arrayOf(TRANSLATION_COMPILER_REVISION.toByteArray(),path.toByteArray(),original,translated)) {
            hash.update(bytes); hash.update(0)
        }
        val rawKey=hash.digest()
        val key=rawKey.toLowerHex()
        // The two decoders share one seekable file. Serialize only the I/O,
        // never table parsing, decompression, verification or compression.
        val cached = synchronized(this) {
            used += key
            if (open() != null && enabled && (offsets.containsKey(key) || legacyBytes > 0))
                runCatching { read(key) }.getOrNull() else null
        }
        if (cached != null) runCatching {
            val bytes = cached
            val check=MessageDigest.getInstance("SHA-256")
            check.update(bytes,32,bytes.size-32)
            require(MessageDigest.isEqual(bytes.copyOfRange(0,32), check.digest()))
            DataInputStream(unpack(bytes)).use { input ->
                require(input.readInt() == 3)
                fun text(): String { val length = input.readInt(); require(length in 0..1024*1024)
                    val bytes = ByteArray(length); input.readFully(bytes); return String(bytes, Charsets.UTF_8) }
                require(text() == key)
                val count = input.readInt(); require(count in 0..100_000)
                val rows = List(count) { TranslationIndexRecord(text(), text(), text(), text(), text(), text().takeIf(String::isNotEmpty), input.readBoolean()) }
                require(input.read() == -1); rows
            }
        }.getOrNull()?.let { return it }
        val rows = build()
        // Rebuildable cache writes cannot make an otherwise valid translation unavailable.
        runCatching {
            if (synchronized(this) { file == null || full }) return rows
            val buffer = ByteArrayOutputStream()
            DataOutputStream(buffer).use { output ->
                fun text(value: String) { val bytes = value.toByteArray(Charsets.UTF_8); require(bytes.size <= 1024*1024)
                    output.writeInt(bytes.size); output.write(bytes); require(buffer.size() <= 16 * 1024 * 1024) }
                output.writeInt(3); text(key); output.writeInt(rows.size)
                rows.forEach { text(it.path); text(it.id); text(it.field); text(it.source); text(it.translation); text(it.stableId.orEmpty()); output.writeBoolean(it.singleCoinDescription) }
            }
            val payload = pack(buffer.toByteArray())
            val size=payload.size+32
            synchronized(this) {
                val handle = file ?: return rows
                if (full) return rows
                val end=handle.length()
                if(size <= 16*1024*1024 && size+36L<=maxDiskBytes-legacyBytes-end) {
                    val head=java.nio.ByteBuffer.allocate(68).putInt(size).put(rawKey)
                        .put(MessageDigest.getInstance("SHA-256").digest(payload)).array()
                    handle.seek(end)
                    handle.write(head)
                    handle.write(payload)
                    offsets[key]=end
                } else if(size<=16*1024*1024) full=true
            }
        }.onFailure { synchronized(this) { failed=true;close() } }
        return rows
    }

    // v3 rows are still readable. v4 wraps exactly one bounded v3 stream so a
    // damaged cache can only cause re-pairing, never an unbounded inflation.
    private fun unpack(bytes:ByteArray):InputStream {
        val raw=ByteArrayInputStream(bytes,32,bytes.size-32)
        if (DataInputStream(raw).readInt()!=4) { raw.reset(); return raw }
        val length=DataInputStream(raw).readInt()
        require(length in 1..16*1024*1024)
        val data=ByteArray(length)
        DataInputStream(InflaterInputStream(raw)).use { stream ->
            stream.readFully(data)
            require(stream.read()==-1)
        }
        return ByteArrayInputStream(data)
    }

    private fun pack(data:ByteArray):ByteArray {
        if(data.size < 1024) return data
        val buffer=ByteArrayOutputStream()
        DataOutputStream(buffer).apply { writeInt(4); writeInt(data.size) }
        val codec=Deflater(Deflater.BEST_SPEED)
        try { DeflaterOutputStream(buffer,codec,8192).use { it.write(data) } }
        finally { codec.end() }
        return if(buffer.size()<data.size)buffer.toByteArray() else data
    }

    // Called only after successful activation. If stale entries filled the budget,
    // keep the active translation index and repopulate this disposable cache next build.
    fun prune() = runCatching {
        if(!full && legacyBytes==0L) return@runCatching
        val handle=open() ?: return@runCatching
        if(full && offsets.keys.any{it !in used}) handle.setLength(0)
        if(legacyBytes>0) Files.newDirectoryStream(root).use { paths -> for(path in paths) {
            if(legacy.matches(path.fileName.toString()) && Files.isRegularFile(path,NOFOLLOW_LINKS))
                Files.deleteIfExists(path)
        } }
    }
}
