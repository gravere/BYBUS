package com.example.limbuszhcn.container

import com.example.limbuszhcn.storage.AtomicFiles
import com.example.limbuszhcn.update.toLowerHex

import com.example.limbuszhcn.update.sha256
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Properties
import kotlin.io.path.createDirectories
import kotlin.io.path.isDirectory
import kotlin.io.path.inputStream
import kotlin.io.path.readText
import kotlin.io.path.outputStream
import kotlin.io.path.writeText

internal const val TRANSLATION_COMPILER_REVISION = "full-locales-45"
internal val SOURCE_TEXT_LOCALES = listOf("jp", "en", "kr")

/**
 * 表示一条官方原文显示字段到所选汉化显示字段的结构化配对记录。
 *
 * @property path 译文资源在汉化包内的相对路径。
 * @property id 由对象稳定标识与递归路径组成的诊断上下文。
 * @property field 已通过显示文本白名单的字段名。
 * @property source 容器内官方原文。
 * @property translation 与原文结构对齐的中文译文。
 */
internal data class TranslationIndexRecord(
    val path: String,
    val id: String,
    val field: String,
    val source: String,
    val translation: String,
    val stableId: String? = null,
    val singleCoinDescription: Boolean = false
)

/**
 * 保存三种原文共用规则编译的不可变结果与完整性统计。
 *
 * @property version 汉化包版本。
 * @property archiveSha256 汉化归档的 SHA-256。
 * @property inputSha256 所有有效配对记录的确定性摘要。
 * @property uniqueEntries 无歧义或已满足优势阈值的完整文本映射。
 * @property termEntries 可幂等地嵌入格式化文本的短术语映射。
 * @property sourceRecordCount 参与本次编译的去重源记录数量。
 * @property conflictCount 因译文冲突而未进入完整索引的原文数量。
 * @property dominantEntryCount 通过优势阈值解决冲突的原文数量。
 * @property candidateSourceFileCount 汉化包中候选 JSON 文件数量。
 * @property availableSourceFileCount 单种语言中有效配对文件数的最大值。
 */
internal data class CompiledTranslationIndex(
    val version: String,
    val archiveSha256: String,
    val inputSha256: String,
    val uniqueEntries: Map<String, String>,
    val termEntries: Map<String, String>,
    val sourceRecordCount: Int,
    val conflictCount: Int,
    val dominantEntryCount: Int,
    val candidateSourceFileCount: Int = 0,
    val availableSourceFileCount: Int = 0,
    val contextualEntries: Map<String, String> = emptyMap(),
    // The full-text section can live in the installer's private scratch file.
    // It stays valid through input revalidation and atomic publication only.
    val runs: TranslationRecordRuns? = null
) {
    val uniqueEntryCount: Int get() = runs?.fullCount ?: uniqueEntries.size
}

/**
 * 将各语言原文与所选译文的结构化配对编译为确定性全文和术语索引。
 */
