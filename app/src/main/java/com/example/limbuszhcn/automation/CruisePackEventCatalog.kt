package com.example.limbuszhcn.automation

import android.content.Context
import com.example.limbuszhcn.update.TranslationRepository
import org.json.JSONArray
import org.json.JSONObject
import java.nio.file.Files

/** Read option captions from the installed localization cache without touching game or account data. */
internal object CruisePackEventCatalog {
    data class Event(val id: Int, val title: String, val options: List<String>)
    private val source = Regex("(?:[A-Za-z]{2}_)?ActionEvents(?:[-_].+)?\\.json")

    fun rows(data: JSONObject): List<Event> {
        val rows = data.optJSONArray("dataList") ?: JSONArray()
        if (rows.length() > 3000) return emptyList()
        return (0 until rows.length()).mapNotNull {
            val row = rows.optJSONObject(it) ?: return@mapNotNull null
            val id = row.optInt("id")
            val title = row.optString("name").trim().take(160)
            val options = row.optJSONArray("options") ?: return@mapNotNull null
            if (id <= 0 || options.length() !in 1..40) return@mapNotNull null
            val captions = (0 until options.length()).mapNotNull { i ->
                options.optJSONObject(i)?.optString("message")?.trim()?.takeIf { caption ->
                    caption.length in 1..159 && CruisePackEventChoices.usable(caption)
                }
            }
            Event(id, title.ifBlank { "事件 #$id" }, captions.filter {
                val key = CruisePackEventChoices.key(it)
                captions.count { other -> CruisePackEventChoices.key(other) == key } == 1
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
