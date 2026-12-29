package com.example.limbuszhcn.mods

import com.example.limbuszhcn.mods.ModStore.Kind
import org.json.JSONArray
import org.json.JSONObject
import java.nio.file.Files
import java.nio.file.Path

/** Declarative skin resources only. Neither install scripts nor private-server directives enter a generation. */
internal object SkinPack {
    val kinds = setOf(Kind.PORTRAIT,Kind.FRAME,Kind.SPINE,Kind.FX,Kind.VOICE,Kind.LOCALE,Kind.SHARED,Kind.STYLE)
    val tables = setOf("battleSpeechBubbleText","illustGetConditionText","passiveList","personalityList","personalityVoiceDlg","skillList")
    val sharedTables = setOf("bufList","keywordList")
    private val folder = Regex("[A-Za-z0-9_.-]{1,96}")
    private val stem = Regex("[A-Za-z0-9_. -]{1,140}")
    private val motionFile = Regex("[A-Za-z0-9_.,~ -]{1,140}")
    private val unit = Regex("1(?:0[1-9]|1[0-2])[0-9]{2}")
    data class Part(val kind:Kind,val target:String,val source:Path)
    data class Pack(val name:String,val parts:List<Part>)

    fun read(root:Path, names:List<String>):Pack? {
        val files=names.toHashSet()
        val packs=names.filter { it.substringAfterLast('/')=="pack.json" }.filter {
            val data=ModStore.readObject(root.resolve(it))
            data.has("skins") && data.has("schema_version")
        }
        val loose=if(packs.isEmpty()) names.filter { it.substringAfterLast('/')=="manifest.json" && names.any { n->n.contains("/illust/") } }
            .filter { ModStore.readObject(root.resolve(it)).optJSONObject("target")?.optString("kind")=="personality" } else emptyList()
        if(packs.isEmpty() && loose.isEmpty())return null
        require(packs.size<=1){"请分别导入不同的皮肤合集"}
        val pack=packs.firstOrNull()?.let { ModStore.readObject(root.resolve(it)) }
        val manifests=if(pack!=null) {
            require(pack.optInt("schema_version")==2){"皮肤包规格需要 v2"}
            val base=packs.single().removeSuffix("pack.json")
            val skins=pack.getJSONArray("skins")
            require(skins.length() in 1..24)
            List(skins.length()){ i->
                val id=skins.getString(i)
                require(folder.matches(id) && id!=".." && id!=".")
                "${base}skins/$id/manifest.json"
            }
        } else loose
        require(manifests.size in 1..24)
        val parts=mutableListOf<Part>()
        val units=mutableSetOf<String>()
        var title=pack?.optString("name").orEmpty()
        for(entry in manifests) {
            require(entry in files){"皮肤清单缺失"}
            val d=ModStore.readObject(root.resolve(entry))
            val base=entry.removeSuffix("manifest.json")
            val target=d.getJSONObject("target")
            require(d.getInt("schema_version")==2 && target.getString("kind")=="personality")
            val id=target.get("personality_id").toString()
            require(unit.matches(id)&&units.add(id)){"人格编号重复或不合法"}
            if(title.isBlank())title=d.optJSONObject("meta")?.optString("display_name").orEmpty().ifBlank { "人格 $id" }
            val visual=d.optJSONObject("visual")?:JSONObject()
            fun collect(parent:JSONObject?,key:String,kind:Kind,extensions:Set<String>) {
                val dir=parent?.optString(key)?.trimEnd('/')?.takeIf { it.isNotBlank() }?:return
                val prefix=base+ModStore.safePath(dir)+"/"
                require(dir.split('/').none { it.equals("private_server",true) })
                for(file in names.filter { it.startsWith(prefix) }.sorted()) {
                    val name=file.removePrefix(prefix)
                    val ext=name.substringAfterLast('.').lowercase()
                    if(ext !in extensions)continue
                    val short=name.substringBeforeLast('.')
                    val keyName=when(kind) {
                        Kind.PORTRAIT -> if(short.startsWith("${id}_")&&ModPortraitImage.validName.matches(short))short else continue
                        Kind.LOCALE,Kind.SHARED -> if(name.substringBefore('/') in (if(kind==Kind.LOCALE)tables else sharedTables))"$id/$name" else continue
                        Kind.VOICE -> if(id in short && stem.matches(short))"$id/$short" else continue
                        Kind.FRAME -> if(motionFile.matches(name))"$id/$name" else continue
                        else -> if(stem.matches(name))"$id/$name" else continue
                    }
                    parts+=Part(kind,keyName,root.resolve(file))
                }
            }
            val png=setOf("png")
            collect(visual,"illust_dir",Kind.PORTRAIT,png)
            collect(visual,"sd_frames_dir",Kind.FRAME,png)
            collect(visual,"spine_dir",Kind.SPINE,setOf("png","atlas","json"))
            collect(d.optJSONObject("fx"),"dir",Kind.FX,png)
            collect(d.optJSONObject("voice"),"dir",Kind.VOICE,setOf("wav","mp3","ogg","m4a","flac","opus","aac"))
            collect(d.optJSONObject("locale"),"exclusive_dir",Kind.LOCALE,setOf("json"))
            collect(d.optJSONObject("locale"),"shared_optional_dir",Kind.SHARED,setOf("json"))
            require(parts.any { it.target.startsWith("$id/")||it.target.startsWith("${id}_") }){"人格 $id 没有可解析的素材"}
            val settings=JSONObject().put("frame",visual.optJSONObject("frame_params")).put("spine",visual.optJSONObject("spine_targets"))
                .put("combo",d.optJSONObject("combo")?.optJSONArray("mirror_into_hosts"))
            d.optJSONObject("fx")?.let { fx->
                listOf("local_textures","local_materials","node_overrides","custom_sprites","custom_materials","shadow_specs",
                    "clone_materials","clone_nodes","shared_bundle_patches").forEach { settings.put(it,fx.optJSONArray(it)) }
            }
            val spec=Files.createTempFile(root,"skin-",".json")
            ModStore.writeJson(spec,settings)
            parts+=Part(Kind.STYLE,"$id/style.json",spec)
        }
        return Pack(ModName.checked(title),parts)
    }