internal class TranslationIndexCompiler(
    private val parallelProofs: Boolean = false,
    private val runs: TranslationRecordRuns? = null
) {
    private val records = mutableListOf<TranslationIndexRecord>()
    // The three locales share the same released wording and record identities.
    // Keep one in-process copy, without using the VM's global intern table.
    private val sharedStrings = HashMap<String, String>()
    private fun shared(text: String) = sharedStrings.getOrPut(text) { text }

    /** 保存一条由下载包配对记录派生的短术语及其来源优先级。 */
    private data class TermCandidate(
        val source: String,
        val translation: String,
        val priority: Int
    )

    /**
     * 添加一条通过字段与编码质量校验的配对记录。
     *
     * @param record 待验证的原文及译文显示记录。
     */
    fun add(record: TranslationIndexRecord) {
        if (
            !TranslationTextPolicy.isDisplayField(record.field) ||
            record.source.isBlank() ||
            record.translation.isBlank() ||
            !TranslationTextPolicy.isUsableDisplayText(record.source) ||
            !TranslationTextPolicy.isUsableDisplayText(record.translation)
        ) {
            return
        }
        // An identity pair is a real context, not just font metadata. Dropping
        // it lets another resource's translation overwrite an approved label.
        // 不维护宿主自定义译名；有效译文原样来自用户已下载并校验的汉化包。
        if (runs != null) {
            runs.add(record)
            // LegacyKeywordMarkup only reads glossary names and paired status fields.
            // It must see these original rows together, before any normalization.
            if (!KeywordModelScope.isPairedStatusField(record.stableId, record.field) &&
                !(record.field == "name" && (record.stableId?.startsWith("@buf:") == true ||
                    record.stableId?.startsWith("@battle-keyword:") == true))) return
        }
        records += record.copy(path = shared(record.path), id = shared(record.id), field = shared(record.field),
            translation = shared(record.translation), stableId = record.stableId?.let(::shared))
    }

    /**
     * 解析冲突、生成幂等术语并计算输入摘要。
     *
     * @param version 汉化包版本。
     * @param archiveSha256 汉化归档 SHA-256。
     * @param candidateSourceFileCount 候选译文 JSON 数量。
     * @param availableSourceFileCount 单种语言中有效配对文件数的最大值。
     * @return 可写入 schema 10 二进制文件的不可变索引。
     */
    fun compile(
        version: String,
        archiveSha256: String,
        candidateSourceFileCount: Int = 0,
        availableSourceFileCount: Int = 0,
        progress: (Int, Int) -> Unit = { _, _ -> }
    ): CompiledTranslationIndex {
        // One milestone per completed pass; callbacks never execute inside the comparator.
        progress(0, 1000)
        // No later step uses the interning table. The strings still belong to their rows.
        if (runs != null) sharedStrings.clear()
        val legacyKeywords = LegacyKeywordMarkup(records)
        // Sorting and glossary lookup never change records. The proof pass
        // reads the same snapshot in input order and owns the suffix cache.
        // Only this thread touches the replacement-rule cache and the index.
        val inspected = java.util.concurrent.atomic.AtomicInteger()
        val pending = if (runs == null && parallelProofs && records.size >= 16_384) {
            java.util.concurrent.FutureTask { proveSkills(legacyKeywords, inspected::set) }.also {
                Thread(it, "bybus-status-links").start()
            }
        } else null
        try {
            return assemble(version, archiveSha256, candidateSourceFileCount, availableSourceFileCount,
                legacyKeywords, pending, inspected, progress)
        } finally {
            pending?.cancel(true)
        }
    }

    private data class Proof(val row: TranslationIndexRecord, val output: String?, val conserved: Boolean)

    private fun proveSkills(markup: LegacyKeywordMarkup, report: (Int) -> Unit): List<Proof> {
        val result=ArrayList<Proof>()
        records.forEachIndexed { index,row ->
            if (index % 1024 == 0) {
                if (Thread.currentThread().isInterrupted) throw java.util.concurrent.CancellationException()
                report(index)
            }
            if (KeywordModelScope.isPairedStatusField(row.stableId, row.field)) {
                // Keep unproved candidates in the consensus check.
                val conserved = markup.conservedPair(row)
                result.add(Proof(row, conserved ?: LegacySkillKeywordProof.restore(row), conserved != null))
            }
        }
        return result
    }

    private fun assemble(
        version: String, archiveSha256: String, candidateSourceFileCount: Int, availableSourceFileCount: Int,
        legacyKeywords: LegacyKeywordMarkup, pendingProofs: java.util.concurrent.FutureTask<List<Proof>>?,
        inspected: java.util.concurrent.atomic.AtomicInteger,
        progress: (Int, Int) -> Unit
    ): CompiledTranslationIndex {
        fun pass(n: Int) = progress(n * 100, 1000)
        pass(1)
        val order = compareBy(
            TranslationIndexRecord::source, TranslationIndexRecord::translation,
            TranslationIndexRecord::path, TranslationIndexRecord::id,
            TranslationIndexRecord::field, { it.stableId.orEmpty() }
        )
        fun prepare(rows: ArrayList<TranslationIndexRecord>) {
            for (i in rows.indices) rows[i] = legacyKeywords.restore(rows[i])
            rows.sortWith(order)
            var kept = 0
            for (i in rows.indices) if (kept == 0 || rows[i] != rows[kept - 1]) rows[kept++] = rows[i]
            rows.subList(kept, rows.size).clear()
        }
        val sorted = if (runs == null) ArrayList(records).also(::prepare) else null

        // Both storage modes feed the same voting, context and digest code. A source
        // group is never split, even when identical text spans multiple run files.
        fun eachSource(start: Int, end: Int, action: (List<TranslationIndexRecord>) -> Unit) {
            var shown = start
            fun advance(done: Int, total: Int) {
                val at = start + ((end - start).toLong() * done / total).toInt()
                if (at in (shown + 1) until end) {
                    shown = at
                    progress(at, 1000)
                }
            }
            if (runs != null) {
                runs.visit(::advance) { group ->
                    prepare(group)
                    action(group)
                }
            } else {
                val rows = checkNotNull(sorted)
                var first = 0
                while (first < rows.size) {
                    var next = first + 1
                    while (next < rows.size && rows[next].source == rows[first].source) next++
                    action(rows.subList(first, next))
                    if (next / 4096 != first / 4096) advance(next, rows.size)
                    first = next
                }
            }
            progress(end, 1000)
        }
        val digest = MessageDigest.getInstance("SHA-256")
        // Same length-prefixed SHA-256 stream, without millions of single-byte
        // calls into the Android crypto provider.
        val sink = java.io.DataOutputStream(java.io.BufferedOutputStream(object: java.io.OutputStream() {
            override fun write(b:Int) = digest.update(b.toByte())
            override fun write(b:ByteArray, off:Int, len:Int) = digest.update(b,off,len)
        }, 32*1024))
        fun updateDigest(value: String) {
            val bytes = value.toByteArray(Charsets.UTF_8)
            sink.writeInt(bytes.size)
            sink.write(bytes)
        }
        updateDigest(TRANSLATION_COMPILER_REVISION)
        val skillSummaries = ArrayList<TranslationIndexRecord>()
        val translatedOutputs = hashSetOf<String>()
        val termCandidates = ArrayList<TermCandidate>()
        val namedFields = setOf("name", "shortName", "abName", "title")
        val priorities = HashMap<String, Int>()
        var recordCount = 0
        fun collect(record: TranslationIndexRecord) {
            updateDigest(record.path); updateDigest(record.id); updateDigest(record.field)
            updateDigest(record.source); updateDigest(record.translation)
            updateDigest(record.stableId.orEmpty()); updateDigest(record.singleCoinDescription.toString())
            if (record.source != record.translation) recordCount++
            if (KeywordModelScope.isSkillCoinSummary(record.stableId, record.field)) {
                skillSummaries.add(record)
                return
            }
            if (record.source == record.translation) return
            translatedOutputs += record.translation
            val priority = priorities.getOrPut(record.path) { termSourcePriority(record.path) }
            // A short UI value is not a glossary entry. For example, a mode's
            // rating "最高" must not rewrite "体力最高" inside another sentence.
            // Named entities and explicit keyword tables can supply embedded
            // terms; other UI labels remain complete, identified translations.
            val namedEntity = record.field in namedFields
            if (TranslationTextPolicy.isTermField(record.field) && (namedEntity || priority >= 2)) {
                normalizedTerms(record.source, record.translation, phrases = true).forEach { (source, translation) ->
                    termCandidates += TermCandidate(source, translation, priority)
                }
            }
            if (TranslationTextPolicy.isStructuredDescriptionField(record.field)) {
                normalizedLeadingClauseTerms(record.source, record.translation)
                    .forEach { (source, translation) ->
                        // A clause can include grammatical context (e.g. 与罗生蝶).
                        // It is not the glossary's formal standalone name.
                        termCandidates += TermCandidate(source, translation, 0)
                    }
            }
        }
        eachSource(100, 400) { group -> group.forEach(::collect) }
        sink.flush()

        // A leading clause has priority zero. Keep it provisionally until we see
        // whether the release also contains a full source with this spelling.
        val terms = linkedMapOf<String, String>()
        val canonical = linkedSetOf<String>()
        val clauses = hashSetOf<String>()
        termCandidates.sortBy { it.source }
        var start = 0
        while (start < termCandidates.size) {
            val source = termCandidates[start].source
            var end = start + 1
            while (end < termCandidates.size && termCandidates[end].source == source) end++
            val group = termCandidates.subList(start, end)
            val highest = group.maxOf(TermCandidate::priority)
            val votes = group.asSequence().filter { it.priority == highest }
                .groupingBy(TermCandidate::translation).eachCount()
            resolveTranslation(votes)?.let { translation ->
                terms[source] = translation
                when (highest) {
                    CANONICAL_GLOSSARY_PRIORITY -> canonical.add(source)
                    0 -> clauses.add(source)
                }
            }
            start = end
        }
        termCandidates.clear()
        pass(5)
        val unique = linkedMapOf<String, String>()
        val contextual = linkedMapOf<String, String>()
        fun full(source: String, translation: String) {
            if (runs == null) unique[source] = translation else runs.appendFull(source, translation)
        }
        var conflicts = 0
        var dominantEntries = 0
        eachSource(500, 700) { group ->
            // A coin summary belongs exclusively to its exact model, never a global vote.
            val occurrences = if (group.any { KeywordModelScope.isSkillCoinSummary(it.stableId, it.field) })
                group.filterNot { KeywordModelScope.isSkillCoinSummary(it.stableId, it.field) } else group
            if (occurrences.isEmpty()) return@eachSource
            val source = occurrences.first().source
            val only = occurrences.first().translation
            val ambiguous = only != occurrences.last().translation
            val unchanged = occurrences.any { it.source == it.translation }
            val resolved = when {
                unchanged -> source
                !ambiguous -> only
                else -> resolveTranslation(occurrences.groupingBy(TranslationIndexRecord::translation).eachCount())
            }
            if (resolved == null) conflicts++
            val numeric = isNumericLiteral(source)
            val original = resolved?.takeIf {
                !numeric && (it != source || ambiguous || source.isApprovedHanLabel())
            }
            if (original != null && ambiguous && !unchanged) dominantEntries++
            // Full names take precedence over derived clauses. Only the canonical
            // dictionary may override a different, already resolved full spelling.
            if (unchanged || source in clauses) {
                terms.remove(source)
                canonical.remove(source)
            } else if (original != null && source !in canonical && terms[source] != original) {
                terms.remove(source)
            }
            val global = if (source in canonical) terms.getValue(source) else original
            if (original != null) {
                full(source, checkNotNull(global))
                canonical.remove(source)
            }
            if (ambiguous || numeric || source in translatedOutputs ||
                (global != null && occurrences.any { global != it.translation })) {
                occurrences.flatMap { record ->
                    // Retain the older unambiguous line-ID fallback when the
                    // runtime cannot acquire a complete scenario identity.
                    val story = record.stableId?.let { STORY_CONTEXT.matchEntire(it)?.groupValues }
                    listOfNotNull(record.stableId, story?.get(1), story?.get(2)?.takeIf(String::isNotEmpty)).distinct().mapNotNull { id ->
                        contextKey(id, record.field, source)?.let { it to record.translation }
                    }
                }.groupBy({ it.first }, { it.second }).toSortedMap().forEach { (key, targets) ->
                    val distinct = targets.distinct()
                    (distinct.singleOrNull() ?: source.takeIf { it in distinct })
                        ?.let { contextual[key] = it }
                }
            }
        }
        // A LinkedHashMap would append canonical-only entries after full names.
        // Preserve that order in the streamed file too.
        canonical.forEach { full(it, terms.getValue(it)) }
        runs?.finishFull()
        translatedOutputs.clear()
        skillSummaries.groupBy { row -> contextKey(row.stableId!!, row.field, row.source) }
            .forEach { (key, rows) ->
                val target = rows.map { it.translation }.distinct().singleOrNull()
                if (key != null && target != null) contextual[key] = target
            }
        // Scope synthesized syntax to the exact paired field. Plain lines may
        // recur in unrelated skills, so never feed this output to unique/terms.
        var previous = 0
        fun report(count: Int) {
            val step=(100L * count / records.size.coerceAtLeast(1)).toInt()
            if (step > previous) {
                previous=step
                progress(700+step,1000)
            }
        }
        val skillProofs = if (pendingProofs == null) proveSkills(legacyKeywords,::report) else {
            try {
                // Only the calling thread owns the progress observer.
                while (!pendingProofs.isDone) {
                    try {
                        pendingProofs.get(350, java.util.concurrent.TimeUnit.MILLISECONDS)
                    } catch (_: java.util.concurrent.TimeoutException) {
                        report(inspected.get())
                    }
                }
                pendingProofs.get()
            } catch (e: java.util.concurrent.ExecutionException) {
                throw e.cause ?: e
            }
        }
        pass(8)
        val pairedStatusOutputs = mutableMapOf<String, MutableSet<String>>()
        skillProofs.groupBy { (row,_) -> row.stableId?.let { contextKey(it,row.field,row.source) } }
            .forEach { (key, proofs) ->
                val output = proofs.map { it.output }.distinct().singleOrNull()
                if (key != null && output != null) {
                    contextual[LegacySkillKeywordProof.INDEX_PROOF_PREFIX + key] = output
                    // If the live loader sees the exact current original,
                    // bind this indexed result to the *current* raw model
                    // bytes; no global lookup or old cache can substitute.
                    val raw = proofs.map { it.row.translation }.distinct().singleOrNull()
                    if (raw != null && raw != output && proofs.all { it.conserved }) {
                        contextual["@status-pair-raw:" + key] = raw
                        val row = proofs.first().row
                        contextKey(row.stableId, row.field, output)?.let {
                            pairedStatusOutputs.getOrPut(it) { mutableSetOf() }.add(raw)
                        }
                    }
                }
            }
        pairedStatusOutputs.forEach { (key, rawTexts) ->
            rawTexts.singleOrNull()?.let { contextual["@status-pair-output:" + key] = it }
        }
        // Some typed display models receive the exact released wording after
        // an earlier translation. This is not a global Chinese substitution.
        skillProofs.groupBy { (row,_) -> row.stableId?.let { contextKey(it,row.field,row.translation) } }
            .forEach { (key, proofs) ->
                val paired = proofs.mapNotNull { it.output }.distinct().singleOrNull()
                if (key != null && paired != null && proofs.all { (row,_) ->
                    LegacySkillKeywordProof.liveWitness(row) == paired &&
                        !LegacySkillKeywordProof.contradictsCachedWitness(row,paired)
                }) contextual[LegacySkillKeywordProof.CACHED_PROOF_PREFIX + key] = paired
            }
        pass(9)
        pass(10)
        return CompiledTranslationIndex(
            version = version,
            archiveSha256 = archiveSha256,
            inputSha256 = digest.digest().toHex(),
            uniqueEntries = unique,
            termEntries = terms,
            // Keep the readiness metric comparable with existing generations.
            sourceRecordCount = recordCount,
            conflictCount = conflicts,
            dominantEntryCount = dominantEntries,
            candidateSourceFileCount = candidateSourceFileCount,
            availableSourceFileCount = availableSourceFileCount,
            contextualEntries = contextual,
            runs = runs
        )
    }

    private fun resolveTranslation(counts: Map<String, Int>): String? {
        if (counts.size == 1) return counts.keys.single()
        val ranked = counts.entries.sortedByDescending(Map.Entry<String, Int>::value)
        val winner = ranked.first()
        val runnerUp = ranked.getOrNull(1)?.value ?: 0
        val total = counts.values.sum()
        return winner.key.takeIf {
            winner.value >= 3 && winner.value * 5 >= total * 4 && winner.value >= runnerUp * 3
        }
    }

    private fun String.isApprovedHanLabel(): Boolean =
        any { it in '\u3400'..'\u9FFF' } &&
            none { it in '\u3040'..'\u30FF' || it in '\uFF66'..'\uFF9F' }

    private fun termSourcePriority(path: String): Int {
        val fileName = sourceTableName(path.replace('\\', '/')).lowercase(java.util.Locale.ROOT)
        return when {
            fileName.startsWith("bufs") || fileName.startsWith("battlekeywords") ->
                CANONICAL_GLOSSARY_PRIORITY
            "keyword" in fileName -> 2
            else -> 1
        }
    }

    private fun normalizedTerms(source: String, translation: String, phrases: Boolean): Set<Pair<String, String>> {
        return buildSet {
            candidateTerm(source, translation, phrases)?.let(::add)
            candidateTerm(
                stripDecorativeTags(source),
                stripDecorativeTags(translation), phrases
            )?.let(::add)
            val sourceBracketTerms = SQUARE_BRACKET_CONTENT.findAll(source)
                .map { match -> match.groupValues[1] }
                .filterNot(CONTROL_ID::matches)
                .toList()
            val translationBracketTerms = SQUARE_BRACKET_CONTENT.findAll(translation)
                .map { match -> match.groupValues[1] }
                .filterNot(CONTROL_ID::matches)
                .toList()
            if (sourceBracketTerms.size == 1 && translationBracketTerms.size == 1) {
                // Formatter keys are not words. Multiple visible labels can also
                // be reordered, so their positions cannot establish term identity.
                candidateTerm(sourceBracketTerms.single(), translationBracketTerms.single(), phrases = true)?.let(::add)
            }
        }
    }

    private fun normalizedLeadingClauseTerms(
        source: String,
        translation: String
    ): Set<Pair<String, String>> {
        val sourceLines = stripDecorativeTags(source).lines()
        val translationLines = stripDecorativeTags(translation).lines()
        if (sourceLines.size != translationLines.size) return emptySet()
        return buildSet {
            sourceLines.zip(translationLines).forEach { (sourceLine, translationLine) ->
                // 技能说明通常以“条件，效果”逐行对齐。只取第一个标点前的条件，
                // 译名完全来自下载包，供游戏把标签格式化成日文后再次命中。
                val sourceClause = sourceLine.leadingClause()
                val translationClause = translationLine.leadingClause()
                if (sourceClause != null && translationClause != null) {
                    candidateTerm(sourceClause, translationClause, phrases = true)?.let(::add)
                }
            }
        }
    }

    private fun candidateTerm(
        sourceValue: String,
        translationValue: String,
        phrases: Boolean = false
    ): Pair<String, String>? {
        if (CONTROL_TOKEN.containsMatchIn(sourceValue) || CONTROL_TOKEN.containsMatchIn(translationValue)) return null
        val normalizedSource = sourceValue.trim().stripPairedBrackets()
        val normalizedTranslation = translationValue.trim().stripPairedBrackets()
        return (normalizedSource to normalizedTranslation).takeIf {
            !isNumericLiteral(normalizedSource) && normalizedSource.isTermLike(minimumCodePoints = 2, phrases = phrases) &&
                normalizedTranslation.isTermLike(minimumCodePoints = 1) &&
                normalizedSource != normalizedTranslation
        }
    }

    private fun String.leadingClause(): String? {
        val normalized = replace(LEADING_BULLET, "").trim()
        val delimiter = normalized.indexOfFirst { character -> character in CLAUSE_DELIMITERS }
        if (delimiter !in 2..32) return null
        return normalized.substring(0, delimiter)
    }

    private fun isNumericLiteral(value: String): Boolean {
        val text = stripDecorativeTags(value).filterNot(Char::isWhitespace)
        // Unknown progress is numeric UI data too. Keep translated unknown names
        // in their identified record instead of turning ?? into a global term.
        return text.length in 1..64 && text.any { it in '0'..'9' || it == '?' } &&
            text.all { it in '0'..'9' || it in "+-.,:/%()?" }
    }

    private fun String.stripPairedBrackets(): String =
        if (length >= 3 && first() == '[' && last() == ']') {
            substring(1, length - 1)
        } else {
            this
        }

    private fun String.isTermLike(minimumCodePoints: Int, phrases: Boolean = false): Boolean {
        val codePoints = codePointCount(0, length)
        if (phrases && ' ' in this) {
            // Names and bracketed conditions may contain spaces in English or Korean.
            // Preserve the exact spelling; never derive a term from a sentence or format string.
            return codePoints in minimumCodePoints..64 && split(' ').size in 2..8 &&
                all { it.isLetterOrDigit() || it in " '-_." } && lastOrNull() != '.'
        }
        return codePoints in minimumCodePoints..16 && none {
            it.isWhitespace() || it == '<' || it == '>' || it == '{' || it == '}' || it == '%'
        }
    }

    companion object {
        private val STORY_CONTEXT = Regex("^(@story:[A-Za-z0-9_-]{1,96})(?:/dialog:([0-9]{1,18}))?$")
        fun contextKey(id: String?, field: String, source: String): String? =
            id?.takeIf { it.isNotBlank() && it.length <= 256 && it.none { char -> char.code < 32 } }
                ?.let { "$it\u001f$field\u001f$source" }
        // Angle-bracket dialogue is visible prose. Strip only known decoration;
        // literal blocks, font/sprite controls and unknown tags stay opaque to
        // derived terms instead of creating a different standalone phrase.
        private fun stripDecorativeTags(value: String): String =
            if ('<' !in value || NO_PARSE.containsMatchIn(value)) value else DECORATION_TAG.replace(value, "")
        private val NO_PARSE = Regex("</?noparse\\s*>", RegexOption.IGNORE_CASE)
        private val DECORATION_TAG = Regex(
            "</?(?:b|i|u|s|color|alpha|size|line-height|cspace|mspace|voffset|mark|smallcaps|uppercase|lowercase|allcaps)(?:=[^<>\\r\\n]{1,100})?>|<#[0-9a-f]{6}(?:[0-9a-f]{2})?>",
            RegexOption.IGNORE_CASE
        )
        private val SQUARE_BRACKET_CONTENT = Regex("\\[([^\\[\\]]+)]")
        private val CONTROL_ID = Regex("[A-Za-z_][A-Za-z0-9_.:-]*")
        private val CONTROL_TOKEN = Regex("\\[[A-Za-z_][A-Za-z0-9_.:-]*]")
        private val LEADING_BULLET = Regex("^\\s*[-·•]\\s*")
        private val CLAUSE_DELIMITERS = setOf('、', '，', ',', '：', ':')
        private const val CANONICAL_GLOSSARY_PRIORITY = 3
    }
}

