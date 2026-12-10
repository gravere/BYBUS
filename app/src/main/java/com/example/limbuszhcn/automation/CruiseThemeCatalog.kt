package com.example.limbuszhcn.automation

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

internal data class CruiseTheme(val id:Int,val name:String,val english:String,val image:String,val overlay:String,
    val normal:Set<Int>,val hard:Set<Int>) {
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
            CruiseTheme(id,name,r.optString("english",name),image,overlay,floors(r.getJSONArray("normal"),false),floors(r.getJSONArray("hard"),true))
        }.also{require(it.map{r->r.id}.distinct().size==it.size)}
    }
    internal data class Snapshot(val themes: List<CruiseTheme>, val message: String? = null, val refreshFailed: Boolean = false)
    private val refreshLock = Any()
    private val sha = Regex("[0-9a-f]{40}")
    private val readLimit = 2 * 1024 * 1024

    internal fun refreshFromSource(previous: List<CruiseTheme>, fetch: (String) -> JSONObject): Pair<List<CruiseTheme>, String> {
        val revision = fetch("https://api.github.com/repos/yeon-sim/yeon-sim.github.io/git/ref/heads/master").getJSONObject("object").getString("sha")
        require(sha.matches(revision))
        val root = "https://raw.githubusercontent.com/yeon-sim/yeon-sim.github.io/$revision/data/"
        val tables = (listOf("hidden") + (1..6).map { "t$it" }).map { part ->
            fetch("${root}floor_data/mirrordungeon-theme-floor-$part.json")
        }
        val names = fetch("${root}lang/en/EN_MirrorDungeonTheme-1.json")
        return CruiseThemeFloorIndex.compile(tables, names, previous) to revision
    }

    private fun read(address:String):JSONObject {
        val c=URL(address).openConnection() as HttpURLConnection
        try {
            c.connectTimeout=5000;c.readTimeout=5000;c.instanceFollowRedirects=false
            c.useCaches=false
            c.setRequestProperty("User-Agent", "BYBUS theme catalogue")
            require(c.responseCode==200){"卡包数据暂时不可用"}
            val bytes=c.inputStream.use{input->val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192)
                while(true){val n=input.read(buffer);if(n<0)break;require(out.size()+n<=readLimit);out.write(buffer,0,n)};out.toByteArray()}
            return JSONObject(bytes.toString(Charsets.UTF_8))
        }finally{c.disconnect()}
    }

    fun load(context:Context):List<CruiseTheme> = snapshot(context).themes

    fun snapshot(context:Context, refresh:Boolean=false): Snapshot = synchronized(refreshLock) {
        val bundled = context.assets.open("automation/theme-catalog.json").bufferedReader().use { parse(JSONObject(it.readText())) }
        val baseIds = bundled.mapTo(mutableSetOf(), CruiseTheme::id)
        val cache = android.util.AtomicFile(File(context.filesDir,"automation/theme-catalog.v2.json"))
        val saved = runCatching {
            cache.openRead().use { f ->
                require(f.channel.size() in 1..readLimit.toLong())
                JSONObject(f.bufferedReader().readText())
            }.takeIf { it.optInt("schema") == 2 && sha.matches(it.optString("revision")) }?.let(::parse)
                ?.takeIf { rows -> CruiseThemeFloorIndex.hasAllFloors(rows) && rows.mapTo(mutableSetOf(), CruiseTheme::id).containsAll(baseIds) }
        }.getOrNull()
        var chosen = saved ?: bundled
        var notice: String? = null
        var failed = false
        if (refresh) {
            try {
                val (rows, revision) = refreshFromSource(chosen, ::read)
                val bytes = CruiseThemeFloorIndex.serialize(rows, revision).toString().toByteArray(Charsets.UTF_8)
                require(bytes.size <= readLimit)
                val stream = cache.startWrite()
                try {
                    stream.write(bytes)
                    cache.finishWrite(stream)
                } catch (e: Exception) {
                    cache.failWrite(stream)
                    throw e
                }
                val added = rows.size - chosen.size
                chosen = rows
                notice = if (added > 0) "目录已更新，新增 $added 个卡包" else "目录已核对，暂无新增卡包"
            } catch (_: Exception) {
                failed = true
                notice = "暂时无法验证最新卡包目录，已保留可用目录"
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
        Snapshot(chosen.map { it.copy(name=names[it.id] ?: it.name) }, notice, failed)
    }
}
