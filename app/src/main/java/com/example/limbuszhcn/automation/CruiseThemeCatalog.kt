package com.example.limbuszhcn.automation

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

internal data class CruiseTheme(val id:Int,val name:String,val english:String,val image:String,val overlay:String,
    val normal:Set<Int>,val hard:Set<Int>,val giftPool:Set<Int> = emptySet()) {
    fun floors(difficult:Boolean)=if(difficult)hard else normal
}

internal object CruiseThemeCatalog {
    fun parse(o:JSONObject):List<CruiseTheme> {
        val rows=o.getJSONArray("packs");require(rows.length() in 1..2000)
        fun floors(a:JSONArray,hard:Boolean)= (0 until a.length()).map{a.getInt(it).also{v->require(v in 1..CruiseFloorThemes.maximum(hard))}}.toSet()
        return (0 until rows.length()).map{i->val r=rows.getJSONObject(i)
            val id=r.getInt("id");val name=r.getString("name");val image=r.getString("image");val overlay=r.optString("overlay")
            require(id>0&&name.length in 1..200&&'\uFFFD' !in name&&image.matches(Regex("[A-Za-z0-9_-]{1,100}")))
            require(overlay.isEmpty()||overlay.matches(Regex("[A-Za-z0-9_-]{1,100}")))
            CruiseTheme(id,name,r.optString("english",name),image,overlay,floors(r.getJSONArray("normal"),false),floors(r.getJSONArray("hard"),true),CruiseThemeFloorIndex.gifts(r))
        }.also{require(it.map{r->r.id}.distinct().size==it.size)}
    }
    internal data class Snapshot(val themes: List<CruiseTheme>, val message: String? = null, val refreshFailed: Boolean = false,
        val events:JSONObject?=null, val stages:JSONObject?=null)
    private val refreshLock = Any()
    private val sha = Regex("[0-9a-f]{40}")
    private const val KEY="theme-catalog.v2"

    internal fun refreshFromSource(previous: List<CruiseTheme>, onTables:((List<JSONObject>)->Unit)?=null, fetch: (String) -> JSONObject): Pair<List<CruiseTheme>, String> {
        val revision = fetch("https://api.github.com/repos/yeon-sim/yeon-sim.github.io/git/ref/heads/master").getJSONObject("object").getString("sha")
        require(sha.matches(revision))
        val root = "https://raw.githubusercontent.com/yeon-sim/yeon-sim.github.io/$revision/data/"
        val tables = (listOf("hidden") + (1..6).map { "t$it" }).map { part ->
            fetch("${root}floor_data/mirrordungeon-theme-floor-$part.json")
        }
        val names = fetch("${root}lang/en/EN_MirrorDungeonTheme-1.json")
        val themes=CruiseThemeFloorIndex.compile(tables,names,previous)
        onTables?.invoke(tables)
        return themes to revision
    }

    fun load(context:Context):List<CruiseTheme> = snapshot(context).themes

    fun snapshot(context:Context, refresh:Boolean=false): Snapshot = synchronized(refreshLock) {
        val bundled = context.assets.open("automation/theme-catalog.json").bufferedReader().use { parse(JSONObject(it.readText())) }
        val baseIds = bundled.mapTo(mutableSetOf(), CruiseTheme::id)
        val cache=CruiseCatalogSync.cached(context,KEY)
        val saved=runCatching {
            cache?.takeIf { it.optInt("schema")==2 && sha.matches(it.optString("revision")) }?.let(::parse)
                ?.takeIf { rows -> CruiseThemeFloorIndex.hasAllFloors(rows) && rows.mapTo(mutableSetOf(), CruiseTheme::id).containsAll(baseIds) }
        }.getOrNull()
        // Older synchronized catalogues did not persist the specific gift table.
        val bundledPools=bundled.associate {it.id to it.giftPool}
        var chosen = if(saved!=null && cache?.optBoolean("hasGiftPools")!=true)
            saved.map {it.copy(giftPool=bundledPools[it.id].orEmpty())} else saved ?: bundled
        val stored=cache?.takeIf { saved!=null }
        var events=stored?.optJSONObject("events")?.takeIf { data -> runCatching {
            val members=CruisePackEventCatalog.parseMembership(data)
            CruisePackEventCatalog.special(data,members)
            members.keys==chosen.map{it.id}.toSet()
        }.getOrDefault(false) }
        var stages=stored?.optJSONObject("stages")?.takeIf { runCatching { CruisePackEventCatalog.parseStageLinks(it) }.isSuccess }
        var notice: String? = null
        var failed = false
        if (refresh) {
            try {
                val previous=events?:CruisePackEventCatalog.loadIndex(context)
                val oldLinks=stages?:CruisePackEventCatalog.stageData(context)
                lateinit var updated:JSONObject
                val encounters=CruisePackEventCatalog.parseMembership(CruisePackEventCatalog.battleIndex(context).getJSONObject("encounters"))
                val (rows,revision)=refreshFromSource(chosen,{updated=CruiseEventIndex.compile(it,previous,encounters)},CruiseCatalogSync::read)
                val edges=runCatching { CruiseEventIndex.stages(oldLinks,CruiseCatalogSync::read) }
                val links=edges.getOrDefault(oldLinks)
                val snapshot=CruiseThemeFloorIndex.serialize(rows,revision).put("events",updated).put("stages",links)
                CruiseCatalogSync.save(context,KEY,snapshot)
                val battle=updated.optJSONObject("battle")?.let(CruisePackEventCatalog::parseMembership).orEmpty()
                val eventCount=CruisePackEventCatalog.addBattles(CruisePackEventCatalog.parseMembership(updated),battle).values.flatten().toSet().size
                val added=rows.size-chosen.size
                chosen=rows
                events=updated
                stages=links
                failed=edges.isFailure
                notice=(if(added>0)"新增 $added 个卡包" else "已核对 ${rows.size} 个卡包")+" · $eventCount 个事件"+
                    if(failed)"，分支表未更新，沿用本地分支" else " · ${links.getJSONObject("links").length()} 个后续阶段入口"
            } catch (_: Exception) {
                failed = true
                notice = "卡包与事件未能完整核对，已保留可用目录"
            }
        }
        // Read only the theme-name table from an already extracted official pack. No full-package
        // verification, downloads, game launch, or account files are needed for this editor.
        val names=runCatching {
            val cache=context.filesDir.toPath().resolve("translation-cache")
            val repository=com.example.limbuszhcn.update.TranslationRepository(cache)
            val version=repository.cachedVersions().firstOrNull()?:return@runCatching emptyMap<Int,String>()
            val manifest=repository.cachedManifest(version);val root=cache.resolve("patch-cache/$version").toRealPath()
            val map=mutableMapOf<Int,String>()
            manifest.entries.filter{it.targetPath.substringAfterLast('/').contains("MirrorDungeonTheme", ignoreCase = true)}.take(12).forEach{entry->
                val path=root.resolve(entry.cachePath).toRealPath();require(path.startsWith(root)&&java.nio.file.Files.size(path)<=2*1024*1024)
                val a=JSONObject(String(java.nio.file.Files.readAllBytes(path),Charsets.UTF_8)).optJSONArray("dataList")?:JSONArray()
                require(a.length()<=2000)
                for(i in 0 until a.length()){val r=a.getJSONObject(i);val label=r.optString("name")
                    if(label.isNotBlank()&&label.length<=200&&'\uFFFD' !in label)map[r.getInt("id")]=label}
            };map
        }.getOrDefault(emptyMap())
        Snapshot(chosen.map { it.copy(name=names[it.id] ?: it.name) }, notice, failed, events, stages)
    }
}