/**
 * 以不可变版本目录和原子指针发布运行时翻译索引。
 *
 * @param root 宿主私有的 `translation-index` 根目录。
 */
internal class TranslationIndexStore(private val root: Path) {
    /**
     * 写入或复用指定版本索引，并原子切换当前生效指针。
     *
     * @param index 已完成冲突与质量校验的编译结果。
     * @return 当前激活的二进制索引绝对路径。
     */
    fun activate(index: CompiledTranslationIndex, bootstrap: Boolean = false,
                 progress: (Int, Int) -> Unit = { _, _ -> }): Path {
        val versions = root.resolve("versions")
        versions.createDirectories()
        val directoryName =
            "${if (bootstrap) "bootstrap-" else ""}${index.version.safePathSegment()}-s$INDEX_SCHEMA-${index.inputSha256.take(12)}"
        val versionDirectory = versions.resolve(directoryName)
        if (validatedManifest(versionDirectory) == null) {
            val staging = versions.resolve(".$directoryName.staging-${System.nanoTime()}")
            staging.createDirectories()
            writeIndex(staging.resolve(INDEX_FILE), index, progress)
            writeManifest(staging.resolve(MANIFEST_FILE), index, bootstrap)
            if (versionDirectory.isDirectory()) {
                // Repair only an invalid generation; never overwrite a validated active index.
                moveAtomically(staging.resolve(INDEX_FILE), versionDirectory.resolve(INDEX_FILE), true)
                moveAtomically(staging.resolve(MANIFEST_FILE), versionDirectory.resolve(MANIFEST_FILE), true)
                Files.delete(staging)
            } else {
                moveAtomically(staging, versionDirectory)
            }
        }
        val indexFile = versionDirectory.resolve(INDEX_FILE).toAbsolutePath().normalize()
        require(Files.isRegularFile(indexFile)) { "Translation index is missing: $indexFile" }
        root.createDirectories()
        val pointerName = if (bootstrap) BOOTSTRAP_POINTER else ACTIVE_POINTER
        val current = if (bootstrap) null else validPointer(root.resolve(ACTIVE_POINTER), allowPreviousSchema = true)
        if (current != null && current != indexFile) {
            val previous = root.resolve(".previous-index.tmp")
            previous.writeText(current.toString() + "\n", Charsets.UTF_8)
            moveAtomically(previous, root.resolve("previous-index.path"), replaceExisting = true)
        }
        val pointerTemp = root.resolve(".$pointerName.tmp-${System.nanoTime()}")
        pointerTemp.writeText(indexFile.toString().replace('\\', '/') + "\n", Charsets.UTF_8)
        moveAtomically(pointerTemp, root.resolve(pointerName), replaceExisting = true)
        return indexFile
    }

