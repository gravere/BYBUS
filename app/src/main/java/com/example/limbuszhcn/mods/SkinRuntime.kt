package com.example.limbuszhcn.mods

import com.example.limbuszhcn.container.TranslationJsonPairer
import com.example.limbuszhcn.mods.ModStore.Kind
import org.json.JSONArray
import org.json.JSONObject
import java.nio.file.Path

/** Index only generation-owned files. The renderer supplies keys, never paths. */
internal class SkinRuntime(private val dir:Path,rows:JSONArray) {
    private val index=List(rows.length()){rows.getJSONObject(it)}.associate { row->
        val kind=Kind.valueOf(row.getString("kind"))
        require(kind in SkinPack.kinds || kind==Kind.WAVE && AudioModImport.playable(row.getString("target")))
        (kind to row.getString("target")) to dir.resolve(row.getString("file"))
    }
    private val locales=index.filterKeys { it.first==Kind.LOCALE || it.first==Kind.SHARED }
    val hasText get()=locales.isNotEmpty()
    // A voice line may come from a cached typed model rather than a new JSON
    // load. Resolve by the exact game dialogue id in the active generation.
    private val voiceLines by lazy {
        buildMap {
            for ((resource,path) in locales) {
                val id=resource.second.substringBefore('/')
                if (resource.second.substringAfter('/').substringBefore('/') != "personalityVoiceDlg") continue
                val source=ModStore.readObject(path)
                val data=source.optJSONArray("dataList")
                val entries=if(data!=null)(0 until data.length()).mapNotNull { data.optJSONObject(it) }
                    else source.keys().asSequence().mapNotNull { source.optJSONObject(it) }.toList()
                for (row in entries) {
                    val key=row.optString("id")
                    val dlg=row.opt("dlg") as? String ?: continue
                    if (key.length in 5..128 && id in key.split('_') && dlg.isNotBlank() &&
                        dlg.length<=4096 && '\u0000' !in dlg) put(key,dlg)
                }
            }
        }
    }
    private val styles by lazy { index.filterKeys { it.first==Kind.STYLE }.entries.associate {
        it.key.second.substringBefore('/') to ModStore.readObject(it.value)
    } }
    private val loops=buildMap<String,String> {
        for(i in 0 until rows.length()){
            val row=rows.getJSONObject(i)
            if(row.has("sheet"))put(row.getString("target"),
                dir.resolve(row.getString("sheet")).toString()+"|"+row.getInt("cycle"))
        }
    }
    private val voices by lazy { index.entries.mapNotNull { (target,file)->
        AudioModImport.runtimeEvent(target.first,target.second)?.let { it to file }
    }.toMap() }
    private val voiceKeys by lazy { voices.keys.sorted().chunked(8).map { it.joinToString("|") } }

