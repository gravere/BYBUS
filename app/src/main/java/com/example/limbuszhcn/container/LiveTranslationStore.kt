package com.example.limbuszhcn.container

import com.example.limbuszhcn.storage.AtomicFiles
import com.example.limbuszhcn.translation.NoticeTexts
import com.example.limbuszhcn.update.PatchManifest
import com.example.limbuszhcn.update.sha256
import com.example.limbuszhcn.update.toLowerHex
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.io.path.readText

/** A verified release snapshot. Original game resources are neither required nor modified. */
internal class LiveTranslationStore(private val cache: Path) {
    private val root = cache.resolve("translation-index")
    private val descriptor = root.resolve("live-resources.json")
    private val fonts = root.resolve("live-fonts.bin")

    fun prepare(directory: Path, manifest: PatchManifest, forceRebuild: Boolean = false,
                checking: (Int, Int) -> Unit = { _, _ -> },
                progress: (Int, Int) -> Unit = { _, _ -> },
                resourceKey: (String) -> String): Snapshot {
        // Android can expose the same private directory through /data/user/0 and
        // /data/data. Resolve both operands before creating persistent relative paths.
        val cacheRoot = cache.toRealPath()
        val patchRoot = cacheRoot.resolve("patch-cache").toRealPath()
        require(patchRoot.startsWith(cacheRoot)) { "汉化缓存目录无效" }
        val jsonEntries = manifest.entries.filter { it.cachePath.endsWith(".json", true) }
        val entries = jsonEntries.mapIndexed { index, entry ->
            if (index % 32 == 0) checking(index, jsonEntries.size)
            val path = directory.resolve(entry.cachePath).toRealPath()
            require(path.startsWith(patchRoot) && Files.size(path) == entry.size) { "汉化资源路径或大小无效" }
            Entry(resourceKey(entry.targetPath), cacheRoot.relativize(path).toString().replace('\\', '/'),
                entry.size, entry.sha256)
        }
        require(entries.isNotEmpty() && entries.size <= 5000 && entries.map { it.key }.toSet().size == entries.size)
        require(entries.all { validKey(it.key) && SHA.matches(it.hash) && it.size in 1..MAX_JSON_BYTES })
        checking(entries.size, entries.size)
        if (!forceRebuild) read()?.takeIf { previous ->
            previous.catalogueRevision == SCHEMA && previous.entries.size == entries.size &&
                previous.entries.indices.all { i ->
                    val old = previous.entries[i]
                    val next = entries[i]
                    old.key == next.key && old.size == next.size && old.hash == next.hash
                } && previous.fontHash == fonts.sha256()
        }?.let { previous ->
            // Repackaging a release may change its path or tag but not a single table.
            if (previous.entries == entries && previous.version == manifest.requestedVersion &&
                previous.archive == manifest.archiveSha256) return previous
            entries.forEachIndexed { index, entry ->
                if (index % 16 == 0) progress(index, entries.size)
                require(cache.resolve(entry.path).sha256()==entry.hash) { "汉化资源校验失败" }
            }
            progress(entries.size, entries.size)
            return saveSnapshot(previous.copy(version=manifest.requestedVersion, archive=manifest.archiveSha256, entries=entries))
        }

        val labels = sortedSetOf<String>()
        val models = ReleasedModelFields()
        entries.forEachIndexed { index, entry ->
            if (index % 16 == 0) progress(index, entries.size)
            val file = cache.resolve(entry.path)
            val bytes = Files.readAllBytes(file)
            require(bytes.size.toLong() == entry.size &&
                MessageDigest.getInstance("SHA-256").digest(bytes).toLowerHex() == entry.hash) { "汉化资源校验失败" }
            if (NoticeTexts.isResource(entry.key)) return@forEachIndexed
            val json = TranslationJsonPairer.decodeRelease(bytes.toString(Charsets.UTF_8))
            // Font provenance uses released display fields; pairing ambiguity
            // must not discard their font coverage. Runtime merging stays strict.
            TranslationJsonPairer.releasedTexts(json).forEach { text ->
                // Released Chinese names may deliberately contain kana (e.g. し协会).
                // Provenance comes from the verified display field, not script purity.
                if (text.any { c -> c.code in 0x3400..0x9fff }) labels += text
            }
            models.add(entry.key, json)
        }
        progress(entries.size, entries.size)
        require((labels.isNotEmpty() || entries.any { NoticeTexts.isResource(it.key) }) && labels.size <= 1_000_000) { "汉化包没有有效中文显示文本" }
        Files.createDirectories(root)
        val pendingFonts = root.resolve(".live-fonts.tmp")
        DataOutputStream(BufferedOutputStream(Files.newOutputStream(pendingFonts),128*1024)).use { out ->
            out.write(byteArrayOf(76, 90, 70, 67, 50, 0)) // LZFC2: font catalogue + scoped model fields
            out.writeInt(labels.size)
            labels.forEach { text -> val bytes = text.toByteArray(Charsets.UTF_8); out.writeInt(bytes.size); out.write(bytes) }
            val fields = models.fields()
            out.writeInt(fields.size)
            fields.forEach { (key, value) ->
                for (text in listOf(key, value)) {
                    val bytes = text.toByteArray(Charsets.UTF_8); out.writeInt(bytes.size); out.write(bytes)
                }
            }
        }
        AtomicFiles.move(pendingFonts, fonts, true)
        val snapshot = Snapshot(manifest.requestedVersion, manifest.archiveSha256, entries, fonts.sha256(), labels.size, SCHEMA)
        return saveSnapshot(snapshot)
    }