    /**
     * 仅移除当前索引指针，保留不可变版本目录以便回退。
     *
     * @return 指针存在且已删除时返回 `true`。
     */
    fun deactivate(): Boolean {
        clearBootstrap()
        Files.deleteIfExists(root.resolve(RUNTIME_POINTER))
        return Files.deleteIfExists(root.resolve(ACTIVE_POINTER))
    }

    fun clearBootstrap() { Files.deleteIfExists(root.resolve(BOOTSTRAP_POINTER)) }

    fun bootstrapManifest(): Properties? = validPointer(root.resolve(BOOTSTRAP_POINTER))
        ?.let { validatedManifest(it.parent) }

    /** Full and startup-only readiness remain separate; native code receives one verified pointer. */
    fun selectRuntimeIndex(): String {
        val full = validPointer(root.resolve(ACTIVE_POINTER))
        val bootstrap = if (full == null) validPointer(root.resolve(BOOTSTRAP_POINTER)) else null
        val selected = full ?: bootstrap
        if (selected == null) {
            Files.deleteIfExists(root.resolve(RUNTIME_POINTER))
            return "none"
        }
        val temp = root.resolve(".$RUNTIME_POINTER.tmp")
        temp.writeText(selected.toString().replace('\\', '/') + "\n", Charsets.UTF_8)
        moveAtomically(temp, root.resolve(RUNTIME_POINTER), replaceExisting = true)
        return if (full != null) "full" else "startup"
    }

