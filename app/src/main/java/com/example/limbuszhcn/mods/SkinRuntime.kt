package com.example.limbuszhcn.mods

import com.example.limbuszhcn.container.TranslationJsonPairer
import com.example.limbuszhcn.mods.ModStore.Kind
import org.json.JSONArray
import org.json.JSONObject
import java.nio.file.Path

/** Dimension signs belong to the rig. The packed PNG alone has no facing. */
internal data class SkinPlacement(val width:Double,val height:Double,val x:Double,val y:Double) {
    companion object {
        fun read(spec:JSONObject?):SkinPlacement? {
            val p=spec?.optJSONObject("placement") ?: return null
            val w=p.optDouble("width",Double.NaN)
            val h=p.optDouble("height",Double.NaN)
            val x=p.optDouble("x",Double.NaN)
            val y=p.optDouble("y",Double.NaN)
            if(kotlin.math.abs(w) !in .01..96.0 || kotlin.math.abs(h) !in .01..96.0 ||
                x !in -1.0..2.0 || y !in -1.0..2.0)return null
            return SkinPlacement(w,h,x,y)
        }
        fun preview(store:ModStore,pack:ModStore.Package,unit:String):Map<String,SkinPlacement> {
            val asset=pack.assets.singleOrNull { it.kind==Kind.STYLE && it.target.substringBefore('/')==unit }
                ?: return emptyMap()
            val style=ModStore.readObject(store.assetPath(pack,asset))
            if(!style.optBoolean("portableVisuals"))return emptyMap()
            val frames=style.optJSONObject("frame") ?: return emptyMap()
            return buildMap {
                for(file in pack.assets) {
                    if(file.kind!=Kind.FRAME || file.target.substringBefore('/')!=unit)continue
                    val key=file.target.substringAfter('/').removeSuffix(".png")
                    read(frames.optJSONObject(key))?.let { put(file.target,it) }
                }
            }
        }
    }
}