    private fun saveSnapshot(snapshot:Snapshot):Snapshot {
        val entries=snapshot.entries
        val json = JSONObject().put("schema", SCHEMA).put("version", snapshot.version).put("archive", snapshot.archive)
            .put("fontHash", snapshot.fontHash).put("labels", snapshot.labels).put("entries", JSONArray().apply {
                entries.forEach { put(JSONObject().put("key", it.key).put("path", it.path).put("size", it.size).put("hash", it.hash)) }
            })
        val pending = root.resolve(".live-resources.tmp")
        Files.write(pending, json.toString().toByteArray(Charsets.UTF_8))
        AtomicFiles.move(pending, descriptor, true)
        return snapshot
    }

    fun read(): Snapshot? = runCatching {
        require(Files.size(descriptor) in 1..4_000_000 && Files.isRegularFile(fonts))
        val json = JSONObject(descriptor.readText(Charsets.UTF_8))
        val revision = json.getInt("schema")
        // Older catalogues share the wire shape and remain usable until the
        // current proof catalogue is rebuilt from the same verified release.
        require(revision in OLDEST_COMPATIBLE_SCHEMA..SCHEMA)
        val array = json.getJSONArray("entries")
        require(array.length() in 1..5000)
        val entries = (0 until array.length()).map { index -> array.getJSONObject(index).let {
            Entry(it.getString("key"), it.getString("path"), it.getLong("size"), it.getString("hash"))
        } }
        require(entries.all { validKey(it.key) && it.path.startsWith("patch-cache/") &&
            it.path.split('/').none { part -> part == ".." || part == "." || part.isEmpty() } &&
            '\\' !in it.path && ':' !in it.path && it.size in 1..MAX_JSON_BYTES && SHA.matches(it.hash) })
        require(entries.map { it.key }.toSet().size == entries.size)
        val result = Snapshot(json.getString("version"), json.getString("archive"), entries,
            json.getString("fontHash"), json.getInt("labels"), revision)
        require(result.version.isNotBlank() && SHA.matches(result.archive) && SHA.matches(result.fontHash) && result.labels >= 0 && (result.labels > 0 || entries.any { NoticeTexts.isResource(it.key) }))
        result
    }.getOrNull()

    fun open(storage: com.example.limbuszhcn.gamefs.GameStorage? = null,
             onKeywordAudit: (String, String, Int) -> Unit = { _, _, _ -> }): LiveResourceTranslator? =
        openSession(storage, onKeywordAudit).translator

    // Hold one validated generation for both consumers. A release change during startup
    // must not pair translated game text with notices from another catalogue.
    data class Session(val translator: LiveResourceTranslator?, val notices: Snapshot?)