    /** Only report a persistent index as usable after checking its location and SHA-256. */
    fun activeManifest(hash:(Path)->String={it.sha256()}): Properties? = runCatching {
        val pointer = root.resolve(ACTIVE_POINTER)
        if (!Files.isRegularFile(pointer)) return null
        val indexFile = Paths.get(pointer.readText(Charsets.UTF_8).trim()).toAbsolutePath().normalize()
        val versions = root.resolve("versions").toAbsolutePath().normalize()
        if (!indexFile.startsWith(versions) || indexFile.fileName.toString() != INDEX_FILE) return null
        validatedManifest(indexFile.parent,hash=hash)?.takeIf { it.getProperty("indexKind", "full") == "full" }
    }.getOrNull()

    private fun validPointer(pointer: Path, allowPreviousSchema: Boolean = false): Path? = runCatching {
        val file = Paths.get(pointer.readText().trim()).toAbsolutePath().normalize()
        val versions = root.resolve("versions").toAbsolutePath().normalize()
        val expectedKind = if (pointer.fileName.toString() == BOOTSTRAP_POINTER) "startup" else "full"
        file.takeIf { it.startsWith(versions) && it.fileName.toString() == INDEX_FILE &&
            validatedManifest(it.parent, allowPreviousSchema)?.getProperty("indexKind", "full") == expectedKind }
    }.getOrNull()