/** Index only generation-owned files. The renderer supplies keys, never paths. */
internal class SkinRuntime(private val dir:Path,rows:JSONArray) {
    private val index=List(rows.length()){rows.getJSONObject(it)}.associate { row->
        val kind=Kind.valueOf(row.getString("kind"))
        require(kind in SkinPack.kinds || kind==Kind.WAVE && AudioModImport.playable(row.getString("target")))
        (kind to row.getString("target")) to dir.resolve(row.getString("file"))
    }
    // Keys are computed on the generation loader, never from Unity's
    // render callback. A text-only change does not replace a playing voice
    // or invalidate live battle renderers. Unverified rows never alias.
    private val visuals=contentKey(rows,setOf(Kind.FRAME,Kind.STYLE,Kind.SPINE,Kind.FX))
    private val audio=contentKey(rows,setOf(Kind.VOICE,Kind.WAVE))
    private fun contentKey(rows:JSONArray,kinds:Set<Kind>):String? {
        val keys=ArrayList<String>()
        for(i in 0 until rows.length()){
            val row=rows.getJSONObject(i)
            val kind=Kind.valueOf(row.getString("kind"))
            if(kind !in kinds)continue
            val digest=row.optString("sha256")
            if(digest.length!=64 || digest.any{it !in '0'..'9' && it !in 'a'..'f'})return null
            val target=row.getString("target")
            keys.add("${kind.name}:${target.length}:$target:$digest")
        }
        if(keys.isEmpty())return null
        keys.sort()
        return ModStore.sha256(keys.joinToString("\n").toByteArray(Charsets.UTF_8))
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
    private val motions by lazy {
        styles.filterValues { it.optBoolean("portableVisuals") && it.has("motionTracks") }
            .mapValues { SpriteMotion.Resolver(it.value) }
    }
    private val effects by lazy { styles.mapValues { (id,style) ->
        SkinEffects(style,id) { key -> index[Kind.FX to "$id/$key"]?.toString() }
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
        val grouped=Regex("""^([0-9]+/skill[0-9]+_)([0-9]{1,3}(?:[,~][0-9]{1,3})+)([a-zA-Z0-9_]*[.]png)$""")
        // A layered export identifies its body with the b suffix. A client
        // may request just the motion name. Never promote p1/p2 (props),
        // alternate forms, or an ambiguous body to the stock actor.
        val body=Regex("""^([0-9]{5}/)(idle|move|gud|miss|dmg)_f1_l[1-9]_b[.]png$""")
        val skillBody=Regex("""^([0-9]{5}/)s([1-9])_f([1-9][0-9]?)_l[1-9]_b[.]png$""")
        val candidates=mutableMapOf<String,String?>()
        fun add(key:String,target:String) {
            candidates[key]=if (key in candidates && candidates[key]!=target) null else target
        }
        for ((kind,target) in index.keys) {
            if(kind!=Kind.FRAME)continue
            body.matchEntire(target)?.destructured?.let { (unit,action) -> add("$unit$action.png",target) }
            skillBody.matchEntire(target)?.destructured?.let { (unit,skill,n) ->
                add("${unit}skill${skill}_$n.png",target)
            }
            val (prefix,poses,suffix)=grouped.matchEntire(target)?.destructured ?: continue
            for (item in poses.split(',').distinct()) {
                if ('~' !in item) {
                    add(prefix+item+suffix,target)
                } else {
                    val first=item.substringBefore('~').toIntOrNull() ?: continue
                    val last=item.substringAfter('~').toIntOrNull() ?: continue
                    if (last-first in 1..63) for (n in first..last) add(prefix+n+suffix,target)
                }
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
    // The animation sheet is compiled into the same ink rectangle as the
    // reference pose. Send its foot line even when the static pose is used.
    private val groundLines = buildMap<String,String> {
        for (i in 0 until rows.length()) {
            val row=rows.getJSONObject(i)
            val target=row.getString("target")
            val marker=when {
                SkinBattleFrames.grounded(target.substringAfter('/')) || row.optBoolean("standingOpener") -> "I"
                row.optBoolean("actionGutter") -> "B"
                else -> continue
            }
            val rect=row.optJSONArray("ink") ?: continue
            val bottom=rect.optDouble(3)
            if(bottom in 0.5..1.0 && bottom-rect.optDouble(1)>=0.25)put(target,marker+bottom)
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
    private fun pixels(name:String):String? {
        prepared[name]?.let{return it}
        val file=rawInputs[name]?:return null
        if(!name.startsWith("skin-") || !name.endsWith(".png"))return rawFrame(name)
        val (w,h)=SkinPixels.size(file,false)
        if(w*h>2048*2048)return rawFrame(name)
        return "$file|$w|$h"
    }
    @Synchronized private fun rawFrame(name: String): String? {
        val source = rawInputs[name] ?: return null
        val (w,h) = SkinPixels.size(source,false)
        val pixels=SkinBattleFrames.decodeSource(source,w,h)
        val bytes=pixels.data
        // Read synchronously on the same render thread immediately after request.
        val file = java.nio.file.Files.createTempFile(dir, ".frame-", ".rgba")
        return try {
            java.nio.file.Files.write(file,bytes)
            listOf(file,pixels.w,pixels.h).joinToString("|")
        } catch (e:Exception) {
            java.nio.file.Files.deleteIfExists(file)
            throw e
        }
    }

    fun request(kind:String,input:String):String? {
        // A whole Android bundle can have no portable rows. Still publish the
        // current generation so a previous frame set is retired exactly once.
        if(kind=="skin-generation" && input.isEmpty())return dir.fileName.toString()
        if(index.isEmpty()||input.length>(if(kind=="skin-motion") 384 else 220))return null
        return when(kind) {
            "skin-dialogue" -> voiceLines[input]
            "skin-raw" -> prepared[input] ?: rawFrame(input)
            "skin-pixels" -> pixels(input)
            "skin-visual-content" -> visuals?.takeIf { input==dir.fileName.toString() }
            "skin-audio-content" -> audio?.takeIf { input==dir.fileName.toString() }
            "skin-voices" -> input.toIntOrNull()?.let { voiceKeys.getOrNull(it) }
            "skin-voice" -> voices[input]?.toString()
            "skin-units" -> styles.keys.joinToString("|")
            "skin-poses" -> motions[input]?.poses?.joinToString("|")
            "skin-clips" -> motions[input]?.clips?.joinToString("|")
            "skin-ahead" -> {
                val id=input.substringBefore('/')
                val fields=input.substringAfter('/').split('|',limit=2)
                if(fields.size!=2)return null
                motions[id]?.upcoming(fields[0],fields[1].toDoubleOrNull()?:return null)
                    ?.filter { (Kind.FRAME to "$id/$it.png") in index }?.joinToString("|")
            }
            "skin-motion" -> {
                val id=input.substringBefore('/')
                val fields=input.substringAfter('/').split('|',limit=3)
                if(fields.size!=3)return null
                val key=motions[id]?.resolve(fields[0],fields[1],fields[2].toDoubleOrNull() ?: return null) ?: return null
                key.takeIf { (Kind.FRAME to "$id/$it.png") in index }
            }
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
                // Converted prefabs carry signed logical dimensions from the
                // bound renderer. A low-resolution upload must not resize the actor.
                if (style?.optBoolean("portableVisuals")==true && target !in loops) {
                    val p=SkinPlacement.read(spec)
                    if(p!=null)return "$frame|G${p.width},${p.height},${p.x},${p.y}"
                }
                val wire=loops[target]?.let { "$frame|$it" }?:frame
                val foot=groundLines[target]?.let{"|$it"}.orEmpty()
                if (size==null) wire else "$wire$foot|${size.first}x${size.second}"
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
            "skin-effect" -> effects[input.substringBefore('/')]?.material(input.substringAfter('/').removeSuffix(" (Instance)"))
            "skin-fx-index" -> effects[input]?.paths()
            "skin-fx-spec" -> input.substringAfter('/').toIntOrNull()?.let { effects[input.substringBefore('/')]?.spec(it) }
            else -> null
        }
    }
}
