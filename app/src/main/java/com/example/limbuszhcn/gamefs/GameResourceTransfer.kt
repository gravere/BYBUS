package com.example.limbuszhcn.gamefs

import com.example.limbuszhcn.update.toLowerHex
import java.io.*
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.security.MessageDigest
import java.util.Properties
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.zip.ZipInputStream

data class ResourceTransferProgress(val phase: String, val bytes: Long, val total: Long)
data class ResourceTransferResult(val files: Int, val bytes: Long, val keptExisting: Int = 0, val sourceVersion: Long)

/** Streaming resource migration with an optional signed game prefix. Existing resources and account data are never replaced. */
class GameResourceTransfer(
    storage: GameStorage,
    private val stagingRoot: Path,
    private val gameVersion: Long,
    private val cancelled: () -> Boolean = { false },
    private val progress: (ResourceTransferProgress) -> Unit = {}
) {
    private val roots = storage.resourceMigrationRoots().mapValues { it.value.toAbsolutePath().normalize() }
    private data class Entry(val path: String, val size: Long, val hash: String)
    private var lastProgress = 0L
    private var lastPhase = ""
    init { require(gameVersion > 0) { "请先同步已安装的游戏" } }

    fun exportResources(output: OutputStream): ResourceTransferResult = synchronized(LOCK) {
        recoverUnlocked()
        ResourceArchiveWriter(roots, gameVersion, cancelled, progress).write(output)
    }

    internal fun exportGame(output: OutputStream, apks: List<Path>): ResourceTransferResult = synchronized(LOCK) {
        require(apks.isNotEmpty())
        recoverUnlocked()
        ResourceArchiveWriter(roots, gameVersion, cancelled, progress).write(output, apks)
    }

    fun importResources(input: InputStream, validateSource: () -> Unit = {}): ResourceTransferResult =
        restore(input, validateSource, null, null)

    internal fun importGame(input: InputStream, validate: (OriginalGameArchive.Staged) -> Unit,
                            commit: (OriginalGameArchive.Staged) -> Unit): ResourceTransferResult =
        restore(input, {}, validate, commit)

    private fun restore(input: InputStream, validateSource: () -> Unit,
                        verifyGame: ((OriginalGameArchive.Staged) -> Unit)?,
                        activate: ((OriginalGameArchive.Staged) -> Unit)?): ResourceTransferResult = synchronized(LOCK) {
        recoverUnlocked()
        Files.createDirectories(stagingRoot)
        val stage = Files.createDirectory(stagingRoot.resolve("transfer-${UUID.randomUUID()}"))
        var committed = false
        try {
            var stagedGame: OriginalGameArchive.Staged? = null
            var copied = 0L
            val actual = linkedMapOf<String, Entry>()
            var index: List<Entry>? = null
            var sourceVersion = 0L
            var total = 0L
            var count = 0
            BufferedInputStream(input, 256 * 1024).use { source ->
              // ZipInputStream stops at the central directory, before the producing process has
              // necessarily finished writing. Keep the pipe open until the bounded tail reaches EOF.
              val borrowed = object : FilterInputStream(source) { override fun close() = Unit }
              ZipInputStream(borrowed).use { zip ->
                if (verifyGame != null) {
                    val original = OriginalGameArchive.read(zip, stage, ::checkCancelled) { done, size ->
                        report("正在读取原版安装包", done, size)
                    }
                    report("正在校验签名和分包", original.bytes, original.bytes + (original.resourceBytes ?: 0L))
                    verifyGame(original)
                    stagedGame = original
                }
                val header = zip.nextEntry?.name
                require(header != OriginalGameArchive.HEADER) { "这是完整游戏包，请选择「完整游戏」迁入" }
                require(header == HEADER) { "不是有效的 Limbus 资源迁移包" }
                val metadata = Properties().apply { load(ByteArrayInputStream(readBounded(zip, 16 * 1024))) }
                require(metadata.getProperty("format") == FORMAT && metadata.getProperty("package") == PACKAGE) { "迁移包格式或游戏不匹配" }
                total = metadata.getProperty("bytes")?.toLongOrNull() ?: -1
                count = metadata.getProperty("files")?.toIntOrNull() ?: -1
                sourceVersion = metadata.getProperty("versionCode")?.toLongOrNull() ?: -1
                require(total in 1..MAX_BYTES && count in 1..MAX_FILES && sourceVersion > 0) { "迁移包大小或版本信息无效" }
                // Android's NIO provider does not implement getFileStore. File uses
                // the platform statvfs path and remains usable on all supported APIs.
                require(stagedGame == null || stagedGame?.version == sourceVersion) { "游戏程序与资源版本不一致" }
                require(stagedGame?.resourceBytes?.let { it == total } != false) { "游戏包与资源清单大小不一致" }
                val apkBytes = stagedGame?.bytes ?: 0L
                require(stage.toFile().usableSpace > total + apkBytes + 64 * 1024 * 1024) { "空间不足：迁入前需要暂存并校验整份资源" }
                var entry = zip.nextEntry
                while (entry != null) {
                    checkCancelled()
                    require(!entry.isDirectory) { "迁移包包含非预期目录" }
                    when {
                        entry.name == INDEX -> {
                            require(index == null) { "迁移包校验清单重复" }
                            val data = DataInputStream(ByteArrayInputStream(readBounded(zip, MAX_INDEX_BYTES)))
                            val length = data.readInt()
                            require(length == count) { "迁移包文件数量不匹配" }
                            index = List(length) { Entry(data.readUTF(), data.readLong(), data.readUTF()) }
                            require(data.read() == -1) { "迁移包校验清单包含多余数据" }
                        }
                        entry.name.startsWith("data/") -> {
                            val name = entry.name.removePrefix("data/")
                            require(allowed(name) && actual.size < count && !actual.containsKey(name)) { "迁移包路径无效、重复或超出范围" }
                            val target = safeStagePath(stage, name)
                            Files.createDirectories(target.parent)
                            val digest = MessageDigest.getInstance("SHA-256")
                            val size = Files.newOutputStream(target).use { output ->
                                copy(zip, output, minOf(MAX_FILE_BYTES, total - copied)) { chunk, read ->
                                    digest.update(chunk, 0, read); copied += read
                                    report("正在暂存并校验资源", apkBytes + copied, apkBytes + total)
                                }
                            }
                            actual[name] = Entry(name, size, digest.digest().toLowerHex())
                        }
                        else -> error("迁移包包含非资源内容")
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
              }
              val tail = ByteArray(32 * 1024)
              var tailBytes = 0L
              while (true) {
                  checkCancelled()
                  val read = source.read(tail)
                  if (read < 0) break
                  tailBytes += read
                  require(tailBytes <= MAX_FILES * 1024L + 65536L) { "迁移包尾部数据过大" }
              }
              validateSource()
            }
            val expected = requireNotNull(index) { "迁移包缺少 SHA-256 校验清单" }
            require(actual.size == count && copied == total && expected.size == actual.size &&
                expected.map { it.path }.toSet().size == expected.size && expected.all { actual[it.path] == it }) { "资源校验失败，未更改现有资源" }
            checkCancelled()
            var kept = 0
            var added = 0
            FileOutputStream(stage.resolve(JOURNAL).toFile()).use { journal ->
                expected.forEach { item ->
                    checkCancelled()
                    val target = destination(item.path)
                    Files.createDirectories(target.parent)
                    if (Files.exists(target, NOFOLLOW_LINKS)) {
                        require(Files.isRegularFile(target, NOFOLLOW_LINKS)) { "目标资源不是普通文件" }
                        kept++
                    } else {
                        // Persist the rollback intent before making the new file visible.
                        journal.write((item.path + "\n").toByteArray(Charsets.UTF_8))
                        journal.fd.sync()
                        Files.move(safeStagePath(stage, item.path), target)
                        added++
                    }
                    report("正在合并资源", added.toLong() + kept, expected.size.toLong())
                }
            }
            stagedGame?.let { game ->
                checkCancelled()
                report("正在启用独立副本", 0, 0)
                requireNotNull(activate).invoke(game)
            }
            Files.createFile(stage.resolve(COMPLETE))
            committed = true
            ResourceTransferResult(added, copied + (stagedGame?.bytes ?: 0L), kept, sourceVersion)
        } finally {
            if (!committed) rollback(stage)
            deleteStage(stage)
        }
    }

    fun recoverInterruptedImports() = synchronized(LOCK) { recoverUnlocked() }

    private fun recoverUnlocked() {
        if (!Files.isDirectory(stagingRoot, NOFOLLOW_LINKS)) return
        Files.list(stagingRoot).use { paths -> paths.filter {
            it.fileName.toString().startsWith("transfer-") && Files.isDirectory(it, NOFOLLOW_LINKS)
        }.forEach { stage ->
            if (!Files.exists(stage.resolve(COMPLETE))) rollback(stage)
            deleteStage(stage)
        } }
    }

    private fun rollback(stage: Path) {
        val journal = stage.resolve(JOURNAL)
        if (!Files.isRegularFile(journal, NOFOLLOW_LINKS)) return
        require(Files.size(journal) <= MAX_INDEX_BYTES) { "资源恢复记录超过上限" }
        val completedLines = String(Files.readAllBytes(journal), Charsets.UTF_8)
            .substringBeforeLast('\n', "").lineSequence().filter(String::isNotBlank).toList()
        completedLines.asReversed().forEach { name ->
            require(allowed(name)) { "资源恢复记录无效" }
            Files.deleteIfExists(destination(name))
        }
    }

    private fun destination(name: String): Path {
        require(allowed(name)) { "资源路径不在允许范围内" }
        val root = requireNotNull(roots[name.substringBefore('/')])
        val target = root.resolve(name.substringAfter('/')).normalize()
        require(target.startsWith(root)) { "资源路径越界" }
        var part: Path? = target
        while (part != null && part.startsWith(root)) {
            require(!Files.isSymbolicLink(part)) { "资源路径包含符号链接" }
            part = part.parent
        }
        return target
    }

    private fun allowed(name: String): Boolean = ResourceArchivePaths.allowed(name, roots.keys)

    private fun safeStagePath(stage: Path, name: String): Path {
        require(allowed(name)) { "暂存资源路径无效" }
        return stage.resolve("data").resolve(name).normalize().also { require(it.startsWith(stage.resolve("data"))) }
    }

    private fun deleteStage(stage: Path) {
        require(stage.toAbsolutePath().normalize().startsWith(stagingRoot.toAbsolutePath().normalize()) &&
            stage.fileName.toString().startsWith("transfer-")) { "暂存目录越界" }
        Files.walk(stage).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
    }

    private val copyBuffer by lazy { ByteArray(128 * 1024) }
    private fun copy(input: InputStream, output: OutputStream, limit: Long, onBytes: (ByteArray, Int) -> Unit): Long {
        val buffer = copyBuffer
        var size = 0L
        while (true) {
            checkCancelled()
            // ZipInputStream often returns only a few hundred bytes per call. Batch the
            // writes and digest updates, without a second allocation for every resource.
            var count = 0
            while (count < buffer.size) {
                val read = input.read(buffer, count, buffer.size - count)
                if (read < 0) break
                require(read > 0 && size + count + read <= limit) { "资源数据超出声明大小或迁移上限" }
                count += read
            }
            if (count == 0) break
            size += count
            output.write(buffer, 0, count)
            onBytes(buffer, count)
        }
        return size
    }

    private fun readBounded(input: InputStream, limit: Int): ByteArray = ByteArrayOutputStream().use { output ->
        copy(input, output, limit.toLong()) { _, _ -> }; output.toByteArray()
    }
    private fun checkCancelled() { if (cancelled()) throw CancellationException("资源迁移已取消") }
    private fun report(phase: String, bytes: Long, total: Long) {
        val now = System.nanoTime()
        if (phase != lastPhase || now - lastProgress >= 200_000_000L) {
            progress(ResourceTransferProgress(phase, bytes, total)); lastProgress = now; lastPhase = phase
        }
    }

    companion object {
        private val LOCK = Any()
        private const val PACKAGE = "com.ProjectMoon.LimbusCompany"
        private const val FORMAT = "limbus-resources-v1"
        private const val HEADER = "migration.properties"
        private const val INDEX = "checksums.bin"
        private const val JOURNAL = "journal.tsv"
        private const val COMPLETE = "complete"
        private const val MAX_FILES = 50_000
        private const val MAX_FILE_BYTES = 16L * 1024 * 1024 * 1024
        private const val MAX_BYTES = 64L * 1024 * 1024 * 1024
        private const val MAX_INDEX_BYTES = 32 * 1024 * 1024
    }
}
