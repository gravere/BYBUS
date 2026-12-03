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
    private fun read(address:String):JSONObject {
        val c=URL(address).openConnection() as HttpURLConnection
        try {
            c.connectTimeout=8000;c.readTimeout=8000;c.instanceFollowRedirects=false
            require(c.responseCode==200){"卡包目录暂时无法更新"}
            val bytes=c.inputStream.use{input->val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192)
                while(true){val n=input.read(buffer);if(n<0)break;require(out.size()+n<=2*1024*1024);out.write(buffer,0,n)};out.toByteArray()}
            require(bytes.size<=2*1024*1024)
            return JSONObject(bytes.toString(Charsets.UTF_8))
        }finally{c.disconnect()}
    }
    fun load(context:Context,refresh:Boolean=false):List<CruiseTheme> {
        val bundled=context.assets.open("automation/theme-catalog.json").bufferedReader().use{JSONObject(it.readText())}
        val base=parse(bundled).associateBy{it.id}
        val file=File(context.filesDir,"automation/theme-catalog.json")
        val saved=runCatching{if(file.isFile&&file.length()<=2*1024*1024)JSONObject(file.readText())else null}.getOrNull()
        var chosen=saved?.takeIf{runCatching{parse(it)}.isSuccess}?:bundled
        if(refresh) {
            val rows=read("https://limbus-assets.eldritchtools.com/data/md_theme_packs.json")
            val floors=read("https://limbus-assets.eldritchtools.com/data/md_floor_packs.json")
            require(rows.length() in 1..2000)
            val list=JSONArray()
            rows.keys().forEach {key->val id=key.toInt();val r=rows.getJSONObject(key)
                val row=JSONObject().put("id",id).put("name",base[id]?.name?:r.getString("name"))
                    .put("english",r.getString("name")).put("image",r.getString("image")).put("overlay",r.optString("overlayImage"))
                for(mode in listOf("normal","hard"))row.put(mode,JSONArray((1..CruiseFloorThemes.maximum(mode=="hard")).filter{floor->
                    val a=floors.getJSONObject(mode).optJSONArray(floor.toString())?:JSONArray()
                    (0 until a.length()).any{a.optString(it)==key}
                }))
                list.put(row)
            }
            chosen=JSONObject().put("schema",1).put("packs",list);parse(chosen)
            file.parentFile?.mkdirs();val pending=File(file.parentFile,"theme-catalog.pending")
            pending.writeText(chosen.toString());check(pending.renameTo(file)){"无法保存卡包目录"}
        }
        // Read only the theme-name table from an already extracted official pack. No full-package
        // verification, downloads, game launch, or account files are needed for this editor.
        val names=runCatching {
            val cache=context.filesDir.toPath().resolve("translation-cache")
            val repository=com.example.limbuszhcn.update.TranslationRepository(cache)
            val version=repository.cachedVersions().firstOrNull()?:return@runCatching emptyMap<Int,String>()
            val manifest=repository.cachedManifest(version);val root=cache.resolve("patch-cache/$version").toRealPath()
            val map=mutableMapOf<Int,String>()
            manifest.entries.filter{it.targetPath.substringAfterLast('/').contains("MirrorDungeonTheme")}.take(12).forEach{entry->
                val path=root.resolve(entry.cachePath).toRealPath();require(path.startsWith(root)&&java.nio.file.Files.size(path)<=2*1024*1024)
                val a=JSONObject(String(java.nio.file.Files.readAllBytes(path),Charsets.UTF_8)).optJSONArray("dataList")?:JSONArray()
                require(a.length()<=2000)
                for(i in 0 until a.length()){val r=a.getJSONObject(i);val label=r.optString("name")
                    if(label.isNotBlank()&&label.length<=200&&'\uFFFD' !in label)map[r.getInt("id")]=label}
            };map
        }.getOrDefault(emptyMap())
        return parse(chosen).map{it.copy(name=names[it.id]?:it.name)}
    }
}