    fun pruneAndRetainedVersions(): Set<String> {
        val keep = listOfNotNull(validPointer(root.resolve(ACTIVE_POINTER), true),
            validPointer(root.resolve(BOOTSTRAP_POINTER)),
            validPointer(root.resolve("previous-index.path"), true))
        val directories = keep.map { it.parent }.toSet()
        val versions = root.resolve("versions").toAbsolutePath().normalize()
        if (Files.isDirectory(versions)) Files.list(versions).use { paths ->
            paths.filter { Files.isDirectory(it) && it !in directories }.forEach { AtomicFiles.deleteOwnedTree(versions, it) }
        }
        return keep.mapNotNull { validatedManifest(it.parent, true)?.getProperty("version") }.toSet()
    }

    private fun validatedManifest(directory: Path, allowPreviousSchema: Boolean = false, hash:(Path)->String={it.sha256()}): Properties? = runCatching {
        val indexFile = directory.resolve(INDEX_FILE)
        val manifest = directory.resolve(MANIFEST_FILE)
        if (!Files.isRegularFile(indexFile) || !Files.isRegularFile(manifest) || Files.size(manifest) > 16 * 1024) return null
        val properties = Properties().apply { manifest.inputStream().use(::load) }
        val schema = properties.getProperty("schema")?.toIntOrNull()
        if ((schema != INDEX_SCHEMA && !(allowPreviousSchema && schema == INDEX_SCHEMA - 1)) ||
            properties.getProperty("indexSha256") != hash(indexFile)) return null
        if (properties.getProperty("version").isNullOrBlank()) return null
        if (schema == INDEX_SCHEMA) {
            // A valid binary digest alone does not make the metadata safe to reuse.
            // Reject the whole generation so activate() repairs it from verified inputs.
            if (properties.getProperty("indexKind") !in setOf("full", "startup") ||
                properties.getProperty("inputSha256").isNullOrBlank() ||
                properties.getProperty("archiveSha256").isNullOrBlank()) return null
            val counts = COUNT_KEYS.associateWith { key ->
                properties.getProperty(key)?.toIntOrNull()?.takeIf { it >= 0 } ?: return null
            }
            if (counts.getValue("availableSourceFileCount") > counts.getValue("candidateSourceFileCount")) return null
        }
        properties
    }.getOrNull()

