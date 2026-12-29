package com.example.limbuszhcn.mods

import com.example.limbuszhcn.storage.AtomicFiles
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.zip.ZipFile
import org.json.JSONArray
import org.json.JSONObject
import org.tukaani.xz.XZInputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CancellationException

/** Packages are immutable. The switch list and the compiled activation are separate transactions. */
internal class ModStore(val root: Path, private val unpackRar5: (Path, Path) -> List<String>) {
    constructor(root: Path) : this(root, AndroidRar5Decoder::unpack)

    enum class Kind(val label: String) { TEXT("文本"), OBJECT("对象补丁"), BUNDLE("图片与资源"), BANK("音频资源"), WAVE("事件音效"), PLUGIN("代码插件"),
        PORTRAIT("立绘"), FRAME("战斗帧"), APPEARANCE("战斗外观"), SPINE("骨骼"), FX("特效"), VOICE("语音"), LOCALE("专属文本"), SHARED("共享词条"), STYLE("样式"), FONT("字体") }
    data class Asset(val kind: Kind, val target: String, val file: String, val sha256: String, val bytes: Long)
    data class Package(val id: String, val name: String, val assets: List<Asset>, val enabled: Boolean = false,
        val dependencies: List<String> = emptyList(), val note: String = "", val format: String = "", val shared: Boolean = false,
        val fontRoles: Int = 0, val missingRanges: Int = 0) {
        val font get() = assets.singleOrNull()?.takeIf { it.kind == Kind.FONT }
        val kinds = assets.mapTo(linkedSetOf()) { it.kind }
        val cover = assets.firstOrNull { it.kind == Kind.PORTRAIT && it.target.endsWith("_profile") }
        val artworkNote get() = if (format == ARTWORK) {
            val portraits = assets.count { it.kind == Kind.PORTRAIT }
            val frames = assets.count { it.kind == Kind.FRAME }
            "画面兼容 · 立绘 $portraits 张 · 战斗帧 $frames 张。" + note +
                "未转换的骨骼、特效和脚本不会加载。"
        } else null
        val portraitHint by lazy {
            val names=assets.filter { it.kind==Kind.PORTRAIT }.map { it.target }
            when {
                Kind.APPEARANCE in kinds -> "保留原包的战斗模型、移动与特效。匹配成功后，游戏下次读取时切换。"
                missingRanges>0 -> "缺少 $missingRanges 张连续动作图。请重新导入原包并启用完整版本。"
                format == ARTWORK -> artworkNote
                ExactSceneProfile.identified(id,format)!=null -> "骨骼和动作随场景一起加载。已缓存的场景会在重新读取时切换。"
                format == "Unity · 战斗动作" -> "已转换战斗动作，兼容的粒子参数会随对应特效生效。"
                format == "Unity · 外观转换" -> "已转换立绘和战斗帧。桌面脚本和专用着色器不会加载。"
                names.isEmpty() -> null
                names.all { it.substringAfter('_').substringBefore('_')=="normal" } ->
                    "仅含一破图，同尺寸的三破立绘也会使用这套图。"
                names.all { it.substringAfter('_').substringBefore('_')=="gacksung" } ->
                    "仅含三破图，同尺寸的一破立绘也会使用这套图。"
                else -> null
            }
        }
        val summary by lazy { assets.groupingBy { it.kind }.eachCount().entries.joinToString(" · ") { "${it.key.label} ${it.value}" } }
    }
    data class Imported(val item: Package, val duplicate: Boolean, val convertedArchives: Int = 0, val convertedAudio: Int = 0)
    data class LibraryImport(val items: List<Imported>, val skipped: List<String> = emptyList())

    private class ImportBudget {
        var remaining = MAX_PACKAGE
        var entriesLeft = MAX_ENTRIES
        fun charge(root: Path, files: List<String>) {
            entriesLeft -= files.size
            remaining -= files.sumOf { Files.size(root.resolve(it)) }
            require(remaining >= 0 && entriesLeft >= 0) { "合集解压体积或文件数超过上限" }
        }
    }

    val packages: Path get() = root.resolve("packages")
    private val orderFile get() = root.resolve("selection.json")

    fun list(): List<Package> = synchronized(lock) {
        val selection = readObject(orderFile).optJSONArray("packages") ?: JSONArray()
        val selected = (0 until selection.length()).associate { val x = selection.getJSONObject(it); x.getString("id") to x }
        if (!Files.isDirectory(packages)) return@synchronized emptyList()
        val found = Files.list(packages).use { paths -> paths.filter { Files.isDirectory(it) && !Files.isSymbolicLink(it) }
            .map { runCatching { readPackage(it.resolve("package.json")) }.getOrNull() }.filter { it != null }.iterator().asSequence().toList() }
            .filterNotNull().associateBy { it.id }
        (selected.keys + found.keys).distinct().mapNotNull { id ->
            val item=found[id] ?: return@mapNotNull null
            val state=selected[id]
            val enabled=state?.optBoolean("enabled")==true
            val roles=if(enabled && item.font!=null) state?.optInt("fontRoles")?.takeIf { it in 1..GameFonts.BOTH } ?: 0 else 0
            item.copy(enabled=if(item.font!=null) roles!=0 else enabled, shared=state?.optBoolean("shared")==true, fontRoles=roles)
        }
    }

