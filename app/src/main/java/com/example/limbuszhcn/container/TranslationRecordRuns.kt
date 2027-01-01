package com.example.limbuszhcn.container

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.PriorityQueue
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream

/**
 * A one-build scratch file for small heaps. Only the per-language keyword evidence
 * needs random access. All other rows are consumed in complete, sorted source groups.
 * DELETE_ON_CLOSE also unlinks the scratch file if the host dies mid-build.
 */
internal class TranslationRecordRuns(root: Path, private val batchSize: Int = 12_288) : Closeable {
    private val file = FileChannel.open(
        Files.createTempFile(Files.createDirectories(root), ".index-", ".work"),
        StandardOpenOption.READ, StandardOpenOption.WRITE, StandardOpenOption.DELETE_ON_CLOSE
    )
    private val batch = ArrayList<TranslationIndexRecord>()
    private var characters = 0
    private data class Run(val start: Long, val end: Long, val size: Int)
    private val runs = ArrayList<Run>()
    private var sealed = false
    private var fullStart = -1L
    private var fullEnd = -1L
    private var count = 0

    fun add(row: TranslationIndexRecord) {
        check(!sealed)
        batch.add(row)
        characters += row.path.length + row.field.length + row.id.length + row.source.length +
            row.translation.length + row.stableId.orEmpty().length
        if (batch.size >= batchSize || characters >= 1_500_000) flushBatch()
    }

    private fun flushBatch() {
        if (batch.isEmpty()) return
        // A stable sort, followed by run order on ties, preserves input order for the
        // proof and deduplication rules. Restoring links cannot change the source.
        batch.sortBy { it.source }
        val start = file.position()
        val codec = Deflater(Deflater.BEST_SPEED)
        try {
            val compressed = DeflaterOutputStream(Channels.newOutputStream(file), codec, 32 * 1024)
            val out = DataOutputStream(BufferedOutputStream(compressed, 64 * 1024))
            for (row in batch) {
                out.writeSizedUtf8(row.path)
                out.writeSizedUtf8(row.id)
                out.writeSizedUtf8(row.field)
                out.writeSizedUtf8(row.source)
                out.writeSizedUtf8(row.translation)
                if (row.stableId == null) out.writeInt(-1) else out.writeSizedUtf8(row.stableId)
                out.writeBoolean(row.singleCoinDescription)
            }
            out.flush()
            compressed.finish()
        } finally {
            codec.end()
        }
        runs.add(Run(start, file.position(), batch.size))
        count += batch.size
        batch.clear()
        characters = 0
    }

    // One descriptor, even on devices with dozens of runs. Absolute reads never
    // move the append cursor used for the final full-text section.
    private inner class Range(private var at: Long, private val end: Long) : InputStream() {
        override fun read(): Int {
            val b = ByteArray(1)
            return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 255
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (at == end) return -1
            val n = file.read(ByteBuffer.wrap(b, off, minOf(end - at, len.toLong()).toInt()), at)
            check(n > 0) { "汉化临时索引不完整" }
            at += n
            return n
        }
    }

    private inner class Cursor(val index: Int, run: Run) : Closeable {
        private val input = DataInputStream(BufferedInputStream(InflaterInputStream(
            BufferedInputStream(Range(run.start, run.end), 16 * 1024)), 16 * 1024))
        private var left = run.size
        lateinit var row: TranslationIndexRecord

        private fun text(size: Int = input.readInt()): String {
            require(size in 0..LiveTranslationStore.MAX_JSON_BYTES.toInt())
            val bytes = ByteArray(size)
            input.readFully(bytes)
            return String(bytes, Charsets.UTF_8)
        }

        fun advance(): Boolean {
            if (left == 0) {
                check(input.read() == -1)
                return false
            }
            row = TranslationIndexRecord(text(), text(), text(), text(), text(),
                input.readInt().let { if (it == -1) null else text(it) }, input.readBoolean())
            left--
            return true
        }

        override fun close() = input.close()
    }

    fun visit(progress: (Int, Int) -> Unit, visitGroup: (ArrayList<TranslationIndexRecord>) -> Unit) {
        flushBatch()
        sealed = true
        val cursors = ArrayList<Cursor>()
        val queue = PriorityQueue(compareBy<Cursor>({ it.row.source }, { it.index }))
        var processed = 0
        try {
            runs.forEachIndexed { i, run ->
                val cursor = Cursor(i, run)
                cursors.add(cursor)
                if (cursor.advance()) queue.add(cursor)
            }
            val group = ArrayList<TranslationIndexRecord>()
            while (queue.isNotEmpty()) {
                val cursor = queue.remove()
                if (group.isNotEmpty() && group.first().source != cursor.row.source) {
                    visitGroup(group)
                    group.clear()
                }
                group.add(cursor.row)
                if (cursor.advance()) queue.add(cursor)
                if (++processed % 4096 == 0) {
                    if (Thread.currentThread().isInterrupted) throw java.util.concurrent.CancellationException()
                    progress(processed, count)
                }
            }
            if (group.isNotEmpty()) visitGroup(group)
            check(processed == count)
        } finally {
            cursors.forEach { it.close() }
        }
    }

    private val full = DataOutputStream(BufferedOutputStream(Channels.newOutputStream(file), 64 * 1024))
    var fullCount = 0
        private set

    fun appendFull(source: String, target: String) {
        check(sealed && fullEnd < 0)
        if (fullStart < 0) fullStart = file.position()
        full.writeSizedUtf8(source)
        full.writeSizedUtf8(target)
        fullCount++
    }

    fun finishFull() {
        full.flush()
        fullEnd = file.position()
        if (fullStart < 0) fullStart = fullEnd
    }

    fun copyFull(out: DataOutputStream) {
        check(fullEnd >= 0)
        val n = Range(fullStart, fullEnd).copyTo(out, 64 * 1024)
        check(n == fullEnd - fullStart)
    }

    override fun close() = file.close()
}
