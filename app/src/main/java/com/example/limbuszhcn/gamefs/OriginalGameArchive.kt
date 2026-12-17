package com.example.limbuszhcn.gamefs

import com.example.limbuszhcn.update.GameApkSet
import com.example.limbuszhcn.update.GamePackageFiles
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Optional, bounded prefix of the resource ZIP. No Android account or BYBUS directories.
 * APKs remain byte-for-byte signed originals, never extracted under a supplied filename. */
internal object OriginalGameArchive {
    const val HEADER = "game.properties"
    private const val FORMAT = "bybus-original-v1"
    private const val PACKAGE = "com.ProjectMoon.LimbusCompany"
    private fun apkName(index: Int) = if (index == 0) "base.apk" else "part-$index.apk"

    fun write(zip: ZipOutputStream, version: Long, files: List<Path>, resourceBytes: Long, checkCancelled: () -> Unit,
              progress: (Long, Long) -> Unit): Long {
        require(files.size in 1..GameApkSet.MAX_APKS && files.distinct().size == files.size)
        val sizes = files.map {
            require(Files.isRegularFile(it, NOFOLLOW_LINKS))
            Files.size(it).also { size -> require(size in 1..GamePackageFiles.MAX_BYTES) }
        }
        val total = sizes.sum()
        require(total in 1..GamePackageFiles.MAX_BYTES)
        zip.putNextEntry(ZipEntry(HEADER))
        Properties().apply {
            setProperty("format", FORMAT)
            setProperty("package", PACKAGE)
            setProperty("versionCode", version.toString())
            setProperty("count", files.size.toString())
            setProperty("bytes", total.toString())
            setProperty("resourceBytes", resourceBytes.toString())
        }.store(zip, "Original APK set and downloaded resources")
        zip.closeEntry()
        val buffer = ByteArray(256 * 1024)
        var copied = 0L
        var last = 0L
        files.forEachIndexed { i, file ->
            checkCancelled()
            val stamp = Files.getLastModifiedTime(file, NOFOLLOW_LINKS)
            zip.putNextEntry(ZipEntry("apks/" + apkName(i)))
            var actual = 0L
            Files.newInputStream(file, NOFOLLOW_LINKS).use { input ->
                while (true) {
                    checkCancelled()
                    val n = input.read(buffer)
                    if (n < 0) break
                    actual += n
                    check(actual <= sizes[i]) { "迁出过程中安装文件已变化" }
                    zip.write(buffer, 0, n)
                    copied += n
                    val now = System.nanoTime()
                    if (now - last >= 200_000_000L) { progress(copied, total); last = now }
                }
            }
            check(actual == sizes[i] && Files.getLastModifiedTime(file, NOFOLLOW_LINKS) == stamp) { "迁出过程中安装文件已变化" }
            zip.closeEntry()
        }
        return copied
    }

    data class Staged(val apks: List<Path>, val version: Long, val bytes: Long, val resourceBytes: Long?)

    fun read(zip: ZipInputStream, stage: Path, checkCancelled: () -> Unit, progress: (Long, Long) -> Unit): Staged {
        require(zip.nextEntry?.name == HEADER) { "请选择整体导出的游戏包。只有资源的 ZIP 请用「仅资源」迁入。" }
        val buf = ByteArray(256 * 1024)
        val header = ByteArrayOutputStream()
        while (true) {
            val count = zip.read(buf, 0, 4096)
            if (count == -1) break
            require(header.size() + count <= 16384) { "游戏包清单过大" }
            header.write(buf, 0, count)
        }
        val p = Properties().apply { load(ByteArrayInputStream(header.toByteArray())) }
        require(p.getProperty("format") == FORMAT && p.getProperty("package") == PACKAGE) { "游戏包格式不匹配" }
        val version = p.getProperty("versionCode")?.toLongOrNull() ?: 0
        val count = p.getProperty("count")?.toIntOrNull() ?: 0
        val total = p.getProperty("bytes")?.toLongOrNull() ?: 0
        require(version > 0 && count in 1..GameApkSet.MAX_APKS && total in 1..GamePackageFiles.MAX_BYTES) { "游戏包清单无效" }
        // Older full backups have only the APK size. Check both sizes again against the
        // following resource manifest before writing any resource files.
        val resources = p.getProperty("resourceBytes")?.let { raw ->
            requireNotNull(raw.toLongOrNull()?.takeIf { it in 1..64L * 1024 * 1024 * 1024 }) { "游戏包资源大小无效" }
        }
        val allBytes = total + (resources ?: 0L)
        require(stage.toFile().usableSpace > allBytes + total + 64L * 1024 * 1024) { "可用空间不足，无法暂存完整游戏包" }
        val dir = Files.createDirectory(stage.resolve("apks"))
        var done = 0L
        val files = List(count) { i ->
            val name = apkName(i)
            require(zip.nextEntry?.name == "apks/$name") { "安装分包不全或顺序有误" }
            val start = done
            val path = dir.resolve(name)
            Files.newOutputStream(path, java.nio.file.StandardOpenOption.CREATE_NEW).buffered(128 * 1024).use { out ->
                while (true) {
                    checkCancelled()
                    val n = zip.read(buf)
                    if (n == -1) break
                    done += n
                    require(done <= total) { "安装文件大小异常" }
                    out.write(buf, 0, n)
                    progress(done, allBytes)
                }
            }
            require(done > start) { "安装文件为空" }
            path
        }
        require(done == total) { "游戏包不完整" }
        return Staged(files, version, total, resources)
    }
}
