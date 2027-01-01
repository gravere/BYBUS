package com.example.limbuszhcn.container

import com.example.limbuszhcn.gamefs.GameStorage
import com.example.limbuszhcn.gamefs.PatchInstallSummary
import com.example.limbuszhcn.gamefs.PatchUninstallSummary
import com.example.limbuszhcn.update.PatchManifest
import com.example.limbuszhcn.update.FileDigestSession
import com.example.limbuszhcn.measureStartup
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.writeText

/**
 * 将 GitHub 汉化包编译成运行时索引，并通过容器存储管理激活、刷新与卸载状态。
 *
 * @param cacheRoot 汉化下载、解压和运行时索引的宿主缓存根目录。
 * @param storage 容器内游戏本地化资源的访问边界。
 */
class ContainerPatchInstaller(
    private val cacheRoot: Path,
    private val storage: GameStorage,
    private val installedApkPaths: () -> List<String> = { emptyList() },
    private val releaseMetadata: (() -> String)? = null,
    private val onProgress: (String) -> Unit = {},
    private val onCount: (String, Int, Int) -> Unit = { _, _, _ -> }
) {
    private val memo by lazy { TranslationDigestMemo(indexRoot().resolve("verified-bytes-v1.properties")) }
    private fun session(repair:Boolean)=if(repair || storage !is ContainerWorkspaceStorage)
        FileDigestSession() else FileDigestSession(memo::digest)

    /**
     * 从指定 GitHub Releases 页面获取最新汉化包并激活完整运行时索引。
     *
     * @param releaseUrl 公开的 GitHub Releases 页面或兼容的 GitHub API 地址。
     * @param installedVersion 已知的本地汉化版本；非空时仅接受更高版本。
     * @return 本次索引编译、资源就绪度和激活状态摘要。
     */
    fun installFromGitHub(releaseUrl: String, installedVersion: Long? = null,
                          forceRebuild: Boolean = false): PatchInstallSummary {
        val digests = session(forceRebuild)
        val result = measureStartup("release_and_translation_files") {
            com.example.limbuszhcn.update.TranslationRepository(cacheRoot, releaseMetadata, digests::sha256, onProgress)
                .checkLatest(releaseUrl, installedVersion)
        }
        return activateVerifiedRedirect(result.outputDirectory, result.manifest, digests, forceRebuild)
    }

    /** Revalidate archive, extracted files, source snapshot and index even when the API is offline. */
    fun verifyCachedForLaunch(forceRebuild: Boolean = false): PatchInstallSummary {
        onProgress(if (forceRebuild) "校验本地汉化包" else "更新暂不可用，校验本地汉化")
        val digests = session(forceRebuild)
        val cached = measureStartup("cached_translation_files") {
            com.example.limbuszhcn.update.TranslationRepository(cacheRoot, fileDigest = digests::sha256)
                .verifiedForLaunch(activeInstallSummary()?.version)
        }
        return activateVerifiedRedirect(cached.outputDirectory, cached.manifest, digests, forceRebuild)
    }

    /**
     * 安装已经在本地准备好的补丁目录，主要用于离线测试和兼容旧补丁流程。
     *
     * @param patchDirectory 已解压且与清单匹配的补丁目录。
     * @param manifest 描述补丁版本、文件哈希和目标路径的清单。
     * @return 实际写入容器存储的文件摘要。
     */
    fun installPrepared(patchDirectory: Path, manifest: PatchManifest): PatchInstallSummary {
        return LegacyFilePatchMigration(storage).install(patchDirectory, manifest)
    }

    /**
     * 读取当前已通过完整性检查的运行时索引状态。
     *
     * @return 存在有效激活状态时返回安装摘要，否则返回 `null`。
     */
    fun activeInstallSummary(): PatchInstallSummary? {
        val live = LiveTranslationStore(cacheRoot).read()
        TranslationIndexStore(indexRoot()).activeManifest(session(false)::sha256)?.let { properties ->
            val sameRelease = live == null || live.version == properties.getProperty("version")
            return PatchInstallSummary(
                version = live?.version ?: properties.getProperty("version", "unknown"),
                writtenFiles = properties.getProperty("availableSourceFileCount")
                    ?.toIntOrNull() ?: 0,
                indexActivated = sameRelease,
                previousIndexPreserved = !sameRelease,
                liveResourcesReady = live != null,
                candidateSourceFiles = properties.getProperty("candidateSourceFileCount")
                    ?.toIntOrNull() ?: 0,
                availableSourceFiles = properties.getProperty("availableSourceFileCount")
                    ?.toIntOrNull() ?: 0,
                sourceRecordCount = properties.getProperty("sourceRecordCount")
                    ?.toIntOrNull() ?: 0
            )
        }
        return live?.let { PatchInstallSummary(it.version, 0, indexActivated = false,
            candidateSourceFiles = it.entries.size, liveResourcesReady = true) }
    }

    /**
     * 使用最近一次缓存的 GitHub 汉化包重新编译并激活运行时索引。
     *
     * @return 重新编译后的资源统计和索引激活摘要。
     */
    fun refreshActiveRedirects(): PatchInstallSummary {
        val patchDirectory = latestPatchDirectory()
            ?: throw IllegalStateException("没有可刷新重定向的汉化缓存，请先安装汉化包")
        val manifestFile = patchDirectory.resolve("manifest.json")
        require(manifestFile.isRegularFile()) {
            "汉化缓存缺少 manifest.json: $manifestFile"
        }
        val manifest = PatchManifest.fromJson(manifestFile.readText(Charsets.UTF_8))
        return activateRedirect(patchDirectory, manifest)
    }

    /**
     * 用所选汉化包与日、英、韩原文生成全文、上下文和术语索引。
     *
     * @param patchDirectory 已解压的汉化包缓存目录。
     * @param manifest 汉化包文件清单和版本信息。
     * @return 候选资源、有效原文配对和索引激活结果。
     */
    fun activateRedirect(patchDirectory: Path, manifest: PatchManifest): PatchInstallSummary {
        return activateVerifiedRedirect(patchDirectory, manifest, FileDigestSession())
    }

    internal fun activateImported(directory: Path, manifest: PatchManifest, forceRebuild: Boolean = false): PatchInstallSummary =
        activateVerifiedRedirect(directory, manifest, session(forceRebuild), forceRebuild)

    private fun activateVerifiedRedirect(patchDirectory: Path, manifest: PatchManifest,
                                         digests: FileDigestSession, forceRebuild: Boolean = false): PatchInstallSummary {
        onProgress("校验游戏文本与汉化索引")
        val preparedRoot = patchDirectory.toAbsolutePath().normalize()
        manifest.entries.forEach {
            require(preparedRoot.resolve(it.cachePath).normalize().startsWith(preparedRoot)) {
                "汉化清单文件超出准备目录"
            }
        }
        onProgress("加载汉化资源")
        val originalPaths = HashMap<String,String>()
        fun sourceFor(target:String) = originalPaths.getOrPut(target) {
            japaneseSourceFor(storage.resolvePatchTarget(target))
        }
        val store = TranslationIndexStore(indexRoot())
        val active = measureStartup("active_index_validation") { store.activeManifest(digests::sha256) }
        val buildCache = TranslationBuildCache(indexRoot().resolve("build-receipt.properties"))
        val localizeRoot = storage.rootPath().replace('\\', '/').trimEnd('/')
        val inputs = manifest.entries.filterNot { com.example.limbuszhcn.translation.NoticeTexts.isResource(it.targetPath) }.mapNotNull { entry ->
            val source = patchDirectory.resolve(entry.cachePath).toAbsolutePath().normalize()
            if (!source.isRegularFile() || !source.name.endsWith(".json", ignoreCase = true)) null
            else TranslationBuildCache.Input(source, sourceFor(entry.targetPath))
        }
        val bundledHints = measureStartup("bundled_hints") { BundledBattleHints.read(installedApkPaths()) }
        fun localizedSource(japanesePath: String, locale: String): String {
            val relative = japanesePath.removePrefix("$localizeRoot/jp/")
            val directory = relative.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
            val name = relative.substringAfterLast('/').removePrefix("JP_")
            return "$localizeRoot/$locale/$directory${locale.uppercase(java.util.Locale.ROOT)}_$name"
        }
        val localizedInputs = inputs.flatMap { input -> SOURCE_TEXT_LOCALES.map { locale ->
            TranslationBuildCache.Input(input.translation, localizedSource(input.originalPath, locale))
        } }
        val sourceNameCounts = inputs.groupingBy { it.originalPath.substringAfterLast('/') }.eachCount()
        fun inputIdentity(hints: Map<String, String>): String {
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            hints.toSortedMap().forEach { (name, text) ->
                digest.update(name.toByteArray(Charsets.UTF_8)); digest.update(0)
                digest.update(text.toByteArray(Charsets.UTF_8)); digest.update(0)
            }
            return "${manifest.requestedVersion}:${manifest.archiveSha256}:" +
                digest.digest().joinToString("") { "%02x".format(it) }
        }
        val identity = inputIdentity(bundledHints)
        val expectedOriginalPaths = localizedInputs.map { it.originalPath }
        fun sourceReader(): (String, Int) -> ByteArray? = (storage as? ContainerWorkspaceStorage)?.indexSourceReader(expectedOriginalPaths)
            ?: storage::readAtMost
        val readOriginal by lazy {sourceReader()}
        val originalHashes=if(forceRebuild) null else (storage as? ContainerWorkspaceStorage)
            ?.indexSourceHashes(expectedOriginalPaths,memo::digest)
        val parallel = storage is ContainerWorkspaceStorage && inputs.size >= 128 &&
            Runtime.getRuntime().let { it.availableProcessors() >= 4 && it.maxMemory() >= 384L * 1024 * 1024 }
        // The catalogue and source snapshot only read immutable input files. Keep
        // the file-digest session on one worker; UI callbacks stay on this thread.
        val validationDone = java.util.concurrent.atomic.AtomicInteger()
        fun validateSources() = measureStartup("translation_input_validation") {
            buildCache.fingerprint(identity, localizedInputs, storage, digests::sha256, {file,n -> readOriginal(file,n)}, originalHashes) { done, total ->
                if (parallel) validationDone.set(done) else onCount("核对游戏原文", done, total)
            }
        }
        val validation = if (parallel) java.util.concurrent.FutureTask { validateSources() }.also {
            Thread(it, "bybus-index-sources").start()
        } else null
        val fingerprint = try {
            measureStartup("translation_catalogue") {
                LiveTranslationStore(cacheRoot).prepare(patchDirectory, manifest, forceRebuild,
                    checking = { done, total -> onCount("核对汉化目录", done, total) },
                    progress = { done, total -> onCount("读取汉化包", done, total) }) { target ->
                    sourceFor(target).removePrefix(storage.rootPath().replace('\\', '/').trimEnd('/') + "/")
                }
            }
            if (validation == null) validateSources() else {
                while (!validation.isDone) {
                    onCount("核对游戏原文", validationDone.get(), localizedInputs.size)
                    try {
                        validation.get(200, java.util.concurrent.TimeUnit.MILLISECONDS)
                    } catch (_: java.util.concurrent.TimeoutException) { continue }
                }
                validation.get()
            }
        } finally {
            if (validation != null && !validation.isDone) validation.cancel(true)
        }
        // Legacy overlays must also be cleared on the fast path.
        Files.deleteIfExists(activeRedirectFile())
        Files.deleteIfExists(pendingRedirectFile())
        if (!forceRebuild && buildCache.matches(fingerprint, active)) {
            if(storage is ContainerWorkspaceStorage)memo.commit()
            return PatchInstallSummary(
                version = active!!.getProperty("version"),
                writtenFiles = active.getProperty("availableSourceFileCount").toInt(),
                candidateSourceFiles = active.getProperty("candidateSourceFileCount").toInt(),
                availableSourceFiles = active.getProperty("availableSourceFileCount").toInt(),
                sourceRecordCount = active.getProperty("sourceRecordCount").toInt(),
                liveResourcesReady = true,
                reusedIndex = true
            )
        }
        onProgress("适配更新后的游戏文本")
        val rebuildStarted = System.nanoTime()
        var activeFiles = 0
        val candidateFiles = inputs.size
        val availableByLocale = SOURCE_TEXT_LOCALES.associateWith { 0 }.toMutableMap()
        var readableFiles = 0
        var pairedFiles = 0
        // Only large rebuilds on memory-constrained devices need the external merge.
        // Keep the cache hit and the small startup-only dictionary on their usual paths.
        val heapMb = Runtime.getRuntime().maxMemory() / (1024 * 1024)
        val scratch = if (storage is ContainerWorkspaceStorage && inputs.size >= 128 && heapMb < 384)
            TranslationRecordRuns(cacheRoot) else null
        scratch.use {
            val indexCompiler = TranslationIndexCompiler(parallelProofs = parallel, runs = scratch)
            val startupCompiler = TranslationIndexCompiler()
            val pairCache = TranslationPairCache(cacheRoot.resolve("paired-records"), !forceRebuild)
            fun reportPairProgress(processed: Int, phase: String) = runCatching {
                com.example.limbuszhcn.PersistentDiagnosticLog.info(TAG,
                    "translation_pair_progress phase=$phase processed=$processed/$candidateFiles " +
                        "readable=$readableFiles paired=$pairedFiles available=$availableByLocale " +
                        "heapMb=$heapMb externalMerge=${scratch != null}")
            }
            data class PairedTable(val rows: List<TranslationIndexRecord>, val startup: Boolean,
                                   val available: List<String>, val readable: Int, val paired: Int, val hasRecords: Boolean)
            pairCache.use {
                fun pairTable(input: TranslationBuildCache.Input): PairedTable {
                    val source = input.translation
                    val japaneseSource = input.originalPath
                    val release by lazy(LazyThreadSafetyMode.NONE) { Files.readAllBytes(source) }
                    val decoded by lazy(LazyThreadSafetyMode.NONE) {
                        TranslationJsonPairer.decodeRelease(release.toString(Charsets.UTF_8))
                    }
                    // Only uniquely named manifest resources can be matched to a bundled name.
                    val bundledName = japaneseSource.substringAfterLast('/')
                    val isStartupTable = sourceNameCounts[bundledName] == 1 &&
                        BundledBattleHints.isStartupTable(bundledName) &&
                        japaneseSource == "$localizeRoot/jp/$bundledName"
                    val rows = ArrayList<TranslationIndexRecord>()
                    val available = ArrayList<String>(3)
                    var readable = 0
                    var paired = 0
                    var hasRecords = false
                    for (locale in SOURCE_TEXT_LOCALES) {
                        val sourcePath = localizedSource(japaneseSource, locale)
                        val bundled = bundledHints[sourcePath.substringAfterLast('/')].takeIf { isStartupTable }
                        if (bundled != null) {
                            runCatching { TranslationJsonPairer.pairDecoded(sourcePath, bundled, decoded) }
                                .getOrNull()?.records?.let(rows::addAll)
                        }
                        val original = readOriginal(sourcePath, LiveTranslationStore.MAX_JSON_BYTES.toInt()) ?: continue
                        readable++
                        val records = runCatching { pairCache.records(sourcePath, original, release) {
                            val text = original.toString(Charsets.UTF_8)
                            val pair = TranslationJsonPairer.pairDecoded(sourcePath, text, decoded)
                            val all = pair.records.toMutableList()
                            if (pair.matchedFields < pair.sourceFields) {
                                val matched = pair.records.mapTo(hashSetOf()) { it.id to it.field }
                                TranslationJsonPairer.pair(sourcePath, text, text).records.filter { (it.id to it.field) !in matched }.let(all::addAll)
                            }
                            // A marker records pairing coverage without leaking into the runtime index.
                            all + TranslationIndexRecord("", "", "__pair_quality", if (pair.records.isNotEmpty()) "1" else "0", if (pair.sufficientlyPaired) "1" else "0")
                        } }.getOrNull() ?: continue
                        paired++
                        val sufficientlyPaired = records.lastOrNull()?.takeIf { it.field == "__pair_quality" }?.translation == "1"
                        if (sufficientlyPaired) available.add(locale)
                        records.filterNotTo(rows) { it.field == "__pair_quality" }
                        hasRecords = hasRecords || records.lastOrNull()?.source == "1"
                    }
                    return PairedTable(rows, isStartupTable, available, readable, paired, hasRecords)
                }
                fun accept(table: PairedTable) {
                    table.rows.forEach(indexCompiler::add)
                    if (table.startup) table.rows.forEach(startupCompiler::add)
                    readableFiles += table.readable
                    pairedFiles += table.paired
                    table.available.forEach { availableByLocale[it] = availableByLocale.getValue(it) + 1 }
                    if (table.hasRecords) activeFiles++
                }
                // Pair at most two small files, then merge in manifest order. Large
                // chapters stay serial so the live JSON working set remains bounded.
                val worker = if (parallel) java.util.concurrent.Executors.newSingleThreadExecutor() else null
                try {
                    var pos = 0
                    var lastReport = -8
                    var nextDiagnostic = 0
                    while (pos < inputs.size) {
                        if (pos >= nextDiagnostic) { reportPairProgress(pos, "pairing"); nextDiagnostic += 128 }
                        if (pos - lastReport >= 8) { onCount("构建汉化", pos, inputs.size); lastReport = pos }
                        val current = inputs[pos++]
                        if (worker != null && pos < inputs.size && Files.size(current.translation) <= 256 * 1024 &&
                            Files.size(inputs[pos].translation) <= 256 * 1024) {
                            val second = inputs[pos++]
                            val next = worker.submit<PairedTable> { pairTable(second) }
                            accept(pairTable(current))
                            accept(next.get())
                        } else accept(pairTable(current))
                    }
                } finally {
                    worker?.shutdownNow()
                    worker?.awaitTermination(30, java.util.concurrent.TimeUnit.SECONDS)
                }
            }
            onCount("构建汉化", inputs.size, inputs.size)
            onProgress("整理汉化索引")
            // The production path is runtime-only. Stale merged-file redirects must not survive an
            // upgrade from the earlier experiment.
            Files.deleteIfExists(activeRedirectFile())
            Files.deleteIfExists(pendingRedirectFile())
            val availableFiles = availableByLocale.values.maxOrNull() ?: 0
            reportPairProgress(candidateFiles, "compiling")
            val compiledIndex = indexCompiler.compile(
                version = manifest.requestedVersion,
                archiveSha256 = manifest.archiveSha256,
                candidateSourceFileCount = candidateFiles,
                availableSourceFileCount = availableFiles,
                progress = { done, total -> onCount("整理汉化索引", done, total) }
            )
            val resourcesReady = hasSufficientOriginalSources(availableFiles, candidateFiles)
            if (!resourcesReady && storage is ContainerWorkspaceStorage) runCatching {
                com.example.limbuszhcn.PersistentDiagnosticLog.info(TAG,
                    "localize index sources readable=$readableFiles paired=$pairedFiles candidate=$candidateFiles "+
                        containerLocalizeEvidence(java.io.File(storage.rootPath())))
            }
            val previousIndexAvailable = active != null
            val previousCount = active?.getProperty("sourceRecordCount")?.toIntOrNull() ?: 0
            val recordCountSafe = previousCount == 0 || compiledIndex.sourceRecordCount * 100L >= previousCount * 90L
            reportPairProgress(candidateFiles, "revalidating")
            val latestReadOriginal = sourceReader()
            val stableInputs = fingerprint == buildCache.fingerprint(identity, localizedInputs, storage, readOriginal = latestReadOriginal,
                progress = { done, total -> onCount("复核索引来源", done, total) }) &&
                identity == inputIdentity(BundledBattleHints.read(installedApkPaths()))
            val activated = resourcesReady && recordCountSafe && stableInputs && compiledIndex.uniqueEntryCount > 0
            val activationReason = when {
                activated -> "ready"
                !stableInputs -> "inputs_changed"
                !resourcesReady -> "insufficient_pairs"
                !recordCountSafe -> "record_drop"
                else -> "empty_index"
            }
            var startupAvailable = false
            var startupRecords: Int? = null
            if (activated) {
                val activeIndex = store.activate(compiledIndex) { done, total -> onCount("写入汉化索引", done, total) }
                runCatching { android.util.Log.i(
                    TAG,
                    "Activated multilingual full-text translation index version=${manifest.requestedVersion}" +
                        " unique=${compiledIndex.uniqueEntryCount}" +
                        " terms=${compiledIndex.termEntries.size}" +
                        " sources=${compiledIndex.sourceRecordCount}" +
                        " conflicts=${compiledIndex.conflictCount}" +
                        " dominant=${compiledIndex.dominantEntryCount}" +
                        " path=$activeIndex"
                ) }
                patchDirectory.resolve(ACTIVE_MARKER_FILE).writeText("runtime-index-jp-ui\n", Charsets.UTF_8)
                store.activeManifest()?.let { buildCache.save(fingerprint, it) }
                if(!forceRebuild && storage is ContainerWorkspaceStorage)memo.commit()
                store.clearBootstrap()
                measureStartup("translation_pair_prune") { pairCache.use { it.prune() } }
            } else if (!resourcesReady) {
                runCatching { android.util.Log.w(
                    TAG,
                    "Game text resources not ready version=${manifest.requestedVersion}" +
                        " available=$availableFiles candidate=$candidateFiles" +
                        " preserved=$previousIndexAvailable"
                ) }
            } else {
                runCatching { android.util.Log.w(
                    TAG,
                        "Translation index not activated reason=$activationReason version=${manifest.requestedVersion}" +
                        " preserved=$previousIndexAvailable"
                ) }
            }
            if (!activated && !previousIndexAvailable) {
                val startup = startupCompiler.compile(manifest.requestedVersion, manifest.archiveSha256)
                startupRecords = startup.sourceRecordCount
                if (stableInputs && startup.uniqueEntries.isNotEmpty()) {
                    store.activate(startup, bootstrap = true)
                    startupAvailable = true
                } else {
                    // Do not reuse startup text from a different/partially changing APK snapshot.
                    store.clearBootstrap()
                }
            }
            runCatching {
                if (!Files.exists(cacheRoot.resolve(".source-switch/ready"))) {
                    val retained = store.pruneAndRetainedVersions() + manifest.requestedVersion
                    if (!manifest.requestedVersion.startsWith("local-"))
                        com.example.limbuszhcn.update.TranslationRepository(cacheRoot).prune(retained)
                }
            }
            runCatching { com.example.limbuszhcn.PersistentDiagnosticLog.info("LimbusStartup",
                "phase=translation_index_rebuild elapsedMs=${(System.nanoTime() - rebuildStarted) / 1_000_000}" +
                    " activated=$activated preserved=${!activated && previousIndexAvailable} stableInputs=$stableInputs" +
                        " reason=$activationReason recordCountSafe=$recordCountSafe previousRecords=$previousCount" +
                        " sourceRecords=${compiledIndex.sourceRecordCount} uniqueEntries=${compiledIndex.uniqueEntryCount}" +
                    " bundledTables=${bundledHints.size} readableFiles=$readableFiles pairedFiles=$pairedFiles" +
                    " availableFiles=$availableFiles candidateFiles=$candidateFiles" +
                        " localePairs=$availableByLocale" +
                        " startupActivated=$startupAvailable startupCompiled=${startupRecords != null}" +
                        " startupRecords=${startupRecords ?: "not_run"}") }
            return PatchInstallSummary(
                version = manifest.requestedVersion,
                writtenFiles = activeFiles,
                indexActivated = activated,
                candidateSourceFiles = candidateFiles,
                availableSourceFiles = availableFiles,
                sourceRecordCount = compiledIndex.sourceRecordCount,
                previousIndexPreserved = !activated && previousIndexAvailable,
                startupIndexAvailable = startupAvailable,
                liveResourcesReady = true,
                pendingReason = when {
                    activated -> null
                    !stableInputs -> "资源正在变化，保留已有汉化，请在游戏下载结束后重试"
                    !resourcesReady -> "有效游戏原文或译文配对不足，需要完成资源下载"
                    !recordCountSafe -> "新索引记录数量异常减少，已保留上一版汉化"
                    else -> "尚无可用的文本映射"
                }
            )
        }
    }

    /**
     * 仅停用当前运行时索引；不修改任何游戏资源，允许重复执行。
     *
     * @return 删除或恢复文件的卸载摘要。
     */
    fun uninstallLatest(): PatchUninstallSummary {
        val version = activeInstallSummary()?.version ?: "未启用"
        LiveTranslationStore(cacheRoot).deactivate()
        TranslationIndexStore(indexRoot()).deactivate()
        Files.deleteIfExists(activeRedirectFile())
        Files.deleteIfExists(pendingRedirectFile())
        Files.deleteIfExists(indexRoot().resolve("build-receipt.properties"))
        // No game-resource writes, and no selection based on the latest cached release.
        return PatchUninstallSummary(version, 0)
    }

    /** Explicit legacy migration only; not called by runtime deactivation. */
    fun restorePrepared(patchDirectory: Path, manifest: PatchManifest): PatchUninstallSummary =
        LegacyFilePatchMigration(storage).restore(patchDirectory, manifest)

    private fun activeRedirectFile(): Path =
        cacheRoot.resolve(ACTIVE_REDIRECT_FILE)

    private fun pendingRedirectFile(): Path =
        cacheRoot.resolve(PENDING_REDIRECT_FILE)

    private fun indexRoot(): Path =
        cacheRoot.resolve(TRANSLATION_INDEX_DIR)

    private fun japaneseSourceFor(resolvedTarget: String): String {
        val normalized = resolvedTarget.replace('\\', '/')
        val root = storage.rootPath().trimEnd('/').replace('\\', '/')
        val relative = normalized.removePrefix(root).removePrefix("/")
        val withoutLanguage = relative
            .removePrefix("en/")
            .removePrefix("kr/")
            .removePrefix("jp/")
        val slash = withoutLanguage.lastIndexOf('/')
        val directory = if (slash >= 0) withoutLanguage.substring(0, slash + 1) else ""
        val fileName = if (slash >= 0) withoutLanguage.substring(slash + 1) else withoutLanguage
        val baseName = LANGUAGE_PREFIX_REGEX.replace(fileName, "")
        return "$root/jp/${directory}JP_$baseName"
    }

    private fun latestPatchDirectory(): Path? {
        val patchRoot = cacheRoot.resolve("patch-cache")
        if (!patchRoot.isDirectory()) {
            return null
        }
        return Files.list(patchRoot).use { paths ->
            paths
                .filter { it.isDirectory() && it.name.toLongOrNull() != null && it.resolve("manifest.json").isRegularFile() }
                .sorted { left, right -> comparePatchDirectories(right, left) }
                .findFirst()
                .orElse(null)
        }
    }

    private fun comparePatchDirectories(left: Path, right: Path): Int {
        val leftVersion = left.name.toLongOrNull()
        val rightVersion = right.name.toLongOrNull()
        if (leftVersion != null && rightVersion != null) {
            return leftVersion.compareTo(rightVersion)
        }
        return Files.getLastModifiedTime(left).compareTo(Files.getLastModifiedTime(right))
    }

    companion object {
        private const val ACTIVE_REDIRECT_FILE = "active-redirects.tsv"
        private const val PENDING_REDIRECT_FILE = "pending-redirects.tsv"
        private const val ACTIVE_MARKER_FILE = ".active-redirect"
        private const val TRANSLATION_INDEX_DIR = "translation-index"
        private const val TAG = "LimbusZhCN"
        private val LANGUAGE_PREFIX_REGEX = Regex("^(EN|KR|JP)_")
    }

}

internal fun hasSufficientOriginalSources(available: Int, candidate: Int): Boolean =
    candidate > 0 && available * 100L >= candidate * 90L