    private fun writeIndex(
        path: Path,
        index: CompiledTranslationIndex,
        progress: (Int, Int) -> Unit
    ) {
        DataOutputStream(BufferedOutputStream(path.outputStream(),128*1024)).use { output ->
            output.write(INDEX_MAGIC)
            output.writeInt(INDEX_SCHEMA)
            val terms = index.termEntries
            val contextual = index.contextualEntries
            output.writeInt(index.uniqueEntryCount)
            output.writeInt(terms.size)
            output.writeInt(contextual.size)
            val total = index.uniqueEntryCount + terms.size + contextual.size
            var done = 0
            progress(0, total)
            index.runs?.let {
                it.copyFull(output)
                done += it.fullCount
                progress(done, total)
            }
            for (group in listOf(index.uniqueEntries, terms, contextual)) group.forEach { (key, translation) ->
                output.writeSizedUtf8(key)
                output.writeSizedUtf8(translation)
                if (++done % 4096 == 0) progress(done, total)
            }
            output.flush()
            progress(done, total)
        }
    }

    private fun writeManifest(path: Path, index: CompiledTranslationIndex, bootstrap: Boolean) {
        val properties = Properties().apply {
            setProperty("indexKind", if (bootstrap) "startup" else "full")
            setProperty("schema", INDEX_SCHEMA.toString())
            setProperty("version", index.version)
            setProperty("archiveSha256", index.archiveSha256)
            setProperty("indexSha256", path.parent.resolve(INDEX_FILE).sha256())
            setProperty("inputSha256", index.inputSha256)
            setProperty("uniqueEntryCount", index.uniqueEntryCount.toString())
            setProperty("termEntryCount", index.termEntries.size.toString())
            setProperty("contextualEntryCount", index.contextualEntries.size.toString())
            setProperty("sourceRecordCount", index.sourceRecordCount.toString())
            setProperty("conflictCount", index.conflictCount.toString())
            setProperty("dominantEntryCount", index.dominantEntryCount.toString())
            setProperty("candidateSourceFileCount", index.candidateSourceFileCount.toString())
            setProperty("availableSourceFileCount", index.availableSourceFileCount.toString())
        }
        path.outputStream().use { properties.store(it, "Limbus translation index") }
    }

