package com.example.limbuszhcn.mods

import org.json.JSONArray
import org.json.JSONObject

/** Resolve a visual recipe against one active style. Mod JSON never chooses a
 * file path, a managed class, a method or a component to create. */
internal class SkinEffects(private val style: JSONObject, private val unit: String = "", private val image: (String) -> String?) {
    companion object {
        /** Check the complete generated declaration before committing an import.
         * Runtime budgets must never silently truncate required companion nodes. */
        fun requireCompleteExact(style:JSONObject,unit:String) {
            val groups=style.optJSONArray("shared_bundle_patches") ?: return
            var declared=0
            for(i in 0 until groups.length()) {
                val group=groups.optJSONObject(i) ?: throw PortableSkin.Incomplete("伴随粒子清单结构无效")
                val rows=group.optJSONArray("node_overrides") ?: throw PortableSkin.Incomplete("伴随粒子清单缺少节点")
                for(j in 0 until rows.length()) {
                    val row=rows.optJSONObject(j) ?: throw PortableSkin.Incomplete("伴随粒子节点结构无效")
                    if(row.has("particle_exact_v1"))declared++
                }
            }
            if(declared==0)return
            val effects=SkinEffects(style,unit){null}
            val exact=effects.paths()?.lines().orEmpty().filter{it.startsWith("E|")}
            if(exact.size!=declared || exact.map { it.substringAfter('|').substringAfter('|') }.distinct().size!=declared ||
                exact.any { effects.spec(it.split('|')[1].toInt())==null })
                throw PortableSkin.Incomplete("伴随粒子完整清单未全部进入运行协议：$declared 个声明，${exact.size} 个可绑定节点")
        }
    }
    private data class Node(val scope: Char, val path: String, val data: JSONObject)
    private val nodes = ArrayList<Node>()
    private val property = Regex("_[A-Za-z0-9_]{1,60}")
    private fun JSONObject.rows(key: String, max: Int = 512): List<JSONObject> {
        val a = optJSONArray(key) ?: return emptyList()
        return (0 until minOf(a.length(), max)).mapNotNull(a::optJSONObject)
    }
    private fun path(s: String) = s.length in 1..440 && s.all { it in ' '..'~' && it !in "|\\\"" } &&
        s.split('/').let { it.size <= 18 && it.all { n -> n.isNotBlank() && n.length <= 95 && n != "." && n != ".." } }
    private fun file(v: Any?): String? {
        val key = when(v) {
            is JSONObject -> v.opt("file") as? String
            is String -> v
            else -> null
        } ?: return null
        if (key.isBlank() || key.any { it in "/\\\u0000" }) return null
        return image(key)?.takeIf { it.length <= 512 && it.none { c -> c in ",|\r\n" } }
    }
    private val materials = style.rows("clone_materials",64).groupBy { it.optString("name") }
    init {
        fun collect(o: JSONObject, shared: Boolean) {
            val scopes = o.optJSONArray("scope_prefabs")
            val roots = if (!shared || scopes == null) emptySet() else (0 until minOf(128,scopes.length()))
                .map { scopes.optString(it).substringAfterLast('/').removeSuffix(".prefab") }.filter { path(it) }.toSet()
            for (item in o.rows("node_overrides")) {
                val suffix = item.optString("path_suffix")
                if (nodes.size >= 768) break
                if (!path(suffix) || shared && suffix.substringBefore('/') !in roots) continue
                nodes += Node(if (shared) 'S' else 'N',suffix,item)
            }
            // Some manifests reference external Unity objects without a node
            // override. Resolve the stock reference first, never a filename
            // guess. An explicit UV or disabled renderer must remain stronger.
            fun linked(target: JSONObject, material: Boolean) {
                val pid = target.optString(if(material) "ext_material_pid" else "ext_sprite_pid")
                val scope = if (shared) 'S' else 'N'
                for (suffix in SkinEffectRefs.paths(unit,shared,pid)) {
                    if (shared && suffix.substringBefore('/') !in roots) continue
                    if (nodes.size>=768)break
                    val existing=nodes.firstOrNull { it.scope==scope && (it.path==suffix || it.path.endsWith("/$suffix")) }
                    if (existing != null)continue
                    if (material && target.optJSONObject("tex_slots")==null) continue
                    if (!material && file(target)==null) continue
                    val data=JSONObject().put(if(material) "material_slots" else "uv_sprite",
                        if(material) target.optJSONObject("tex_slots") else target)
                    nodes+=Node(scope,suffix,data)
                }
            }
            for (sprite in o.rows("custom_sprites",128)) linked(sprite,false)
            for (mat in o.rows("custom_materials",64)) linked(mat,true)
            if (!shared) for (item in o.rows("clone_nodes")) {
                val suffix = item.optString("parent_suffix")
                val data = item.optJSONObject("override") ?: continue
                if (nodes.size >= 768) break
                if (!path(suffix) || !data.optBoolean("active",true) || !data.optBoolean("renderer_enabled",true))continue
                val merged=if (!data.has("local_position") && item.has("local_position"))
                    JSONObject(data.toString()).put("local_position",item.optJSONArray("local_position")) else data
                nodes += Node('C',suffix,merged)
            }
        }
        collect(style,false)
        style.rows("shared_bundle_patches",16).forEach { collect(it,true) }
        if (style.optBoolean("portableVisuals")) {
            val overrides = style.rows("portableParticleColors")
            val keys = setOf("path_suffix", "start_color", "color_module")
            val unique = overrides.groupBy { it.optString("path_suffix") }
            for ((suffix, candidates) in unique) {
                val row = candidates.singleOrNull() ?: continue
                if (nodes.size >= 768 || !path(suffix) || '/' !in suffix ||
                    row.keys().asSequence().any { it !in keys }) continue
                nodes += Node('P',suffix,row)
            }
        }
    }
    fun paths(): String? = nodes.mapIndexed { i,n -> "${if(n.scope=='S' && n.data.has("particle_exact_v1")) 'E' else n.scope}|$i|${n.path}" }
        .joinToString("\n").takeIf { it.isNotEmpty() && it.length <= 131072 }

