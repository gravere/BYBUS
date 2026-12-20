package com.example.limbuszhcn.mods

import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.security.MessageDigest

/** Structural matching is only a negative gate; it does not prove playback or platform support. */
internal object AudioBankQualifier {
    enum class Container { FEV_METADATA, FEV_SAMPLES, FSB5 }
    enum class Status { STRUCTURAL_MATCH_ONLY, UNCHANGED, NOT_FMOD, INVALID_CONTAINER, UNVERIFIED_LAYOUT, STOCK_MISMATCH }
    data class Profile(val container: Container, val format: Pair<Long, Long>? = null, val streams: List<Stream> = emptyList())
    data class Stream(val sampleCount: Long, val codec: Long, val orderedNames: String? = null)
    data class Inspection(val status: Status, val profile: Profile? = null)

    private const val RIFF = 0x52494646
    private const val FEV = 0x46455620
    private const val FSB = 0x46534235
    private const val FMT = 0x464d5420
    private const val LIST = 0x4c495354
    private const val PROJ = 0x50524f4a
    private const val SND = 0x534e4420
    private const val MAX_BYTES = 512L * 1024 * 1024
    private const val MAX_CHUNKS = 2048
    private const val MAX_NAME_BYTES = 8L * 1024 * 1024
    private const val MAX_SAMPLE_NAME = 1024
    private const val MAX_SND_ALIGNMENT = 30

    fun qualify(stock: Path, candidate: Path): Status {
        val given = inspect(candidate)
        val mod = given.profile ?: return given.status
        val base = inspect(stock).profile ?: return Status.UNVERIFIED_LAYOUT
        if (base != mod) return Status.STOCK_MISMATCH
        return try {
            if (Files.size(stock) == Files.size(candidate) && digest(stock).contentEquals(digest(candidate))) Status.UNCHANGED
            else Status.STRUCTURAL_MATCH_ONLY
        } catch (_: IOException) {
            Status.UNVERIFIED_LAYOUT
        }
    }