    // Releases that did not accept '~' silently skipped range sprites but
    // retained their style entries. The image data cannot be recreated from
    // a placement. Inspect on the library's I/O worker only, never per frame.
    fun missingRanges(item:Package): Set<String> {
        if(item.format!="Mod Spec 2" || Kind.FRAME !in item.kinds)return emptySet()
        val frames=item.assets.filter { it.kind==Kind.FRAME }.mapTo(hashSetOf()) { it.target }
        val missing=linkedSetOf<String>()
        for(asset in item.assets) {
            if(asset.kind!=Kind.STYLE)continue
            val params=try {
                readObject(assetPath(item,asset)).optJSONObject("frame")
            } catch(e: CancellationException) { throw e }
              catch(_: Exception) { null } ?: continue
            val prefix=asset.target.substringBefore('/')+"/"
            for(name in params.keys()) {
                if('~' !in name || !rangePose.matches(name))continue
                val target=prefix+name+".png"
                if(target !in frames)missing.add(target)
            }
        }
        return missing
    }

    /** Never infer a replacement from the pack name or identity alone. */
    fun completes(new:Package,old:Package):Boolean {
        if(new.id==old.id || new.format!="Mod Spec 2" || old.format!=new.format ||
            old.dependencies!=new.dependencies || old.assets.size>=new.assets.size ||
            new.assets.none { it.kind==Kind.FRAME && '~' in it.target })return false
        val extra=new.assets.associateBy { it.kind to it.target }.toMutableMap()
        if(extra.size!=new.assets.size)return false
        for(asset in old.assets) {
            val corresponding=extra.remove(asset.kind to asset.target) ?: return false
            if(corresponding.sha256!=asset.sha256 || corresponding.bytes!=asset.bytes)return false
        }
        if(extra.values.any { it.kind!=Kind.FRAME || '~' !in it.target })return false
        return missingRanges(old)==extra.values.mapTo(hashSetOf()) { it.target }
    }

    fun select(id: String, enabled: Boolean) = synchronized(lock) {
        val items = list(); require(items.any { it.id == id })
        if(items.first { it.id==id }.font!=null) assignFont(items,id,if(enabled)GameFonts.BOTH else 0)
        else {
            val chosen=items.single { it.id==id }
            val previous=if(enabled) items.filter { it.enabled && completes(chosen,it) }.singleOrNull() else null
            if(previous==null)saveSelection(items.map { if(it.id==id)it.copy(enabled=enabled) else it })
            else {
                // The user explicitly enabled the complete import. Retain the
                // older copy, its load order and shared-text opt-in for rollback.
                val replacement=chosen.copy(enabled=true,shared=previous.shared)
                saveSelection(items.map { when(it.id) {
                    previous.id -> replacement
                    id -> previous.copy(enabled=false)
                    else -> it
                } })
            }
        }
    }
    fun setFontRoles(id:String,roles:Int) = synchronized(lock) { assignFont(list(),id,roles) }
    private fun assignFont(items:List<Package>,id:String,roles:Int) {
        require(roles in 0..GameFonts.BOTH)
        val item=items.single { it.id==id }
        val font=requireNotNull(item.font)
        if(roles!=0)GameFonts.validate(font.target,assetPath(item,font))
        // A role has exactly one owner. Changing the title never evicts a different body.
        saveSelection(items.map { other ->
            if(other.font==null)other else {
                val mask=if(other.id==id)roles else other.fontRoles and roles.inv()
                other.copy(enabled=mask!=0,fontRoles=mask)
            }
        })
    }
    fun resetFonts() = synchronized(lock) {
        saveSelection(list().map { if(it.font!=null)it.copy(enabled=false,fontRoles=0) else it })
    }
    fun share(id:String,enabled:Boolean)=synchronized(lock) {
        val items=list();require(items.any { it.id==id && it.assets.any { a -> a.kind==Kind.SHARED } })
        saveSelection(items.map { if(it.id==id)it.copy(shared=enabled) else it })
    }
    fun move(id: String, delta: Int) = synchronized(lock) {
        val items = list().toMutableList(); val i = items.indexOfFirst { it.id == id }; require(i >= 0)
        val j = (i + delta).coerceIn(items.indices); val item = items.removeAt(i); items.add(j, item); saveSelection(items)
    }
    fun disableAll() = synchronized(lock) { saveSelection(list().map { it.copy(enabled = false,fontRoles=0) }) }
    /** The selection and its activation must agree, including failed edits. */
    fun changeSelection(change: () -> Unit, activate: () -> Unit) = synchronized(lock) {
        val previous = list()
        var committed = false
        try { change(); activate(); committed = true }
        finally { if (!committed) saveSelection(previous) }
    }
    fun remove(id: String, activate: () -> Unit) = synchronized(lock) {
        val items = list(); require(items.any { it.id == id })
        // Keep the package intact until dependencies and the remaining selection
        // have been compiled successfully. Existing guest generations own copies.
        changeSelection({ select(id, false) }, activate)
        saveSelection(items.filterNot { it.id == id }); AtomicFiles.deleteOwnedTree(root, packages.resolve(id))
        ExtensionRefresh.notify(root.parent)
    }
    private fun saveSelection(items: List<Package>) = writeJson(orderFile, JSONObject().put("schema", 1).put("packages", JSONArray().apply {
        items.forEach { put(JSONObject().put("id", it.id).put("enabled", it.enabled).put("shared",it.shared).apply { if(it.font!=null)put("fontRoles",it.fontRoles) }) }
    }))

    // Single-package callers require lossless conversion and atomic results.
    fun import(input: InputStream, displayName: String, audioConverter: ((Path, Path) -> Unit)? = null): Imported =
        importPackage(input, displayName, audioConverter, null, false).items.single()

    // The file picker can report partial archive results and clearly label derived artwork.
    fun importLibrary(input: InputStream, displayName: String, audioConverter: ((Path, Path) -> Unit)? = null): LibraryImport =
        importPackage(input, displayName, audioConverter, ImportBudget(), true)