    private fun vector(a: JSONArray?, count: Int, limit: Double = 256.0): List<Double>? {
        if (a == null || a.length() != count) return null
        return List(count) { a.optDouble(it) }.takeIf { it.all { v -> v.isFinite() && v in -limit..limit } }
    }
    fun spec(i: Int): String? {
        val node = nodes.getOrNull(i) ?: return null
        val data = node.data
        // Generated installer patches retain expected stock values and every
        // changed constant. This is a separate all-or-nothing wire contract;
        // it must never fall through to legacy fields with silent omissions.
        if(data.has("particle_exact_v1")) {
            if(node.scope!='S' || data.keys().asSequence().any { it !in setOf("path_suffix","particle_exact_v1","source_objects") })return null
            val exact=data.optJSONObject("particle_exact_v1") ?: return null
            val keys=exact.keys().asSequence().toSet()
            val allowed=setOf("size_3d","size_x","size_y","size_z","shape_position","local_position")
            if(keys.isEmpty() || !allowed.containsAll(keys))return null
            if(keys.any { it in setOf("size_x","size_y","size_z") } && "size_3d" !in keys)return null
            val wire=mutableListOf("exact_v1,1,${keys.size}")
            for(key in allowed) {
                if(key !in keys)continue
                val a=exact.optJSONArray(key) ?: return null
                if(key=="size_3d") {
                    if(a.length()!=2 || (0 until 2).any { a.opt(it) !is Number || a.optDouble(it) !in listOf(0.0,1.0) })return null
                    wire+="exact_size_3d,${a.getInt(0)},${a.getInt(1)}"
                    continue
                }
                if(a.length()!=6 || (0 until 6).any { a.opt(it) !is Number })return null
                val v=List(6) { a.optDouble(it) }
                if(v.any { !it.isFinite() || !it.toFloat().isFinite() || it.toFloat().toDouble()!=it })return null
                if(key.startsWith("size_") && (v[0] !in listOf(0.0,3.0) || v[3] !in listOf(0.0,3.0) ||
                    listOf(v[1],v[2],v[4],v[5]).any { it !in 0.0..256.0 }))return null
                if(!key.startsWith("size_") && v.any { it !in -64.0..64.0 })return null
                wire+="exact_$key,"+v.joinToString(",")
            }
            return wire.joinToString("|")
        }
        val parts = mutableListOf<String>()
        fun set(key: String, a: List<Double>?) { if (a != null) parts.add("$key," + a.joinToString(",")) }
        fun range(key: String, obj: JSONObject, field: String, lo: Double, hi: Double) {
            val v = obj.optDouble(field)
            val values = if (v.isFinite()) listOf(v,v) else vector(obj.optJSONArray(field),2) ?: return
            if (values.all { it in lo..hi }) set(key,values)
        }
        fun curve(key: String, obj: JSONObject?, field: String, width: Int, max: Int) {
            if (obj == null || !obj.optBoolean("enabled",true)) return
            val a = obj.optJSONArray(field) ?: return
            if (a.length() !in 2..max) return
            val keys = List(a.length()) { vector(a.optJSONArray(it),width) ?: return }
            if (keys.all { it[0] in 0.0..1.0 } && keys.zipWithNext().all { (x,y) -> x[0] <= y[0] })
                set(key,keys.flatten())
        }
        data.optJSONObject("material_slots")?.let { props ->
            for (key in props.keys()) {
                if (parts.size>=4) break
                if (property.matches(key)) file(props.opt(key))?.let { parts += "slot,$key,$it" }
            }
        }
        val colors = data.optJSONObject("color_module")
        curve("rgb",colors,"color_keys",4,8)
        curve("alpha",colors,"alpha_keys",2,8)
        val size = data.optJSONObject("size_module")
        curve("sx",size,"curve_x",2,16)
        curve("sy",size,"curve_y",2,16)
        val cd = data.optJSONObject("custom_data_v02")
        if (cd != null) {
            range("v02",cd,"scalar",-128.0,128.0)
            curve("cv",cd,"curve",2,16)
        }
        set("start",vector(data.optJSONArray("start_color"),4))
        val random = data.optJSONArray("start_color_random")
        set("ca",vector(random?.optJSONArray(0),4))
        set("cb",vector(random?.optJSONArray(1),4))
        set("pos",vector(data.optJSONArray("local_position"),3,64.0))
        set("scale",vector(data.optJSONArray("local_scale"),3,8.0))
        set("angle",vector(data.optJSONArray("local_euler"),3,720.0))
        range("size",data,"start_size",0.001,64.0)
        range("height",data,"start_size_y",0.001,64.0)
        range("life",data,"start_lifetime",0.01,45.0)
        range("speed",data,"start_speed",-100.0,100.0)
        range("rot",data,"start_rotation",-48.0,48.0)
        data.optJSONObject("zigzag_trail")?.let { trail ->
            for (field in listOf("_spawnRangeMin","_spawnRangeMax","_straightDirection"))
                set(field, vector(trail.optJSONArray(field),3,128.0))
            for (field in listOf("_speedMin","_speedMax","_straightDistanceMin","_straightDistanceMax",
                "_targetDistanceMin","_targetDistanceMax","_ratePerSecond","_widthMin","_widthMax",
                "_trailTimeMin","_trailTimeMax","_diagonalAngle")) {
                val value = trail.optDouble(field)
                val max = when(field) {
                    "_widthMin","_widthMax" -> 8.0
                    "_ratePerSecond","_trailTimeMin","_trailTimeMax" -> 30.0
                    else -> 180.0
                }
                if (value in (if(field=="_diagonalAngle") -180.0 else 0.0)..max) set(field,listOf(value))
            }
        }
        range("duration",data,"ps_duration",0.01,60.0)
        range("cap",data,"ps_max_particles",1.0,512.0)
        data.optJSONObject("rotation_module")?.takeIf { it.optBoolean("enabled") }?.let {
            range("spin",it,"curve",-48.0,48.0)
        }
        data.optJSONObject("shape")?.takeIf { it.optBoolean("enabled") }?.let {
            set("region",vector(it.optJSONArray("scale"),3,64.0))
            set("origin",vector(it.optJSONArray("position"),3,64.0))
        }
        data.optJSONObject("velocity_module")?.takeIf { it.optBoolean("enabled") }?.let {
            for (v in listOf("x","y","z")) range(v,it,v,-100.0,100.0)
        }
        if (data.optBoolean("ps_looping")) parts += "loop,1"
        if (data.optBoolean("ps_prewarm")) parts += "warm,1"
        if (data.optBoolean("active",true).not() || data.optBoolean("renderer_enabled",true).not())
            parts += "hidden,1"
        val emission = data.optJSONObject("emission")
        if (emission != null && emission.optBoolean("enabled",true)) {
            range("rate",emission,"rate_over_time",0.0,120.0)
            for (b in emission.rows("bursts",12)) {
                val t = b.optDouble("time",0.0)
                val count = b.optInt("count")
                val cycle = b.optInt("cycle_count",1).coerceIn(1,8)
                val gap = b.optDouble("repeat_interval",0.0)
                if (t in 0.0..45.0 && count in 1..256 && gap in 0.0..45.0) parts += "burst,$t,$count,$cycle,$gap"
            }
        }
        range("order",data,"renderer_sorting_order",-1024.0,1024.0)
        if (node.scope == 'C') {
            val mat = materials[data.optString("renderer_material_name")]?.singleOrNull() ?: return null
            val textures = mat.optJSONObject("tex_overrides")
            val tex = file(data.optJSONObject("uv_sprite")) ?: file(textures?.opt("_MainTex"))
                ?: file(textures?.opt("_BaseMap")) ?: return null
            parts += "tex,$tex"
        } else {
            val sprites = listOfNotNull(data.optJSONObject("uv_sprite")) + data.rows("uv_sprites",8)
            for (sprite in sprites) file(sprite)?.let { parts += "tex,$it" }
        }
        return parts.joinToString("|").takeIf { it.isNotEmpty() && it.length <= 8192 }
    }

    fun material(name: String): String? {
        val m = style.rows("local_materials").singleOrNull { it.optString("name") == name } ?: return null
        val result = mutableListOf<String>()
        for (group in listOf("color_overrides","float_overrides","texture_overrides","tex_overrides","tex_slots")) {
            val props = m.optJSONObject(group) ?: continue
            for (key in props.keys()) {
                if (result.size >= 24) break
                if (!property.matches(key)) continue
                when (group) {
                    "color_overrides" -> vector(props.optJSONArray(key),4)?.let { result.add("c,$key,"+it.joinToString(",")) }
                    "float_overrides" -> props.optDouble(key).takeIf { it in -256.0..256.0 }?.let { result.add("f,$key,$it") }
                    else -> file(props.opt(key))?.let { result.add("t,$key,$it") }
                }
            }
        }
        return result.joinToString("|").takeIf { it.isNotEmpty() && it.length <= 8192 }
    }
}
