package com.example.limbuszhcn.container

import com.example.limbuszhcn.gamefs.GameStorage
import com.example.limbuszhcn.gamefs.GameTextLanguage
import com.example.limbuszhcn.gamefs.GameTextLanguageState
import com.example.limbuszhcn.storage.AtomicFiles
import com.example.limbuszhcn.update.sha256
import java.util.UUID
import com.example.limbuszhcn.gamefs.GameStorageProbe
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.Properties
import java.util.stream.Collectors
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.inputStream
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.outputStream

class ContainerWorkspaceStorage @JvmOverloads constructor(
    private val localizeRoot: Path,
    private val migrationRoots: Map<String, Path> = mapOf("assets" to localizeRoot.parent.parent),
    private val language: () -> GameTextLanguageState? = { GameTextLanguageState(GameTextLanguage.Japanese, "jp") },
    private val indexFallbackRoot: Path? = null
) : GameStorage {
    override fun textLanguage() = language()
    override fun resourceMigrationRoots(): Map<String, Path> = migrationRoots
    override fun japaneseResourceMetadata() = textResourceMetadata(GameTextLanguage.Japanese)
    override fun textResourceMetadata(language: GameTextLanguage): Map<String, String> = textResources(language).associateWith { key ->
            val path = localizeRoot.resolve(key)
            com.example.limbuszhcn.storage.reliableFileChangeStamp(path) ?: path.sha256()
    }
    override fun japaneseResources() = textResources(GameTextLanguage.Japanese)
    override fun textResources(language: GameTextLanguage): List<String> {
        val jp = localizeRoot.resolve(language.code)
        if (!Files.isDirectory(jp, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return emptyList()
        val base = localizeRoot.toRealPath()
        return Files.walk(jp, 32).use { paths ->
            val files = paths.filter { Files.isRegularFile(it, java.nio.file.LinkOption.NOFOLLOW_LINKS) &&
                it.fileName.toString().startsWith(language.code.uppercase(java.util.Locale.ROOT) + "_") && it.fileName.toString().endsWith(".json") }
                .limit(5001).iterator().asSequence().toList()
            require(files.size <= 5000) { "游戏文本文件数量超出限制" }
            files.map { path ->
                require(path.toRealPath().startsWith(base) && Files.size(path) <= 2L * 1024 * 1024) { "游戏文本路径或大小无效" }
                localizeRoot.relativize(path).toString().replace('\\', '/')
            }.sorted()
        }
    }
    override fun clearDownloadedResources() =
        com.example.limbuszhcn.gamefs.DownloadedResourceCleaner.clear(localizeRoot, migrationRoots)
    override fun probe(): GameStorageProbe {
        val en = localizeRoot.resolve("en")
        val jp = localizeRoot.resolve("jp")
        fun jsonCount(directory: Path): Int = if (!Files.isDirectory(directory)) 0 else Files.walk(directory).use { paths ->
            paths.filter { it.isRegularFile() && it.name.endsWith(".json", ignoreCase = true) }.count().toInt()
        }
        return GameStorageProbe(
            exists = Files.isDirectory(en),
            jsonFileCount = jsonCount(en),
            remoteListPresent = localizeRoot.resolve("RemoteLocalizeFileList.json").isRegularFile(),
            japaneseExists = Files.isDirectory(jp),
            japaneseJsonFileCount = jsonCount(jp)
        )
    }

    override fun exists(path: String): Boolean =
        resolveAbsolute(path).exists()

    override fun read(path: String): ByteArray? {
        val target = resolveAbsolute(path)
        return if (target.isRegularFile()) {
            Files.readAllBytes(target)
        } else {
            null
        }
    }

    override fun readAtMost(path: String, limit: Int): ByteArray? =
        readWithin(localizeRoot, resolveAbsolute(path), limit)

    // Choose one extracted guest tree per locale, never mix generations file-by-file.
    internal fun indexSourceReader(expectedPaths: List<String>): (String, Int) -> ByteArray? =
        indexSourceReaderForLocale { expectedPaths.asSequence() }

    // Construct candidates only when both roots contain this locale, stopping at the
    // first readable source. Pin the selected roots before any game text is translated.
    internal fun indexSourceReaderForLocale(paths: (String) -> Sequence<String>): (String, Int) -> ByteArray? =
        localeReader(paths,::readWithin)

    internal fun indexSourceHashes(paths: List<String>, digest:(Path)->String): (String,Int)->String? =
        localeReader({ paths.asSequence() }) { root,target,limit,owner ->
            validatedSource(root,target,limit,owner)?.let { digest(it.first) }
        }

    private fun <T> localeReader(paths:(String)->Sequence<String>, load:(Path,Path,Int,Path?)->T?): (String,Int)->T? {
        // Resolve each owner once per verification pass. Every individual target still
        // goes through toRealPath and the containment check, including nested links.
        val primary = runCatching { localizeRoot.toRealPath() }.getOrNull()
        fun primaryRead(path:String,limit:Int) = load(localizeRoot,resolveAbsolute(path),limit,primary)
        val fallback = indexFallbackRoot ?: return ::primaryRead
        fun hasLocale(root: Path, locale: String) = Files.isDirectory(
            root.resolve(locale), java.nio.file.LinkOption.NOFOLLOW_LINKS)
        val absoluteRoot = rootPath()
        val alternate = SOURCE_TEXT_LOCALES.filterTo(hashSetOf()) { locale ->
            if (!hasLocale(fallback, locale)) return@filterTo false
            if (!hasLocale(localizeRoot, locale)) return@filterTo true
            // A placeholder directory, unrelated JSON, or zero-byte download isn't a source.
            // Probe only exact manifest paths; the first readable primary original pins the locale.
            val prefix = "$absoluteRoot/$locale/"
            paths(locale).none { path ->
                path.startsWith(prefix) && readAtMost(path, LiveTranslationStore.MAX_JSON_BYTES.toInt()) != null
            }
        }
        if(alternate.isEmpty()) return ::primaryRead
        val owners=alternate.associateWith { runCatching { fallback.resolve(it).toRealPath() }.getOrNull() }
        return read@{ path, limit ->
            val relative = localizeRoot.toAbsolutePath().normalize()
                .relativize(resolveAbsolute(path).toAbsolutePath().normalize())
            val locale = relative.getName(0).toString()
            if (locale !in alternate) return@read primaryRead(path, limit)
            val name = relative.fileName.toString()
            if (relative.nameCount < 2 || !name.startsWith(locale.uppercase(java.util.Locale.ROOT) + "_") ||
                !name.endsWith(".json")) return@read null
            load(fallback.resolve(locale), fallback.resolve(relative), limit,owners[locale])
        }
    }

    private fun validatedSource(root: Path,target:Path,limit:Int,owner:Path?):Pair<Path,Long>? {
        return try {
            val attrs=Files.readAttributes(target, java.nio.file.attribute.BasicFileAttributes::class.java,
                java.nio.file.LinkOption.NOFOLLOW_LINKS)
            if (!attrs.isRegularFile) return null
            val file = target.toRealPath()
            if (!file.startsWith(owner ?: root.toRealPath())) return null
            val size = attrs.size()
            if (size !in 1L..limit.toLong()) return null
            file to size
        } catch (_: IOException) { null }
    }

    private fun readWithin(root: Path, target: Path, limit: Int, owner:Path?=null): ByteArray? {
        val (file,size)=validatedSource(root,target,limit,owner) ?:return null
        return try {
            java.io.DataInputStream(Files.newInputStream(file)).use { stream ->
                val bytes = ByteArray(size.toInt())
                stream.readFully(bytes)
                bytes.takeIf { stream.read() == -1 }
            }
        } catch (_: IOException) {
            null
        }
    }

    override fun write(path: String, source: Path) {
        val target = resolveAbsolute(path)
        target.parent.createDirectories()
        val temp = target.parent.resolve("${target.fileName}.tmp-${System.currentTimeMillis()}")
        source.inputStream().use { input ->
            temp.outputStream().use { output -> input.copyTo(output) }
        }
        Files.move(
            temp,
            target,
            java.nio.file.StandardCopyOption.REPLACE_EXISTING,
            java.nio.file.StandardCopyOption.ATOMIC_MOVE
        )
    }

    override fun delete(path: String): Boolean =
        Files.deleteIfExists(resolveAbsolute(path))

    override fun deleteResource(relativePath: String): Boolean =
        Files.deleteIfExists(resolveResourceAbsolute(relativePath))

    override fun resolvePatchTarget(targetPath: String): String {
        val relative = targetPath.removePrefix("en/")
        val slash = relative.lastIndexOf('/')
        val prefixedRelative = if (slash >= 0) {
            relative.substring(0, slash + 1) + "EN_" + relative.substring(slash + 1)
        } else {
            "EN_$relative"
        }
        val prefixed = rootPath().trimEnd('/') + "/en/" + prefixedRelative
        return if (exists(prefixed)) {
            prefixed
        } else {
            rootPath().trimEnd('/') + "/" + targetPath
        }
    }

    override fun rootPath(): String =
        localizeRoot.toAbsolutePath().normalize().toString().replace('\\', '/')

    private fun resolveAbsolute(path: String): Path {
        val root = localizeRoot.toAbsolutePath().normalize()
        val absolute = if (path.startsWith(rootPath())) {
            root.resolve(path.removePrefix(rootPath()).removePrefix("/"))
        } else {
            root.resolve(path.removePrefix("/"))
        }.toAbsolutePath().normalize()
        if (!absolute.startsWith(root)) {
            throw IOException("Rejected path outside container Localize root: $path")
        }
        return absolute
    }

    private fun resolveResourceAbsolute(path: String): Path {
        val root = localizeRoot.parent.toAbsolutePath().normalize()
        val absolute = root.resolve(path.removePrefix("/")).toAbsolutePath().normalize()
        if (!absolute.startsWith(root)) {
            throw IOException("Rejected path outside container resource root: $path")
        }
        return absolute
    }
}

class LocalContainerRuntime(
    private val workspaceRoot: Path
) : ContainerRuntime {
    private val metadataFile = workspaceRoot.resolve("container-state.properties")
    private val repairFile = workspaceRoot.resolve("import-repair.properties")
    private val localizeRoot = workspaceRoot
        .resolve("virtual-data")
        .resolve(GAME_PACKAGE)
        .resolve("files")
        .resolve("Assets")
        .resolve("Resources_moved")
        .resolve("Localize")

    override fun status(): ContainerStatus {
        val metadata = readMetadata()
        val imported = metadata != null && importedSplitApkPaths().let { paths ->
            paths.isNotEmpty() && paths.size == metadata.getProperty("importedSplits")?.toIntOrNull() && paths.all { Files.isRegularFile(Paths.get(it)) }
        }
        val importedSplits = metadata?.getProperty("importedSplits")?.toIntOrNull() ?: 0
        val versionCode = metadata?.getProperty("versionCode")?.toLongOrNull()
        val source = metadata?.getProperty("source")
        return ContainerStatus(
            available = true,
            gameImported = imported,
            message = if (imported) {
                buildString {
                    append("容器工作区已导入游戏")
                    if (versionCode != null) append(" v").append(versionCode)
                    if (importedSplits > 0) append(", ").append(importedSplits).append(" 个 split")
                }
            } else {
                "容器工作区待导入游戏"
            },
            importedSplits = importedSplits,
            importedVersionCode = versionCode,
            importSource = source,
            requiresInstalledGameResync = Files.exists(repairFile)
        )
    }

    override fun importGame(request: GameImportRequest): GameImportResult = importGame(request) { }

    /** Metadata is the commit point. An external failure leaves old snapshots and a repair marker. */
    internal fun importGame(request: GameImportRequest, referencedApks: () -> List<String> = { emptyList() },
                            install: (GameImportRequest) -> Unit): GameImportResult {
        require(request.splitApkPaths.isNotEmpty()) { "需要至少一个 APK" }
        val sources = request.splitApkPaths.map { Paths.get(it).toAbsolutePath().normalize() }
        require(sources.all { Files.isRegularFile(it) }) { "游戏 APK 集合不完整，请重试同步" }
        require(sources.map { it.fileName.toString() }.distinct().size == sources.size) { "APK 文件名重复" }
        val generations = workspaceRoot.resolve("imports").also { it.createDirectories() }
        val committed = readMetadata()
        val recovery = ImportSnapshotRecovery(workspaceRoot)
        // Query first: an IPC error must not be interpreted as an unused snapshot.
        val references = referencedApks()
        val resumed = recovery.candidate(request, sources)
        recovery.prune(committed, references, resumed?.first?.fileName?.toString())
        val id = resumed?.first?.fileName?.toString() ?: UUID.randomUUID().toString()
        val candidate = resumed?.first ?: generations.resolve(id)
        val splits = candidate.resolve("splits").also { it.createDirectories() }
        val metadata = resumed?.second ?: Properties().apply {
            setProperty("packageName", GAME_PACKAGE)
            setProperty("importedSplits", sources.size.toString())
            setProperty("source", request.source)
            setProperty("generation", id)
            request.versionCode?.let { setProperty("versionCode", it.toString()) }
        }
        val reuse = ImportSnapshotReuse(workspaceRoot)
        if (resumed == null) try {
            sources.forEachIndexed { index, source ->
                val before = source.sha256()
                val target = splits.resolve(source.fileName)
                reuse.copyOrLink(source, target, before, committed)
                require(target.sha256() == before && source.sha256() == before) { "复制期间游戏包已变化，请重试同步" }
                metadata.setProperty("apk.$index", target.fileName.toString())
                metadata.setProperty("sha256.$index", before)
            }
            AtomicFiles.properties(candidate.resolve("snapshot.properties"), metadata)
        } catch (error: Exception) {
            AtomicFiles.deleteOwnedTree(generations, candidate)
            throw error
        }
        val previous = committed?.getProperty("generation")?.let {
            if (it == id) committed.getProperty("previousGeneration") else it
        }
        val privateFiles = sources.map { splits.resolve(it.fileName) }
        val paths = if (request.source == com.lody.virtual.helper.compat.PrivateGameSource.SOURCE) {
            // Verify the exact private bytes before attempting registration, even after recovery.
            val ordered = sealGameSnapshot(privateFiles, metadata, android.os.Build.VERSION.SDK_INT)
            AtomicFiles.properties(candidate.resolve("snapshot.properties"), metadata)
            ordered
        } else privateFiles.map { it.toString() }
        val prepared = request.copy(splitApkPaths = paths)
        AtomicFiles.properties(repairFile, Properties().apply {
            setProperty("candidate", id)
            setProperty("phase", "installing")
        })
        install(prepared)
        localizeRoot.resolve("en").createDirectories()
        previous?.let { metadata.setProperty("previousGeneration", it) }
        AtomicFiles.properties(metadataFile, metadata)
        Files.deleteIfExists(repairFile)
        // Only prune after a complete commit. Never touch legacy splits or game data here.
        runCatching {
            recovery.prune(metadata, referencedApks())
        }
        return GameImportResult(sources.size, GAME_PACKAGE, request.versionCode, request.source)
    }

    override fun storage(): GameStorage =
        ContainerWorkspaceStorage(localizeRoot)

    internal fun compactSnapshots(): Long = ImportSnapshotReuse(workspaceRoot).compact(readMetadata())

    fun importedSplitApkPaths(): List<String> {
        val current = readMetadata()
        val generation = current?.getProperty("generation")
        val splitDir = if (generation == null) workspaceRoot.resolve("splits") else {
            require(generation.matches(Regex("[0-9a-f-]{36}"))) { "Invalid import generation" }
            workspaceRoot.resolve("imports").resolve(generation).resolve("splits")
        }
        if (!splitDir.exists()) {
            return emptyList()
        }
        if (current?.getProperty("source") == com.lody.virtual.helper.compat.PrivateGameSource.SOURCE) {
            val count = current.getProperty("importedSplits")?.toIntOrNull() ?: return emptyList()
            if (count !in 1..32) return emptyList()
            return (0 until count).map { i ->
                val name = current.getProperty("entry.$i") ?: return emptyList()
                val file = splitDir.resolve(name)
                if (file.parent != splitDir || !name.endsWith(".apk") || Files.isSymbolicLink(file)) return emptyList()
                file.toAbsolutePath().normalize().toString()
            }
        }
        return Files.list(splitDir).use { paths ->
            paths
                .filter { it.isRegularFile() && it.name.endsWith(".apk", ignoreCase = true) }
                .sorted { left, right ->
                    fun rank(path: Path): Int =
                        if (path.name.equals("base.apk", ignoreCase = true)) 0 else 1
                    compareBy<Path> { rank(it) }.thenBy { it.name }.compare(left, right)
                }
                .map { it.toAbsolutePath().normalize().toString() }
                .collect(Collectors.toList())
        }
    }

    override fun launchGame() {
        throw ContainerRuntimeUnavailableException("真实容器运行时尚未接入;当前仅完成工作区与文件系统 Spike")
    }

    private fun readMetadata(): Properties? {
        if (!metadataFile.isRegularFile()) {
            return null
        }
        return runCatching { AtomicFiles.readProperties(metadataFile) }.getOrNull()
    }

    companion object {
        const val GAME_PACKAGE = "com.ProjectMoon.LimbusCompany"
    }
}
