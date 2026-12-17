package com.example.limbuszhcn.mods

import com.example.limbuszhcn.container.LocalContainerRuntime
import com.example.limbuszhcn.container.TranslationJsonPairer
import com.example.limbuszhcn.storage.AtomicFiles
import org.json.JSONArray
import org.json.JSONObject
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Paths
import java.util.UUID

// This bounds the on-disk index, not the number of simultaneously loaded textures.
// Each record contributes at most two ASCII names of <= 42 bytes plus dimensions.
private const val MAX_PORTRAIT_ROWS = 512
private const val PORTRAIT_COMPILER = 9
private const val RAW_PORTRAIT_BUDGET = 128L * 1024 * 1024

/** Compiles a whole selection before publishing it. No writes to any game resource. */
internal class ModActivation(
    private val store: ModStore,
    private val allowCompleteBundleQa: Boolean = com.example.limbuszhcn.BuildConfig.LOCAL_COMPLETE_BUNDLE_QA,
) {
    class Blocked(val category: Category, message: String, val unavailable: Set<String> = emptySet()) :
        IllegalArgumentException(message)
    enum class Category { MISSING_DEPENDENCY, MISSING_GAME_RESOURCE, UNVERIFIED_TARGET, ENGINE_MISMATCH, UNSUPPORTED_RUNTIME, MEMORY_BUDGET, INCOMPATIBLE_DATA }

    data class Conflict(val target: String, val packages: List<String>)
    data class Result(val packages: Int, val files: Int, val conflicts: List<Conflict>, val generation: String?)
    private fun bindingKey(asset: ModStore.Asset): String =
        AudioModImport.runtimeEvent(asset.kind, asset.target)?.let { "WAVE:" + it.lowercase(java.util.Locale.ROOT) }
            ?: (asset.kind.name + ":" + asset.target)

    fun conflicts(items: List<ModStore.Package> = store.list()): List<Conflict> = items.filter { it.enabled && it.font==null }.flatMap { p ->
        p.assets.filter { it.kind!=ModStore.Kind.SHARED || p.shared }.map { bindingKey(it) to p.name }
    }
        .groupBy({ it.first }, { it.second }).filterValues { it.size > 1 }.map { Conflict(it.key, it.value) }

    private data class SourceBinding(val path: Path, val size: Long, val modified: Long, val sha256: String) {
        fun metadataStillMatches(): Boolean = Files.isRegularFile(path, NOFOLLOW_LINKS) &&
            Files.size(path) == size && Files.getLastModifiedTime(path, NOFOLLOW_LINKS).toMillis() == modified

        fun stillMatches(): Boolean = metadataStillMatches() && ModStore.digest(path) == sha256 && metadataStillMatches()

        fun json(): JSONObject = JSONObject().put("source", path.toString()).put("sourceSize", size)
            .put("sourceModified", modified).put("sourceHash", sha256)

        companion object {
            fun capture(path: Path): SourceBinding {
                require(Files.isRegularFile(path, NOFOLLOW_LINKS)) { "目标游戏资源不可用" }
                val size = Files.size(path)
                val modified = Files.getLastModifiedTime(path, NOFOLLOW_LINKS).toMillis()
                val binding = SourceBinding(path, size, modified, ModStore.digest(path))
                require(binding.metadataStillMatches()) { "游戏资源正在更新，请更新完成后重试" }
                return binding
            }

            fun from(row: JSONObject) = SourceBinding(Paths.get(row.getString("source")), row.getLong("sourceSize"),
                row.getLong("sourceModified"), row.getString("sourceHash"))
        }
    }

    fun prepare(roots: Map<String, Path>, gameVersion: String): Result =
        compile({ roots }, gameVersion, candidate = null)

    /** Compile cached output from the real Android base, but never select or activate an imported package. */
    fun prepareCandidate(item: ModStore.Package, roots: Map<String, Path>, gameVersion: String): Result =
        compile({ roots }, gameVersion, candidate = item)

    // A document picker can outlive the container service. Use the committed workspace
    // version, not the virtual package manager. Launch still revalidates the actual game.
    fun prepareLocal(candidate: ModStore.Package? = null, resourceRoots: () -> Map<String, Path>): Result {
        val workspace = LocalContainerRuntime(store.root.resolveSibling("container-workspace")).status()
        return compile({
            if (!workspace.gameImported || (workspace.importedVersionCode ?: 0) <= 0 || workspace.requiresInstalledGameResync)
                throw Blocked(Category.MISSING_GAME_RESOURCE, "请先在首页完成游戏导入或更新，再重新检测。")
            resourceRoots()
        }, workspace.importedVersionCode?.toString() ?: "unknown", candidate)
    }

    private fun compile(resourceRoots: () -> Map<String, Path>, gameVersion: String,
                        candidate: ModStore.Package?, exclude: Set<String> = emptySet()): Result = synchronized(lock) {
        val activePackages = if (candidate == null) store.list().filter { it.enabled && it.font==null } else listOf(candidate)
        val skipped = exclude.toMutableSet()
        if (skipped.isNotEmpty()) {
            // Recompute priority and remove dependent packages as a unit. Never change user switches.
            do {
                val changed = activePackages.filter { item -> item.dependencies.any { it in skipped } }
                    .map { it.id }.let(skipped::addAll)
            } while (changed)
        }
        val selected = activePackages.filterNot { it.id in skipped }
        if (skipped.isNotEmpty() && selected.isEmpty())
            throw Blocked(Category.MISSING_GAME_RESOURCE, "没有可独立启用的 Mod")
        require(selected.none { ModStore.Kind.FONT in it.kinds }) { "字体由游戏启动时单独载入" }
        val conflicts = if (candidate == null) conflicts(selected) else emptyList()
        if (selected.isEmpty()) {
            val active = store.root.resolve("active.json")
            val pointer = ModStore.readObject(active)
            if (pointer.optBoolean("enabled") || pointer.optBoolean("launchSkipped"))
                ModStore.writeJson(active, ModLivePointer.stamp(JSONObject().put("schema", 1).put("enabled", false)))
            return@synchronized Result(0,0,conflicts,null)
        }
        // Candidate preparation compiles only this package, but its dependencies
        // belong to the current selection, not to the one-element candidate list.
        if (selected.any { it.dependencies.isNotEmpty() }) {
            val library = store.list().associateBy { it.id }
            selected.forEach { p ->
                val missing = p.dependencies.firstOrNull { id ->
                    val dependency = library[id]
                    dependency == null || !dependency.enabled || dependency.font != null
                }
                if (missing != null) {
                    val dependency = library[missing]
                    val action = if (dependency == null) "导入并启用依赖包（${missing.take(8)}）"
                        else "启用依赖包「${dependency.name}」"
                    throw Blocked(Category.MISSING_DEPENDENCY, "请先$action，再启用「${p.name}」。")
                }
            }
        }
        val entries = selected.flatMap { p ->
            val assets=p.assets.filterNot { it.kind == ModStore.Kind.PLUGIN }
            if(assets.none { it.kind!=ModStore.Kind.STYLE && (it.kind!=ModStore.Kind.SHARED || p.shared) })
                throw Blocked(Category.UNSUPPORTED_RUNTIME,"「${p.name}」没有独立可用的资源，Android 不能直接运行桌面插件")
            if(assets.any { it.kind==ModStore.Kind.WAVE && !AudioModImport.playable(it.target) &&
                        !(gameVersion=="506" && VoiceSampleQaProfile.matches(it)) })
                throw Blocked(Category.UNSUPPORTED_RUNTIME,"「${p.name}」未指定可匹配的语音或音效事件。背景音乐请从音乐页添加。")
            assets.map { a -> Triple(p,a,store.assetPath(p,a)) }
        }
        entries.filter { it.second.kind == ModStore.Kind.BANK }.forEach { (_, asset, path) ->
            // Revalidate old imports before reusing an already compiled generation.
            ModStore.bankFormatIssue(path, asset.target)?.let { throw Blocked(Category.INCOMPATIBLE_DATA, it) }
        }
        val voices = entries.filter { VoiceSampleQaProfile.matches(it.second) }
        if (voices.size > 1) throw Blocked(Category.UNSUPPORTED_RUNTIME, "同一语音只允许一个试验替换")
        val sidecarPackages = entries.filter { BattleSidecarQaProfile.reserved(it.second) }
        require(sidecarPackages.size <= 1 && sidecarPackages.all { BattleSidecarQaProfile.matches(it.second, gameVersion) }) {
            "隔离资源包只能用于限定版本的本地验收"
        }
        val appearances=entries.filter{it.second.kind==ModStore.Kind.APPEARANCE}
            .map{AndroidAppearance.parse(it.second.target).first()}
        require(appearances.distinct().size==appearances.size){"同一人格只能同时启用一份完整战斗外观"}
        // A complete sprite pack owns its own animation and geometry. Joining
        // two packs by filename can pair one pack's style with another's frames.
        // Keep independent overlays, audio, translations and portraits composable.
        val visuals = setOf(ModStore.Kind.STYLE,ModStore.Kind.FX,ModStore.Kind.FRAME,ModStore.Kind.SPINE)
        val owners = entries.filter { it.second.kind==ModStore.Kind.FRAME }
            .groupBy({it.second.target.substringBefore('/')},{it.first.id})
            .mapValues { it.value.distinct() }
        val skins = entries.filter { (_,asset,_) ->
            asset.kind in SkinPack.kinds || (asset.kind==ModStore.Kind.WAVE && AudioModImport.playable(asset.target))
        }.filter { it.second.kind!=ModStore.Kind.SHARED || it.first.shared }
            // Older imports may still contain the flattened fallback for this unit.
            // Keep portraits, voice and text, but never overlay two sets of battle art.
            .filterNot { (pkg,asset,_) ->
                val unit = asset.target.substringBefore('/')
                val packs = owners[unit].orEmpty()
                asset.kind in visuals && (unit in appearances || (pkg.id in packs && pkg.id != packs.last()))
            }
            .associateBy { bindingKey(it.second) }.values
        val regularEntries = entries.filterNot { BattleSidecarQaProfile.reserved(it.second) || it.second.kind in SkinPack.kinds }
        val needsBase = regularEntries.any { (_, asset, _) -> when (asset.kind) {
            ModStore.Kind.OBJECT, ModStore.Kind.BUNDLE, ModStore.Kind.BANK, ModStore.Kind.APPEARANCE -> true
            else -> false
        } }
        val rootPaths = if (needsBase) resourceRoots().values.map { it.toAbsolutePath().normalize() }.distinct() else emptyList()
        val sourceRoots = JSONArray(rootPaths.map(Path::toString).sorted())
        val selectedIds = selected.map { it.id }
        val sharedIds = JSONArray(selected.filter { it.shared }.map { it.id })
        val completeQaActive = entries.any { isCompleteTestAsset(it.second, gameVersion) }
        val current=ModStore.readObject(store.root.resolve("active.json"))
        val activeId=current.optString("generation")
        if(current.optBoolean("enabled")&&activeId.matches(Regex("[a-f0-9]{64}"))) {
            val ready=store.root.resolve("generations").resolve(activeId)
            val saved=runCatching { ModStore.readObject(ready.resolve("generation.json")) }.getOrNull()
            val ids=saved?.optJSONArray("packages")?.let{a->(0 until a.length()).map{a.getString(it)}}
            val resources=saved?.optJSONArray("resources")
            if (current.optInt("launchOmitted")==skipped.size && saved?.optInt("portraitCompiler")==PORTRAIT_COMPILER && (skins.isEmpty() || saved.optInt("skinCompiler")==SkinBattleFrames.VERSION) && saved.optBoolean("detailHotQa") == com.example.limbuszhcn.BuildConfig.QUALIFIED_DETAIL_RELOAD && saved.optString("gameVersion") == gameVersion && ids == selectedIds && (saved.optJSONArray("shared") ?: JSONArray()).toString()==sharedIds.toString() && resources != null &&
                saved.optJSONArray("sourceRoots")?.toString() == sourceRoots.toString() &&
                saved.has("voiceSampleQa") == voices.isNotEmpty() &&
                saved.has("battleSidecarQa") == sidecarPackages.isNotEmpty()) {
                val unchanged = runCatching {
                    (0 until resources.length()).all { i ->
                        val row = resources.getJSONObject(i)
                        if (row.optBoolean("preparedWholeQa") && !completeQaActive) return@all false
                        val binding = SourceBinding.from(row)
                        rootPaths.any { binding.path.startsWith(it) } && binding.stillMatches()
                    }
                }.getOrDefault(false)
                if (unchanged && runCatching { ModRuntime.openGeneration(ready) }.isSuccess)
                    return@synchronized Result(selected.size, entries.size, conflicts, activeId)
            }
        }
        val inventory = mutableListOf<Path>()
        rootPaths.filter { sourceRoots.length() != 0 && Files.isDirectory(it) }.forEach { root ->
            Files.walk(root,16).use { paths -> paths.forEach { file ->
                if (Files.isRegularFile(file) && !Files.isSymbolicLink(file)) { require(inventory.size < 200000) { "游戏资源数量超过检查上限" }; inventory.add(file) }
            } }
        }
        fun target(hash: String, outer: String? = null): Path {
            require(hash.matches(Regex("[a-fA-F0-9]{32}"))) { "完整资源包需要明确的 32 位目标资源编号" }
            val found = inventory.filter {
                it.fileName.toString() == "__data" && it.parent.fileName.toString().equals(hash,true) &&
                    (outer == null || it.parent.parent?.fileName?.toString().equals(outer, true))
            }
            if (found.size != 1) throw Blocked(Category.UNVERIFIED_TARGET, if(found.isEmpty()) "在本机未找到与此 Mod 匹配的目标资源 ${hash.take(8)}。无法判断是尚未下载，还是来自其他平台或版本；需要确认当前 Android 版本的对应资源。"
                else "找到多份目标资源 ${hash.take(8)}，无法确定该用哪一份。已保留原版和 Mod。")
            return found.single()
        }
        fun objectBundle(target: String) = target.substringBeforeLast('/')
        fun resourceKey(asset: ModStore.Asset) =
            if (asset.kind == ModStore.Kind.OBJECT) objectBundle(asset.target) else asset.target
        val sourceFiles = linkedMapOf<String,Path>()
        // Collect every absent/ambiguous cache target in one pass. Never attribute an
        // arbitrary compilation error to a package or retry each package separately.
        val missing = mutableSetOf<String>()
        var targetFailure: Blocked? = null
        for ((owner, a, _) in regularEntries) {
            try {
                when (a.kind) {
                    ModStore.Kind.OBJECT -> {
                        val key = resourceKey(a)
                        sourceFiles[key] = target(key.substringAfterLast('/'), key.substringBeforeLast('/', "").ifEmpty { null })
                    }
                    ModStore.Kind.APPEARANCE -> {
                        val (_, cache, version) = AndroidAppearance.parse(a.target)
                        sourceFiles[a.target] = target(version, cache)
                    }
                    ModStore.Kind.BUNDLE -> sourceFiles[a.target] = target(
                        a.target, COMPLETE_CACHE_NAME.takeIf { isCompleteTestAsset(a, gameVersion) })
                    ModStore.Kind.BANK -> {
                        val found = inventory.filter { it.fileName.toString() == a.target }
                        if (found.size != 1) throw Blocked(Category.MISSING_GAME_RESOURCE, "未找到唯一的音频资源 ${a.target}")
                        sourceFiles[a.target] = found.single()
                    }
                    else -> Unit
                }
            } catch (error: Blocked) {
                if (targetFailure == null) targetFailure = error
                missing += owner.id
            }
        }
        targetFailure?.let { throw Blocked(it.category, it.message.orEmpty(), missing) }
        skins.filter { it.second.kind==ModStore.Kind.PORTRAIT }.forEach { (_,a,path)->sourceFiles["png:"+a.target]=path }
        val bindings = sourceFiles.mapValues { (_, path) -> SourceBinding.capture(path) }
        val sourceIdentity = JSONArray(bindings.entries.sortedBy { it.key }
            .map { (key, binding) -> binding.json().put("target", key) })
        val signature = ModStore.sha256(JSONObject().put("shared",sharedIds).put("skinCompiler",SkinBattleFrames.VERSION).put("gameVersion", gameVersion).put("packages", JSONArray(selectedIds))
            .put("sourceRoots", sourceRoots).put("sources", sourceIdentity).put("portraitCompiler",PORTRAIT_COMPILER).put("detailHotQa",com.example.limbuszhcn.BuildConfig.QUALIFIED_DETAIL_RELOAD).apply {
                if (completeQaActive) put("completeBundleQa", true)
                if (voices.isNotEmpty()) put("voiceSampleQa", VoiceSampleQaProfile.SHA)
                if (sidecarPackages.isNotEmpty()) put("battleSidecarQa", BattleSidecarQaProfile.SHA)
            }.toString().toByteArray(Charsets.UTF_8))
        val generations = store.root.resolve("generations"); Files.createDirectories(generations)
        val final = generations.resolve(signature)
        if (!Files.isDirectory(final)) {
            val stage = generations.resolve("pending-${UUID.randomUUID()}"); Files.createDirectory(stage)
            try {
                val resources = JSONArray(); val texts = JSONArray(); val portraits=JSONArray()
                var portraitBytes=0L
                var detailPortrait: JSONObject?=null
                val groups = regularEntries.filter { it.second.kind != ModStore.Kind.TEXT && it.second.kind != ModStore.Kind.WAVE }.groupBy { bindings.getValue(resourceKey(it.second)) }
                for ((binding, group) in groups) {
                    val original = binding.path
                    if(group.any{it.second.kind==ModStore.Kind.APPEARANCE}) {
                        val (owner,asset,path)=requireNotNull(group.singleOrNull()){"同一战斗外观存在多个资源修改，请只启用一份"}
                        val (unit,cache,version,baseDigest)=AndroidAppearance.parse(asset.target)
                        val suffix="/UnityCache/Shared/$cache/$version/__data"
                        if(!original.toString().replace('\\','/').endsWith("/files$suffix") ||
                            UnityArchive.entryContentDigest(original)!=baseDigest)
                            throw Blocked(Category.UNVERIFIED_TARGET,"战斗外观与本机原版资源不一致，未替换", setOf(owner.id))
                        val fileName="resource-${resources.length()}"
                        val file=stage.resolve(fileName)
                        Files.copy(path,file)
                        require(ModStore.digest(file)==asset.sha256 &&
                            AndroidAppearance.qualify(original,file,cache)==unit && binding.metadataStillMatches()){
                            "战斗外观与本机角色不匹配"
                        }
                        resources.put(binding.json().put("kind","bundle").put("appearanceUnit",unit)
                            .put("suffix",suffix).put("sceneRestart",true).put("file",fileName).put("sha256",asset.sha256))
                        continue
                    }
                    val seekableObjects = group.all { it.second.kind == ModStore.Kind.OBJECT }
                    val whole = group.singleOrNull()?.takeIf { isCompleteTestAsset(it.second, gameVersion) }
                    if (whole != null) {
                        if (!original.toString().replace('\\','/').contains("/files/UnityCache/Shared/") ||
                            UnityArchive.entryContentDigest(original) != COMPLETE_BASE_ID)
                            throw Blocked(Category.UNVERIFIED_TARGET, "整包测试只支持经过校验的同版本安卓原包")
                        val fileName = "resource-${resources.length()}"
                        val file = stage.resolve(fileName)
                        // The exact prequalified fixture is copied intact. No tablet-side heap rewrite.
                        Files.copy(whole.third, file)
                        require(ModStore.digest(file) == COMPLETE_SHA) { "整包副本校验失败" }
                        resources.put(binding.json().put("kind", "bundle")
                            .put("suffix", "/UnityCache/Shared/$COMPLETE_CACHE_NAME/$COMPLETE_VERSION_HASH/__data")
                            .put("preparedWholeQa", true).put("file", fileName).put("sha256", COMPLETE_SHA))
                        continue
                    }
                    if (!seekableObjects && group.first().second.kind != ModStore.Kind.BANK) {
                        if (Files.size(original) > UnityArchive.MAX_BYTES || Files.size(original) > Runtime.getRuntime().maxMemory()/6) throw Blocked(Category.MEMORY_BUDGET, "此资源超出当前设备的转换内存预算")
                    }
                    var bundle: UnityArchive.Bundle? = null
                    var bank: Path? = null
                    val objectPatches = linkedMapOf<Long,UnityArchive.Patch>()
                    fun flush() {
                        if (objectPatches.isNotEmpty()) {
                            bundle = UnityArchive.patch(bundle ?: UnityArchive.read(Files.readAllBytes(original)), objectPatches.values.toList())
                            objectPatches.clear()
                        }
                    }
                    if (seekableObjects && group.sumOf { it.second.bytes } > minOf(UnityArchive.MAX_BYTES.toLong(),Runtime.getRuntime().maxMemory()/8))
                        throw Blocked(Category.MEMORY_BUDGET,"对象补丁超出当前设备的转换内存预算")
                    group.forEach { (_,a,path) -> when(a.kind) {
                        ModStore.Kind.OBJECT -> {
                            val name = a.target.substringAfterLast('/'); val id = name.substringBefore('.').toLong(); val type = if ('.' in name) name.substringAfter('.').toInt() else null
                            objectPatches[id] = UnityArchive.Patch(id,type,Files.readAllBytes(path))
                        }
                        ModStore.Kind.BUNDLE -> {
                            flush()
                            val budget = UnityArchive.rewriteByteBudget()
                            if (Files.size(path) > budget || UnityArchive.expandedSize(path) > budget ||
                                UnityArchive.expandedSize(original) > budget)
                                throw Blocked(Category.MEMORY_BUDGET, "整包已导入，但当前运行方式不能安全启用此体积的资源；不会截取部分内容，也不会更改游戏文件。")
                            val incoming = UnityArchive.read(Files.readAllBytes(path))
                            val base = UnityArchive.read(Files.readAllBytes(original))
                            if (incoming.engine != base.engine)
                                throw Blocked(Category.ENGINE_MISMATCH, "Mod 与当前 Android 原包的 Unity 工程版本不同")
                            bundle = UnityArchive.adapt(base,incoming)
                        }
                        ModStore.Kind.BANK -> bank = path
                        else -> error("资源类型不匹配")
                    } }
                    if (com.example.limbuszhcn.BuildConfig.QUALIFIED_DETAIL_RELOAD && gameVersion == "506" &&
                        seekableObjects && group.size == 3 && detailPortrait == null) {
                        val pixels = DetailPortraitProfile.prepare(objectPatches.values.toList(), resourceKey(group.first().second),
                            binding.sha256) { UnityArchive.entryContentDigest(original) }
                        if (pixels != null) {
                            val file = "detail-10807.rgba"
                            Files.write(stage.resolve(file), pixels)
                            detailPortrait = binding.json().put("file",file).put("sha256",DetailPortraitProfile.rgbaSha)
                            // Keep the original Unity prefab as the reversible base at startup, too.
                            continue
                        }
                    }
                    if (!seekableObjects) flush()
                    val filename = "resource-${resources.length()}"
                    val destination = stage.resolve(filename)
                    val bankSource = bank
                    val sceneRestart = if (seekableObjects) UnityArchive.patchFile(original,destination,objectPatches.values.toList()) { image ->
                        if(portraits.length()<32&&image.png.size+image.rgba.size+portraitBytes<=16L*1024*1024) {
                            val name="portrait-${portraits.length()}.png"
                            val path=stage.resolve(name)
                            val rawName="portrait-${portraits.length()}.rgba"
                            val rawPath=stage.resolve(rawName)
                            Files.write(path,image.png);Files.write(rawPath,image.rgba)
                            portraitBytes+=image.png.size+image.rgba.size
                            portraits.put(binding.json().put("name",image.name).put("width",image.width).put("height",image.height)
                                .put("file",name).put("sha256",ModStore.digest(path))
                                .put("raw",rawName).put("rawSha",ModStore.digest(rawPath)))
                        }
                    }
                    else if (bankSource != null) {
                        Files.copy(bankSource, destination)
                        false
                    } else {
                        Files.write(destination, UnityArchive.write(requireNotNull(bundle)))
                        true
                    }
                    val root = rootPaths.filter { original.startsWith(it) }.maxBy { it.nameCount }
                    val relative = root.relativize(original).joinToString("/")
                    val marker = if (root.fileName.toString() == "Shared") "/UnityCache/Shared/$relative" else "/Assets/$relative"
                    resources.put(binding.json().put("kind", if (bank != null) "bank" else "bundle").put("suffix", marker)
                        .put("file", filename).put("sha256", ModStore.digest(destination)).put("sceneRestart", sceneRestart))
                }
                val skinIndex=JSONArray()
                // Prewarm small cards first. Preserve skin priority already resolved above.
                // PNG files remain usable after the raw cache fills.
                for((_,a,path) in skins.sortedBy { if(it.second.kind==ModStore.Kind.PORTRAIT)it.second.bytes else 0L }) {
                    if(a.kind==ModStore.Kind.PORTRAIT) {
                        val (width,height)=SkinPixels.size(path,true)
                        require(portraits.length()<MAX_PORTRAIT_ROWS){"立绘索引最多支持 $MAX_PORTRAIT_ROWS 张图片"}
                        val name="portrait-${portraits.length()}"
                        val png=stage.resolve("$name.png")
                        try { Files.createLink(png,path) } catch (_:Exception) { Files.copy(path,png) }
                        val row=bindings.getValue("png:"+a.target).json().put("wardrobe",true).put("name",a.target)
                            .put("width",width).put("height",height).put("file","$name.png").put("sha256",a.sha256)
                        val bytes=width*height*4L
                        if(portraitBytes+bytes<=RAW_PORTRAIT_BUDGET) {
                            val raw=stage.resolve("$name.rgba")
                            Files.write(raw,SkinPixels.rgba(path))
                            row.put("raw","$name.rgba").put("rawSha",ModStore.digest(raw))
                            portraitBytes+=bytes
                        }
                        portraits.put(row)
                    } else {
                        val ext=when(a.kind) {
                            ModStore.Kind.VOICE,ModStore.Kind.WAVE->"wav"
                            else->a.target.substringAfterLast('.').lowercase()
                        }
                        val file="skin-${skinIndex.length()}.$ext"
                        val copy=stage.resolve(file)
                        try { Files.createLink(copy,path) } catch (_:Exception) { Files.copy(path,copy) }
                        skinIndex.put(JSONObject().put("kind",a.kind.name).put("target",a.target).put("file",file).put("sha256",a.sha256))
                    }
                }
                SkinBattleFrames.compile(stage,skinIndex)
                SkinIdle.compile(stage,skinIndex)
                SkinBattleFrames.compileLoops(stage,skinIndex)
                entries.filter { it.second.kind == ModStore.Kind.TEXT }.forEach { (_,a,path) ->
                    val filename = "text-${texts.length()}.json"; Files.copy(path,stage.resolve(filename))
                    texts.put(JSONObject().put("target",a.target).put("file",filename).put("sha256",a.sha256))
                }
                val voiceSample = voices.singleOrNull()?.let { (_, _, source) ->
                    val file = "voice-245.wav"
                    val output = stage.resolve(file)
                    Files.copy(source, output)
                    require(Files.size(output) == VoiceSampleQaProfile.SIZE && ModStore.digest(output) == VoiceSampleQaProfile.SHA)
                    JSONObject().put("file", file).put("sha256", VoiceSampleQaProfile.SHA)
                }
                val sidecar = sidecarPackages.singleOrNull()?.let { (_, _, source) ->
                    val output = stage.resolve(BattleSidecarQaProfile.FILE)
                    Files.copy(source, output)
                    require(Files.size(output) == BattleSidecarQaProfile.SIZE && ModStore.digest(output) == BattleSidecarQaProfile.SHA)
                    JSONObject().put("file", BattleSidecarQaProfile.FILE).put("sha256", BattleSidecarQaProfile.SHA)
                }
                // A resource changing while we compile never enters an active generation.
                require(bindings.values.all(SourceBinding::stillMatches)) { "游戏资源正在更新，请更新完成后重试" }
                ModStore.writeJson(stage.resolve("generation.json"), JSONObject().put("schema",1).put("gameVersion",gameVersion)
                    .put("resources",resources).put("texts",texts).put("portraits",portraits).put("portraitCompiler",PORTRAIT_COMPILER).put("skinCompiler",SkinBattleFrames.VERSION)
                    .put("detailHotQa",com.example.limbuszhcn.BuildConfig.QUALIFIED_DETAIL_RELOAD).put("detailPortrait",detailPortrait)
                    .put("packages",JSONArray(selectedIds)).put("shared",sharedIds).put("skins",skinIndex).put("sourceRoots",sourceRoots).put("voiceSampleQa",voiceSample)
                    .put("battleSidecarQa", sidecar))
                AtomicFiles.move(stage,final)
            } finally { if(Files.exists(stage)) AtomicFiles.deleteOwnedTree(store.root,stage) }
        }
        // Opening validates every derived file before replacing the previous pointer.
        ModRuntime.openGeneration(final)
        if (candidate == null) ModStore.writeJson(store.root.resolve("active.json"),
            ModLivePointer.stamp(JSONObject().put("schema",1).put("enabled",true).put("generation",signature)
                .apply { if (skipped.isNotEmpty()) put("launchOmitted", skipped.size) }))
        Result(selected.size,entries.size,conflicts,signature)
    }
    /** Cold launch only: bypass unavailable Mods without deselecting or deleting them. */
    fun prepareForLaunch(roots: Map<String, Path>, gameVersion: String): Boolean = synchronized(lock) {
        try {
            val ready = try {
                prepare(roots, gameVersion)
            } catch (error: Blocked) {
                if (error.unavailable.isEmpty()) throw error
                // A single bounded cold-start retry. Manual toggles stay transactional.
                compile({ roots }, gameVersion, null, exclude = error.unavailable)
            }
            val omitted = launchOmitted()
            runCatching { com.example.limbuszhcn.PersistentDiagnosticLog.info("LimbusMods",
                "stage=launch result=ready packages=${ready.packages} files=${ready.files} conflicts=${ready.conflicts.size} omitted=$omitted") }
            true
        } catch (error: Exception) {
            val reason=(error as? Blocked)?.category?.name ?: when(error) {
                is java.io.IOException -> "io"
                is IllegalArgumentException -> "validation"
                else -> "compile"
            }
            runCatching { com.example.limbuszhcn.PersistentDiagnosticLog.info("LimbusMods","stage=launch result=skipped reason=$reason") }
            val active = store.root.resolve("active.json")
            val previous = runCatching { ModStore.readObject(active).optString("generation") }.getOrNull()
            val bypass = JSONObject().put("schema", 1).put("enabled", false).put("launchSkipped", true)
            if (previous?.matches(Regex("[a-f0-9]{64}")) == true) bypass.put("generation", previous)
            // If we cannot suspend the pointer, don't launch with an activation we could not verify.
            ModStore.writeJson(active, ModLivePointer.stamp(bypass))
            false
        }
    }

    fun launchOmitted(): Int = runCatching {
        ModStore.readObject(store.root.resolve("active.json")).optInt("launchOmitted")
    }.getOrDefault(0)

    fun launchSkipped(): Boolean = runCatching {
        ModStore.readObject(store.root.resolve("active.json")).optBoolean("launchSkipped")
    }.getOrDefault(false)

    /** Call only after the guest has stopped; a running process owns its old generation. */
    fun pruneStoppedGenerations() = synchronized(lock) {
        val generations=store.root.resolve("generations");if(!Files.isDirectory(generations))return@synchronized
        val active=ModStore.readObject(store.root.resolve("active.json")).optString("generation")
        val items=Files.list(generations).use{it.iterator().asSequence().filter{p->Files.isDirectory(p)&&!Files.isSymbolicLink(p)}.toList()}
        val previous=items.filter{it.fileName.toString()!=active&&!it.fileName.toString().startsWith("pending-")}.maxByOrNull{Files.getLastModifiedTime(it).toMillis()}
        items.filter{it.fileName.toString()!=active&&it!=previous}.forEach{AtomicFiles.deleteOwnedTree(store.root,it)}
    }
    private fun isCompleteTestAsset(asset: ModStore.Asset, gameVersion: String) =
        allowCompleteBundleQa && gameVersion == "506" && asset.kind == ModStore.Kind.BUNDLE &&
            asset.target == COMPLETE_VERSION_HASH && asset.sha256 == COMPLETE_SHA

    companion object {
        private val lock = ModStore.lock
        private const val COMPLETE_VERSION_HASH = "49a5821b6328ef1b0057ef20ffee1d26"
        private const val COMPLETE_CACHE_NAME = "8a58254572d83d9e21a8458bba0b166f"
        private const val COMPLETE_BASE_ID = "70b897f7dfb94b8773f5b841da6c2c5506aa19897be581302e5b125214aece57"
        private const val COMPLETE_SHA = "36a603fe52095a133cc8158853774abd90862980208adb2347b7a7bfeb42c8d0"
    }
}