    private fun table(key:String):String? {
        val name=key.substringAfterLast('/').substringAfter('_').removeSuffix(".json")
        return when {
            name=="Personalities"||name.startsWith("Personalities-")->"personalityList"
            name.startsWith("Personality_Get_Condition")->"illustGetConditionText"
            name.startsWith("Skills_personality-")||name=="Skills"->"skillList"
            name=="Passives"||name.startsWith("Passives-")||name.startsWith("Passives_")->"passiveList"
            name.startsWith("Voice_")||name.startsWith("PersonalityVoice")->"personalityVoiceDlg"
            name.startsWith("BattleSpeechBubble")->"battleSpeechBubbleText"
            name=="BattleKeywords"||name.startsWith("BattleKeywords-")->"keywordList"
            name=="Bufs"||name.startsWith("Bufs-")||name=="Buffs"||name.startsWith("Buffs-")->"bufList"
            else->null
        }
    }
    fun translate(key:String,original:String):String {
        if(!hasText)return original
        val table=table(key)?:return original
        val data=JSONObject(original).optJSONArray("dataList")?:return original
        val ids=(0 until data.length()).mapNotNull { data.optJSONObject(it)?.opt("id") }.associateBy { it.toString() }
        val matching=linkedMapOf<String,JSONObject>()
        for((resource,path) in locales) {
            val (id,scope)=resource.second.split('/')
            if(scope!=table)continue
            val src=ModStore.readObject(path)
            val rows=src.optJSONArray("dataList")
            val entries=if(rows!=null)(0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
                else src.keys().asSequence().mapNotNull { src.optJSONObject(it) }.toList()
            for(entry in entries) {
                val k=entry.optString("id")
                val rawId=ids[k]?:continue
                val valid=when(table) {
                    "personalityList"->k==id
                    "passiveList","skillList"->k.startsWith(id)&&k.length==7
                    "illustGetConditionText"->k.startsWith("${id}_")
                    "personalityVoiceDlg","battleSpeechBubbleText"->id in k.split('_')
                    else->resource.first==Kind.SHARED
                }
                if(valid)matching[k]=entry.put("id",rawId)
            }
        }
        if(matching.isEmpty())return original
        val patch=JSONObject().put("dataList",JSONArray(matching.values))
        return TranslationJsonPairer.merge("Localize/$key",original,patch.toString())?:original
    }

    // Exact frame keys always win. A list names individual frames, not a
    // continuous range. Never alias across units, forms or accessory layers.
    private val frameAliases by lazy {
        val grouped=Regex("""^([0-9]+/skill[0-9]+_)([0-9]+(?:,[0-9]+)+)([a-zA-Z0-9_]*[.]png)$""")
        // A layered export identifies its body with the b suffix. A client
        // may request just the motion name. Never promote p1/p2 (props),
        // alternate forms, or an ambiguous body to the stock actor.
        val body=Regex("""^([0-9]{5}/)(idle|move|gud|miss|dmg)_f1_l[1-9]_b[.]png$""")
        val skillBody=Regex("""^([0-9]{5}/)s([1-9])_f([1-9][0-9]?)_l[1-9]_b[.]png$""")
        val candidates=mutableMapOf<String,String?>()
        fun add(key:String,target:String) {
            candidates[key]=if (key in candidates) null else target
        }
        for ((kind,target) in index.keys) {
            if(kind!=Kind.FRAME)continue
            body.matchEntire(target)?.destructured?.let { (unit,action) -> add("$unit$action.png",target) }
            skillBody.matchEntire(target)?.destructured?.let { (unit,skill,n) ->
                add("${unit}skill${skill}_$n.png",target)
            }
            val (prefix,poses,suffix)=grouped.matchEntire(target)?.destructured ?: continue
            for (n in poses.split(',').distinct()) {
                add(prefix+n+suffix,target)
            }
        }
        candidates
    }
    private val prepared = buildMap<String,String> {
        for (i in 0 until rows.length()) {
            val row=rows.getJSONObject(i)
            for (key in listOf("render","loopRender")) {
                val data=row.optJSONObject(key) ?: continue
                val source=row.getString(if(key=="render")"file" else "sheet")
                put(source,listOf(dir.resolve(data.getString("file")),data.getInt("w"),data.getInt("h")).joinToString("|"))
            }
        }
    }
    private val frameSources = buildMap<String,Pair<Int,Int>> {
        for (i in 0 until rows.length()) {
            val r=rows.getJSONObject(i)
            if (r.has("sourceW") && r.has("sourceH")) put(r.getString("target"),r.getInt("sourceW") to r.getInt("sourceH"))
        }
    }

    // Some Android players strip LoadImage. Decode only the frame actually
    // requested, not every PNG in a skin. The caller can address generation
    // entries by basename only; the renderer releases the data after upload.
    private val rawInputs by lazy {
        buildMap<String, Path> {
            index.filterKeys { it.first == Kind.FRAME || it.first == Kind.FX }.values.forEach { put(it.fileName.toString(),it) }
            loops.values.forEach { path ->
                val sheet = dir.resolve(path.substringBefore('|'))
                put(sheet.fileName.toString(),sheet)
            }
        }
    }
    @Synchronized private fun rawFrame(name: String): String? {
        val source = rawInputs[name] ?: return null
        val (w,h) = SkinPixels.size(source,false)
        if (w*h > 2048*2048) return null
        val bytes = SkinPixels.rgba(source,portrait = false)
        // Read synchronously on the same render thread immediately after request.
        val file = java.nio.file.Files.createTempFile(dir, ".frame-", ".rgba")
        return try {
            java.nio.file.Files.write(file,bytes)
            listOf(file,w,h).joinToString("|")
        } catch (e:Exception) {
            java.nio.file.Files.deleteIfExists(file)
            throw e
        }
    }

    fun request(kind:String,input:String):String? {
        if(index.isEmpty()||input.length>220)return null
        return when(kind) {
            "skin-dialogue" -> voiceLines[input]
            "skin-raw" -> prepared[input] ?: rawFrame(input)
            "skin-generation" -> dir.fileName.toString()
            "skin-voices" -> input.toIntOrNull()?.let { voiceKeys.getOrNull(it) }
            "skin-voice" -> voices[input]?.toString()
            "skin-units" -> styles.keys.joinToString("|")
            "skin-frame" -> {
                val id=input.substringBefore('/')
                val exact="$input.png"
                val target=if ((Kind.FRAME to exact) in index) exact else frameAliases[exact] ?: return null
                val key=target.substringAfter('/').removeSuffix(".png")
                val image=index[Kind.FRAME to target] ?: return null
                val style=styles[id]
                val spec=style?.optJSONObject("frame")?.optJSONObject(key)
                fun num(field:String,default:Double,limit:Double)=spec?.optDouble(field,default)?.takeIf { it.isFinite() && it in -limit..limit }?:default
                // Portable bundle offsets were derived in stock sprite pixels. V2
                // artwork uses its own pixel canvas, independent of the upload size.
                val size=frameSources[target]?.takeUnless { style?.optBoolean("portableVisuals")==true }
                val frame=listOf(image,num("scale",1.0,8.0).coerceAtLeast(.05),num("offset_x",0.0,2048.0),
                    num("offset_y",0.0,2048.0)).joinToString("|")
                val wire=loops[target]?.let { "$frame|$it" }?:frame
                if (size==null) wire else "$wire|${size.first}x${size.second}"
            }
            "skin-spine" -> {
                val paths=listOf("png","atlas","json").map { index[Kind.SPINE to "$input.$it"]?:return null }
                paths.joinToString("|")
            }
            "skin-texture" -> {
                val id=input.substringBefore('/')
                val name=input.substringAfter('/')
                val mappings=styles[id]?.optJSONArray("local_textures")?:return null
                val row=(0 until mappings.length()).mapNotNull(mappings::optJSONObject).singleOrNull {
                    it.optString("name")==name && name.isNotEmpty()
                }?:return null
                index[Kind.FX to (id+"/"+row.optString("file"))]?.toString()
            }
            "skin-effect" -> effect(input)
            else -> null
        }
    }
    private fun effect(input:String):String? {
        val id=input.substringBefore('/')
        val material=input.substringAfter('/').removeSuffix(" (Instance)")
        val style=styles[id]?:return null
        val list=style.optJSONArray("local_materials")?:return null
        val spec=(0 until list.length()).mapNotNull(list::optJSONObject).singleOrNull { it.optString("name")==material }?:return null
        val result=mutableListOf<String>()
        for(group in listOf("color_overrides","float_overrides","texture_overrides")) {
            val props=spec.optJSONObject(group)?:continue
            for(key in props.keys()) {
                if(!key.matches(Regex("_[A-Za-z0-9_]{1,60}")))continue
                if(group=="texture_overrides") {
                    val name=props.optString(key)
                    val file=index[Kind.FX to "$id/$name"]?:continue
                    result.add("t,$key,$file")
                } else {
                    val values=if(group=="float_overrides") listOf(props.optDouble(key)) else
                        props.optJSONArray(key)?.takeIf{it.length()==4}?.let{v->List(4){v.optDouble(it)}}?:continue
                    if(values.all { it.isFinite()&&it in -256.0..256.0 })result.add((if(values.size==4)"c" else "f")+",$key,"+values.joinToString(","))
                }
                if(result.size>=10)break
            }
        }
        return result.joinToString("|").takeIf { it.length in 1..1000 }
    }
}