    fun inspect(path: Path): Inspection = try {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) reject(Status.UNVERIFIED_LAYOUT)
        RandomAccessFile(path.toFile(), "r").use { file ->
            val end = file.length()
            if (end !in 4..MAX_BYTES) reject(Status.INVALID_CONTAINER)
            val profile = when (file.readInt()) {
                FSB -> Profile(Container.FSB5, streams = listOf(readStream(file, 0, end)))
                RIFF -> readRiff(file, end)
                else -> reject(Status.NOT_FMOD)
            }
            Inspection(Status.STRUCTURAL_MATCH_ONLY, profile)
        }
    } catch (e: Rejected) {
        Inspection(e.status)
    } catch (_: IOException) {
        Inspection(Status.UNVERIFIED_LAYOUT)
    }

    // Some bank builders rewrite RIFF and the FSB data but retain the old
    // final SND length. Repair only our new staging copy. The outer file and
    // the inner stream must independently end at the exact same byte.
    fun normalizeStagedBank(path: Path) {
        if (inspect(path).status != Status.INVALID_CONTAINER) return
        RandomAccessFile(path.toFile(), "rw").use { file ->
            val end = file.length()
            if (end !in 80..MAX_BYTES || file.readInt() != RIFF || file.le32() != end - 8 ||
                file.readInt() != FEV) return
            var position = 12L
            repeat(MAX_CHUNKS) {
                if (end - position < 8) return
                file.seek(position)
                val type = file.readInt()
                val size = file.le32()
                val start = position + 8
                if (type != SND) {
                    position = start + size + (size and 1)
                    return@repeat
                }
                val actual = end - start
                if (actual < 60 || actual % 2 != 0L || size == actual) return
                val header = soundHeader(file, start, end) ?: return
                if (end - header < 60) return
                file.seek(header + 12)
                val headers = file.le32()
                val names = file.le32()
                val samples = file.le32()
                if (header + 60 + headers + names + samples != end) return
                if (runCatching { readStream(file, header, end) }.isFailure) return
                file.seek(position + 4)
                file.writeInt(Integer.reverseBytes(actual.toInt()))
                // Full structural validation still runs after this normalization.
                return
            }
        }
    }

    // Proven Mobile SND framing: the FSB starts at the first non-zero byte
    // after 0..30 alignment bytes, on a two-byte boundary. Never hunt through
    // arbitrary payload for a later magic or read past the independent chunk.
    private fun soundHeader(file: RandomAccessFile, start: Long, stop: Long): Long? {
        file.seek(start)
        for (offset in 0..MAX_SND_ALIGNMENT) {
            val at = start + offset
            if (stop - at < 4) return null
            if (file.readUnsignedByte() == 0) continue
            if (offset % 2 != 0) return null
            file.seek(at)
            return at.takeIf { file.readInt() == FSB }
        }
        return null
    }

    private fun readRiff(file: RandomAccessFile, end: Long): Profile {
        if (end < 12) reject(Status.INVALID_CONTAINER)
        val declared = file.le32()
        if (file.readInt() != FEV) reject(Status.NOT_FMOD)
        if (declared != end - 8) reject(Status.INVALID_CONTAINER)
        var position = 12L
        var format: Pair<Long, Long>? = null
        var project = false
        var soundChunks = 0
        val streams = mutableListOf<Stream>()
        var chunks = 0
        while (position < end) {
            if (++chunks > MAX_CHUNKS) reject(Status.UNVERIFIED_LAYOUT)
            if (end - position < 8) reject(Status.INVALID_CONTAINER)
            file.seek(position)
            val type = file.readInt()
            val size = file.le32()
            val start = position + 8
            val padded = size + (size and 1)
            if (padded > end - start) reject(Status.INVALID_CONTAINER)
            val stop = start + size
            when (type) {
                FMT -> {
                    if (size != 8L || format != null) reject(Status.UNVERIFIED_LAYOUT)
                    format = file.le32() to file.le32()
                }
                LIST -> {
                    if (size < 4) reject(Status.INVALID_CONTAINER)
                    if (file.readInt() == PROJ) {
                        if (project) reject(Status.UNVERIFIED_LAYOUT)
                        project = true
                    }
                }
                SND -> {
                    soundChunks++
                    val header = soundHeader(file, start, stop) ?: reject(Status.UNVERIFIED_LAYOUT)
                    streams += readStream(file, header, stop)
                }
            }
            position = start + padded
        }
        if (!project || format == null) reject(Status.UNVERIFIED_LAYOUT)
        return Profile(if (soundChunks > 0) Container.FEV_SAMPLES else Container.FEV_METADATA, format, streams.toList())
    }

    private fun readStream(file: RandomAccessFile, start: Long, end: Long): Stream {
        if (end - start < 60) reject(Status.INVALID_CONTAINER)
        file.seek(start + 4)
        val version = file.le32()
        val samples = file.le32()
        val headers = file.le32()
        val names = file.le32()
        val bytes = file.le32()
        val codec = file.le32()
        if (version != 1L || codec > 255 || samples > 65536) reject(Status.UNVERIFIED_LAYOUT)
        if (samples == 0L || bytes == 0L || headers < samples * 8L ||
            (names != 0L && names < samples * 4L) || headers + names + bytes != end - start - 60
        ) reject(Status.INVALID_CONTAINER)
        val orderedNames = if (names == 0L) null else readNames(file, start + 60 + headers, samples.toInt(), names)
        return Stream(samples, codec, orderedNames)
    }

    // Compare names by bank sample index, not by order on disk or by raw padding.
    // A same-count bank assembled in a different order redirects valid events
    // to different clips; it must not be directly overlaid.
    private fun readNames(file: RandomAccessFile, start: Long, count: Int, bytes: Long): String {
        if (bytes > MAX_NAME_BYTES) reject(Status.UNVERIFIED_LAYOUT)
        val table = ByteArray(bytes.toInt())
        file.seek(start)
        file.readFully(table)
        val offsets = ByteBuffer.wrap(table).order(ByteOrder.LITTLE_ENDIAN)
        val digest = MessageDigest.getInstance("SHA-256")
        repeat(count) {
            val first = offsets.int
            if (first !in count * 4 until table.size) reject(Status.INVALID_CONTAINER)
            var end = first
            while (end < table.size && end - first <= MAX_SAMPLE_NAME && table[end] != 0.toByte()) end++
            val length = end - first
            if (end >= table.size || length !in 1..MAX_SAMPLE_NAME) reject(Status.INVALID_CONTAINER)
            digest.update((length ushr 8).toByte())
            digest.update(length.toByte())
            digest.update(table, first, length)
        }
        return digest.digest().joinToString("") { "%02x".format(java.util.Locale.ROOT, it.toInt() and 255) }
    }

    private fun RandomAccessFile.le32(): Long = Integer.reverseBytes(readInt()).toLong() and 0xffffffffL

    private fun digest(path: Path): ByteArray = Files.newInputStream(path).use { input ->
        val md = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val size = input.read(buffer)
            if (size < 0) break
            total += size
            if (total > MAX_BYTES || Thread.currentThread().isInterrupted) throw IOException()
            md.update(buffer, 0, size)
        }
        md.digest()
    }

    private class Rejected(val status: Status) : RuntimeException()
    private fun reject(status: Status): Nothing = throw Rejected(status)
}