/** Per-process immutable view; no resource scan on a normal launch with Mod disabled. */
internal class ModRuntime private constructor(private val directory: Path, private val manifest: JSONObject) {
    private val resources = manifest.getJSONArray("resources").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
    // Ignore generation-directory paths: toggling an unrelated Mod must not ask
    // for a restart when the effective bank mapping and bytes did not change.
    internal val voiceBankIdentity: Set<List<String>> = resources
        .filter { it.optString("kind") == "bank" }
        .map { listOf(it.getString("suffix"), it.getString("source"), it.getString("sourceHash"), it.getString("sha256")) }
        .toSet()
    private val battleBundles = resources.filter {
        it.optString("kind") == "bundle" && it.optBoolean("preparedWholeQa")
    }
    internal val battleBundleIdentity: Set<Triple<String,String,String>> = battleBundles.map {
        Triple(it.getString("source"), it.getString("sourceHash"), it.getString("sha256"))
    }.toSet()
    internal fun hasBattleBundleAt(path: String) = battleBundles.any {
        it.getString("source").replace('\\','/') == path
    }
    private val sceneBundles = resources.filter {
        it.optString("kind") == "bundle" && it.optBoolean("sceneRestart") && !it.optBoolean("preparedWholeQa")
    }
    private val appearancePaths=sceneBundles.filter{it.has("appearanceUnit")}
        .map{it.getString("source").replace('\\','/')}.toSet()
    internal val hasAppearances get()=appearancePaths.isNotEmpty()
    internal fun appearanceRead(path:String):String? =
        if(path in appearancePaths) resolveCacheRead(path,allowCompleteQa=false) else null
    internal val sceneBundleIdentity: Set<Triple<String,String,String>> = sceneBundles.map {
        Triple(it.getString("source"), it.getString("sourceHash"), it.getString("sha256"))
    }.toSet()
    internal fun hasSceneBundleAt(path: String) = sceneBundles.any {
        it.getString("source").replace('\\','/') == path
    }
    internal fun hasSceneBundleForRequest(path: String): Boolean =
        path.length <= 4096 && !path.contains("..") && !path.contains('\\') &&
            sceneBundles.count { path.endsWith(it.getString("suffix")) } == 1
    private val texts = manifest.getJSONArray("texts").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.groupBy { it.getString("target") }
    private val verified = mutableMapOf<String,Boolean>()
    private val textCache = LinkedHashMap<String,String>(16,.75f,true)
    private var cachedBytes=0
    private val portraits = manifest.optJSONArray("portraits")?.let{a->(0 until a.length()).map { a.getJSONObject(it) }}.orEmpty()
    val hasPortraits get() = portraits.isNotEmpty()
    // Standalone wardrobe images can be shared across uptie stages. Never
    // synthesize an alias for an object patch tied to one stock bundle. Resolve
    // exact names first, even when an explicit override is unavailable.
    private val portraitLookup = buildMap<String,List<JSONObject>> {
        putAll(portraits.groupBy { it.getString("name") })
        for (row in portraits) {
            if (!row.optBoolean("wardrobe")) continue
            val original = row.getString("name")
            if (!ModPortraitImage.validName.matches(original) || get(original)?.size != 1) continue
            val alias = if ("_normal" in original) original.replaceFirst("_normal","_gacksung")
                else original.replaceFirst("_gacksung","_normal")
            if (!containsKey(alias)) put(alias, listOf(row))
        }
    }
    fun portraitTargetShapes(allowSource: (String) -> Boolean = { true }):String =
        portraitLookup.entries.mapNotNull { (key, rows) ->
            val row = rows.singleOrNull { allowSource(it.getString("source")) } ?: return@mapNotNull null
            key + ":" + row.getInt("width") + "x" + row.getInt("height")
        }.joinToString(";")
    private val reportedPortraitFailures=mutableSetOf<String>()
    private fun missingPortrait(name:String,detail:String):String? {
        if(reportedPortraitFailures.size<32&&reportedPortraitFailures.add("$name:$detail"))
            runCatching { android.util.Log.i("BybusMods","portrait request $name rejected: $detail") }
        return null
    }
    @Synchronized fun portrait(name:String,width:Int,height:Int,raw:Boolean=false,cachedOnly:Boolean=false,allowSource: (String) -> Boolean = { true }):String? {
        if(!ModPortraitImage.validName.matches(name))return null
        val named=portraitLookup[name].orEmpty().filter { allowSource(it.getString("source")) }
        if(named.isEmpty())return null
        val row=named.singleOrNull{it.getInt("width")==width&&it.getInt("height")==height}
            ?:return missingPortrait(name,"shape ${width}x${height}, available ${named.map{it.getInt("width") to it.getInt("height")}}")
        val source=Paths.get(row.getString("source"))
        if(!Files.isRegularFile(source,NOFOLLOW_LINKS)||Files.size(source)!=row.getLong("sourceSize")||
            Files.getLastModifiedTime(source, NOFOLLOW_LINKS).toMillis()!=row.getLong("sourceModified"))return missingPortrait(name,"stock identity changed")
        val sourceHash=row.getString("sourceHash")
        val yes=verified.getOrPut("portrait:$source:$sourceHash"){ModStore.digest(source)==sourceHash}
        if(!yes)return missingPortrait(name,"stock hash mismatch")
        val png=directory.resolve(row.getString("file"))
        if(!raw)return png.toString()
        if(row.has("raw"))return directory.resolve(row.getString("raw")).toString()
        if(cachedOnly || !row.optBoolean("wardrobe"))return null
        // Some Unity builds strip LoadImage. Only the render thread uses this
        // fallback, and it consumes each upload before requesting the next one.
        val output=directory.resolve(".portrait-upload.rgba")
        val temp=Files.createTempFile(directory,".portrait-upload-",".tmp")
        try {
            Files.write(temp,SkinPixels.rgba(png))
            AtomicFiles.move(temp,output,replace=true)
            return output.toString()
        } finally { Files.deleteIfExists(temp) }
    }
    fun voiceSampleQa(): String? {
        if (!LocalModQaFlags.voice || manifest.optString("gameVersion") != "506") return null
        val row = manifest.optJSONObject("voiceSampleQa") ?: return null
        return directory.resolve(row.getString("file")).toString()
    }
    fun battleSidecarQa(): String? =
        if (LocalModQaFlags.battleSidecar && manifest.optString("gameVersion") == "506" &&
            manifest.has("battleSidecarQa")) directory.resolve(BattleSidecarQaProfile.FILE).toString() else null