    private fun moveAtomically(source: Path, target: Path, replaceExisting: Boolean = false) {
        val options = mutableListOf(StandardCopyOption.ATOMIC_MOVE)
        if (replaceExisting) options += StandardCopyOption.REPLACE_EXISTING
        try {
            Files.move(source, target, *options.toTypedArray())
        } catch (_: AtomicMoveNotSupportedException) {
            val fallback = if (replaceExisting) {
                arrayOf(StandardCopyOption.REPLACE_EXISTING)
            } else {
                emptyArray()
            }
            Files.move(source, target, *fallback)
        }
    }

    private fun String.safePathSegment(): String {
        val safe = map { character ->
            if (character.isLetterOrDigit() || character == '.' || character == '-' || character == '_') {
                character
            } else {
                '_'
            }
        }.joinToString("")
        return safe.ifBlank { "unknown" }
    }

    companion object {
        const val ACTIVE_POINTER = "active-index.path"
        const val BOOTSTRAP_POINTER = "bootstrap-index.path"
        const val RUNTIME_POINTER = "runtime-index.path"
        const val INDEX_FILE = "index.bin"
        private const val MANIFEST_FILE = "manifest.properties"
        // 稀疏上下文只保存同文异译；完整原文必须参与键，绝不按裸 id 替换。
        private const val INDEX_SCHEMA = 11
        private val COUNT_KEYS = listOf("uniqueEntryCount", "termEntryCount", "contextualEntryCount",
            "sourceRecordCount", "conflictCount", "dominantEntryCount", "candidateSourceFileCount", "availableSourceFileCount")
        private val INDEX_MAGIC = byteArrayOf('L'.code.toByte(), 'Z'.code.toByte(), 'T'.code.toByte(), 'I'.code.toByte(), '1'.code.toByte(), 0)
    }
}

private fun ByteArray.toHex(): String =
    toLowerHex()

internal fun DataOutputStream.writeSizedUtf8(value: String) {
    val bytes = value.toByteArray(Charsets.UTF_8)
    writeInt(bytes.size)
    write(bytes)
}