    /** When a desktop-only cache key no longer exists, a complete named
     * motion match can still produce one clearly labelled portable entry. */
    fun importForGame(input: InputStream,displayName:String,roots:()->Collection<Path>,
                      audioConverter:((Path,Path)->Unit)?=null):LibraryImport =
        importPackage(input,displayName,audioConverter,ImportBudget(),true,roots)

    private fun importPackage(input: InputStream, displayName: String, audioConverter: ((Path, Path) -> Unit)?,
                              budget: ImportBudget?, allowGroup: Boolean, gameRoots:(()->Collection<Path>)?=null): LibraryImport = synchronized(lock) {
        Files.createDirectories(packages)
        val stage = root.resolve("import-${UUID.randomUUID()}"); Files.createDirectory(stage)
        try {
            val source = stage.resolve("source"); input.use { copyBounded(it, source, MAX_PACKAGE) }
            val raw = stage.resolve("raw"); Files.createDirectory(raw)
            val magic = prefix(source,8)
            val available = budget?.remaining ?: MAX_PACKAGE
            val outerEntries = when {
                magic.size >= 4 && magic[0] == 0x50.toByte() && magic[1] == 0x4b.toByte() -> unpackZip(source, raw, available)
                Rar5Index.isRar5(magic) -> unpackRar5(source, raw)
                magic.take(6) == listOf(0x52,0x61,0x72,0x21,0x1a,0x07).map { it.toByte() } ->
                    throw IllegalArgumentException("请先解压 RAR，保留原目录结构重新压成 ZIP 或 7z 后导入。直接改后缀无效。")
                magic.take(6) == listOf(0x37,0x7a,0xbc,0xaf,0x27,0x1c).map { it.toByte() } -> unpackSeven(source, raw, available)
                else -> { val name = safePath(displayName.substringAfterLast('/').substringAfterLast('\\')); Files.copy(source, raw.resolve(name)); listOf(name) }
            }
            budget?.charge(raw, outerEntries)
            // Process actual standalone archives in separate staging trees. Don't
            // merge install/rollback files across packages or recurse indefinitely.
            if (allowGroup && displayName.substringAfterLast('.').lowercase() in setOf("7z", "zip", "rar")) {
                val children = outerEntries.filter { it.substringAfterLast('.').lowercase() in setOf("zip", "7z", "rar", "carra", "carra2") }
                if (children.any { !it.endsWith(".carra", true) && !it.endsWith(".carra2", true) } &&
                    (outerEntries - children.toSet()).all { it.substringAfterLast('.').lowercase() in setOf("txt", "md") }) {
                    require(children.size <= 8) { "一次最多导入 8 个子包，请分批导入" }
                    val items = mutableListOf<Imported>()
                    val skipped = mutableListOf<String>()
                    for (file in children) {
                        val name = file.substringAfterLast('/')
                        try {
                            Files.newInputStream(raw.resolve(file)).use {
                                items += importPackage(it, name, audioConverter, budget, false,gameRoots).items
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            val detail = (e as? IllegalArgumentException)?.message ?: "文件损坏或不支持该格式"
                            skipped += "「$name」$detail".take(145)
                        }
                    }
                    require(items.isNotEmpty()) { skipped.joinToString("\n") }
                    return@synchronized LibraryImport(items, skipped)
                }
            }
            val wrapped = outerEntries.filter {
                it.endsWith(".carra", true) || it.endsWith(".carra2", true)
            }.takeIf { displayName.endsWith(".zip",true) || displayName.endsWith(".7z",true) }.orEmpty()
            val hasExplicitManifest = outerEntries.any { it.substringAfterLast('/').equals("bybus-mod.json", true) }
            val converted = if (hasExplicitManifest) emptyList() else wrapped
            require(converted.size <= 8) { "一个压缩包最多包含 8 个 Carra Mod" }
            val expandedEntries = (outerEntries - converted.toSet()).toMutableList()
            val legacyPaths = hashSetOf<String>()
            var expandedBytes = outerEntries.sumOf { Files.size(raw.resolve(it)) }
            converted.forEachIndexed { i, entry ->
                val prefix = ".bybus-converted-$i"
                require(outerEntries.none { it.substringBefore('/').equals(prefix,true) })
                val dest = raw.resolve(prefix)
                Files.createDirectory(dest)
                val extracted = unpackZip(raw.resolve(entry), dest, minOf(MAX_PACKAGE - expandedBytes, budget?.remaining ?: MAX_PACKAGE))
                budget?.charge(dest, extracted)
                require(extracted.isNotEmpty() && extracted.all {
                    it.matches(Regex("[a-fA-F0-9]{32}/[a-fA-F0-9]{32}/-?\\d+(?:\\.\\d+)?"))
                }) { "Carra 压缩包含不支持的目录或文件" }
                expandedBytes += extracted.sumOf { Files.size(dest.resolve(it)) }
                require(expandedEntries.size + extracted.size <= MAX_ENTRIES)
                extracted.forEach { sub ->
                    val relative = "$prefix/$sub"
                    expandedEntries += relative
                    if (entry.endsWith(".carra", true)) legacyPaths += relative
                }
            }
            val entries = expandedEntries.toList()
            require(entries.none { it.lowercase().split('/').any { part -> part in setOf("lethe", "openlethe", "modularskillscripts.dll", "lethe.dll") } }) { "此包依赖私服运行环境，不能在官方游戏中启用" }
            val manifests = entries.filter { it.substringAfterLast('/').equals("bybus-mod.json", true) }
            require(manifests.size <= 1) { "压缩包包含多个 Mod 清单，请分别导入" }
            val manifest = manifests.singleOrNull()?.let { readObject(raw.resolve(it)) }
            if (manifest != null) require(manifest.getInt("schema") == 1) { "Mod 清单版本不受支持" }
            val output = stage.resolve("package"); Files.createDirectory(output); Files.createDirectory(output.resolve("files"))
            val assets = mutableListOf<Asset>(); var expanded = 0L; var convertedAudio = 0
            fun add(kind: Kind, target: String, path: Path, compressed: Boolean = false) {
                require(assets.size < MAX_ENTRIES); val file = "files/${assets.size}"
                val destination = output.resolve(file)
                if (kind == Kind.WAVE || kind == Kind.VOICE) {
                    safePath(target)
                    require(!compressed) { "音频文件不能再套一层 XZ。" }
                    if (AudioModImport.isPcm16Wave(path)) Files.copy(path, destination)
                    else {
                        require(AudioModImport.isAudioFile(path.fileName.toString())) { "事件音频请使用 WAV、MP3、M4A、AAC、FLAC、OGG 或 Opus。" }
                        val convert = requireNotNull(audioConverter) { "当前入口无法转换事件音频。" }
                        convert(path, destination)
                        convertedAudio++
                    }
                } else if (compressed) XZInputStream(Files.newInputStream(path), decoderMemoryKiB()).use { copyBounded(it, destination, MAX_FILE) }
                else Files.copy(path, destination)
                val size = Files.size(destination); expanded += size
                require(size in 1..MAX_FILE && expanded <= MAX_PACKAGE) { "Mod 解压体积超过上限" }
                if (kind == Kind.BANK) AudioBankQualifier.normalizeStagedBank(destination)
                validate(kind, target, destination)
                val key=when(kind) {
                    Kind.TEXT -> textTarget(target)
                    Kind.BUNDLE -> UnityBundleTarget.normalize(target) ?: safePath(target)
                    else -> safePath(target)
                }
                assets += Asset(kind,key,file,digest(destination),size)
            }
            var artwork = manifest?.optBoolean("artworkOnly", false) == true
            val skin = if(manifest==null && converted.isEmpty()) SkinPack.read(raw,entries) else null
            val community = if (manifest == null && skin==null && converted.isEmpty()) CommunityLanguagePack.entries(raw, entries) else emptyList()
            // Legacy community installers ship both replacements and stock rollback files.
            // Rollback data is not a second mod, and installer scripts are never run.
            val legacyInstall = if (manifest == null && skin==null && community.isEmpty()) InstallerBundles.find(entries) else emptyList()
            val exactScene=ExactSceneProfile.candidate(source,raw,entries,legacyInstall)
            if (manifest == null && (community.isNotEmpty() || legacyInstall.isNotEmpty())) {
                require(entries.none { it.endsWith(".dll", true) }) {
                    "此包同时含有运行库或代码插件，无法确认它只是安装器附件；请提供明确分离的完整资源包，未导入任何部分。"
                }
            }
            if (manifest == null && (community.isNotEmpty() || legacyInstall.isNotEmpty())) {
                require(entries.none { AudioModImport.eventTarget(it) != null }) {
                    "此混合包同时包含安装资源和事件音频，请用 BYBUS Mod 清单明确列出所有资源。"
                }
            }
            if (manifest != null) {
                val prefix = manifests.single().substringBeforeLast('/', "")
                // Keep the manifest's own directory. Never guess by basename or cross
                // between nested archives. Ambiguous case variants must stay rejected.
                val paths = entries.associateBy { it.lowercase() }
                require(paths.size == entries.size) { "Mod 清单对应的路径有重名文件" }
                val array = manifest.getJSONArray("assets"); require(array.length() in 1..MAX_ENTRIES)
                repeat(array.length()) { i -> val a = array.getJSONObject(i)
                    val file = archivePath(a.getString("file"))
                    val relative = if (prefix.isEmpty()) file else "$prefix/$file"
                    val actual = requireNotNull(paths[relative.lowercase()]) { "Mod 清单缺少文件：$file（相对于清单所在目录）" }
                    add(Kind.valueOf(a.getString("kind").uppercase()), a.getString("target"), raw.resolve(actual), a.optBoolean("xz"))
                }
            } else if (skin!=null) {
                skin.parts.forEach { add(it.kind,it.target,it.source) }
            } else if (community.isNotEmpty()) {
                community.forEach { (path, target) -> add(Kind.TEXT, target, raw.resolve(path)) }
            } else if (exactScene!=null) {
                add(Kind.BUNDLE,exactScene.androidKey,raw.resolve(legacyInstall.single().path))
            } else if (legacyInstall.isNotEmpty()) {
                val appearances=legacyInstall.mapNotNull { entry ->
                    val scene=if(entry.reference!=null)AndroidAppearance.detect(raw,entry)
                        else AndroidAppearance.fromInstalled(raw.resolve(entry.path),UnityBundleTarget.cache(entry.path),gameRoots)
                    scene?.let{entry to it}
                }.toMap()
                for(group in appearances.values.groupBy{it.proof.unit}.values) {
                    require(group.size<=4 && group.count{!it.proof.portraitCompanion}<=1 &&
                        group.map{AndroidAppearance.parse(it.target)[1]}.distinct().size==group.size) {
                        "同一人格的整包包含冲突的战斗或附属外观资源"
                    }
                }
                for((entry,appearance) in appearances)add(Kind.APPEARANCE,appearance.target,raw.resolve(entry.path))
                val parts = legacyInstall.filterNot(appearances::containsKey).map { entry ->
                    var failure: PortableSkin.Incomplete? = null
                    val complete = try {
                        PortableSkin.read(raw,entry)
                    } catch (e: PortableSkin.Incomplete) {
                        if (budget == null || entry.reference == null) throw e
                        failure = e
                        emptyList()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        emptyList()
                    }
                    val parts = if (budget != null && complete.isEmpty() && entry.reference != null) {
                        val images = PortableSkin.artwork(raw, entry)
                        if (images.isEmpty()) failure?.let { throw it } else artwork = true
                        images
                    } else complete
                    entry to parts
                }
                val mapped=parts.flatMap { it.second }
                val style=mapped.singleOrNull { it.kind==Kind.STYLE }
                val withFrames=style!=null && mapped.any { it.kind==Kind.FRAME }
                val companions=linkedMapOf<InstallerBundles.Entry,JSONObject>()
                for((entry,converted) in parts) {
                    if(converted.isNotEmpty())continue
                    val patch=if(withFrames) runCatching { PortableSkin.particleCompanion(raw,entry) }.getOrElse {
                        if(it is PortableSkin.Incomplete)throw it
                        null
                    } else null
                    if(patch!=null)companions[entry]=patch
                    else add(Kind.BUNDLE,entry.target,raw.resolve(entry.path))
                }
                if(style!=null && companions.isNotEmpty()) {
                    PortableSkin.requireDisjointCompanionScopes(raw,legacyInstall,companions)
                    val spec=readObject(style.source).put("shared_bundle_patches",JSONArray(companions.values))
                    SkinEffects.requireCompleteExact(spec,style.target.substringBefore('/'))
                    writeJson(style.source,spec)
                }
                mapped.forEach { add(it.kind,it.target,it.source) }
            } else entries.sorted().forEach { path ->
                val name = path.substringAfterLast('/'); val lower = path.lowercase(); val parts = path.split('/')
                val objectMatch = Regex("(-?\\d+)\\.(\\d+)").matchEntire(name)
                val hashes = parts.dropLast(1).filter { it.matches(Regex("[a-fA-F0-9]{32}")) }
                when {
                    (displayName.endsWith(".carra", true) || path in legacyPaths) && hashes.size == 2 &&
                        name.matches(Regex("-?\\d+")) -> add(Kind.OBJECT, "${hashes.joinToString("/")}/$name".lowercase(java.util.Locale.ROOT), raw.resolve(path), true)
                    objectMatch != null && hashes.isNotEmpty() -> add(Kind.OBJECT, "${hashes.last()}/$name", raw.resolve(path), true)
                    name.equals("__data",true) -> {
                        val file=raw.resolve(path)
                        val target=UnityBundleTarget.cache(path)
                        val scene=AndroidAppearance.fromInstalled(file,target,gameRoots)
                        if(scene!=null)add(Kind.APPEARANCE,scene.target,file)
                        else add(Kind.BUNDLE,requireNotNull(target) {
                            "无法确认 __data 对应的原版。请下载对应游戏资源，或连同原目录和备份一起压缩导入。"
                        },file)
                    }
                    lower.endsWith(".bank") -> add(Kind.BANK, name, raw.resolve(path))
                    AudioModImport.isAudioFile(name) -> {
                        val target = AudioModImport.eventTarget(path)
                        if (target != null) add(Kind.WAVE, target, raw.resolve(path))
                        else require(!name.endsWith(".wav", true)) { "WAV 音效需保留 Sound/事件路径.wav 目录或在清单里指定事件。" }
                    }
                    lower.endsWith(".json") && parts.any { it.equals("Localize", true) } -> {
                        val at = parts.indexOfFirst { it.equals("Localize", true) }; add(Kind.TEXT, parts.drop(at + 1).joinToString("/"), raw.resolve(path))
                    }
                    name.startsWith("Voice_") && lower.endsWith(".json") ->
                        SkinPack.voiceTable(name, raw.resolve(path))?.let { add(it.kind,it.target,it.source) }
                    lower.endsWith(".bundle") || lower.endsWith(".unity3d") -> add(Kind.BUNDLE, name.substringBeforeLast('.'), raw.resolve(path))
                    UnityBundleTarget.normalize(name)!=null &&
                        prefix(raw.resolve(path),8).contentEquals("UnityFS\u0000".toByteArray()) ->
                        add(Kind.BUNDLE,name,raw.resolve(path))
                    lower.endsWith(".dll") && parts.none { it.equals("python",true) } ->
                        add(Kind.PLUGIN, name, raw.resolve(path))
                }
            }
            if(assets.isEmpty() && manifest==null) {
                val fonts=entries.filter { it.substringAfterLast('.').lowercase() in GameFonts.formats }
                require(fonts.size<=1) { "请解压后多选导入字体，每个字体可分别指定用途。" }
                fonts.singleOrNull()?.let { add(Kind.FONT,"font."+it.substringAfterLast('.').lowercase(),raw.resolve(it)) }
            }
            require(assets.isNotEmpty()) {
                if (entries.any { it.substringAfterLast('.').lowercase(java.util.Locale.ROOT) in setOf("ttf", "otf", "ttc", "woff", "woff2") })
                    "请使用 TTF、OTF 或 TTC 格式的独立字体。"
                else if (entries.any(AudioModImport::isAudioFile))
                    "无法从音乐文件名判断要替换的游戏事件。请使用 Sound/事件路径/音频或在 Mod 清单中指定目标。"
                else if (entries.any { it.substringAfterLast('/').equals("addon_info.json",true) } &&
                    entries.any { it.endsWith(".py",true) || it.endsWith(".pyc",true) })
                    "这是电脑端 Python 插件，安卓版无法运行其脚本。插件功能未启用。"
                else "没有找到可识别的 Mod 文件。请导入原始 Mod 包或带 bybus-mod.json 的资源包"
            }
            require(assets.map { it.kind to it.target }.distinct().size == assets.size) { "同一个包重复修改了相同资源" }
            if (artwork) require(assets.all { it.kind in setOf(Kind.PORTRAIT,Kind.FRAME,Kind.STYLE) } &&
                assets.any { it.kind == Kind.PORTRAIT || it.kind == Kind.FRAME }) {
                "画面兼容包还含未能单独转换的资源，已保留原文件"
            }
            val deps = manifest?.optJSONArray("dependencies")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
            require(deps.size <= 64 && deps.all { it.matches(Regex("[a-f0-9]{64}")) }) { "依赖需要完整的 Mod 指纹" }
            if(assets.any { it.kind==Kind.FONT })require(assets.size==1 && deps.isEmpty()) { "请将字体和其他 Mod 分开导入" }
            val name = skin?.name ?: manifest?.optString("name")?.takeIf { it.isNotBlank() } ?: displayName.substringBeforeLast('.', displayName)
            ModName.checked(name)
            // Keep an explicit visual projection separate from a complete scene with similar assets.
            val id = exactScene?.archiveId ?: sha256(((if (artwork) "artwork-only-v1\n" else "") + assets.sortedWith(compareBy({it.kind.name}, {it.target})).joinToString("\n") { "${it.kind}|${it.target}|${it.sha256}" } + "\n" + deps.sorted().joinToString()).toByteArray())
            val format = when {
                artwork -> ARTWORK
                exactScene!=null -> exactScene.format
                assets.any { it.kind==Kind.APPEARANCE } -> "Unity · 战斗外观"
                assets.first().kind==Kind.FONT -> assets.first().target.substringAfterLast('.').uppercase()
                legacyInstall.isNotEmpty() && assets.any { it.kind==Kind.PORTRAIT } -> "Unity · 外观转换"
                legacyInstall.isNotEmpty() && assets.any { it.kind==Kind.FRAME } -> "Unity · 战斗动作"
                assets.any { it.kind in SkinPack.kinds } -> "Mod Spec 2"
                community.isNotEmpty() -> "LANG"
                else -> displayName.substringAfterLast('.', "包").uppercase()
            }
            val note=if(artwork) artworkSummary(assets.filter { it.kind==Kind.STYLE }.map { output.resolve(it.file) }) else ""
            val item = Package(id, name, assets, dependencies = deps, format = format, note=note)
            if(gameRoots!=null && item.kinds==setOf(Kind.OBJECT)) {
                val portable=try {ModCompatibleCopy.forPicker(item,output,stage,gameRoots)}
                    catch(e:CancellationException){throw e}
                    catch(_:Exception){null}
                // The generated ZIP has its own schema and already bounded
                // assets. Do not recurse back into cross-version detection.
                if(portable!=null) {
                    val result=Files.newInputStream(portable).use { import(it,displayName) }
                    return@synchronized LibraryImport(listOf(result.copy(convertedArchives=converted.size)))
                }
            }
            val destination = packages.resolve(id)
            if (Files.isDirectory(destination)) {
                val existing = list().single { it.id == id }
                if(exactScene?.retainsAuthorOriginal==true) LeiHengLowHeapTransport.requireVerifiedOriginal(destination)
                val display=if(skin!=null && existing.format=="Mod Spec 2" && ModName.restoresLegacyCut(existing.name,name)){
                    val meta=destination.resolve("package.json")
                    require(!Files.isSymbolicLink(meta) && meta.toRealPath().startsWith(destination.toRealPath()))
                    // Do not recompile, reorder or enable any resource to restore the name.
                    writeJson(meta,readObject(meta).put("name",name))
                    existing.copy(name=name)
                }else existing
                return@synchronized LibraryImport(listOf(Imported(display, true, converted.size, convertedAudio)))
            }
            if(exactScene?.retainsAuthorOriginal==true) LeiHengLowHeapTransport.retainOriginal(raw,output)
            writeJson(output.resolve("package.json"), serialize(item)); AtomicFiles.move(output, destination)
            saveSelection(list()); LibraryImport(listOf(Imported(item, false, converted.size, convertedAudio)))
        } finally { AtomicFiles.deleteOwnedTree(root, stage) }
    }

    fun assetPath(item: Package, asset: Asset): Path {
        require(item.id.matches(Regex("[a-f0-9]{64}")))
        val dir = packages.resolve(item.id); val file = dir.resolve(safePath(asset.file))
        require(file.toRealPath().startsWith(dir.toRealPath()) && !Files.isSymbolicLink(file))
        require(Files.size(file) == asset.bytes && digest(file) == asset.sha256) { "Mod 文件已改变，请重新导入：${item.name}" }
        return file
    }

    fun export(id: String, output: java.io.OutputStream) = synchronized(lock) {
        val p = list().single { it.id == id }
        ExactSceneProfile.exportNotice(p)?.let { throw IllegalArgumentException(it) }
        val manifest = JSONObject().put("schema",1).put("name",p.name).apply { if (p.format == ARTWORK) put("artworkOnly", true) }.put("dependencies",JSONArray(p.dependencies))
            .put("assets",JSONArray().apply { p.assets.forEach { put(JSONObject().put("kind",it.kind.name).put("target",it.target).put("file",it.file)) } })
        java.util.zip.ZipOutputStream(output).use { zip ->
            zip.putNextEntry(java.util.zip.ZipEntry("bybus-mod.json"));zip.write(manifest.toString(2).toByteArray());zip.closeEntry()
            p.assets.forEach { a -> zip.putNextEntry(java.util.zip.ZipEntry(a.file));Files.newInputStream(assetPath(p,a)).use{it.copyTo(zip)};zip.closeEntry() }
        }
    }

    // Only normalize archive spelling. Targets and paths in the installed store
    // still use safePath directly. Do not collapse ".." even inside the archive.
    private fun archivePath(name: String): String =
        safePath(name.replace('\\', '/').removePrefix("./"))

    private fun unpackZip(source: Path, root: Path, budget: Long = MAX_PACKAGE): List<String> {
        val names = mutableListOf<String>(); val seen=hashSetOf<String>();var total = 0L
        ZipFile.builder().setPath(source).get().use { zip ->
            val entries = zip.entries
            while (entries.hasMoreElements()) {
                val e = entries.nextElement(); require(!e.isUnixSymlink) { "Mod 包不能包含软链接" }
                if (e.isDirectory && e.name == "./") continue
                val path = archivePath(e.name.trimEnd('/')); if (e.isDirectory) continue
                require(e.method in setOf(0,8,12,14,95)) { "此 ZIP 使用了尚未提供的压缩算法，请改用普通 ZIP 或 7z" }
                require(zip.canReadEntryData(e)) { "加密或不支持的压缩文件" }
                require(names.size < MAX_ENTRIES && seen.add(path.lowercase())) { "Mod 文件重复或过多" }
                val target = root.resolve(path); Files.createDirectories(target.parent)
                zip.getInputStream(e).use { total += copyBounded(it, target, minOf(MAX_FILE, budget - total)) }; require(total <= budget)
                names += path
            }
        }; return names
    }
    private fun unpackSeven(source: Path, root: Path, budget: Long): List<String> {
        val names = mutableListOf<String>();val seen=hashSetOf<String>(); var total = 0L
        SevenZFile.builder().setPath(source).setMaxMemoryLimitKiB(decoderMemoryKiB()).get().use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break; val path = safePath(e.name.trimEnd('/')); if (e.isDirectory) continue
                require(!e.isAntiItem && names.size < MAX_ENTRIES && seen.add(path.lowercase()))
                val target = root.resolve(path); Files.createDirectories(target.parent)
                val stream = object : InputStream() { override fun read() = zip.read(); override fun read(b: ByteArray, off: Int, len: Int) = zip.read(b, off, len) }
                total += copyBounded(stream, target, minOf(MAX_FILE, budget - total)); require(total <= budget); names += path
            }
        }; return names
    }

    companion object {
        private val rangePose=Regex("skill[0-9]+_[0-9]{1,3}(?:[,~][0-9]{1,3})+[a-zA-Z0-9_]*")
        const val ARTWORK = "Unity · 画面兼容"
        internal val lock = Any()
        const val MAX_FILE = 256L * 1024 * 1024
        const val MAX_PACKAGE = 1024L * 1024 * 1024
        const val MAX_ENTRIES = 10000
        private fun decoderMemoryKiB() = minOf(256L*1024,Runtime.getRuntime().maxMemory()/4096).toInt()
        fun safePath(raw: String): String {
            require(raw.length in 1..1024 && !raw.startsWith('/') && !raw.contains('\\') && !raw.contains(':') && raw.none { it.isISOControl() }) { "Mod 文件路径无效" }
            require(raw.split('/').all { it.isNotBlank() && it != "." && it != ".." && !it.endsWith('.') && !it.endsWith(' ') }) { "Mod 文件路径越界" }
            return raw
        }
        fun copyBounded(input: InputStream, target: Path, limit: Long): Long {
            var total = 0L
            Files.newOutputStream(target).use { out -> val buffer = ByteArray(65536); while (true) {
                val n = input.read(buffer); if (n < 0) break; if (n == 0) continue
                total += n; require(total <= limit) { "文件超过导入上限" }; out.write(buffer, 0, n)
            } }; return total
        }
        fun digest(path: Path): String { val d = MessageDigest.getInstance("SHA-256"); Files.newInputStream(path).use { stream -> val b = ByteArray(65536); while (true) { val n = stream.read(b); if (n < 0) break; d.update(b, 0, n) } }; return hex(d.digest()) }
        fun sha256(bytes: ByteArray) = hex(MessageDigest.getInstance("SHA-256").digest(bytes))
        private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }
        fun readObject(path: Path): JSONObject = if (Files.exists(path)) {
            require(Files.size(path) <= 8 * 1024 * 1024); val text=String(Files.readAllBytes(path),Charsets.UTF_8).removePrefix("\uFEFF");checkJsonDepth(text);JSONObject(text)
        } else JSONObject()
        fun writeJson(path: Path, data: JSONObject) {
            Files.createDirectories(path.parent); val temp = path.resolveSibling(".${path.fileName}.${UUID.randomUUID()}.tmp")
            try { java.io.FileOutputStream(temp.toFile()).use { it.write(data.toString().toByteArray()); it.fd.sync() }; AtomicFiles.move(temp, path, true) }
            finally { Files.deleteIfExists(temp) }
        }
        /** Reject definite format contradictions without treating an unknown layout as compatible. */
        internal fun bankFormatIssue(path: Path, target: String): String? =
            when (AudioBankQualifier.inspect(path).status) {
                AudioBankQualifier.Status.NOT_FMOD -> "不是 FMOD 音频包：$target。WAV 不能改名为 .bank 使用。"
                AudioBankQualifier.Status.INVALID_CONTAINER -> "FMOD 音频包结构不完整：$target。请重新导出对应版本的音频包。"
                else -> null
            }

        private fun validate(kind: Kind, target: String, path: Path) {
            safePath(target)
            when (kind) {
                Kind.TEXT -> {
                    textTarget(target)
                    require(Files.size(path) <= 4 * 1024 * 1024); val text = String(Files.readAllBytes(path), Charsets.UTF_8).trimStart('\ufeff',' ','\n','\r','\t')
                    checkJsonDepth(text)
                    if (text.startsWith('{')) JSONObject(text) else JSONArray(text)
                }
                Kind.OBJECT -> require(target.matches(Regex("(?:[a-fA-F0-9]{32}/-?\\d+\\.\\d+|[a-fA-F0-9]{32}/[a-fA-F0-9]{32}/-?\\d+)")))
                Kind.FONT -> GameFonts.validate(target,path)
                Kind.APPEARANCE -> { AndroidAppearance.parse(target); UnityArchive.checkFile(path) }
                Kind.BUNDLE -> UnityArchive.checkFile(path)
                Kind.BANK -> bankFormatIssue(path, target)?.let { throw IllegalArgumentException(it) }
                Kind.WAVE -> require(AudioModImport.isPcm16Wave(path)) { "事件音频未能生成有效的 PCM16 WAV。" }
                Kind.PLUGIN -> { val h = prefix(path,2); require(h.contentEquals(byteArrayOf(0x4d, 0x5a))) { "不是托管程序集" } }
                else -> SkinPack.validate(kind,target,path)
            }
        }
        private fun prefix(path: Path, count: Int): ByteArray = Files.newInputStream(path).use { input ->
            val out = java.io.ByteArrayOutputStream(); repeat(count) { val b = input.read(); if(b < 0) return@use out.toByteArray(); out.write(b) }; out.toByteArray()
        }
        fun textTarget(target: String): String {
            safePath(target)
            val locale = when(target.substringBefore('/').lowercase()) { "english","en"->"en";"japanese","jp"->"jp";"korean","kr"->"kr";else->error("文本需使用 Localize/jp、en 或 kr/表名.json 的完整路径") }
            require('/' in target && target.endsWith(".json") && target.substringAfterLast('/').startsWith(locale.uppercase()+"_")) { "文本的语言目录与文件前缀不一致" }
            return locale+"/"+target.substringAfter('/')
        }
        private fun checkJsonDepth(text:String) {
            var depth=0;var quoted=false;var escaped=false
            text.forEach { c ->
                if(quoted){if(escaped)escaped=false else if(c=='\\')escaped=true else if(c=='"')quoted=false}
                else when(c){'"'->quoted=true;'[','{'->{depth++;require(depth<=64){"Mod JSON 嵌套过深"}};']','}'->{depth--;require(depth>=0)}}
            };require(depth==0&&!quoted){"Mod JSON 不完整"}
        }
        internal fun artworkSummary(styles:List<Path>):String {
            val missing=linkedSetOf<String>()
            val unmatched=linkedSetOf<String>()
            var clips=0
            for(file in styles) {
                val style=readObject(file)
                val absentClips=style.optJSONArray("unmatchedActions")
                if (absentClips!=null) for (i in 0 until absentClips.length()) {
                    val clip=absentClips.optString(i)
                    if(SpriteMotion.clipName.matches(clip)) unmatched.add(clip)
                }
                val tracks=style.optJSONArray("motionTracks") ?: continue
                val actions=linkedSetOf<String>()
                for(i in 0 until tracks.length()) {
                    val action=tracks.optJSONArray(i)?.optString(1) ?: continue
                    if(SpriteMotion.clipName.matches(action))actions.add(action)
                }
                clips+=actions.size
                val absent=style.optJSONArray("missingExternalActions") ?: continue
                for(i in 0 until absent.length()) {
                    val name=absent.optString(i)
                    if(SpriteMotion.clipName.matches(name))missing.add(name)
                }
            }
            val timelines=if(clips==0)"" else "已映射 $clips 段动作。"
            val count=timelines+if(unmatched.isEmpty())"" else
                "替换控制器缺少对应动作，以下仍沿用原动作："+unmatched.joinToString("、") { it.substringAfterLast('_').takeLast(32) }+"。"
            if(missing.isEmpty())return count
            val detail=missing.take(3).joinToString("、") { it.takeLast(48) }
            return count+"原包缺少外部贴图，未替换的动作包括 $detail。"
        }

        private fun serialize(p: Package) = JSONObject().put("schema",1).put("id",p.id).put("name",p.name).put("format",p.format).put("artworkNotice",p.note)
            .put("dependencies",JSONArray(p.dependencies)).put("assets",JSONArray().apply { p.assets.forEach { a -> put(JSONObject().put("kind",a.kind.name).put("target",a.target).put("file",a.file).put("sha256",a.sha256).put("bytes",a.bytes)) } })
        private fun readPackage(path: Path): Package {
            val j = readObject(path); require(j.getInt("schema") == 1)
            val id = j.getString("id"); require(id.matches(Regex("[a-f0-9]{64}")) && path.parent.fileName.toString() == id)
            val a = j.getJSONArray("assets"); require(a.length() in 1..MAX_ENTRIES)
            val assets = (0 until a.length()).map { val x = a.getJSONObject(it); Asset(Kind.valueOf(x.getString("kind")), safePath(x.getString("target")),safePath(x.getString("file")),x.getString("sha256"),x.getLong("bytes")) }
            val deps = j.optJSONArray("dependencies") ?: JSONArray()
            return Package(id, j.getString("name"), assets, dependencies = (0 until deps.length()).map { deps.getString(it) }, format = j.optString("format"), note=j.optString("artworkNotice").take(256))
        }
    }
}
