package com.example.limbuszhcn.container

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.IdentityHashMap

private typealias SkillMergeEvidence = (TranslationIndexRecord, String) -> Unit
private typealias DisplayEdit = (LegacyKeywordMarkup?, SkillMergeEvidence?) -> Unit

/** Pure pairing policy: no filesystem, Android lifecycle or activation side effects. */
internal object TranslationJsonPairer {
    data class Result(val records: List<TranslationIndexRecord>, val sourceFields: Int, val matchedFields: Int) {
        val sufficientlyPaired: Boolean get() = sourceFields == 0 || matchedFields * 100L >= sourceFields * 90L
    }

    fun pair(path: String, originalJson: String, translationJson: String): Result {
        return pairDecoded(path, originalJson, decodeRelease(translationJson))
    }

    internal fun decodeRelease(json: String) = TranslationSnapshot.decode(parse(json))

    // Pairing never applies merge edits. Reuse the decoded release for the three originals.
    internal fun pairDecoded(path: String, originalJson: String, decoded: TranslationSnapshot.Decoded): Result {
        val original = parse(originalJson)
        val translation = decoded.document
        val records = mutableListOf<TranslationIndexRecord>()
        val sourceFields = countFields(original)
        if (sourceFields == 0) {
            require(isExplicitlyEmpty(original) && isExplicitlyEmpty(translation)) { "Unrecognized empty resource" }
        }
        collect(original, translation, path, "$", records, 0, snapshots = TranslationSnapshot.bind(originalJson, original, decoded))
        return Result(records, sourceFields, records.size)
    }

    /** Merge only the display leaves accepted by the exact same identity policy as the index. */
    fun merge(path: String, originalJson: String, translationJson: String, keywords: LegacyKeywordMarkup? = null,
              onEnrichedSkill: ((TranslationIndexRecord, String) -> Unit)? = null): String? {
        val original = parse(originalJson)
        val decoded = TranslationSnapshot.decode(parse(translationJson))
        val translation = decoded.document
        val records = mutableListOf<TranslationIndexRecord>()
        val edits = mutableListOf<DisplayEdit>()
        collect(original, translation, path, "$", records, 0, edits = edits,
            snapshots = TranslationSnapshot.bind(originalJson, original, decoded))
        if (records.none { it.source != it.translation }) return null
        val enriched = mutableListOf<Pair<TranslationIndexRecord, String>>()
        val capture: SkillMergeEvidence? = if (keywords == null || onEnrichedSkill == null) null else {
            val scopes = records.asSequence().filter { row ->
                KeywordModelScope.isPairedStatusField(row.stableId, row.field)
            }.groupingBy { it.stableId to it.field }.eachCount()
            val evidence: SkillMergeEvidence = { row, output ->
                // A repeated scope is not proof that we identified one exact model leaf.
                if (scopes[row.stableId to row.field] == 1 && row.source != row.translation &&
                    output != row.translation && output != row.source) enriched += row to output
            }
            evidence
        }
        edits.forEach { it(keywords, capture) }
        val result = original.toString()
        enriched.forEach { (row, output) -> onEnrichedSkill?.invoke(row, output) }
        return result
    }

    /** Supplement jobs need exact coverage even when a translated name equals the original. */
    class CoveredMerge(val document: Any, private val matched: java.util.IdentityHashMap<Any, MutableSet<String>>) {
        fun contains(parent: Any, field: String) = matched[parent]?.contains(field) == true
    }

    fun mergeWithCoverage(path: String, originalJson: String, translationJson: String): CoveredMerge {
        val original = parse(originalJson)
        val matched = java.util.IdentityHashMap<Any, MutableSet<String>>()
        val edits = mutableListOf<DisplayEdit>()
        val decoded = TranslationSnapshot.decode(parse(translationJson))
        collect(original, decoded.document, path, "$", mutableListOf(), 0, edits = edits,
            onMatched = { parent, field -> matched.getOrPut(parent) { mutableSetOf() }.add(field) },
            snapshots = TranslationSnapshot.bind(originalJson, original, decoded))
        edits.forEach { it(null, null) }
        return CoveredMerge(original, matched)
    }

