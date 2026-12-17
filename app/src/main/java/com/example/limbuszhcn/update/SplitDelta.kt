package com.example.limbuszhcn.update

import org.json.JSONObject
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** A map contains coordinates, never patch bytes or local filenames. Each gap comes from the
 * exact target URL. The old APK is read-only and the result still goes through GameApkSet. */
internal class SplitDelta private constructor(
    val from: Long, val originalBytes: Long, private val originalDigest: String,
    private val targetBytes: Long, private val copies: List<Span>, private val gaps: List<LongRange>
) {
    override fun equals(other: Any?) = other is SplitDelta && other.from == from &&
        other.originalBytes == originalBytes && other.originalDigest == originalDigest &&
        other.targetBytes == targetBytes && other.copies == copies
    override fun hashCode() = 31 * originalDigest.hashCode() + copies.hashCode()
    private data class Span(val src: Long, val dest: Long, val count: Long)
    val saved = copies.sumOf { it.count }

    companion object {
        fun parse(data: JSONObject, code: Long, target: Long): SplitDelta {
            val from = data.get("versionCode").toString().toLong()
            val size = data.get("size").toString().toLong()
            val sha = data.getString("sha256")
            require(from in 1 until code && size in 1..GamePackageFiles.MAX_BYTES &&
                target in 1..GamePackageFiles.MAX_BYTES && Regex("[0-9a-f]{64}").matches(sha))
            val spans = data.getJSONArray("copy")
            require(spans.length() in 1..1024)
            var cursor = 0L
            val gaps = mutableListOf<LongRange>()
            val copies = List(spans.length()) { i ->
                val row = spans.getJSONArray(i)
                require(row.length() == 3)
                val src = row.get(0).toString().toLong()
                val dest = row.get(1).toString().toLong()
                val count = row.get(2).toString().toLong()
                require(count in 1..minOf(size, target) && src in 0..size-count && dest in cursor..target-count)
                if (cursor < dest) gaps.add(cursor until dest)
                cursor = dest + count
                Span(src, dest, count)
            }
            if (cursor < target) gaps.add(cursor until target)
            require(gaps.size <= 256)
            return SplitDelta(from, size, sha, target, copies, gaps.sortedByDescending { it.last - it.first })
        }

        private fun digest(file: Path, checkActive: () -> Unit = {}): String {
            val md = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(256 * 1024)
            Files.newInputStream(file).use { stream ->
                while (true) {
                    checkActive()
                    val n = stream.read(buffer)
                    if (n < 0) break
                    md.update(buffer, 0, n)
                }
            }
            return md.digest().toLowerHex()
        }
    }

    fun matches(path: Path): Boolean = runCatching {
        Files.isRegularFile(path) && Files.size(path) == originalBytes && digest(path) == originalDigest
    }.getOrDefault(false)

    fun assemble(source: Path, target: Path, expected: String, cancelled: () -> Boolean,
        progress: (Long) -> Unit, fetch: (LongRange) -> InputStream) {
        val stopped = AtomicBoolean()
        fun active() {
            if (stopped.get() || cancelled() || Thread.currentThread().isInterrupted)
                throw CancellationException("下载已取消")
        }
        active()
        require(!Files.exists(target) && Files.size(source) == originalBytes)
        RandomAccessFile(source.toFile(), "r").use { input ->
            RandomAccessFile(target.toFile(), "rw").use { output ->
                val buffer = ByteArray(256 * 1024)
                // Reserving only offsets in a new staging file keeps the active APK untouched.
                output.setLength(targetBytes)
                for (span in copies) {
                    active()
                    input.seek(span.src)
                    output.seek(span.dest)
                    var remaining = span.count
                    while (remaining > 0) {
                        active()
                        val n = minOf(buffer.size.toLong(), remaining).toInt()
                        input.readFully(buffer, 0, n)
                        output.write(buffer, 0, n)
                        remaining -= n
                    }
                }
                if (gaps.isNotEmpty()) {
                    val next = AtomicInteger()
                    var completed = 0L
                    val workers = minOf(gaps.size, 3)
                    val pool = Executors.newFixedThreadPool(workers)
                    try {
                        val tasks = java.util.concurrent.ExecutorCompletionService<Unit>(pool)
                        repeat(workers) {
                            tasks.submit(java.util.concurrent.Callable {
                                val buf = ByteArray(128 * 1024)
                                while (true) {
                                    active()
                                    val gap = gaps.getOrNull(next.getAndIncrement()) ?: break
                                    var pos = gap.first
                                    var retries = 0
                                    while (pos <= gap.last) {
                                        active()
                                        try {
                                            fetch(pos..gap.last).use { stream ->
                                                while (pos <= gap.last) {
                                                    active()
                                                    val n = stream.read(buf, 0, minOf(buf.size.toLong(), gap.last - pos + 1).toInt())
                                                    if (n <= 0) throw EOFException()
                                                    synchronized(output) {
                                                        active()
                                                        output.seek(pos)
                                                        output.write(buf, 0, n)
                                                        pos += n
                                                        completed += n
                                                        progress(completed)
                                                    }
                                                }
                                                check(stream.read() == -1)
                                            }
                                        } catch (e: IOException) {
                                            if (pos > gap.last || ++retries > 2) throw e
                                        }
                                    }
                                }
                                Unit
                            })
                        }
                        repeat(workers) { tasks.take().get() }
                    } catch (e: java.util.concurrent.ExecutionException) {
                        throw (e.cause ?: e)
                    } finally {
                        stopped.set(true)
                        pool.shutdownNow()
                    }
                }
            }
        }
        if (cancelled()) throw CancellationException("下载已取消")
        check(Files.size(target) == targetBytes && digest(target) {
            if (cancelled() || Thread.currentThread().isInterrupted) throw CancellationException("下载已取消")
        } == expected) { "增量文件校验失败" }
    }
}
