package com.example.limbuszhcn.mods

import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Only transfer visual fields of a particle already owned by the same appearance.
 * The exporter may reorder nested data. Resolve each side against its own type tree. */
internal object PortableParticleColors {
    private val names = setOf("startColor", "maxColor", "minMaxState", "enabled", "gradient",
        "maxGradient", "m_Mode", "m_ColorSpace", "m_NumColorKeys", "m_NumAlphaKeys") +
        (0..7).flatMap { listOf("key$it", "ctime$it", "atime$it") }

    private class View(bytes: ByteArray, tree: UnityTypeTree) {
        private val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        private val nested = mutableMapOf<String, MutableList<IntRange>>()
        private val roots = tree.fields(bytes, true) { key, span ->
            if (key in names) nested.getOrPut(key) { mutableListOf() }.add(span)
        }
        private fun field(parent: IntRange, key: String): IntRange =
            requireNotNull(nested[key]?.singleOrNull { it.first >= parent.first && it.last <= parent.last })
        private fun u8(span: IntRange): Int {
            require(!span.isEmpty())
            return data.get(span.first).toInt() and 255
        }
        private fun color(span: IntRange): List<Float> {
            require(span.last - span.first == 15)
            return List(4) { data.getFloat(span.first + 4 * it).also { x ->
                require(x.isFinite() && x in -16f..16f)
            } }
        }
        fun owner(): Long {
            val go = roots.getValue("m_GameObject")
            require(go.last - go.first == 11 && data.getInt(go.first) == 0)
            return data.getLong(go.first + 4).also { require(it != 0L) }
        }
        fun start(): List<Float>? {
            val main = field(roots.getValue("InitialModule"), "startColor")
            if (u8(field(main, "minMaxState")) != 0) return null
            return color(field(main, "maxColor"))
        }
        fun gradient(): Gradient? {
            val module = roots.getValue("ColorModule")
            if (u8(field(module,"enabled")) != 1) return null
            val value = field(module,"gradient")
            if (u8(field(value,"minMaxState")) != 1) return null
            val g = field(value, "maxGradient")
            if (u8(field(g,"m_Mode")) != 0 || u8(field(g,"m_ColorSpace")) != 255) return null
            fun keys(alpha: Boolean): List<List<Float>> {
                val n = u8(field(g, if (alpha) "m_NumAlphaKeys" else "m_NumColorKeys"))
                require(n in 2..8)
                return List(n) { i ->
                    val time = field(g, (if (alpha) "atime" else "ctime") + i)
                    require(time.last > time.first)
                    val t = (data.getShort(time.first).toInt() and 65535) / 65535f
                    val rgba = color(field(g, "key$i"))
                    if (alpha) listOf(t, rgba[3]) else listOf(t) + rgba.take(3)
                }.also { require(it.zipWithNext().all { (a,b) -> a[0] <= b[0] }) }
            }
            return Gradient(keys(false),keys(true))
        }
    }

    private data class Gradient(val rgb: List<List<Float>>, val alpha: List<List<Float>>) {
        fun json(): JSONObject {
            fun rows(keys: List<List<Float>>) = JSONArray().apply { keys.forEach { put(JSONArray(it)) } }
            return JSONObject().put("color_keys", rows(rgb)).put("alpha_keys", rows(alpha))
        }
    }

    fun project(before: ByteArray, base: UnityTypeTree, after: ByteArray, mod: UnityTypeTree): JSONObject? {
        val a = View(before, base)
        val b = View(after, mod)
        if (a.owner() != b.owner()) return null
        val patch = JSONObject()
        val start = b.start()
        if (start != null && a.start()?.let { it != start } == true) patch.put("start_color", JSONArray(start))
        val gradient = b.gradient()
        if (gradient != null && a.gradient()?.let { it != gradient } == true) patch.put("color_module", gradient.json())
        return patch.takeIf { it.length() > 0 }
    }
}