    fun releasedModelRecords(path: String, json: String) = releasedModelRecords(path,decodeRelease(json))

    fun releasedModelRecords(path: String, decoded: TranslationSnapshot.Decoded): List<TranslationIndexRecord> {
        val root = decoded.document
        val records = mutableListOf<TranslationIndexRecord>()
        // A release also contains manifests with no display fields. Those have
        // no model entries; the stricter source-pairing readiness rule stays in pair().
        collect(root, root, path, "$", records, 0)
        return records
    }

    fun releasedTexts(json: String) = releasedTexts(decodeRelease(json))

    fun releasedTexts(decoded: TranslationSnapshot.Decoded): List<String> {
        // This catalogue proves font ownership, not a source-to-target mapping.
        // A duplicate identity cannot invalidate a complete released Chinese label.
        val texts = mutableListOf<String>()
        fun collectReleased(value: Any?, depth: Int, displayArray: String? = null) {
            require(depth <= 64) { "Resource nesting exceeds limit" }
            when (value) {
                is JSONObject -> value.keys().forEach { field ->
                    val child = value.opt(field)
                    if (child is String) {
                        if (TranslationTextPolicy.isDisplayField(field) && child.isNotBlank() &&
                            TranslationTextPolicy.isUsableDisplayText(child)) texts += child
                    } else collectReleased(child, depth + 1,
                        field.takeIf { it in TranslationTextPolicy.STRING_ARRAY_FIELDS })
                }
                is JSONArray -> (0 until value.length()).forEach {
                    collectReleased(value.opt(it), depth + 1, displayArray)
                }
                is String -> if (displayArray != null && value.isNotBlank() &&
                    TranslationTextPolicy.isUsableDisplayText(value)) texts += value
            }
        }
        collectReleased(decoded.document, 0)
        return texts
    }

    private fun parse(text: String): Any {
        val tokener = JSONTokener(text.removePrefix("\uFEFF"))
        val root = tokener.nextValue()
        require(root is JSONObject || root is JSONArray) { "Resource root must be an object or array" }
        require(tokener.nextClean() == '\u0000') { "Trailing data in resource" }
        return root
    }

    private fun isExplicitlyEmpty(value: Any): Boolean = when (value) {
        is JSONArray -> value.length() == 0
        is JSONObject -> value.optJSONArray("dataList")?.length() == 0
        else -> false
    }

    private fun countFields(value: Any?, depth: Int = 0, displayArray: String? = null): Int {
        require(depth <= 64) { "Resource nesting exceeds limit" }
        return when (value) {
            is JSONObject -> value.keys().asSequence().sumOf { field ->
                val child = value.opt(field)
                if (child is String && child.isNotBlank() && TranslationTextPolicy.isDisplayField(field)) 1
                else countFields(child, depth + 1, field.takeIf { it in TranslationTextPolicy.STRING_ARRAY_FIELDS })
            }
            is JSONArray -> (0 until value.length()).sumOf { countFields(value.opt(it), depth + 1, displayArray) }
            is String -> if (displayArray != null && value.isNotBlank()) 1 else 0
            else -> 0
        }
    }