    fun openSession(storage: com.example.limbuszhcn.gamefs.GameStorage? = null,
                    onKeywordAudit: (String, String, Int) -> Unit = { _, _, _ -> }): Session {
        val snapshot = read() ?: return Session(null, null)
        if (snapshot.fontHash != fonts.sha256()) return Session(null, snapshot)
        val root = storage?.rootPath()?.trimEnd('/')
        val reader = (storage as? ContainerWorkspaceStorage)?.indexSourceReaderForLocale { locale ->
            snapshot.entries.asSequence().map { "$root/${LiveKeywordSources.localized(it.key, locale)}" }
        }
        val translator = LiveResourceTranslator(cache, snapshot, readOriginal = { key ->
            if (storage == null || root == null) null else runCatching {
                val data = if (reader != null) reader("$root/$key", MAX_JSON_BYTES.toInt())
                    else storage.readAtMost("$root/$key", MAX_JSON_BYTES.toInt())
                data?.toString(Charsets.UTF_8)
            }.getOrNull()
        }, onKeywordAudit = onKeywordAudit)
        return Session(translator, snapshot)
    }

    fun deactivate() { Files.deleteIfExists(descriptor); Files.deleteIfExists(fonts) }

    data class Entry(val key: String, val path: String, val size: Long, val hash: String)
    data class Snapshot(val version: String, val archive: String, val entries: List<Entry>,
                        val fontHash: String, val labels: Int, val catalogueRevision: Int)

    companion object {
        // Covers typed model proof semantics as well as the wire shape. Existing
        // release files otherwise legitimately reuse a catalogue with old proofs.
        private const val SCHEMA = 33 // Include the two formation-name UI tables in the typed catalogue.
        private const val OLDEST_COMPATIBLE_SCHEMA = 10
        const val MAX_JSON_BYTES = 16L * 1024 * 1024
        private val SHA = Regex("[0-9a-f]{64}")
        private fun validKey(key: String): Boolean = key.startsWith("jp/") && key.length <= 512 &&
            key.substringAfterLast('/').startsWith("JP_") && key.endsWith(".json") &&
            key.split('/').none { it.isEmpty() || it == "." || it == ".." } &&
            key.none { it.code < 32 || it == '\\' || it == ':' }
    }
}

/** Mirrors typed localization tables; never selects by display text or load order. */
internal class ReleasedModelFields {
    private companion object {
        // b509 RemoteLocalizeFileList.ui loads SuccessRate into the same UI table.
        // Combat and event rows share a table, but not their IDs. A Japanese
        // combat label (e.g. 有利) can survive an early TextData_UI load.
        // Preserve the full ID and let the pack provide each distinct label.
        val SUCCESS_RATE_FIELDS = setOf("very-high", "high", "normal", "low", "very-low", "impossible")
            .flatMapTo(mutableSetOf()) { listOf(it, "event-$it") }
        val MIRROR_CONFIRM_MAIN_FIELDS = setOf("mainui_ok", "mainui_mirror_entrance_quit", "mainui_mirror_entrance_quit_former")
        val MIRROR_CONFIRM_REWARD_FIELDS = setOf("mirrordungeon_acquire_rewards_no_chance_desc",
            "mirrordungeon_acquire_rewards_no_hard_chance_no_chance_desc")
    }

    private val values = sortedMapOf<String, String>()
    private val conflicts = mutableSetOf<String>()
    private val witnesses = mutableMapOf<String, String>()
    private val blockedWitnesses = mutableSetOf<String>()

    fun add(path: String, json: String) = add(path, TranslationJsonPairer.decodeRelease(json))

