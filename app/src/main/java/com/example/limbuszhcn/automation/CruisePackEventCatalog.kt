package com.example.limbuszhcn.automation

import android.content.Context
import com.example.limbuszhcn.update.TranslationRepository
import org.json.JSONArray
import org.json.JSONObject
import java.nio.file.Files

/** Read option captions from the installed localization cache without touching game or account data. */
internal object CruisePackEventCatalog {
    /** Keep the unmodified option caption as the rule key; only its presentation is split. */
    data class Option(val message: String, val detail: String = "") {
        private val noteStart: Int get() = inlineNoteStart.find(message)?.range?.first ?: -1
        val label: String get() = CruisePackEventChoices.key(if (noteStart < 0) message else message.substring(0, noteStart))
        val notes: List<String> get() = listOf(
            if (noteStart < 0) "" else CruisePackEventChoices.key(message.substring(noteStart)),
            detail
        ).filter { it.isNotBlank() }.distinct()
    }
    data class Event(val id: Int, val title: String, val options: List<Option>)
    private val inlineNoteStart = Regex("\n[ \t]*<size=", RegexOption.IGNORE_CASE)
    private val source = Regex("(?:[A-Za-z]{2}_)?ActionEvents(?:[-_].+)?\\.json")

    fun parseMembership(data: JSONObject): Map<Int, List<Int>> {
        require(data.getInt("schema") == 1 && data.getInt("dungeon") == 8)
        val packs = data.getJSONObject("packs")
        require(packs.length() in 1..2000)
        return packs.keys().asSequence().associate { key ->
            val pack = key.toInt()
            require(pack > 0 && key == pack.toString())
            val events = packs.getJSONArray(key)
            require(events.length() <= 128)
            val ids = List(events.length()) { events.getInt(it) }
            require(ids.all { it > 0 } && ids.distinct().size == ids.size)
            pack to ids
        }
    }

    /** Only explicit membership in distinct packs demonstrates reuse. Titles are not unique. */
    fun sharedCounts(membership:Map<Int,List<Int>>):Map<Int,Int> {
        val counts=linkedMapOf<Int,Int>()
        for((pack,ids) in membership)if(pack>0)for(id in ids.distinct()) {
            counts[id]=(counts[id]?:0)+1
        }
        return counts.filterValues { it>1 }.toList().sortedByDescending { it.second }.toMap()
    }

    fun special(data:JSONObject, membership:Map<Int,List<Int>>): Map<Int,Set<Int>> {
        val rows=data.optJSONObject("special")?:return emptyMap()
        return rows.keys().asSequence().associate { key ->
            val id=key.toInt()
            val array=rows.getJSONArray(key)
            require(array.length()<=128)
            val ids=List(array.length()){array.getInt(it)}.toSet()
            require(membership.getValue(id).containsAll(ids))
            id to ids
        }
    }

    // Combat choices come from encounter data, not from the map event pool.
    // Keep them separate so an older downloaded map cannot hide these choices.
    fun battleIndex(context:Context):JSONObject =
        context.assets.open("automation/pack-battle-events.json").bufferedReader().use { JSONObject(it.readText()) }

    fun addBattles(map: Map<Int,List<Int>>, battles: Map<Int,List<Int>>):Map<Int,List<Int>> =
        map.mapValues { (pack,regular) -> (regular+battles[pack].orEmpty()).distinct() }

    fun loadIndex(context: Context): JSONObject =
        context.assets.open("automation/pack-event-catalog.json").bufferedReader().use {
            JSONObject(it.readText())
        }

    data class Stage(val event: Event, val depth: Int)
    data class Group(val root: Event, val stages: List<Stage>) {
        val isMultiStage get() = stages.size > 1
    }

    fun parseStageLinks(data: JSONObject): Map<Int, List<Int>> {
        require(data.getInt("schema") == 1 && data.getInt("dungeon") == 8)
        val links = data.getJSONObject("links")
        require(links.length() <= 500)
        return links.keys().asSequence().associate { key ->
            val from = key.toInt()
            require(from > 0 && from.toString() == key)
            val row = links.getJSONArray(key)
            require(row.length() in 1..40)
            val successors = List(row.length()) { row.getInt(it) }
            require(successors.all { it > 0 } && successors.toSet().size == successors.size)
            from to successors
        }
    }

    fun stageData(context:Context):JSONObject =
        context.assets.open("automation/pack-event-stages.json").bufferedReader().use { JSONObject(it.readText()) }