    /** Loose voice subtitles use their own line IDs, independent of the user's language. */
    fun voiceTable(name: String, path: Path): Part? {
        val stem = name.removeSuffix(".json")
        val id = stem.substringAfterLast('_')
        if (!name.startsWith("Voice_") || !unit.matches(id) || Files.size(path) > 2 * 1024 * 1024) return null
        val rows = ModStore.readObject(path).optJSONArray("dataList") ?: return null
        val seen = hashSetOf<String>()
        if (rows.length() !in 1..4096) return null
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: return null
            val key = row.optString("id")
            if (id !in key.split('_') || !seen.add(key) || row.opt("dlg") !is String) return null
        }
        return Part(Kind.LOCALE, "$id/personalityVoiceDlg/$name", path)
    }

    fun validate(kind:Kind,target:String,path:Path) {
        val segments=target.split('/')
        val name=segments.last()
        if(kind==Kind.PORTRAIT)require(ModPortraitImage.validName.matches(target))
        else require(unit.matches(segments.first()) && segments.size==(if(kind==Kind.LOCALE||kind==Kind.SHARED)3 else 2) &&
            (if(kind==Kind.FRAME) motionFile else stem).matches(name))
        when(kind) {
            Kind.PORTRAIT,Kind.FRAME,Kind.FX->SkinPixels.size(path,kind==Kind.PORTRAIT)
            Kind.SPINE ->when(name.substringAfterLast('.').lowercase()){
                "png"->SkinPixels.size(path,false)
                "json"->ModStore.readObject(path)
                "atlas"->require(Files.size(path)<2_000_000L)
                else->error("不支持的骨骼资源")
            }
            Kind.STYLE-> {require(name=="style.json");ModStore.readObject(path)}
            Kind.LOCALE,Kind.SHARED->{
                require(segments[1] in (if(kind==Kind.LOCALE)tables else sharedTables))
                ModStore.readObject(path)
            }
            Kind.VOICE->require(segments.first() in name && AudioModImport.isPcm16Wave(path)){"语音需要 PCM16 WAV"}
            else->error("无效的皮肤类型")
        }
    }
}