    fun add(path: String, json: TranslationSnapshot.Decoded) {
        val file = sourceTableName(path)
        val rows = TranslationJsonPairer.releasedModelRecords(path, json)
        // The game's integer OriginalId defaults to zero for rows without an
        // id. A scene-only row must never supply a text-independent override
        // for the whole scene, or borrow the real opening line in that scene.
        val hasAnonymousLine = rows.any { it.stableId?.startsWith("@story:") == true && '/' !in it.stableId }
        rows.forEach { row ->
            val rawId = row.stableId ?: return@forEach
            if (hasAnonymousLine && rawId.startsWith("@story:") &&
                ('/' !in rawId || rawId.endsWith("/dialog:0"))) return@forEach
            // At the render boundary the scoped Mirror popup may have kept a prefab's
            // English caption. Import only the release rows needed to prove its role.
            val id = if (row.field == "content" && when (file) {
                "MainUIText.json" -> rawId in MIRROR_CONFIRM_MAIN_FIELDS
                "MirrorDungeonUI_2.json" -> rawId in MIRROR_CONFIRM_REWARD_FIELDS
                else -> false
            }) "@mirror-confirm:$rawId" else if (row.field=="content" && !rawId.startsWith('@') &&
                (file=="ChoiceEventUI.json" || file=="EventVerificationUIText.json" ||
                    ((file=="FormationNameEtcFilter.json" || file=="FormationNameFilterUI.json") &&
                        (rawId.startsWith("formation_name_") || rawId=="change_formation_name_title")) ||
                    (file=="SuccessRate.json" && rawId in SUCCESS_RATE_FIELDS) ||
                    file=="MirrorDungeonUI.json" || file.startsWith("MirrorDungeonUI_") ||
                    file=="MirrorDungeonRentalUI.json")) "@ui:$rawId" else rawId
            // Bare IDs occur in unrelated UI tables. Only a model namespace is usable.
            if (!id.startsWith('@') || id.length > 256 || '\u001f' in id) return@forEach
            if (row.field in TranslationTextPolicy.STRING_ARRAY_FIELDS) return@forEach
            val key = "$id\u001f${row.field}"
            if (key in conflicts) return@forEach
            if (LegacySkillKeywordProof.hasScope(row)) {
                // Any conflicting or non-single-leaf record for this identity
                // removes the witness, even when the visible wording is identical.
                val witness = LegacySkillKeywordProof.liveWitness(row)
                if (witness == null) blockedWitnesses += key
                else witnesses[key] = witness
            }
            val previous = values.putIfAbsent(key, row.translation)
            if (previous != null && previous != row.translation) {
                values.remove(key); conflicts += key
            }
        }
    }

    fun fields(): Map<String, String> {
        if (witnesses.isEmpty()) return values
        return values.toMutableMap().apply {
            witnesses.forEach { (key,witness) ->
                if (key !in blockedWitnesses && key !in conflicts)
                    put(LegacySkillKeywordProof.LIVE_WITNESS_PREFIX + key, witness)
            }
        }.toSortedMap()
    }
}

/** Per-process snapshot with a bounded content-addressed cache and read-only
 * source evidence loaded on resource misses. No polling or writes to game data. */