    private val detail = manifest.optJSONObject("detailPortrait")
    @Synchronized fun detailPortrait(): String? {
        if (!com.example.limbuszhcn.BuildConfig.QUALIFIED_DETAIL_RELOAD) return null
        val row = detail ?: return null
        val p = Paths.get(row.getString("source"))
        if (!Files.isRegularFile(p, NOFOLLOW_LINKS) || Files.size(p) != row.getLong("sourceSize") ||
            Files.getLastModifiedTime(p, NOFOLLOW_LINKS).toMillis() != row.getLong("sourceModified")) return null
        if (!verified.getOrPut("detail-stock:$p:"+row.getString("sourceHash")) {
                ModStore.digest(p) == row.getString("sourceHash")
            }) return null
        return directory.resolve(row.getString("file")).toString()
    }
    val hasResources get() = resources.isNotEmpty()
    val skins = SkinRuntime(directory,manifest.optJSONArray("skins")?:JSONArray())
    val hasTexts get() = texts.isNotEmpty() || skins.hasText
    @Synchronized fun resolve(path: String, kind: String): String? {
        if(path.length > 4096 || path.contains("..") || path.contains('\\')) return null
        val matches = resources.filter { !it.optBoolean("preparedWholeQa") &&
            it.getString("kind") == kind && path.endsWith(it.getString("suffix")) }
        val row = matches.singleOrNull() ?: return null
        if(row.has("appearanceUnit"))return appearanceRead(path)
        val original = java.nio.file.Paths.get(row.getString("source"))
        if (!Files.isRegularFile(original) || Files.size(original) != row.getLong("sourceSize") || Files.getLastModifiedTime(original).toMillis() != row.getLong("sourceModified")) return null
        val key = row.getString("suffix")
        val okay = verified.getOrPut(key) { ModStore.digest(original) == row.getString("sourceHash") }
        return if(okay) directory.resolve(row.getString("file")).toString() else null
    }
    @Synchronized fun resolveCacheRead(
        path: String, allowCompleteQa: Boolean = com.example.limbuszhcn.BuildConfig.LOCAL_COMPLETE_BUNDLE_QA,
    ): String? {
        // The container supplies the already mapped path. Do not match a suffix:
        // another cache tree or version can have the same trailing names.
        if (!path.endsWith("/__data") || !path.contains("/files/UnityCache/Shared/") ||
            path.length > 4096 || path.contains('\\')) return null
        val source = java.nio.file.Paths.get(path)
        if (!source.isAbsolute || source.normalize() != source) return null
        val row = resources.singleOrNull {
            it.getString("kind") == "bundle" && (!it.optBoolean("preparedWholeQa") || allowCompleteQa) &&
                java.nio.file.Paths.get(it.getString("source")) == source
        } ?: return null
        if (!Files.isRegularFile(source, NOFOLLOW_LINKS) ||
            Files.size(source) != row.getLong("sourceSize") ||
            Files.getLastModifiedTime(source, NOFOLLOW_LINKS).toMillis() != row.getLong("sourceModified")) return null
        val yes = verified.getOrPut("cache-read:" + path) {
            !Files.isSymbolicLink(source) && ModStore.digest(source) == row.getString("sourceHash")
        }
        return if (yes) directory.resolve(row.getString("file")).toString() else null
    }
    @Synchronized fun translate(resource: String, original: String): String? {
        if(resource.contains('\\') || resource.split('/').any {it==".."||it=="."} || original.length > 4 * 1024 * 1024) return null
        val relative=resource.substringAfterLast("Localize/").removeSuffix(".json")+".json"
        val basename=relative.substringAfterLast('/');val locale=basename.substringBefore('_').lowercase()
        if(locale !in setOf("jp","en","kr"))return null
        val actual=if('/' in relative) relative else texts.keys.singleOrNull {it.substringAfterLast('/')==basename} ?: "$locale/$basename"
        val canonical="jp/"+actual.substringAfter('/').substringBeforeLast('/',"").let{if(it.isEmpty())"" else "$it/"}+"JP_"+basename.substringAfter('_')
        val key=if(texts.containsKey(actual)) actual else canonical
        val candidates = texts[key].orEmpty()
        if(candidates.isEmpty() && !skins.hasText)return null
        val cacheKey = key + ":" + ModStore.sha256(original.toByteArray())
        textCache[cacheKey]?.let { return it.takeUnless { result -> result == original } }
        var result = original
        candidates.forEach { row -> result = TranslationJsonPairer.merge("Localize/$key",result,String(Files.readAllBytes(directory.resolve(row.getString("file"))),Charsets.UTF_8)) ?: result }
        result=skins.translate(key,result)
        val cost=result.length*2
        if(cost<=4*1024*1024) {
            textCache.put(cacheKey,result)?.let{cachedBytes-=it.length*2};cachedBytes+=cost
            while(cachedBytes>4*1024*1024||textCache.size>64){val iterator=textCache.entries.iterator();cachedBytes-=iterator.next().value.length*2;iterator.remove()}
        }
        return result.takeUnless { it == original }
    }
    companion object {
        fun open(root: Path): ModRuntime? = runCatching {
            val pointer = ModStore.readObject(root.resolve("active.json")); if(!pointer.optBoolean("enabled")) return null
            val id = pointer.getString("generation"); require(id.matches(Regex("[a-f0-9]{64}")))
            openGeneration(root.resolve("generations").resolve(id))
        }.getOrNull()
        fun openGeneration(directory: Path): ModRuntime {
            require(!Files.isSymbolicLink(directory)); val j = ModStore.readObject(directory.resolve("generation.json")); require(j.getInt("schema") == 1)
            listOf("resources","texts","portraits","skins").forEach { kind -> val a = j.optJSONArray(kind) ?: if(kind=="portraits"||kind=="skins") return@forEach else error(kind); require(a.length() <= if(kind=="portraits")MAX_PORTRAIT_ROWS else ModStore.MAX_ENTRIES)
                repeat(a.length()) { val row = a.getJSONObject(it); val file = directory.resolve(ModStore.safePath(row.getString("file")))
                    require(file.toRealPath().startsWith(directory.toRealPath()) && !Files.isSymbolicLink(file) && ModStore.digest(file) == row.getString("sha256")) { "Mod 激活文件校验失败" }
                    if(kind=="skins") {
                        if (row.has("sheet")) SkinIdle.verify(directory,row)
                        SkinBattleFrames.verify(directory,row)
                    }
                    if(kind=="portraits" && row.optBoolean("wardrobe")) {
                        require(ModPortraitImage.validName.matches(row.getString("name")))
                        val dims=SkinPixels.size(file,true)
                        require(dims.first==row.getInt("width") && dims.second==row.getInt("height"))
                    }
                    if(kind=="portraits"&&row.has("raw")) {
                        val raw=directory.resolve(ModStore.safePath(row.getString("raw")))
                        val w=row.getInt("width");val h=row.getInt("height")
                        require(w in 32..2048&&h in 32..2048&&w*h<=ModPortraitImage.MAX_PIXELS&&
                            raw.toRealPath().startsWith(directory.toRealPath())&&!Files.isSymbolicLink(raw)&&
                            Files.size(raw)==w*h*4L&&ModStore.digest(raw)==row.getString("rawSha"))
                    }
                }
            }
            j.optJSONObject("detailPortrait")?.let { row ->
                val file = directory.resolve(ModStore.safePath(row.getString("file")))
                require(!Files.isSymbolicLink(file) && file.toRealPath().startsWith(directory.toRealPath()) &&
                    Files.size(file) == DetailPortraitProfile.rgbaSize.toLong() &&
                    row.getString("sha256") == DetailPortraitProfile.rgbaSha &&
                    ModStore.digest(file) == DetailPortraitProfile.rgbaSha)
            }
            j.optJSONObject("voiceSampleQa")?.let { row ->
                require(j.optString("gameVersion") == "506" && row.optString("file") == "voice-245.wav")
                val file = directory.resolve("voice-245.wav")
                require(Files.isRegularFile(file, NOFOLLOW_LINKS) && Files.size(file) == VoiceSampleQaProfile.SIZE &&
                    row.optString("sha256") == VoiceSampleQaProfile.SHA && ModStore.digest(file) == VoiceSampleQaProfile.SHA)
            }
            j.optJSONObject("battleSidecarQa")?.let { row ->
                require(LocalModQaFlags.battleSidecar && j.optString("gameVersion") == "506" &&
                    row.optString("file") == BattleSidecarQaProfile.FILE && row.optString("sha256") == BattleSidecarQaProfile.SHA)
                val file = directory.resolve(BattleSidecarQaProfile.FILE)
                require(Files.isRegularFile(file, NOFOLLOW_LINKS) && Files.size(file) == BattleSidecarQaProfile.SIZE &&
                    ModStore.digest(file) == BattleSidecarQaProfile.SHA)
            }
            return ModRuntime(directory,j)
        }
    }
}
