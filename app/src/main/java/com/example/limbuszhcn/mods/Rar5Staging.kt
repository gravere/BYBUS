package com.example.limbuszhcn.mods

import androidx.annotation.Keep
import java.io.Closeable
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.zip.CRC32

/** The JNI reader never handles filesystem extraction. It can only fill this private transaction. */
@Keep
internal class Rar5Staging(index: Rar5Index.Index, root: Path) : Closeable {
    private val planned = index.members
    private val plannedBytes = index.expandedBytes
    private val stage = root.toAbsolutePath().normalize()
    private val files = mutableListOf<String>()
    private var indexOfMember = 0
    private var member: Rar5Index.Member? = null
    private var out: OutputStream? = null
    private var memberBytes = 0L
    private var totalBytes = 0L
    private var crc = CRC32()

    init { check(Files.isDirectory(stage, LinkOption.NOFOLLOW_LINKS)) }

    // JNI names are public and stable. Application paths always come from the checked Kotlin index.
    fun beginMember(rawName: ByteArray, size: Long, directory: Boolean) {
        val expected = planned.getOrNull(indexOfMember)
        val decoded = Rar5Index.decodeUtf8(rawName)
        val name = if (directory) decoded.removeSuffix("/") else decoded
        checkOutput(member == null && expected != null && expected.name == name &&
            expected.size == size && expected.directory == directory)
        val path = stage.resolve(name).normalize()
        checkOutput(path != stage && path.startsWith(stage))
        memberBytes = 0L
        crc.reset()
        if (directory) {
            Files.createDirectories(path)
        } else {
            Files.createDirectories(path.parent)
            out = Files.newOutputStream(path, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)
        }
        member = expected
    }

    fun writeMember(bytes: ByteArray, count: Int) {
        val expected = member
        checkOutput(expected != null && !expected.directory && count in 1..minOf(bytes.size, 64 * 1024) &&
            count.toLong() <= expected.size - memberBytes &&
            count.toLong() <= plannedBytes - totalBytes)
        checkNotNull(out).write(bytes, 0, count)
        crc.update(bytes, 0, count)
        memberBytes += count
        totalBytes += count
    }

    fun endMember() {
        val expected = checkNotNull(member)
        checkOutput(memberBytes == expected.size &&
            (expected.crc32 == null || expected.directory || crc.value == expected.crc32))
        out?.close()
        out = null
        member = null
        indexOfMember++
        if (!expected.directory) files += expected.name
    }

    fun verifiedFiles(): List<String> {
        checkOutput(member == null && indexOfMember == planned.size && totalBytes == plannedBytes)
        return files.toList()
    }

    override fun close() { out?.close(); out = null }

    private fun checkOutput(ok: Boolean) = require(ok) { "RAR5 解压结果与已核验的原始成员不一致" }
}