internal class LiveResourceTranslator(private val cache: Path, snapshot: LiveTranslationStore.Snapshot,
                                      private val readOriginal: (String) -> String? = { null },
                                      private val onKeywordAudit: (String, String, Int) -> Unit = { _, _, _ -> }) {
    private val entries = snapshot.entries.filterNot { NoticeTexts.isResource(it.key) }.associateBy { it.key }
    // Build the basename index only if the game requests a resource without a directory.
    // Retain ambiguity across all rows, including a third occurrence of the same name.
    private val uniqueNames by lazy {
        val names = HashMap<String, LiveTranslationStore.Entry?>()
        for (entry in entries.values) {
            val name = entry.key.substringAfterLast('/').removeSuffix(".json")
            names[name] = if (names.containsKey(name)) null else entry
        }
        names
    }
    private data class Cached(val sourceHash: String, val merged: String?, val bytes: Int)
    private val results = LinkedHashMap<String, Cached>(16, .75f, true)
    private val skillMerges = FreshSkillMerges()
    private var bytes = 0
    private val keywordAudits = mutableSetOf<String>()
    private val glossaryKeys = entries.keys.filter { SourceKeywordLinks.isGlossaryTable(sourceTableName(it)) }
    private val sourceKeywords = LiveKeywordSources(readOriginal, { key -> entries[key]?.let(::readRelease) }, glossaryKeys)
    private fun readRelease(entry: LiveTranslationStore.Entry): String {
        val file = cache.resolve(entry.path).toRealPath()
        require(file.startsWith(cache.resolve("patch-cache").toRealPath()) && Files.size(file) == entry.size)
        val data = Files.readAllBytes(file)
        require(digest(data) == entry.hash)
        return data.toString(Charsets.UTF_8)
    }
    private val keywords by lazy {
        LegacyKeywordMarkup(glossaryKeys.map { entries.getValue(it) }.flatMap { entry ->
            val file=cache.resolve(entry.path).toRealPath()
            require(file.startsWith(cache.resolve("patch-cache").toRealPath()) && Files.size(file)==entry.size)
            val data=Files.readAllBytes(file)
            require(digest(data)==entry.hash)
            TranslationJsonPairer.releasedModelRecords("Localize/${entry.key}",data.toString(Charsets.UTF_8))
        })
    }

    @Synchronized
    fun translate(resource: String, original: String): String? {
        if (resource.length > 1024 || original.length > LiveTranslationStore.MAX_JSON_BYTES ||
            resource.any { it.code < 32 || it == '\\' } || resource.split('/').any { it == ".." || it == "." }) return null
        val entry = resolve(resource) ?: return null
        if (original.trimStart('\uFEFF', ' ', '\r', '\n', '\t').firstOrNull() !in setOf('{', '[')) return null
        val sourceHash = digest(original.toByteArray(Charsets.UTF_8))
        val requestedName = "JP_" + resource.substringAfterLast('/').substringAfter('_').removeSuffix(".json") + ".json"
        val resultKey = entry.key + '\u001f' + requestedName
        results[resultKey]?.takeIf { it.sourceHash == sourceHash }?.let { return it.merged }
        val file = cache.resolve(entry.path).toRealPath()
        require(file.startsWith(cache.resolve("patch-cache").toRealPath()) && Files.size(file) == entry.size)
        val data = Files.readAllBytes(file)
        require(digest(data) == entry.hash) { "运行时汉化文件校验失败" }
        val released = data.toString(Charsets.UTF_8)
        val locale = resource.substringAfterLast('/').substringBefore('_').lowercase(java.util.Locale.ROOT)
        val partitionFallback = requestedName != entry.key.substringAfterLast('/')
        val sourcePath = "Localize/${LiveKeywordSources.localized(entry.key, locale)}"
        if (partitionFallback) {
            // Some official season files are retained as partitions while the
            // release consolidates them into the family table. A matching name
            // is insufficient: every source display leaf needs its own ID and
            // an unambiguous match in that exact family, including nested fields.
            val paired = runCatching { TranslationJsonPairer.pair(sourcePath, original, released) }.getOrNull() ?: return null
            if (paired.sourceFields == 0 || paired.matchedFields != paired.sourceFields ||
                paired.records.any { it.stableId == null }) return null
        }
        val proof = runCatching { sourceKeywords.keywords(entry.key, locale, original, released) }
        val backedKeywords = proof.getOrNull() ?: keywords
        var enrichedFields = 0
        val merged = TranslationJsonPairer.merge(sourcePath, original, released, backedKeywords,
            { row, enriched -> enrichedFields++; skillMerges.remember(row, enriched) })
        if (sourceKeywords.status != "not_status_table" && keywordAudits.size < 512 && keywordAudits.add(entry.key)) {
            runCatching { onKeywordAudit(entry.key.substringAfterLast('/'),
                if (proof.isFailure) "source_parse_rejected" else sourceKeywords.status, enrichedFields) }
        }
        val cost = (merged?.length ?: 0) * 2 + 256
        results.remove(resultKey)?.let { bytes -= it.bytes }
        if (cost <= CACHE_BYTES) {
            results[resultKey] = Cached(sourceHash, merged, cost); bytes += cost
            while (bytes > CACHE_BYTES || results.size > 512) {
                val first = results.entries.iterator(); bytes -= first.next().value.bytes; first.remove()
            }
        }
        return merged
    }

    @Synchronized
    fun isFreshSkillMerge(scope: String, currentModelInput: String, released: String, field: String): Boolean =
        skillMerges.contains(scope, currentModelInput, released, field)

    private fun resolve(resource: String): LiveTranslationStore.Entry? {
        val basename = resource.substringAfterLast('/').removeSuffix(".json")
        val locale = when (basename.substringBefore('_')) {
            "EN" -> "en"
            "KR" -> "kr"
            "JP" -> "jp"
            else -> return null
        }
        val table = basename.substringAfter('_', "")
        if (table.isEmpty()) return null
        // The release index uses JP keys. Read the actual language's table and join by record ID.
        val releasedName = "JP_$table"
        val familyName = releasedName.replace(SEASON_PARTITION, "")
        if ('/' !in resource) return uniqueNames[releasedName] ?: uniqueNames[familyName].takeIf { familyName != releasedName }
        val relative = when {
            resource.startsWith("Localize/") -> resource.removePrefix("Localize/")
            "/Localize/" in resource -> resource.substringAfterLast("/Localize/")
            else -> resource
        }
        // The original downloader can read a localization table directly from its
        // verified staging layout before promoting the files into the locale directory.
        // Keep the same language, exact subdirectory and table name in both cases.
        val permanentPrefix = "$locale/"
        val stagingPrefix = "Temp/LocalizeTemp_$locale/LocalizeTemp_$locale/"
        val tablePath = when {
            relative.startsWith(permanentPrefix) -> relative.removePrefix(permanentPrefix)
            relative.startsWith(stagingPrefix) -> relative.removePrefix(stagingPrefix)
            else -> return null
        }
        if (tablePath.isBlank() || tablePath.split('/').any { it.isEmpty() }) return null
        val subdirectory = tablePath.substringBeforeLast('/', "")
        val directory = if (subdirectory.isEmpty()) "jp/" else "jp/$subdirectory/"
        return entries["$directory$releasedName.json"] ?: entries["$directory$familyName.json"].takeIf { familyName != releasedName }
    }

    private fun digest(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).toLowerHex()
    companion object {
        private const val CACHE_BYTES = 4 * 1024 * 1024
        private val SEASON_PARTITION = Regex("-a[0-9]+c[0-9]+p[0-9]+$")
    }
}