    private fun collect(original: Any?, translated: Any?, path: String, context: String,
                        records: MutableList<TranslationIndexRecord>, depth: Int,
                        displayArray: String? = null, arrayOwnerId: String? = null,
                        skillContext: String? = null, skillRelation: String? = null,
                        objectScope: String? = null, edits: MutableList<DisplayEdit>? = null,
                        onMatched: ((Any, String) -> Unit)? = null,
                        snapshots: IdentityHashMap<Any, Any>? = null,
                        singleCoinDescription: Boolean = false) {
        require(depth <= 64) { "Resource nesting exceeds limit" }
        when {
            original is JSONObject && translated is JSONObject -> {
                val identity = identity(original)
                if (identity != null && identity != identity(translated)) return
                val objectContext = identity?.let { "$context[$it]" } ?: context
                val directId = listOf("id", "key").firstNotNullOfOrNull { name ->
                    original.opt(name).takeIf { it is String || it is Number }?.toString()
                }
                val skillRoot = skillContext ?: directId?.takeIf { id ->
                    id.isSkillNumber() && original.optJSONArray("levelList") != null &&
                        sourceTableName(path).let {
                            it == "Skills.json" || it.startsWith("Skills_")
                        }
                }?.let { "@skill:$it" }
                val tableScope = objectScope ?: directId?.let { id ->
                    when {
                        id.isSkillNumber() && belongsTo(path, "EGOgift") -> "@ego-gift:$id"
                        id.isSkillNumber() && KeywordModelScope.isPassiveTable(sourceTableName(path)) -> "@passive:$id"
                        id.isSkillNumber() && belongsTo(path, "ActionEvents") -> "@action-event:$id"
                        id.isSkillNumber() && belongsTo(path, "AbnormalityGuides") -> "@abnormality-guide:$id"
                        id.length in 1..96 && id.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in "-_." } &&
                            belongsTo(path, "rpg-loc-dialogue") -> "@rpg-dialogue:$id"
                        else -> null
                    }
                }
                val storyScope = path.takeIf { it.substringBeforeLast('/', "").endsWith("/StoryData") }
                        ?.let(::sourceTableName)?.removeSuffix(".json")
                        ?.takeIf { it.length in 1..96 && it.all { c -> c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "_-" } }
                        ?.let { scene -> "@story:$scene" + (directId?.takeIf { it.isSkillNumber() }?.let { "/dialog:$it" } ?: "") }
                val stableId = skillRoot ?: tableScope ?: storyScope ?: directId?.let { tableIdentity(path, it) }
                original.keys().forEach { field ->
                    val source = original.opt(field)
                    val target = translated.opt(field)
                    if (field == "simpleDesc" && tableScope?.startsWith("@ego-gift:") == true && !tableScope.contains('/')) {
                        if (source is JSONArray && target is JSONArray) {
                            collectGiftAbilities(source, target, path, "$objectContext.$field",
                                records, depth + 1, tableScope, edits, onMatched, snapshots)
                        }
                        return@forEach
                    }
                    val eventOptions = field == "options" && tableScope?.startsWith("@action-event:") == true
                    val guideStories = field == "storyList" && tableScope?.startsWith("@abnormality-guide:") == true
                    val rpgDialogue = field == "texts" && tableScope?.startsWith("@rpg-dialogue:") == true
                    if ((eventOptions || guideStories || rpgDialogue) && tableScope != null && !tableScope.contains('/')) {
                        if (source is JSONArray && target is JSONArray) {
                            collectTableChildren(source, target, path, "$objectContext.$field", records,
                                depth + 1, tableScope, if (guideStories) "level" else if (rpgDialogue) "index" else null, edits, onMatched, snapshots)
                        }
                        return@forEach
                    }
                    if (source is String && target is String && source.isNotBlank() && target.isNotBlank() &&
                        TranslationTextPolicy.isDisplayField(field) &&
                        TranslationTextPolicy.isUsableDisplayText(source) && TranslationTextPolicy.isUsableDisplayText(target)) {
                        // The count-only rail buff has two arguments in all three locales.
                        // Some releases reuse {2} from the three-argument combined form.
                        val display = if (field=="variation2" && stableId=="@buff-ability:GiveBuffOnRoundStartToAllAlly" &&
                            "{0}" in target && "{2}" in target && "{1}" !in target &&
                            (original===translated || ("{1}" in source && "{2}" !in source)))
                            target.replace("{2}", "{1}") else target
                        val record = TranslationIndexRecord(path, objectContext, field, source, display, stableId, singleCoinDescription)
                        records += record
                        edits?.add { keywords, onEnrichedSkill ->
                            val output = keywords?.restoreLive(record) ?: display
                            original.put(field, output)
                            if (output != display) onEnrichedSkill?.invoke(record, output)
                        }
                        onMatched?.invoke(original, field)
                    } else if (source is JSONObject || source is JSONArray) {
                        collect(source, target, path, "$objectContext.$field", records, depth + 1,
                            field.takeIf { it in TranslationTextPolicy.STRING_ARRAY_FIELDS }, stableId,
                            skillRoot.takeIf { field.lowercase() in SKILL_CHILD_FIELDS }, field.lowercase(), edits = edits, onMatched = onMatched, snapshots = snapshots)
                    }
                }
            }
            original is JSONArray && translated is JSONArray -> {
                if (displayArray != null) {
                    if (original.length() != translated.length() ||
                        (0 until original.length()).any { original.opt(it) !is String } ||
                        (0 until translated.length()).any { translated.opt(it) !is String }) return
                    for (index in 0 until original.length()) {
                        val source = original.getString(index)
                        val target = translated.getString(index)
                        if (source.isNotBlank() && target.isNotBlank() &&
                            TranslationTextPolicy.isUsableDisplayText(source) &&
                            TranslationTextPolicy.isUsableDisplayText(target)) {
                            records += TranslationIndexRecord(path, "$context[$index]", displayArray,
                                source, target, arrayOwnerId)
                            edits?.add { _, _ -> original.put(index, target) }
                            onMatched?.invoke(original, index.toString())
                        }
                    }
                    return
                }
                fun identities(array: JSONArray) = (0 until array.length()).mapNotNull { index ->
                    array.optJSONObject(index)?.let { item -> identity(item)?.let { it to item } }
                }.groupBy({ it.first }, { it.second })
                val sources = identities(original)
                val targets = identities(translated)
                val story = path.substringBeforeLast('/', "").endsWith("/StoryData")
                // Only an ambiguous row needs the surrounding speaker/ID sequence.
                // Use the game and release documents, never the playback position.
                val storyMatches by lazy(LazyThreadSafetyMode.NONE) {
                    anchoredStoryRows(original, translated)
                }
                for (index in 0 until original.length()) {
                    val source = original.opt(index)
                    val key = (source as? JSONObject)?.let(::identity)
                    val target = if (original === translated) source else snapshots?.get(source) ?: if (key != null) {
                        val sourceGroup = sources[key].orEmpty()
                        val targetGroup = targets[key].orEmpty()
                        if (sourceGroup.size == 1 && targetGroup.size == 1) targetGroup.single()
                        else {
                            val metadata = duplicateIdentity(source as JSONObject, story)
                            val byShape = if (metadata != null && sourceGroup.count { duplicateIdentity(it, story) == metadata } == 1)
                                targetGroup.singleOrNull { duplicateIdentity(it, story) == metadata }
                            else null
                            byShape ?: if (story) storyMatches[source] else null
                        }
                    } else if (original.length() == translated.length()) {
                        translated.opt(index).takeUnless { it is JSONObject && identity(it) != null }
                    } else null
                    val nestedSkill = skillContext?.let { parent ->
                        when (skillRelation) {
                            "levellist" -> (source as? JSONObject)?.opt("level")?.toString()
                                ?.takeIf { it.isSkillNumber() }?.let { "$parent/level:$it" }
                            "coinlist" -> "$parent/coin:$index"
                            "coindescs" -> "$parent/text:$index"
                            else -> null
                        }
                    }?.takeIf { it.length <= 256 }
                    collect(source, target, path, "$context[$index]", records, depth + 1,
                        skillContext = nestedSkill, edits = edits, onMatched = onMatched, snapshots = snapshots,
                        singleCoinDescription = nestedSkill != null && skillRelation == "coindescs" &&
                            original.length() == 1 && translated.length() == 1)
                }
            }
        }
    }

    private fun collectGiftAbilities(original: JSONArray, translated: JSONArray, path: String,
                                     context: String, records: MutableList<TranslationIndexRecord>,
                                     depth: Int, parent: String, edits: MutableList<DisplayEdit>?,
                                     onMatched: ((Any, String) -> Unit)?, snapshots: IdentityHashMap<Any, Any>?) {
        fun groups(array: JSONArray) = (0 until array.length()).mapNotNull { index ->
            array.optJSONObject(index)?.let { row ->
                row.opt("abilityID")?.toString()?.takeIf { it.isSkillNumber() }?.let { it to row }
            }
        }.groupBy({ it.first }, { it.second })
        val sources = groups(original)
        val targets = groups(translated)
        val resolved = IdentityHashMap<JSONObject, JSONObject>()
        if (original !== translated) for ((id, sourceGroup) in sources) {
            val targetGroup = targets[id].orEmpty()
            if (targetGroup.isEmpty()) continue
            for (source in sourceGroup) {
                val target = if (sourceGroup.all { equivalentJson(it, source) } &&
                    targetGroup.all { equivalentJson(it, targetGroup.first()) }) targetGroup.first()
                else {
                    val fingerprint = giftEffectFingerprint(source) ?: continue
                    if (sourceGroup.count { giftEffectFingerprint(it) == fingerprint } != 1) continue
                    targetGroup.filter { giftEffectFingerprint(it) == fingerprint }.singleOrNull() ?: continue
                }
                if (equivalentJson(nonDisplayMetadata(source), nonDisplayMetadata(target))) resolved[source] = target
            }
            // Translation can spell out an implicit quantity (e.g. "one ally").
            // After all other effects are uniquely matched, the only remaining
            // pair has a stable parent + ability identity, without using order.
            if (sourceGroup.size > 1 && sourceGroup.size == targetGroup.size) {
                val remainingSource = sourceGroup.filterNot(resolved::containsKey).singleOrNull()
                val remainingTarget = targetGroup.filterNot { target -> sourceGroup.any { resolved[it] === target } }.singleOrNull()
                if (remainingSource != null && remainingTarget != null &&
                    displayShape(remainingSource) == displayShape(remainingTarget) &&
                    equivalentJson(nonDisplayMetadata(remainingSource), nonDisplayMetadata(remainingTarget))) {
                    resolved[remainingSource] = remainingTarget
                }
            }
        }
        for (index in 0 until original.length()) {
            val source = original.optJSONObject(index) ?: continue
            val id = source.opt("abilityID")?.toString()?.takeIf { it.isSkillNumber() } ?: continue
            val target = if (original === translated) source else
                snapshots?.get(source) as? JSONObject ?: resolved[source] ?: continue
            // Ability IDs are metadata, not a license to pair changed structures.
            if (!equivalentJson(nonDisplayMetadata(source), nonDisplayMetadata(target))) continue
            collect(source, target, path, "$context[$index]", records, depth + 1,
                objectScope = "$parent/ability:$id", edits = edits, onMatched = onMatched, snapshots = snapshots)
        }
    }

    private fun giftEffectFingerprint(row: JSONObject): List<String>? {
        val text = row.opt("simpleDesc") as? String ?: return null
        if (text.length > 4096 || text.contains("<noparse", ignoreCase = true)) return null
        // Remove formatting, not visible text; numbers inside tags are colors,
        // sizes or link identifiers and cannot identify gameplay effects.
        val visible = text.replace(Regex("<[^>]*>"), "")
        val tokens = GIFT_STATUS.findAll(visible).map { "status:${it.value}" }.toList()
        val numbers = GIFT_NUMBER.findAll(visible.replace(GIFT_STATUS, " "))
            .map { "number:${it.value.removePrefix("+")}" }.toList()
        return (tokens + numbers).sorted().takeIf { it.isNotEmpty() && it.size <= 64 }
    }

    private val GIFT_STATUS = Regex("\\[[A-Za-z][A-Za-z0-9_]*]")
    private val GIFT_NUMBER = Regex("(?<![A-Za-z0-9_])[-+]?\\d+(?:\\.\\d+)?%?")

    private fun collectTableChildren(original: JSONArray, translated: JSONArray, path: String,
                                     context: String, records: MutableList<TranslationIndexRecord>,
                                     depth: Int, parent: String, identityField: String?, edits: MutableList<DisplayEdit>?,
                                     onMatched: ((Any, String) -> Unit)?, snapshots: IdentityHashMap<Any, Any>?) {
        if (identityField == null && original.length() != translated.length()) return
        fun identities(array: JSONArray) = (0 until array.length()).mapNotNull { index ->
            array.optJSONObject(index)?.let { row ->
                identityField?.let(row::opt)?.toString()?.takeIf { it.isSkillNumber() }?.let { it to row }
            }
        }.groupBy({ it.first }, { it.second })
        val sources = if (identityField != null) identities(original) else emptyMap()
        val targets = if (identityField != null) identities(translated) else emptyMap()
        for (index in 0 until original.length()) {
            val source = original.optJSONObject(index) ?: continue
            val identity = identityField?.let(source::opt)?.toString()
            val target = snapshots?.get(source) as? JSONObject ?: if (identityField != null) {
                if (identity == null || sources[identity]?.size != 1) continue
                targets[identity]?.singleOrNull() ?: continue
            } else translated.optJSONObject(index) ?: continue
            if (!equivalentJson(nonDisplayMetadata(source), nonDisplayMetadata(target))) continue
            val key = when (identityField) {
                "level" -> "$parent/level:$identity"
                "index" -> "$parent/text:$identity"
                else -> "$parent/option:$index"
            }
            collect(source, target, path, "$context[$index]", records, depth + 1, objectScope = key, edits = edits, onMatched = onMatched, snapshots = snapshots)
        }
    }

    private fun nonDisplayMetadata(row: JSONObject) = JSONObject().apply {
        row.keys().forEach { key -> if (!TranslationTextPolicy.isDisplayField(key)) put(key, row.get(key)) }
    }

    private fun equivalentJson(left: Any?, right: Any?, depth: Int = 0): Boolean {
        if (depth > 64) return false
        return when {
            left is JSONObject && right is JSONObject -> {
                val keys = left.keys().asSequence().toSet()
                keys == right.keys().asSequence().toSet() &&
                    keys.all { equivalentJson(left.opt(it), right.opt(it), depth + 1) }
            }
            left is JSONArray && right is JSONArray -> left.length() == right.length() &&
                (0 until left.length()).all { equivalentJson(left.opt(it), right.opt(it), depth + 1) }
            else -> left == right
        }
    }

    private fun String.isSkillNumber(): Boolean = length in 1..18 && all { it in '0'..'9' }
    private val SKILL_CHILD_FIELDS = setOf("levellist", "coinlist", "coindescs")
    private val NUMBERED_TUTORIAL_DESC = Regex("TutorialDesc[0-9]+(?:-[0-9]+)?\\.json")

    private fun tableIdentity(path: String, id: String): String {
        return when {
            belongsTo(path, "Bufs") -> "@buf:$id"
            belongsTo(path, "BuffAbilities") -> "@buff-ability:$id"
            belongsTo(path, "RailwayDungeonBuff") -> "@railway-buff:$id"
            belongsTo(path, "DungeonStartBuffs") -> "@start-buff:$id"
            sourceTableName(path).startsWith("BgmLyrics_") -> {
                val song=sourceTableName(path).removePrefix("BgmLyrics_").removeSuffix(".json")
                if(song.isNotEmpty() && id.toIntOrNull()?.let{it>=0}==true) "@lyrics:$song/$id" else id
            }
            belongsTo(path, "BattleKeywords") -> "@battle-keyword:$id"
            belongsTo(path, "SkillTag") -> "@skill-tag:$id"
            belongsTo(path, "EgoGiftCategory") -> "@gift-category:$id"
            belongsTo(path, "Characters") -> "@character:$id"
            belongsTo(path, "ScenarioModelCodes") -> "@scenario-model:$id"
            sourceTableName(path).let { name ->
                // RemoteLocalizeFileList.tutorialDesc supplies TextDataSet._tutorialDesc;
                // TutorialMainUIText and TutorialMirrorDungeon belong to the UI table.
                name == "TutorialRenewalDesc.json" || name == "TutorialDesc.json" ||
                    name == "TutorialRenewalMainUIDesc.json" || name == "TutorialPopUpDesc.json" ||
                    name == "TutorialNewUpperSkillInfoUI.json" ||
                    name.startsWith("TutorialDesc_") ||
                    NUMBERED_TUTORIAL_DESC.matches(name)
            } -> "@tutorial:$id"
            else -> id
        }
    }

    private fun belongsTo(path: String, family: String): Boolean {
        val file = sourceTableName(path)
        return file == "$family.json" || file.startsWith("${family}_") || file.startsWith("$family-")
    }

    private data class StoryRow(val id:String?,val speaker:Map<String,String>,val fields:Set<String>)
    private data class StoryWindow(val before:StoryRow,val line:StoryRow,val after:StoryRow)

    // Some scripts repeat a run of line IDs (including narrator lines with no
    // model). Accept only a unique, two-sided match in the same scene. Adjacent
    // identical records, partial releases and repeated windows remain ambiguous.
    private fun anchoredStoryRows(source:JSONArray, target:JSONArray): IdentityHashMap<Any,Any> {
        val result = IdentityHashMap<Any,Any>()
        if (source.length() != target.length() || source.length() < 3) return result
        fun windows(rows:JSONArray): Map<StoryWindow,JSONObject?> {
            val keys = List(rows.length()) { i ->
                rows.optJSONObject(i)?.let { StoryRow(identity(it),stableMetadata(it),displayShape(it)) }
            }
            val found = hashMapOf<StoryWindow,JSONObject?>()
            for (i in 1 until rows.length()-1) {
                val left=keys[i-1] ?: continue
                val row=keys[i] ?: continue
                val right=keys[i+1] ?: continue
                if (left.id==null || right.id==null || row.id==null || row.id==left.id ||
                    row.id==right.id || "content" !in row.fields) continue
                val key=StoryWindow(left,row,right)
                found[key]=if (key in found) null else rows.getJSONObject(i)
            }
            return found
        }
        val targets=windows(target)
        for ((window,row) in windows(source)) {
            if (row != null) targets[window]?.let { result[row]=it }
        }
        return result
    }

    private fun identity(value: JSONObject): String? = ID_FIELDS.firstNotNullOfOrNull { field ->
        value.opt(field).takeIf { it is String || it is Number }?.let { "$field=$it" }
    }
    private fun stableMetadata(value: JSONObject): Map<String, String> =
        listOf("model", "voicefile").mapNotNull { field ->
            (value.opt(field) as? String)?.takeIf(String::isNotBlank)?.let { field to it }
        }.toMap()
    private fun displayShape(value: JSONObject): Set<String> = value.keys().asSequence()
        .filter { TranslationTextPolicy.isDisplayField(it) && value.opt(it) is String }.toSet()
    private fun duplicateIdentity(value: JSONObject, story: Boolean): Pair<Map<String, String>, Set<String>>? {
        val metadata = stableMetadata(value)
        if (!story && metadata.isEmpty()) return null
        return metadata to if (story) displayShape(value) else emptySet()
    }
    private val ID_FIELDS = listOf("id", "key", "level", "index", "idx", "originalId")
}

internal fun sourceTableName(path: String): String {
    val name = path.substringAfterLast('/')
    return if (name.startsWith("JP_") || name.startsWith("EN_") || name.startsWith("KR_")) name.drop(3) else name
}