    fun loadStageLinks(context: Context): Map<Int, List<Int>> = parseStageLinks(stageData(context))

    /**
     * Stage relationships come only from explicit game nextEventID edges. A result/coin screen
     * with no local selectable choices can connect stages but is never offered as a choice itself.
     * Breadth-first traversal keeps branch alternatives together and ignores cycles/revisits.
     */
    fun groupsForPack(pack: Int, membership: Map<Int, List<Int>>, links: Map<Int, List<Int>>,
        localization: Map<Int, Event>): List<Group> =
        eventsForPack(pack, membership, localization).map { root ->
            val seen = mutableSetOf<Int>()
            val queue = ArrayDeque<Pair<Int, Int>>()
            val stages = mutableListOf<Stage>()
            queue.addLast(root.id to 0)
            while (queue.isNotEmpty()) {
                val (id, priorDecisions) = queue.removeFirst()
                if (!seen.add(id)) continue
                val choice = localization[id]?.takeIf { id == root.id || it.options.size > 1 }
                choice?.let { stages += Stage(it, priorDecisions) }
                val next = links[id].orEmpty().filterNot(seen::contains)
                if (choice == null) next.asReversed().forEach { queue.addFirst(it to priorDecisions) }
                else next.forEach { queue.addLast(it to (priorDecisions + 1)) }
            }
            Group(root, stages)
        }

    /** A localization row is not proof that the event belongs to this pack. */
    fun eventsForPack(pack: Int, membership: Map<Int, List<Int>>, localization: Map<Int, Event>): List<Event> =
        membership[pack].orEmpty().mapNotNull(localization::get)

    fun rows(data: JSONObject): List<Event> {
        val rows = data.optJSONArray("dataList") ?: JSONArray()
        if (rows.length() > 3000) return emptyList()
        return (0 until rows.length()).mapNotNull {
            val row = rows.optJSONObject(it) ?: return@mapNotNull null
            val id = row.optInt("id")
            val title = CruisePackEventChoices.key(row.optString("name")).take(160).ifBlank {
                row.optString("desc").lineSequence().map(CruisePackEventChoices::key)
                    .firstOrNull(CruisePackEventChoices::usable)?.let { line ->
                        if (line.length <= 54) line else line.take(53).trimEnd() + "…"
                    }.orEmpty()
            }
            val options = row.optJSONArray("options") ?: return@mapNotNull null
            if (id <= 0 || options.length() !in 1..40) return@mapNotNull null
            val captions = (0 until options.length()).mapNotNull optionRow@{ i ->
                val option = options.optJSONObject(i) ?: return@optionRow null
                val caption = option.optString("message").trim()
                if (caption.length !in 1..159 || !CruisePackEventChoices.usable(caption)) return@optionRow null
                val detail = option.optString("messageDesc").trim().takeIf { it.length <= 512 }
                    ?.takeIf(CruisePackEventChoices::usable)?.let(CruisePackEventChoices::key).orEmpty()
                Option(caption, detail)
            }
            Event(id, title.ifBlank { "事件 #$id" }, captions.filter {
                val key = CruisePackEventChoices.key(it.message)
                captions.count { other -> CruisePackEventChoices.key(other.message) == key } == 1
            }).takeIf { it.options.isNotEmpty() }
        }
    }

    fun load(context: Context): List<Event> {
        val cache = context.filesDir.toPath().resolve("translation-cache")
        val repository = TranslationRepository(cache)
        val version = repository.cachedVersions().firstOrNull() ?: return emptyList()
        val manifest = repository.cachedManifest(version)
        val root = cache.resolve("patch-cache/$version").toRealPath()
        val filePaths = manifest.entries.filter { source.matches(it.targetPath.substringAfterLast('/')) }.take(120)
        var bytes = 0L
        return filePaths.flatMap { entry -> runCatching {
            val path = root.resolve(entry.cachePath).toRealPath()
            val length = Files.size(path)
            require(path.startsWith(root) && length in 1..(1L shl 20) && bytes + length <= (10L shl 20))
            bytes += length
            rows(JSONObject(String(Files.readAllBytes(path), Charsets.UTF_8)))
        }.getOrDefault(emptyList()) }.groupBy { it.id }.values.mapNotNull { declarations ->
            val first = declarations.first()
            first.takeIf { declarations.all { row -> row == first } }
        }.sortedBy { it.id }
    }
}