/** Ephemeral exact evidence from the current live resource snapshot, never persisted or read from an index. */
internal class FreshSkillMerges(private val capacity: Int = 8192, private val maxBytes: Int = 4 * 1024 * 1024) {
    private data class Key(val scope: String, val raw: String, val field: String)
    private data class Value(val text: String?, val bytes: Int)
    private val results = LinkedHashMap<Key, Value>(16, .75f, true)
    private var bytes = 0

    fun remember(row: TranslationIndexRecord, enriched: String) {
        val scope = row.stableId ?: return
        if (!KeywordModelScope.ownsStatusField(row) ||
            scope.length !in 1..256 || row.source == row.translation ||
            row.source == enriched || row.translation == enriched ||
            row.translation.toByteArray(Charsets.UTF_8).size !in 1..KeywordModelScope.MAX_FRESH_BYTES ||
            enriched.toByteArray(Charsets.UTF_8).size !in 1..KeywordModelScope.MAX_FRESH_BYTES) return
        val key = Key(scope, row.translation, row.field)
        val existing = results[key]
        if (existing?.text == enriched) return
        val text = if (existing == null) enriched else null
        val cost = 224 + 2 * (scope.length + row.translation.length + row.field.length + (text?.length ?: 0))
        if (cost > maxBytes) return
        results[key] = Value(text, cost)
        bytes += cost - (existing?.bytes ?: 0)
        while (results.size > capacity || bytes > maxBytes) {
            val first = results.entries.iterator()
            bytes -= first.next().value.bytes
            first.remove()
        }
    }

    fun contains(scope: String, currentModelInput: String, released: String, field: String = "desc"): Boolean =
        KeywordModelScope.isPairedStatusField(scope, field) &&
            currentModelInput.isNotEmpty() && currentModelInput != released &&
            results[Key(scope, released, field)]?.text == currentModelInput
}
